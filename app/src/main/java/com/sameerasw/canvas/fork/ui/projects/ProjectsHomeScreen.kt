package com.sameerasw.canvas.fork.ui.projects

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.sameerasw.canvas.fork.projects.ProjectSummary
import com.sameerasw.canvas.utils.HapticUtil
import kotlinx.coroutines.launch

/**
 * The start screen: every project as a card with its cover (the first photo), newest first,
 * pinned ones on top. Tap to open, long-press (or ⋮) for rename, pin and delete.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ProjectsHomeScreen(
    projects: List<ProjectSummary>?,
    snackbar: SnackbarHostState,
    onOpen: (Long) -> Unit,
    onCreate: (String) -> Unit,
    onRename: (Long, String) -> Unit,
    onSetPinned: (Long, Boolean) -> Unit,
    onDelete: (Long) -> Unit,
    onRestore: (Long) -> Unit,
    onSettings: () -> Unit,
    onAbout: () -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val gridState = rememberLazyGridState()

    var query by rememberSaveable { mutableStateOf("") }
    var showCreate by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<ProjectSummary?>(null) }
    var actionsFor by remember { mutableStateOf<ProjectSummary?>(null) }
    var menuOpen by remember { mutableStateOf(false) }

    val visible = remember(projects, query) {
        val q = query.trim()
        projects.orEmpty().filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) }
    }
    val fabExpanded by remember { derivedStateOf { gridState.firstVisibleItemIndex == 0 } }

    fun delete(p: ProjectSummary) {
        onDelete(p.id)
        HapticUtil.performFadeOut(haptics)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar(
                context.getString(R.string.msg_project_deleted, p.name),
                actionLabel = context.getString(R.string.action_undo),
                duration = SnackbarDuration.Long
            )
            if (r == SnackbarResult.ActionPerformed) onRestore(p.id)
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.projects_title)) },
                subtitle = if (!projects.isNullOrEmpty()) {
                    { Text(pluralStringResource(R.plurals.projects_count, projects.size, projects.size)) }
                } else null,
                actions = {
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(painterResource(R.drawable.rounded_more_vert_24), stringResource(R.string.action_more))
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_settings)) },
                                leadingIcon = { Icon(painterResource(R.drawable.rounded_settings_24), null) },
                                onClick = { menuOpen = false; onSettings() }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_about)) },
                                leadingIcon = { Icon(painterResource(R.drawable.rounded_info_24), null) },
                                onClick = { menuOpen = false; onAbout() }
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
        },
        floatingActionButton = {
            if (!projects.isNullOrEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = { HapticUtil.performClick(haptics); showCreate = true },
                    expanded = fabExpanded,
                    icon = { Icon(painterResource(R.drawable.fork_add_24), null) },
                    text = { Text(stringResource(R.string.action_new_project)) }
                )
            }
        }
    ) { padding ->
        when {
            projects == null -> Box(Modifier.fillMaxSize().padding(padding))
            projects.isEmpty() -> EmptyProjects(
                modifier = Modifier.fillMaxSize().padding(padding),
                onCreate = { showCreate = true }
            )

            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 160.dp),
                state = gridState,
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = padding.calculateTopPadding() + 4.dp,
                    bottom = padding.calculateBottomPadding() + 96.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (projects.size >= 4 || query.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "search") {
                        SearchField(query, onQueryChange = { query = it })
                    }
                }
                items(visible, key = { it.id }) { p ->
                    ProjectCard(
                        project = p,
                        onClick = { onOpen(p.id) },
                        onLongClick = {
                            HapticUtil.performToggleOn(haptics)
                            actionsFor = p
                        },
                        modifier = Modifier.animateItem()
                    )
                }
                if (visible.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "no_results") {
                        Text(
                            stringResource(R.string.projects_no_results, query.trim()),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(32.dp)
                        )
                    }
                }
            }
        }
    }

    if (showCreate) {
        NameDialog(
            icon = R.drawable.fork_folder_24,
            title = stringResource(R.string.new_project_title),
            initial = "",
            placeholder = stringResource(R.string.new_project_hint),
            confirmLabel = stringResource(R.string.action_create),
            onConfirm = { showCreate = false; onCreate(it) },
            onDismiss = { showCreate = false }
        )
    }

    renaming?.let { p ->
        NameDialog(
            icon = R.drawable.rounded_edit_24,
            title = stringResource(R.string.rename_project_title),
            initial = p.name,
            placeholder = stringResource(R.string.new_project_hint),
            confirmLabel = stringResource(R.string.action_save),
            onConfirm = { renaming = null; onRename(p.id, it) },
            onDismiss = { renaming = null }
        )
    }

    actionsFor?.let { p ->
        ActionSheet(
            title = p.name,
            subtitle = pluralStringResource(R.plurals.pages_count, p.pageCount, p.pageCount),
            actions = listOf(
                SheetAction(R.drawable.rounded_edit_24, R.string.action_rename) { renaming = p },
                SheetAction(
                    R.drawable.fork_push_pin_24,
                    if (p.pinned) R.string.action_unpin else R.string.action_pin
                ) { onSetPinned(p.id, !p.pinned) },
                SheetAction(R.drawable.rounded_delete_24, R.string.action_delete_project, destructive = true) { delete(p) }
            ),
            onDismiss = { actionsFor = null }
        )
    }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
    TextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text(stringResource(R.string.projects_search_hint)) },
        leadingIcon = { Icon(painterResource(R.drawable.fork_search_24), null) },
        trailingIcon = {
            AnimatedVisibility(query.isNotEmpty(), enter = fadeIn(), exit = fadeOut()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(painterResource(R.drawable.fork_close_24), stringResource(R.string.action_clear_search))
                }
            }
        },
        singleLine = true,
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
            unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProjectCard(
    project: ProjectSummary,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (tint, onTint) = projectTint(project.colorIndex)
    val justNow = stringResource(R.string.time_just_now)
    val meta = pluralStringResource(R.plurals.pages_count, project.pageCount, project.pageCount) +
        " · " + relativeTime(project.updatedAt, justNow)
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics { contentDescription = "${project.name}, $meta" }
    ) {
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(18.dp))
            ) {
                if (project.coverPageId != null) {
                    PageThumbnail(
                        pageId = project.coverPageId,
                        updatedAt = project.coverUpdatedAt,
                        placeholderIcon = R.drawable.fork_folder_24,
                        placeholderColor = tint,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Surface(color = tint, contentColor = onTint, modifier = Modifier.fillMaxSize()) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                project.name.trim().take(1).uppercase(),
                                style = MaterialTheme.typography.displayMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                if (project.pinned) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(28.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.fork_push_pin_24), stringResource(R.string.cd_pinned), Modifier.size(16.dp))
                        }
                    }
                }
            }
            Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 14.dp)) {
                Text(
                    project.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun EmptyProjects(modifier: Modifier, onCreate: () -> Unit) {
    Box(modifier.padding(32.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.widthIn(max = 360.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(40.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(120.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.fork_folder_24), null, Modifier.size(56.dp))
                }
            }
            Spacer(Modifier.height(24.dp))
            Text(
                stringResource(R.string.projects_empty_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.projects_empty_message),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onCreate, contentPadding = PaddingValues(horizontal = 28.dp, vertical = 16.dp)) {
                Icon(painterResource(R.drawable.fork_add_24), null, Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.action_new_project))
            }
        }
    }
}
