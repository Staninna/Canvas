package com.sameerasw.canvas.fork.ui.projects

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sameerasw.canvas.R
import com.sameerasw.canvas.fork.projects.Measurement
import com.sameerasw.canvas.fork.projects.PageEntity
import com.sameerasw.canvas.fork.projects.PhotoStore
import com.sameerasw.canvas.fork.projects.ProjectRepository
import com.sameerasw.canvas.fork.ui.safeLaunch
import com.sameerasw.canvas.utils.HapticUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_PICK = 30

/**
 * One project: its pages as a grid of thumbnails, and every measurement noted on them in a
 * second tab, ready to copy. New pages come from the camera, the photo picker (several at once)
 * or start blank.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ProjectScreen(
    projectId: Long,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onOpenPage: (Long) -> Unit,
    onProjectDeleted: (id: Long, name: String) -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val repo = remember { ProjectRepository.get(context) }
    val project by remember(projectId) { repo.project(projectId) }.collectAsState(initial = null)
    val pages by remember(projectId) { repo.pages(projectId) }.collectAsState(initial = null)
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val gridState = rememberLazyGridState()

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showAdd by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var renamingProject by remember { mutableStateOf(false) }
    var renamingPage by remember { mutableStateOf<PageEntity?>(null) }
    var pageActions by remember { mutableStateOf<PageEntity?>(null) }

    // Page JSON holds every stroke point: parse it off the main thread
    val measurementsByPage by produceState(initialValue = emptyList<Pair<PageEntity, List<Measurement>>>(), pages) {
        val list = pages ?: return@produceState
        // Lines (drawn with the line tool) are not measurements
        value = withContext(Dispatchers.Default) { list.map { it to repo.parse(it.contentJson).measurements.filterNot { m -> m.isLine } } }
    }
    val measurementCounts = remember(measurementsByPage) { measurementsByPage.associate { it.first.id to it.second.size } }
    val fabExpanded by remember { derivedStateOf { gridState.firstVisibleItemIndex == 0 } }

    fun message(text: String, undo: (() -> Unit)? = null) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                message = text,
                actionLabel = if (undo != null) context.getString(R.string.action_undo) else null,
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) undo?.invoke()
        }
    }

    // Open to-dos, for the Notes tab's label
    val openTodos by remember(projectId) { repo.notes(projectId) }.collectAsState(initial = null)

    fun addPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        busy = true
        scope.launch {
            val ids = repo.addPhotoPages(projectId, uris)
            busy = false
            when {
                ids.isEmpty() -> message(context.getString(R.string.msg_photo_failed))
                ids.size == 1 -> onOpenPage(ids.first())
                else -> {
                    if (ids.size < uris.size) message(context.getString(R.string.msg_some_photos_failed))
                    tab = 0
                }
            }
        }
    }

    var cameraTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val target = cameraTarget
        cameraTarget = null
        if (ok && target != null) addPhotos(listOf(Uri.parse(target)))
    }
    val pickPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICK)) { uris ->
        addPhotos(uris)
    }
    val pickPhotosOnePage = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICK)) { uris ->
        if (uris.isNotEmpty()) {
            busy = true
            scope.launch {
                val id = repo.addPhotosAsOnePage(projectId, uris)
                busy = false
                if (id != null) onOpenPage(id) else message(context.getString(R.string.msg_photo_failed))
            }
        }
    }
    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                val id = repo.importCanvasFile(projectId, uri)
                busy = false
                if (id != null) onOpenPage(id) else message(context.getString(R.string.msg_import_failed))
            }
        }
    }

    fun launchCamera() {
        try {
            val target = PhotoStore.newCameraTarget(context)
            cameraTarget = target.toString()
            takePhoto.launch(target)
        } catch (_: Exception) {
            message(context.getString(R.string.msg_no_camera))
        }
    }

    fun deletePage(p: PageEntity) {
        repo.deletePage(p.id)
        HapticUtil.performFadeOut(haptics)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar(
                context.getString(R.string.msg_page_deleted, p.title),
                actionLabel = context.getString(R.string.action_undo),
                duration = SnackbarDuration.Long
            )
            if (r == SnackbarResult.ActionPerformed) repo.restorePage(p.id)
        }
    }

    val name = project?.name.orEmpty()
    val justNow = stringResource(R.string.time_just_now)

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Column {
                LargeFlexibleTopAppBar(
                    title = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    subtitle = project?.let { p ->
                        {
                            val count = pages?.size ?: 0
                            Text(
                                pluralStringResource(R.plurals.pages_count, count, count) + " · " +
                                    stringResource(R.string.edited_time, relativeTime(p.updatedAt, justNow))
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(painterResource(R.drawable.rounded_arrow_back_ios_new_24), stringResource(R.string.cd_back))
                        }
                    },
                    actions = {
                        if (busy) LoadingIndicator(Modifier.size(36.dp))
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(painterResource(R.drawable.rounded_more_vert_24), stringResource(R.string.action_more))
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_rename)) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_edit_24), null) },
                                    onClick = { menuOpen = false; renamingProject = true }
                                )
                                project?.let { p ->
                                    DropdownMenuItem(
                                        text = { Text(stringResource(if (p.pinned) R.string.action_unpin else R.string.action_pin)) },
                                        leadingIcon = { Icon(painterResource(R.drawable.fork_push_pin_24), null) },
                                        onClick = { menuOpen = false; repo.setPinned(p.id, !p.pinned) }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_import_canvas_file)) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_download_24), null) },
                                    onClick = {
                                        menuOpen = false
                                        importFile.safeLaunch(arrayOf("application/octet-stream", "application/zip", "*/*")) {
                                            message(context.getString(R.string.msg_no_app))
                                        }
                                    }
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = {
                                        Text(stringResource(R.string.action_delete_project), color = MaterialTheme.colorScheme.error)
                                    },
                                    leadingIcon = {
                                        Icon(painterResource(R.drawable.rounded_delete_24), null, tint = MaterialTheme.colorScheme.error)
                                    },
                                    onClick = {
                                        menuOpen = false
                                        repo.deleteProject(projectId)
                                        onProjectDeleted(projectId, name)
                                    }
                                )
                            }
                        }
                    },
                    scrollBehavior = scrollBehavior,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                )
                // Scrolls instead of cutting labels off on narrow screens
                PrimaryScrollableTabRow(
                    selectedTabIndex = tab,
                    containerColor = MaterialTheme.colorScheme.surface,
                    edgePadding = 16.dp
                ) {
                    Tab(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        text = { Text(stringResource(R.string.tab_pages_plain), maxLines = 1) }
                    )
                    Tab(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        text = { Text(stringResource(R.string.tab_measurements_plain), maxLines = 1) }
                    )
                    Tab(
                        selected = tab == 2,
                        onClick = { tab = 2 },
                        text = {
                            val open = openTodos?.openCount ?: 0
                            Text(
                                if (open > 0) stringResource(R.string.tab_notes_open, open) else stringResource(R.string.tab_notes),
                                maxLines = 1
                            )
                        }
                    )
                }
            }
        },
        floatingActionButton = {
            if (tab == 0 && !pages.isNullOrEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = { HapticUtil.performClick(haptics); showAdd = true },
                    expanded = fabExpanded,
                    icon = { Icon(painterResource(R.drawable.fork_add_photo_24), null) },
                    text = { Text(stringResource(R.string.action_add_page)) }
                )
            }
        }
    ) { padding ->
        val list = pages
        when {
            list == null -> Box(Modifier.fillMaxSize().padding(padding))
            tab == 0 && list.isEmpty() -> EmptyPages(
                modifier = Modifier.fillMaxSize().padding(padding),
                onCamera = { launchCamera() },
                onGallery = { pickPhotos.safeLaunch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) {
                    message(context.getString(R.string.msg_no_app))
                } },
                onBlank = { scope.launch { repo.addBlankPage(projectId)?.let(onOpenPage) ?: message(context.getString(R.string.msg_something_failed)) } }
            )

            tab == 0 -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 150.dp),
                state = gridState,
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = padding.calculateTopPadding() + 12.dp,
                    bottom = padding.calculateBottomPadding() + 96.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                // The grid shows at once; measurement badges fill in when parsed
                items(list, key = { it.id }) { page ->
                    PageCard(
                        page = page,
                        measurementCount = measurementCounts[page.id] ?: 0,
                        onClick = { onOpenPage(page.id) },
                        onLongClick = {
                            HapticUtil.performToggleOn(haptics)
                            pageActions = page
                        },
                        modifier = Modifier.animateItem()
                    )
                }
            }

            tab == 2 -> NotesTab(
                projectId = projectId,
                projectName = name,
                padding = padding,
                onMessage = { text, undo -> message(text, undo) }
            )

            else -> MeasurementsTab(
                projectName = name,
                groups = measurementsByPage.filter { it.second.isNotEmpty() },
                padding = padding,
                onOpenPage = onOpenPage,
                onCopied = { message(context.getString(R.string.msg_measurements_copied)) }
            )
        }
    }

    if (showAdd) {
        ActionSheet(
            title = stringResource(R.string.add_page_title),
            actions = listOf(
                SheetAction(
                    R.drawable.fork_photo_camera_24,
                    R.string.action_take_photo,
                    description = stringResource(R.string.add_page_camera_desc)
                ) { launchCamera() },
                SheetAction(
                    R.drawable.fork_photo_library_24,
                    R.string.action_choose_photos,
                    description = stringResource(R.string.add_page_gallery_desc)
                ) { pickPhotos.safeLaunch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) {
                    message(context.getString(R.string.msg_no_app))
                } },
                SheetAction(
                    R.drawable.fork_add_photo_24,
                    R.string.action_photos_one_page,
                    description = stringResource(R.string.add_page_one_page_desc)
                ) {
                    pickPhotosOnePage.safeLaunch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) {
                        message(context.getString(R.string.msg_no_app))
                    }
                },
                SheetAction(
                    R.drawable.fork_blank_page_24,
                    R.string.action_blank_page,
                    description = stringResource(R.string.add_page_blank_desc)
                ) { scope.launch { repo.addBlankPage(projectId)?.let(onOpenPage) ?: message(context.getString(R.string.msg_something_failed)) } }
            ),
            onDismiss = { showAdd = false }
        )
    }

    if (renamingProject) {
        NameDialog(
            icon = R.drawable.rounded_edit_24,
            title = stringResource(R.string.rename_project_title),
            initial = name,
            placeholder = stringResource(R.string.new_project_hint),
            confirmLabel = stringResource(R.string.action_save),
            onConfirm = { renamingProject = false; repo.renameProject(projectId, it) },
            onDismiss = { renamingProject = false }
        )
    }

    renamingPage?.let { p ->
        NameDialog(
            icon = R.drawable.rounded_edit_24,
            title = stringResource(R.string.rename_page_title),
            initial = p.title,
            placeholder = stringResource(R.string.rename_page_hint),
            confirmLabel = stringResource(R.string.action_save),
            onConfirm = { renamingPage = null; repo.renamePage(p.id, it) },
            onDismiss = { renamingPage = null }
        )
    }

    pageActions?.let { p ->
        val index = pages.orEmpty().indexOfFirst { it.id == p.id }
        val last = pages.orEmpty().lastIndex
        ActionSheet(
            title = p.title,
            actions = buildList {
                add(SheetAction(R.drawable.rounded_edit_24, R.string.action_rename) { renamingPage = p })
                if (index > 0) add(SheetAction(R.drawable.rounded_arrow_back_ios_new_24, R.string.action_move_earlier) {
                    repo.movePage(projectId, p.id, -1)
                })
                if (index in 0 until last) add(SheetAction(R.drawable.rounded_arrow_forward_ios_24, R.string.action_move_later) {
                    repo.movePage(projectId, p.id, 1)
                })
                add(SheetAction(R.drawable.rounded_delete_24, R.string.action_delete_page, destructive = true) { deletePage(p) })
            },
            onDismiss = { pageActions = null }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PageCard(
    page: PageEntity,
    measurementCount: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics { contentDescription = page.title }
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .clip(RoundedCornerShape(20.dp))
        ) {
            PageThumbnail(
                pageId = page.id,
                updatedAt = page.updatedAt,
                page = page,
                placeholderIcon = if (page.photoFile != null) R.drawable.rounded_image_24 else R.drawable.fork_blank_page_24,
                // Whole page visible: pages with photos side by side are wide
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
            if (measurementCount > 0) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.92f),
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(painterResource(R.drawable.fork_straighten_24), null, Modifier.size(14.dp))
                        Spacer(Modifier.size(4.dp))
                        Text(measurementCount.toString(), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        Text(
            page.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 4.dp)
        )
    }
}

@Composable
private fun EmptyPages(modifier: Modifier, onCamera: () -> Unit, onGallery: () -> Unit, onBlank: () -> Unit) {
    Box(modifier.padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.widthIn(max = 420.dp)
        ) {
            Text(
                stringResource(R.string.pages_empty_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.pages_empty_message),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(28.dp))
            BigChoice(R.drawable.fork_photo_camera_24, R.string.action_take_photo, R.string.add_page_camera_desc, primary = true, onClick = onCamera)
            Spacer(Modifier.height(12.dp))
            BigChoice(R.drawable.fork_photo_library_24, R.string.action_choose_photos, R.string.add_page_gallery_desc, onClick = onGallery)
            Spacer(Modifier.height(12.dp))
            BigChoice(R.drawable.fork_blank_page_24, R.string.action_blank_page, R.string.add_page_blank_desc, onClick = onBlank)
        }
    }
}

@Composable
private fun BigChoice(icon: Int, title: Int, desc: Int, primary: Boolean = false, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = if (primary) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (primary) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null, Modifier.size(28.dp))
            Spacer(Modifier.size(16.dp))
            Column {
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(desc), style = MaterialTheme.typography.bodyMedium, color = androidx.compose.material3.LocalContentColor.current.copy(alpha = 0.75f))
            }
        }
    }
}

@Composable
private fun MeasurementsTab(
    projectName: String,
    groups: List<Pair<PageEntity, List<Measurement>>>,
    padding: PaddingValues,
    onOpenPage: (Long) -> Unit,
    onCopied: () -> Unit
) {
    val context = LocalContext.current
    if (groups.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 360.dp)) {
                Surface(
                    shape = RoundedCornerShape(32.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.size(96.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.fork_straighten_24), null, Modifier.size(44.dp))
                    }
                }
                Spacer(Modifier.height(20.dp))
                Text(
                    stringResource(R.string.measurements_empty_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.measurements_empty_message),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
        return
    }
    val summary = remember(projectName, groups) { measurementsText(context, projectName, groups) }
    LazyColumn(
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = padding.calculateTopPadding() + 12.dp,
            bottom = padding.calculateBottomPadding() + 32.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "actions") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText(projectName, summary))
                        // Android 13+ shows its own confirmation
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) onCopied()
                    },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 14.dp)
                ) {
                    Icon(painterResource(R.drawable.fork_content_copy_24), null, Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.action_copy_all))
                }
                OutlinedButton(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, projectName)
                            putExtra(Intent.EXTRA_TEXT, summary)
                        }
                        context.startActivity(Intent.createChooser(send, context.getString(R.string.action_share)))
                    },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 14.dp)
                ) {
                    Icon(painterResource(R.drawable.rounded_ios_share_24), null, Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.action_share))
                }
            }
        }
        items(groups, key = { it.first.id }) { (page, ms) ->
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onOpenPage(page.id) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PageThumbnail(
                            pageId = page.id,
                            updatedAt = page.updatedAt,
                            page = page,
                            placeholderIcon = R.drawable.rounded_image_24,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Spacer(Modifier.size(12.dp))
                        Text(
                            page.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            painterResource(R.drawable.rounded_arrow_forward_ios_24),
                            stringResource(R.string.cd_open_page),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    ms.forEachIndexed { i, m ->
                        if (i > 0) HorizontalDivider(Modifier.padding(start = 44.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onOpenPage(page.id) }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(m.color)
                            )
                            Spacer(Modifier.size(16.dp))
                            Text(
                                m.label.ifBlank { stringResource(R.string.measurement_unnamed) },
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (m.label.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                m.valueText.ifEmpty { "—" },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}

/** Plain-text list of a project's measurements, page by page, for copying or sending. */
private fun measurementsText(context: Context, projectName: String, groups: List<Pair<PageEntity, List<Measurement>>>): String =
    buildString {
        append(projectName).append('\n')
        groups.forEach { (page, ms) ->
            append('\n').append(page.title).append('\n')
            ms.forEach { m ->
                val name = m.label.ifBlank { context.getString(R.string.measurement_unnamed) }
                append("• ").append(name)
                if (m.valueText.isNotEmpty()) append(": ").append(m.valueText)
                append('\n')
            }
        }
    }.trimEnd()
