package com.jhellerstedt.dawarich

import com.jhellerstedt.dawarich.location.Fix
import com.jhellerstedt.dawarich.location.FixSource
import com.jhellerstedt.dawarich.location.LocationHelper
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class LocationHelperAccuracyTest {
    private val nowMs = 1_796_000_000_000L

    @Test
    fun openUploadRejectsDefaultMissingAccuracyAndMissingTimestamp() {
        assertFalse(
            LocationHelper.isAcceptableForOpenUpload(
                Fix(1.0, 2.0, accuracyMeters = 10.0, timestampMs = nowMs, source = FixSource.Default),
                nowMs = nowMs,
            ),
        )
        assertFalse(
            LocationHelper.isAcceptableForOpenUpload(
                Fix(1.0, 2.0, accuracyMeters = null, timestampMs = nowMs, source = FixSource.Current),
                nowMs = nowMs,
            ),
        )
        assertFalse(
            LocationHelper.isAcceptableForOpenUpload(
                Fix(1.0, 2.0, accuracyMeters = 10.0, timestampMs = null, source = FixSource.Current),
                nowMs = nowMs,
            ),
        )
        assertFalse(
            LocationHelper.isAcceptableForOpenUpload(
                Fix(1.0, 2.0, accuracyMeters = 10.0, timestampMs = 0L, source = FixSource.Current),
                nowMs = nowMs,
            ),
        )
    }

    @Test
    fun openUploadAcceptsFreshCurrentWithinThreshold() {
        assertTrue(
            LocationHelper.isAcceptableForOpenUpload(
                Fix(1.0, 2.0, accuracyMeters = 50.0, timestampMs = nowMs, source = FixSource.Current),
                nowMs = nowMs,
            ),
        )
        assertTrue(
            LocationHelper.isAcceptableForOpenUpload(
                Fix(1.0, 2.0, accuracyMeters = 12.5, timestampMs = nowMs - 15_000L, source = FixSource.Current),
                nowMs = nowMs,
            ),
        )
        assertFalse(
            LocationHelper.isAcceptableForOpenUpload(
                Fix(1.0, 2.0, accuracyMeters = 50.1, timestampMs = nowMs, source = FixSource.Current),
                nowMs = nowMs,
            ),
        )
        assertFalse(
            LocationHelper.isAcceptableForOpenUpload(
                Fix(1.0, 2.0, accuracyMeters = 12.5, timestampMs = nowMs - 15_001L, source = FixSource.Current),
                nowMs = nowMs,
            ),
        )
    }

    @Test
    fun normalizeTimestampMsHandlesMillisSecondsAndInvalidValues() {
        assertNull(LocationHelper.normalizeTimestampMs(null))
        assertNull(LocationHelper.normalizeTimestampMs(0L))
        assertNull(LocationHelper.normalizeTimestampMs(-1_000L))
        assertEquals(1_796_000_000_000L, LocationHelper.normalizeTimestampMs(1_796_000_000_000L))
        assertEquals(1_796_000_000_000L, LocationHelper.normalizeTimestampMs(1_796_000_000L))
    }

    @Test
    fun isFreshFixHandlesSkewEpochSecondsAndBaseline() {
        val freshSeconds = Fix(1.0, 2.0, accuracyMeters = 8.0, timestampMs = nowMs / 1_000L, source = FixSource.Current)
        val staleSeconds = Fix(1.0, 2.0, accuracyMeters = 8.0, timestampMs = (nowMs / 1_000L) - 30L, source = FixSource.Current)
        assertTrue(LocationHelper.isFreshFix(freshSeconds, nowMs = nowMs))
        assertFalse(LocationHelper.isFreshFix(staleSeconds, nowMs = nowMs))

        val slightFuture = Fix(1.0, 2.0, accuracyMeters = 8.0, timestampMs = nowMs + 60_000L, source = FixSource.Current)
        val bogusFuture = Fix(1.0, 2.0, accuracyMeters = 8.0, timestampMs = nowMs + 60_001L, source = FixSource.Current)
        assertTrue(LocationHelper.isFreshFix(slightFuture, nowMs = nowMs))
        assertFalse(LocationHelper.isFreshFix(bogusFuture, nowMs = nowMs))

        val atBaseline = Fix(1.0, 2.0, accuracyMeters = 8.0, timestampMs = nowMs - 2_000L, source = FixSource.Current)
        val afterBaseline = Fix(1.0, 2.0, accuracyMeters = 8.0, timestampMs = nowMs - 1_000L, source = FixSource.Current)
        assertFalse(
            LocationHelper.isFreshFix(
                atBaseline,
                nowMs = nowMs,
                afterTimestampMs = nowMs - 2_000L,
            ),
        )
        assertTrue(
            LocationHelper.isFreshFix(
                afterBaseline,
                nowMs = nowMs,
                afterTimestampMs = nowMs - 2_000L,
            ),
        )
    }

    @Test
    fun preferBetterCurrentFixKeepsLowerAccuracy() {
        val coarse = Fix(1.0, 2.0, accuracyMeters = 200.0, source = FixSource.Current)
        val fine = Fix(1.1, 2.1, accuracyMeters = 25.0, source = FixSource.Current)
        assertEquals(fine, LocationHelper.preferBetterCurrentFix(coarse, fine))
        assertEquals(fine, LocationHelper.preferBetterCurrentFix(fine, coarse))
        assertNull(
            LocationHelper.preferBetterCurrentFix(
                null,
                Fix(0.0, 0.0, source = FixSource.Default),
            ),
        )
        assertEquals(
            fine,
            LocationHelper.preferBetterCurrentFix(
                fine,
                Fix(9.0, 9.0, accuracyMeters = null, source = FixSource.Current),
            ),
        )
    }

    @Test
    fun openUploadThresholdsMatchDocumentedDefaults() {
        assertEquals(50.0, LocationHelper.ACCEPTABLE_ACCURACY_METERS)
        assertEquals(20L, LocationHelper.OPEN_UPLOAD_MAX_WAIT.inWholeSeconds)
        assertEquals(1L, LocationHelper.OPEN_UPLOAD_POLL_INTERVAL.inWholeSeconds)
        assertEquals(15L, LocationHelper.MAX_FIX_AGE.inWholeSeconds)
        assertEquals(5L, LocationHelper.FRESHNESS_CLOCK_SKEW_TOLERANCE.inWholeSeconds)
        assertEquals(60L, LocationHelper.MAX_FUTURE_SKEW.inWholeSeconds)
    }

    @Test
    fun defaultFixIsNeverUploadable() {
        val default = Fix(1.0, 2.0, accuracyMeters = 1.0, timestampMs = nowMs, source = FixSource.Default)
        assertTrue(LocationHelper.isDefaultFix(default))
        assertFalse(LocationHelper.isUploadableFix(default, nowMs = nowMs))
        assertEquals(
            "No GPS yet — default location is not uploaded",
            LocationHelper.NO_UPLOADABLE_GPS_MESSAGE,
        )
    }

    @Test
    fun awaitRejectsStaleCachedPreviousPointAndWaitsForFreshLocation() = runTest {
        var clockMs = nowMs
        var requestedUpdates = false
        val previousPoint = Fix(
            latitude = -37.8000,
            longitude = 144.9000,
            accuracyMeters = 8.0,
            timestampMs = nowMs - 5 * 60_000L,
            source = FixSource.Current,
        )
        val currentPoint = Fix(
            latitude = -37.8136,
            longitude = 144.9631,
            accuracyMeters = 12.0,
            timestampMs = nowMs + 3_000L,
            source = FixSource.Current,
        )

        val result = LocationHelper.awaitAcceptableCurrentFixInternal(
            maxWait = 20.seconds,
            pollInterval = 1.seconds,
            requestUpdates = { requestedUpdates = true },
            fetchCurrentFix = {
                if (requestedUpdates && clockMs >= nowMs + 3_000L) currentPoint else previousPoint
            },
            nowMs = { clockMs },
            sleep = { clockMs += it },
        )

        assertTrue(requestedUpdates)
        assertEquals(currentPoint, result)
        assertEquals(nowMs + 3_000L, clockMs)
    }

    @Test
    fun awaitRejectsRecentPreExistingCachedFixUntilTimestampAdvances() = runTest {
        var clockMs = nowMs
        val recentPrevious = Fix(
            latitude = -37.8000,
            longitude = 144.9000,
            accuracyMeters = 8.0,
            timestampMs = nowMs - 2_000L,
            source = FixSource.Current,
        )
        val freshFix = Fix(
            latitude = -37.8136,
            longitude = 144.9631,
            accuracyMeters = 10.0,
            timestampMs = nowMs + 2_000L,
            source = FixSource.Current,
        )

        val result = LocationHelper.awaitAcceptableCurrentFixInternal(
            maxWait = 20.seconds,
            pollInterval = 1.seconds,
            requestUpdates = {},
            fetchCurrentFix = {
                if (clockMs >= nowMs + 2_000L) freshFix else recentPrevious
            },
            nowMs = { clockMs },
            sleep = { clockMs += it },
        )

        assertEquals(freshFix, result)
        assertEquals(nowMs + 2_000L, clockMs)
    }

    @Test
    fun awaitReturnsNullWhenOnlyStaleCachedFixIsAvailableUntilTimeout() = runTest {
        var clockMs = nowMs
        val stalePoint = Fix(
            latitude = -37.8000,
            longitude = 144.9000,
            accuracyMeters = 6.0,
            timestampMs = nowMs - 10 * 60_000L,
            source = FixSource.Current,
        )

        val result = LocationHelper.awaitAcceptableCurrentFixInternal(
            maxWait = 20.seconds,
            pollInterval = 1.seconds,
            requestUpdates = {},
            fetchCurrentFix = { stalePoint },
            nowMs = { clockMs },
            sleep = { clockMs += it },
        )

        assertNull(result)
        assertEquals(nowMs + 20_000L, clockMs)
    }

    @Test
    fun awaitAcceptsStationaryUserWhenTimestampRefreshes() = runTest {
        var clockMs = nowMs
        val staleAtSameSpot = Fix(
            latitude = -37.8136,
            longitude = 144.9631,
            accuracyMeters = 8.0,
            timestampMs = nowMs - 120_000L,
            source = FixSource.Current,
        )
        val freshAtSameSpot = staleAtSameSpot.copy(timestampMs = nowMs + 2_000L)

        val result = LocationHelper.awaitAcceptableCurrentFixInternal(
            maxWait = 20.seconds,
            pollInterval = 1.seconds,
            requestUpdates = {},
            fetchCurrentFix = {
                if (clockMs >= nowMs + 2_000L) freshAtSameSpot else staleAtSameSpot
            },
            nowMs = { clockMs },
            sleep = { clockMs += it },
        )

        assertEquals(freshAtSameSpot, result)
    }

    @Test
    fun awaitToleratesSmallGnssClockSkewBothDirections() = runTest {
        // Backward skew: GNSS timestamp trails device wall clock by 2s, still > stale baseline.
        var backwardClockMs = nowMs
        val staleFix = Fix(-37.8, 144.9, accuracyMeters = 10.0, timestampMs = nowMs - 60_000L, source = FixSource.Current)
        val skewedFreshFix = Fix(-37.81, 144.96, accuracyMeters = 10.0, timestampMs = nowMs - 2_000L, source = FixSource.Current)

        val backwardResult = LocationHelper.awaitAcceptableCurrentFixInternal(
            maxWait = 20.seconds,
            pollInterval = 1.seconds,
            requestUpdates = {},
            fetchCurrentFix = {
                if (backwardClockMs >= nowMs + 1_000L) skewedFreshFix else staleFix
            },
            nowMs = { backwardClockMs },
            sleep = { backwardClockMs += it },
        )
        assertEquals(skewedFreshFix, backwardResult)

        // Forward skew on pre-existing cache: cached fix is +2s ahead of wall clock,
        // so it must still be rejected until a strictly newer fix (+4s) arrives.
        var forwardClockMs = nowMs
        val cachedForwardSkew = Fix(-37.8, 144.9, accuracyMeters = 8.0, timestampMs = nowMs + 2_000L, source = FixSource.Current)
        val newerForwardSkew = Fix(-37.81, 144.96, accuracyMeters = 8.0, timestampMs = nowMs + 4_000L, source = FixSource.Current)

        val forwardResult = LocationHelper.awaitAcceptableCurrentFixInternal(
            maxWait = 20.seconds,
            pollInterval = 1.seconds,
            requestUpdates = {},
            fetchCurrentFix = {
                if (forwardClockMs >= nowMs + 2_000L) newerForwardSkew else cachedForwardSkew
            },
            nowMs = { forwardClockMs },
            sleep = { forwardClockMs += it },
        )
        assertEquals(newerForwardSkew, forwardResult)
        assertEquals(nowMs + 2_000L, forwardClockMs)
    }

    @Test
    fun awaitRejectsMissingTimestampCoarseAndEpochSecondsStaleThenAcceptsFreshEpochSeconds() = runTest {
        var clockMs = nowMs
        val responses = ArrayDeque(
            listOf(
                // Pre-request snapshot: stale epoch seconds
                Fix(-37.8, 144.9, accuracyMeters = 10.0, timestampMs = (nowMs / 1_000L) - 60L, source = FixSource.Current),
                // Poll 0: missing timestamp
                Fix(-37.81, 144.96, accuracyMeters = 10.0, timestampMs = null, source = FixSource.Current),
                // Poll 1: fresh but coarse (>50m)
                Fix(-37.81, 144.96, accuracyMeters = 80.0, timestampMs = nowMs + 1_000L, source = FixSource.Current),
                // Poll 2: fresh accurate fix with epoch-seconds timestamp
                Fix(-37.81, 144.96, accuracyMeters = 15.0, timestampMs = (nowMs + 2_000L) / 1_000L, source = FixSource.Current),
            ),
        )
        var lastFix: Fix? = null

        val result = LocationHelper.awaitAcceptableCurrentFixInternal(
            maxWait = 20.seconds,
            pollInterval = 1.seconds,
            requestUpdates = {},
            fetchCurrentFix = {
                if (responses.isNotEmpty()) lastFix = responses.removeFirst()
                lastFix
            },
            nowMs = { clockMs },
            sleep = { clockMs += it },
        )

        assertEquals(Fix(-37.81, 144.96, accuracyMeters = 15.0, timestampMs = (nowMs + 2_000L) / 1_000L, source = FixSource.Current), result)
    }
}
