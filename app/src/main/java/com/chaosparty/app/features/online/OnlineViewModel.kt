package com.chaosparty.app.features.online

import androidx.lifecycle.ViewModel
import com.chaosparty.app.core.locale.LocaleStore
import com.chaosparty.app.data.prefs.SettingsRepository
import com.chaosparty.app.domain.model.AgeTier
import com.chaosparty.app.domain.model.PartyType
import com.chaosparty.app.online.OnlineRooms
import com.chaosparty.app.online.OnlineState
import com.chaosparty.app.online.room.LocalPrompt
import com.chaosparty.app.online.room.Nickname
import com.chaosparty.app.online.room.OnlineGame
import com.chaosparty.app.online.room.OnlinePrompts
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant
import javax.inject.Inject

/** Everything a room screen can ask for. The host-only ones are refused by the rules for anyone else. */
interface RoomActions {
    fun vote(choice: String) {}
    fun answer(text: String) {}
    fun react(emoji: Int) {}
    fun start(game: OnlineGame, rounds: Int, tier: AgeTier, type: PartyType) {}
    fun closeWriting() {}
    fun reveal(result: String = "") {}
    fun next() {}
    fun toLobby() {}
    fun kick(uid: String) {}
    fun leave() {}
}

@HiltViewModel
class OnlineViewModel @Inject constructor(
    private val rooms: OnlineRooms,
    private val locale: LocaleStore,
    settings: SettingsRepository,
) : ViewModel(), RoomActions {
    val state: StateFlow<OnlineState> = rooms.state
    val defaultTier = settings.settings

    val savedName get() = rooms.prefs.name
    val savedAvatar get() = rooms.prefs.avatar
    val savedRoom get() = rooms.prefs.code
    fun language() = locale.contentLanguage()

    fun now(): Instant = rooms.clock.now()
    fun prompt(game: OnlineGame, id: String): LocalPrompt? = rooms.prompts.get(game, id, language())
    val prompts: OnlinePrompts get() = rooms.prompts

    fun clearError() = rooms.clearError()

    /** Saves the profile and creates or joins; [code] null = create. */
    fun enter(name: String, avatar: Int, code: String?, onRoom: (String) -> Unit): Boolean {
        if (Nickname.check(name) != null) return false
        rooms.saveProfile(name, avatar)
        if (code == null) rooms.create(onRoom) else rooms.join(code, onRoom)
        return true
    }

    fun resume(code: String) = rooms.resume(code)

    override fun vote(choice: String) { rooms.vote(choice) }
    override fun answer(text: String) { rooms.answer(text) }
    override fun react(emoji: Int) { rooms.react(emoji) }
    override fun start(game: OnlineGame, rounds: Int, tier: AgeTier, type: PartyType) {
        rooms.start(game, rounds, tier, OnlinePrompts.packsFor(type).sorted())
    }
    override fun closeWriting() { rooms.closeWriting() }
    override fun reveal(result: String) { rooms.reveal(result) }
    override fun next() { rooms.next() }
    override fun toLobby() { rooms.toLobby() }
    override fun kick(uid: String) { rooms.kick(uid) }
    override fun leave() = rooms.leave()
}
