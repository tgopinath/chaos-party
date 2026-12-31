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
 * Online rooms for players on different phones. Transport: Firebase Realtime Database over REST. While the app is in the
 * foreground the room is mirrored from the REST event stream (only changes travel, no per-read cost); if the stream
 * can't be opened it falls back to slow polling (every 5 s) and keeps retrying the stream. Every write is one small
 * multi-path update. Leaving the app closes the stream; coming back reopens it and sends a heartbeat at once, so the
 * player reconnects to the same seat (same anonymous uid, kept on the phone). The host's phone runs the room's clock
 * (closing rounds when time is up or everyone is in), and if the host disappears for 40 s the longest-seated player's
 * phone takes over. Expired rooms are ignored and deleted by whoever finds them.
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
    private val client = RoomClient(Rtdb(http, config, { auth.token() })) { auth.session().uid }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val random = Random.Default

    private val _state = MutableStateFlow(OnlineState(code = prefs.code))
    val state: StateFlow<OnlineState> = _state.asStateFlow()

    private var foreground = true
    private var session: Job? = null
    private var hostBusy = false
    private var lastTakeOver: Instant = Instant.EPOCH

    init {
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { foreground = true; if (_state.value.code != null) startSession() }
            override fun onStop(owner: LifecycleOwner) { foreground = false; session?.cancel() }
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
        if (mine == null || auth.uid !in mine.players) {
            try {
                client.join(c, profile())
            } catch (e: RtdbException) {
                throw if (e.denied || e.notFound) JoinError(OnlineError.CANT_JOIN) else e
            }
        }
        enter(c)
        onDone(c)
    }

    /** Re-opens the remembered room (after the app was closed). */
    fun resume(code: String) {
        if (_state.value.code == code && session?.isActive == true) return
        enter(code)
    }

    fun leave() {
        val s = _state.value
        val code = s.code ?: return
        session?.cancel()
        prefs.code = null
        _state.value = OnlineState()
        val room = s.room ?: return
        scope.launch { runCatching { client.leave(code, room, RoomMachine.nextHost(room, clock.now())) } }
    }

    private fun enter(code: String) {
        prefs.code = code
        _state.update { it.copy(code = code, me = auth.uid, connection = Connection.CONNECTING, room = if (it.code == code) it.room else null) }
        startSession()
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
        client.host(code, RoomMachine.start(room, game, rounds, tier, packs, picker(room.copy(game = game, tier = tier, packs = packs)), clock.now(), random))
    }

    fun next() = roomAction { code, room -> client.host(code, RoomMachine.next(room, picker(room), clock.now(), random)) }
    fun toLobby() = roomAction { code, room -> client.host(code, RoomMachine.backToLobby(room)) }
    fun closeWriting() = roomAction { code, _ -> scored(code) { closeWritePatch(it) } }
    fun reveal(result: String = "") = roomAction { code, _ -> scored(code) { RoomMachine.reveal(it, result) } }
    fun kick(uid: String) = roomAction { code, room -> client.kick(code, room, uid) }

    private fun picker(room: Room) = PromptPicker { game, type, used ->
        prompts.pick(game, room.tier, room.packs.toSet().ifEmpty { OnlinePrompts.packsFor(com.chaosparty.app.domain.model.PartyType.FRIENDS) },
            entitlements.isPremium.value, used, random, type)
    }

    private fun closeWritePatch(room: Room): HostPatch {
        val truth = prompts.get(room.game, room.round.prompt, locale.contentLanguage())
        return RoomMachine.closeWrite(room, truth?.accepted.orEmpty(), clock.now(), random)
    }

    /**
     * A host write that depends on every vote/answer (closing the writing, the reveal): the host first closes the round
     * (the rules then refuse any later vote), reads the room once, and scores from that complete read, so a last-second
     * vote is either counted or refused, never lost.
     */
    private suspend fun scored(code: String, patch: (Room) -> HostPatch?) {
        if (hostBusy) return
        hostBusy = true
        try {
            client.host(code, RoomMachine.close())
            val room = client.get(code) ?: return
            if (room.hostUid != auth.uid) return
            client.host(code, patch(room) ?: return)
        } finally {
            hostBusy = false
        }
    }

    // ---------- the live session: stream, heartbeat, host duties ----------

    private fun startSession() {
        if (!foreground) return
        session?.cancel()
        session = scope.launch {
            val code = _state.value.code ?: return@launch
            launch { heartbeats(code) }
            launch { duties(code) }
            mirror(code)
        }
    }

    /** Keeps [OnlineState.room] current: the event stream, or slow polling while the stream can't be opened. */
    private suspend fun mirror(code: String) {
        var failures = 0
        while (currentCoroutineContext().isActive) {
            try {
                client.listen(code).collect { room ->
                    failures = 0
                    show(code, room)
                }
                // The stream ended normally (server closed it): reopen.
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is RtdbException && e.denied) return gone()
                if (e is RtdbException && e.expiredToken) auth.invalidate()
                failures++
                _state.update { it.copy(connection = Connection.OFFLINE) }
                if (failures >= 3) {
                    // The stream won't open (proxy, flaky network): poll slowly for a while, then try streaming again.
                    repeat(12) {
                        try {
                            show(code, client.get(code))
                        } catch (p: RtdbException) {
                            if (p.denied) return gone()
                        } catch (_: IOException) {
                            _state.update { s -> s.copy(connection = Connection.OFFLINE) }
                        }
                        delay(5_000)
                    }
                    failures = 0
                } else delay(1_000L * failures)
            }
        }
    }

    private fun show(code: String, room: Room?) {
        if (room == null || auth.uid !in room.players) return gone()
        if (!room.expiresAt.isAfter(clock.now())) {
            scope.launch { runCatching { client.deleteExpired(code) } }
            return gone()
        }
        _state.update { it.copy(room = room, me = auth.uid, connection = Connection.LIVE) }
    }

    private fun gone() {
        prefs.code = null
        _state.update { it.copy(connection = Connection.GONE) }
        session?.cancel()
    }

    private suspend fun heartbeats(code: String) {
        while (currentCoroutineContext().isActive) {
            runCatching { timed { client.heartbeat(code, profile()) } }
            delay(RoomMachine.HEARTBEAT.toMillis())
        }
    }

    /** Once a second, from the mirrored room (no network unless there is something to do). */
    private suspend fun duties(code: String) {
        while (currentCoroutineContext().isActive) {
            delay(1_000)
            val room = _state.value.room?.takeIf { it.code == code } ?: continue
            val me = auth.uid ?: continue
            val now = clock.now()
            if (room.hostUid != me && RoomMachine.successor(room, now) == me && java.time.Duration.between(lastTakeOver, now).seconds >= 5) {
                lastTakeOver = now
                runCatching { client.takeOver(code) }
            }
            if (room.hostUid == me && RoomMachine.autoStep(room, now) != null) runCatching {
                scored(code) { fresh ->
                    when (RoomMachine.autoStep(fresh.copy(round = fresh.round.copy(closed = false)), clock.now())) {
                        RoomMachine.Step.CLOSE_WRITE -> closeWritePatch(fresh)
                        RoomMachine.Step.REVEAL -> RoomMachine.reveal(fresh, if (fresh.game == OnlineGame.TRUTH_OR_DARE) "skip" else "")
                        null -> null
                    }
                }
            }
        }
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
        } catch (e: RtdbException) {
            // A vote/answer after the deadline or after the host closed the round.
            throw if (e.denied) JoinError(OnlineError.TOO_LATE) else e
        }
    }

    private fun classify(e: Exception) = when (e) {
        is JoinError -> e.error
        is RtdbException -> OnlineError.FAILED
        is IOException -> OnlineError.NETWORK
        else -> OnlineError.FAILED
    }

    companion object {
        /** Link inside the share text and QR code; the app opens it (see the intent filter in the manifest). */
        fun joinLink(code: String) = "chaosparty://join/$code"
    }
}
