package com.jhellerstedt.dawarich

import com.jhellerstedt.dawarich.location.Fix
import com.jhellerstedt.dawarich.location.FixSource
import com.jhellerstedt.dawarich.util.ContinuousTracking
import com.jhellerstedt.dawarich.util.LocationDisplay
import com.jhellerstedt.dawarich.util.LocationPhase
import com.jhellerstedt.dawarich.util.OpenLocationUx
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class OpenLocationUxTest {
    private val nowMs = 1_796_000_000_000L

    private val previousFix = Fix(
        latitude = -37.8,
        longitude = 144.9,
        accuracyMeters = 8.0,
        timestampMs = 99L,
        source = FixSource.Current,
    )

    @Test
    fun homeEnterResetClearsStaleFixAndForcesUpdating() {
        val reset = OpenLocationUx.homeEnterReset()
        assertEquals(LocationPhase.Updating, reset.locationPhase)
        assertNull(reset.fix)
        assertNull(reset.addressLabel)
        assertEquals(false, reset.openUploadSucceeded)
        assertNull(reset.statusMessage)
        // Even if the ViewModel still held a previous Ready fix/address in memory,
        // the reset phase must paint Updating — never the old street string.
        assertEquals(
            LocationDisplay.UPDATING,
            LocationDisplay.format(
                phase = reset.locationPhase,
                fix = previousFix,
                addressLabel = "Old street",
                openUploadSucceeded = true,
            ),
        )
    }

    @Test
    fun holdKeepsUpdatingVisibleEvenWhenGpsIsImmediate() {
        assertEquals(600.milliseconds, OpenLocationUx.MIN_UPDATING_VISIBLE)
        assertEquals(600L, OpenLocationUx.holdRemainingMs(elapsedMs = 0L))
        assertEquals(100L, OpenLocationUx.holdRemainingMs(elapsedMs = 500L))
        assertEquals(0L, OpenLocationUx.holdRemainingMs(elapsedMs = 600L))
        assertEquals(0L, OpenLocationUx.holdRemainingMs(elapsedMs = 5_000L))
    }

    @Test
    fun homeEnterClearsUploadLatchSoContinuousTrackingCanPostAgain() {
        assertFalse(OpenLocationUx.uploadLatchAfterHomeEnter())
        assertTrue(
            ContinuousTracking.shouldUploadOnOpen(
                enabled = true,
                configured = true,
                alreadyUploadedThisOpen = OpenLocationUx.uploadLatchAfterHomeEnter(),
            ),
        )
    }

    @Test
    fun leaseFixIsIgnoredDuringUpdating() {
        val fresh = Fix(-37.81, 144.96, accuracyMeters = 8.0, timestampMs = nowMs, source = FixSource.Current)
        assertFalse(
            OpenLocationUx.shouldAcceptLeaseFix(
                phase = LocationPhase.Updating,
                currentFix = null,
                incomingFix = fresh,
                minTimestampMs = nowMs - 5_000L,
                nowMs = nowMs,
            ),
        )
    }

    @Test
    fun leaseFixPromotesUnavailableOnlyForFreshCurrentGps() {
        val stale = Fix(-37.8, 144.9, accuracyMeters = 8.0, timestampMs = nowMs - 60_000L, source = FixSource.Current)
        val defaultFix = Fix(-37.8, 144.9, accuracyMeters = 5.0, timestampMs = nowMs, source = FixSource.Default)
        val fresh = Fix(-37.81, 144.96, accuracyMeters = 12.0, timestampMs = nowMs, source = FixSource.Current)

        assertFalse(
            OpenLocationUx.shouldAcceptLeaseFix(
                phase = LocationPhase.Unavailable,
                currentFix = null,
                incomingFix = stale,
                minTimestampMs = nowMs - 25_000L,
                nowMs = nowMs,
            ),
        )
        assertFalse(
            OpenLocationUx.shouldAcceptLeaseFix(
                phase = LocationPhase.Unavailable,
                currentFix = null,
                incomingFix = defaultFix,
                minTimestampMs = nowMs - 25_000L,
                nowMs = nowMs,
            ),
        )
        assertTrue(
            OpenLocationUx.shouldAcceptLeaseFix(
                phase = LocationPhase.Unavailable,
                currentFix = null,
                incomingFix = fresh,
                minTimestampMs = nowMs - 25_000L,
                nowMs = nowMs,
            ),
        )
    }

    @Test
    fun leaseFixInReadyAcceptsOnlyStrictlyNewerFreshCurrentGps() {
        val current = Fix(-37.81, 144.96, accuracyMeters = 10.0, timestampMs = nowMs - 5_000L, source = FixSource.Current)
        val sameTs = current.copy()
        val olderTs = current.copy(timestampMs = nowMs - 6_000L)
        val stale = current.copy(timestampMs = nowMs - 20_000L)
        val defaultFix = Fix(-37.8, 144.9, source = FixSource.Default)
        val newer = Fix(-37.82, 144.97, accuracyMeters = 9.0, timestampMs = nowMs, source = FixSource.Current)

        assertFalse(
            OpenLocationUx.shouldAcceptLeaseFix(
                phase = LocationPhase.Ready,
                currentFix = current,
                incomingFix = sameTs,
                nowMs = nowMs,
            ),
        )
        assertFalse(
            OpenLocationUx.shouldAcceptLeaseFix(
                phase = LocationPhase.Ready,
                currentFix = current,
                incomingFix = olderTs,
                nowMs = nowMs,
            ),
        )
        assertFalse(
            OpenLocationUx.shouldAcceptLeaseFix(
                phase = LocationPhase.Ready,
                currentFix = current,
                incomingFix = stale,
                nowMs = nowMs,
            ),
        )
        assertFalse(
            OpenLocationUx.shouldAcceptLeaseFix(
                phase = LocationPhase.Ready,
                currentFix = current,
                incomingFix = defaultFix,
                nowMs = nowMs,
            ),
        )
        assertTrue(
            OpenLocationUx.shouldAcceptLeaseFix(
                phase = LocationPhase.Ready,
                currentFix = current,
                incomingFix = newer,
                nowMs = nowMs,
            ),
        )
    }
}
