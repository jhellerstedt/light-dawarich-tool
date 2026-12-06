package com.jhellerstedt.dawarich.ui

import androidx.lifecycle.viewModelScope
import com.jhellerstedt.dawarich.api.DawarichClient
import com.jhellerstedt.dawarich.api.DawarichQrCredentials
import com.jhellerstedt.dawarich.api.models.DawarichTag
import com.jhellerstedt.dawarich.data.DawarichSettings
import com.jhellerstedt.dawarich.util.ContinuousTracking
import com.jhellerstedt.dawarich.util.NearbyDefaults
import com.jhellerstedt.dawarich.util.TagSuggest
import com.thelightphone.sdk.LightViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val baseUrl: String = "",
    val hasApiKey: Boolean = false,
    val starTagId: String = "",
    val autoUploadEnabled: Boolean = true,
    /** Two preferred nearby tag name slots (blank = unset). */
    val preferredNearbyTags: List<String> = listOf("", ""),
    /** Live draft while editing a preferred slot with the embedded keyboard. */
    val preferredDraftQuery: String = "",
    val preferredTagSuggestions: List<String> = emptyList(),
    val editingPreferredSlot: Int? = null,
    val isPreferredKeyboardVisible: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

class SettingsViewModel(
    private val settings: DawarichSettings,
) : LightViewModel<Unit>() {
    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private var knownTags: List<DawarichTag> = emptyList()

    init {
        viewModelScope.launch { reload() }
    }

    suspend fun reload() {
        val connection = settings.getConnection()
        val preferred = settings.loadPreferredNearbyTags()
        knownTags = TagSuggest.uniqueSorted(settings.loadCachedTags())
        _uiState.update {
            it.copy(
                baseUrl = connection?.baseUrl.orEmpty(),
                hasApiKey = connection != null,
                starTagId = connection?.starTagId?.toString().orEmpty(),
                autoUploadEnabled = connection?.autoUploadEnabled
                    ?: settings.isAutoUploadEnabled(),
                preferredNearbyTags = preferred,
                preferredDraftQuery = "",
                preferredTagSuggestions = emptyList(),
                editingPreferredSlot = null,
                isPreferredKeyboardVisible = false,
            )
        }
    }

    fun saveBaseUrl(raw: String) {
        viewModelScope.launch {
            val error = DawarichClient.baseUrlSchemeError(raw)
            if (error != null) {
                _uiState.update { it.copy(errorMessage = error, statusMessage = null) }
                return@launch
            }
            settings.saveBaseUrl(raw)
            _uiState.update {
                it.copy(
                    baseUrl = DawarichClient.normalizeBaseUrl(raw),
                    statusMessage = "Saved server URL",
                    errorMessage = null,
                )
            }
        }
    }

    fun saveApiKey(raw: String) {
        viewModelScope.launch {
            if (raw.isBlank()) {
                _uiState.update { it.copy(errorMessage = "API key is required", statusMessage = null) }
                return@launch
            }
            settings.saveApiKey(raw)
            _uiState.update {
                it.copy(hasApiKey = true, statusMessage = "Saved API key", errorMessage = null)
            }
        }
    }

    fun saveFromQr(credentials: DawarichQrCredentials) {
        viewModelScope.launch {
            settings.saveConnection(credentials.serverUrl, credentials.apiKey)
            _uiState.update {
                it.copy(
                    baseUrl = credentials.serverUrl,
                    hasApiKey = true,
                    statusMessage = "Logged in from QR",
                    errorMessage = null,
                )
            }
        }
    }

    fun onQrScanFailed(error: Throwable) {
        if (error is ScanCancelled) return
        _uiState.update {
            it.copy(
                errorMessage = error.message ?: "Could not read Dawarich QR",
                statusMessage = null,
            )
        }
    }

    fun saveStarTagId(raw: String) {
        viewModelScope.launch {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) {
                settings.saveStarTagId(null)
                _uiState.update {
                    it.copy(starTagId = "", statusMessage = "Cleared star tag filter", errorMessage = null)
                }
                return@launch
            }
            val id = trimmed.toIntOrNull()
            if (id == null) {
                _uiState.update { it.copy(errorMessage = "Star tag id must be a number", statusMessage = null) }
                return@launch
            }
            settings.saveStarTagId(id)
            _uiState.update {
                it.copy(starTagId = id.toString(), statusMessage = "Saved star tag id", errorMessage = null)
            }
        }
    }

    fun toggleAutoUpload() {
        viewModelScope.launch {
            val next = !_uiState.value.autoUploadEnabled
            settings.saveAutoUploadEnabled(next)
            _uiState.update {
                it.copy(
                    autoUploadEnabled = next,
                    statusMessage = ContinuousTracking.toggleStatusMessage(next),
                    errorMessage = null,
                )
            }
        }
    }

    fun activatePreferredInput(slot: Int) {
        require(slot in 0 until NearbyDefaults.SLOT_COUNT)
        val current = _uiState.value.preferredNearbyTags.getOrElse(slot) { "" }
        val input = TagFilterInputState(query = current, isKeyboardVisible = false).activateInput()
        _uiState.update {
            it.copy(
                editingPreferredSlot = slot,
                preferredDraftQuery = input.query,
                isPreferredKeyboardVisible = input.isKeyboardVisible,
                preferredTagSuggestions = TagSuggest.filterSuggestions(
                    tags = knownTags,
                    query = input.query,
                    limit = 2,
                ),
                statusMessage = null,
                errorMessage = null,
            )
        }
    }

    fun hidePreferredKeyboard() {
        val state = _uiState.value
        val slot = state.editingPreferredSlot
        val draft = state.preferredDraftQuery
        // Hide immediately so the reserved strip/keyboard leave the layout without waiting on I/O.
        _uiState.update { it.copy(isPreferredKeyboardVisible = false) }
        if (slot != null) {
            // Commit the draft on dismiss (same as Return).
            persistPreferredNearbyTag(slot, draft, hideKeyboard = true)
        } else {
            _uiState.update {
                it.copy(
                    editingPreferredSlot = null,
                    preferredDraftQuery = "",
                    preferredTagSuggestions = emptyList(),
                )
            }
        }
    }

    fun setPreferredDraftQuery(query: String) {
        val slot = _uiState.value.editingPreferredSlot ?: return
        val input = TagFilterInputState(
            query = _uiState.value.preferredDraftQuery,
            isKeyboardVisible = _uiState.value.isPreferredKeyboardVisible,
        ).updateQuery(query)
        _uiState.update {
            it.copy(
                editingPreferredSlot = slot,
                preferredDraftQuery = input.query,
                isPreferredKeyboardVisible = input.isKeyboardVisible,
                preferredTagSuggestions = TagSuggest.filterSuggestions(
                    tags = knownTags,
                    query = input.query,
                    limit = 2,
                ),
            )
        }
    }

    fun savePreferredNearbyTag(slot: Int, raw: String) {
        require(slot in 0 until NearbyDefaults.SLOT_COUNT)
        persistPreferredNearbyTag(slot, raw)
    }

    fun selectPreferredNearbySuggestion(slot: Int, name: String) {
        require(slot in 0 until NearbyDefaults.SLOT_COUNT)
        val input = TagFilterInputState(
            query = _uiState.value.preferredDraftQuery,
            isKeyboardVisible = true,
        ).selectSuggestion(name)
        persistPreferredNearbyTag(slot, input.query, hideKeyboard = !input.isKeyboardVisible)
    }

    private fun persistPreferredNearbyTag(
        slot: Int,
        raw: String,
        hideKeyboard: Boolean = true,
    ) {
        viewModelScope.launch {
            val trimmed = raw.trim()
            val canonical = TagSuggest.uniqueSorted(knownTags)
                .firstOrNull { it.name.equals(trimmed, ignoreCase = true) }
                ?.name
            val toSave = canonical ?: trimmed
            settings.savePreferredNearbyTag(slot, toSave)
            val preferred = settings.loadPreferredNearbyTags()
            val label = when {
                toSave.isEmpty() -> "Cleared nearby tag ${slot + 1}"
                else -> "Saved nearby tag ${slot + 1}"
            }
            _uiState.update {
                it.copy(
                    preferredNearbyTags = preferred,
                    preferredDraftQuery = if (hideKeyboard) "" else toSave,
                    preferredTagSuggestions = if (hideKeyboard) {
                        emptyList()
                    } else {
                        TagSuggest.filterSuggestions(knownTags, query = toSave, limit = 2)
                    },
                    editingPreferredSlot = if (hideKeyboard) null else slot,
                    isPreferredKeyboardVisible = !hideKeyboard && it.isPreferredKeyboardVisible,
                    statusMessage = label,
                    errorMessage = null,
                )
            }
        }
    }

    fun clearAll() {
        viewModelScope.launch {
            val autoUpload = settings.isAutoUploadEnabled()
            val preferred = settings.loadPreferredNearbyTags()
            settings.clearCredentials()
            _uiState.update {
                SettingsUiState(
                    autoUploadEnabled = autoUpload,
                    preferredNearbyTags = preferred,
                    statusMessage = "Cleared Dawarich settings",
                )
            }
        }
    }
}
