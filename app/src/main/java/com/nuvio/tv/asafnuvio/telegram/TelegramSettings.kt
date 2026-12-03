package com.nuvio.tv.asafnuvio.telegram

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.qr.QrCodeGenerator
import com.nuvio.tv.ui.screens.settings.SettingsActionRow
import kotlinx.coroutines.launch

/** AsafNuvio TV: the Telegram row on the Integrations screen, and its sign-in window. */
@Composable
fun TelegramHubEntry() {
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
    if (open) TelegramDialog(onDismiss = { open = false })
}

@Composable
private fun TelegramDialog(onDismiss: () -> Unit) {
    val auth by TdClient.auth.collectAsState()
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }

    // Signed out: ask for a QR link straight away, so the code is on screen when the window opens.
    LaunchedEffect(auth) { if (auth == TgAuth.NeedLogin) TdClient.startQrLogin() }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .background(Color(0xFF14171F), RoundedCornerShape(16.dp))
                .padding(28.dp)
                .width(520.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(stringResource(R.string.asafnuvio_tg_title), fontSize = 22.sp, color = Color.White)
            when (val a = auth) {
                is TgAuth.Qr -> {
                    val bitmap: Bitmap? = remember(a.link) { runCatching { QrCodeGenerator.generate(a.link, 420, margin = 1) }.getOrNull() }
                    Text(stringResource(R.string.asafnuvio_tg_scan), color = Color.White)
                    bitmap?.let {
                        Box(Modifier.background(Color.White, RoundedCornerShape(8.dp)).padding(8.dp)) {
                            Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.size(260.dp))
                        }
                    }
                    Text(stringResource(R.string.asafnuvio_tg_scan_how), color = Color(0xFFB8C0CC), fontSize = 14.sp)
                }
                is TgAuth.Password -> {
                    var pw by remember { mutableStateOf("") }
                    Text(stringResource(R.string.asafnuvio_tg_password), color = Color.White)
                    if (a.hint.isNotBlank()) Text(stringResource(R.string.asafnuvio_tg_password_hint, a.hint), color = Color(0xFFB8C0CC), fontSize = 14.sp)
                    BasicTextField(
                        value = pw,
                        onValueChange = { pw = it },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        textStyle = TextStyle(color = Color.White, fontSize = 18.sp),
                        cursorBrush = SolidColor(Color.White),
                        modifier = Modifier
                            .width(360.dp)
                            .background(Color(0xFF232836), RoundedCornerShape(8.dp))
                            .padding(12.dp)
                    )
                    Button(onClick = {
                        scope.launch {
                            error = runCatching { TdClient.submitPassword(pw) }.exceptionOrNull()?.message
                        }
                    }) { Text(stringResource(R.string.asafnuvio_tg_continue)) }
                }
                is TgAuth.Ready -> {
                    Text(stringResource(R.string.asafnuvio_tg_connected_as, a.name.ifBlank { "Telegram" }), color = Color.White)
                    Text(stringResource(R.string.asafnuvio_tg_ready_note), color = Color(0xFFB8C0CC), fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = onDismiss) { Text(stringResource(R.string.asafnuvio_tg_close)) }
                        Button(onClick = { TdClient.logOut() }) { Text(stringResource(R.string.asafnuvio_tg_disconnect)) }
                    }
                }
                is TgAuth.Error -> Text(a.message, color = Color(0xFFFF8A8A))
                TgAuth.Unavailable -> Text(stringResource(R.string.asafnuvio_tg_unavailable), color = Color.White)
                else -> Text(stringResource(R.string.asafnuvio_tg_starting), color = Color.White)
            }
            error?.let { Text(it, color = Color(0xFFFF8A8A), fontSize = 14.sp) }
        }
    }
}
