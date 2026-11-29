package com.sameerasw.canvas.fork.ui.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sameerasw.canvas.R
import com.sameerasw.canvas.fork.projects.TextLook
import kotlin.math.roundToInt

/** The smallest and largest text size the dialog offers, as it looks on screen (dp). */
const val TEXT_DIALOG_MIN_SIZE = 10f
const val TEXT_DIALOG_MAX_SIZE = 200f

private val handFont = FontFamily(Font(R.font.font))
private val sansFont = FontFamily(Font(R.font.google_sans_flex))

/** The Compose font for a [TextLook.font], so the field previews it. */
fun textFontFamily(font: String): FontFamily = when (font) {
    TextLook.FONT_SANS -> sansFont
    TextLook.FONT_SERIF -> FontFamily.Serif
    TextLook.FONT_MONO -> FontFamily.Monospace
    else -> handFont
}

/**
 * Add or edit a text: what it says (several lines allowed), its font, its size (as it looks on
 * screen at the current zoom), bold / italic / underline / strike-through, how its lines line up
 * and its background (none, an outline that keeps it readable on photos, or a label). The field
 * shows the font and style as you type.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ForkTextInputDialog(
    visible: Boolean,
    isEditing: Boolean,
    currentValue: String,
    look: TextLook,
    sizeDp: Float,
    onValueChange: (String) -> Unit,
    onLookChange: (TextLook) -> Unit,
    onSizeChange: (Float) -> Unit,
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
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = currentValue,
                    onValueChange = onValueChange,
                    placeholder = { Text(stringResource(R.string.text_dialog_placeholder)) },
                    minLines = 1,
                    maxLines = 5,
                    textStyle = LocalTextStyle.current.copy(
                        fontFamily = textFontFamily(look.font),
                        // Bigger text reads bigger here too, within reason
                        fontSize = sizeDp.coerceIn(16f, 30f).sp,
                        lineHeight = (sizeDp.coerceIn(16f, 30f) * 1.3f).sp,
                        fontWeight = if (look.bold) FontWeight.Bold else FontWeight.Normal,
                        fontStyle = if (look.italic) FontStyle.Italic else FontStyle.Normal,
                        textDecoration = TextDecoration.combine(
                            listOfNotNull(
                                TextDecoration.Underline.takeIf { look.underline },
                                TextDecoration.LineThrough.takeIf { look.strike }
                            )
                        ),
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

                // Font: each choice written in its own font
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
                ) {
                    val fonts = listOf(
                        TextLook.FONT_HAND to R.string.text_font_hand,
                        TextLook.FONT_SANS to R.string.text_font_sans,
                        TextLook.FONT_SERIF to R.string.text_font_serif,
                        TextLook.FONT_MONO to R.string.text_font_mono
                    )
                    fonts.forEachIndexed { index, (font, label) ->
                        ToggleButton(
                            checked = look.font == font,
                            onCheckedChange = { onLookChange(look.copy(font = font)) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 4.dp),
                            shapes = when (index) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                fonts.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            }
                        ) { Text(stringResource(label), fontFamily = textFontFamily(font), maxLines = 1) }
                    }
                }

                // Size, as it will look on screen right now
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.text_size),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            sizeDp.roundToInt().toString(),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Slider(
                        value = sizeDp.coerceIn(TEXT_DIALOG_MIN_SIZE, TEXT_DIALOG_MAX_SIZE),
                        onValueChange = onSizeChange,
                        valueRange = TEXT_DIALOG_MIN_SIZE..TEXT_DIALOG_MAX_SIZE
                    )
                }

                // Bold, italic, underline, strike-through; then how the lines line up
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val styles = listOf(
                        Triple(look.bold, R.drawable.fork_format_bold_24, R.string.text_bold) to { on: Boolean -> look.copy(bold = on) },
                        Triple(look.italic, R.drawable.fork_format_italic_24, R.string.text_italic) to { on: Boolean -> look.copy(italic = on) },
                        Triple(look.underline, R.drawable.fork_format_underlined_24, R.string.text_underline) to { on: Boolean -> look.copy(underline = on) },
                        Triple(look.strike, R.drawable.fork_format_strikethrough_24, R.string.text_strike) to { on: Boolean -> look.copy(strike = on) }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                        styles.forEachIndexed { index, (style, change) ->
                            val (checked, icon, label) = style
                            val description = stringResource(label)
                            ToggleButton(
                                checked = checked,
                                onCheckedChange = { onLookChange(change(it)) },
                                shapes = when (index) {
                                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                    styles.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                modifier = Modifier.semantics { contentDescription = description }
                            ) {
                                Icon(painterResource(icon), null, Modifier.size(ToggleButtonDefaults.IconSize))
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (multiLine) {
                        // One button that steps through left, centre and right
                        val (icon, label) = when (look.align) {
                            TextLook.ALIGN_CENTER -> R.drawable.fork_format_align_center_24 to R.string.text_align_center
                            TextLook.ALIGN_END -> R.drawable.fork_format_align_right_24 to R.string.text_align_end
                            else -> R.drawable.fork_format_align_left_24 to R.string.text_align_start
                        }
                        val description = stringResource(R.string.text_align_cycle, stringResource(label))
                        FilledTonalIconButton(
                            onClick = {
                                val next = TextLook.ALIGNS[(TextLook.ALIGNS.indexOf(look.align) + 1) % TextLook.ALIGNS.size]
                                onLookChange(look.copy(align = next))
                            },
                            modifier = Modifier.semantics { contentDescription = description }
                        ) { Icon(painterResource(icon), null) }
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
