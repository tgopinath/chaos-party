package com.chaosparty.app.online

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.chaosparty.app.BuildConfig
import com.chaosparty.app.core.locale.LocaleStore
import com.chaosparty.app.domain.model.AgeTier
import com.chaosparty.app.monetization.EntitlementRepository
import com.chaosparty.app.online.net.*
import com.chaosparty.app.online.room.*
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

enum class Connection { IDLE, CONNECTING, LIVE, OFFLINE, GONE }

/** Why the last action failed, for a short message. */
enum class OnlineError { NETWORK, NOT_FOUND, CANT_JOIN, TOO_LATE, FAILED }

data class OnlineState(
    val code: String? = null,
    val me: String? = null,
    val room: Room? = null,
    val connection: Connection = Connection.IDLE,
    val error: OnlineError? = null,
    val busy: Boolean = false,
)

/** Remembers the room you're in and your nickname/avatar, so the app can put you back after it was closed. */
class OnlinePrefs(private val prefs: SharedPreferences) : SessionStore {
    var code: String?
        get() = prefs.getString("code", null)
        set(v) = prefs.edit { putString("code", v) }
    var name: String
        get() = prefs.getString("name", "").orEmpty()
        set(v) = prefs.edit { putString("name", v) }
    var avatar: Int
        get() = prefs.getInt("avatar", 0)
        set(v) = prefs.edit { putInt("avatar", v) }

    override fun load(): AuthSession? {
        val uid = prefs.getString("uid", null) ?: return null
        return AuthSession(uid, prefs.getString("idToken", "").orEmpty(), prefs.getString("refreshToken", "").orEmpty(), prefs.getLong("expiresAt", 0))
    }

    override fun save(s: AuthSession?) {
        prefs.edit {
            if (s == null) listOf("uid", "idToken", "refreshToken", "expiresAt").forEach(::remove)
            else putString("uid", s.uid).putString("idToken", s.idToken).putString("refreshToken", s.refreshToken).putLong("expiresAt", s.expiresAt)
        }
    }
}

/**
 * Online rooms for players on different phones. Transport: Firestore REST, polled (1 s during a round, 2 s otherwise)
 * only while the app is in the foreground; every write is a small masked update. Leaving the app stops polling; coming
 * back reads the room and sends a heartbeat at once, so the player reconnects to the same seat (same anonymous uid,
 * kept on the phone). The host's phone also runs the room's clock (closing rounds when time is up or everyone is in),
 * and if the host disappears for 40 s the longest-seated player's phone takes over.
 */
@Singleton
class OnlineRooms @Inject constructor(
    @ApplicationContext context: Context,
    private val locale: LocaleStore,
    private val entitlements: EntitlementRepository,
) {
    val prefs = OnlinePrefs(context.getSharedPreferences("online_rooms", Context.MODE_PRIVATE))
    val prompts = OnlinePrompts.assets(context)
    private val config = OnlineConfig(apiKey = BuildConfig.FIREBASE_API_KEY)
    val clock = ServerClock()
    private val http = clock.wrap(UrlConnectionHttp())
    private val auth = AnonAuth(http, config, prefs)
    private val client = RoomClient(FirestoreRest(http, config) { auth.token() }) { auth.session().uid }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val random = Random.Default

    private val _state = MutableStateFlow(OnlineState(code = prefs.code))
    val state: StateFlow<OnlineState> = _state.asStateFlow()

    private var foreground = true
    private var poller: Job? = null
    private var lastHeartbeat: Instant = Instant.EPOCH

    init {
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { foreground = true; if (_state.value.code != null) startPolling() }
            override fun onStop(owner: LifecycleOwner) { foreground = false; poller?.cancel() }
        })
    }

    fun profile() = Profile(prefs.name, prefs.avatar, locale.contentLanguage())

    fun saveProfile(name: String, avatar: Int) {
        prefs.name = Nickname.clean(name)
        prefs.avatar = avatar
    }

    fun clearError() = _state.update { it.copy(error = null) }

    // ---------- entering and leaving ----------

    fun create(onDone: (String) -> Unit) = action {
        val code = client.create(profile(), OnlineGame.MOST_LIKELY, AgeTier.DEFAULT, emptyList(), 5, clock.now())
        enter(code)
        onDone(code)
    }

    fun join(code: String, onDone: (String) -> Unit) = action {
        val c = Room.normalizeCode(code)
        val mine = runCatching { client.get(c) }.getOrNull()
        if (mine == null || auth.uid !in mine.room.players) {
            try {
                client.join(c, profile())
            } catch (e: FsException) {
                throw if (e.notFound) JoinError(OnlineError.NOT_FOUND) else if (e.denied || e.conflict) JoinError(OnlineError.CANT_JOIN) else e
            }
        }
        enter(c)
        onDone(c)
    }

    /** Re-opens the remembered room (after the app was closed). */
    fun resume(code: String) {
        if (_state.value.code == code && poller?.isActive == true) return
        enter(code)
    }

    fun leave() {
        val s = _state.value
        val code = s.code ?: return
        poller?.cancel()
        prefs.code = null
        _state.value = OnlineState()
        val room = s.room ?: return
        scope.launch { runCatching { client.leave(code, room, RoomMachine.nextHost(room, clock.now())) } }
    }

    private fun enter(code: String) {
        prefs.code = code
        lastHeartbeat = Instant.EPOCH
        _state.update { it.copy(code = code, me = auth.uid, connection = Connection.CONNECTING, room = if (it.code == code) it.room else null) }
        startPolling()
    }

    // ---------- player actions ----------

    fun vote(choice: String) = roomAction { code, room -> timed { client.vote(code, room.round.n, choice) } }
    fun answer(text: String) = roomAction { code, room -> timed { client.answer(code, room.round.n, text) } }
    fun react(emoji: Int) = scope.launch {
        val code = _state.value.code ?: return@launch
        runCatching { timed { client.react(code, emoji) } }
    }

    // ---------- host actions ----------

    fun start(game: OnlineGame, rounds: Int, tier: AgeTier, packs: List<String>) = roomAction { code, room ->
        host(code, RoomMachine.start(room, game, rounds, tier, packs, picker(room.copy(game = game, tier = tier, packs = packs)), clock.now(), random))
    }

    fun next() = roomAction { code, room -> host(code, RoomMachine.next(room, picker(room), clock.now(), random)) }
    fun toLobby() = roomAction { code, room -> host(code, RoomMachine.backToLobby(room)) }
    fun closeWriting() = roomAction { code, _ -> scored(code) { closeWritePatch(it) } }
    fun reveal(result: String = "") = roomAction { code, _ -> scored(code) { RoomMachine.reveal(it, result) } }
    fun kick(uid: String) = roomAction { code, room -> timed { client.kick(code, room, uid) } }

    private fun picker(room: Room) = PromptPicker { game, type, used ->
        prompts.pick(game, room.tier, room.packs.toSet().ifEmpty { OnlinePrompts.packsFor(com.chaosparty.app.domain.model.PartyType.FRIENDS) },
            entitlements.isPremium.value, used, random, type)
    }

    private fun closeWritePatch(room: Room): HostPatch {
        val truth = prompts.get(room.game, room.round.prompt, locale.contentLanguage())
        return RoomMachine.closeWrite(room, truth?.accepted.orEmpty(), clock.now(), random)
    }

    /**
     * A host write that depends on every vote/answer (closing the writing, the reveal): computed from a fresh read and
     * applied only if nobody wrote in between, so a last-second vote is never lost. Retries a few times in a busy room.
     */
    private suspend fun scored(code: String, patch: (Room) -> HostPatch?) {
        repeat(4) { attempt ->
            val snap = refresh(code) ?: return
            try {
                host(code, patch(snap.room) ?: return, snap.updateTime)
                return
            } catch (e: FsException) {
                if (!e.conflict || attempt == 3) throw e
            }
        }
    }

    private suspend fun host(code: String, patch: HostPatch, ifUnchangedSince: Instant? = null) {
        timed { client.host(code, patch, ifUnchangedSince) }
        refresh(code)
    }

    // ---------- polling ----------

    private fun startPolling() {
        if (!foreground) return
        poller?.cancel()
        poller = scope.launch {
            while (isActive) {
                val code = _state.value.code ?: break
                val room = try {
                    tick(code)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    _state.update { it.copy(connection = if (e is FsException && (e.denied || e.notFound)) Connection.GONE else Connection.OFFLINE) }
                    if (e is FsException && (e.denied || e.notFound)) { prefs.code = null; break }
                    if (e is FsException && e.unauthenticated) auth.invalidate()
                    null
                }
                val busy = room?.round?.phase in setOf(Phase.WRITE, Phase.VOTE)
                delay(if (busy) 1000 else 2000)
            }
        }
    }

    /** One poll: read, heartbeat, and the host's (or successor's) automatic duties. */
    private suspend fun tick(code: String): Room? {
        val snap = refresh(code) ?: throw FsException(404, "NOT_FOUND", "room gone")
        var room = snap.room
        val me = auth.session().uid
        val now = clock.now()
        if (me !in room.players) throw FsException(403, "PERMISSION_DENIED", "not in room")
        if (Duration.between(lastHeartbeat, now) >= RoomMachine.HEARTBEAT) {
            timed { client.heartbeat(code, profile()) }
            lastHeartbeat = now
        }
        if (room.hostUid != me && RoomMachine.successor(room, now) == me) {
            runCatching { timed { client.takeOver(code) } }
            room = refresh(code)?.room ?: room
        }
        if (room.hostUid == me && RoomMachine.autoStep(room, clock.now()) != null) {
            // Recomputed on a fresh read inside scored(): our own heartbeat above already changed the document.
            val ok = runCatching {
                scored(code) { fresh ->
                    when (RoomMachine.autoStep(fresh, clock.now())) {
                        RoomMachine.Step.CLOSE_WRITE -> closeWritePatch(fresh)
                        RoomMachine.Step.REVEAL -> RoomMachine.reveal(fresh, if (fresh.game == OnlineGame.TRUTH_OR_DARE) "skip" else "")
                        null -> null
                    }
                }
            }
            // Still racing after a few tries (a very busy room): the next poll tries again.
            ok.exceptionOrNull()?.let { if (it is FsException && !it.conflict) throw it }
        }
        return _state.value.room
    }

    private suspend fun refresh(code: String): RoomSnapshot? {
        val snap = client.get(code) ?: return null
        _state.update { it.copy(room = snap.room, me = auth.uid, connection = Connection.LIVE) }
        return snap
    }

    private suspend fun <T> timed(block: suspend () -> T?): T? {
        val sent = System.currentTimeMillis()
        val r = block()
        if (r is Instant) clock.observe(r, sent, System.currentTimeMillis(), precise = true)
        return r
    }

    private class JoinError(val error: OnlineError) : Exception()

    private fun action(block: suspend () -> Unit) = scope.launch {
        _state.update { it.copy(busy = true, error = null) }
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(error = classify(e)) }
        } finally {
            _state.update { it.copy(busy = false) }
        }
    }

    private fun roomAction(block: suspend (String, Room) -> Unit) = action {
        val s = _state.value
        val code = s.code ?: return@action
        val room = s.room ?: return@action
        try {
            block(code, room)
        } catch (e: FsException) {
            // A vote/answer after the deadline, or a host write that raced another write.
            throw if (e.denied || e.conflict) JoinError(OnlineError.TOO_LATE) else e
        }
        runCatching { refresh(code) }
    }

    private fun classify(e: Exception) = when (e) {
        is JoinError -> e.error
        is FsException -> OnlineError.FAILED
        is IOException -> OnlineError.NETWORK
        else -> OnlineError.FAILED
    }

    companion object {
        /** Link inside the share text and QR code; the app opens it (see the intent filter in the manifest). */
        fun joinLink(code: String) = "chaosparty://join/$code"
    }
}
