package com.jhellerstedt.dawarich.location

import android.Manifest
import com.jhellerstedt.dawarich.util.LatLng
import com.thelightphone.sdk.callRemoteServiceMethod
import com.thelightphone.sdk.checkPermission
import com.thelightphone.sdk.shared.LightServiceMethod
import com.thelightphone.sdk.shared.asKotlinResult
import com.thelightphone.sdk.shared.getOrNull
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

data class Fix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Double? = null,
    val timestampMs: Long? = null,
    val source: FixSource,
) {
    fun toLatLng(): LatLng = LatLng(latitude, longitude)
}

enum class FixSource {
    Current,
    Default,
}

/**
 * LightOS location lease helper.
 *
 * Call [RequestLocationUpdates] while the tool is open, renew about every 20s
 * (lease ~30s), poll [GetCurrentLocation], and fall back to [GetDefaultLocation]
 * when the current fix is null. Always [ReleaseLocationUpdates] on exit.
 */
object LocationHelper {
    val RENEW_INTERVAL = 20.seconds
    /** Default poll while actively using Places / Upload screens. */
    val POLL_INTERVAL = 2.seconds

    /**
     * Home screen GPS / nearest-preview poll. Slower than [POLL_INTERVAL] to
     * cut battery and reverse-geocode traffic while the tool sits on home.
     * Documented in README and About.
     */
    val HOME_POLL_INTERVAL = 30.seconds

    /**
     * Horizontal accuracy (meters) good enough for the quiet open-upload point.
     * Matches outdoor walking / Directions-class GPS; rejects coarse network
     * first-fixes that often appear the instant [RequestLocationUpdates] starts.
     */
    const val ACCEPTABLE_ACCURACY_METERS = 50.0

    /**
     * How long open-upload waits for an acceptable [GetCurrentLocation] fix.
     * Under the ~30s LightOS lease; long enough for a warm GPS lock after
     * Directions-style AGPS priming, short enough not to stall the open path.
     */
    val OPEN_UPLOAD_MAX_WAIT = 20.seconds

    /** Poll cadence while waiting for open-upload accuracy (faster than home UI). */
    val OPEN_UPLOAD_POLL_INTERVAL = 1.seconds

    suspend fun hasFineLocationPermission(): Boolean {
        val result = checkPermission(Manifest.permission.ACCESS_FINE_LOCATION).asKotlinResult
        return result
            .map { it.permissionResult == LightServiceMethod.GetPermission.Result.Granted }
            .getOrDefault(false)
    }

    suspend fun getDefaultFix(): Fix? {
        val response = callRemoteServiceMethod(LightServiceMethod.GetDefaultLocation, Unit)
            .getOrNull()
        val lat = response?.latitude ?: return null
        val lon = response?.longitude ?: return null
        return Fix(lat, lon, source = FixSource.Default)
    }

    suspend fun getCurrentFixOrNull(): Fix? {
        val response = callRemoteServiceMethod(LightServiceMethod.GetCurrentLocation, Unit)
            .getOrNull()
        val lat = response?.latitude ?: return null
        val lon = response?.longitude ?: return null
        return Fix(
            latitude = lat,
            longitude = lon,
            accuracyMeters = response.accuracyMeters,
            timestampMs = response.timestampMs,
            source = FixSource.Current,
        )
    }

    /**
     * Prefer a live fix; otherwise the user's LightOS default location.
     */
    suspend fun resolveFix(): Fix? =
        getCurrentFixOrNull() ?: getDefaultFix()

    /**
     * Shown when open-upload / manual timeline upload / star-here cannot get a
     * Current GPS fix within [OPEN_UPLOAD_MAX_WAIT]. LightOS
     * [GetDefaultLocation] is intentionally never POSTed to Dawarich — it can
     * be a stale dashboard address.
     */
    const val NO_UPLOADABLE_GPS_MESSAGE =
        "No GPS yet — default location is not uploaded"

    /** True when [fix] came from LightOS [GetDefaultLocation] (not GPS). */
    fun isDefaultFix(fix: Fix): Boolean = fix.source == FixSource.Default

    /**
     * True when [fix] is a live GPS reading with reported accuracy at or under
     * [acceptableAccuracyMeters]. Default-location fallbacks and null accuracy
     * are never acceptable for Dawarich timeline / place POSTs.
     */
    fun isAcceptableForOpenUpload(
        fix: Fix,
        acceptableAccuracyMeters: Double = ACCEPTABLE_ACCURACY_METERS,
    ): Boolean {
        if (fix.source != FixSource.Current) return false
        val accuracy = fix.accuracyMeters ?: return false
        return accuracy.isFinite() && accuracy >= 0.0 && accuracy <= acceptableAccuracyMeters
    }

    /** Alias of [isAcceptableForOpenUpload] for manual upload / star-here paths. */
    fun isUploadableFix(
        fix: Fix,
        acceptableAccuracyMeters: Double = ACCEPTABLE_ACCURACY_METERS,
    ): Boolean = isAcceptableForOpenUpload(fix, acceptableAccuracyMeters)

    /**
     * Keep the Current fix with the smaller (better) [Fix.accuracyMeters].
     * Fixes without accuracy lose to ones that report it.
     */
    fun preferBetterCurrentFix(currentBest: Fix?, candidate: Fix): Fix? {
        if (candidate.source != FixSource.Current) return currentBest
        if (currentBest == null || currentBest.source != FixSource.Current) return candidate
        val bestAcc = currentBest.accuracyMeters
        val candAcc = candidate.accuracyMeters
        return when {
            candAcc == null -> currentBest
            bestAcc == null -> candidate
            candAcc < bestAcc -> candidate
            else -> currentBest
        }
    }

    /**
     * Request location updates and poll [GetCurrentLocation] until accuracy is
     * acceptable or [maxWait] elapses. Does **not** release the lease (home /
     * screen owners still call [ReleaseLocationUpdates]).
     *
     * Returns an acceptable Current fix as soon as one appears; on timeout
     * returns **null** (does not fall back to a coarse Current or
     * [FixSource.Default]). Callers should surface [NO_UPLOADABLE_GPS_MESSAGE].
     *
     * Mirrors Light Directions / ui-demo readiness: ask LightOS to listen, then
     * wait for a fix that reports accuracy rather than uploading the first
     * cached or default coordinate.
     */
    suspend fun awaitAcceptableCurrentFix(
        maxWait: Duration = OPEN_UPLOAD_MAX_WAIT,
        pollInterval: Duration = OPEN_UPLOAD_POLL_INTERVAL,
        acceptableAccuracyMeters: Double = ACCEPTABLE_ACCURACY_METERS,
    ): Fix? {
        if (!hasFineLocationPermission()) return null

        callRemoteServiceMethod(LightServiceMethod.RequestLocationUpdates, Unit)

        val deadlineNs = System.nanoTime() + maxWait.inWholeNanoseconds
        while (true) {
            val fix = getCurrentFixOrNull()
            if (fix != null && isAcceptableForOpenUpload(fix, acceptableAccuracyMeters)) {
                return fix
            }
            val remainingNs = deadlineNs - System.nanoTime()
            if (remainingNs <= 0L) break
            val sleepMs = minOf(pollInterval.inWholeMilliseconds, remainingNs / 1_000_000L)
                .coerceAtLeast(0L)
            if (sleepMs == 0L) break
            delay(sleepMs)
        }
        return null
    }

    /**
     * While [block] runs, keep a location updates lease alive and poll the current fix.
     * Invokes [onFix] whenever a usable current or default fix is available.
     *
     * @param pollInterval how often to read the current fix (default [POLL_INTERVAL]).
     *   Use [HOME_POLL_INTERVAL] on the home screen.
     */
    suspend fun withLocationLease(
        onFix: suspend (Fix?) -> Unit,
        pollInterval: Duration = POLL_INTERVAL,
        block: suspend () -> Unit = {
            while (true) delay(pollInterval)
        },
    ) {
        if (!hasFineLocationPermission()) {
            onFix(getDefaultFix())
            block()
            return
        }

        coroutineScope {
            val renewJob = launch {
                while (isActive) {
                    callRemoteServiceMethod(LightServiceMethod.RequestLocationUpdates, Unit)
                    delay(RENEW_INTERVAL)
                }
            }
            val pollJob = launch {
                while (isActive) {
                    onFix(resolveFix())
                    delay(pollInterval)
                }
            }
            try {
                block()
            } finally {
                renewJob.cancel()
                pollJob.cancel()
                withContext(NonCancellable) {
                    callRemoteServiceMethod(LightServiceMethod.ReleaseLocationUpdates, Unit)
                }
            }
        }
    }
}
