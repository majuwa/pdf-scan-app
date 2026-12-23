package de.majuwa.android.pdfscan.ui

import de.majuwa.android.pdfscan.imaging.PageFormat

private val NUMBER = Regex("""\d+([.,]\d+)?""")

/** A page side typed by the user, with a decimal point or comma, or null when it is not a usable number. */
fun parseSide(text: String): Double? {
    val trimmed = text.trim()
    if (!NUMBER.matches(trimmed)) return null
    val value = trimmed.replace(',', '.').toDouble()
    return value.takeIf { it in PageFormat.SIDES_MM }
}
