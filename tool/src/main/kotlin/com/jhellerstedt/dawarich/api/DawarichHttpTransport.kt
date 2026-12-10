package com.jhellerstedt.dawarich.api

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Shared OkHttp engine for Dawarich API calls. [reset] cancels in-flight calls and
 * drops the pooled client so Refresh / resume / stall recovery can shed half-open
 * sockets after a phone-side DNS/Wi‑Fi/VPN/TLS path break.
 */
object DawarichHttpTransport {
    private val lock = Any()
    private var sharedOkHttp: OkHttpClient? = null

    fun reset() {
        synchronized(lock) {
            sharedOkHttp?.dispatcher?.cancelAll()
            sharedOkHttp?.connectionPool?.evictAll()
            sharedOkHttp = null
        }
    }

    fun newHttpClient(json: Json): HttpClient =
        HttpClient(OkHttp) {
            engine {
                preconfigured = sharedOkHttpClient()
            }
            install(HttpTimeout) {
                connectTimeoutMillis = DawarichClient.CONNECT_TIMEOUT_MS
                requestTimeoutMillis = DawarichClient.REQUEST_TIMEOUT_MS
                socketTimeoutMillis = DawarichClient.SOCKET_TIMEOUT_MS
            }
            install(ContentNegotiation) {
                json(json)
            }
        }

    private fun sharedOkHttpClient(): OkHttpClient =
        synchronized(lock) {
            sharedOkHttp ?: OkHttpClient.Builder()
                .connectTimeout(DawarichClient.CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .readTimeout(DawarichClient.SOCKET_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .writeTimeout(DawarichClient.SOCKET_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .callTimeout(DawarichClient.REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .build()
                .also { sharedOkHttp = it }
        }
}
