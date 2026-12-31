package com.chaosparty.app.online

import com.chaosparty.app.online.net.Http
import com.chaosparty.app.online.net.HttpResponse
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * The server's clock as seen from this phone. Deadlines are server timestamps (the rules compare them with
 * request.time), so timers and "time's up" use this instead of the phone's own clock, which may be minutes off.
 * Commit times (millisecond precision) beat HTTP Date headers (second precision).
 */
class ServerClock(private val local: () -> Long = System::currentTimeMillis) {
    @Volatile var offsetMs: Long = 0; private set
    @Volatile private var precise = false

    fun now(): Instant = Instant.ofEpochMilli(local() + offsetMs)

    fun observe(server: Instant, sentAt: Long, receivedAt: Long, precise: Boolean) {
        if (!precise && this.precise) return
        // The server stamped the request somewhere between send and receive: assume the midpoint.
        offsetMs = server.toEpochMilli() - (sentAt + receivedAt) / 2
        if (precise) this.precise = true
    }

    /** Wraps [http] so every response's Date header refines the offset. */
    fun wrap(http: Http): Http = Http { method, url, headers, body ->
        val sent = local()
        val r: HttpResponse = http.send(method, url, headers, body)
        val received = local()
        r.headers["date"]?.let { d -> runCatching { ZonedDateTime.parse(d, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant() }.getOrNull() }
            ?.let { observe(it.plusMillis(500), sent, received, precise = false) }
        r
    }
}
