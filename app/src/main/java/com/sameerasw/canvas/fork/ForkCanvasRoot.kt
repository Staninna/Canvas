package com.sameerasw.canvas.fork

import android.app.Activity
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sameerasw.canvas.CanvasViewModel
import com.sameerasw.canvas.R
import com.sameerasw.canvas.fork.editor.EditorViewModel
import com.sameerasw.canvas.fork.projects.ProjectRepository
import com.sameerasw.canvas.fork.settings.ForkSettingsActivity
import com.sameerasw.canvas.fork.ui.CanvasApp
import com.sameerasw.canvas.fork.ui.projects.ProjectScreen
import com.sameerasw.canvas.fork.ui.projects.ProjectsHomeScreen
import com.sameerasw.canvas.fork.ui.theme.ForkTheme
import com.sameerasw.canvas.ui.components.sheets.AboutBottomSheet
import kotlinx.coroutines.launch

/** Where the user is: the projects overview, one project, or one page of it. */
sealed interface Screen {
    val depth: Int

    data object Home : Screen {
        override val depth = 0
    }

    data class Project(val projectId: Long) : Screen {
        override val depth = 1
    }

    data class Page(val projectId: Long, val pageId: Long) : Screen {
        override val depth = 2
    }
}

/** Saves the back stack as a flat list of longs: kind, project, page per entry. */
private val BackStackSaver = listSaver<List<Screen>, Long>(
    save = { stack ->
        stack.flatMap {
            when (it) {
                Screen.Home -> listOf(0L, 0L, 0L)
                is Screen.Project -> listOf(1L, it.projectId, 0L)
                is Screen.Page -> listOf(2L, it.projectId, it.pageId)
            }
        }
    },
    restore = { flat ->
        flat.chunked(3).map { (kind, project, page) ->
            when (kind) {
                1L -> Screen.Project(project)
                2L -> Screen.Page(project, page)
                else -> Screen.Home
            }
        }.ifEmpty { listOf(Screen.Home) }
    }
)

/** Entry point of the fork UI, called from MainActivity.setContent (the only hook into upstream). */
@Composable
fun ForkCanvasRoot(
    viewModel: CanvasViewModel,
    onRequestNotesRole: () -> Unit,
    onLaunchContentCapture: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    remember { ForkSettings.init(context) }
    val repo = remember { ProjectRepository.get(context) }
    val editor: EditorViewModel = viewModel()
    val snackbar = remember { SnackbarHostState() }

    val ready by repo.ready.collectAsState()
    val projects by repo.projects.collectAsState(initial = null)
    var stack by rememberSaveable(stateSaver = BackStackSaver) { mutableStateOf(listOf<Screen>(Screen.Home)) }
    var showAbout by remember { mutableStateOf(false) }
    var handledNoteIntent by rememberSaveable { mutableStateOf(false) }

    fun push(screen: Screen) {
        stack = stack + screen
    }

    fun pop() {
        if (stack.size > 1) stack = stack.dropLast(1)
    }

    LaunchedEffect(Unit) { repo.startup() }

    // The system's "new note" shortcut (notes role) opens a blank page in Quick notes.
    LaunchedEffect(ready) {
        if (!ready || handledNoteIntent) return@LaunchedEffect
        handledNoteIntent = true
        if ((context as? Activity)?.intent?.action == Intent.ACTION_CREATE_NOTE) {
            val (projectId, pageId) = repo.newQuickNote() ?: return@LaunchedEffect
            stack = listOf(Screen.Home, Screen.Project(projectId), Screen.Page(projectId, pageId))
        }
    }

    // Save the open page whenever the app leaves the screen.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_PAUSE) editor.flush()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    ForkTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            AnimatedContent(
                targetState = stack.last(),
                transitionSpec = {
                    val forward = targetState.depth >= initialState.depth
                    val motion = spring<Float>(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)
                    (fadeIn(tween(220, delayMillis = 60)) + scaleIn(motion, initialScale = if (forward) 0.94f else 1.04f)) togetherWith
                        (fadeOut(tween(120)) + scaleOut(motion, targetScale = if (forward) 1.04f else 0.94f))
                },
                contentKey = { it },
                label = "screens"
            ) { screen ->
                when (screen) {
                    Screen.Home -> ProjectsHomeScreen(
                        projects = if (ready) projects else null,
                        snackbar = snackbar,
                        onOpen = { push(Screen.Project(it)) },
                        onCreate = { name ->
                            scope.launch {
                                val id = repo.createProject(name)
                                if (id != null) push(Screen.Project(id))
                                else snackbar.showSnackbar(context.getString(R.string.msg_something_failed))
                            }
                        },
                        onRename = { id, name -> repo.renameProject(id, name) },
                        onSetPinned = { id, pinned -> repo.setPinned(id, pinned) },
                        onDelete = { repo.deleteProject(it) },
                        onRestore = { repo.restoreProject(it) },
                        onSettings = { context.startActivity(Intent(context, ForkSettingsActivity::class.java)) },
                        onAbout = { showAbout = true }
                    )

                    is Screen.Project -> ProjectScreen(
                        projectId = screen.projectId,
                        snackbar = snackbar,
                        onBack = { pop() },
                        onOpenPage = { push(Screen.Page(screen.projectId, it)) },
                        onProjectDeleted = { id, name ->
                            stack = listOf(Screen.Home)
                            scope.launch {
                                snackbar.currentSnackbarData?.dismiss()
                                val r = snackbar.showSnackbar(
                                    context.getString(R.string.msg_project_deleted, name),
                                    actionLabel = context.getString(R.string.action_undo),
                                    duration = SnackbarDuration.Long
                                )
                                if (r == SnackbarResult.ActionPerformed) repo.restoreProject(id)
                            }
                        }
                    )

                    is Screen.Page -> PageRoute(
                        screen = screen,
                        viewModel = viewModel,
                        editor = editor,
                        onBack = { pop() },
                        onRequestNotesRole = onRequestNotesRole,
                        onLaunchContentCapture = onLaunchContentCapture
                    )
                }
            }
            androidx.activity.compose.BackHandler(enabled = stack.size > 1 && stack.last() !is Screen.Page) { pop() }
        }

        if (showAbout) {
            AboutBottomSheet(onDismissRequest = { showAbout = false }, onToggleDeveloperMode = {})
        }
    }
}

/** Loads the page into the editor and shows it once it is there (never the previous page). */
@Composable
private fun PageRoute(
    screen: Screen.Page,
    viewModel: CanvasViewModel,
    editor: EditorViewModel,
    onBack: () -> Unit,
    onRequestNotesRole: () -> Unit,
    onLaunchContentCapture: () -> Unit
) {
    val context = LocalContext.current
    val loaded by editor.pageId.collectAsState()
    LaunchedEffect(screen.pageId) {
        // A page restored into the back stack may have been deleted meanwhile
        val page = ProjectRepository.get(context).page(screen.pageId)
        if (page == null || page.deletedAt != null) {
            onBack()
        } else {
            editor.open(screen.pageId)
        }
    }
    DisposableEffect(screen.pageId) { onDispose { editor.flush() } }
    // The editor handles back once it shows; until then back still leaves the page
    androidx.activity.compose.BackHandler(enabled = loaded != screen.pageId) { onBack() }
    Box(Modifier.fillMaxSize()) {
        if (loaded == screen.pageId) {
            androidx.compose.runtime.key(screen.pageId) {
                CanvasApp(
                    viewModel = viewModel,
                    editor = editor,
                    onBack = onBack,
                    onRequestNotesRole = onRequestNotesRole,
                    onLaunchContentCapture = onLaunchContentCapture
                )
            }
        }
    }
}
