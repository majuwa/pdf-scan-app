package de.majuwa.android.pdfscan.ui

/** What the UI can ask of the activity, which owns the other apps' screens. */
class ScanActions(
    val takePhoto: () -> Unit,
    val addPhotos: () -> Unit,
    val exportPdf: () -> Unit,
    val exportPdfWithoutText: () -> Unit,
    val shareReport: (String) -> Unit,
)
