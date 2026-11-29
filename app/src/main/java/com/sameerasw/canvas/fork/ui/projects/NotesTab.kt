package com.sameerasw.canvas.fork.ui.projects

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.text.format.DateUtils
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.sameerasw.canvas.R
import com.sameerasw.canvas.fork.projects.CheckItem
import com.sameerasw.canvas.fork.projects.ProjectNotes
import com.sameerasw.canvas.fork.projects.ProjectRepository
import com.sameerasw.canvas.utils.HapticUtil
import kotlinx.coroutines.delay

/**
 * The project's notebook: a checklist for what to do and what to get, free notes, and a log of
 * what was done when. Every change is saved on its own; typing is saved after a short pause and
 * when leaving.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NotesTab(
    projectId: Long,
    projectName: String,
    padding: PaddingValues,
    onMessage: (text: String, undo: (() -> Unit)?) -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val repo = remember { ProjectRepository.get(context) }

    // Read once, then this screen owns the notebook while it is open (so the database never
    // writes back over what is being typed)
    var notes by remember(projectId) { mutableStateOf<ProjectNotes?>(null) }
    var saved by remember(projectId) { mutableStateOf<ProjectNotes?>(null) }
    LaunchedEffect(projectId) {
        val loaded = repo.notesNow(projectId)
        notes = loaded
        saved = loaded
    }
    val current = notes ?: return

    fun persist() {
        val n = notes ?: return
        if (n != saved) {
            repo.saveNotes(projectId, n)
            saved = n
        }
    }

    fun change(n: ProjectNotes) {
        notes = n
        persist()
    }

    /** Applies [f] to the latest notebook (not the one from the last composition). */
    fun edit(f: (ProjectNotes) -> ProjectNotes) {
        notes?.let { change(f(it)) }
    }

    /** Like [edit], with a message whose Undo works as long as nothing else changed since. */
    fun editUndoable(message: String, f: (ProjectNotes) -> ProjectNotes) {
        val before = notes ?: return
        val after = f(before)
        change(after)
        onMessage(message) { if (notes == after) change(before) }
    }

    // Typed notes: saved after a short pause, and whenever the screen goes away or pauses
    LaunchedEffect(current.text) {
        delay(600)
        persist()
    }
    val persistNow by rememberUpdatedState({ persist() })
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) persistNow() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            persistNow()
        }
    }

    var renaming by remember { mutableStateOf<CheckItem?>(null) }
    val itemDeleted = stringResource(R.string.msg_todo_deleted)
    val logDeleted = stringResource(R.string.msg_log_deleted)
    val doneCleared = stringResource(R.string.msg_done_cleared)

    LazyColumn(
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = padding.calculateTopPadding() + 12.dp,
            bottom = padding.calculateBottomPadding() + 32.dp
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // ---- Checklist ----
        item(key = "checklist") {
            Section(
                icon = R.drawable.fork_checklist_24,
                title = stringResource(R.string.notes_checklist_title),
                trailing = {
                    if (current.checklist.any { it.done }) {
                        TextButton(onClick = { editUndoable(doneCleared) { it.withoutDone() } }) { Text(stringResource(R.string.action_clear_done)) }
                    }
                }
            ) {
                if (current.checklist.isNotEmpty()) {
                    val done = current.checklist.size - current.openCount
                    Text(
                        stringResource(R.string.notes_progress, done, current.checklist.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { done.toFloat() / current.checklist.size },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Column(Modifier.animateContentSize()) {
                    current.sortedChecklist.forEach { item ->
                        CheckRow(
                            item = item,
                            onToggle = {
                                HapticUtil.performClick(haptics)
                                edit { it.toggled(item.id) }
                            },
                            onEdit = { renaming = item },
                            onDelete = { editUndoable(itemDeleted) { it.minusItem(item.id) } }
                        )
                    }
                }
                AddField(
                    placeholder = stringResource(R.string.notes_add_item),
                    onAdd = { text ->
                        // Pasting a list adds one item per line
                        edit { it.plusItems(text.lines()) }
                    }
                )
                // Quick start: common items not on the list yet, while the list is short
                val have = current.checklist.map { it.text.lowercase() }.toSet()
                val suggestions = stringArrayResource(R.array.notes_checklist_suggestions).filter { it.lowercase() !in have }
                if (current.checklist.size < SUGGEST_UNTIL && suggestions.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.notes_suggestions),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        suggestions.forEach { s ->
                            AssistChip(
                                onClick = { HapticUtil.performClick(haptics); edit { it.plusItems(listOf(s)) } },
                                label = { Text(s) },
                                leadingIcon = { Icon(painterResource(R.drawable.fork_add_24), null, Modifier.size(18.dp)) }
                            )
                        }
                    }
                }
            }
        }

        // ---- Free notes ----
        item(key = "notes") {
            Section(icon = R.drawable.rounded_edit_24, title = stringResource(R.string.notes_text_title)) {
                OutlinedTextField(
                    value = current.text,
                    onValueChange = { notes = current.copy(text = it) },
                    placeholder = { Text(stringResource(R.string.notes_text_hint)) },
                    minLines = 4,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // ---- Log ----
        item(key = "log") {
            Section(icon = R.drawable.fork_history_24, title = stringResource(R.string.notes_log_title)) {
                AddField(
                    placeholder = stringResource(R.string.notes_log_hint),
                    multiLine = true,
                    onAdd = { text -> edit { it.plusLog(text, System.currentTimeMillis()) } }
                )
                if (current.log.isEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.notes_log_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(Modifier.animateContentSize()) {
                    current.sortedLog.forEach { entry ->
                        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.Top) {
                            Column(Modifier.weight(1f).padding(top = 4.dp)) {
                                Text(
                                    logTime(context, entry.time),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(entry.text, style = MaterialTheme.typography.bodyLarge)
                            }
                            IconButton(onClick = { editUndoable(logDeleted) { it.minusLog(entry.id) } }) {
                                Icon(
                                    painterResource(R.drawable.fork_close_24),
                                    stringResource(R.string.action_delete),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // ---- Copy / share everything ----
        if (!current.isEmpty) {
            item(key = "share") {
                val checklistTitle = stringResource(R.string.notes_checklist_title)
                val notesTitle = stringResource(R.string.notes_text_title)
                val logTitle = stringResource(R.string.notes_log_title)
                fun text() = current.toText(projectName, checklistTitle, notesTitle, logTitle) { logTime(context, it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText(projectName, text()))
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                                onMessage(context.getString(R.string.msg_notes_copied), null)
                            }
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
                                putExtra(Intent.EXTRA_TEXT, text())
                            }
                            try {
                                context.startActivity(Intent.createChooser(send, context.getString(R.string.action_share)))
                            } catch (e: Exception) {
                                onMessage(context.getString(R.string.msg_no_app), null)
                            }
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
        }
    }

    renaming?.let { item ->
        NameDialog(
            icon = R.drawable.fork_checklist_24,
            title = stringResource(R.string.notes_edit_item),
            initial = item.text,
            placeholder = stringResource(R.string.notes_add_item),
            confirmLabel = stringResource(R.string.action_save),
            onConfirm = { text -> edit { it.renamedItem(item.id, text) }; renaming = null },
            onDismiss = { renaming = null }
        )
    }
}

/** Quick-start suggestions show until the checklist has this many items. */
private const val SUGGEST_UNTIL = 6

/** "Today, 14:05", "Yesterday, 09:12", "Tue 12 Nov, 18:30" in the user's language. */
private fun logTime(context: Context, time: Long): String {
    val day = when {
        DateUtils.isToday(time) -> context.getString(R.string.time_today)
        DateUtils.isToday(time + DateUtils.DAY_IN_MILLIS) -> context.getString(R.string.time_yesterday)
        else -> DateUtils.formatDateTime(
            context, time,
            DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
        )
    }
    return day + ", " + DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_TIME)
}

@Composable
private fun Section(
    icon: Int,
    title: String,
    trailing: @Composable () -> Unit = {},
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Icon(painterResource(icon), null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                trailing()
            }
            Column(Modifier.padding(end = 8.dp)) { content() }
        }
    }
}

@Composable
private fun CheckRow(item: CheckItem, onToggle: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Checkbox(checked = item.done, onCheckedChange = { onToggle() })
        Text(
            item.text,
            style = MaterialTheme.typography.bodyLarge,
            textDecoration = if (item.done) TextDecoration.LineThrough else null,
            color = if (item.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .weight(1f)
                .alpha(if (item.done) 0.7f else 1f)
                .clickable(role = Role.Button, onClickLabel = stringResource(R.string.action_edit), onClick = onEdit)
                .padding(vertical = 10.dp, horizontal = 4.dp)
        )
        IconButton(onClick = onDelete) {
            Icon(
                painterResource(R.drawable.fork_close_24),
                stringResource(R.string.action_delete),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** A text field with an add button; Enter (or the button) adds and clears it. */
@Composable
private fun AddField(placeholder: String, multiLine: Boolean = false, onAdd: (String) -> Unit) {
    val haptics = LocalHapticFeedback.current
    var text by rememberSaveable { mutableStateOf("") }
    fun add() {
        if (text.isBlank()) return
        HapticUtil.performClick(haptics)
        onAdd(text)
        text = ""
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text(placeholder) },
            singleLine = !multiLine,
            maxLines = if (multiLine) 4 else 1,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = if (multiLine) ImeAction.Default else ImeAction.Done
            ),
            keyboardActions = KeyboardActions(onDone = { add() }),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        FilledTonalIconButton(onClick = { add() }, enabled = text.isNotBlank(), modifier = Modifier.size(48.dp)) {
            Icon(painterResource(R.drawable.fork_add_24), stringResource(R.string.action_add))
        }
    }
}
