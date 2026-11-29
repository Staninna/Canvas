package com.sameerasw.canvas.fork.ui.chrome

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sameerasw.canvas.R
import com.sameerasw.canvas.fork.projects.Layer
import com.sameerasw.canvas.fork.ui.projects.NameDialog
import com.sameerasw.canvas.utils.HapticUtil

/** A layer's name as shown: its own, or "Layer N" (stable, from its id) when it has none. */
@Composable
fun layerName(layer: Layer): String =
    layer.name.ifBlank { stringResource(R.string.layer_default_name, (layer.id + 1L).toInt()) }

/**
 * The page's layers, top first like a stack of sheets: tap one to draw on it, the eye hides it,
 * the lock keeps it from being changed. Photos are the bottom sheet with their own eye and lock.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LayersSheet(
    layers: List<Layer>,
    activeLayer: Long,
    itemCount: (Long) -> Int,
    photoCount: Int,
    photosHidden: Boolean,
    photosLocked: Boolean,
    onActivate: (Long) -> Unit,
    onAdd: () -> Unit,
    onRename: (Long, String) -> Unit,
    onMove: (Long, Int) -> Unit,
    onDelete: (Long) -> Unit,
    onHidden: (Long, Boolean) -> Unit,
    onLocked: (Long, Boolean) -> Unit,
    onPhotosHidden: (Boolean) -> Unit,
    onPhotosLocked: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var renaming by remember { mutableStateOf<Layer?>(null) }
    var confirmDelete by remember { mutableStateOf<Layer?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.layers_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(onClick = { HapticUtil.performClick(haptics); onAdd() }) {
                    Icon(painterResource(R.drawable.fork_add_24), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.layers_add))
                }
            }
            Text(
                stringResource(R.string.layers_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp)
            )

            Column(
                Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Top of the stack first
                val topFirst = layers.asReversed()
                topFirst.forEachIndexed { i, layer ->
                    val active = layer.id == activeLayer
                    val count = itemCount(layer.id)
                    LayerRow(
                        title = layerName(layer),
                        subtitle = when {
                            active && layer.hidden -> stringResource(R.string.layer_active_hidden)
                            active && layer.locked -> stringResource(R.string.layer_active_locked)
                            active -> stringResource(R.string.layer_drawing_here) + " · " +
                                pluralStringResource(R.plurals.layer_items, count, count)
                            else -> pluralStringResource(R.plurals.layer_items, count, count)
                        },
                        active = active,
                        hidden = layer.hidden,
                        locked = layer.locked,
                        onClick = { HapticUtil.performClick(haptics); onActivate(layer.id) },
                        onHidden = { onHidden(layer.id, it) },
                        onLocked = { onLocked(layer.id, it) },
                        menu = { close ->
                            MenuEntry(R.drawable.rounded_edit_24, R.string.layer_rename) { close(); renaming = layer }
                            if (i > 0) {
                                MenuEntry(R.drawable.fork_arrow_upward_24, R.string.layer_move_up) { close(); onMove(layer.id, 1) }
                            }
                            if (i < topFirst.lastIndex) {
                                MenuEntry(R.drawable.fork_arrow_downward_24, R.string.layer_move_down) { close(); onMove(layer.id, -1) }
                            }
                            if (layers.size > 1) {
                                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                MenuEntry(R.drawable.rounded_delete_24, R.string.layer_delete, destructive = true) {
                                    close()
                                    if (count == 0) onDelete(layer.id) else confirmDelete = layer
                                }
                            }
                        }
                    )
                }
                if (photoCount > 0) {
                    HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                    LayerRow(
                        title = stringResource(R.string.layer_photos),
                        subtitle = pluralStringResource(R.plurals.layer_photo_count, photoCount, photoCount),
                        active = false,
                        hidden = photosHidden,
                        locked = photosLocked,
                        onClick = null,
                        onHidden = onPhotosHidden,
                        onLocked = onPhotosLocked,
                        leading = R.drawable.fork_photo_library_24,
                        menu = null
                    )
                }
            }
        }
    }

    renaming?.let { layer ->
        NameDialog(
            icon = R.drawable.fork_layers_24,
            title = stringResource(R.string.layer_rename_title),
            initial = layerName(layer),
            placeholder = stringResource(R.string.layer_name_hint),
            confirmLabel = stringResource(R.string.action_rename),
            onConfirm = { onRename(layer.id, it); renaming = null },
            onDismiss = { renaming = null }
        )
    }

    confirmDelete?.let { layer ->
        val count = itemCount(layer.id)
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            icon = { Icon(painterResource(R.drawable.rounded_delete_24), null) },
            title = { Text(stringResource(R.string.layer_delete)) },
            text = {
                Text(stringResource(R.string.layer_delete_message, layerName(layer), pluralStringResource(R.plurals.layer_items, count, count)))
            },
            confirmButton = {
                TextButton(onClick = { onDelete(layer.id); confirmDelete = null }) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text(stringResource(android.R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun LayerRow(
    title: String,
    subtitle: String,
    active: Boolean,
    hidden: Boolean,
    locked: Boolean,
    onClick: (() -> Unit)?,
    onHidden: (Boolean) -> Unit,
    onLocked: (Boolean) -> Unit,
    menu: (@Composable (close: () -> Unit) -> Unit)?,
    @DrawableRes leading: Int = R.drawable.fork_layers_24
) {
    val haptics = LocalHapticFeedback.current
    val background by animateColorAsState(
        if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        label = "layerRow"
    )
    val content = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(background)
            .then(if (onClick != null) Modifier.clickable(role = Role.RadioButton, onClick = onClick) else Modifier)
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
            Icon(painterResource(leading), null, Modifier.size(22.dp), tint = content)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).alpha(if (hidden) 0.55f else 1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (active) content.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = { HapticUtil.performClick(haptics); onHidden(!hidden) }) {
            Icon(
                painterResource(if (hidden) R.drawable.fork_visibility_off_24 else R.drawable.fork_visibility_24),
                stringResource(if (hidden) R.string.layer_show else R.string.layer_hide),
                tint = if (hidden) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f) else content
            )
        }
        IconButton(onClick = { HapticUtil.performClick(haptics); onLocked(!locked) }) {
            Icon(
                painterResource(if (locked) R.drawable.fork_lock_24 else R.drawable.fork_lock_open_24),
                stringResource(if (locked) R.string.layer_unlock else R.string.layer_lock),
                tint = if (locked) MaterialTheme.colorScheme.primary else content.copy(alpha = 0.6f)
            )
        }
        if (menu != null) {
            var open by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { HapticUtil.performClick(haptics); open = true }) {
                    Icon(painterResource(R.drawable.rounded_more_vert_24), stringResource(R.string.layer_options), tint = content)
                }
                DropdownMenu(
                    expanded = open,
                    onDismissRequest = { open = false },
                    shape = MaterialTheme.shapes.large,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    menu { open = false }
                }
            }
        } else {
            Spacer(Modifier.width(48.dp))
        }
    }
}

@Composable
private fun MenuEntry(@DrawableRes icon: Int, label: Int, destructive: Boolean = false, onClick: () -> Unit) {
    val color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    DropdownMenuItem(
        text = { Text(stringResource(label), color = color) },
        leadingIcon = { Icon(painterResource(icon), null, tint = color) },
        onClick = onClick
    )
}
