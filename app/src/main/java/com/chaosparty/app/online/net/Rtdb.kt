package com.chaosparty.app.online.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.*
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Where the online rooms live: Firebase project gopinath-apps, Realtime Database instance gopinath-apps-default-rtdb,
 * over REST, with anonymous Identity Toolkit auth. Tests point [databaseUrl] at the local Database emulator ([namespace]).
 */
data class OnlineConfig(
    val apiKey: String,
    val databaseUrl: String = "https://gopinath-apps-default-rtdb.asia-southeast1.firebasedatabase.app",
    /** Emulator namespace (?ns=…); empty for the live database. */
    val namespace: String = "",
    val authHost: String = "https://identitytoolkit.googleapis.com",
    val tokenHost: String = "https://securetoken.googleapis.com",
)

/** An RTDB REST error. 401 is both "Permission denied" and an expired token; [expiredToken] tells them apart. */
class RtdbException(val code: Int, message: String) : IOException("$code: $message") {
    val expiredToken get() = code == 401 && (message?.contains("expired", true) == true || message?.contains("token", true) == true)
    val denied get() = (code == 401 || code == 403) && !expiredToken
    val notFound get() = code == 404
}

/** The server-timestamp placeholder; the rules compare it with `now`. */
val ServerTime: JsonObject = buildJsonObject { put(".sv", "timestamp") }

/**
 * Minimal Firebase Realtime Database REST client: reads, multi-path updates (PATCH), deletes and a live mirror of one
 * path read from the REST event stream (Server-Sent Events).
 */
class Rtdb(
    private val http: Http,
    private val config: OnlineConfig,
    private val token: suspend () -> String?,
    private val stream: EventStream = UrlEventStream(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun url(path: String): String {
        val q = buildList {
            if (config.namespace.isNotEmpty()) add("ns=" + config.namespace)
            token()?.let { add("auth=" + URLEncoder.encode(it, "UTF-8")) }
        }
        return "${config.databaseUrl}/${path.trim('/')}.json" + if (q.isEmpty()) "" else "?" + q.joinToString("&")
    }

    /** The value at [path] (JsonNull when nothing is there). */
    suspend fun get(path: String): JsonElement = parse(check(http.send("GET", url(path), emptyMap(), null)))

    /** Writes every `relative/path → value` atomically (null deletes); returns the stored values (server times resolved). */
    suspend fun update(path: String, values: Map<String, JsonElement>): JsonElement =
        parse(check(http.send("PATCH", url(path), emptyMap(), JsonObject(values).toString())))

    suspend fun put(path: String, value: JsonElement): JsonElement = parse(check(http.send("PUT", url(path), emptyMap(), value.toString())))

    suspend fun delete(path: String) { check(http.send("DELETE", url(path), emptyMap(), null)) }

    /** Opens the event stream of [path] and emits the whole value there after every change. */
    fun listen(path: String): Flow<JsonElement> = callbackFlow {
        var mirror: JsonElement = JsonNull
        stream.open(url(path)) { event, data ->
            when (event) {
                "put", "patch" -> {
                    val o = json.parseToJsonElement(data).jsonObject
                    val at = o["path"]?.jsonPrimitive?.content.orEmpty()
                    val value = o["data"] ?: JsonNull
                    mirror = if (event == "put") Mirror.put(mirror, at, value) else Mirror.patch(mirror, at, value)
                    trySend(mirror)
                }
                "cancel" -> throw RtdbException(401, "Permission denied (stream cancelled)")
                "auth_revoked" -> throw RtdbException(401, "Auth token is expired (stream)")
            }
            isActive
        }
        close()
        awaitClose()
    }.flowOn(Dispatchers.IO)

    private fun check(r: HttpResponse): String {
        if (r.code in 200..299) return r.body
        val msg = runCatching { json.parseToJsonElement(r.body).jsonObject["error"]?.jsonPrimitive?.content }.getOrNull()
        throw RtdbException(r.code, msg ?: r.body.take(200))
    }

    private fun parse(body: String): JsonElement = if (body.isBlank()) JsonNull else json.parseToJsonElement(body)
}

/** Applies RTDB stream events to a local copy of the listened tree. */
object Mirror {
    private fun segments(path: String) = path.split('/').filter { it.isNotEmpty() }

    fun put(root: JsonElement, path: String, value: JsonElement): JsonElement = set(root, segments(path), value)

    fun patch(root: JsonElement, path: String, values: JsonElement): JsonElement =
        (values as? JsonObject)?.entries?.fold(root) { acc, (k, v) -> set(acc, segments(path) + segments(k), v) } ?: root

    private fun set(node: JsonElement, segs: List<String>, value: JsonElement): JsonElement {
        if (segs.isEmpty()) return value
        val obj = (node as? JsonObject)?.toMutableMap() ?: mutableMapOf()
        val child = set(obj[segs[0]] ?: JsonNull, segs.drop(1), value)
        if (child is JsonNull || (child is JsonObject && child.isEmpty())) obj.remove(segs[0]) else obj[segs[0]] = child
        return if (obj.isEmpty()) JsonNull else JsonObject(obj)
    }
}

/** Server-Sent Events reader. [onEvent] returns false to stop. Returns when the stream ends; throws when it can't open. */
fun interface EventStream {
    suspend fun open(url: String, onEvent: (event: String, data: String) -> Boolean)
}

/**
 * [EventStream] over HttpURLConnection. Keep-alives arrive every ~30 s, so the read timeout is 60 s. Reads block, so a
 * watchdog closes the connection as soon as the collecting coroutine is cancelled (leaving the room, app in background).
 */
class UrlEventStream(private val readTimeoutMs: Int = 60_000) : EventStream {
    override suspend fun open(url: String, onEvent: (event: String, data: String) -> Boolean) {
        var target = url
        repeat(3) {
            val c = URL(target).openConnection() as HttpURLConnection
            val redirect = coroutineScope {
                val watchdog = launch { try { awaitCancellation() } finally { c.disconnect() } }
                try {
                    withContext(Dispatchers.IO) { read(c, onEvent) }
                } catch (e: IOException) {
                    ensureActive() // closed by the watchdog: report the cancellation, not the socket error
                    throw e
                } finally {
                    watchdog.cancel()
                    c.disconnect()
                }
            }
            target = redirect ?: return
        }
        throw IOException("too many redirects")
    }

    /** Reads events until the stream ends; returns a redirect location instead when the server sends one. */
    private fun read(c: HttpURLConnection, onEvent: (event: String, data: String) -> Boolean): String? {
        c.instanceFollowRedirects = false
        c.setRequestProperty("Accept", "text/event-stream")
        c.connectTimeout = 10_000
        c.readTimeout = readTimeoutMs
        val code = c.responseCode
        if (code in 300..399) return c.getHeaderField("Location") ?: throw IOException("redirect without location")
        if (code !in 200..299) throw RtdbException(code, c.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty())
        c.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
            var event = ""
            while (true) {
                val line = reader.readLine() ?: return null
                when {
                    line.startsWith("event:") -> event = line.substringAfter(':').trim()
                    line.startsWith("data:") -> if (!onEvent(event, line.substringAfter(':').trim())) return null
                }
            }
        }
    }
}
