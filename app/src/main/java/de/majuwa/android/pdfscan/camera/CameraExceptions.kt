package de.majuwa.android.pdfscan.camera

/** The camera cannot be opened on this device. */
class CameraUnavailableException(
    cause: Throwable? = null,
) : Exception(cause)

/** The camera did not take the photo. */
class PhotoFailedException(
    cause: Throwable? = null,
) : Exception(cause)
