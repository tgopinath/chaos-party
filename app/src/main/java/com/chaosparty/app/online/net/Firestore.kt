package com.chaosparty.app.online.net

import kotlinx.serialization.json.*
import java.io.IOException
import java.time.Instant

/**
 * Where the online rooms live. Production: Firebase project gopinath-apps (Firestore + Identity Toolkit REST).
 * Tests point [firestoreHost] / [authHost] at the local emulators.
 */
data class OnlineConfig(
    val apiKey: String,
    val projectId: String = "gopinath-apps",
    val firestoreHost: String = "https://firestore.googleapis.com",
    val authHost: String = "https://identitytoolkit.googleapis.com",
    val tokenHost: String = "https://securetoken.googleapis.com",
) {
    val root get() = "$firestoreHost/v1/projects/$projectId/databases/(default)/documents"
    fun docName(path: String) = "projects/$projectId/databases/(default)/documents/$path"
}

/**
 * Firestore REST value codec. Kotlin side: null, Boolean, Long (Int is widened), Double, String, [Instant],
 * List<Any?> and Map<String, Any?>.
 */
object FsValue {
    fun encode(v: Any?): JsonObject = when (v) {
        null -> obj("nullValue", JsonNull)
        is Boolean -> obj("booleanValue", JsonPrimitive(v))
        is Int -> obj("integerValue", JsonPrimitive(v.toString()))
        is Long -> obj("integerValue", JsonPrimitive(v.toString()))
        is Double -> obj("doubleValue", JsonPrimitive(v))
        is String -> obj("stringValue", JsonPrimitive(v))
        is Instant -> obj("timestampValue", JsonPrimitive(v.toString()))
        is List<*> -> obj("arrayValue", buildJsonObject { put("values", JsonArray(v.map { encode(it) })) })
        is Map<*, *> -> obj("mapValue", buildJsonObject { put("fields", encodeFields(v)) })
        else -> error("Unsupported Firestore value: ${v::class}")
    }

    fun encodeFields(m: Map<*, *>): JsonObject = JsonObject(m.entries.associate { (k, v) -> k as String to encode(v) })

    fun decode(v: JsonElement): Any? {
        val o = v.jsonObject
        val (type, x) = o.entries.firstOrNull() ?: return null
        return when (type) {
            "nullValue" -> null
            "booleanValue" -> x.jsonPrimitive.boolean
            "integerValue" -> x.jsonPrimitive.content.toLong()
            "doubleValue" -> x.jsonPrimitive.double
            "stringValue" -> x.jsonPrimitive.content
            "timestampValue" -> Instant.parse(x.jsonPrimitive.content)
            "arrayValue" -> (x.jsonObject["values"] as? JsonArray)?.map { decode(it) }.orEmpty()
            "mapValue" -> decodeFields(x.jsonObject["fields"] as? JsonObject)
            else -> null // bytes, references, geo points: unused here
        }
    }

    fun decodeFields(fields: JsonObject?): Map<String, Any?> = fields?.mapValues { decode(it.value) }.orEmpty()

    private fun obj(k: String, v: JsonElement) = JsonObject(mapOf(k to v))

    /** A field path; every segment is back-quoted unless it is a simple identifier (user ids may start with a digit). */
    fun path(vararg segments: String) = segments.joinToString(".") { s ->
        if (Regex("[A-Za-z_][A-Za-z_0-9]*").matches(s)) s else "`" + s.replace("\\", "\\\\").replace("`", "\\`") + "`"
    }
}

data class FsDoc(val fields: Map<String, Any?>, val updateTime: Instant?)

/** One write in a commit. [mask] null = replace the whole document. Paths in [serverTime] are set to request.time. */
sealed interface FsWrite {
    val path: String
    data class Update(
        override val path: String,
        val fields: Map<String, Any?>,
        val mask: List<String>? = null,
        val exists: Boolean? = null,
        val serverTime: List<String> = emptyList(),
        /** Only apply if the document was last written at exactly this time (optimistic concurrency). */
        val updateTime: Instant? = null,
    ) : FsWrite
    data class Delete(override val path: String) : FsWrite
}

/** A Firestore error: [status] is the gRPC status name (PERMISSION_DENIED, NOT_FOUND, ALREADY_EXISTS, FAILED_PRECONDITION…). */
class FsException(val code: Int, val status: String, message: String) : IOException("$code $status: $message") {
    val denied get() = status == "PERMISSION_DENIED" || code == 403
    val conflict get() = status == "ALREADY_EXISTS" || status == "FAILED_PRECONDITION" || code == 409
    val notFound get() = status == "NOT_FOUND" || code == 404
    val unauthenticated get() = status == "UNAUTHENTICATED" || code == 401
}

/** Minimal Firestore REST client: get one document and atomic commits. */
class FirestoreRest(
    private val http: Http,
    private val config: OnlineConfig,
    private val token: suspend () -> String?,
) {
    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun headers(): Map<String, String> = token()?.let { mapOf("Authorization" to "Bearer $it") }.orEmpty()

    /** The document, or null when it does not exist. Throws [FsException] (e.g. PERMISSION_DENIED) or IOException. */
    suspend fun get(path: String): FsDoc? {
        val r = http.send("GET", "${config.root}/$path", headers(), null)
        if (r.code == 404) return null
        check(r)
        val o = json.parseToJsonElement(r.body).jsonObject
        return FsDoc(FsValue.decodeFields(o["fields"] as? JsonObject), o["updateTime"]?.jsonPrimitive?.content?.let(Instant::parse))
    }

    /** Applies [writes] atomically; returns the server commit time. */
    suspend fun commit(writes: List<FsWrite>): Instant? {
        val body = buildJsonObject {
            put("writes", JsonArray(writes.map { encodeWrite(it) }))
        }.toString()
        val r = http.send("POST", "${config.root}:commit", headers(), body)
        check(r)
        return runCatching { json.parseToJsonElement(r.body).jsonObject["commitTime"]?.jsonPrimitive?.content?.let(Instant::parse) }.getOrNull()
    }

    fun encodeWrite(w: FsWrite): JsonObject = buildJsonObject {
        when (w) {
            is FsWrite.Delete -> put("delete", config.docName(w.path))
            is FsWrite.Update -> {
                put("update", buildJsonObject {
                    put("name", config.docName(w.path))
                    put("fields", FsValue.encodeFields(w.fields))
                })
                if (w.mask != null) put("updateMask", buildJsonObject { put("fieldPaths", JsonArray(w.mask.map { JsonPrimitive(it) })) })
                if (w.updateTime != null) put("currentDocument", buildJsonObject { put("updateTime", w.updateTime.toString()) })
                else if (w.exists != null) put("currentDocument", buildJsonObject { put("exists", w.exists) })
                if (w.serverTime.isNotEmpty()) put("updateTransforms", JsonArray(w.serverTime.map { p ->
                    buildJsonObject { put("fieldPath", p); put("setToServerValue", "REQUEST_TIME") }
                }))
            }
        }
    }

    private fun check(r: HttpResponse) {
        if (r.code in 200..299) return
        val err = runCatching { json.parseToJsonElement(r.body).jsonObject["error"]?.jsonObject }.getOrNull()
        val status = err?.get("status")?.jsonPrimitive?.content ?: when (r.code) {
            401 -> "UNAUTHENTICATED"; 403 -> "PERMISSION_DENIED"; 404 -> "NOT_FOUND"; 409 -> "ALREADY_EXISTS"; else -> "HTTP_${r.code}"
        }
        throw FsException(r.code, status, err?.get("message")?.jsonPrimitive?.content ?: r.body.take(200))
    }
}
