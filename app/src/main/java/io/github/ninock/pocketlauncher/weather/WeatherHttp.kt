package io.github.ninock.pocketlauncher.weather

import io.github.ninock.pocketlauncher.core.weather.OpenMeteo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/** Fetches the body of one address. The weather's only way out to the network. */
fun interface WeatherHttp {
    /** The body of [url]; an [IOException] when it can't be had (offline, a timeout, an HTTP error, too large). */
    suspend fun get(url: String): String
}

/**
 * Open-Meteo over HTTPS, with the platform's [HttpURLConnection] (no networking library): only Open-Meteo's two hosts
 * ([OpenMeteo.HOSTS], refused otherwise, and redirects are never followed), 10 s to connect and 10 s for each read, 20 s
 * at most in all, at most 1 MB, nothing cached. Cancelling the caller disconnects at once. Blocking work runs on the IO
 * dispatcher, never the main thread. The repository makes one request at a time.
 */
class OpenMeteoHttp : WeatherHttp {
    override suspend fun get(url: String): String {
        val target: URL = try {
            URI(url).toURL()
        } catch (e: Exception) {
            throw IOException("Not an address: $url", e)
        }
        if (target.protocol != "https" || target.host !in OpenMeteo.HOSTS) throw IOException("Not an Open-Meteo address: ${target.host}")
        return withTimeoutOrNull(TOTAL_MS) {
            coroutineScope {
                // openConnection makes no connection yet; the read below does, off the main thread.
                val connection = target.openConnection() as HttpURLConnection
                val body = async(Dispatchers.IO) { read(connection) }
                try {
                    body.await()
                } catch (e: CancellationException) {
                    // A blocked socket read doesn't notice the cancellation: closing the connection ends it.
                    connection.disconnect()
                    throw e
                }
            }
        } ?: throw IOException("Open-Meteo didn't answer in time")
    }

    private fun read(connection: HttpURLConnection): String = try {
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.useCaches = false
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Accept", "application/json")
        val code = connection.responseCode
        if (code !in 200..299) throw IOException("Open-Meteo answered HTTP $code")
        connection.inputStream.use { readCapped(it) }
    } finally {
        connection.disconnect()
    }

    private fun readCapped(input: InputStream): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            if (out.size() > MAX_BYTES) throw IOException("Open-Meteo's answer is too large")
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private companion object {
        const val TIMEOUT_MS = 10_000
        const val TOTAL_MS = 20_000L
        const val MAX_BYTES = 1024 * 1024
    }
}
