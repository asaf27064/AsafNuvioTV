package com.nuvio.tv.ui.screens.player

import android.content.Context
import com.nuvio.tv.asafnuvio.DeviceScreen
import com.nuvio.tv.asafnuvio.SourceView
import com.nuvio.tv.domain.model.Stream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/*
 * AsafNuvio TV (Asaf, 2026-12-18): the player's two source lists (the next episode's and this episode's) mark the
 * link the sources page marks with its star, the top of the best match. Only a small star: the panel is narrow, so
 * no text, no sort bar, and the list keeps its order. The sources bar switch off (Settings ← Playback) leaves no star,
 * as on the page.
 */

private const val STAR_OFF = true

private object PlayerBestScreen {
    @Volatile private var screen: DeviceScreen? = null
    fun of(context: Context): DeviceScreen = screen ?: DeviceScreen.read(context).also { screen = it }
}

/** One link across the copies the list makes of it (badges arriving give each link a new copy). */
internal fun Stream.playerBestKey(): String {
    infoHash?.lowercase()?.let { return "$addonName|$it:${fileIdx ?: ""}" }
    val playable = url ?: clientResolve?.let { it.stream?.raw?.filename ?: it.infoHash }
    if (playable != null) return "$addonName|$playable|${name.orEmpty()}"
    return "$addonName|$name:$title:${description?.hashCode() ?: 0}"
}

/** The key of the best link among [shown], or null with fewer than two links or with the sources bar off. */
internal suspend fun PlayerRuntimeController.bestSourceKey(shown: List<Stream>): String? {
    // AsafNuvio TV (Asaf, 2026-12-22): Arc's Stream choice took the place of our sort bar and its star, so the player's
    // lists no longer mark a link of their own. Kept off here rather than removed, so the closest version below stays.
    if (STAR_OFF || shown.size < 2) return null
    return runCatching {
        withContext(Dispatchers.Default) {
            val view = SourceView(SourceView.prefs(context, profileId))
            if (!view.enabled) return@withContext null
            view.screen = PlayerBestScreen.of(context)
            view.runtimeSeconds = (expectedRuntimeMinutes?.takeIf { it in 5..600 } ?: 45) * 60
            val preferences = debridSettingsDataStore.settings.first().streamPreferences
            view.bestForScreen(shown, preferences) { it.playerBestKey() }?.playerBestKey()
        }
    }.getOrNull()
}

/*
 * AsafNuvio TV (Asaf, 2026-12-18): when the next episode has no exact copy of the version being watched, its source
 * list still opens as before, in the same order, but the cursor starts on the version closest to it, with one line
 * that says why. Nothing plays by itself. Only a link of the same resolution is taken. The same release group, kind of
 * source, HDR and codec make it the same version; anything less is still offered, and the line says it is not the same
 * and what differs, so it is always clear how close it is.
 */
internal object ClosestVersion {
    data class Facts(
        val height: Int?,
        val quality: com.nuvio.tv.domain.model.DebridStreamQuality,
        val group: String,
        val hdr: com.nuvio.tv.asafnuvio.HdrBucket,
        val encode: String? = null,
        val audio: Set<String> = emptySet(),
        val sizeBytes: Long? = null,
        val words: Set<String> = emptySet(),
        val sameSource: Boolean = false
    )

    /** What can differ from the version being watched, in the order the line names it. */
    enum class Diff { GROUP, SOURCE, HDR, CODEC }

    data class Pick(val index: Int, val same: Boolean, val differs: List<Diff>)

    /** "NTb", "NTb[TGx]" and "ntb (rarbg)" are one group. */
    fun group(raw: String): String =
        raw.lowercase().replace(Regex("""\[[^\]]*]|\([^)]*\)"""), "").replace(Regex("[^a-z0-9]"), "")

    private val EPISODE_WORD = Regex("""^(s\d{1,3}e\d{1,4}|s\d{1,3}|e\d{1,4}|\d+x\d+|\d+)$""")

    /** The words of a file name that say what version it is: no episode numbers, no bare numbers. */
    fun words(text: String?): Set<String> =
        text.orEmpty().lowercase().split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 2 && !EPISODE_WORD.matches(it) }
            .toSet()

    private fun similarity(a: Set<String>, b: Set<String>): Double =
        if (a.isEmpty() || b.isEmpty()) 0.0 else a.intersect(b).size.toDouble() / a.union(b).size

    private fun sizeGap(a: Long?, b: Long?): Double =
        if (a == null || b == null || a <= 0 || b <= 0) 1.0 else kotlin.math.abs(kotlin.math.ln(a.toDouble() / b))

    private fun known(q: com.nuvio.tv.domain.model.DebridStreamQuality) = q != com.nuvio.tv.domain.model.DebridStreamQuality.UNKNOWN

    /** What [c] does not share with [current]; a fact unknown on the watched file is not counted. */
    fun differs(current: Facts, c: Facts): List<Diff> = listOfNotNull(
        Diff.GROUP.takeIf { group(current.group).isNotEmpty() && group(c.group) != group(current.group) },
        Diff.SOURCE.takeIf { known(current.quality) && c.quality != current.quality },
        Diff.HDR.takeIf { c.hdr != current.hdr },
        Diff.CODEC.takeIf { current.encode != null && c.encode != current.encode }
    )

    /**
     * The closest candidate of the same resolution, or null when there is none (or the watched file's resolution is
     * unknown). Closest: the same group, then the same kind of source, HDR and codec, the same add-on and service, the
     * same audio, the most words of the file name in common, the nearest size; equal ones keep the list's order. It is
     * the same version only with the group known and nothing differing.
     */
    fun pick(current: Facts, candidates: List<Facts>): Pick? {
        if (current.height == null) return null
        val wantGroup = group(current.group)
        val sameRes = candidates.indices.filter { candidates[it].height == current.height }
        if (sameRes.isEmpty()) return null
        val best = sameRes.sortedWith(
            compareByDescending<Int> { wantGroup.isNotEmpty() && group(candidates[it].group) == wantGroup }
                .thenByDescending { candidates[it].quality == current.quality }
                .thenByDescending { candidates[it].hdr == current.hdr }
                .thenByDescending { current.encode != null && candidates[it].encode == current.encode }
                .thenByDescending { candidates[it].sameSource }
                .thenByDescending { candidates[it].audio == current.audio }
                .thenByDescending { similarity(candidates[it].words, current.words) }
                .thenBy { sizeGap(candidates[it].sizeBytes, current.sizeBytes) }
                .thenBy { it }
        ).first()
        val diffs = differs(current, candidates[best])
        return Pick(best, same = wantGroup.isNotEmpty() && diffs.isEmpty(), differs = diffs)
    }

    /** What the pick shares with the version being watched: "1080p · WEB-DL · NTb". */
    fun shared(current: Facts, chosen: Facts): String = listOfNotNull(
        current.height?.takeIf { it == chosen.height }?.let { if (it >= 2160) "4K" else "${it}p" },
        current.quality.takeIf { known(it) && it == chosen.quality }?.label,
        when {
            chosen.hdr != current.hdr -> null
            current.hdr == com.nuvio.tv.asafnuvio.HdrBucket.DV -> "Dolby Vision"
            current.hdr == com.nuvio.tv.asafnuvio.HdrBucket.HDR -> "HDR"
            else -> null
        },
        current.group.trim().takeIf { group(it).isNotEmpty() && group(it) == group(chosen.group) }
    ).joinToString(" · ")
}

internal data class ClosestPick(val key: String, val shared: String, val same: Boolean, val differs: List<ClosestVersion.Diff>)

/** The closest version among the next episode's [shown] links, or null when the list is not the next episode's. */
internal suspend fun PlayerRuntimeController.closestToPlaying(shown: List<Stream>, forVideoId: String?): ClosestPick? {
    if (shown.isEmpty() || forVideoId == null || forVideoId != nextEpisodeVideo?.id) return null
    return runCatching {
        withContext(Dispatchers.Default) {
            val defaults = com.nuvio.tv.domain.model.DebridStreamPreferences()
            fun factsOf(stream: Stream, sameSource: Boolean): ClosestVersion.Facts {
                val f = com.nuvio.tv.core.debrid.DirectDebridStreamFilter.factsFor(stream, defaults)
                val fileText = stream.behaviorHints?.filename ?: stream.clientResolve?.stream?.raw?.filename
                    ?: listOfNotNull(stream.name, stream.description).joinToString(" ")
                return ClosestVersion.Facts(
                    height = f.resolution.value.takeIf { it > 0 },
                    quality = f.quality,
                    group = f.releaseGroup,
                    hdr = com.nuvio.tv.asafnuvio.SourceRules.hdr(f.visualTags),
                    encode = f.encode.name.takeIf { it != "UNKNOWN" },
                    audio = f.audioTags.map { it.name }.toSet(),
                    sizeBytes = stream.behaviorHints?.videoSize?.takeIf { it > 0 } ?: f.size,
                    words = ClosestVersion.words(fileText),
                    sameSource = sameSource
                )
            }
            val playing = Stream(
                name = _uiState.value.currentStreamName,
                title = null,
                description = currentStreamDescription,
                url = null,
                ytId = null,
                infoHash = null,
                fileIdx = null,
                externalUrl = null,
                behaviorHints = com.nuvio.tv.domain.model.StreamBehaviorHints(
                    notWebReady = null,
                    bingeGroup = currentStreamBingeGroup,
                    countryWhitelist = null,
                    proxyHeaders = null,
                    videoSize = currentVideoSize,
                    filename = currentFilename
                ),
                addonName = currentAddonName.orEmpty(),
                addonLogo = null
            )
            val current = factsOf(playing, sameSource = true)
            val source = NextEpisodeSource.of(currentAddonName, _uiState.value.currentStreamName, currentStreamDescription)
            val facts = shown.map { factsOf(it, source.isKnown && source.matches(it)) }
            val pick = ClosestVersion.pick(current, facts) ?: return@withContext null
            ClosestPick(
                key = shown[pick.index].playerBestKey(),
                shared = ClosestVersion.shared(current, facts[pick.index]),
                same = pick.same,
                differs = pick.differs
            )
        }
    }.getOrNull()
}
