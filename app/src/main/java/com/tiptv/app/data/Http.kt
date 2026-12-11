package com.tiptv.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

object Http {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /** Big downloads (playlists, TV guides): an overall cap so a stalled server can't hang loading forever. */
    val bulkClient: OkHttpClient by lazy {
        client.newBuilder().callTimeout(6, TimeUnit.MINUTES).build()
    }

    /** Short timeouts, used to probe which Plex connection address is reachable. */
    val probeClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private fun request(url: String, headers: Map<String, String>): Request.Builder {
        val b = Request.Builder().url(url).header("User-Agent", Store.userAgent)
        headers.forEach { (k, v) -> b.header(k, v) }
        return b
    }

    suspend fun getString(
        url: String,
        headers: Map<String, String> = emptyMap(),
        http: OkHttpClient = client,
    ): String = withContext(Dispatchers.IO) {
        http.newCall(request(url, headers).build()).execute().use { r ->
            if (!r.isSuccessful) throw HttpException(r.code, httpError(r.code))
            r.body?.string().orEmpty()
        }
    }

    suspend fun postJson(url: String, json: String, headers: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) {
            val body = json.toRequestBody("application/json; charset=utf-8".toMediaType())
            client.newCall(request(url, headers).post(body).build()).execute().use { r ->
                if (!r.isSuccessful) throw HttpException(r.code, httpError(r.code))
                r.body?.string().orEmpty()
            }
        }

    suspend fun delete(url: String, headers: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) {
            client.newCall(request(url, headers).delete().build()).execute().use { r ->
                if (!r.isSuccessful) throw HttpException(r.code, httpError(r.code))
                r.body?.string().orEmpty()
            }
        }

    /** Opens a (possibly gzipped) stream and hands it to [block] on the IO dispatcher. */
    suspend fun <T> withStream(url: String, http: OkHttpClient = client, block: (InputStream) -> T): T = withContext(Dispatchers.IO) {
        http.newCall(request(url, emptyMap()).build()).execute().use { r ->
            if (!r.isSuccessful) throw HttpException(r.code, httpError(r.code))
            val body = r.body ?: throw IOException("Empty response")
            val raw = BufferedInputStream(body.byteStream(), 64 * 1024)
            raw.mark(4)
            val b1 = raw.read()
            val b2 = raw.read()
            raw.reset()
            val input: InputStream = if (b1 == 0x1f && b2 == 0x8b) GZIPInputStream(raw, 64 * 1024) else raw
            block(input)
        }
    }

    private fun httpError(code: Int) = when (code) {
        401, 403 -> "Access denied by server (HTTP $code) – check your login"
        404 -> "Not found on server (HTTP 404) – check the URL"
        else -> "Server returned HTTP $code"
    }
}

/** An HTTP error response, with its status [code] (so callers can tell "gone" from "try again"). */
class HttpException(val code: Int, message: String) : IOException(message)
