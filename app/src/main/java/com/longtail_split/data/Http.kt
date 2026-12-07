package com.longtail_split.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class HttpException(val status: Int, message: String) : IOException(message)

internal object Http {
    private const val UA = "LongtailSplit-Android/1.0"

    suspend fun request(url: String, method: String = "GET", body: String? = null, timeoutMs: Int = 15_000): String = withContext(Dispatchers.IO) {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("accept", "application/json")
            setRequestProperty("user-agent", UA)
            if (body != null) {
                doOutput = true
                setRequestProperty("content-type", "application/json")
            }
        }
        try {
            if (body != null) conn.outputStream.use { it.write(body.toByteArray()) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw HttpException(code, text)
            text
        } finally {
            conn.disconnect()
        }
    }

    /** Retries rate limits and transient network errors with backoff. */
    suspend fun <T> retrying(attempts: Int = 4, block: suspend () -> T): T {
        var wait = 600L
        repeat(attempts - 1) {
            try {
                return block()
            } catch (e: HttpException) {
                if (e.status != 429 && e.status < 500) throw e
            } catch (e: IOException) {
                // network blip
            }
            delay(wait)
            wait *= 2
        }
        return block()
    }
}
