package com.jhellerstedt.dawarich.data

import com.jhellerstedt.dawarich.api.DawarichApiException
import com.jhellerstedt.dawarich.api.DawarichClient
import com.jhellerstedt.dawarich.api.DawarichQrCredentials
import com.jhellerstedt.dawarich.api.DawarichQrLogin

/**
 * Parse a scanned QR, verify the Dawarich connection, then save URL + key
 * the same way Settings manual entry does ([DawarichSettings.saveConnection]).
 * Credentials are not saved when the QR is bad or the connection check fails.
 */
class DawarichQrSession(
    private val verify: suspend (DawarichQrCredentials) -> Unit,
    private val save: suspend (DawarichQrCredentials) -> Unit,
) {
    constructor(settings: DawarichSettings) : this(
        verify = { credentials -> verifyConnection(credentials) },
        save = { credentials ->
            settings.saveConnection(credentials.serverUrl, credentials.apiKey)
        },
    )

    suspend fun loginFromScan(raw: String): Result<DawarichQrCredentials> {
        val credentials = DawarichQrLogin.parse(raw).getOrElse { error ->
            return Result.failure(error)
        }
        return try {
            verify(credentials)
            save(credentials)
            Result.success(credentials)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(
                IllegalStateException(
                    DawarichQrLogin.connectionFailureMessage(credentials.serverUrl, error),
                    error,
                ),
            )
        }
    }

    companion object {
        suspend fun verifyConnection(credentials: DawarichQrCredentials) {
            val client = DawarichClient(credentials.serverUrl, credentials.apiKey)
            try {
                client.listPlaces()
            } catch (error: DawarichApiException) {
                throw error
            } finally {
                client.close()
            }
        }
    }
}
