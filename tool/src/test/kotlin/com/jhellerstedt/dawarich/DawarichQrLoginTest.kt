package com.jhellerstedt.dawarich

import com.jhellerstedt.dawarich.api.DawarichApiException
import com.jhellerstedt.dawarich.api.DawarichQrCredentials
import com.jhellerstedt.dawarich.api.DawarichQrLogin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DawarichQrLoginTest {
    private val key = "test-api-key-0123456789"

    private fun official(
        url: String = "https://dawarich.example/",
        apiKey: String = key,
    ) = """{"server_url":"$url","api_key":"$apiKey"}"""

    private fun setup(
        url: String = "https://dawarich.example",
        apiKey: String = key,
        version: String = "1",
        type: String = "light-dawarich-setup",
    ) = """{"type":"$type","version":$version,"url":"$url","apiKey":"$apiKey"}"""

    private fun success(raw: String): DawarichQrCredentials =
        DawarichQrLogin.parse(raw).getOrElse { error ->
            throw AssertionError("expected success for $raw, got $error")
        }

    private fun failure(raw: String): String {
        val result = DawarichQrLogin.parse(raw)
        assertTrue(result.isFailure, "expected failure for $raw, got $result")
        return result.exceptionOrNull()?.message.orEmpty()
    }

    @Test
    fun parseOfficialAccountQrJson() {
        val credentials = success(official())
        assertEquals("https://dawarich.example", credentials.serverUrl)
        assertEquals(key, credentials.apiKey)
    }

    @Test
    fun parseSetupQrJson() {
        val credentials = success(setup())
        assertEquals("https://dawarich.example", credentials.serverUrl)
        assertEquals(key, credentials.apiKey)
    }

    @Test
    fun parseAllowsHttpLanUrl() {
        val credentials = success(official(url = "http://192.168.1.10:3000/"))
        assertEquals("http://192.168.1.10:3000", credentials.serverUrl)
        assertEquals(key, credentials.apiKey)
        assertEquals(
            "http://192.168.1.10:3000",
            success(setup(url = "http://192.168.1.10:3000")).serverUrl,
        )
    }

    @Test
    fun parseIgnoresUnknownFieldsAndTrims() {
        val credentials = success(
            """  {"server_url":" https://host.example ","api_key":" $key ","extra":true}  """,
        )
        assertEquals("https://host.example", credentials.serverUrl)
        assertEquals(key, credentials.apiKey)

        val setupCreds = success(
            """{"type":"light-dawarich-setup","version":1,"url":" https://host.example/ ","apiKey":" $key ","label":"home"}""",
        )
        assertEquals("https://host.example", setupCreds.serverUrl)
        assertEquals(key, setupCreds.apiKey)
    }

    @Test
    fun parseRejectsNonJson() {
        val message = failure("otpauth://totp/Demo")
        assertTrue(message.contains("Dawarich") || message.contains("setup"))
    }

    @Test
    fun parseRejectsMissingFields() {
        assertTrue(failure("""{"server_url":"https://x"}""").contains("api", ignoreCase = true))
        assertTrue(failure("""{"api_key":"only"}""").contains("URL", ignoreCase = true) ||
            failure("""{"api_key":"only"}""").contains("server", ignoreCase = true))
        assertTrue(failure("").isNotEmpty())
        assertTrue(failure("""{"type":"light-dawarich-setup","version":1,"apiKey":"$key"}""")
            .contains("URL", ignoreCase = true))
        assertTrue(failure("""{"type":"light-dawarich-setup","version":1,"url":"https://dawarich.example"}""")
            .contains("API key", ignoreCase = true))
    }

    @Test
    fun parseRejectsWrongSetupTypeAndVersion() {
        assertTrue(failure(setup(type = "light-immich-setup")).contains("setup", ignoreCase = true) ||
            failure(setup(type = "light-immich-setup")).contains("Dawarich"))
        assertTrue(failure(setup(version = "2")).contains("version", ignoreCase = true) ||
            failure(setup(version = "2")).contains("newer", ignoreCase = true))
        assertTrue(failure("""{"type":"light-dawarich-setup","url":"https://dawarich.example","apiKey":"$key"}""")
            .contains("version", ignoreCase = true))
    }

    @Test
    fun parseRejectsInvalidUrls() {
        assertTrue(failure(setup(url = "ftp://dawarich.example")).contains("http"))
        assertTrue(failure(setup(url = "javascript:alert(1)")).contains("http") ||
            failure(setup(url = "javascript:alert(1)")).contains("valid"))
        assertTrue(failure(official(url = "https:///no-host")).contains("host") ||
            failure(official(url = "https:///no-host")).contains("valid"))
    }

    @Test
    fun malformedInputIsRejected() {
        listOf(
            "   ",
            "https://dawarich.example",
            "WIFI:S:home;T:WPA;P:pass;;",
            "not a setup code",
            """{"server_url":"https://dawarich.example",""",
            """["light-dawarich-setup"]""",
        ).forEach { failure(it) }
    }

    @Test
    fun failureReasonsAndToStringNeverContainTheApiKey() {
        listOf(
            setup(version = "2"),
            setup(url = "ftp://x"),
            setup(type = "other"),
            official(url = "https:///x"),
        ).forEach { raw ->
            assertFalse(key in failure(raw), "failure leaked key for $raw")
        }
        assertFalse(key in success(official()).toString())
        assertFalse(key in success(setup()).toString())
    }

    @Test
    fun connectionFailureMessagesAreClearAndOmitTheKey() {
        val rejected = DawarichQrLogin.connectionFailureMessage(
            "https://dawarich.example",
            DawarichApiException.ApiError(401, """{"error":"unauthorized $key"}"""),
        )
        assertTrue(rejected.contains("API key", ignoreCase = true) || rejected.contains("rejected", ignoreCase = true))
        assertFalse(key in rejected)

        val unreachable = DawarichQrLogin.connectionFailureMessage(
            "https://dawarich.example",
            DawarichApiException.Network("timeout"),
        )
        assertTrue(unreachable.contains("https://dawarich.example"))
        assertTrue(unreachable.contains("reach", ignoreCase = true) || unreachable.contains("connect", ignoreCase = true))
        assertFalse(key in unreachable)
    }
}
