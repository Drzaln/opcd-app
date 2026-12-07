package dev.opencode.mobile.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.model.GoUsage
import dev.opencode.mobile.data.net.GoUsageClient
import dev.opencode.mobile.data.net.GoUsageException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Snapshot for the OpenCode Go card. [usage] stays visible while a refresh is in flight so the bars
 * don't flash empty; [error] is a sentence the user can act on (never the request or the key).
 */
data class UsageUiState(
    val usage: GoUsage? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val updatedAt: Long? = null,
)

class UsageViewModel(app: OpenCodeApp) : ViewModel() {

    private val store = app.serverStore
    private val client = GoUsageClient()

    val apiKey: StateFlow<String> = store.openCodeGoApiKey
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    private val _state = MutableStateFlow(UsageUiState())
    val state: StateFlow<UsageUiState> = _state

    /** Bumped per request so an answer for an old key can't overwrite a newer one. */
    private var generation = 0

    /** Persists the key; the settings screen observes [apiKey] and refreshes on the change. */
    fun saveKey(value: String) {
        val clean = value.trim()
        if (clean == apiKey.value) return
        generation++
        _state.value = UsageUiState()
        viewModelScope.launch { store.setOpenCodeGoApiKey(clean.ifBlank { null }) }
    }

    fun clearKey() {
        generation++
        _state.value = UsageUiState()
        viewModelScope.launch { store.setOpenCodeGoApiKey(null) }
    }

    fun refresh() {
        if (_state.value.loading) return
        val request = ++generation
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            val key = store.openCodeGoApiKey.first()
            if (key.isBlank()) {
                if (request == generation) _state.value = UsageUiState()
                return@launch
            }
            try {
                val usage = client.fetch(key)
                if (request == generation) {
                    _state.value = UsageUiState(usage = usage, updatedAt = System.currentTimeMillis())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: GoUsageException) {
                if (request == generation) {
                    _state.value = _state.value.copy(loading = false, error = e.message)
                }
            } catch (e: Exception) {
                if (request == generation) {
                    _state.value = _state.value.copy(
                        loading = false,
                        error = "Couldn't load plan usage. Try again.",
                    )
                }
            }
        }
    }
}
