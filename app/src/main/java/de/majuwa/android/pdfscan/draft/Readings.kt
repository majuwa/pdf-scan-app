package de.majuwa.android.pdfscan.draft

import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.llm.ModelPage
import de.majuwa.android.pdfscan.text.PageReading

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
): ModelPage? =
    onPage(page.id) { store, _, _ -> store.readModelPage(page.id)?.takeIf { it.renderKey == page.renderKey(format) } }

/** Like [storeReading]; says whether [read] was stored. */
suspend fun ScanSession.storeModelPage(
    id: String,
    read: ModelPage,
): Boolean =
    onPage(id) { store, page, format ->
        val current = page?.renderKey(format) == read.renderKey
        if (current) store.writeModelPage(id, read)
        current
    } == true
