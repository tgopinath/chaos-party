@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.chaosparty.app.features.online

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.chaosparty.app.R
import com.chaosparty.app.core.design.*
import com.chaosparty.app.domain.engine.games.BluffRules
import com.chaosparty.app.domain.engine.games.FakeCheck
import com.chaosparty.app.domain.model.AgeTier
import com.chaosparty.app.domain.model.AvatarColors
import com.chaosparty.app.domain.model.PartyType
import com.chaosparty.app.online.Connection
import com.chaosparty.app.online.OnlineError
import com.chaosparty.app.online.OnlineRooms
import com.chaosparty.app.online.room.*
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant

@Composable
fun OnlineRoomScreen(nav: NavHostController, code: String, vm: OnlineViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val settings by vm.defaultTier.collectAsStateWithLifecycle(initialValue = null)
    LaunchedEffect(code) { if (state.code != code) vm.resume(code) }
    var now by remember { mutableStateOf(vm.now()) }
    LaunchedEffect(Unit) { while (true) { now = vm.now(); delay(250) } }
    OnlineRoomContent(
        room = state.room?.takeIf { it.code == code }, me = state.me.orEmpty(), now = now, connection = state.connection, error = state.error,
        prompt = vm::prompt, defaultTier = settings?.ageTier ?: AgeTier.DEFAULT, actions = vm,
        onDismissError = vm::clearError,
        onLeave = { vm.leave(); nav.popBackStack() },
    )
}

private fun avatarColor(p: RoomPlayer) = Color(AvatarColors.all[p.avatar % AvatarColors.all.size])

@Composable
private fun Avatar(p: RoomPlayer?, size: androidx.compose.ui.unit.Dp = 40.dp, dim: Boolean = false) {
    if (p == null) return
    AvatarBubble(p.emoji, avatarColor(p).copy(alpha = if (dim) 0.35f else 1f), size)
}

@Composable
fun OnlineRoomContent(
    room: Room?, me: String, now: Instant, connection: Connection, error: OnlineError?,
    prompt: (OnlineGame, String) -> LocalPrompt?, defaultTier: AgeTier, actions: RoomActions,
    onDismissError: () -> Unit = {}, onLeave: () -> Unit,
) {
    var confirmLeave by remember { mutableStateOf(false) }
    ChaosBackground {
        Column(Modifier.fillMaxSize()) {
            ChaosTopBar(room?.let { stringResource(it.game.gameId.titleRes()) } ?: stringResource(R.string.online_title), onBack = null) {
                IconButton(onClick = { confirmLeave = true }) {
                    Icon(Icons.AutoMirrored.Rounded.ExitToApp, stringResource(R.string.online_leave), tint = Chaos.colors.text)
                }
            }
            if (connection == Connection.OFFLINE || connection == Connection.CONNECTING) Banner(stringResource(R.string.online_reconnecting), Palette.Orange)
            if (error != null) Banner(onlineErrorText(error), Palette.Red, onClick = onDismissError)
            Box(Modifier.weight(1f)) {
                when {
                    connection == Connection.GONE -> Closed(onLeave)
                    room == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Palette.Pink) }
                    else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        when (room.round.phase) {
                            Phase.LOBBY -> Lobby(room, me, now, defaultTier, actions)
                            Phase.WRITE, Phase.VOTE -> RoundPlay(room, me, now, prompt, actions)
                            Phase.REVEAL -> Reveal(room, me, prompt, actions)
                            Phase.FINAL -> Final(room, me, actions, onLeave)
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
                if (room != null) FloatingReactions(room, now, Modifier.align(Alignment.TopEnd))
            }
            if (room != null && connection != Connection.GONE) ReactionBar(actions)
        }
    }
    if (confirmLeave) AlertDialog(
        onDismissRequest = { confirmLeave = false },
        text = { Text(stringResource(R.string.online_leave_confirm)) },
        confirmButton = { TextButton(onClick = { confirmLeave = false; onLeave() }) { Text(stringResource(R.string.online_leave)) } },
        dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.cancel)) } },
        containerColor = Chaos.colors.surface,
    )
}

@Composable
private fun Banner(text: String, color: Color, onClick: (() -> Unit)? = null) {
    Text(text, color = Color.White, style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.fillMaxWidth().background(color.copy(alpha = 0.85f))
            .then(if (onClick != null) Modifier.pressable(onClick = onClick) else Modifier).padding(horizontal = 16.dp, vertical = 8.dp))
}

@Composable
private fun Closed(onLeave: () -> Unit) {
    EmptyState("🚪", stringResource(R.string.online_room_closed), "", Modifier.fillMaxSize()) {
        GradientButton(stringResource(R.string.online_leave), onClick = onLeave)
    }
}

// ---------- lobby ----------

@Composable
private fun Lobby(room: Room, me: String, now: Instant, defaultTier: AgeTier, actions: RoomActions) {
    val c = Chaos.colors
    val isHost = room.hostUid == me
    CodeCard(room.code)
    ChaosCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.online_players, room.players.size, Room.MAX_PLAYERS), style = MaterialTheme.typography.titleMedium, color = c.text)
        Spacer(Modifier.height(8.dp))
        room.seated.forEach { p ->
            val present = RoomMachine.isActive(p, now)
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(p, 36.dp, dim = !present)
                Spacer(Modifier.width(10.dp))
                Text(p.name, style = MaterialTheme.typography.bodyLarge, color = if (present) c.text else c.textSecondary,
                    modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (p.uid == room.hostUid) Tag("👑 " + stringResource(R.string.online_host), Palette.Yellow)
                if (p.uid == me) Tag(stringResource(R.string.online_you), Palette.Cyan)
                if (isHost && p.uid != me) {
                    val label = stringResource(R.string.online_remove, p.name)
                    IconButton(onClick = { actions.kick(p.uid) }, Modifier.size(36.dp)) { Icon(Icons.Rounded.Close, label, tint = c.textSecondary) }
                }
            }
        }
    }
    if (isHost) HostSettings(room, defaultTier, actions)
    else Text(stringResource(R.string.online_waiting_host), style = MaterialTheme.typography.titleMedium, color = c.textSecondary,
        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp))
    Text("🌍 " + stringResource(R.string.online_own_language), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
}

@Composable
private fun Tag(text: String, color: Color) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1,
        modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.15f)).padding(horizontal = 8.dp, vertical = 3.dp))
}

@Composable
private fun CodeCard(code: String) {
    val context = LocalContext.current
    var qr by remember { mutableStateOf(false) }
    val link = OnlineRooms.joinLink(code)
    val shareText = stringResource(R.string.online_share_text, code, link)
    val shareTitle = stringResource(R.string.online_share)
    ChaosCard(Modifier.fillMaxWidth(), brush = androidx.compose.ui.graphics.Brush.linearGradient(listOf(Palette.Purple.copy(alpha = 0.45f), Palette.Pink.copy(alpha = 0.35f)))) {
        Text(stringResource(R.string.online_code_hint).uppercase(), style = MaterialTheme.typography.labelMedium, color = Palette.Yellow)
        Text(code, style = MaterialTheme.typography.displaySmall.copy(letterSpacing = 8.sp, fontWeight = FontWeight.Black), color = Color.White,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = code.toList().joinToString(" ") }, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GradientButton(shareTitle, icon = Icons.Rounded.Share, height = 48.dp, brush = Palette.sun, modifier = Modifier.fillMaxWidth(), onClick = {
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"; putExtra(Intent.EXTRA_TEXT, shareText)
                }, shareTitle))
            })
            GhostButton(stringResource(if (qr) R.string.online_hide_qr else R.string.online_show_qr), icon = Icons.Rounded.QrCode2, height = 48.dp,
                color = Color.White, modifier = Modifier.fillMaxWidth(), onClick = { qr = !qr })
        }
        if (qr) {
            Spacer(Modifier.height(12.dp))
            QrCode(link, Modifier.align(Alignment.CenterHorizontally).size(200.dp))
        }
    }
}

/** A QR code drawn from ZXing's bit matrix (dark modules on white, with the quiet zone). */
@Composable
fun QrCode(text: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) { QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 2)) }
    Canvas(modifier.clip(RoundedCornerShape(12.dp)).background(Color.White).semantics { contentDescription = text }) {
        val cell = size.minDimension / matrix.width
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) if (matrix[x, y]) {
            drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}

@Composable
private fun HostSettings(room: Room, defaultTier: AgeTier, actions: RoomActions) {
    val c = Chaos.colors
    var game by remember { mutableStateOf(room.game) }
    var rounds by remember { mutableIntStateOf(room.rounds.coerceIn(RoomMachine.MIN_ROUNDS, RoomMachine.MAX_ROUNDS)) }
    var tier by remember { mutableStateOf(if (room.used.isEmpty()) defaultTier else room.tier) }
    var type by remember { mutableStateOf(PartyType.FRIENDS) }
    ChaosCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.online_game), style = MaterialTheme.typography.titleMedium, color = c.text)
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OnlineGame.entries.forEach { g -> ChaosChip(stringResource(g.gameId.titleRes()), selected = g == game, emoji = g.emoji, onClick = { game = g }) }
        }
        Spacer(Modifier.height(12.dp))
        StepperRow(stringResource(R.string.online_rounds), rounds, RoomMachine.MIN_ROUNDS..RoomMachine.MAX_ROUNDS, { rounds = it })
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.online_audience), style = MaterialTheme.typography.titleMedium, color = c.text)
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AgeTier.entries.forEach { t ->
                ChaosChip(stringResource(when (t) { AgeTier.KIDS -> R.string.tier_kids; AgeTier.TEENS -> R.string.tier_teens; AgeTier.ADULTS -> R.string.tier_adults }),
                    selected = t == tier, onClick = { tier = t })
            }
        }
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(PartyType.FRIENDS, PartyType.FAMILY, PartyType.COLLEGE, PartyType.OFFICE, PartyType.COUPLES).forEach { t ->
                ChaosChip(t.localLabel(), selected = t == type, emoji = t.emoji, onClick = { type = t })
            }
        }
    }
    val enough = room.players.size >= game.minPlayers
    GradientButton(stringResource(R.string.online_start), onClick = { actions.start(game, rounds, tier, type) }, enabled = enough,
        icon = Icons.Rounded.PlayArrow, modifier = Modifier.fillMaxWidth())
    if (!enough) Text(pluralStringResource(R.plurals.online_need_players, game.minPlayers, game.minPlayers), style = MaterialTheme.typography.bodySmall,
        color = Palette.Orange, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
}

// ---------- a round ----------

@Composable
private fun RoundHeader(room: Room, now: Instant, deadline: Instant? = room.round.deadline) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.online_round_of, room.roundInGame, room.rounds), style = MaterialTheme.typography.labelLarge,
            color = Chaos.colors.textSecondary, modifier = Modifier.weight(1f))
        if (deadline != null) {
            val left = Duration.between(now, deadline).seconds.coerceAtLeast(0)
            StatPill(stringResource(R.string.seconds_short, left.toInt()), emoji = "⏱")
        }
    }
}

@Composable
private fun PromptCard(text: String, sub: String? = null) {
    ChaosCard(Modifier.fillMaxWidth(), brush = androidx.compose.ui.graphics.Brush.linearGradient(listOf(Palette.Purple.copy(alpha = 0.35f), Palette.Cyan.copy(alpha = 0.25f))),
        padding = PaddingValues(20.dp)) {
        Text(text, style = MaterialTheme.typography.headlineSmall, color = Chaos.colors.text)
        if (sub != null) { Spacer(Modifier.height(6.dp)); Text(sub, style = MaterialTheme.typography.bodyMedium, color = Chaos.colors.textSecondary) }
    }
}

/** The prompt for this room's tier only: a prompt above the room's audience is never shown, even if a host sent one. */
private fun safePrompt(room: Room, id: String, prompt: (OnlineGame, String) -> LocalPrompt?): LocalPrompt? =
    prompt(room.game, id)?.takeIf { room.tier.allows(it.rating) }

@Composable
private fun RoundPlay(room: Room, me: String, now: Instant, prompt: (OnlineGame, String) -> LocalPrompt?, actions: RoomActions) {
    val isHost = room.hostUid == me
    val r = room.round
    if (room.game == OnlineGame.TRUTH_OR_DARE) return TruthOrDarePlay(room, me, now, prompt, actions)
    RoundHeader(room, now)
    val p = safePrompt(room, r.prompt, prompt)
    when (room.game) {
        OnlineGame.WOULD_YOU_RATHER -> {
            val mine = room.vote(me)?.value
            val can = RoomMachine.canVote(room, me, now)
            listOf("a" to p?.text.orEmpty(), "b" to p?.alt.orEmpty()).forEach { (k, t) ->
                ChoiceCard(t, selected = mine == k, enabled = can, color = if (k == "a") Palette.Pink else Palette.Cyan) { actions.vote(k) }
            }
        }
        OnlineGame.MOST_LIKELY -> {
            PromptCard(p?.text.orEmpty())
            val mine = room.vote(me)?.value
            val can = RoomMachine.canVote(room, me, now)
            room.seated.forEach { pl -> PlayerChoice(pl, selected = mine == pl.uid, enabled = can, you = pl.uid == me) { actions.vote(pl.uid) } }
        }
        OnlineGame.BLUFF_TRIVIA -> if (r.phase == Phase.WRITE) BluffWrite(room, me, now, p, actions) else BluffVote(room, me, now, p, actions)
        OnlineGame.TRUTH_OR_DARE -> Unit
    }
    Status(room, me, now, submitted = if (r.phase == Phase.WRITE) room.answer(me) != null else room.vote(me) != null)
    if (isHost) GhostButton(stringResource(R.string.online_reveal_now), icon = Icons.Rounded.Visibility, modifier = Modifier.fillMaxWidth(),
        onClick = { if (r.phase == Phase.WRITE) actions.closeWriting() else actions.reveal() })
}

@Composable
private fun Status(room: Room, me: String, now: Instant, submitted: Boolean) {
    val waiting = RoomMachine.waitingFor(room, now).size
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (submitted) Text("✅ " + stringResource(R.string.online_locked_in), style = MaterialTheme.typography.titleMedium, color = Palette.Green)
        if (waiting > 0) Text(pluralStringResource(R.plurals.online_waiting_for, waiting, waiting), style = MaterialTheme.typography.bodyMedium,
            color = Chaos.colors.textSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy((-8).dp), modifier = Modifier.padding(top = 6.dp)) {
            RoomMachine.active(room, now).forEach { pl ->
                val done = if (room.round.phase == Phase.WRITE) room.answer(pl.uid) != null else room.vote(pl.uid) != null
                Avatar(pl, 30.dp, dim = !done)
            }
        }
    }
}

@Composable
private fun ChoiceCard(text: String, selected: Boolean, enabled: Boolean, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = 96.dp).clip(RoundedCornerShape(24.dp))
            .background(color.copy(alpha = if (selected) 0.55f else 0.18f))
            .then(if (selected) Modifier.border(3.dp, Color.White, RoundedCornerShape(24.dp)) else Modifier)
            .pressable(enabled = enabled, onClick = onClick).padding(20.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text, textAlign = TextAlign.Center) }
}

@Composable
private fun PlayerChoice(p: RoomPlayer, selected: Boolean, enabled: Boolean, you: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(if (selected) Palette.Pink.copy(alpha = 0.45f) else Chaos.colors.surface)
            .pressable(enabled = enabled, onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(p, 40.dp)
        Spacer(Modifier.width(12.dp))
        Text(p.name, style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (you) Tag(stringResource(R.string.online_you), Palette.Cyan)
        if (selected) Icon(Icons.Rounded.CheckCircle, null, tint = Color.White, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun BluffWrite(room: Room, me: String, now: Instant, p: LocalPrompt?, actions: RoomActions) {
    PromptCard(p?.text.orEmpty())
    if (!RoomMachine.canAnswer(room, me, now)) return
    var text by remember(room.round.n) { mutableStateOf("") }
    val check = BluffRules.checkFake(text, p?.accepted.orEmpty())
    Text(stringResource(R.string.online_write_fake), style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
    OutlinedTextField(text, { text = it.take(BluffRules.MAX_FAKE_LENGTH) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        isError = check == FakeCheck.MATCHES_TRUTH || check == FakeCheck.BLOCKED,
        supportingText = when (check) {
            FakeCheck.MATCHES_TRUTH -> { { Text(stringResource(R.string.online_fake_is_truth)) } }
            FakeCheck.BLOCKED -> { { Text(stringResource(R.string.online_fake_blocked)) } }
            else -> null
        })
    GradientButton(stringResource(R.string.online_submit), onClick = { actions.answer(text) }, enabled = check == FakeCheck.OK,
        icon = Icons.AutoMirrored.Rounded.Send, modifier = Modifier.fillMaxWidth())
}

/** The text of a Bluff Trivia option on this phone: the truth in my language, a fake as its first author wrote it. */
private fun optionText(room: Room, id: String, p: LocalPrompt?): String =
    if (id == RoomMachine.TRUTH) p?.alt.orEmpty() else room.round.options[id]?.firstOrNull()?.let { room.answer(it)?.value }.orEmpty()

@Composable
private fun BluffVote(room: Room, me: String, now: Instant, p: LocalPrompt?, actions: RoomActions) {
    PromptCard(p?.text.orEmpty(), stringResource(R.string.online_pick_truth))
    val mine = room.vote(me)?.value
    val can = RoomMachine.canVote(room, me, now)
    room.round.order.forEach { id ->
        val own = me in room.round.options[id].orEmpty()
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                .background(if (mine == id) Palette.Green.copy(alpha = 0.45f) else Chaos.colors.surface)
                .pressable(enabled = can && !own) { actions.vote(id) }.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(optionText(room, id, p), style = MaterialTheme.typography.titleMedium, color = if (own) Chaos.colors.textSecondary else Chaos.colors.text,
                modifier = Modifier.weight(1f))
            if (own) Tag(stringResource(R.string.online_your_answer), Palette.Yellow)
        }
    }
}

@Composable
private fun TruthOrDarePlay(room: Room, me: String, now: Instant, prompt: (OnlineGame, String) -> LocalPrompt?, actions: RoomActions) {
    val r = room.round
    val target = room.players[r.target]
    val choice = room.vote(r.target)
    val performDeadline = choice?.at?.plusSeconds(RoomMachine.PERFORM_SECONDS.toLong())
    RoundHeader(room, now, if (choice == null) r.deadline else performDeadline)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Avatar(target, 72.dp)
        Spacer(Modifier.height(6.dp))
        Text(target?.name.orEmpty(), style = MaterialTheme.typography.headlineSmall, color = Chaos.colors.text)
    }
    when {
        choice == null && r.target == me -> {
            PromptCard(stringResource(R.string.online_truth_or_dare))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GradientButton(stringResource(R.string.online_truth), onClick = { actions.vote("truth") }, brush = Palette.ocean,
                    enabled = RoomMachine.canVote(room, me, now), modifier = Modifier.weight(1f))
                GradientButton(stringResource(R.string.online_dare), onClick = { actions.vote("dare") }, brush = Palette.sunset,
                    enabled = RoomMachine.canVote(room, me, now), modifier = Modifier.weight(1f))
            }
        }
        choice == null -> Text(stringResource(R.string.online_choosing, target?.name.orEmpty()), style = MaterialTheme.typography.titleMedium,
            color = Chaos.colors.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        else -> {
            val dare = choice.value == "dare"
            val p = safePrompt(room, if (dare) r.alt else r.prompt, prompt)
            Text((if (dare) "🔥 " else "💬 ") + stringResource(if (dare) R.string.online_dare else R.string.online_truth).uppercase(),
                style = MaterialTheme.typography.labelLarge, color = if (dare) Palette.Orange else Palette.Cyan)
            PromptCard(p?.text.orEmpty(), "🎙️ " + stringResource(R.string.online_answer_in_call))
        }
    }
    if (room.hostUid == me && choice != null) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        GradientButton(stringResource(R.string.online_done), onClick = { actions.reveal("done") }, icon = Icons.Rounded.Check, modifier = Modifier.weight(1f))
        GhostButton(stringResource(R.string.online_skip), onClick = { actions.reveal("skip") }, modifier = Modifier.weight(1f))
    }
}

// ---------- reveal and final ----------

@Composable
private fun Reveal(room: Room, me: String, prompt: (OnlineGame, String) -> LocalPrompt?, actions: RoomActions) {
    val c = Chaos.colors
    val r = room.round
    val votes = room.roundVotes
    Text(stringResource(R.string.online_round_of, room.roundInGame, room.rounds), style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
    val p = safePrompt(room, r.prompt, prompt)
    when (room.game) {
        OnlineGame.MOST_LIKELY -> {
            PromptCard(p?.text.orEmpty())
            val counts = RoomMachine.tally(votes.values.map { it.value })
            val top = counts.values.maxOrNull() ?: 0
            room.seated.sortedByDescending { counts[it.uid] ?: 0 }.forEach { pl ->
                val n = counts[pl.uid] ?: 0
                ResultRow(pl.emoji, avatarColor(pl), pl.name, pluralStringResource(R.plurals.online_votes, n, n), n, votes.size, n == top && n > 0,
                    voters = votes.filterValues { it.value == pl.uid }.keys.mapNotNull { room.players[it] })
            }
        }
        OnlineGame.WOULD_YOU_RATHER -> {
            val a = votes.values.count { it.value == "a" }
            val b = votes.values.count { it.value == "b" }
            listOf(Triple("a", p?.text.orEmpty(), a), Triple("b", p?.alt.orEmpty(), b)).forEach { (k, t, n) ->
                ResultRow(if (k == "a") "🅰️" else "🅱️", if (k == "a") Palette.Pink else Palette.Cyan, t,
                    if (votes.isEmpty()) "0%" else "${n * 100 / votes.size}%", n, votes.size, n > (a + b - n),
                    voters = votes.filterValues { it.value == k }.keys.mapNotNull { room.players[it] })
            }
        }
        OnlineGame.BLUFF_TRIVIA -> {
            PromptCard(p?.text.orEmpty())
            r.order.sortedBy { if (it == RoomMachine.TRUTH) 0 else 1 }.forEach { id ->
                val n = votes.values.count { it.value == id }
                val authors = r.options[id].orEmpty().mapNotNull { room.players[it]?.name }
                val label = if (id == RoomMachine.TRUTH) "✅ " + stringResource(R.string.online_the_truth) else "🎭 " + authors.joinToString()
                ResultRow(if (id == RoomMachine.TRUTH) "✅" else "🎭", if (id == RoomMachine.TRUTH) Palette.Green else Palette.Orange,
                    optionText(room, id, p), "$label · " + pluralStringResource(R.plurals.online_votes, n, n), n, votes.size, id == RoomMachine.TRUTH,
                    voters = votes.filterValues { it.value == id }.keys.mapNotNull { room.players[it] })
            }
        }
        OnlineGame.TRUTH_OR_DARE -> {
            val target = room.players[r.target]
            val name = target?.name.orEmpty()
            val dare = room.vote(r.target)?.value == "dare"
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(target, 72.dp)
                Spacer(Modifier.height(8.dp))
                Text(if (r.result == "done") stringResource(R.string.online_tod_done, name, if (dare) 2 else 1)
                    else stringResource(R.string.online_tod_skipped, name),
                    style = MaterialTheme.typography.headlineSmall, color = c.text, textAlign = TextAlign.Center)
            }
        }
    }
    Scores(room, me, showDelta = true)
    if (room.hostUid == me) GradientButton(stringResource(if (room.roundInGame >= room.rounds) R.string.online_final_scores else R.string.online_next_round),
        onClick = actions::next, icon = Icons.AutoMirrored.Rounded.ArrowForward, modifier = Modifier.fillMaxWidth())
    else Text(stringResource(R.string.online_waiting_reveal), color = c.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun ResultRow(emoji: String, color: Color, title: String, detail: String, n: Int, total: Int, highlight: Boolean, voters: List<RoomPlayer>) {
    val c = Chaos.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (highlight) color.copy(alpha = 0.3f) else c.surface)
            .then(if (highlight) Modifier.border(2.dp, color, RoundedCornerShape(18.dp)) else Modifier).padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AvatarBubble(emoji, color, 36.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = c.text)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(c.surfaceHigh)) {
            Box(Modifier.fillMaxWidth(if (total == 0) 0f else n / total.toFloat()).fillMaxHeight().clip(CircleShape).background(color))
        }
        if (voters.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy((-6).dp), modifier = Modifier.padding(top = 8.dp)) {
            voters.forEach { Avatar(it, 26.dp) }
        }
    }
}

@Composable
private fun Scores(room: Room, me: String, showDelta: Boolean) {
    val c = Chaos.colors
    ChaosCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.online_scores), style = MaterialTheme.typography.titleMedium, color = c.text)
        Spacer(Modifier.height(6.dp))
        RoomMachine.standings(room).forEachIndexed { i, (pl, score) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", style = MaterialTheme.typography.titleMedium, color = rankColor(i + 1) ?: c.textSecondary, modifier = Modifier.width(26.dp))
                Avatar(pl, 32.dp)
                Spacer(Modifier.width(10.dp))
                Text(pl.name + if (pl.uid == me) " ★" else "", style = MaterialTheme.typography.bodyLarge, color = c.text, modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                val d = room.last[pl.uid] ?: 0
                if (showDelta && d != 0) Text("+$d", style = MaterialTheme.typography.labelLarge, color = Palette.Green, modifier = Modifier.padding(end = 10.dp))
                Text("$score", style = MaterialTheme.typography.titleMedium, color = c.text)
            }
        }
    }
}

@Composable
private fun Final(room: Room, me: String, actions: RoomActions, onLeave: () -> Unit) {
    val top = RoomMachine.standings(room).firstOrNull()
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("🏆", fontSize = 64.sp)
        if (top != null) {
            Avatar(top.first, 72.dp)
            Spacer(Modifier.height(6.dp))
            GradientText(stringResource(R.string.online_winner, top.first.name), MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        }
    }
    Scores(room, me, showDelta = false)
    if (room.hostUid == me) GradientButton(stringResource(R.string.online_back_to_lobby), onClick = actions::toLobby, icon = Icons.Rounded.Replay,
        modifier = Modifier.fillMaxWidth())
    GhostButton(stringResource(R.string.online_leave), onClick = onLeave, icon = Icons.AutoMirrored.Rounded.ExitToApp, modifier = Modifier.fillMaxWidth())
}

// ---------- reactions ----------

@Composable
private fun ReactionBar(actions: RoomActions) {
    val label = stringResource(R.string.online_reactions)
    Row(
        Modifier.fillMaxWidth().background(Chaos.colors.surface).navigationBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp)
            .semantics { contentDescription = label },
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        Reactions.all.forEachIndexed { i, e ->
            Box(Modifier.size(40.dp).clip(CircleShape).pressable { actions.react(i) }, contentAlignment = Alignment.Center) { Text(e, fontSize = 22.sp) }
        }
    }
}

/** Reactions from the last 3 seconds, with who sent them. */
@Composable
private fun FloatingReactions(room: Room, now: Instant, modifier: Modifier) {
    val recent = room.reactions.filter { (_, r) -> Duration.between(r.at, now).let { !it.isNegative && it.seconds < 3 } }
    Column(modifier.padding(8.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        room.seated.forEach { pl ->
            val r = recent[pl.uid]
            AnimatedVisibility(r != null, enter = fadeIn(), exit = fadeOut()) {
                Row(Modifier.clip(RoundedCornerShape(50)).background(Chaos.colors.surfaceHigh.copy(alpha = 0.95f)).padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(pl.emoji, fontSize = 18.sp)
                    Text(Reactions.all.getOrElse(r?.emoji ?: 0) { "" }, fontSize = 26.sp)
                }
            }
        }
    }
}
