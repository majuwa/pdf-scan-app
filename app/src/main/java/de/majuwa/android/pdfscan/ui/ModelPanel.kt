package de.majuwa.android.pdfscan.ui

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.majuwa.android.pdfscan.R
import de.majuwa.android.pdfscan.llm.Refusal
import de.majuwa.android.pdfscan.llm.RunOutcome
import de.majuwa.android.pdfscan.llm.Step
import java.text.NumberFormat

private const val COST_DIGITS = 4

/** The reading with a model above the report: start, progress, result and settings. */
@Composable
fun ModelPanel(
    run: ReadingRun,
    target: ReadingTarget,
    settings: SettingsState,
    modifier: Modifier = Modifier,
) {
    val status by run.status.collectAsStateWithLifecycle()
    val view by settings.view.collectAsStateWithLifecycle()
    var showSettings by rememberSaveable { mutableStateOf(false) }

    Column(modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val shown = status.of(target.scanId)
        val elsewhere = status.busyElsewhere(target.scanId)
        if (shown.busy) {
            Progress(shown, run::cancel)
        } else {
            if (elsewhere) {
                Text(stringResource(R.string.model_elsewhere))
                TextButton(onClick = run::cancel) { Text(stringResource(R.string.cancel)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { if (view.hasKey) run.start(target) else showSettings = true },
                    enabled = !elsewhere,
                ) {
                    Text(stringResource(R.string.model_read))
                }
                TextButton(onClick = { showSettings = true }) { Text(stringResource(R.string.model_settings)) }
            }
            resultLines(shown, LocalResources.current).forEach { Text(it) }
        }
    }
    (status.of(target.scanId) as? ReadingState.AskConsent)?.let {
        ConfirmDialog(
            title = stringResource(R.string.consent_title),
            text = stringResource(R.string.consent_text, it.areas, it.pages),
            confirm = stringResource(R.string.consent_confirm),
            onConfirm = { run.consent(target.scanId) },
            // Also called after the confirmation; the state has moved on by then.
            onDismiss = run::decline,
        )
    }
    if (showSettings) ModelSettingsDialog(settings) { showSettings = false }
}

@Composable
private fun Progress(
    state: ReadingState,
    onCancel: () -> Unit,
) {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val running = state as? ReadingState.Running
    Text(
        if (running == null) {
            stringResource(R.string.model_preparing)
        } else {
            stringResource(R.string.model_progress, running.area, running.areas)
        },
    )
    LinearProgressIndicator(Modifier.fillMaxWidth())
    TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
}

private fun resultLines(
    state: ReadingState,
    resources: Resources,
): List<String> =
    when (state) {
        ReadingState.Cancelled -> listOf(resources.getString(R.string.model_cancelled))
        ReadingState.Failed -> listOf(resources.getString(R.string.model_failed))
        is ReadingState.Finished -> outcomeLines(state.outcome, resources)
        else -> emptyList()
    }

private fun outcomeLines(
    outcome: RunOutcome,
    resources: Resources,
): List<String> {
    if (outcome.calls == 0 && outcome.stopped == null && outcome.areasLeft == 0) {
        return listOf(resources.getString(R.string.model_nothing))
    }
    val cost =
        NumberFormat
            .getNumberInstance()
            .apply { maximumFractionDigits = COST_DIGITS }
            .format(outcome.cost)
    return listOfNotNull(
        outcome.stopped?.let { resources.getString(refusalText(it)) },
        resources.getString(R.string.model_done, outcome.areasRead, outcome.areasLeft),
        resources.getString(R.string.model_cost, outcome.calls, cost),
        resources.getString(R.string.model_no_sonnet).takeIf { Step.SONNET in outcome.unavailable },
        resources.getString(R.string.model_no_opus).takeIf { Step.OPUS in outcome.unavailable },
    )
}

internal fun refusalText(refusal: Refusal): Int =
    when (refusal) {
        Refusal.KEY -> R.string.refusal_key
        Refusal.CREDIT -> R.string.refusal_credit
        Refusal.OFFLINE -> R.string.refusal_offline
        Refusal.BUSY -> R.string.refusal_busy
        Refusal.NO_MODEL -> R.string.refusal_no_model
        Refusal.REJECTED, Refusal.FAILED, Refusal.FLAGGED, Refusal.CHANGED -> R.string.refusal_failed
        Refusal.LIMIT -> R.string.refusal_limit
        Refusal.SAVE -> R.string.message_save_failed
    }
