package com.jhellerstedt.dawarich

import com.jhellerstedt.dawarich.api.DawarichQrCredentials
import com.jhellerstedt.dawarich.api.DawarichQrLogin
import com.jhellerstedt.dawarich.data.DawarichQrSession
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DawarichQrSessionTest {
    private val key = "test-api-key-0123456789"
    private val payload =
        """{"type":"light-dawarich-setup","version":1,"url":"https://dawarich.example/","apiKey":"$key"}"""

    @Test
    fun successfulScanVerifiesThenSaves() = runTest {
        var saved: DawarichQrCredentials? = null
        var verified: DawarichQrCredentials? = null
        val session = DawarichQrSession(
            verify = { credentials -> verified = credentials },
            save = { credentials -> saved = credentials },
        )

        val result = session.loginFromScan(payload)

        assertTrue(result.isSuccess)
        assertEquals("https://dawarich.example", verified?.serverUrl)
        assertEquals(key, verified?.apiKey)
        assertEquals(verified, saved)
        assertEquals("https://dawarich.example", result.getOrThrow().serverUrl)
    }

    @Test
    fun badQrDoesNotVerifyOrSave() = runTest {
        var verified = false
        var saved = false
        val session = DawarichQrSession(
            verify = { verified = true },
            save = { saved = true },
        )

        val result = session.loginFromScan("WIFI:S:home;;")

        assertTrue(result.isFailure)
        assertFalse(verified)
        assertFalse(saved)
        assertFalse(key in (result.exceptionOrNull()?.message.orEmpty()))
    }

    @Test
    fun failedConnectionDoesNotSave() = runTest {
        var saved = false
        val session = DawarichQrSession(
            verify = { error("HTTP 401") },
            save = { saved = true },
        )

        val result = session.loginFromScan(payload)

        assertTrue(result.isFailure)
        assertFalse(saved)
        val message = result.exceptionOrNull()?.message.orEmpty()
        assertTrue(message.contains("https://dawarich.example") || message.contains("connect", ignoreCase = true))
        assertFalse(key in message)
    }

    @Test
    fun parseStillUsedForOfficialAccountQr() {
        val raw = """{"server_url":"https://dawarich.example/","api_key":"$key"}"""
        assertEquals("https://dawarich.example", DawarichQrLogin.parse(raw).getOrThrow().serverUrl)
    }
}
