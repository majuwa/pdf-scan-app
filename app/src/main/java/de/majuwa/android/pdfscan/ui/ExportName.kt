package de.majuwa.android.pdfscan.ui

/** Characters that file systems or document providers refuse in a name. */
private const val REFUSED = "/\\:*?\"<>|"

/** The file name that is suggested for the PDF of a scan with [name], or null when it gives none. */
fun exportFileName(name: String?): String? {
    val safe =
        name
            .orEmpty()
            .map { if (it in REFUSED || it.isISOControl()) '_' else it }
            .joinToString("")
            .trim { it == '.' || it.isWhitespace() }
    return safe.ifEmpty { null }?.let { "$it.pdf" }
}
