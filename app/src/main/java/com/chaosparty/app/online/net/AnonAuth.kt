package com.chaosparty.app.online.net

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

/** A Firebase anonymous user. [expiresAt] is epoch millis on the local clock. */
data class AuthSession(val uid: String, val idToken: String, val refreshToken: String, val expiresAt: Long)

/** Keeps the session across app restarts, so a player keeps the same uid (and seat) when the app is killed and reopened. */
interface SessionStore {
    fun load(): AuthSession?
    fun save(s: AuthSession?)
}

class MemorySessionStore(private var s: AuthSession? = null) : SessionStore {
    override fun load() = s
    override fun save(s: AuthSession?) { this.s = s }
}

class AuthException(val code: Int, message: String) : java.io.IOException(message)

/**
 * Anonymous sign-in through the Identity Toolkit REST API (no Firebase SDK, no google-services.json):
 * accounts:signUp creates the user; securetoken refreshes the 1-hour ID token with the stored refresh token.
 */
class AnonAuth(
    private val http: Http,
    private val config: OnlineConfig,
    private val store: SessionStore,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    @Volatile private var cached: AuthSession? = null

    val uid: String? get() = (cached ?: store.load())?.uid

    /** A valid session: the stored one, refreshed when it expires within 5 minutes, or a new anonymous user. */
    suspend fun session(): AuthSession = lock.withLock {
        val s = cached ?: store.load()
        val fresh = when {
            s == null -> signUp()
            s.expiresAt - now() > 5 * 60_000 -> s
            else -> runCatching { refresh(s) }.getOrElse { e ->
                // A revoked/deleted refresh token can't be repaired: start over as a new anonymous user.
                if (e is AuthException && e.code in 400..499) signUp() else throw e
            }
        }
        if (fresh != s) store.save(fresh)
        cached = fresh
        fresh
    }

    suspend fun token(): String = session().idToken

    /** Forces a refresh on the next call (after the server rejected the token). */
    fun invalidate() {
        cached = cached?.copy(expiresAt = 0)
    }

    private suspend fun signUp(): AuthSession {
        val r = http.send("POST", "${config.authHost}/v1/accounts:signUp?key=${config.apiKey}", emptyMap(),
            buildJsonObject { put("returnSecureToken", true) }.toString())
        if (r.code !in 200..299) throw AuthException(r.code, "signUp failed: ${r.code}")
        val o = json.parseToJsonElement(r.body).jsonObject
        return AuthSession(
            uid = o.str("localId"), idToken = o.str("idToken"), refreshToken = o.str("refreshToken"),
            expiresAt = now() + (o.str("expiresIn").toLongOrNull() ?: 3600) * 1000,
        )
    }

    private suspend fun refresh(s: AuthSession): AuthSession {
        val r = http.send("POST", "${config.tokenHost}/v1/token?key=${config.apiKey}", emptyMap(),
            buildJsonObject { put("grant_type", "refresh_token"); put("refresh_token", s.refreshToken) }.toString())
        if (r.code !in 200..299) throw AuthException(r.code, "refresh failed: ${r.code}")
        val o = json.parseToJsonElement(r.body).jsonObject
        return AuthSession(
            uid = o.str("user_id").ifEmpty { s.uid }, idToken = o.str("id_token"),
            refreshToken = o.str("refresh_token").ifEmpty { s.refreshToken },
            expiresAt = now() + (o.str("expires_in").toLongOrNull() ?: 3600) * 1000,
        )
    }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.content.orEmpty()
}
