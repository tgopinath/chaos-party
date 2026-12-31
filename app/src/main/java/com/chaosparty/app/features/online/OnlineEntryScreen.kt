package com.chaosparty.app.features.online

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.chaosparty.app.R
import com.chaosparty.app.core.design.*
import com.chaosparty.app.domain.model.AvatarColors
import com.chaosparty.app.domain.model.Avatars
import com.chaosparty.app.navigation.OnlineRoomRoute
import com.chaosparty.app.online.OnlineError
import com.chaosparty.app.online.room.Nickname
import com.chaosparty.app.online.room.Room

@Composable
fun OnlineEntryScreen(nav: NavHostController, code: String?, vm: OnlineViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf(vm.savedName) }
    var avatar by rememberSaveable { mutableIntStateOf(vm.savedAvatar) }
    var roomCode by rememberSaveable { mutableStateOf(code?.let(Room::normalizeCode).orEmpty()) }
    var showNameError by remember { mutableStateOf(false) }
    val go: (String) -> Unit = { c -> nav.navigate(OnlineRoomRoute(c)) }
    OnlineEntryContent(
        name = name, avatar = avatar, code = roomCode, savedRoom = vm.savedRoom,
        nameError = if (showNameError) Nickname.check(name) else null, busy = state.busy, error = state.error,
        onName = { name = it.take(Nickname.MAX + 4); showNameError = false }, onAvatar = { avatar = it },
        onCode = { roomCode = Room.normalizeCode(it) },
        onCreate = { showNameError = !vm.enter(name, avatar, null, go) },
        onJoin = { showNameError = !vm.enter(name, avatar, roomCode, go) },
        onRejoin = { c -> vm.resume(c); go(c) },
        onBack = { nav.popBackStack() },
    )
}

@Composable
fun nicknameProblemText(p: Nickname.Problem): String = stringResource(when (p) {
    Nickname.Problem.TOO_SHORT -> R.string.online_name_short
    Nickname.Problem.TOO_LONG -> R.string.online_name_long
    Nickname.Problem.BAD_CHARACTERS -> R.string.online_name_chars
    Nickname.Problem.BLOCKED -> R.string.online_name_blocked
})

@Composable
fun onlineErrorText(e: OnlineError): String = stringResource(when (e) {
    OnlineError.NETWORK -> R.string.online_err_network
    OnlineError.NOT_FOUND -> R.string.online_err_not_found
    OnlineError.CANT_JOIN -> R.string.online_err_cant_join
    OnlineError.TOO_LATE -> R.string.online_err_too_late
    OnlineError.FAILED -> R.string.online_err_failed
})

@Composable
fun OnlineEntryContent(
    name: String, avatar: Int, code: String, savedRoom: String?, nameError: Nickname.Problem?, busy: Boolean, error: OnlineError?,
    onName: (String) -> Unit, onAvatar: (Int) -> Unit, onCode: (String) -> Unit,
    onCreate: () -> Unit, onJoin: () -> Unit, onRejoin: (String) -> Unit, onBack: () -> Unit,
) {
    val c = Chaos.colors
    ChaosBackground {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding()) {
            ChaosTopBar(stringResource(R.string.online_title), onBack = onBack)
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(stringResource(R.string.online_home_body), style = MaterialTheme.typography.bodyLarge, color = c.textSecondary)
                if (savedRoom != null) GradientButton(stringResource(R.string.online_rejoin, savedRoom), onClick = { onRejoin(savedRoom) },
                    brush = Palette.sun, icon = Icons.Rounded.Replay, modifier = Modifier.fillMaxWidth())
                ChaosCard(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.online_nickname), style = MaterialTheme.typography.labelLarge, color = c.text)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = name, onValueChange = onName, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        isError = nameError != null,
                        supportingText = nameError?.let { p -> { Text(nicknameProblemText(p)) } },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.online_avatar), style = MaterialTheme.typography.labelLarge, color = c.text)
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(Avatars.all) { i, e ->
                            val selected = i == avatar
                            Box(
                                Modifier.size(48.dp).clip(CircleShape)
                                    .background(Color(AvatarColors.all[i % AvatarColors.all.size]).copy(alpha = if (selected) 0.9f else 0.25f))
                                    .then(if (selected) Modifier.border(3.dp, Color.White, CircleShape) else Modifier)
                                    .pressable { onAvatar(i) }.semantics { contentDescription = e },
                                contentAlignment = Alignment.Center,
                            ) { Text(e, fontSize = 24.sp) }
                        }
                    }
                }
                GradientButton(stringResource(R.string.online_create), onClick = onCreate, enabled = !busy, icon = Icons.Rounded.Add,
                    modifier = Modifier.fillMaxWidth())
                ChaosCard(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.online_have_code), style = MaterialTheme.typography.titleMedium, color = c.text)
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = code, onValueChange = onCode, singleLine = true, modifier = Modifier.weight(1f),
                            placeholder = { Text(stringResource(R.string.online_code_hint)) },
                            textStyle = MaterialTheme.typography.titleLarge.copy(letterSpacing = 4.sp, textAlign = TextAlign.Center),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        )
                        GradientButton(stringResource(R.string.online_join), onClick = onJoin, enabled = !busy && Room.isCode(code),
                            icon = Icons.AutoMirrored.Rounded.Login, brush = Palette.ocean, height = 52.dp)
                    }
                }
                if (error != null) Text(onlineErrorText(error), color = Palette.Red, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Palette.Red.copy(alpha = 0.12f)).padding(12.dp))
                Text(stringResource(R.string.online_local_only), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
