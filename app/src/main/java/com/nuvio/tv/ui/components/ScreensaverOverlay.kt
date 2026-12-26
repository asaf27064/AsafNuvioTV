package com.nuvio.tv.ui.components

import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.remember
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import kotlin.random.Random

/** Drawn above every sibling in the root Surface, including the pre-navigation gate screens. */
private const val SCREENSAVER_OVERLAY_Z_INDEX = 100f

internal const val DIM_IN_MS = 1400L
internal const val DIM_OUT_MS = 250L

/**
 * OLED idle dimmer: a plain black scrim faded in over whatever is on screen.
 *
 * At 100% the scrim is opaque #000000, so an OLED panel turns every pixel off (the same
 * picture as the TV's own screen-off; the video surface under the window is fully covered).
 * The optional clock (AsafNuvio) is drawn on top, dim, and jumps to a new spot every minute
 * so no pixel stays lit in one place.
 *
 * Purely visual - it is not focusable and consumes nothing; key handling while the
 * overlay is visible happens in MainActivity.dispatchKeyEvent, which swallows the
 * waking press (and its key-up) so waking never also navigates.
 */
@Composable
fun ScreensaverOverlay(
    visible: Boolean,
    dimPercent: Int,
    modifier: Modifier = Modifier,
    showClock: Boolean = false
) {
    val dimAlpha = animateFloatAsState(
        targetValue = if (visible) dimPercent.coerceIn(0, 100) / 100f else 0f,
        animationSpec = tween(durationMillis = (if (visible) DIM_IN_MS else DIM_OUT_MS).toInt()),
        label = "screensaverDimAlpha"
    )
    val dims by remember { derivedStateOf { dimAlpha.value > 0.001f } }
    if (dims) {
        BoxWithConstraints(
            modifier = modifier
                .fillMaxSize()
                .zIndex(SCREENSAVER_OVERLAY_Z_INDEX)
                .drawBehind { drawRect(Color.Black, alpha = dimAlpha.value) }
        ) {
            if (showClock && visible) {
                var now by remember { mutableStateOf(Date()) }
                var spot by remember { mutableStateOf(Random.nextFloat() to Random.nextFloat()) }
                LaunchedEffect(Unit) {
                    while (true) {
                        // Wake at the next whole minute, then move and update together.
                        delay(60_000L - System.currentTimeMillis() % 60_000L + 50L)
                        now = Date()
                        spot = Random.nextFloat() to Random.nextFloat()
                    }
                }
                val text = remember(now) { DateFormat.getTimeInstance(DateFormat.SHORT).format(now) }
                val clockW = 200.dp
                val clockH = 64.dp
                val x = (maxWidth - clockW).coerceAtLeast(0.dp) * spot.first
                val y = (maxHeight - clockH).coerceAtLeast(0.dp) * spot.second
                Text(
                    text = text,
                    modifier = Modifier
                        .offset(x = x, y = y)
                        .graphicsLayer { alpha = dimAlpha.value },
                    style = TextStyle(
                        color = Color(0xFF8A8A8A),
                        fontSize = 40.sp,
                        fontWeight = FontWeight.Light
                    )
                )
            }
        }
    }
}
