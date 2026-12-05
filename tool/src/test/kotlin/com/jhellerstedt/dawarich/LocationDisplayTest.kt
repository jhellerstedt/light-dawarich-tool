package com.jhellerstedt.dawarich

import com.jhellerstedt.dawarich.location.Fix
import com.jhellerstedt.dawarich.location.FixSource
import com.jhellerstedt.dawarich.util.LocationDisplay
import com.jhellerstedt.dawarich.util.LocationPhase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocationDisplayTest {
    private val currentFix = Fix(
        latitude = -37.8136,
        longitude = 144.9631,
        accuracyMeters = 12.0,
        timestampMs = 1L,
        source = FixSource.Current,
    )

    @Test
    fun updatingShowsPlaceholderRegardlessOfFix() {
        assertEquals(
            LocationDisplay.UPDATING,
            LocationDisplay.format(
                phase = LocationPhase.Updating,
                fix = currentFix,
                addressLabel = "Somewhere",
                openUploadSucceeded = true,
            ),
        )
        assertEquals("<updating …>", LocationDisplay.UPDATING)
    }

    @Test
    fun unavailableClearsToNoGpsWithoutCheckmark() {
        val line = LocationDisplay.format(
            phase = LocationPhase.Unavailable,
            fix = null,
            addressLabel = null,
            openUploadSucceeded = true,
        )
        assertEquals(LocationDisplay.NO_GPS, line)
        assertFalse(line.contains(LocationDisplay.UPLOAD_OK_MARK.trim()))
    }

    @Test
    fun readyShowsAddressThenOptionalUploadMark() {
        val base = LocationDisplay.format(
            phase = LocationPhase.Ready,
            fix = currentFix,
            addressLabel = "120 Collins St, Melbourne",
            openUploadSucceeded = false,
        )
        assertEquals("120 Collins St, Melbourne (GPS ±12m)", base)
        assertFalse(base.endsWith(LocationDisplay.UPLOAD_OK_MARK.trim()))

        val withMark = LocationDisplay.format(
            phase = LocationPhase.Ready,
            fix = currentFix,
            addressLabel = "120 Collins St, Melbourne",
            openUploadSucceeded = true,
        )
        assertEquals(base + LocationDisplay.UPLOAD_OK_MARK, withMark)
        assertTrue(withMark.endsWith(" ✅"))
    }

    @Test
    fun readyFallsBackToCoordinates() {
        assertEquals(
            "-37.81360, 144.96310 (GPS ±12m)",
            LocationDisplay.format(
                phase = LocationPhase.Ready,
                fix = currentFix,
                addressLabel = null,
                openUploadSucceeded = false,
            ),
        )
    }

    @Test
    fun readyFallsBackToCoordinatesWhenAddressBlank() {
        for (blank in listOf("", "   ", "\t")) {
            assertEquals(
                "-37.81360, 144.96310 (GPS ±12m)",
                LocationDisplay.format(
                    phase = LocationPhase.Ready,
                    fix = currentFix,
                    addressLabel = blank,
                    openUploadSucceeded = false,
                ),
                "blank addressLabel=$blank",
            )
        }
    }

    @Test
    fun readyCoordsCanCarryUploadMarkWithoutAddress() {
        assertEquals(
            "-37.81360, 144.96310 (GPS ±12m) ✅",
            LocationDisplay.format(
                phase = LocationPhase.Ready,
                fix = currentFix,
                addressLabel = null,
                openUploadSucceeded = true,
            ),
        )
    }
}
