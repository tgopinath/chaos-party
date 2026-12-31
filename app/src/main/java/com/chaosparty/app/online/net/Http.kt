package com.chaosparty.app.online.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** A plain HTTP exchange. The online client only needs JSON over HTTPS, so no HTTP library is pulled in. */
data class HttpResponse(val code: Int, val body: String, val headers: Map<String, String> = emptyMap())

fun interface Http {
    /** Throws [IOException] when the network is unreachable; any HTTP status is returned, not thrown. */
    suspend fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse
}

/** [Http] over HttpURLConnection, on the IO dispatcher. */
class UrlConnectionHttp(private val timeoutMs: Int = 10_000) : Http {
    override suspend fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse =
        withContext(Dispatchers.IO) {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                // HttpURLConnection has no PATCH: Firebase accepts POST with a method override.
                if (method == "PATCH") {
                    c.requestMethod = "POST"
                    c.setRequestProperty("X-HTTP-Method-Override", "PATCH")
                } else c.requestMethod = method
                c.connectTimeout = timeoutMs
                c.readTimeout = timeoutMs
                c.useCaches = false
                headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
                if (body != null) {
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val code = c.responseCode
                val stream = if (code >= 400) c.errorStream else c.inputStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                val h = c.headerFields.filterKeys { it != null }.mapKeys { it.key.lowercase() }.mapValues { it.value.firstOrNull().orEmpty() }
                HttpResponse(code, text, h)
            } finally {
                c.disconnect()
            }
        }
}
