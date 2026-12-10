package com.jhellerstedt.dawarich.util

/**
 * Detects a mid-session Dawarich HTTP stall: GPS / lease keeps moving but no
 * successful nearby or points call has completed for [SERVER_STALL_AFTER_MS].
 *
 * Pure helpers so Home can cancel hung work, reset OkHttp, retry, and show a
 * Refresh hint without requiring a phone hard power cycle.
 */
object ServerReachability {
    /**
     * After this long without a successful nearby/points completion while Home
     * is Ready, treat the Dawarich path as stalled. ~3× home lease poll so one
     * flaky attempt does not flash the stall UI.
     */
    const val SERVER_STALL_AFTER_MS: Long = 90_000L

    /** Grace past [com.jhellerstedt.dawarich.api.DawarichClient.REQUEST_TIMEOUT_MS] before force-cancel. */
    const val HUNG_JOB_GRACE_MS: Long = 5_000L

    const val STALL_STATUS: String = "Server unreachable — tap Refresh"

    /**
     * True when Home is Ready/configured and [unresolvedFailureSinceMs] (first
     * failure after the last success) is at least [stallAfterMs] ago.
     * Repeated failures must not refresh that anchor or the stall UI never sticks.
     */
    fun isStalled(
        configured: Boolean,
        locationReady: Boolean,
        nowMs: Long,
        unresolvedFailureSinceMs: Long?,
        stallAfterMs: Long = SERVER_STALL_AFTER_MS,
    ): Boolean {
        if (!configured || !locationReady) return false
        val sinceMs = unresolvedFailureSinceMs ?: return false
        return nowMs - sinceMs >= stallAfterMs
    }

    fun shouldCancelHungJob(
        nowMs: Long,
        jobStartedMs: Long?,
        requestTimeoutMs: Long,
        graceMs: Long = HUNG_JOB_GRACE_MS,
    ): Boolean {
        if (jobStartedMs == null) return false
        return nowMs - jobStartedMs >= requestTimeoutMs + graceMs
    }
}
