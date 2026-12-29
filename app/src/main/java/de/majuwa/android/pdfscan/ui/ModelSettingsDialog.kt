package de.majuwa.android.pdfscan.ui

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.majuwa.android.pdfscan.R
import de.majuwa.android.pdfscan.llm.KeyCheck
import de.majuwa.android.pdfscan.settings.Models
import java.text.NumberFormat

@Composable
fun ModelSettingsDialog(
    settings: SettingsState,
    onDismiss: () -> Unit,
) {
    val view by settings.view.collectAsStateWithLifecycle()
    // Not saveable: the key must not get into the saved state of the activity.
    val key = remember { TextFieldState() }
    var strict by rememberSaveable { mutableStateOf(view.strict) }
    var haiku by rememberSaveable { mutableStateOf(view.models.haiku) }
    var sonnet by rememberSaveable { mutableStateOf(view.models.sonnet) }
    var opus by rememberSaveable { mutableStateOf(view.models.opus) }
    val save = {
        settings.save(key.text.toString(), strict, Models(haiku, sonnet, opus)).also { if (it) key.clearText() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.model_settings)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Text(stringResource(if (view.hasKey) R.string.key_stored else R.string.key_missing))
                OutlinedSecureTextField(
                    state = key,
                    label = { Text(stringResource(R.string.key_field)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                keyMessage(view.key, LocalResources.current)?.let { Text(it) }
                if (view.hasKey) {
                    Row {
                        TextButton(onClick = { if (save()) settings.testKey() }) {
                            Text(stringResource(R.string.key_test))
                        }
                        TextButton(onClick = settings::removeKey) { Text(stringResource(R.string.key_remove)) }
                    }
                }
                StrictSwitch(strict) { strict = it }
                Field(R.string.model_first, haiku) { haiku = it }
                Field(R.string.model_second, sonnet) { sonnet = it }
                Field(R.string.model_third, opus) { opus = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (save()) onDismiss() }) { Text(stringResource(R.string.apply)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Field(
    label: Int,
    value: String,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun StrictSwitch(
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.strict_privacy))
            Text(stringResource(R.string.strict_privacy_text))
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

private fun keyMessage(
    state: KeyState,
    resources: Resources,
): String? =
    when (state) {
        KeyState.Unchanged -> {
            null
        }

        KeyState.Invalid -> {
            resources.getString(R.string.key_invalid)
        }

        KeyState.Testing -> {
            resources.getString(R.string.key_testing)
        }

        is KeyState.Tested -> {
            when (val check = state.check) {
                is KeyCheck.Refused -> {
                    resources.getString(refusalText(check.reason))
                }

                is KeyCheck.Valid -> {
                    val money = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 }
                    val remaining = check.info.remaining
                    if (remaining == null) {
                        resources.getString(R.string.key_valid, money.format(check.info.usage))
                    } else {
                        resources.getString(
                            R.string.key_valid_limited,
                            money.format(check.info.usage),
                            money.format(remaining),
                        )
                    }
                }
            }
        }
    }
