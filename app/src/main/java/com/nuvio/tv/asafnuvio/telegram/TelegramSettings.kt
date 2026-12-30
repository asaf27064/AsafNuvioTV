package com.nuvio.tv.asafnuvio.telegram

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.ui.components.PageDialog
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.qr.QrCodeGenerator
import com.nuvio.tv.ui.screens.settings.SettingsActionRow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.nuvio.tv.data.mediaserver.ServerRepository
import com.nuvio.tv.data.mediaserver.ServerSignIn
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@EntryPoint
@InstallIn(SingletonComponent::class)
interface TelegramServersEntryPoint {
    fun servers(): ServerRepository
}

/** AsafNuvio TV: the Telegram row on the Integrations screen, and its sign-in window. */
@Composable
fun TelegramHubEntry(onOpenRoute: (String) -> Unit = {}) {
    val context = LocalContext.current
    val auth by TdClient.auth.collectAsState()
    var open by remember { mutableStateOf(false) }
    val subtitle = when (val a = auth) {
        is TgAuth.Ready -> stringResource(R.string.asafnuvio_tg_connected_as, a.name.ifBlank { "Telegram" })
        TgAuth.Unavailable -> stringResource(R.string.asafnuvio_tg_unavailable)
        else -> stringResource(R.string.asafnuvio_tg_subtitle)
    }
    SettingsActionRow(
        title = stringResource(R.string.asafnuvio_tg_title),
        subtitle = subtitle,
        leadingIcon = Icons.AutoMirrored.Filled.Send,
        enabled = auth != TgAuth.Unavailable,
        onClick = {
            TdClient.start(context)
            open = true
        }
    )
    if (open) TelegramDialog(onDismiss = { open = false }, onOpenRoute = { route -> open = false; onOpenRoute(route) })
}

/** Telegram's refusal in words; [message] is TDLib's (a code such as PASSWORD_HASH_INVALID), null when none came. */
internal fun tgErrorText(context: android.content.Context, message: String?): String {
    val m = message.orEmpty()
    val wait = Regex("""retry after (\d+)|FLOOD_WAIT_(\d+)""", RegexOption.IGNORE_CASE).find(m)
        ?.groupValues?.drop(1)?.firstNotNullOfOrNull { it.toLongOrNull() }
    return when {
        m.isBlank() -> context.getString(R.string.asafnuvio_tg_slow)
        "PASSWORD_HASH_INVALID" in m -> context.getString(R.string.asafnuvio_tg_err_password)
        wait != null -> context.getString(R.string.asafnuvio_tg_err_wait, ((wait + 59) / 60).toInt())
        "PHONE_NUMBER_INVALID" in m -> context.getString(R.string.asafnuvio_tg_err_phone)
        "PHONE_NUMBER_BANNED" in m -> context.getString(R.string.asafnuvio_tg_err_banned)
        "PHONE_CODE_INVALID" in m || "PHONE_CODE_EMPTY" in m -> context.getString(R.string.asafnuvio_tg_err_code)
        "PHONE_CODE_EXPIRED" in m -> context.getString(R.string.asafnuvio_tg_err_code_expired)
        m == TdClient.STEP_NEEDS_TELEGRAM -> context.getString(R.string.asafnuvio_tg_err_step)
        else -> context.getString(R.string.asafnuvio_tg_err_other, m)
    }
}

@Composable
private fun TelegramDialog(onDismiss: () -> Unit, onOpenRoute: (String) -> Unit = {}, firstRun: Boolean = false) {
    val auth by TdClient.auth.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    var live by remember { mutableStateOf(false) }
    // The phone number instead of the QR (a viewer, 2026-12-27: a box in someone else's home, its Telegram owner away).
    var byPhone by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val send: (String, suspend () -> Unit) -> Unit = { step, request ->
        if (!busy) {
            busy = true
            error = null
            scope.launch {
                try {
                    request()
                } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                    error = tgErrorText(context, null)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error = tgErrorText(context, failure.message)
                    if (failure is TdException) TgLive.report("signin_error", mapOf("step" to step, "error" to "${failure.code} ${failure.message}"))
                } finally {
                    busy = false
                }
            }
        }
    }

    // Signed out: ask for a QR link straight away, so the code is on screen when the window opens.
    // Closed (after "disconnect", or a new attempt): start again, so the window never waits for nothing.
    LaunchedEffect(auth, byPhone) {
        if (auth == TgAuth.NeedLogin && !byPhone) TdClient.startQrLogin()
        if (auth == TgAuth.Idle) TdClient.start(context)
    }
    // Waiting for Telegram for long (no internet, a filter or a VPN that blocks it): say so and offer another try.
    val waiting = auth == TgAuth.Starting || (auth == TgAuth.NeedLogin && !byPhone) || auth == TgAuth.Idle
    var attempt by remember { mutableStateOf(0) }
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(waiting, attempt) {
        slow = false
        if (!waiting) return@LaunchedEffect
        kotlinx.coroutines.delay(15_000)
        slow = true
        TgLive.report("signin_slow", mapOf("connection" to TdClient.connection, "at" to if (TdClient.auth.value == TgAuth.NeedLogin) "qr" else "start"))
    }

    // Text to read from the sofa: the box's own size, not the scaled down page's.
    PageDialog(onDismissRequest = onDismiss, followsScale = false) {
        Column(
            modifier = Modifier
                .padding(vertical = 12.dp)
                .background(Color(0xFF14171F), RoundedCornerShape(16.dp))
                .padding(horizontal = 28.dp, vertical = 24.dp)
                .width(520.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(stringResource(if (firstRun && auth !is TgAuth.Ready) R.string.asafnuvio_tg_first_title else R.string.asafnuvio_tg_title), fontSize = 22.sp, color = Color.White)
            if (firstRun && !byPhone && auth !is TgAuth.Password && auth !is TgAuth.Ready) {
                Text(stringResource(R.string.asafnuvio_tg_first_subtitle), color = Color(0xFFB8C0CC), fontSize = 15.sp)
            }
            when (val a = auth) {
                is TgAuth.Qr -> {
                    val bitmap: Bitmap? = remember(a.link) { runCatching { QrCodeGenerator.generate(a.link, 420, margin = 1) }.getOrNull() }
                    Text(stringResource(R.string.asafnuvio_tg_scan), color = Color.White)
                    bitmap?.let {
                        // The code takes the height that is left, so the buttons under it are never cut off (the first-time
                        // window has more text, and the box's text size can be large).
                        Box(Modifier.weight(1f, fill = false).heightIn(max = 276.dp).aspectRatio(1f).background(Color.White, RoundedCornerShape(8.dp)).padding(8.dp)) {
                            Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize())
                        }
                    }
                    Text(stringResource(R.string.asafnuvio_tg_scan_how), color = Color(0xFFB8C0CC), fontSize = 14.sp)
                    // After a QR Telegram takes a number only in a new sign-in, so this one is dropped first.
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { byPhone = true; error = null; TdClient.restartSignIn() }) { Text(stringResource(R.string.asafnuvio_tg_use_phone)) }
                        if (firstRun) Button(onClick = onDismiss) { Text(stringResource(R.string.asafnuvio_tg_later)) }
                    }
                }
                is TgAuth.Code -> TgField(
                    title = stringResource(if (a.viaApp) R.string.asafnuvio_tg_code_in_app else R.string.asafnuvio_tg_code_by_sms, "\u2066+${a.phone.trimStart('+')}\u2069"),
                    note = stringResource(R.string.asafnuvio_tg_code_note),
                    keyboardType = KeyboardType.Number,
                    busy = busy,
                    ready = { v -> v.count { it.isDigit() } >= 4 },
                    submit = { v -> send("code") { TdClient.submitCode(v) } },
                    backLabel = stringResource(R.string.asafnuvio_tg_start_over),
                    onBack = { byPhone = false; error = null; TdClient.restartSignIn() }
                )
                is TgAuth.Password -> TgField(
                    title = stringResource(R.string.asafnuvio_tg_password),
                    note = a.hint.takeIf { it.isNotBlank() }?.let { stringResource(R.string.asafnuvio_tg_password_hint, it) },
                    keyboardType = KeyboardType.Password,
                    busy = busy,
                    ready = { v -> v.isNotEmpty() },
                    submit = { v -> send("password") { TdClient.submitPassword(v) } },
                    backLabel = stringResource(R.string.asafnuvio_tg_start_over),
                    onBack = { byPhone = false; error = null; TdClient.restartSignIn() }
                )
                is TgAuth.Ready -> if (picking) {
                    TelegramRowsPicker(onDone = { picking = false })
                } else if (live) {
                    TelegramLiveList(onPlay = onOpenRoute, onDone = { live = false })
                } else {
                    Text(stringResource(R.string.asafnuvio_tg_connected_as, a.name.ifBlank { "Telegram" }), color = Color.White)
                    Text(stringResource(R.string.asafnuvio_tg_ready_note), color = Color(0xFFB8C0CC), fontSize = 14.sp)
                    Button(onClick = { picking = true }) { Text(stringResource(R.string.asafnuvio_tg_rows)) }
                    Button(onClick = { live = true }) { Text(stringResource(R.string.asafnuvio_tg_live)) }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = onDismiss) { Text(stringResource(R.string.asafnuvio_tg_close)) }
                        Button(onClick = { TdClient.logOut() }) { Text(stringResource(R.string.asafnuvio_tg_disconnect)) }
                    }
                }
                is TgAuth.Error -> {
                    Text(tgErrorText(context, a.message), color = Color(0xFFFF8A8A))
                    // A step only Telegram's app can do is kept with the sign-in: a new try starts from the beginning.
                    Button(onClick = { if (a.message == TdClient.STEP_NEEDS_TELEGRAM) TdClient.restartSignIn() else TdClient.retry(context) }) {
                        Text(stringResource(R.string.asafnuvio_tg_retry))
                    }
                }
                TgAuth.NeedLogin -> if (!byPhone) TgConnecting(slow) { attempt++; TdClient.retry(context) } else TgField(
                    title = stringResource(R.string.asafnuvio_tg_phone),
                    note = stringResource(R.string.asafnuvio_tg_phone_note),
                    keyboardType = KeyboardType.Phone,
                    busy = busy,
                    hint = "050 123 4567",
                    action = stringResource(R.string.asafnuvio_tg_send_code),
                    ready = { v -> v.count { it.isDigit() } >= 7 },
                    submit = { v -> send("phone") { TdClient.submitPhone(v) } },
                    backLabel = stringResource(R.string.asafnuvio_tg_use_qr),
                    onBack = { error = null; byPhone = false }
                )
                TgAuth.Unavailable -> Text(stringResource(R.string.asafnuvio_tg_unavailable), color = Color.White)
                else -> TgConnecting(slow) { attempt++; TdClient.retry(context) }
            }
            error?.let { Text(it, color = Color(0xFFFF8A8A), fontSize = 14.sp) }
            if (firstRun && auth !is TgAuth.Ready && auth !is TgAuth.Qr) {
                Button(onClick = onDismiss) { Text(stringResource(R.string.asafnuvio_tg_later)) }
            }
        }
    }
}

@Composable
private fun TgConnecting(slow: Boolean, onRetry: () -> Unit) {
    Text(stringResource(R.string.asafnuvio_tg_starting), color = Color.White)
    if (slow) {
        Text(stringResource(R.string.asafnuvio_tg_slow), color = Color(0xFFB8C0CC), fontSize = 14.sp)
        Button(onClick = onRetry) { Text(stringResource(R.string.asafnuvio_tg_retry)) }
    }
}

/** One line to type (a number, a code, a password) with its button, and the way back. Numbers read left to right. */
@Composable
private fun TgField(
    title: String,
    note: String?,
    keyboardType: KeyboardType,
    busy: Boolean,
    ready: (String) -> Boolean,
    submit: (String) -> Unit,
    backLabel: String,
    onBack: () -> Unit,
    hint: String = "",
    action: String = stringResource(R.string.asafnuvio_tg_continue)
) {
    var value by remember { mutableStateOf("") }
    val field = remember { FocusRequester() }
    val button = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val style = TextStyle(color = Color.White, fontSize = 18.sp, textDirection = TextDirection.Ltr)
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(300)
        runCatching { field.requestFocus() }
        keyboard?.show()
    }
    val go = { if (!busy && ready(value)) submit(value) }
    Text(title, color = Color.White, fontSize = 17.sp)
    note?.let { Text(it, color = Color(0xFFB8C0CC), fontSize = 14.sp) }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BasicTextField(
            value = value,
            onValueChange = { value = it },
            singleLine = true,
            visualTransformation = if (keyboardType == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { keyboard?.hide(); go() }),
            textStyle = style,
            cursorBrush = SolidColor(Color.White),
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty() && hint.isNotEmpty()) Text(hint, style = style.copy(color = Color(0xFF7D8696)))
                    inner()
                }
            },
            modifier = Modifier
                .width(360.dp)
                .focusRequester(field)
                // A text field keeps the remote's arrows to itself: down goes to the button, OK opens the keyboard again.
                .onPreviewKeyEvent { event ->
                    when {
                        event.type != KeyEventType.KeyDown -> false
                        event.key == Key.DirectionDown -> { keyboard?.hide(); button.requestFocus(); true }
                        event.key == Key.DirectionCenter -> { keyboard?.show(); true }
                        else -> false
                    }
                }
                .background(Color(0xFF232836), RoundedCornerShape(8.dp))
                .padding(12.dp)
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = { go() }, modifier = Modifier.focusRequester(button)) { Text(if (busy) stringResource(R.string.asafnuvio_tg_starting) else action) }
        Button(onClick = onBack) { Text(backLabel) }
    }
}

/**
 * AsafNuvio TV: Telegram offered once per profile (Asaf, 2026-12-06: "אחרי שבוחרים פרופיל זה ישר יקפיץ גם את החיבור
 * לטלגרם"). A few seconds after a profile's Home opens (not over the profile intro or a video), if this build has
 * Telegram, the profile has no Telegram on this device and it was never offered to this profile here, the Telegram window
 * opens with its QR code and a "Later" button. Once per profile, whatever the answer; Telegram stays in Settings.
 */
@Composable
fun TelegramFirstRun(blocked: Boolean, onOpenRoute: (String) -> Unit = {}) {
    val context = LocalContext.current
    val profileId by remember {
        runCatching {
            EntryPointAccessors.fromApplication(context.applicationContext, TdClient.Profiles::class.java).profiles().activeProfileId
        }.getOrNull() ?: kotlinx.coroutines.flow.MutableStateFlow(1)
    }.collectAsState()
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(profileId, blocked) {
        if (blocked || open) return@LaunchedEffect
        kotlinx.coroutines.delay(3_000) // Home settles first
        // One question at a time: the one about the screen may be open already.
        androidx.compose.runtime.snapshotFlow { com.nuvio.tv.asafnuvio.FirstStartQuestions.run { screenOpen || filmRateOpen } }.first { !it }
        val prefs = context.getSharedPreferences("asafnuvio_telegram", android.content.Context.MODE_PRIVATE)
        val key = "offered_$profileId"
        if (!TdClient.available() || TdClient.hasSession(context) || prefs.getBoolean(key, false)) return@LaunchedEffect
        prefs.edit().putBoolean(key, true).apply()
        TdClient.start(context)
        open = true
    }
    androidx.compose.runtime.DisposableEffect(open) {
        com.nuvio.tv.asafnuvio.FirstStartQuestions.telegramOpen = open
        onDispose { com.nuvio.tv.asafnuvio.FirstStartQuestions.telegramOpen = false }
    }
    if (open) TelegramDialog(onDismiss = { open = false }, onOpenRoute = { route -> open = false; onOpenRoute(route) }, firstRun = true)
}

/**
 * The viewer's groups and channels, each switched on or off as a row on Home. The first time it saves the Telegram
 * connection (a media server of this device only, [TelegramServerProvider]); then each choice is a library switch.
 */
@Composable
private fun TelegramRowsPicker(onDone: () -> Unit) {
    val context = LocalContext.current
    val servers = remember { EntryPointAccessors.fromApplication(context.applicationContext, TelegramServersEntryPoint::class.java).servers() }
    var connectionId by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    val state by servers.uiState.collectAsState()
    LaunchedEffect(Unit) {
        failed = false
        connectionId = runCatching {
            val provider = servers.providers.first { it.id == TelegramServerProvider.ID }
            val existing = servers.uiState.value.connections.firstOrNull { it.providerId == TelegramServerProvider.ID }
            if (existing != null) {
                if (existing.enabled) runCatching { servers.refreshLibraries(existing.id) }
                existing.id
            } else {
                val me = TdClient.request(buildJsonObject { put("@type", "getMe") })
                val id = me["id"].str().orEmpty().ifBlank { "me" }
                val name = listOfNotNull(me["first_name"].str(), me["last_name"].str()).joinToString(" ").trim()
                servers.connectWith(provider) {
                    ServerSignIn(address = "telegram://device", serverName = "Telegram", serverId = "tg-$id", userId = id, userName = name.ifBlank { "Telegram" }, token = "tg")
                }.id
            }
        }.getOrElse { failed = true; null }
    }
    val connection = connectionId?.let { id -> state.connections.firstOrNull { it.id == id } }
    var query by remember { mutableStateOf("") }
    Text(stringResource(R.string.asafnuvio_tg_rows_pick), color = Color.White)
    when {
        failed -> Text(stringResource(R.string.asafnuvio_tg_rows_failed), color = Color(0xFFFF8A8A))
        connection == null -> Text(stringResource(R.string.asafnuvio_tg_rows_loading), color = Color(0xFFB8C0CC))
        connection.libraries.isEmpty() -> Text(stringResource(R.string.asafnuvio_tg_rows_none), color = Color(0xFFB8C0CC))
        else -> {
            // One switch for all of it: off, no Telegram row on Home (the choices stay for when it is on again).
            Button(onClick = { servers.setEnabled(connection.id, !connection.enabled) }) {
                Text(stringResource(if (connection.enabled) R.string.asafnuvio_tg_rows_on else R.string.asafnuvio_tg_rows_off))
            }
            if (connection.enabled) {
                Box(
                    modifier = Modifier
                        .width(400.dp)
                        .background(Color(0xFF232836), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    if (query.isEmpty()) Text(stringResource(R.string.asafnuvio_tg_rows_search), color = Color(0xFF7D8696), fontSize = 16.sp)
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                        cursorBrush = SolidColor(Color.White),
                        modifier = Modifier.width(376.dp)
                    )
                }
                val q = query.trim().lowercase()
                val shown = connection.libraries
                    .filter { q.isEmpty() || it.name.lowercase().contains(q) }
                    .sortedWith(compareByDescending<com.nuvio.tv.data.mediaserver.ServerLibrary> { it.selected }.thenBy { it.name.lowercase() })
                Text(
                    stringResource(R.string.asafnuvio_tg_rows_count, connection.libraries.count { it.selected }, connection.libraries.size),
                    color = Color(0xFFB8C0CC), fontSize = 14.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { shown.filterNot { it.selected }.forEach { servers.setLibrarySelected(connection.id, it.id, true) } }) {
                        Text(stringResource(R.string.asafnuvio_tg_rows_all))
                    }
                    Button(onClick = { shown.filter { it.selected }.forEach { servers.setLibrarySelected(connection.id, it.id, false) } }) {
                        Text(stringResource(R.string.asafnuvio_tg_rows_clear))
                    }
                }
                LazyColumn(modifier = Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(shown, key = { it.id }) { library ->
                        Button(onClick = { servers.setLibrarySelected(connection.id, library.id, !library.selected) }) {
                            Text((if (library.selected) "✓  " else "    ") + library.name)
                        }
                    }
                }
            }
        }
    }
    Button(onClick = onDone) { Text(stringResource(R.string.asafnuvio_tg_close)) }
}

/** The viewer's channels and groups broadcasting now; one press plays the broadcast ([TgLive], [TgStreamServer]). */
@Composable
private fun TelegramLiveList(onPlay: (String) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    var chats by remember { mutableStateOf<List<TgLive.LiveChat>?>(null) }
    LaunchedEffect(Unit) { chats = runCatching { TgLive.liveNow() }.getOrDefault(emptyList()) }
    Text(stringResource(R.string.asafnuvio_tg_live), color = Color.White)
    val list = chats
    when {
        list == null -> Text(stringResource(R.string.asafnuvio_tg_live_loading), color = Color(0xFFB8C0CC))
        list.isEmpty() -> Text(stringResource(R.string.asafnuvio_tg_live_none), color = Color(0xFFB8C0CC))
        else -> LazyColumn(modifier = Modifier.heightIn(max = 340.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list, key = { it.groupCallId }) { chat ->
                Button(onClick = {
                    onPlay(com.nuvio.tv.ui.navigation.Screen.Player.createRoute(
                        streamUrl = TgStreamServer.liveUrlFor(context, chat.groupCallId),
                        title = chat.title
                    ))
                }) { Text("🔴  " + chat.title) }
            }
        }
    }
    Button(onClick = onDone) { Text(stringResource(R.string.asafnuvio_tg_close)) }
}
