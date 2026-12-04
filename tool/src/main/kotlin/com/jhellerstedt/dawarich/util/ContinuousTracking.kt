package com.jhellerstedt.dawarich.util

/**
 * Until Light supports a background location lease, "continuous tracking" means:
 * upload one quiet timeline point each time Home is shown (tool open / resume /
 * return to home), after waiting for GPS accuracy
 * (see [com.jhellerstedt.dawarich.location.LocationHelper]).
 */
object ContinuousTracking {
    const val SETTINGS_LABEL = "Continuous tracking"

    fun shouldUploadOnOpen(
        enabled: Boolean,
        configured: Boolean,
        alreadyUploadedThisOpen: Boolean,
        forceUpload: Boolean = false,
    ): Boolean = (enabled || forceUpload) && configured && !alreadyUploadedThisOpen

    /** Periodic auto-upload chrome is retired; home keeps manual upload only. */
    fun showHomeAutoUploadChrome(enabled: Boolean): Boolean = false

    fun settingsValue(enabled: Boolean): String =
        if (enabled) {
            "On — upload once when opened (after GPS ready)"
        } else {
            "Off — manual upload only"
        }

    fun toggleStatusMessage(enabled: Boolean): String =
        if (enabled) {
            "Continuous tracking on (upload once when tool opens, after GPS ready)"
        } else {
            "Continuous tracking off"
        }
}
