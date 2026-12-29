package com.jhellerstedt.dawarich.ui

import androidx.lifecycle.viewModelScope
import com.jhellerstedt.dawarich.api.DawarichApiException
import com.jhellerstedt.dawarich.api.TimelinePointInput
import com.jhellerstedt.dawarich.api.models.CreateNoteRequest
import com.jhellerstedt.dawarich.api.models.CreatePlaceRequest
import com.jhellerstedt.dawarich.api.models.DawarichTag
import com.jhellerstedt.dawarich.data.DawarichSettings
import com.jhellerstedt.dawarich.location.Fix
import com.jhellerstedt.dawarich.location.LocationHelper
import com.jhellerstedt.dawarich.util.AddressFormat
import com.jhellerstedt.dawarich.util.TagSuggest
import com.thelightphone.sdk.LightViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.format.DateTimeFormatter

data class UploadPointUiState(
    val note: String = "",
    val tagQuery: String = "",
    val tagSuggestions: List<String> = emptyList(),
    val isTagKeyboardVisible: Boolean = false,
    val locationLabel: String = "Resolving location…",
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val busy: Boolean = false,
    val uploaded: Boolean = false,
)

class UploadPointViewModel(
    private val settings: DawarichSettings,
) : LightViewModel<Boolean>() {
    private val _uiState = MutableStateFlow(UploadPointUiState())
    val uiState: StateFlow<UploadPointUiState> = _uiState.asStateFlow()

    private var knownTags: List<DawarichTag> = emptyList()
    private var fix: Fix? = null
    private var placeNameHint: String? = null

    init {
        viewModelScope.launch { prepare() }
    }

    private suspend fun prepare() {
        knownTags = settings.loadCachedTags()
        refreshSuggestions()
        // Never use GetDefaultLocation for upload — wait for Current GPS.
        fix = LocationHelper.awaitAcceptableCurrentFix()
        val current = fix
        if (current == null) {
            _uiState.update {
                it.copy(
                    locationLabel = "No GPS fix",
                    errorMessage = LocationHelper.NO_UPLOADABLE_GPS_MESSAGE,
                )
            }
            return
        }
        _uiState.update {
            it.copy(locationLabel = AddressFormat.coordinates(current.latitude, current.longitude))
        }
        val connection = settings.getConnection() ?: return
        val client = settings.openClient(connection)
        try {
            val tags = client.listTagsFromPlaces()
            knownTags = tags
            settings.cacheTags(tags)
            refreshSuggestions()
            val nearby = runCatching {
                client.nearbyPlaces(current.latitude, current.longitude)
            }.getOrDefault(emptyList())
            val address = AddressFormat.fromNearby(nearby.firstOrNull())
            placeNameHint = address
            if (address != null) {
                _uiState.update { it.copy(locationLabel = address) }
            }
        } catch (error: DawarichApiException) {
            _uiState.update {
                it.copy(errorMessage = error.message ?: "Could not load tags")
            }
        } catch (error: Exception) {
            _uiState.update {
                it.copy(errorMessage = error.message ?: "Could not load tags")
            }
        } finally {
            client.close()
        }
    }

    fun setNote(note: String) {
        _uiState.update { it.copy(note = note) }
    }

    fun activateTagInput() {
        _uiState.update { state ->
            val next = TagFilterInputState(
                query = state.tagQuery,
                isKeyboardVisible = state.isTagKeyboardVisible,
            ).activateInput()
            state.copy(isTagKeyboardVisible = next.isKeyboardVisible)
        }
        refreshSuggestions()
    }

    fun hideTagKeyboard() {
        _uiState.update { state ->
            val next = TagFilterInputState(
                query = state.tagQuery,
                isKeyboardVisible = state.isTagKeyboardVisible,
            ).hideKeyboard()
            state.copy(isTagKeyboardVisible = next.isKeyboardVisible)
        }
    }

    fun setTagQuery(query: String) {
        _uiState.update { state ->
            val next = TagFilterInputState(
                query = state.tagQuery,
                isKeyboardVisible = state.isTagKeyboardVisible,
            ).updateQuery(query)
            state.copy(
                tagQuery = next.query,
                isTagKeyboardVisible = next.isKeyboardVisible,
            )
        }
        refreshSuggestions()
    }

    fun selectTag(name: String) {
        val committed = TagSuggest.replaceActiveTagFragment(_uiState.value.tagQuery, name)
        _uiState.update {
            it.copy(
                tagQuery = committed,
                isTagKeyboardVisible = false,
            )
        }
        refreshSuggestions()
    }

    private fun refreshSuggestions() {
        val query = _uiState.value.tagQuery
        _uiState.update {
            it.copy(
                tagSuggestions = TagSuggest.filterSuggestions(
                    tags = knownTags,
                    query = query,
                    limit = 2,
                    commaSeparated = true,
                ),
            )
        }
    }

    fun upload() {
        viewModelScope.launch {
            val connection = settings.getConnection()
            if (connection == null) {
                _uiState.update { it.copy(errorMessage = "Set base URL and API key in Settings") }
                return@launch
            }
            val currentFix = fix?.takeIf { LocationHelper.isUploadableFix(it) }
                ?: LocationHelper.awaitAcceptableCurrentFix()
            if (currentFix == null || LocationHelper.isDefaultFix(currentFix)) {
                _uiState.update {
                    it.copy(errorMessage = LocationHelper.NO_UPLOADABLE_GPS_MESSAGE)
                }
                return@launch
            }
            fix = currentFix
            _uiState.update { it.copy(busy = true, errorMessage = null, statusMessage = null) }
            val client = settings.openClient(connection)
            try {
                val timestamp = Instant.ofEpochMilli(
                    LocationHelper.normalizeTimestampMs(currentFix.timestampMs)
                        ?: System.currentTimeMillis(),
                )
                val timestampIso = DateTimeFormatter.ISO_INSTANT.format(timestamp)
                client.uploadTimelinePoints(
                    listOf(
                        TimelinePointInput(
                            latitude = currentFix.latitude,
                            longitude = currentFix.longitude,
                            timestampIso = timestampIso,
                            accuracyMeters = currentFix.accuracyMeters,
                        ),
                    ),
                )

                val noteText = _uiState.value.note.trim()
                val tagNames = TagSuggest.parseTagNames(_uiState.value.tagQuery)
                val tagIds = TagSuggest.resolveIds(knownTags, tagNames)
                val unmatched = tagNames.filter { TagSuggest.resolveId(knownTags, it) == null }
                val extras = mutableListOf<String>()

                if (noteText.isNotEmpty()) {
                    val title = tagNames.firstOrNull()?.takeIf {
                        TagSuggest.resolveId(knownTags, it) == null
                    }
                    client.createNote(
                        CreateNoteRequest(
                            title = title,
                            body = noteText,
                            latitude = currentFix.latitude,
                            longitude = currentFix.longitude,
                            notedAt = timestampIso,
                        ),
                    )
                    extras += "note"
                }

                if (tagIds.isNotEmpty()) {
                    val placeName = noteText.ifBlank {
                        placeNameHint ?: "Manual pin"
                    }
                    client.createPlace(
                        CreatePlaceRequest(
                            name = placeName,
                            latitude = currentFix.latitude,
                            longitude = currentFix.longitude,
                            tagIds = tagIds,
                        ),
                    )
                    extras += "tagged place"
                }
                if (unmatched.isNotEmpty()) {
                    extras += "tag unmatched (not created)"
                }

                val detail = if (extras.isEmpty()) {
                    "Uploaded point"
                } else {
                    "Uploaded point + ${extras.joinToString(", ")}"
                }
                _uiState.update {
                    it.copy(busy = false, uploaded = true, statusMessage = detail)
                }
            } catch (error: DawarichApiException) {
                _uiState.update {
                    it.copy(busy = false, errorMessage = error.message ?: "Upload failed")
                }
            } catch (error: Exception) {
                _uiState.update {
                    it.copy(busy = false, errorMessage = error.message ?: "Upload failed")
                }
            } finally {
                client.close()
            }
        }
    }
}
