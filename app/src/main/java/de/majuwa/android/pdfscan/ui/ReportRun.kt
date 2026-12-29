package de.majuwa.android.pdfscan.ui

import de.majuwa.android.pdfscan.draft.ScanState
import de.majuwa.android.pdfscan.render.ReportBuilder
import de.majuwa.android.pdfscan.text.PageReport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

sealed interface ReportState {
    /** [page] is 0 until the first page is in work. */
    data class Working(
        val page: Int = 0,
        val count: Int = 0,
    ) : ReportState

    data class Done(
        val pages: List<PageReport>,
    ) : ReportState
}

/** Keeps the report up to date with the scan while it is wanted. */
class ReportRun(
    private val scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow<ReportState>(ReportState.Working())
    private var job: Job? = null

    val state: StateFlow<ReportState> = mutableState.asStateFlow()

    /** Reports [scan] with [builder], which belong to the same scan. */
    fun start(
        scan: Flow<ScanState>,
        builder: ReportBuilder,
    ) {
        stop()
        mutableState.value = ReportState.Working()
        job =
            scope.launch {
                scan
                    .map { (it as? ScanState.Ready)?.draft?.copy(pendingCapture = null) }
                    .distinctUntilChanged()
                    .collectLatest { draft ->
                        if (draft == null) return@collectLatest
                        val pages =
                            builder.build(draft) { page, count ->
                                mutableState.value = ReportState.Working(page, count)
                            }
                        mutableState.value = ReportState.Done(pages)
                    }
            }
    }

    fun stop() {
        job?.cancel()
        job = null
    }
}
