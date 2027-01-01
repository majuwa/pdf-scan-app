package de.majuwa.android.pdfscan.ui

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.majuwa.android.pdfscan.R
import de.majuwa.android.pdfscan.text.Horizontal
import de.majuwa.android.pdfscan.text.PageReport
import de.majuwa.android.pdfscan.text.Position
import de.majuwa.android.pdfscan.text.ReportWords
import de.majuwa.android.pdfscan.text.UncertainLine
import de.majuwa.android.pdfscan.text.Vertical
import de.majuwa.android.pdfscan.text.reportText
import de.majuwa.android.pdfscan.text.sentences

private val REPORT_WIDTH = 640.dp

/** The words of the report from the string resources. */
private class ResourceWords(
    private val resources: Resources,
) : ReportWords {
    override val title get() = resources.getString(R.string.review_report)
    override val note get() = resources.getString(R.string.report_note)
    override val nothingFound get() = resources.getString(R.string.report_nothing)
    override val textUnread get() = resources.getString(R.string.report_text_unread)
    override val glareUnjudged get() = resources.getString(R.string.report_glare_unjudged)
    override val pageUnread get() = resources.getString(R.string.report_page_unread)
    override val shortened get() = resources.getString(R.string.report_shortened)
    override val retyped get() = resources.getString(R.string.report_retyped)
    override val fillUnknown get() = resources.getString(R.string.report_fill_unknown)

    override fun page(number: Int) = resources.getString(R.string.page_number, number)

    override fun area(position: Position): String = at(R.string.report_glare, position)

    override fun filled(position: Position): String = at(R.string.report_filled, position)

    override fun line(line: UncertainLine) =
        resources.getString(R.string.report_uncertain, line.words.joinToString(", "), line.line)

    override fun notRead(position: Position) = at(R.string.report_not_read, position)

    override fun illegible(position: Position) = at(R.string.report_illegible, position)

    override fun unplaced(words: List<String>) = resources.getString(R.string.report_unplaced, words.joinToString(", "))

    private fun at(
        text: Int,
        position: Position,
    ): String {
        val vertical =
            when (position.vertical) {
                Vertical.TOP -> R.string.position_top
                Vertical.MIDDLE -> R.string.position_middle
                Vertical.BOTTOM -> R.string.position_bottom
            }
        val horizontal =
            when (position.horizontal) {
                Horizontal.LEFT -> R.string.position_left
                Horizontal.CENTRE -> R.string.position_centre
                Horizontal.RIGHT -> R.string.position_right
            }
        return resources.getString(text, resources.getString(vertical), resources.getString(horizontal))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportScreen(
    viewModel: ScanViewModel,
    actions: ScanActions,
    scroll: LazyListState,
    messages: @Composable () -> Unit,
) {
    val state by viewModel.reportState.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val words = remember(resources) { ResourceWords(resources) }
    Scaffold(
        snackbarHost = messages,
        topBar = {
            TopAppBar(
                title = { Text(words.title) },
                navigationIcon = {
                    IconButton(onClick = { viewModel.show(Screen.Pages) }) {
                        Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
                    }
                },
                actions = {
                    val done = state as? ReportState.Done
                    TextButton(
                        onClick = { done?.let { actions.shareReport(reportText(it.pages, words)) } },
                        enabled = done != null,
                    ) { Text(stringResource(R.string.share_report)) }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding), horizontalAlignment = Alignment.CenterHorizontally) {
            val current by viewModel.library.current.collectAsStateWithLifecycle()
            current?.let { viewModel.opened(it.id) }?.let {
                val width = Modifier.widthIn(max = REPORT_WIDTH).fillMaxWidth()
                ModelPanel(viewModel.reading, it.readingTarget, viewModel.models, width)
            }
            when (val shown = state) {
                is ReportState.Working -> {
                    Working(shown) { viewModel.show(Screen.Pages) }
                }

                is ReportState.Done -> {
                    Pages(
                        shown.pages,
                        words,
                        scroll,
                    ) { viewModel.show(Screen.Editor(it, fromReport = true)) }
                }
            }
        }
    }
}

@Composable
private fun Working(
    state: ReportState.Working,
    onCancel: () -> Unit,
) {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    Column(
        Modifier.widthIn(max = REPORT_WIDTH).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.report_working))
        if (state.count > 0) Text(stringResource(R.string.export_page, state.page, state.count))
        LinearProgressIndicator(Modifier.fillMaxWidth())
        TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
    }
}

@Composable
private fun Pages(
    pages: List<PageReport>,
    words: ReportWords,
    scroll: LazyListState,
    onOpen: (String) -> Unit,
) {
    LazyColumn(
        state = scroll,
        modifier = Modifier.widthIn(max = REPORT_WIDTH).fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Text(words.note, style = MaterialTheme.typography.bodyMedium) }
        items(pages, key = PageReport::id) { page ->
            val openLabel = stringResource(R.string.page_open, page.number)
            Card(
                onClick = { onOpen(page.id) },
                modifier = Modifier.fillMaxWidth().semantics { onClick(label = openLabel, action = null) },
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        words.page(page.number),
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    page.sentences(words).forEach { Text(it) }
                }
            }
        }
    }
}
