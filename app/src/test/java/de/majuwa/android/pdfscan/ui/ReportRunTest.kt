package de.majuwa.android.pdfscan.ui

import de.majuwa.android.pdfscan.draft.Draft
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.draft.ScanState
import de.majuwa.android.pdfscan.render.ReportBuilder
import de.majuwa.android.pdfscan.text.PageReading
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class ReportRunTest {
    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
    private val scan = MutableStateFlow<ScanState>(ScanState.Loading)
    private val read = mutableListOf<String>()
    private var cancelled = 0
    private var stuck = false

    private val run =
        ReportRun(
            scope,
            scan,
            ReportBuilder(
                stored = { _, _ -> null },
                read = { page, _ ->
                    read += page.id
                    if (stuck) {
                        try {
                            awaitCancellation()
                        } finally {
                            cancelled++
                        }
                    }
                    PageReading(page.id)
                },
                store = { _, _ -> },
            ),
        )

    @After
    fun stop() = scope.cancel()

    private fun ready(vararg ids: String) = ScanState.Ready(Draft(ids.map { Page(it) }))

    private fun shownPages() = (run.state.value as? ReportState.Done)?.pages?.map { it.id }

    @Test
    fun `it waits for the scan and reports its pages`() {
        run.start()
        assertEquals(ReportState.Working(), run.state.value)

        scan.value = ready("a", "b")

        assertEquals(listOf("a", "b"), shownPages())
    }

    @Test
    fun `a changed scan is reported again, a pending capture alone is no change`() {
        scan.value = ready("a")
        run.start()
        scan.value = ScanState.Ready(ready("a").draft.copy(pendingCapture = "x.jpg"))
        assertEquals(listOf("a"), read)

        scan.value = ready("a", "b")

        assertEquals(listOf("a", "b"), shownPages())
        assertEquals(listOf("a", "a", "b"), read)
    }

    @Test
    fun `a change and a stop cancel the page in work`() {
        stuck = true
        scan.value = ready("a")
        run.start()
        assertEquals(ReportState.Working(1, 1), run.state.value)

        scan.value = ready("b")
        assertEquals(1, cancelled)
        run.stop()

        assertEquals(2, cancelled)
        scan.value = ready("c")
        assertEquals(listOf("a", "b"), read)
    }
}
