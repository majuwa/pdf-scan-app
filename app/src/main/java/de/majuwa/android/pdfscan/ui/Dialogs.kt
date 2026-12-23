package de.majuwa.android.pdfscan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.majuwa.android.pdfscan.R
import de.majuwa.android.pdfscan.imaging.PageFormat
import java.text.NumberFormat

private enum class FormatChoice { A4, A5, LETTER, CUSTOM }

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = {
                onConfirm()
                onDismiss()
            }) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun formatName(format: PageFormat): String =
    when (format) {
        PageFormat.A4 -> {
            stringResource(R.string.format_a4)
        }

        PageFormat.A5 -> {
            stringResource(R.string.format_a5)
        }

        PageFormat.Letter -> {
            stringResource(R.string.format_letter)
        }

        is PageFormat.Custom -> {
            stringResource(R.string.format_custom_size, millimetres(format.widthMm), millimetres(format.heightMm))
        }
    }

private fun millimetres(value: Double): String =
    NumberFormat.getNumberInstance().apply { isGroupingUsed = false }.format(value)

@Composable
fun FormatDialog(
    current: PageFormat,
    onApply: (PageFormat) -> Unit,
    onDismiss: () -> Unit,
) {
    val custom = current as? PageFormat.Custom
    var choice by rememberSaveable { mutableStateOf(choiceOf(current)) }
    var width by rememberSaveable { mutableStateOf(custom?.let { millimetres(it.widthMm) }.orEmpty()) }
    var height by rememberSaveable { mutableStateOf(custom?.let { millimetres(it.heightMm) }.orEmpty()) }
    var checked by rememberSaveable { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.format_title)) },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                FormatChoice.entries.forEach { entry ->
                    FormatRow(entry, entry == choice) { choice = entry }
                }
                if (choice == FormatChoice.CUSTOM) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SideField(R.string.format_width, width, checked, Modifier.weight(1f)) { width = it }
                        SideField(R.string.format_height, height, checked, Modifier.weight(1f)) { height = it }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val format =
                    when (choice) {
                        FormatChoice.A4 -> PageFormat.A4
                        FormatChoice.A5 -> PageFormat.A5
                        FormatChoice.LETTER -> PageFormat.Letter
                        FormatChoice.CUSTOM -> PageFormat.customOrNull(parseSide(width), parseSide(height))
                    }
                if (format == null) {
                    checked = true
                } else {
                    onApply(format)
                    onDismiss()
                }
            }) { Text(stringResource(R.string.apply)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun choiceOf(format: PageFormat): FormatChoice =
    when (format) {
        PageFormat.A4 -> FormatChoice.A4
        PageFormat.A5 -> FormatChoice.A5
        PageFormat.Letter -> FormatChoice.LETTER
        is PageFormat.Custom -> FormatChoice.CUSTOM
    }

@Composable
private fun FormatRow(
    choice: FormatChoice,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val label =
        when (choice) {
            FormatChoice.A4 -> R.string.format_a4
            FormatChoice.A5 -> R.string.format_a5
            FormatChoice.LETTER -> R.string.format_letter
            FormatChoice.CUSTOM -> R.string.format_custom
        }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(12.dp))
        Text(stringResource(label))
    }
}

/** Marked as wrong once the user tried to apply a size that this side does not allow. */
@Composable
private fun SideField(
    label: Int,
    value: String,
    checked: Boolean,
    modifier: Modifier,
    onChange: (String) -> Unit,
) {
    val wrong = checked && parseSide(value) == null
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        isError = wrong,
        supportingText = if (wrong) ({ Text(stringResource(R.string.format_side_error)) }) else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = modifier,
    )
}
