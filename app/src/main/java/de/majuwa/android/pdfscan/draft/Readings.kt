package de.majuwa.android.pdfscan.draft

import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.llm.ModelPage
import de.majuwa.android.pdfscan.llm.corrected
import de.majuwa.android.pdfscan.text.PageReading
import de.majuwa.android.pdfscan.text.Word

/** The stored reading of [page] as it is rendered in [format], or null. */
suspend fun ScanSession.reading(
    page: Page,
    format: PageFormat,
): PageReading? =
    onPage(page.id) { store, _, _ -> store.readReading(page.id)?.takeIf { it.renderKey == page.renderKey(format) } }

/**
 * Stores [reading] for the page [id], unless that page is gone or is rendered differently by
 * now.
 */
suspend fun ScanSession.storeReading(
    id: String,
    reading: PageReading,
) {
    onPage(id) { store, page, format ->
        if (page?.renderKey(format) == reading.renderKey) store.writeReading(id, reading)
    }
}

/** What models read on [page] as it is rendered in [format], or null. */
suspend fun ScanSession.modelPage(
    page: Page,
    format: PageFormat,
): ModelPage? = onPage(page.id) { store, _, _ -> store.readModelPage(page.id, page.renderKey(format)) }

/**
 * Like [storeReading]; says whether [read] was stored. When models no longer doubt a word that they
 * doubted before, an approval to retype the page is withdrawn: the word would appear unseen.
 */
suspend fun ScanSession.storeModelPage(
    id: String,
    read: ModelPage,
): Boolean {
    val doubtedLess =
        onPage(id) { store, page, _ ->
            val before = store.readModelPage(id, read.renderKey)?.takeIf { it.counts }
            page?.rebuild != null && before != null && !before.certain().containsAll(read.certain())
        } == true
    // Before the answer is stored, so that no preview shows the word in between.
    if (doubtedLess) edit { draft -> draft.update(id) { it.unapproved() } }
    return onPage(id) { store, page, format ->
        val current = page?.renderKey(format) == read.renderKey
        if (current) store.writeModelPage(id, read)
        current
    } == true
}

/** The recognised words that models leave as they are. */
private fun ModelPage.certain(): Set<Word> {
    val corrected = corrected()
    val recognised = base.lines.flatMap { it.words }.toSet()
    return corrected.text.lines
        .flatMapIndexed { line, text ->
            text.words.filterIndexed { word, _ -> !corrected.listed[line][word] }
        }.filter { it in recognised }
        .toSet()
}
