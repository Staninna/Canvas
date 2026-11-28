package com.sameerasw.canvas.fork.projects

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.net.toUri
import androidx.room.withTransaction
import com.google.gson.Gson
import com.sameerasw.canvas.CanvasModel
import com.sameerasw.canvas.R
import com.sameerasw.canvas.data.CanvasRepository
import com.sameerasw.canvas.fork.BackgroundStore
import com.sameerasw.canvas.util.CanvasSharingHelper
import com.sameerasw.canvas.util.GsonProvider
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Projects and pages: the fork's document store.
 *
 * Writes run on one background lane in an app-wide scope, so a save started while leaving a
 * screen still finishes, and saves land in the order they were made.
 */
class ProjectRepository private constructor(context: Context) {
    private val app = context.applicationContext
    private val db = ProjectDatabase.get(app)
    private val dao = db.dao()
    private val gson: Gson = GsonProvider.create()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val writeLane = Dispatchers.IO.limitedParallelism(1)
    // A failed write (e.g. a full disk) is logged instead of taking the app down
    private val logErrors = CoroutineExceptionHandler { _, e -> Log.e(TAG, "Background write failed", e) }
    private val writes = CoroutineScope(SupervisorJob() + writeLane + logErrors)

    /** For work that must finish even if the screen that started it goes away (imports, startup). */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + logErrors)

    /** Runs [block] in the app-wide scope: cancelling the caller does not cancel the work. */
    /**
     * Runs [block] in the app-wide scope: cancelling the caller does not cancel the work. A
     * failure (database or storage error) is logged and gives [fallback] instead of crashing.
     */
    private suspend fun <T> detached(fallback: T, block: suspend () -> T): T = try {
        appScope.async { block() }.await()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Background work failed", e)
        fallback
    }

    private val _ready = MutableStateFlow(false)
    /** True once the one-time migration and cleanup at startup are done. */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    val projects: Flow<List<ProjectSummary>> = dao.observeProjects()

    fun project(id: Long): Flow<ProjectEntity?> = dao.observeProject(id)

    fun pages(projectId: Long): Flow<List<PageEntity>> = dao.observePages(projectId)

    suspend fun page(id: Long): PageEntity? = dao.getPage(id)

    suspend fun pagesNow(projectId: Long): List<PageEntity> = dao.getPages(projectId)

    /** Page content from JSON; an unreadable page reads as empty (for previews and lists). */
    fun parse(json: String?): PageContent = parseOrNull(json) ?: PageContent()

    /** Page content from JSON, or null when it cannot be read. */
    fun parseOrNull(json: String?): PageContent? {
        if (json.isNullOrBlank()) return PageContent()
        return try {
            (gson.fromJson(json, PageContent::class.java) ?: PageContent()).sanitized()
        } catch (e: Exception) {
            Log.w(TAG, "Unreadable page content", e)
            null
        }
    }

    /**
     * A page loaded for editing. [readable] is false when its content could not be read: the
     * editor then never saves over it. [keepPhoto] is an old-style photo that could not be
     * placed (file unreadable right now); saving keeps pointing at it instead of dropping it.
     */
    class EditorPage(val content: PageContent, val readable: Boolean, val keepPhoto: String?)

    suspend fun loadForEditing(page: PageEntity): EditorPage = withContext(Dispatchers.IO) {
        val parsed = parseOrNull(page.contentJson)
            ?: return@withContext EditorPage(PageContent(), readable = false, keepPhoto = page.photoFile)
        val content = withLegacyPhoto(parsed, page.photoFile)
        val keep = if (content.images.isEmpty()) page.photoFile else null
        EditorPage(content, readable = true, keepPhoto = keep)
    }

    fun serialize(content: PageContent): String = gson.toJson(content)

    /**
     * Once per process: copy upstream's single canvas into a first project (only the very first
     * time), drop what was deleted last session, and remove photos nothing refers to.
     */
    private val startupJob: Job by lazy {
        // Runs in the app scope, so a rotation or theme change while it runs cannot cancel it.
        appScope.launch {
            val cutoff = System.currentTimeMillis()
            try {
                try {
                    migrateLegacyCanvas()
                } catch (e: Exception) {
                    Log.w(TAG, "Legacy canvas migration failed", e)
                }
                try {
                    dao.purgeDeletedPages()
                    dao.purgeDeletedProjects()
                    dao.purgeOrphanNotes()
                    PhotoStore.collectGarbage(app, referencedPhotos(), cutoff)
                    PhotoStore.clearCameraCache(app, olderThan = cutoff - CAMERA_CACHE_MAX_AGE_MS)
                } catch (e: Exception) {
                    Log.w(TAG, "Startup cleanup skipped", e)
                }
            } finally {
                _ready.value = true
            }
        }
    }

    /** Starts the once-per-process startup work (if not yet started) and waits for it. */
    suspend fun startup() = startupJob.join()

    private suspend fun migrateLegacyCanvas() {
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_MIGRATED, false)) return
        run {
            val json = CanvasRepository(app).loadCanvas()
            val model = json?.let {
                try {
                    gson.fromJson(it, CanvasModel::class.java)
                } catch (_: Exception) {
                    null
                }
            }
            @Suppress("USELESS_ELVIS")
            val strokes = model?.strokes ?: emptyList()
            @Suppress("USELESS_ELVIS")
            val texts = model?.texts ?: emptyList()
            val bg = model?.backgroundImageUri
            if (strokes.isNotEmpty() || texts.isNotEmpty() || bg != null) {
                val photo = bg?.let { stored ->
                    val usable = BackgroundStore.migrate(app, stored) ?: stored
                    PhotoStore.importFrom(app, usable.toUri())
                }
                // Both rows or neither: a half-done migration must not leave an empty project.
                db.withTransaction {
                    val projectId = insertProject(app.getString(R.string.project_default_legacy_name))
                    insertPage(projectId, PageContent(strokes, texts, emptyList()), photo)
                }
            }
        }
        prefs.edit().putBoolean(KEY_MIGRATED, true).apply()
    }

    private suspend fun insertProject(name: String): Long {
        val now = System.currentTimeMillis()
        val color = dao.projectCount() % PROJECT_COLOR_COUNT
        return dao.insertProject(ProjectEntity(name = name, colorIndex = color, createdAt = now, updatedAt = now))
    }

    /** Every photo file a page refers to: the page rows' first photo plus all placed images. */
    private suspend fun referencedPhotos(): Set<String> {
        val names = dao.allPhotoFiles().toMutableSet()
        val pattern = Regex("""photo_[0-9a-fA-F-]{36}\.jpg""")
        dao.allContentJson().forEach { json -> pattern.findAll(json).forEach { names += it.value } }
        return names
    }

    /**
     * A page's content with its photos as placed images. Pages saved before a page could hold
     * several photos only name one photo in the row; it becomes the first image, at the origin
     * at its pixel size, where it was always drawn.
     */
    suspend fun loadContent(page: PageEntity): PageContent = withContext(Dispatchers.IO) {
        withLegacyPhoto(parse(page.contentJson), page.photoFile)
    }

    private fun withLegacyPhoto(content: PageContent, legacy: String?): PageContent {
        if (content.images.isNotEmpty() || legacy.isNullOrEmpty()) return content
        val size = PhotoStore.size(app, legacy) ?: return content
        return content.copy(images = listOf(PlacedImage(1L, legacy, 0f, 0f, size.first.toFloat(), size.second.toFloat())))
    }

    private suspend fun insertPage(projectId: Long, content: PageContent, photo: String?, title: String? = null): Long {
        val now = System.currentTimeMillis()
        val withPhoto = if (photo != null && content.images.isEmpty()) {
            val size = PhotoStore.size(app, photo)
            if (size == null) content
            else content.copy(images = listOf(PlacedImage(1L, photo, 0f, 0f, size.first.toFloat(), size.second.toFloat())))
        } else content
        val number = dao.pageCount(projectId) + 1
        val id = dao.insertPage(
            PageEntity(
                projectId = projectId,
                title = title ?: app.getString(R.string.page_default_title, number),
                position = dao.maxPosition(projectId) + 1,
                contentJson = serialize(withPhoto),
                photoFile = withPhoto.coverPhoto ?: photo,
                createdAt = now,
                updatedAt = now
            )
        )
        dao.touchProject(projectId, now)
        return id
    }

    suspend fun createProject(name: String): Long? = detached(null) {
        withContext(writeLane) { insertProject(name.trim().ifEmpty { app.getString(R.string.project_untitled) }) }
    }

    fun renameProject(id: Long, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        writes.launch { dao.renameProject(id, clean, System.currentTimeMillis()) }
    }

    fun setPinned(id: Long, pinned: Boolean) {
        writes.launch { dao.setPinned(id, pinned) }
    }

    fun deleteProject(id: Long) {
        writes.launch { dao.setProjectDeleted(id, System.currentTimeMillis()) }
    }

    fun restoreProject(id: Long) {
        writes.launch { dao.setProjectDeleted(id, null) }
    }

    /** The project's notebook (empty when it has none yet; an unreadable one reads as empty). */
    fun notes(projectId: Long): Flow<ProjectNotes> = dao.observeNotes(projectId).map { parseNotes(it?.json) }

    fun parseNotes(json: String?): ProjectNotes {
        if (json.isNullOrBlank()) return ProjectNotes()
        return try {
            (gson.fromJson(json, ProjectNotes::class.java) ?: ProjectNotes()).sanitized()
        } catch (e: Exception) {
            Log.w(TAG, "Unreadable project notes", e)
            ProjectNotes()
        }
    }

    /** The last notebook handed to [saveNotes] per project, until its write has landed and after. */
    private val latestNotes = java.util.concurrent.ConcurrentHashMap<Long, ProjectNotes>()

    /**
     * The notebook to edit: the latest one saved in this process (even if its write is still
     * queued), else the stored one.
     */
    suspend fun notesNow(projectId: Long): ProjectNotes =
        latestNotes[projectId] ?: withContext(Dispatchers.IO) { parseNotes(dao.getNotes(projectId)?.json) }

    /** Saves the notebook (in order with other writes) and marks the project as just edited. */
    fun saveNotes(projectId: Long, notes: ProjectNotes) {
        latestNotes[projectId] = notes
        val json = gson.toJson(notes)
        writes.launch {
            val now = System.currentTimeMillis()
            dao.putNotes(ProjectNotesEntity(projectId, json, now))
            dao.touchProject(projectId, now)
        }
    }

    suspend fun addBlankPage(projectId: Long): Long? = detached(null) {
        withContext(writeLane) { insertPage(projectId, PageContent(), null) }
    }

    /** Imports each picked or captured image as a new page; returns the new page ids in order. */
    suspend fun addPhotoPages(projectId: Long, uris: List<Uri>): List<Long> = detached(emptyList()) {
        uris.mapNotNull { uri ->
            val name = PhotoStore.importFrom(app, uri) ?: return@mapNotNull null
            PhotoStore.deleteCameraCapture(app, uri)
            withContext(writeLane) { insertPage(projectId, PageContent(), name) }
        }
    }

    /** Imports the images into one new page, side by side; returns its id, or null if none could be read. */
    suspend fun addPhotosAsOnePage(projectId: Long, uris: List<Uri>): Long? = detached(null) {
        var content = PageContent()
        var id = 1L
        uris.forEach { uri ->
            val name = PhotoStore.importFrom(app, uri) ?: return@forEach
            PhotoStore.deleteCameraCapture(app, uri)
            val size = PhotoStore.size(app, name) ?: return@forEach
            val right = content.images.maxOfOrNull { it.right }
            val top = content.images.minOfOrNull { it.y }
            content = content.copy(images = content.images + content.placeNewImage(id++, name, size.first, size.second, right, top))
        }
        if (content.images.isEmpty()) null
        else withContext(writeLane) { insertPage(projectId, content, content.coverPhoto) }
    }

    /** Copies a picked or captured image into app storage (also when the caller goes away). */
    suspend fun importPhoto(uri: Uri): String? = detached(null) {
        PhotoStore.importFrom(app, uri)?.also { PhotoStore.deleteCameraCapture(app, uri) }
    }

    /** Imports a `.canvas` file (upstream's export format) as a new page. */
    suspend fun importCanvasFile(projectId: Long, uri: Uri): Long? = detached(null) { importCanvasFileNow(projectId, uri) }

    private suspend fun importCanvasFileNow(projectId: Long, uri: Uri): Long? {
        val model = CanvasSharingHelper.importCanvas(app, uri) ?: return null
        val bg = model.backgroundImageUri
        val photo = bg?.let { PhotoStore.importFrom(app, it.toUri()) }
        // The helper unpacks into upstream's backgrounds folder; the photo now lives in PhotoStore.
        bg?.toUri()?.path?.let { path ->
            val f = File(path)
            if (f.parentFile?.name == "backgrounds") f.delete()
        }
        @Suppress("USELESS_ELVIS")
        val content = PageContent(model.strokes ?: emptyList(), model.texts ?: emptyList(), emptyList()).sanitized()
        return withContext(writeLane) { insertPage(projectId, content, photo) }
    }

    /** A blank page in the "Quick notes" project, for the system's "new note" shortcut. */
    suspend fun newQuickNote(): Pair<Long, Long>? = detached(null) { newQuickNoteNow() }

    private suspend fun newQuickNoteNow(): Pair<Long, Long> = withContext(writeLane) {
        val name = app.getString(R.string.project_quick_notes)
        val projectId = dao.findProjectByName(name)?.id ?: insertProject(name)
        projectId to insertPage(projectId, PageContent(), null)
    }

    fun renamePage(id: Long, title: String) {
        val clean = title.trim()
        if (clean.isEmpty()) return
        writes.launch { dao.renamePage(id, clean, System.currentTimeMillis()) }
    }

    fun deletePage(id: Long) {
        writes.launch { dao.setPageDeleted(id, System.currentTimeMillis()) }
    }

    fun restorePage(id: Long) {
        writes.launch { dao.setPageDeleted(id, null) }
    }

    /** Moves a page one place earlier ([delta] = -1) or later (+1) in its project. */
    fun movePage(projectId: Long, pageId: Long, delta: Int) {
        writes.launch {
            val pages = dao.getPages(projectId)
            val i = pages.indexOfFirst { it.id == pageId }
            val j = i + delta
            if (i < 0 || j !in pages.indices) return@launch
            val a = pages[i]
            val b = pages[j]
            if (a.position == b.position) {
                // Equal positions (should not happen): renumber first so the swap means something.
                pages.forEachIndexed { index, p -> dao.setPosition(p.id, index) }
                dao.swapPositions(a.copy(position = i), b.copy(position = j))
            } else {
                dao.swapPositions(a, b)
            }
            dao.touchProject(projectId, System.currentTimeMillis())
        }
    }

    /** Saves a page in the background; also marks its project as just edited. */
    fun savePage(pageId: Long, projectId: Long, content: PageContent, keepPhoto: String? = null) {
        val json = serialize(content)
        val photoFile = content.coverPhoto ?: keepPhoto
        writes.launch {
            val now = System.currentTimeMillis()
            dao.updatePageContent(pageId, json, photoFile, now)
            dao.touchProject(projectId, now)
        }
    }

    companion object {
        private const val TAG = "ProjectRepository"
        private const val PREFS = "canvas_fork_prefs"
        private const val KEY_MIGRATED = "projects_migrated_v1"
        const val PROJECT_COLOR_COUNT = 6
        private const val CAMERA_CACHE_MAX_AGE_MS = 24L * 60 * 60 * 1000

        @Volatile
        private var instance: ProjectRepository? = null

        fun get(context: Context): ProjectRepository = instance ?: synchronized(this) {
            instance ?: ProjectRepository(context).also { instance = it }
        }
    }
}
