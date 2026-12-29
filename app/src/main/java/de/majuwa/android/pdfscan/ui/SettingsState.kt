package de.majuwa.android.pdfscan.ui

import de.majuwa.android.pdfscan.llm.KeyCheck
import de.majuwa.android.pdfscan.llm.OpenRouter
import de.majuwa.android.pdfscan.settings.ModelSettings
import de.majuwa.android.pdfscan.settings.Models
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What became of the last action on the key. */
sealed interface KeyState {
    data object Unchanged : KeyState

    data object Invalid : KeyState

    data object Testing : KeyState

    data class Tested(
        val check: KeyCheck,
    ) : KeyState
}

/** The settings as the dialog shows them. The key itself is never part of it. */
data class SettingsView(
    val hasKey: Boolean,
    val strict: Boolean,
    val models: Models,
    val key: KeyState = KeyState.Unchanged,
)

/** Changes to the settings of the reading with a model. */
class SettingsState(
    private val scope: CoroutineScope,
    private val settings: ModelSettings,
    private val client: OpenRouter,
    private val onKeyRemoved: () -> Unit,
) {
    private val mutableView = MutableStateFlow(read())
    private var test: Job? = null

    val view: StateFlow<SettingsView> = mutableView.asStateFlow()

    /** Stores what the dialog holds; an empty [newKey] keeps the stored key. False for a bad key. */
    fun save(
        newKey: String,
        strict: Boolean,
        models: Models,
    ): Boolean {
        settings.strict = strict
        settings.models = models
        val accepted = newKey.isBlank() || settings.saveKey(newKey)
        if (newKey.isNotBlank()) test?.cancel()
        mutableView.value = read(if (accepted) KeyState.Unchanged else KeyState.Invalid)
        return accepted
    }

    fun removeKey() {
        test?.cancel()
        onKeyRemoved()
        settings.removeKey()
        mutableView.value = read()
    }

    /** Sends the stored key to the service to see whether it works. */
    fun testKey() {
        val key = settings.key() ?: return
        test?.cancel()
        mutableView.value = read(KeyState.Testing)
        test = scope.launch { mutableView.value = read(KeyState.Tested(client.check(key))) }
    }

    private fun read(key: KeyState = KeyState.Unchanged) =
        SettingsView(settings.key() != null, settings.strict, settings.models, key)
}
