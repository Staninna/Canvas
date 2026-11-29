package com.sameerasw.canvas.fork.ui.dialogs

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.sameerasw.canvas.R
import com.sameerasw.canvas.fork.projects.MeasureFormat
import com.sameerasw.canvas.fork.projects.MeasureUnit

/**
 * Asks what a dimension line measures: an optional name ("Waist"), the value ("72") and the
 * unit. Shows an estimate from earlier measurements on the same photo when there is one.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MeasurementDialog(
    isEditing: Boolean,
    initialLabel: String,
    initialValue: String,
    initialUnit: MeasureUnit,
    estimate: (MeasureUnit) -> Double?,
    recentLabels: List<String>,
    onConfirm: (label: String, value: String, unit: MeasureUnit) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    var label by remember { mutableStateOf(initialLabel) }
    var value by remember {
        mutableStateOf(TextFieldValue(initialValue, TextRange(initialValue.length)))
    }
    var unit by remember { mutableStateOf(initialUnit) }
    val valueFocus = remember { FocusRequester() }
    val canSave = label.isNotBlank() || value.text.isNotBlank()
    val guess = if (value.text.isBlank()) estimate(unit) else null

    val presets = stringArrayResource(R.array.measure_label_presets).toList()
    val suggestions = (recentLabels + presets)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase() }
        .filterNot { it.equals(label.trim(), ignoreCase = true) }
        .take(10)

    fun save() {
        if (canSave) onConfirm(label.trim(), value.text.trim(), unit)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.fork_straighten_24), contentDescription = null) },
        title = {
            Text(stringResource(if (isEditing) R.string.measure_dialog_edit_title else R.string.measure_dialog_add_title))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(stringResource(R.string.measure_label_name)) },
                    placeholder = { Text(stringResource(R.string.measure_label_name_hint)) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Next
                    ),
                    keyboardActions = KeyboardActions(onNext = { valueFocus.requestFocus() }),
                    modifier = Modifier.fillMaxWidth()
                )
                if (suggestions.isNotEmpty()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        suggestions.forEach { s ->
                            SuggestionChip(
                                onClick = {
                                    label = s
                                    valueFocus.requestFocus()
                                },
                                label = { Text(s) }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text(stringResource(R.string.measure_label_value)) },
                    suffix = { Text(unit.symbol) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(valueFocus)
                )
                if (guess != null) {
                    val text = MeasureFormat.number(guess)
                    AssistChip(
                        onClick = { value = TextFieldValue(text, TextRange(text.length)) },
                        label = { Text(stringResource(R.string.measure_estimate, text, unit.symbol)) },
                        leadingIcon = {
                            Icon(
                                painterResource(R.drawable.fork_straighten_24),
                                contentDescription = null,
                                Modifier.size(AssistChipDefaults.IconSize)
                            )
                        }
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
                ) {
                    MeasureUnit.entries.forEachIndexed { index, u ->
                        ToggleButton(
                            checked = u == unit,
                            onCheckedChange = { unit = u },
                            modifier = Modifier.weight(1f),
                            shapes = when (index) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                MeasureUnit.entries.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            }
                        ) { Text(u.symbol) }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { save() }, enabled = canSave) {
                Text(stringResource(if (isEditing) R.string.action_save else R.string.action_add))
            }
        },
        dismissButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.size(4.dp))
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        }
    )
    LaunchedEffect(Unit) { if (!isEditing || initialValue.isEmpty()) valueFocus.requestFocus() }
}
