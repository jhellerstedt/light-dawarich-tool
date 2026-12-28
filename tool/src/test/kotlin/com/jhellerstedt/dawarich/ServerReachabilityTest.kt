package com.jhellerstedt.dawarich

import com.jhellerstedt.dawarich.util.ServerReachability
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ServerReachabilityTest {
    @Test
    fun notStalledWithoutFailureOrWhenNotReady() {
        assertFalse(
            ServerReachability.isStalled(
                configured = true,
                locationReady = true,
                nowMs = 100_000L,
                unresolvedFailureSinceMs = null,
            ),
        )
        assertFalse(
            ServerReachability.isStalled(
                configured = true,
                locationReady = false,
                nowMs = 100_000L,
                unresolvedFailureSinceMs = 10_000L,
            ),
        )
        assertFalse(
            ServerReachability.isStalled(
                configured = false,
                locationReady = true,
                nowMs = 100_000L,
                unresolvedFailureSinceMs = 10_000L,
            ),
        )
    }

    @Test
    fun stalledUsesUnresolvedFailureAnchorNotLatestFailure() {
        val since = 10_000L
        assertFalse(
            ServerReachability.isStalled(
                configured = true,
                locationReady = true,
                nowMs = since + ServerReachability.SERVER_STALL_AFTER_MS - 1,
                unresolvedFailureSinceMs = since,
            ),
        )
        assertTrue(
            ServerReachability.isStalled(
                configured = true,
                locationReady = true,
                nowMs = since + ServerReachability.SERVER_STALL_AFTER_MS,
                unresolvedFailureSinceMs = since,
            ),
        )
        // Later failures would update lastFailureMs but must not move the anchor.
        assertTrue(
            ServerReachability.isStalled(
                configured = true,
                locationReady = true,
                nowMs = since + ServerReachability.SERVER_STALL_AFTER_MS + 30_000L,
                unresolvedFailureSinceMs = since,
            ),
        )
    }

    @Test
    fun hungJobCancelUsesRequestTimeoutPlusGrace() {
        assertFalse(
            ServerReachability.shouldCancelHungJob(
                nowMs = 20_000L,
                jobStartedMs = null,
                requestTimeoutMs = 20_000L,
            ),
        )
        assertFalse(
            ServerReachability.shouldCancelHungJob(
                nowMs = 24_999L,
                jobStartedMs = 0L,
                requestTimeoutMs = 20_000L,
                graceMs = 5_000L,
            ),
        )
        assertTrue(
            ServerReachability.shouldCancelHungJob(
                nowMs = 25_000L,
                jobStartedMs = 0L,
                requestTimeoutMs = 20_000L,
                graceMs = 5_000L,
            ),
        )
    }
}
