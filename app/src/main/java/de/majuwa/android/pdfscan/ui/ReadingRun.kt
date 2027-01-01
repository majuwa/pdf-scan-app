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

/** What a run reads: the pages of one scan, whatever scan is shown while it works. */
class ReadingTarget(
    val scanId: String,
    val job: ReadingJob,
    val pageIds: suspend () -> List<String>,
)

/** The state of the reading and the scan that it belongs to. */
data class ReadingStatus(
    val scanId: String? = null,
    val state: ReadingState = ReadingState.Idle,
) {
    /** What there is to show in the scan [scan]. */
    fun of(scan: String): ReadingState = if (scan == scanId) state else ReadingState.Idle

    /** Whether another scan than [scan] is being read, so that none can start. */
    fun busyElsewhere(scan: String): Boolean = state.busy && scan != scanId
}

/**
 * The one reading of the process. Nothing is sent unless a key is stored, the user agreed to
 * uploading and [start] or [consent] was called. Used from the main thread.
 */
class ReadingRun(
    private val scope: CoroutineScope,
    private val settings: ModelSettings,
) {
    private val mutableStatus = MutableStateFlow(ReadingStatus())
    private var work: Job? = null

    /** What the open question is about. */
    private class Question(
        val target: ReadingTarget,
        val pending: Pending,
    )

    @Volatile
    private var asked: Question? = null

    val status: StateFlow<ReadingStatus> = mutableStatus.asStateFlow()

    /** Looks what there is to read in [target], then reads or asks for the consent. */
    fun start(target: ReadingTarget) {
        if (working() || settings.key() == null) return
        asked = null
        set(target, ReadingState.Preparing)
        launch(target) {
            val pending = target.job.pending(target.pageIds(), settings.strict)
            when {
                pending.areas == 0 -> {
                    set(target, ReadingState.Finished(RunOutcome()))
                }

                settings.consented -> {
                    read(target, pending)
                }

                else -> {
                    asked = Question(target, pending)
                    set(target, ReadingState.AskConsent(pending.areas, pending.pages.size))
                }
            }
        }
    }

    /** The user agreed to uploading what was named for the scan [scanId]. */
    fun consent(scanId: String) {
        val question = asked?.takeIf { it.target.scanId == scanId } ?: return
        if (working() || status.value.of(scanId) !is ReadingState.AskConsent) return
        asked = null
        settings.consented = true
        set(question.target, ReadingState.Running(0, question.pending.areas))
        launch(question.target) { read(question.target, question.pending) }
    }

    fun decline() {
        asked = null
        mutableStatus.update { if (it.state is ReadingState.AskConsent) ReadingStatus() else it }
    }

    fun cancel() {
        decline()
        work?.cancel()
    }

    /** Like [cancel], but only when the reading is about the scan [scanId]. */
    fun cancel(scanId: String) {
        if (status.value.scanId == scanId) cancel()
    }

    private fun working() = work?.isCompleted == false

    private fun set(
        target: ReadingTarget,
        state: ReadingState,
    ) {
        mutableStatus.value = ReadingStatus(target.scanId, state)
    }

    private suspend fun read(
        target: ReadingTarget,
        pending: Pending,
    ) {
        // Asked again: the key may have been removed since.
        val key = settings.key()
        if (key == null) {
            set(target, ReadingState.Idle)
            return
        }
        val models = settings.models
        val run = RunSettings(key, settings.strict, models.haiku, models.sonnet, models.opus)
        set(target, ReadingState.Running(0, pending.areas))
        val outcome =
            target.job.run(pending, run) { area, areas ->
                set(target, ReadingState.Running(area, areas))
            }
        set(target, ReadingState.Finished(outcome))
    }

    private fun launch(
        target: ReadingTarget,
        block: suspend () -> Unit,
    ) {
        // Started only when [work] is set, so that a block that ends at once is seen as ended.
        val started =
            scope.launch(start = CoroutineStart.LAZY) {
                try {
                    block()
                } catch (ignored: IOException) {
                    set(target, ReadingState.Failed)
                }
            }
        started.invokeOnCompletion { cause ->
            if (cause != null) set(target, ReadingState.Cancelled)
        }
        work = started
        started.start()
    }
}
