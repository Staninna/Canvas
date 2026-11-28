package com.sameerasw.canvas.fork.editor

import android.app.Application
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sameerasw.canvas.data.TextItem
import com.sameerasw.canvas.fork.projects.Measurement
import com.sameerasw.canvas.fork.projects.PageContent
import com.sameerasw.canvas.fork.projects.PhotoStore
import com.sameerasw.canvas.fork.projects.ProjectRepository
import com.sameerasw.canvas.model.DrawStroke
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The page being edited: its strokes, text, measurements and photo, with undo/redo, saved to
 * the project store shortly after every change.
 *
 * Upstream's CanvasViewModel can only hold its one canvas, so pages get this instead; the
 * editing operations mirror upstream's (same snapshot-based undo, capped at 50 steps).
 * Opening another page starts a fresh history, so undo never reaches into a different page.
 */
class EditorViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = ProjectRepository.get(application)

    private data class Snapshot(
        val strokes: List<DrawStroke>,
        val texts: List<TextItem>,
        val measurements: List<Measurement>,
        val photo: String?
    )

    private var projectId: Long = 0L

    private val _pageId = MutableStateFlow<Long?>(null)
    /** The page that is loaded, or null while none is. */
    val pageId: StateFlow<Long?> = _pageId.asStateFlow()

    private val _strokes = MutableStateFlow<List<DrawStroke>>(emptyList())
    val strokes = _strokes.asStateFlow()

    private val _texts = MutableStateFlow<List<TextItem>>(emptyList())
    val texts = _texts.asStateFlow()

    private val _measurements = MutableStateFlow<List<Measurement>>(emptyList())
    val measurements = _measurements.asStateFlow()

    private val _photo = MutableStateFlow<String?>(null)
    /** File name of the page's photo in PhotoStore. */
    val photo = _photo.asStateFlow()

    private val _canUndo = MutableStateFlow(false)
    val canUndo = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo = _canRedo.asStateFlow()

    private val _editCount = MutableStateFlow(0)
    /** Goes up with every edit, undo and redo; lets a snackbar's Undo check nothing happened since. */
    val editCount = _editCount.asStateFlow()

    private val _importingPhoto = MutableStateFlow(false)
    val importingPhoto = _importingPhoto.asStateFlow()

    private val _photoImportFailed = MutableStateFlow(false)
    /** Set when a photo could not be read; the screen shows a message and calls [clearPhotoImportFailed]. */
    val photoImportFailed = _photoImportFailed.asStateFlow()

    private val undoStack = ArrayDeque<Snapshot>()
    private val redoStack = ArrayDeque<Snapshot>()
    private var saveJob: Job? = null
    private var dirty = false
    private var loading: Job? = null
    private var pendingPage: Long? = null

    /** Loads [pageId] (saving the page that was open first). Does nothing if it is already open. */
    fun open(pageId: Long) {
        if (pendingPage == pageId) return
        if (_pageId.value == pageId) {
            // Back to the page that is still loaded: drop a load of another page started meanwhile
            loading?.cancel()
            pendingPage = null
            return
        }
        flush()
        pendingPage = pageId
        loading?.cancel()
        loading = viewModelScope.launch {
            val page = repo.page(pageId)
            if (page == null) {
                pendingPage = null
                return@launch
            }
            val content = repo.parse(page.contentJson)
            undoStack.clear()
            redoStack.clear()
            _canUndo.value = false
            _canRedo.value = false
            projectId = page.projectId
            _strokes.value = content.strokes
            _texts.value = content.texts
            _measurements.value = content.measurements
            _photo.value = page.photoFile
            dirty = false
            _pageId.value = pageId
            pendingPage = null
        }
    }

    /** Saves now if anything changed. Called when leaving the page and when the app goes away. */
    fun flush() {
        saveJob?.cancel()
        saveJob = null
        saveNow()
    }

    private fun saveNow() {
        val id = _pageId.value ?: return
        if (!dirty) return
        dirty = false
        repo.savePage(
            id,
            projectId,
            PageContent(_strokes.value, _texts.value, _measurements.value),
            _photo.value
        )
    }

    private fun changed() {
        _editCount.value++
        dirty = true
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(SAVE_DELAY_MS)
            saveNow()
        }
    }

    private fun snapshot() = Snapshot(_strokes.value, _texts.value, _measurements.value, _photo.value)

    private fun restore(s: Snapshot) {
        _strokes.value = s.strokes
        _texts.value = s.texts
        _measurements.value = s.measurements
        _photo.value = s.photo
    }

    /** Records the current state for undo, then applies [change] and schedules a save. */
    private inline fun edit(change: () -> Unit) {
        if (_pageId.value == null) return
        undoStack.addLast(snapshot())
        if (undoStack.size > MAX_UNDO) undoStack.removeFirst()
        redoStack.clear()
        change()
        _canUndo.value = true
        _canRedo.value = false
        changed()
    }

    fun addStroke(stroke: DrawStroke) = edit { _strokes.value = _strokes.value + stroke }

    fun addText(item: TextItem) = edit { _texts.value = _texts.value + item }

    fun updateText(item: TextItem) = edit {
        _texts.value = _texts.value.map { if (it.id == item.id) item else it }
    }

    fun removeText(id: Long) = edit { _texts.value = _texts.value.filterNot { it.id == id } }

    fun addMeasurement(m: Measurement) = edit { _measurements.value = _measurements.value + m }

    fun updateMeasurement(m: Measurement) = edit {
        _measurements.value = _measurements.value.map { if (it.id == m.id) m else it }
    }

    fun removeMeasurement(id: Long) = edit {
        _measurements.value = _measurements.value.filterNot { it.id == id }
    }

    /** One eraser swipe: everything it touched goes in one undo step. */
    fun erase(strokes: Set<DrawStroke>, textIds: Set<Long>, measurementIds: Set<Long>) {
        if (strokes.isEmpty() && textIds.isEmpty() && measurementIds.isEmpty()) return
        edit {
            if (strokes.isNotEmpty()) _strokes.value = _strokes.value.filterNot { it in strokes }
            if (textIds.isNotEmpty()) _texts.value = _texts.value.filterNot { it.id in textIds }
            if (measurementIds.isNotEmpty()) {
                _measurements.value = _measurements.value.filterNot { it.id in measurementIds }
            }
        }
    }

    /** Sets or replaces (or with null removes) the page's photo. The old file stays for undo. */
    fun setPhoto(name: String?) = edit { _photo.value = name }

    /**
     * Copies a picked or captured photo into app storage and puts it on the open page. Runs in the
     * ViewModel, so rotating the phone meanwhile does not lose it.
     */
    fun importPhoto(uri: Uri) {
        val target = _pageId.value ?: return
        _importingPhoto.value = true
        viewModelScope.launch {
            val name = repo.importPhoto(uri)
            _importingPhoto.value = false
            when {
                name == null -> _photoImportFailed.value = true
                _pageId.value == target -> setPhoto(name)
            }
        }
    }

    fun clearPhotoImportFailed() {
        _photoImportFailed.value = false
    }

    /** Removes the drawing and notes but keeps the photo. */
    fun clearAnnotations() = edit {
        _strokes.value = emptyList()
        _texts.value = emptyList()
        _measurements.value = emptyList()
    }

    /** Swaps black and white ink (colored ink stays), like upstream's invert. */
    fun invert() = edit {
        fun flip(c: Color): Color {
            val max = maxOf(c.red, c.green, c.blue)
            val min = minOf(c.red, c.green, c.blue)
            return if (max - min < 0.1f) Color(1f - c.red, 1f - c.green, 1f - c.blue, c.alpha) else c
        }
        _strokes.value = _strokes.value.map { it.copy(color = flip(it.color)) }
        _texts.value = _texts.value.map { it.copy(color = flip(it.color)) }
        _measurements.value = _measurements.value.map { it.copy(argb = flip(it.color).toArgb()) }
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(snapshot())
        restore(prev)
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = true
        changed()
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(snapshot())
        restore(next)
        _canUndo.value = true
        _canRedo.value = redoStack.isNotEmpty()
        changed()
    }

    /** The photo as a `file://` URI for drawing, or null. */
    fun photoUri(name: String?): String? = PhotoStore.uriString(getApplication(), name)

    fun currentContent() = PageContent(_strokes.value, _texts.value, _measurements.value)

    override fun onCleared() {
        flush()
        super.onCleared()
    }

    private companion object {
        const val SAVE_DELAY_MS = 600L
        const val MAX_UNDO = 50
    }
}
