package com.jhellerstedt.dawarich.ui

import androidx.lifecycle.viewModelScope
import com.jhellerstedt.dawarich.api.DawarichClient
import com.jhellerstedt.dawarich.api.models.DawarichPlace
import com.jhellerstedt.dawarich.api.models.DawarichTag
import com.jhellerstedt.dawarich.data.DawarichQrSession
import com.jhellerstedt.dawarich.data.DawarichSettings
import com.jhellerstedt.dawarich.util.ContinuousTracking
import com.jhellerstedt.dawarich.util.NearbyDefaults
import com.jhellerstedt.dawarich.util.TagSuggest
import com.jhellerstedt.dawarich.util.VisitedPlaceSuggest
import com.thelightphone.sdk.LightViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Which Settings tag field currently owns the embedded keyboard. */
enum class SettingsTagField {
    Nearby1,
    Nearby2,
    Star,
}

data class SettingsUiState(
    val baseUrl: String = "",
    val hasApiKey: Boolean = false,
    /** Display label for star tag (name when known, else numeric id). */
    val starTagLabel: String = "",
    val starTagId: String = "",
    val autoUploadEnabled: Boolean = true,
    /** Two preferred nearby tag name slots (blank = unset). */
    val preferredNearbyTags: List<String> = listOf("", ""),
    /** Live draft while editing a tag field with the embedded keyboard. */
    val tagDraftQuery: String = "",
    val tagSuggestions: List<String> = emptyList(),
    val editingField: SettingsTagField? = null,
    val isTagKeyboardVisible: Boolean = false,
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
    private var cachedPlaces: List<DawarichPlace> = emptyList()
    private var starTagId: Int? = null

    init {
        viewModelScope.launch { reload() }
    }

    suspend fun reload() {
        val connection = settings.getConnection()
        val preferred = settings.loadPreferredNearbyTags()
        knownTags = TagSuggest.uniqueSorted(settings.loadCachedTags())
        cachedPlaces = settings.loadCachedPlaces()
        val starId = connection?.starTagId
        starTagId = starId
        _uiState.update {
            it.copy(
                baseUrl = connection?.baseUrl.orEmpty(),
                hasApiKey = connection != null,
                starTagId = starId?.toString().orEmpty(),
                starTagLabel = starTagDisplay(starId),
                autoUploadEnabled = connection?.autoUploadEnabled
                    ?: settings.isAutoUploadEnabled(),
                preferredNearbyTags = preferred,
                tagDraftQuery = "",
                tagSuggestions = emptyList(),
                editingField = null,
                isTagKeyboardVisible = false,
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

    fun activateTagField(field: SettingsTagField) {
        val current = when (field) {
            SettingsTagField.Nearby1 -> _uiState.value.preferredNearbyTags.getOrElse(0) { "" }
            SettingsTagField.Nearby2 -> _uiState.value.preferredNearbyTags.getOrElse(1) { "" }
            SettingsTagField.Star -> _uiState.value.starTagLabel
        }
        val input = TagFilterInputState(query = current, isKeyboardVisible = false).activateInput()
        _uiState.update {
            it.copy(
                editingField = field,
                tagDraftQuery = input.query,
                isTagKeyboardVisible = input.isKeyboardVisible,
                tagSuggestions = suggestionsFor(field, input.query),
                statusMessage = null,
                errorMessage = null,
            )
        }
    }

    fun hideTagKeyboard() {
        val state = _uiState.value
        val field = state.editingField
        val draft = state.tagDraftQuery
        _uiState.update { it.copy(isTagKeyboardVisible = false) }
        if (field == SettingsTagField.Star &&
            VisitedPlaceSuggest.isVisitedPlaceRow(draft, cachedPlaces)
        ) {
            // Dismissing a place suggestion must not save the place name as the Star tag.
            commitTagField(field, starTagDisplay(starTagId))
        } else if (field != null) {
            commitTagField(field, draft)
        } else {
            _uiState.update {
                it.copy(
                    editingField = null,
                    tagDraftQuery = "",
                    tagSuggestions = emptyList(),
                )
            }
        }
    }

    fun setTagDraftQuery(query: String) {
        val field = _uiState.value.editingField ?: return
        val input = TagFilterInputState(
            query = _uiState.value.tagDraftQuery,
            isKeyboardVisible = _uiState.value.isTagKeyboardVisible,
        ).updateQuery(query)
        _uiState.update {
            it.copy(
                editingField = field,
                tagDraftQuery = input.query,
                isTagKeyboardVisible = input.isKeyboardVisible,
                tagSuggestions = suggestionsFor(field, input.query),
            )
        }
    }

    fun selectTagSuggestion(name: String) {
        val field = _uiState.value.editingField ?: return
        val committed = if (field == SettingsTagField.Star &&
            VisitedPlaceSuggest.isVisitedPlaceRow(name, cachedPlaces)
        ) {
            // Place rows are shown with the Star tag; committing Star keeps the tag field valid.
            starTagDisplay(starTagId)
        } else {
            name
        }
        commitTagField(field, committed)
    }

    private fun suggestionsFor(field: SettingsTagField, query: String): List<String> {
        if (field == SettingsTagField.Star) {
            return VisitedPlaceSuggest.suggestions(
                places = cachedPlaces,
                tags = knownTags,
                query = query,
                starTagId = starTagId,
                limit = 2,
                leadWithVisitedPlace = true,
            )
        }
        return TagSuggest.filterSuggestions(
            tags = knownTags,
            query = query,
            limit = 2,
        )
    }

    fun savePreferredNearbyTag(slot: Int, raw: String) {
        require(slot in 0 until NearbyDefaults.SLOT_COUNT)
        commitTagField(
            if (slot == 0) SettingsTagField.Nearby1 else SettingsTagField.Nearby2,
            raw,
        )
    }

    fun selectPreferredNearbySuggestion(slot: Int, name: String) {
        savePreferredNearbyTag(slot, name)
    }

    private fun commitTagField(field: SettingsTagField, raw: String) {
        viewModelScope.launch {
            when (field) {
                SettingsTagField.Nearby1 -> persistPreferred(0, raw)
                SettingsTagField.Nearby2 -> persistPreferred(1, raw)
                SettingsTagField.Star -> persistStarTag(raw)
            }
        }
    }

    private suspend fun persistPreferred(slot: Int, raw: String) {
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
                tagDraftQuery = "",
                tagSuggestions = emptyList(),
                editingField = null,
                isTagKeyboardVisible = false,
                statusMessage = label,
                errorMessage = null,
            )
        }
    }

    private suspend fun persistStarTag(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            settings.saveStarTagId(null)
            _uiState.update {
                it.copy(
                    starTagId = "",
                    starTagLabel = "",
                    tagDraftQuery = "",
                    tagSuggestions = emptyList(),
                    editingField = null,
                    isTagKeyboardVisible = false,
                    statusMessage = "Cleared star tag",
                    errorMessage = null,
                )
            }
            return
        }
        val byName = TagSuggest.uniqueSorted(knownTags)
            .firstOrNull { it.name.equals(trimmed, ignoreCase = true) }
        val id = byName?.id ?: trimmed.toIntOrNull()
        if (id == null) {
            _uiState.update {
                it.copy(
                    errorMessage = "Pick a known tag (or enter its numeric id)",
                    statusMessage = null,
                    isTagKeyboardVisible = false,
                    editingField = null,
                    tagDraftQuery = "",
                    tagSuggestions = emptyList(),
                )
            }
            return
        }
        settings.saveStarTagId(id)
        _uiState.update {
            it.copy(
                starTagId = id.toString(),
                starTagLabel = starTagDisplay(id),
                tagDraftQuery = "",
                tagSuggestions = emptyList(),
                editingField = null,
                isTagKeyboardVisible = false,
                statusMessage = "Saved star tag",
                errorMessage = null,
            )
        }
    }

    private fun starTagDisplay(id: Int?): String {
        if (id == null) return ""
        return TagSuggest.uniqueSorted(knownTags).firstOrNull { it.id == id }?.name
            ?: id.toString()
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

    // Back-compat aliases used by older call sites / tests.
    val preferredTagSuggestions: List<String>
        get() = _uiState.value.tagSuggestions
    val editingPreferredSlot: Int?
        get() = when (_uiState.value.editingField) {
            SettingsTagField.Nearby1 -> 0
            SettingsTagField.Nearby2 -> 1
            else -> null
        }
    val isPreferredKeyboardVisible: Boolean
        get() = _uiState.value.isTagKeyboardVisible &&
            _uiState.value.editingField != SettingsTagField.Star
    val preferredDraftQuery: String
        get() = _uiState.value.tagDraftQuery

    fun activatePreferredInput(slot: Int) {
        activateTagField(if (slot == 0) SettingsTagField.Nearby1 else SettingsTagField.Nearby2)
    }

    fun hidePreferredKeyboard() = hideTagKeyboard()
    fun setPreferredDraftQuery(query: String) = setTagDraftQuery(query)
}
