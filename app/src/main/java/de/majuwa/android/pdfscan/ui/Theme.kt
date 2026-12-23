package de.majuwa.android.pdfscan.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/** Material 3 in the colours of the device, light or dark as the device is set. */
@Composable
fun PdfScanTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colours = if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    MaterialTheme(colorScheme = colours, content = content)
}
