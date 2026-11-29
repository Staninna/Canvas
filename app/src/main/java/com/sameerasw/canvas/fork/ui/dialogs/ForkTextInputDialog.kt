package com.sameerasw.canvas.fork.ui.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sameerasw.canvas.R
import com.sameerasw.canvas.fork.projects.TextLook

/**
 * Add or edit a text: what it says (several lines allowed) and how it looks: bold, how its lines
 * line up, and its background (none, an outline that keeps it readable on photos, or a label).
 * The field shows the weight and alignment as you type.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ForkTextInputDialog(
    visible: Boolean,
    isEditing: Boolean,
    currentValue: String,
    look: TextLook,
    onValueChange: (String) -> Unit,
    onLookChange: (TextLook) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!visible) return
    val focus = remember { FocusRequester() }
    val canConfirm = currentValue.isNotBlank()
    val multiLine = currentValue.trimEnd().contains('\n')
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.rounded_text_fields_24), contentDescription = null) },
        title = {
            Text(stringResource(if (isEditing) R.string.text_dialog_edit_title else R.string.text_dialog_add_title))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = currentValue,
                    onValueChange = onValueChange,
                    placeholder = { Text(stringResource(R.string.text_dialog_placeholder)) },
                    minLines = 1,
                    maxLines = 5,
                    textStyle = LocalTextStyle.current.copy(
                        fontWeight = if (look.bold) FontWeight.Bold else FontWeight.Normal,
                        textAlign = when {
                            !multiLine -> TextAlign.Start
                            look.align == TextLook.ALIGN_CENTER -> TextAlign.Center
                            look.align == TextLook.ALIGN_END -> TextAlign.End
                            else -> TextAlign.Start
                        }
                    ),
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focus)
                )

                // Weight, and (for several lines) how the lines line up
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val boldLabel = stringResource(R.string.text_bold)
                    ToggleButton(
                        checked = look.bold,
                        onCheckedChange = { onLookChange(look.copy(bold = it)) },
                        modifier = Modifier.semantics { contentDescription = boldLabel }
                    ) {
                        Icon(painterResource(R.drawable.fork_format_bold_24), null, Modifier.size(ToggleButtonDefaults.IconSize))
                        Spacer(Modifier.size(ToggleButtonDefaults.IconSpacing))
                        Text(boldLabel)
                    }
                    Spacer(Modifier.weight(1f))
                    if (multiLine) {
                        Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                            val aligns = listOf(
                                Triple(TextLook.ALIGN_START, R.drawable.fork_format_align_left_24, R.string.text_align_start),
                                Triple(TextLook.ALIGN_CENTER, R.drawable.fork_format_align_center_24, R.string.text_align_center),
                                Triple(TextLook.ALIGN_END, R.drawable.fork_format_align_right_24, R.string.text_align_end)
                            )
                            aligns.forEachIndexed { index, (align, icon, label) ->
                                val description = stringResource(label)
                                ToggleButton(
                                    checked = look.align == align,
                                    onCheckedChange = { onLookChange(look.copy(align = align)) },
                                    shapes = when (index) {
                                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                        aligns.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp),
                                    modifier = Modifier.semantics { contentDescription = description }
                                ) {
                                    Icon(painterResource(icon), null, Modifier.size(ToggleButtonDefaults.IconSize))
                                }
                            }
                        }
                    }
                }

                // Background: none, an outline (readable on any photo) or a filled label
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
                ) {
                    val backgrounds = listOf(
                        TextLook.BG_NONE to R.string.text_bg_plain,
                        TextLook.BG_OUTLINE to R.string.text_bg_outline,
                        TextLook.BG_BOX to R.string.text_bg_box
                    )
                    backgrounds.forEachIndexed { index, (bg, label) ->
                        ToggleButton(
                            checked = look.background == bg,
                            onCheckedChange = { onLookChange(look.copy(background = bg)) },
                            modifier = Modifier.weight(1f),
                            shapes = when (index) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                backgrounds.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            }
                        ) { Text(stringResource(label), maxLines = 1) }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, enabled = canConfirm) {
                Text(stringResource(if (isEditing) R.string.action_save else R.string.action_add))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}
