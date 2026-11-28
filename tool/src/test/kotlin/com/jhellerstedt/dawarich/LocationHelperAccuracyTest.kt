package com.jhellerstedt.dawarich

import com.jhellerstedt.dawarich.location.Fix
import com.jhellerstedt.dawarich.location.FixSource
import com.jhellerstedt.dawarich.location.LocationHelper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocationHelperAccuracyTest {
    @Test
    fun openUploadRejectsDefaultAndMissingAccuracy() {
        assertFalse(
            LocationHelper.isAcceptableForOpenUpload(
                Fix(1.0, 2.0, accuracyMeters = 10.0, source = FixSource.Default),
            ),
        )
        assertFalse(
            LocationHelper.isAcceptableForOpenUpload(
                Fix(1.0, 2.0, accuracyMeters = null, source = FixSource.Current),
            ),
        )
    }

    @Test
    fun openUploadAcceptsCurrentWithinThreshold() {
        assertTrue(
            LocationHelper.isAcceptableForOpenUpload(
                Fix(1.0, 2.0, accuracyMeters = 50.0, source = FixSource.Current),
            ),
        )
        assertTrue(
            LocationHelper.isAcceptableForOpenUpload(
                Fix(1.0, 2.0, accuracyMeters = 12.5, source = FixSource.Current),
            ),
        )
        assertFalse(
            LocationHelper.isAcceptableForOpenUpload(
                Fix(1.0, 2.0, accuracyMeters = 50.1, source = FixSource.Current),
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
    }

    @Test
    fun defaultFixIsNeverUploadable() {
        val default = Fix(1.0, 2.0, accuracyMeters = 1.0, source = FixSource.Default)
        assertTrue(LocationHelper.isDefaultFix(default))
        assertFalse(LocationHelper.isUploadableFix(default))
        assertEquals(
            "No GPS yet — default location is not uploaded",
            LocationHelper.NO_UPLOADABLE_GPS_MESSAGE,
        )
    }
}
