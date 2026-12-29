package com.jhellerstedt.dawarich.ui

import androidx.lifecycle.viewModelScope
import com.jhellerstedt.dawarich.api.DawarichClient
import com.jhellerstedt.dawarich.api.DawarichHttpTransport
import com.jhellerstedt.dawarich.api.TimelinePointInput
import com.jhellerstedt.dawarich.api.models.DawarichPlace
import com.jhellerstedt.dawarich.data.DawarichConnection
import com.jhellerstedt.dawarich.data.DawarichQrSession
import com.jhellerstedt.dawarich.data.DawarichSettings
import com.jhellerstedt.dawarich.location.Fix
import com.jhellerstedt.dawarich.location.LocationHelper
import com.jhellerstedt.dawarich.util.AddressFormat
import com.jhellerstedt.dawarich.util.ContinuousTracking
import com.jhellerstedt.dawarich.util.LocationDisplay
import com.jhellerstedt.dawarich.util.LocationPhase
import com.jhellerstedt.dawarich.util.NearbyDefaults
import com.jhellerstedt.dawarich.util.NearbyTagSection
import com.jhellerstedt.dawarich.util.OpenLocationUx
import com.jhellerstedt.dawarich.util.PlaceDistance
import com.jhellerstedt.dawarich.util.ServerReachability
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SimpleLightScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.format.DateTimeFormatter

data class HomeUiState(
    val configured: Boolean = false,
    val autoUploadEnabled: Boolean = true,
    val fix: Fix? = null,
    val addressLabel: String? = null,
    /** Open-tool location line: updating → Ready (Current GPS) or Unavailable. */
    val locationPhase: LocationPhase = LocationPhase.Updating,
    /** True after open-upload or explicit Refresh upload POSTs successfully. */
    val openUploadSucceeded: Boolean = false,
    /** Sections: one per preferred tag (2 places each), or a single Nearest fallback. */
    val nearestSections: List<NearbyTagSection> = emptyList(),
    /** Flat list kept for tests / callers that still read nearestPlaces. */
    val nearestPlaces: List<PlaceDistance> = emptyList(),
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val busy: Boolean = false,
)

internal interface HomeGateway {
    val autoUploadEnabled: Flow<Boolean>
    suspend fun getConnection(): DawarichConnection?
    suspend fun isAutoUploadEnabled(): Boolean
    suspend fun loadCachedPlaces(): List<DawarichPlace>
    suspend fun loadPreferredNearbyTags(): List<String>
    suspend fun awaitAcceptableCurrentFix(): Fix?
    suspend fun reverseGeocode(connection: DawarichConnection, fix: Fix): String?
    suspend fun uploadFix(connection: DawarichConnection, fix: Fix)
    /** Drop pooled OkHttp sockets after a phone-side path break. */
    fun resetHttpTransport()
}

private class DefaultHomeGateway(
    private val settings: DawarichSettings,
) : HomeGateway {
    override val autoUploadEnabled: Flow<Boolean> = settings.autoUploadEnabled

    override suspend fun getConnection(): DawarichConnection? = settings.getConnection()

    override suspend fun isAutoUploadEnabled(): Boolean = settings.isAutoUploadEnabled()

    override suspend fun loadCachedPlaces(): List<DawarichPlace> = settings.loadCachedPlaces()

    override suspend fun loadPreferredNearbyTags(): List<String> =
        settings.loadPreferredNearbyTags()

    override suspend fun awaitAcceptableCurrentFix(): Fix? =
        LocationHelper.awaitAcceptableCurrentFix()

    override suspend fun reverseGeocode(connection: DawarichConnection, fix: Fix): String? {
        val client = settings.openClient(connection)
        return try {
            val nearby = client.nearbyPlaces(fix.latitude, fix.longitude)
            AddressFormat.fromNearby(nearby.firstOrNull())
        } finally {
            client.close()
        }
    }

    override suspend fun uploadFix(connection: DawarichConnection, fix: Fix) {
        val client = settings.openClient(connection)
        try {
            val timestamp = Instant.ofEpochMilli(
                LocationHelper.normalizeTimestampMs(fix.timestampMs) ?: System.currentTimeMillis(),
            )
            client.uploadTimelinePoints(
                listOf(
                    TimelinePointInput(
                        latitude = fix.latitude,
                        longitude = fix.longitude,
                        timestampIso = DateTimeFormatter.ISO_INSTANT.format(timestamp),
                        accuracyMeters = fix.accuracyMeters,
                    ),
                ),
            )
        } finally {
            client.close()
        }
    }

    override fun resetHttpTransport() {
        DawarichHttpTransport.reset()
    }
}

class HomeViewModel internal constructor(
    private val gateway: HomeGateway,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val qrSession: DawarichQrSession? = null,
) : LightViewModel<Unit>() {
    constructor(settings: DawarichSettings) : this(
        DefaultHomeGateway(settings),
        qrSession = DawarichQrSession(settings),
    )

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var cachedPlaces: List<DawarichPlace> = emptyList()
    private var preferredNearbyTags: List<String> = listOf("", "")
    private var geocodeJob: Job? = null
    private var uploadedOnOpen = false
    private var forceUploadForCurrentResolve = false
    private var openLocationJob: Job? = null
    private var uploadOnOpenJob: Job? = null
    private var openMinFreshTimestampMs: Long? = null
    private var lastServerSuccessMs: Long? = null
    /** First failure after the last success; cleared on success so the stall window sticks. */
    private var unresolvedFailureSinceMs: Long? = null
    private var geocodeStartedMs: Long? = null
    private var uploadStartedMs: Long? = null

    init {
        viewModelScope.launch {
            refreshConnection()
            reloadNearestPreview()
        }
        viewModelScope.launch {
            gateway.autoUploadEnabled.collect { enabled ->
                _uiState.update { it.copy(autoUploadEnabled = enabled) }
                maybeUploadOnOpen()
            }
        }
        // Paint <updating …> immediately; onScreenShow restarts the full wait.
        applyHomeEnterReset(forceUpload = false)
    }

    /**
     * Light calls this on activity resume and when Home returns to the top of
     * the back stack. Re-run updating → Current GPS → optional ✅ every time so
     * a retained ViewModel never keeps painting the previous Ready point.
     */
    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        onHomeShown()
    }

    internal fun onHomeShown() {
        restartOpenLocationResolve(forceUpload = false)
    }

    override fun onScreenHide(screen: SimpleLightScreen<Unit>) {
        openLocationJob?.cancel()
    }

    override fun onAppPause() {
        openLocationJob?.cancel()
    }

    /**
     * Manual refresh from the Home bottom bar: reset HTTP transport, force fresh
     * GPS acquisition, refresh connection/places/geocode, and upload the new
     * point when signed in (even if continuous tracking is off).
     */
    fun refreshLocation() {
        clearMessages()
        refreshConnection()
        restartOpenLocationResolve(forceUpload = true)
    }

    fun refreshConnection() {
        viewModelScope.launch {
            val connection = gateway.getConnection()
            _uiState.update {
                it.copy(
                    configured = connection != null,
                    autoUploadEnabled = connection?.autoUploadEnabled
                        ?: gateway.isAutoUploadEnabled(),
                )
            }
            reloadNearestPreview()
            maybeUploadOnOpen()
        }
    }

    fun onFix(fix: Fix?) {
        val state = _uiState.value
        if (!OpenLocationUx.shouldAcceptLeaseFix(
                phase = state.locationPhase,
                currentFix = state.fix,
                incomingFix = fix,
                minTimestampMs = openMinFreshTimestampMs,
                nowMs = nowMs(),
            )
        ) {
            return
        }
        val acceptedFix = fix ?: return
        val wasUnavailable = state.locationPhase == LocationPhase.Unavailable
        _uiState.update {
            it.copy(
                fix = acceptedFix,
                locationPhase = if (wasUnavailable) LocationPhase.Ready else it.locationPhase,
            )
        }
        recomputeNearest()
        recoverIfServerStalled()
        requestReverseGeocode(acceptedFix)
        maybeUploadOnOpen()
    }

    /** Reload cached places / preferred tags and refresh the home nearby preview. */
    fun reloadNearestPreview() {
        viewModelScope.launch {
            cachedPlaces = gateway.loadCachedPlaces()
            preferredNearbyTags = gateway.loadPreferredNearbyTags()
            recomputeNearest()
        }
    }

    private fun recomputeNearest() {
        val origin = _uiState.value.fix?.toLatLng()
        val sections = if (origin == null) {
            emptyList()
        } else {
            NearbyDefaults.selectSections(
                origin = origin,
                places = cachedPlaces,
                preferredTagNames = preferredNearbyTags,
                placesPerTag = NearbyDefaults.PLACES_PER_TAG,
                fallbackLimit = HOME_NEAREST_LIMIT,
            )
        }
        _uiState.update {
            it.copy(
                nearestSections = sections,
                nearestPlaces = sections.flatMap { section -> section.places },
            )
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    fun saveFromQr(raw: String) {
        val session = qrSession ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(statusMessage = "Checking Dawarich connection…", errorMessage = null)
            }
            session.loginFromScan(raw)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            configured = true,
                            statusMessage = "Logged in from QR",
                            errorMessage = null,
                        )
                    }
                    refreshConnection()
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

    private fun applyHomeEnterReset(forceUpload: Boolean) {
        val reset = OpenLocationUx.homeEnterReset()
        uploadedOnOpen = OpenLocationUx.uploadLatchAfterHomeEnter()
        forceUploadForCurrentResolve = forceUpload
        cancelServerJobs()
        _uiState.update {
            it.copy(
                locationPhase = reset.locationPhase,
                fix = reset.fix,
                addressLabel = reset.addressLabel,
                openUploadSucceeded = reset.openUploadSucceeded,
                statusMessage = reset.statusMessage,
                nearestPlaces = emptyList(),
                nearestSections = emptyList(),
            )
        }
    }

    /**
     * Every home enter / tool resume / explicit Refresh: reset HTTP transport,
     * clear any previous location string, show `<updating …>` for at least
     * [OpenLocationUx.MIN_UPDATING_VISIBLE], wait for an acceptable fresh
     * Current GPS fix (never stale cached or Default), then mark
     * [LocationPhase.Ready] (coordinates on the location line), reverse-geocode
     * in the background for an optional place label, refresh nearest places,
     * and upload when continuous tracking is on or [forceUpload] is true
     * (explicit Refresh tap).
     *
     * Reverse-geocode null / blank / error must not keep `<updating …>`, block
     * the coordinate fallback, or gate the timeline upload — airport tarmac
     * and other no-nearest-address cases still leave Updating once GPS is good.
     */
    private fun restartOpenLocationResolve(forceUpload: Boolean) {
        openLocationJob?.cancel()
        gateway.resetHttpTransport()
        applyHomeEnterReset(forceUpload = forceUpload)
        val startedAtMs = nowMs()
        openMinFreshTimestampMs =
            startedAtMs - LocationHelper.FRESHNESS_CLOCK_SKEW_TOLERANCE.inWholeMilliseconds
        openLocationJob = viewModelScope.launch {
            val fix = gateway.awaitAcceptableCurrentFix()
            val holdMs = OpenLocationUx.holdRemainingMs(
                elapsedMs = nowMs() - startedAtMs,
            )
            if (holdMs > 0L) {
                sleep(holdMs)
            }
            val validFix = fix?.takeIf {
                LocationHelper.isUploadableFix(
                    fix = it,
                    nowMs = nowMs(),
                    minTimestampMs = openMinFreshTimestampMs,
                )
            }
            if (validFix == null) {
                forceUploadForCurrentResolve = false
                _uiState.update {
                    it.copy(
                        locationPhase = LocationPhase.Unavailable,
                        openUploadSucceeded = false,
                        // Location line carries "No GPS yet"; no second status row.
                        statusMessage = null,
                    )
                }
                return@launch
            }
            _uiState.update {
                it.copy(
                    locationPhase = LocationPhase.Ready,
                    fix = validFix,
                    openUploadSucceeded = false,
                )
            }
            cachedPlaces = gateway.loadCachedPlaces()
            preferredNearbyTags = gateway.loadPreferredNearbyTags()
            recomputeNearest()
            requestReverseGeocode(validFix)
            maybeUploadOnOpen()
        }
    }

    /**
     * Quiet once-per-resolve timeline upload when continuous tracking is enabled
     * or when triggered by an explicit Home Refresh tap.
     * Runs only after [restartOpenLocationResolve] has a Ready fresh Current fix.
     * Never uploads stale cached fixes or the LightOS default location.
     * Latches [uploadedOnOpen] only after a successful POST so a failed/hung
     * attempt can retry on the next lease poll, Refresh, or home re-enter
     * without requiring a phone hard power cycle.
     */
    private fun maybeUploadOnOpen() {
        val forceUpload = forceUploadForCurrentResolve
        if (!ContinuousTracking.shouldUploadOnOpen(
                enabled = _uiState.value.autoUploadEnabled,
                configured = _uiState.value.configured,
                alreadyUploadedThisOpen = uploadedOnOpen,
                forceUpload = forceUpload,
            )
        ) {
            return
        }
        if (_uiState.value.locationPhase != LocationPhase.Ready) return
        val fix = _uiState.value.fix?.takeIf {
            LocationHelper.isUploadableFix(
                fix = it,
                nowMs = nowMs(),
                minTimestampMs = openMinFreshTimestampMs,
            )
        } ?: return
        if (uploadOnOpenJob?.isActive == true) return
        uploadStartedMs = nowMs()
        uploadOnOpenJob = viewModelScope.launch {
            val connection = gateway.getConnection() ?: return@launch
            if (!forceUpload && !gateway.isAutoUploadEnabled()) return@launch
            try {
                gateway.uploadFix(connection, fix)
                markServerSuccess()
                uploadedOnOpen = true
                forceUploadForCurrentResolve = false
                _uiState.update {
                    it.copy(
                        openUploadSucceeded = true,
                        statusMessage = null,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                markServerFailure()
                _uiState.update {
                    it.copy(
                        openUploadSucceeded = false,
                        statusMessage = stallOrUploadFailureMessage(forceUpload = forceUpload),
                    )
                }
            } finally {
                uploadStartedMs = null
            }
        }
    }

    /**
     * Best-effort nearby address for the Ready location line. Never changes
     * [LocationPhase]; failures leave [HomeUiState.addressLabel] null so
     * [LocationDisplay] keeps showing GPS coordinates.
     */
    private fun requestReverseGeocode(fix: Fix) {
        geocodeJob?.cancel()
        geocodeStartedMs = nowMs()
        geocodeJob = viewModelScope.launch {
            val connection = gateway.getConnection()
            if (connection == null) {
                _uiState.update { it.copy(addressLabel = null) }
                return@launch
            }
            try {
                val label = gateway.reverseGeocode(connection, fix)
                markServerSuccess()
                _uiState.update {
                    it.copy(
                        addressLabel = label,
                        statusMessage = if (it.statusMessage == ServerReachability.STALL_STATUS) {
                            null
                        } else {
                            it.statusMessage
                        },
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                markServerFailure()
                _uiState.update {
                    it.copy(
                        addressLabel = null,
                        statusMessage = stallOrUploadFailureMessage(
                            forceUpload = forceUploadForCurrentResolve,
                            geocodeOnly = true,
                        ),
                    )
                }
            } finally {
                geocodeStartedMs = null
            }
        }
    }

    /**
     * When GPS keeps moving but nearby/points have not succeeded for
     * [ServerReachability.SERVER_STALL_AFTER_MS], cancel hung work, reset OkHttp,
     * surface a Refresh hint, and let the caller retry geocode/upload.
     */
    private fun recoverIfServerStalled() {
        cancelHungServerJobs()
        val state = _uiState.value
        val stalled = ServerReachability.isStalled(
            configured = state.configured,
            locationReady = state.locationPhase == LocationPhase.Ready,
            nowMs = nowMs(),
            unresolvedFailureSinceMs = unresolvedFailureSinceMs,
        )
        if (!stalled) return
        cancelServerJobs()
        gateway.resetHttpTransport()
        _uiState.update { it.copy(statusMessage = ServerReachability.STALL_STATUS) }
    }

    private fun cancelHungServerJobs() {
        val now = nowMs()
        if (ServerReachability.shouldCancelHungJob(
                nowMs = now,
                jobStartedMs = geocodeStartedMs,
                requestTimeoutMs = DawarichClient.REQUEST_TIMEOUT_MS,
            )
        ) {
            geocodeJob?.cancel()
            geocodeJob = null
            geocodeStartedMs = null
            markServerFailure()
            gateway.resetHttpTransport()
        }
        if (ServerReachability.shouldCancelHungJob(
                nowMs = now,
                jobStartedMs = uploadStartedMs,
                requestTimeoutMs = DawarichClient.REQUEST_TIMEOUT_MS,
            )
        ) {
            uploadOnOpenJob?.cancel()
            uploadOnOpenJob = null
            uploadStartedMs = null
            markServerFailure()
            gateway.resetHttpTransport()
        }
    }

    private fun cancelServerJobs() {
        uploadOnOpenJob?.cancel()
        uploadOnOpenJob = null
        uploadStartedMs = null
        geocodeJob?.cancel()
        geocodeJob = null
        geocodeStartedMs = null
    }

    private fun markServerSuccess() {
        lastServerSuccessMs = nowMs()
        unresolvedFailureSinceMs = null
    }

    private fun markServerFailure() {
        if (unresolvedFailureSinceMs == null) {
            unresolvedFailureSinceMs = nowMs()
        }
    }

    private fun stallOrUploadFailureMessage(
        forceUpload: Boolean,
        geocodeOnly: Boolean = false,
    ): String? {
        val state = _uiState.value
        if (state.statusMessage == ServerReachability.STALL_STATUS ||
            ServerReachability.isStalled(
                configured = state.configured,
                locationReady = state.locationPhase == LocationPhase.Ready,
                nowMs = nowMs(),
                unresolvedFailureSinceMs = unresolvedFailureSinceMs,
            )
        ) {
            return ServerReachability.STALL_STATUS
        }
        // Geocode failure alone keeps any existing upload status; otherwise quiet.
        if (geocodeOnly) return state.statusMessage
        return if (forceUpload) "Upload failed" else "Upload on open failed"
    }

    fun locationLine(state: HomeUiState = _uiState.value): String =
        LocationDisplay.format(
            phase = state.locationPhase,
            fix = state.fix,
            addressLabel = state.addressLabel,
            openUploadSucceeded = state.openUploadSucceeded,
        )

    companion object {
        /** Home nested preview shows only this many nearest places. */
        const val HOME_NEAREST_LIMIT = 2
    }
}
