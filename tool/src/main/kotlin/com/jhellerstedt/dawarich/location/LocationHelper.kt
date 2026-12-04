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

    /**
     * Maximum age of a [FixSource.Current] fix relative to wall clock now.
     * Rejects LightOS's cached last-known location from an earlier session so a
     * stale previous point is never displayed as current or uploaded.
     */
    val MAX_FIX_AGE: Duration = 15.seconds

    /**
     * Backward clock-skew allowance between GNSS fix timestamps and device wall
     * clock when checking whether a fix arrived for the current refresh.
     * Pre-existing cached fixes from before [RequestLocationUpdates] are still
     * rejected via the pre-request baseline timestamp.
     */
    val FRESHNESS_CLOCK_SKEW_TOLERANCE: Duration = 5.seconds

    /**
     * Forward clock-skew allowance for GNSS timestamps slightly ahead of system
     * wall clock, while still rejecting implausible/wrong-unit future values.
     */
    val MAX_FUTURE_SKEW: Duration = 60.seconds

    private const val EPOCH_SECONDS_MIN = 1_000_000_000L
    private const val EPOCH_SECONDS_MAX = 99_999_999_999L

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
            timestampMs = normalizeTimestampMs(response.timestampMs),
            source = FixSource.Current,
        )
    }

    /**
     * Normalize a LightOS fix timestamp to Unix epoch milliseconds, or return
     * null when missing/non-positive. Converts Unix epoch seconds (10–11 digits,
     * 2001..5138) to milliseconds if a LightOS build omits millisecond precision.
     */
    fun normalizeTimestampMs(rawTimestamp: Long?): Long? {
        if (rawTimestamp == null || rawTimestamp <= 0L) return null
        return if (rawTimestamp in EPOCH_SECONDS_MIN..EPOCH_SECONDS_MAX) {
            rawTimestamp * 1_000L
        } else {
            rawTimestamp
        }
    }

    /**
     * True when [fix] carries a valid timestamp that is:
     * - recent relative to [nowMs] (age <= [maxAge] and not further than
     *   [maxFutureSkew] ahead of wall clock),
     * - at or after [minTimestampMs] when provided (e.g. refresh start minus
     *   [FRESHNESS_CLOCK_SKEW_TOLERANCE]), and
     * - strictly newer than [afterTimestampMs] when provided (e.g. the
     *   pre-existing cached LightOS fix seen before requesting updates).
     */
    fun isFreshFix(
        fix: Fix,
        nowMs: Long = System.currentTimeMillis(),
        maxAge: Duration = MAX_FIX_AGE,
        minTimestampMs: Long? = null,
        afterTimestampMs: Long? = null,
        maxFutureSkew: Duration = MAX_FUTURE_SKEW,
    ): Boolean {
        val fixTimeMs = normalizeTimestampMs(fix.timestampMs) ?: return false
        if (nowMs - fixTimeMs > maxAge.inWholeMilliseconds) return false
        if (fixTimeMs - nowMs > maxFutureSkew.inWholeMilliseconds) return false
        if (minTimestampMs != null && fixTimeMs < minTimestampMs) return false
        if (afterTimestampMs != null && fixTimeMs <= afterTimestampMs) return false
        return true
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
     * True when [fix] is a fresh, live GPS reading with reported accuracy at or
     * under [acceptableAccuracyMeters]. Default-location fallbacks, missing
     * accuracy, missing/invalid timestamps, and stale cached fixes are never
     * acceptable for Dawarich timeline / place POSTs or Home's Ready line.
     */
    fun isAcceptableForOpenUpload(
        fix: Fix,
        acceptableAccuracyMeters: Double = ACCEPTABLE_ACCURACY_METERS,
        nowMs: Long = System.currentTimeMillis(),
        maxAge: Duration = MAX_FIX_AGE,
        minTimestampMs: Long? = null,
        afterTimestampMs: Long? = null,
    ): Boolean {
        if (fix.source != FixSource.Current) return false
        val accuracy = fix.accuracyMeters ?: return false
        if (!accuracy.isFinite() || accuracy < 0.0 || accuracy > acceptableAccuracyMeters) {
            return false
        }
        return isFreshFix(
            fix = fix,
            nowMs = nowMs,
            maxAge = maxAge,
            minTimestampMs = minTimestampMs,
            afterTimestampMs = afterTimestampMs,
        )
    }

    /** Alias of [isAcceptableForOpenUpload] for manual upload / star-here paths. */
    fun isUploadableFix(
        fix: Fix,
        acceptableAccuracyMeters: Double = ACCEPTABLE_ACCURACY_METERS,
        nowMs: Long = System.currentTimeMillis(),
        maxAge: Duration = MAX_FIX_AGE,
        minTimestampMs: Long? = null,
        afterTimestampMs: Long? = null,
    ): Boolean = isAcceptableForOpenUpload(
        fix = fix,
        acceptableAccuracyMeters = acceptableAccuracyMeters,
        nowMs = nowMs,
        maxAge = maxAge,
        minTimestampMs = minTimestampMs,
        afterTimestampMs = afterTimestampMs,
    )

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
     * Request location updates and poll [GetCurrentLocation] until a genuinely
     * fresh, accurate Current fix arrives or [maxWait] elapses. Does **not**
     * release the lease (home / screen owners still call [ReleaseLocationUpdates]).
     *
     * Snapshots any pre-existing LightOS cached fix before calling
     * [RequestLocationUpdates] and rejects both that cached timestamp and any
     * stale timestamp outside [maxFixAge] / [clockSkewTolerance], so LightOS's
     * cached previous location is never returned as current.
     *
     * On timeout returns **null** (never falls back to a stale cached fix,
     * coarse Current fix, or [FixSource.Default]).
     */
    suspend fun awaitAcceptableCurrentFix(
        maxWait: Duration = OPEN_UPLOAD_MAX_WAIT,
        pollInterval: Duration = OPEN_UPLOAD_POLL_INTERVAL,
        acceptableAccuracyMeters: Double = ACCEPTABLE_ACCURACY_METERS,
        maxFixAge: Duration = MAX_FIX_AGE,
        clockSkewTolerance: Duration = FRESHNESS_CLOCK_SKEW_TOLERANCE,
    ): Fix? {
        if (!hasFineLocationPermission()) return null
        return awaitAcceptableCurrentFixInternal(
            maxWait = maxWait,
            pollInterval = pollInterval,
            acceptableAccuracyMeters = acceptableAccuracyMeters,
            maxFixAge = maxFixAge,
            clockSkewTolerance = clockSkewTolerance,
            requestUpdates = {
                callRemoteServiceMethod(LightServiceMethod.RequestLocationUpdates, Unit)
            },
            fetchCurrentFix = { getCurrentFixOrNull() },
            nowMs = { System.currentTimeMillis() },
            elapsedMs = { System.nanoTime() / 1_000_000L },
            sleep = { delay(it) },
        )
    }

    internal suspend fun awaitAcceptableCurrentFixInternal(
        maxWait: Duration = OPEN_UPLOAD_MAX_WAIT,
        pollInterval: Duration = OPEN_UPLOAD_POLL_INTERVAL,
        acceptableAccuracyMeters: Double = ACCEPTABLE_ACCURACY_METERS,
        maxFixAge: Duration = MAX_FIX_AGE,
        clockSkewTolerance: Duration = FRESHNESS_CLOCK_SKEW_TOLERANCE,
        requestUpdates: suspend () -> Unit,
        fetchCurrentFix: suspend () -> Fix?,
        nowMs: () -> Long = { System.currentTimeMillis() },
        elapsedMs: () -> Long = nowMs,
        sleep: suspend (Long) -> Unit = { delay(it) },
    ): Fix? {
        val startedAtMs = nowMs()
        val initialFix = fetchCurrentFix()
        val baselineTimestampMs = normalizeTimestampMs(initialFix?.timestampMs)
            ?.takeIf { it <= startedAtMs + MAX_FUTURE_SKEW.inWholeMilliseconds }
        val minTimestampMs = startedAtMs - clockSkewTolerance.inWholeMilliseconds

        requestUpdates()

        val startElapsedMs = elapsedMs()
        val deadlineElapsedMs = startElapsedMs + maxWait.inWholeMilliseconds
        val pollMs = pollInterval.inWholeMilliseconds.coerceAtLeast(1L)

        while (true) {
            val fix = fetchCurrentFix()
            if (fix != null && isAcceptableForOpenUpload(
                    fix = fix,
                    acceptableAccuracyMeters = acceptableAccuracyMeters,
                    nowMs = nowMs(),
                    maxAge = maxFixAge,
                    minTimestampMs = minTimestampMs,
                    afterTimestampMs = baselineTimestampMs,
                )
            ) {
                return fix
            }
            val remainingMs = deadlineElapsedMs - elapsedMs()
            if (remainingMs <= 0L) break
            val sleepMs = minOf(pollMs, remainingMs)
            if (sleepMs <= 0L) break
            sleep(sleepMs)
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
