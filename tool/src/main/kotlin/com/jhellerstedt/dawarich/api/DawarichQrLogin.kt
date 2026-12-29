package com.jhellerstedt.dawarich.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.net.URI
import java.net.URISyntaxException

/**
 * Server URL and API key read from a scanned Dawarich login QR.
 *
 * Two payloads are accepted:
 *
 * 1. Dawarich Account → API access (official apps):
 *    `{"server_url":"<root_url>","api_key":"<key>"}`
 * 2. Setup code from `scripts/make-setup-qr.sh`:
 *    `{"type":"light-dawarich-setup","version":1,"url":"...","apiKey":"..."}`
 *
 * [toString] omits the API key.
 */
data class DawarichQrCredentials(
    val serverUrl: String,
    val apiKey: String,
) {
    override fun toString(): String = "DawarichQrCredentials(serverUrl=$serverUrl, apiKey=<redacted>)"
}

object DawarichQrLogin {
    const val SETUP_TYPE = "light-dawarich-setup"
    const val SETUP_VERSION = 1

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
    }

    /**
     * Parse a scanned QR payload into normalized credentials.
     * Failure messages never include the API key.
     */
    fun parse(raw: String): Result<DawarichQrCredentials> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return fail("QR code was empty")
        }

        val obj = if (trimmed.startsWith("{")) {
            runCatching { json.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
        } else {
            null
        } ?: return fail(NOT_LOGIN_CODE)

        val type = obj.string("type")
        val serverUrl: String
        val apiKey: String
        if (type != null) {
            if (type != SETUP_TYPE) {
                return fail(NOT_LOGIN_CODE)
            }
            val version = (obj["version"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
                ?: return fail("The setup code has no version.")
            if (version != SETUP_VERSION) {
                return fail("This setup code needs a newer version of Dawarich.")
            }
            serverUrl = obj.string("url")?.trim().orEmpty()
            apiKey = obj.string("apiKey")?.trim().orEmpty()
            if (serverUrl.isEmpty()) {
                return fail("The setup code has no server URL.")
            }
            if (apiKey.isEmpty()) {
                return fail("The setup code has no API key.")
            }
        } else {
            serverUrl = obj.string("server_url")?.trim().orEmpty()
            apiKey = obj.string("api_key")?.trim().orEmpty()
            if (serverUrl.isEmpty() || apiKey.isEmpty()) {
                return fail("QR is missing server_url or api_key")
            }
        }

        urlError(serverUrl)?.let { return fail(it) }

        return Result.success(
            DawarichQrCredentials(
                serverUrl = DawarichClient.normalizeBaseUrl(serverUrl),
                apiKey = apiKey,
            ),
        )
    }

    fun connectionFailureMessage(serverUrl: String, error: Throwable): String {
        return when (error) {
            is DawarichApiException.ApiError -> when (error.statusCode) {
                401, 403 -> "Could not connect to $serverUrl: the API key was rejected."
                else -> "Could not connect to $serverUrl: HTTP ${error.statusCode}."
            }
            is DawarichApiException.Network ->
                "Could not reach $serverUrl. Check the server URL and network."
            else -> "Could not connect to $serverUrl."
        }
    }

    private fun urlError(url: String): String? {
        val uri = try {
            URI(url)
        } catch (_: URISyntaxException) {
            return "The QR code's server URL is not valid."
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "https" && scheme != "http") {
            return "The QR code's server URL must start with https:// or http://."
        }
        if (uri.host.isNullOrEmpty()) {
            return "The QR code's server URL has no host."
        }
        return null
    }

    private fun JsonObject.string(name: String): String? =
        (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun fail(reason: String): Result<DawarichQrCredentials> =
        Result.failure(IllegalArgumentException(reason))

    private const val NOT_LOGIN_CODE =
        "QR is not a Dawarich login code. Scan the Account → API access QR, or a setup code from scripts/make-setup-qr.sh."
}
