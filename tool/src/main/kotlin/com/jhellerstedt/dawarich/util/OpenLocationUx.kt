package com.jhellerstedt.dawarich.util

import com.jhellerstedt.dawarich.location.Fix
import com.jhellerstedt.dawarich.location.LocationHelper
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Home-enter / tool-resume location line workflow helpers.
 *
 * Light keeps [com.jhellerstedt.dawarich.ui.HomeViewModel] alive across activity
 * pause and back-stack hide/show. Each enter must clear the previous location
 * string, paint `<updating …>` long enough to read on e-ink, then wait for a
 * fresh Current GPS (never Default / never the prior Ready paint / never a
 * stale cached LightOS fix).
 */
object OpenLocationUx {
    /**
     * Minimum time the location line stays on [LocationDisplay.UPDATING] after
     * home enter, even when GetCurrentLocation returns an acceptable fix
     * immediately (Directions-primed AGPS).
     */
    val MIN_UPDATING_VISIBLE: Duration = 600.milliseconds

    data class HomeEnterReset(
        val locationPhase: LocationPhase = LocationPhase.Updating,
        val fix: Fix? = null,
        val addressLabel: String? = null,
        val openUploadSucceeded: Boolean = false,
        val statusMessage: String? = null,
    )

    /** Cleared location-line fields applied at the start of every home enter. */
    fun homeEnterReset(): HomeEnterReset = HomeEnterReset()

    /**
     * How much longer to keep `<updating …>` after [elapsedMs] of the GPS wait,
     * so a primed fix cannot skip straight to the previous Ready UI.
     */
    fun holdRemainingMs(
        elapsedMs: Long,
        minVisibleMs: Long = MIN_UPDATING_VISIBLE.inWholeMilliseconds,
    ): Long = (minVisibleMs - elapsedMs).coerceAtLeast(0L)

    /**
     * Value for the once-per-show upload latch after home enter / tool resume.
     * Always false so continuous tracking can POST again for this enter.
     */
    fun uploadLatchAfterHomeEnter(): Boolean = false

    /**
     * Whether a periodic lease poll [incomingFix] should update Home's location state.
     *
     * - During [LocationPhase.Updating], the active open-resolve wait owns location state.
     * - During [LocationPhase.Unavailable], only a genuinely fresh uploadable Current fix
     *   (not a stale cached fix or Default) may promote Home to [LocationPhase.Ready].
     * - During [LocationPhase.Ready], only a strictly newer fresh Current fix replaces the
     *   displayed fix so a stale cache hit or Default fallback cannot regress the location line.
     */
    fun shouldAcceptLeaseFix(
        phase: LocationPhase,
        currentFix: Fix?,
        incomingFix: Fix?,
        minTimestampMs: Long? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        if (phase == LocationPhase.Updating) return false
        if (incomingFix == null) return false
        if (!LocationHelper.isUploadableFix(
                fix = incomingFix,
                nowMs = nowMs,
                minTimestampMs = minTimestampMs,
            )
        ) {
            return false
        }
        if (phase == LocationPhase.Ready && currentFix != null) {
            val currentTs = LocationHelper.normalizeTimestampMs(currentFix.timestampMs)
            val incomingTs = LocationHelper.normalizeTimestampMs(incomingFix.timestampMs)
                ?: return false
            if (currentTs != null && incomingTs <= currentTs) {
                return false
            }
        }
        return true
    }
}
