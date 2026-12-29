package de.majuwa.android.pdfscan.ui

import de.majuwa.android.pdfscan.llm.Pending
import de.majuwa.android.pdfscan.llm.ReadingJob
import de.majuwa.android.pdfscan.llm.RunOutcome
import de.majuwa.android.pdfscan.llm.RunSettings
import de.majuwa.android.pdfscan.settings.ModelSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

sealed interface ReadingState {
    data object Idle : ReadingState

    /** Looking for areas on the device. Nothing is sent. */
    data object Preparing : ReadingState

    /** Waiting for the consent to upload. */
    data class AskConsent(
        val areas: Int,
        val pages: Int,
    ) : ReadingState

    /** [area] is 0 until the first one is in work. */
    data class Running(
        val area: Int,
        val areas: Int,
    ) : ReadingState

    data class Finished(
        val outcome: RunOutcome,
    ) : ReadingState

    data object Cancelled : ReadingState

    data object Failed : ReadingState

    /** Whether something is in work. */
    val busy: Boolean get() = this is Preparing || this is Running

    /** Whether a run came to an end, so that stored answers may have changed. */
    val ended: Boolean get() = this is Finished || this is Cancelled || this is Failed
}

/**
 * The one reading of the process. Nothing is sent unless a key is stored, the user agreed to
 * uploading and [start] or [consent] was called. Used from the main thread.
 */
class ReadingRun(
    private val scope: CoroutineScope,
    private val job: ReadingJob,
    private val settings: ModelSettings,
    private val pageIds: suspend () -> List<String>,
) {
    private val mutableState = MutableStateFlow<ReadingState>(ReadingState.Idle)
    private var work: Job? = null

    @Volatile
    private var asked: Pending? = null

    val state: StateFlow<ReadingState> = mutableState.asStateFlow()

    /** Looks what there is to read, then reads or asks for the consent. */
    fun start() {
        if (working() || settings.key() == null) return
        mutableState.value = ReadingState.Preparing
        launch {
            val pending = job.pending(pageIds(), settings.strict)
            when {
                pending.areas == 0 -> {
                    mutableState.value = ReadingState.Finished(RunOutcome())
                }

                settings.consented -> {
                    read(pending)
                }

                else -> {
                    asked = pending
                    mutableState.value = ReadingState.AskConsent(pending.areas, pending.pages.size)
                }
            }
        }
    }

    /** The user agreed to uploading what was named. */
    fun consent() {
        val pending = asked ?: return
        if (working() || state.value !is ReadingState.AskConsent) return
        asked = null
        settings.consented = true
        mutableState.value = ReadingState.Running(0, pending.areas)
        launch { read(pending) }
    }

    fun decline() {
        asked = null
        mutableState.update { if (it is ReadingState.AskConsent) ReadingState.Idle else it }
    }

    fun cancel() {
        decline()
        work?.cancel()
    }

    private fun working() = work?.isCompleted == false

    private suspend fun read(pending: Pending) {
        // Asked again: the key may have been removed since.
        val key = settings.key()
        if (key == null) {
            mutableState.value = ReadingState.Idle
            return
        }
        val models = settings.models
        val run = RunSettings(key, settings.strict, models.haiku, models.sonnet, models.opus)
        mutableState.value = ReadingState.Running(0, pending.areas)
        val outcome =
            job.run(pending, run) { area, areas ->
                mutableState.value = ReadingState.Running(area, areas)
            }
        mutableState.value = ReadingState.Finished(outcome)
    }

    private fun launch(block: suspend () -> Unit) {
        // Started only when [work] is set, so that a block that ends at once is seen as ended.
        val started =
            scope.launch(start = CoroutineStart.LAZY) {
                try {
                    block()
                } catch (ignored: IOException) {
                    mutableState.value = ReadingState.Failed
                }
            }
        started.invokeOnCompletion { cause ->
            if (cause != null) mutableState.value = ReadingState.Cancelled
        }
        work = started
        started.start()
    }
}
