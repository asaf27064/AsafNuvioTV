package com.nuvio.tv.asafnuvio

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.Subtitle
import com.nuvio.tv.ui.screens.player.PlayerUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL

/**
 * AsafNuvio TV: subtitles made clearer (Asaf, 2026-12-06).
 * - The match percentage the site writes in a row ("[92%] [Ktuvit] release") becomes a coloured badge.
 * - A tapped AI row is the translation at once: the app tells the site about the tap first (/ai/pick/...), so no
 *   second pick; rows the player loads by itself never do this.
 * - While an AI translation runs, a small label shows how far it is, and the subtitle reloads by itself as it grows.
 * - At the start of each episode, a short line says which subtitle was chosen.
 * Rows of the official Nuvio site format are read as they are; nothing here changes what the site sends.
 */
object AsafNuvioSubs {
    private val PERCENT = Regex("""\[(\d{1,3})%]""")
    private val AI_PATH = Regex("""/subs/[^/]+/ai/(new|pool)/""")

    fun matchPercent(text: String?): Int? = text?.let { PERCENT.find(it)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 100) }

    /** The row's text without the percentage (the badge shows it). */
    fun withoutPercent(text: String?): String? = text?.replace(PERCENT, "")?.replace(Regex("""\s{2,}"""), " ")?.trim()?.ifBlank { null }

    fun isAiRow(url: String?): Boolean = url != null && url.startsWith(AsafNuvioLink.SITE) && AI_PATH.containsMatchIn(url)

    fun isNewAiRow(url: String?): Boolean = isAiRow(url) && url!!.contains("/ai/new/")

    private fun pickUrl(url: String) = url.substringBefore('?').replace("/ai/new/", "/ai/pick/new/").replace("/ai/pool/", "/ai/pick/pool/")
    private fun statusUrl(url: String) = url.substringBefore('?').replace("/ai/new/", "/ai/status/new/")

    /** The viewer tapped this AI row: tell the site before the row loads (at most 3 s; the row loads either way). */
    suspend fun tapped(url: String) {
        if (!isAiRow(url)) return
        withTimeoutOrNull(3_000) { withContext(Dispatchers.IO) { runCatching { get(pickUrl(url)) } } }
    }

    data class AiStatus(val status: String, val pct: Int)

    suspend fun status(url: String): AiStatus? = withContext(Dispatchers.IO) {
        runCatching {
            val body = get(statusUrl(url)) ?: return@runCatching null
            val status = Regex(""""status":"(\w+)"""").find(body)?.groupValues?.get(1) ?: return@runCatching null
            AiStatus(status, Regex(""""pct":(\d+)""").find(body)?.groupValues?.get(1)?.toIntOrNull() ?: 0)
        }.getOrNull()
    }

    private fun get(url: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 5_000; readTimeout = 8_000 }
        return try {
            if (conn.responseCode == 200) conn.inputStream.bufferedReader().use { it.readText() } else null
        } finally {
            conn.disconnect()
        }
    }
}

/** "התאמה 92%" in green (80+), yellow (50-79) or red (below 50). */
@Composable
fun AsafNuvioMatchBadge(percent: Int, modifier: Modifier = Modifier) {
    val color = when {
        percent >= 80 -> Color(0xFF2E9E5B)
        percent >= 50 -> Color(0xFFC7951C)
        else -> Color(0xFFC2413A)
    }
    Box(modifier.background(color, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp)) {
        Text(stringResource(R.string.asafnuvio_sub_match, percent), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

private val LIVE_TYPES = setOf("tv", "channel", "sport")

/**
 * The two notices on the player: the AI translation's progress (while the chosen subtitle is a running AI translation,
 * reloading it as it grows), and, at the start of each episode, which subtitle was chosen.
 */
@Composable
fun AsafNuvioSubtitleNotices(uiState: PlayerUiState, onReload: (Subtitle) -> Unit, modifier: Modifier = Modifier) {
    val reload by rememberUpdatedState(onReload)
    val selected = uiState.selectedAddonSubtitle
    var aiText by remember { mutableStateOf<String?>(null) }
    val runningLabel = stringResource(R.string.asafnuvio_ai_progress)
    val queuedLabel = stringResource(R.string.asafnuvio_ai_queued)
    val doneLabel = stringResource(R.string.asafnuvio_ai_done)

    // The AI translation's progress, every 15 s while it runs.
    LaunchedEffect(selected?.url) {
        aiText = null
        val sub = selected ?: return@LaunchedEffect
        if (!AsafNuvioSubs.isNewAiRow(sub.url)) return@LaunchedEffect
        var shownPct = -1
        var reloadedAt = 0
        var misses = 0 // one lost answer (a network hiccup) must not end the follow-up: the finished translation would never load
        repeat(240) { // an hour at most
            val s = AsafNuvioSubs.status(sub.url)
            if (s == null && ++misses <= 4) { delay(15_000); return@repeat }
            if (s != null) misses = 0
            when (s?.status) {
                "queued" -> aiText = queuedLabel
                "running" -> {
                    aiText = String.format(runningLabel, s.pct)
                    // The translated part grew: load it, so it shows without picking again.
                    if (shownPct >= 0 && s.pct - reloadedAt >= 15) { reloadedAt = s.pct; reload(sub) }
                    shownPct = s.pct
                }
                "done" -> {
                    if (shownPct >= 0) reload(sub)
                    if (shownPct >= 0) { aiText = doneLabel; delay(5_000) }
                    aiText = null
                    return@LaunchedEffect
                }
                else -> { aiText = null; return@LaunchedEffect }
            }
            delay(15_000)
        }
        aiText = null
    }

    // Which subtitle was chosen, once per episode, a few seconds after it starts playing.
    var startText by remember { mutableStateOf<String?>(null) }
    val episodeKey = uiState.currentVideoId ?: uiState.title
    var shownFor by remember { mutableStateOf<String?>(null) }
    val chosenLabel = stringResource(R.string.asafnuvio_sub_chosen)
    val aiChosenLabel = stringResource(R.string.asafnuvio_sub_chosen_ai)
    val builtInLabel = stringResource(R.string.asafnuvio_sub_builtin)
    val noneLabel = stringResource(R.string.asafnuvio_sub_none)
    val matchLabel = stringResource(R.string.asafnuvio_sub_match)
    val state by rememberUpdatedState(uiState)
    LaunchedEffect(episodeKey, uiState.isPlaying) {
        if (!uiState.isPlaying || episodeKey.isBlank() || shownFor == episodeKey) return@LaunchedEffect
        delay(4_000) // the player's own choice settles first
        val now = state
        if ((now.currentVideoId ?: now.title) != episodeKey) return@LaunchedEffect
        shownFor = episodeKey
        // A live channel has no subtitles to speak of: the line said "none" on every one (a viewer, 2027-01-02).
        if (now.isLive || (now.currentSeason == null && now.contentType?.lowercase() in LIVE_TYPES)) return@LaunchedEffect
        val addon = now.selectedAddonSubtitle
        startText = when {
            addon != null && AsafNuvioSubs.isAiRow(addon.url) -> aiChosenLabel
            addon != null -> {
                val pct = AsafNuvioSubs.matchPercent(addon.id)
                String.format(chosenLabel, listOfNotNull(addon.addonName.ifBlank { null }, pct?.let { String.format(matchLabel, it) }).joinToString(" · "))
            }
            now.selectedSubtitleTrackIndex >= 0 -> String.format(chosenLabel, builtInLabel)
            // A video opened from the Telegram rows is not a known title, so there was nothing to choose from.
            com.nuvio.tv.data.mediaserver.ServerItemRef.isServerId(now.currentVideoId.orEmpty()) &&
                com.nuvio.tv.asafnuvio.telegram.TgStreamServer.isTelegramUrl(now.currentStreamUrl.orEmpty()) -> null
            now.addonSubtitles.isNotEmpty() || now.subtitleTracks.isNotEmpty() -> noneLabel
            else -> null
        }
    }
    // Hidden by its own timer: the one above restarts when playback pauses, and a pause in those 5 seconds used to
    // cancel the hiding, so the line stayed on screen (a viewer, 2026-12-09).
    LaunchedEffect(startText) {
        if (startText != null) { delay(5_000); startText = null }
    }

    val text = aiText ?: startText
    AnimatedVisibility(visible = text != null, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        Box(Modifier.widthIn(max = 520.dp).background(Color(0xCC10131C), RoundedCornerShape(10.dp)).padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(text.orEmpty(), color = Color.White, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
