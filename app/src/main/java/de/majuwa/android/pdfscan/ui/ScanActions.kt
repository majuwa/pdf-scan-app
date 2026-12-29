package de.majuwa.android.pdfscan.ui

/** What the UI can ask of the activity, which owns the permission and the other apps' screens. */
class ScanActions(
    /** The argument is the page that gets another shot, or null for a new page. */
    val openCamera: (String?) -> Unit,
    val takeWithCameraApp: (String?) -> Unit,
    val openCameraApp: () -> Unit,
    val openAppSettings: () -> Unit,
    val addPhotos: () -> Unit,
    val addShotPhotos: (String) -> Unit,
    val exportPdf: () -> Unit,
    val exportPdfWithoutText: () -> Unit,
    val shareReport: (String) -> Unit,
)
