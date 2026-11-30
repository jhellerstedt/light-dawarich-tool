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
}
