package com.jhellerstedt.dawarich.util

import com.jhellerstedt.dawarich.location.Fix
import com.jhellerstedt.dawarich.location.FixSource

/**
 * Home "Location" line phases for the open-tool GPS / upload-on-open workflow.
 *
 * Starts [Updating], becomes [Ready] only for a Current fix that passed the
 * accuracy gate, or [Unavailable] when that wait fails (never Default).
 */
enum class LocationPhase {
    Updating,
    Ready,
    Unavailable,
}

/**
 * Formats the home location line: `<updating …>` → address/coords → optional
 * upload checkmark. Keeps the signal on one line for e-ink readability.
 */
object LocationDisplay {
    /** Shown until an acceptable Current GPS fix is ready. */
    const val UPDATING = "<updating …>"

    /** Shown when the open GPS wait fails (no Default fallback on this line). */
    const val NO_GPS = "No GPS yet"

    /**
     * Trailing mark after continuous-tracking open-upload succeeds.
     * WHITE CHECK MARK (U+2705) — visible ink on Light e-ink.
     */
    const val UPLOAD_OK_MARK = " ✅"

    fun format(
        phase: LocationPhase,
        fix: Fix?,
        addressLabel: String?,
        openUploadSucceeded: Boolean,
    ): String {
        when (phase) {
            LocationPhase.Updating -> return UPDATING
            LocationPhase.Unavailable -> return NO_GPS
            LocationPhase.Ready -> Unit
        }
        if (fix == null) return NO_GPS
        val base = describeFix(fix, addressLabel)
        return if (openUploadSucceeded) base + UPLOAD_OK_MARK else base
    }

    fun describeFix(fix: Fix, addressLabel: String?): String {
        val source = when (fix.source) {
            FixSource.Current -> "GPS"
            FixSource.Default -> "default"
        }
        val accuracy = fix.accuracyMeters?.let { " ±${it.toInt()}m" }.orEmpty()
        val primary = addressLabel?.takeIf { it.isNotBlank() }
            ?: AddressFormat.coordinates(fix.latitude, fix.longitude)
        return "$primary ($source$accuracy)"
    }
}
