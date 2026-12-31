package com.nuvio.tv.asafnuvio

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.tv.core.streamrules.StreamReader
import com.nuvio.tv.core.streamrules.StreamTraits
import com.nuvio.tv.core.streamrules.likelyUnmarkedHdr
import com.nuvio.tv.domain.model.AddonStreams

/**
 * AsafNuvio (Asaf, 2026-12-31): the "No HDR/DV" row of the Filter window: off, this title, or always on this TV.
 * Filtering what is listed is not enough: the site's main list is cut to its best sources, HDR ones take most of the
 * places, and the regular 4K files behind them never arrive. So while the row is on, the account's own no-HDR list is
 * asked in place of the main one ([SiteStreamRows.asked]), and the other sources are filtered here ([keep]).
 * Everything that looks for sources goes through the repository, so the player's list, the next episode and the
 * automatic pick follow the same choice.
 */
object NoHdrList {
    enum class Mode { OFF, TITLE, ALWAYS }

    private const val KEY_ALWAYS = "always"
    @Volatile private var prefs: SharedPreferences? = null
    @Volatile private var always = false
    private val titles: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    fun start(context: Context) {
        val stored = context.getSharedPreferences("asafnuvio_no_hdr", Context.MODE_PRIVATE)
        prefs = stored
        always = stored.getBoolean(KEY_ALWAYS, false)
    }

    /** The film or the whole series a video belongs to: "tt1:2:3" is "tt1", "kitsu:5:1" is "kitsu:5". */
    internal fun titleOf(videoId: String): String {
        val parts = videoId.split(':')
        val named = parts.size > 1 && parts[0].none(Char::isDigit)
        return parts.take(if (named) 2 else 1).joinToString(":").lowercase()
    }

    fun mode(videoId: String): Mode = when {
        always -> Mode.ALWAYS
        titleOf(videoId) in titles -> Mode.TITLE
        else -> Mode.OFF
    }

    fun isOn(videoId: String): Boolean = mode(videoId) != Mode.OFF

    fun set(videoId: String, mode: Mode) {
        val title = titleOf(videoId)
        if (mode == Mode.TITLE) titles += title else titles -= title
        always = mode == Mode.ALWAYS
        prefs?.edit()?.putBoolean(KEY_ALWAYS, always)?.apply()
    }

    /** The row's next choice; true when the sources have to be asked for again. */
    fun cycle(videoId: String): Boolean {
        val before = mode(videoId)
        val next = Mode.entries[(before.ordinal + 1) % Mode.entries.size]
        set(videoId, next)
        return (before == Mode.OFF) != (next == Mode.OFF)
    }

    /** Lists found with and without the choice are kept apart. */
    fun keyPart(videoId: String): String = if (isOn(videoId)) "|nohdr" else ""

    /** [groups] without HDR and Dolby Vision; [done] are the sources that answered with a no-HDR list of their own. */
    fun keep(groups: List<AddonStreams>, done: Set<String>): List<AddonStreams> = groups.mapNotNull { group ->
        if (group.addonName in done) return@mapNotNull group
        val kept = group.streams.filter { isRegular(StreamReader.read(it)) }
        when {
            kept.size == group.streams.size -> group
            kept.isEmpty() -> null
            else -> group.copy(streams = kept, thumbnailCopyStreams = group.thumbnailCopyStreams.filter { isRegular(StreamReader.read(it)) })
        }
    }

    internal fun isRegular(traits: StreamTraits): Boolean = traits.hdr.isEmpty() && !traits.likelyUnmarkedHdr
}
