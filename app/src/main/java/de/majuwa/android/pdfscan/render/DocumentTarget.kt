package de.majuwa.android.pdfscan.render

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream

/** The document that the system file dialog returned. */
class DocumentTarget(
    private val resolver: ContentResolver,
    private val uri: Uri,
) : ExportTarget {
    override fun isEmpty(): Boolean =
        try {
            resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
                it.moveToFirst() && !it.isNull(0) && it.getLong(0) == 0L
            } ?: false
        } catch (ignored: SecurityException) {
            false
        } catch (ignored: IllegalArgumentException) {
            false
        }

    override fun open(): OutputStream = openForWriting { resolver.openOutputStream(uri, "wt") }

    override fun delete() {
        // Not every provider can delete; then the unfinished file stays.
        try {
            DocumentsContract.deleteDocument(resolver, uri)
        } catch (ignored: FileNotFoundException) {
            // Already gone.
        } catch (ignored: SecurityException) {
            // No access to delete.
        } catch (ignored: UnsupportedOperationException) {
            // The provider cannot delete.
        } catch (ignored: IllegalArgumentException) {
            // Not a document URI.
        } catch (ignored: IllegalStateException) {
            // The provider refused.
        }
    }
}

private const val CANNOT_WRITE = "Cannot write"

/** [open] with every way in which a document provider refuses turned into an [IOException]. */
internal fun openForWriting(open: () -> OutputStream?): OutputStream =
    try {
        open() ?: throw IOException(CANNOT_WRITE)
    } catch (e: IllegalArgumentException) {
        throw IOException(CANNOT_WRITE, e)
    } catch (e: UnsupportedOperationException) {
        throw IOException(CANNOT_WRITE, e)
    }
