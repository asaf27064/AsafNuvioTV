package com.nuvio.tv.asafnuvio

import android.content.Context
import com.nuvio.tv.core.player.StreamAutoPlaySelector
import com.nuvio.tv.core.streamrules.RankedStream
import com.nuvio.tv.core.streamrules.TitleNames
import com.nuvio.tv.domain.model.DebridStreamPreferences
import com.nuvio.tv.domain.model.Stream

/**
 * AsafNuvio TV (Asaf, 2026-12-22: "הפעלת הטוב ביותר מציע לי קובץ 4K לטלוויזיה FHD ... כשהיה שלי זה עשה נכון").
 *
 * Arc's "Play the best for this TV" row knows the screen's HDR kinds but not its resolution, and in the Custom style
 * (every profile's start here: the build's order) it simply takes the first playable link. So a 4K file at the top of the
 * build's order was offered on a Full HD TV. This puts our own rule back for that row, the one the retired sources bar's
 * "best for this screen" used: the screen's highest resolution (a file with more lines buys nothing and costs speed),
 * its HDR and Dolby Vision, a sensible bitrate for that resolution, links that start at once, the box's AV1 decoder.
 *
 * - Custom style: the row's link is the top of that rule ([SourceView.bestForScreen]) among the shown links.
 * - Arc's other styles: Arc's pick stays, unless it has more lines than the screen shows; then the first link in Arc's
 *   order that fits the screen.
 * The list itself is not touched.
 */
object PlayBestForScreen {
    @Volatile private var screen: DeviceScreen? = null
    @Volatile private var appContext: Context? = null

    /**
     * Read each time a sources page opens: a first read while the TV was asleep (a box left on) could miss its modes and
     * HDR kinds, and it stayed that way for as long as the app ran.
     */
    fun init(context: Context) {
        if (appContext == null) appContext = context.applicationContext
        screen = DeviceScreen.read(context.applicationContext)
    }

    /** For tests: the screen to use. */
    internal fun setScreen(value: DeviceScreen?) { screen = value }

    /**
     * The best link for this screen among [streams]: the retired bar's "best for this screen" rule, the same one for the
     * sources page's row and tag and for the player's star, so all of them mark one link. [runtimeSeconds] is the
     * title's length (for the bitrate). Null when the screen is not known yet.
     */
    fun bestOf(streams: List<Stream>, preferences: DebridStreamPreferences?, runtimeSeconds: Int, context: Context? = null): Stream? {
        if (screen == null) context?.let { init(it) }
        val screen = screen ?: return null
        val ctx = appContext ?: return null
        if (streams.isEmpty()) return null
        val view = SourceView(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
        view.screen = screen
        view.runtimeSeconds = runtimeSeconds.coerceIn(60, 6 * 3600)
        return runCatching { view.bestForScreen(streams, preferences) { System.identityHashCode(it).toString() } }.getOrNull()
    }

    /**
     * The link for the sources page's row, or null to keep Arc's [arcPick]. [items] are the shown links in the list's
     * order, [custom] whether the profile is on the Custom style, [preferences] the quality rules, [titles] the title's names:
     * a file of a sister show ([SiblingTitle]) is passed over while one with the whole title is there.
     */
    fun pick(items: List<RankedStream>, custom: Boolean, arcPick: RankedStream?, preferences: DebridStreamPreferences?, titles: TitleNames? = null): RankedStream? {
        val screen = screen ?: return null
        val target = screen.maxHeight.coerceIn(720, 2160)
        val fitting = fit(items.filter { runCatching { StreamAutoPlaySelector.isPlayable(it.stream) }.getOrDefault(false) })
        val playable = SiblingTitle.stepBack(fitting, titles) { it.stream }
        if (playable.isEmpty()) return null
        if (!custom) {
            val arc = arcPick ?: return null
            val sibling = fitting.any { it.stream === arc.stream } && playable.none { it.stream === arc.stream }
            if (!sibling && !tallerThan(arc, target)) return null
            return playable.firstOrNull { !tallerThan(it, target) } ?: if (sibling) playable.first() else null
        }
        val best = bestOf(playable.map { it.stream }, preferences, runtimeOf(playable)) ?: return null
        return playable.firstOrNull { it.stream === best }
    }

    /**
     * As Arc's own pick: never a file of another film or show, and one that names only languages the viewer does not listen
     * to when nothing else is left.
     */
    internal fun fit(items: List<RankedStream>): List<RankedStream> {
        val right = items.filterNot { it.anotherTitle }
        return right.filterNot { it.foreign }.ifEmpty { right }
    }

    /** The title's length: Arc keeps each link's bitrate worked out from it; with a size, the length follows. */
    private fun runtimeOf(items: List<RankedStream>): Int = items.firstNotNullOfOrNull { item ->
        val size = item.traits.sizeBytes?.takeIf { it > 0 }
        val mbps = item.traits.bitrateMbps?.takeIf { it > 0 }
        if (size != null && mbps != null) (size * 8.0 / (mbps * 1_000_000.0)).toInt() else null
    } ?: (120 * 60)

    private fun heightOf(item: RankedStream): Int = item.traits.legacy.resolution.value.takeIf { it > 0 } ?: (item.traits.resolution ?: 0)

    private fun tallerThan(item: RankedStream, target: Int): Boolean = heightOf(item) > target + 100

    private const val PREFS = "asafnuvio_play_best"
}
