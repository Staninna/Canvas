package com.sameerasw.canvas.fork.ui.chrome

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sameerasw.canvas.R
import com.sameerasw.canvas.utils.HapticUtil

/**
 * The floating bar for the selected item, above the tool dock: labelled actions on the left
 * (only those that make sense for the item) and a Done button on the right.
 */
@Composable
fun SelectionBar(
    canEdit: Boolean,
    canRecolor: Boolean,
    canDuplicate: Boolean,
    color: Color,
    onEdit: () -> Unit,
    onRecolor: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(30.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 8.dp,
        tonalElevation = 2.dp
    ) {
        Row(
            Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (canEdit) {
                BarAction(label = stringResource(R.string.action_edit), onClick = { HapticUtil.performClick(haptics); onEdit() }) {
                    Icon(painterResource(R.drawable.rounded_edit_24), null, Modifier.size(22.dp))
                }
            }
            if (canRecolor) {
                BarAction(
                    label = stringResource(R.string.action_colour_short),
                    description = stringResource(R.string.action_recolor),
                    onClick = { HapticUtil.performClick(haptics); onRecolor() }
                ) {
                    Box(
                        Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(color)
                            .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
                    )
                }
            }
            if (canDuplicate) {
                BarAction(label = stringResource(R.string.action_duplicate), onClick = { HapticUtil.performClick(haptics); onDuplicate() }) {
                    Icon(painterResource(R.drawable.fork_content_copy_24), null, Modifier.size(22.dp))
                }
            }
            BarAction(
                label = stringResource(R.string.action_delete),
                // A clear red in light and dark (the theme's dark error tone is a washed-out pink)
                tint = Color(0xFFF2554F),
                onClick = { HapticUtil.performClick(haptics); onDelete() }
            ) {
                Icon(painterResource(R.drawable.rounded_delete_24), null, Modifier.size(22.dp))
            }
            Spacer(Modifier.size(4.dp))
            FilledIconButton(
                onClick = { HapticUtil.performClick(haptics); onDone() },
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier.size(48.dp)
            ) {
                Icon(painterResource(R.drawable.rounded_check_24), stringResource(R.string.action_done))
            }
        }
    }
}

@Composable
private fun BarAction(
    label: String,
    onClick: () -> Unit,
    description: String = label,
    tint: Color = Color.Unspecified,
    icon: @Composable () -> Unit
) {
    val color = if (tint == Color.Unspecified) MaterialTheme.colorScheme.onSurface else tint
    Column(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(role = Role.Button, onClickLabel = description, onClick = onClick)
            .widthIn(min = 58.dp)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides color) {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { icon() }
            Spacer(Modifier.height(2.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
