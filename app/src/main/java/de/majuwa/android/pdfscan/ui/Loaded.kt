package de.majuwa.android.pdfscan.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState

/** A picture that is made in the background. */
sealed interface Loaded<out T> {
    data object Busy : Loaded<Nothing>

    data object Failed : Loaded<Nothing>

    data class Done<T>(
        val value: T,
    ) : Loaded<T>
}

/**
 * Runs [load] again when [key] changes and cancels the run before. [initial] is shown without
 * loading; otherwise the old picture stays until the new one is there.
 */
@Composable
fun <T : Any> loaded(
    key: Any,
    initial: T? = null,
    load: suspend () -> T?,
): State<Loaded<T>> =
    produceState(initial?.let { Loaded.Done(it) } ?: Loaded.Busy, key) {
        value = load()?.let { Loaded.Done(it) } ?: Loaded.Failed
    }
