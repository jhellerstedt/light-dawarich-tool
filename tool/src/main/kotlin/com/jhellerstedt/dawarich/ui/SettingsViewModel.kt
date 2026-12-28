package com.jhellerstedt.dawarich.ui

import androidx.lifecycle.viewModelScope
import com.jhellerstedt.dawarich.api.DawarichClient
import com.jhellerstedt.dawarich.api.models.DawarichTag
import com.jhellerstedt.dawarich.data.DawarichQrSession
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
    val preferredTagSuggestions: List<String> = emptyList(),
    val editingPreferredSlot: Int? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

class SettingsViewModel(
    private val settings: DawarichSettings,
    private val qrSession: DawarichQrSession = DawarichQrSession(settings),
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
                preferredTagSuggestions = emptyList(),
                editingPreferredSlot = null,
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

    fun saveFromQr(raw: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(statusMessage = "Checking Dawarich connection…", errorMessage = null)
            }
            qrSession.loginFromScan(raw)
                .onSuccess { credentials ->
                    _uiState.update {
                        it.copy(
                            baseUrl = credentials.serverUrl,
                            hasApiKey = true,
                            statusMessage = "Logged in from QR",
                            errorMessage = null,
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            errorMessage = error.message ?: "Could not log in from QR",
                            statusMessage = null,
                        )
                    }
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

    fun savePreferredNearbyTag(slot: Int, raw: String) {
        require(slot in 0 until NearbyDefaults.SLOT_COUNT)
        viewModelScope.launch {
            val trimmed = raw.trim()
            val canonical = TagSuggest.uniqueSorted(knownTags)
                .firstOrNull { it.name.equals(trimmed, ignoreCase = true) }
                ?.name
            val toSave = canonical ?: trimmed
            settings.savePreferredNearbyTag(slot, toSave)
            val preferred = settings.loadPreferredNearbyTags()
            val suggestions = if (toSave.isEmpty() || canonical != null) {
                emptyList()
            } else {
                TagSuggest.filterSuggestions(knownTags, query = toSave, limit = 2)
            }
            val label = when {
                toSave.isEmpty() -> "Cleared nearby tag ${slot + 1}"
                canonical != null -> "Saved nearby tag ${slot + 1}"
                suggestions.isNotEmpty() -> "Pick a known tag for slot ${slot + 1}"
                else -> "Saved nearby tag ${slot + 1}"
            }
            _uiState.update {
                it.copy(
                    preferredNearbyTags = preferred,
                    preferredTagSuggestions = suggestions,
                    editingPreferredSlot = if (suggestions.isEmpty()) null else slot,
                    statusMessage = label,
                    errorMessage = null,
                )
            }
        }
    }

    fun selectPreferredNearbySuggestion(slot: Int, name: String) {
        savePreferredNearbyTag(slot, name)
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
