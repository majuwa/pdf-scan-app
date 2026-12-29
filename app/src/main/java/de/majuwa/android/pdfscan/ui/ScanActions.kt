package de.majuwa.android.pdfscan.ui

/** What the UI can ask of the activity, which owns the permission and the other apps' screens. */
class ScanActions(
    val openCamera: () -> Unit,
    val takeWithCameraApp: () -> Unit,
    val openCameraApp: () -> Unit,
    val openAppSettings: () -> Unit,
    val addPhotos: () -> Unit,
    val exportPdf: () -> Unit,
    val exportPdfWithoutText: () -> Unit,
    val shareReport: (String) -> Unit,
)
