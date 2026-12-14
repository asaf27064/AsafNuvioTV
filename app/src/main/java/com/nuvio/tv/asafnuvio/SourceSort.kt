package com.nuvio.tv.asafnuvio

import android.content.Context
import android.content.SharedPreferences
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import com.nuvio.tv.core.debrid.DirectDebridStreamFilter
import com.nuvio.tv.core.player.StreamListOrder
import com.nuvio.tv.data.local.StreamListSort
import com.nuvio.tv.domain.model.DebridStreamPreferences
import com.nuvio.tv.domain.model.DebridStreamQuality
import com.nuvio.tv.domain.model.DebridStreamVisualTag
import com.nuvio.tv.domain.model.Stream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Sort and filter on the sources page (Asaf, 2026-12-14, after the phone's Smart Streams): the build's order stays the
 * default and is always one press away. The three Arc orders (the build's order, best quality, resolution then size)
 * are Arc's own ranking ([StreamListOrder]); largest and smallest file and the filters are worked out here, from the
 * same facts Arc ranks by ([DirectDebridStreamFilter.factsFor]). Nothing here runs until the viewer touches it.
 */
enum class SourceSort(val arcSort: StreamListSort?) {
    BUILD_ORDER(StreamListSort.SOURCE_ORDER),
    BEST_QUALITY(StreamListSort.BEST_QUALITY_FIRST),
    RESOLUTION_THEN_SIZE(StreamListSort.RESOLUTION_THEN_SIZE),
    LARGEST(null),
    SMALLEST(null);

    val bySize: Boolean get() = arcSort == null

    companion object {
        fun of(sort: StreamListSort): SourceSort = when (sort) {
            StreamListSort.SOURCE_ORDER -> BUILD_ORDER
            StreamListSort.BEST_QUALITY_FIRST -> BEST_QUALITY
            StreamListSort.RESOLUTION_THEN_SIZE -> RESOLUTION_THEN_SIZE
        }
    }
}

enum class ResBucket { UHD, FHD, HD_OR_LOWER }
enum class HdrBucket { DV, HDR, SDR }

data class SourceFilters(
    val resolutions: Set<ResBucket> = emptySet(),
    val hdr: Set<HdrBucket> = emptySet(),
    val maxSizeGb: Int? = null,
    val hideLowQuality: Boolean = false
) {
    val count: Int get() = resolutions.size + hdr.size + (if (maxSizeGb != null) 1 else 0) + (if (hideLowQuality) 1 else 0)
    val active: Boolean get() = count > 0

    companion object {
        val SIZE_STEPS = listOf(5, 10, 20, 40)
    }
}

/** What the screen connected to this box shows: the highest resolution it lists, and its HDR kinds. */
data class DeviceScreen(val maxHeight: Int, val dolbyVision: Boolean, val hdr: Boolean) {
    companion object {
        val UNKNOWN = DeviceScreen(maxHeight = 2160, dolbyVision = true, hdr = true)

        fun read(context: Context): DeviceScreen = runCatching {
            val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
                ?: return UNKNOWN
            val maxHeight = display.supportedModes.maxOfOrNull { minOf(it.physicalWidth, it.physicalHeight) } ?: 1080
            @Suppress("DEPRECATION")
            val types = display.hdrCapabilities?.supportedHdrTypes?.toSet().orEmpty()
            val dv = Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in types
            val hdr = dv || Display.HdrCapabilities.HDR_TYPE_HDR10 in types ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS in types) ||
                Display.HdrCapabilities.HDR_TYPE_HLG in types
            DeviceScreen(maxHeight = maxHeight, dolbyVision = dv, hdr = hdr)
        }.getOrDefault(UNKNOWN)
    }
}

/** Pure rules, kept apart from Android so they can be tested. */
object SourceRules {
    private val LOW_QUALITY = setOf(DebridStreamQuality.CAM, DebridStreamQuality.TS, DebridStreamQuality.TC, DebridStreamQuality.SCR)
    private val DV_TAGS = setOf(DebridStreamVisualTag.DV, DebridStreamVisualTag.DV_ONLY, DebridStreamVisualTag.HDR_DV)
    private val HDR_TAGS = setOf(
        DebridStreamVisualTag.HDR, DebridStreamVisualTag.HDR10, DebridStreamVisualTag.HDR10_PLUS,
        DebridStreamVisualTag.HLG, DebridStreamVisualTag.HDR_ONLY, DebridStreamVisualTag.HDR_DV
    )

    fun res(height: Int): ResBucket? = when {
        height >= 2160 -> ResBucket.UHD
        height >= 1080 -> ResBucket.FHD
        height > 0 -> ResBucket.HD_OR_LOWER
        else -> null
    }

    fun hdr(tags: Collection<DebridStreamVisualTag>): HdrBucket = when {
        tags.any { it in DV_TAGS } -> HdrBucket.DV
        tags.any { it in HDR_TAGS } -> HdrBucket.HDR
        else -> HdrBucket.SDR
    }

    /** Dolby Vision with an HDR10 base the screen can show without Dolby Vision. */
    fun hasHdrFallback(tags: Collection<DebridStreamVisualTag>): Boolean =
        DebridStreamVisualTag.HDR_DV in tags || (tags.any { it in DV_TAGS } && tags.any { it in HDR_TAGS && it != DebridStreamVisualTag.HDR_DV })

    fun lowQuality(quality: DebridStreamQuality): Boolean = quality in LOW_QUALITY

    /** A link with no resolution (or size) in its name is hidden by a resolution (or size) filter: it can't be told. */
    fun passes(
        filters: SourceFilters,
        height: Int,
        tags: Collection<DebridStreamVisualTag>,
        sizeBytes: Long?,
        quality: DebridStreamQuality
    ): Boolean {
        if (filters.resolutions.isNotEmpty() && res(height) !in filters.resolutions) return false
        if (filters.hdr.isNotEmpty() && hdr(tags) !in filters.hdr) return false
        filters.maxSizeGb?.let { max ->
            if (sizeBytes == null || sizeBytes <= 0 || sizeBytes > max * GB) return false
        }
        if (filters.hideLowQuality && lowQuality(quality)) return false
        return true
    }

    /** The screen shows it as it is: no 4K on a 1080p screen, no Dolby Vision without its HDR base on a non-DV screen. */
    fun fitsScreen(screen: DeviceScreen, height: Int, tags: Collection<DebridStreamVisualTag>): Boolean {
        if (height >= 2160 && screen.maxHeight < 2160) return false
        return when (hdr(tags)) {
            HdrBucket.DV -> screen.dolbyVision || (screen.hdr && hasHdrFallback(tags))
            HdrBucket.HDR -> screen.hdr
            HdrBucket.SDR -> true
        }
    }

    /** Stable: equal or unknown sizes keep the incoming order, unknown sizes last. */
    fun <T> bySize(items: List<T>, largestFirst: Boolean, size: (T) -> Long?): List<T> {
        val (known, unknown) = items.partition { (size(it) ?: 0L) > 0L }
        val sorted = if (largestFirst) known.sortedByDescending { size(it) } else known.sortedBy { size(it) }
        return sorted + unknown
    }

    const val GB = 1024L * 1024L * 1024L

    private val MARKED_SIZE = Regex("(?:\uD83D\uDCBE|\uD83D\uDCE6)\\s*([0-9]+(?:[.,][0-9]+)?\\s*[KMGT]i?B)", RegexOption.IGNORE_CASE)

    /**
     * The file's own size when the text marks it (Torrentio's 💾, AIOStreams' 📦): a name can carry a pack's size
     * first ("500 movies ... 196GB ... 💾 2.9 GB"), and the first size in the text is what Arc reads.
     */
    fun markedSize(texts: List<String?>, parse: (String) -> Long?): Long? = texts.firstNotNullOfOrNull { text ->
        text?.let { MARKED_SIZE.find(it)?.groupValues?.get(1)?.let(parse) }
    }
}

/** One sources page's sort and filters. The view model asks it for the list; the screen shows its [state]. */
class SourceView(private val prefs: SharedPreferences) {

    data class State(
        val sort: SourceSort,
        val filters: SourceFilters,
        val rememberForAll: Boolean,
        val shown: Int = 0,
        val total: Int = 0
    )

    /** Settings ← Playback: off gives Arc's sources page as it is, nothing sorted or filtered here. */
    val enabled: Boolean = prefs.getBoolean(KEY_ENABLED, true)

    private val factsCache = HashMap<String, DirectDebridStreamFilter.StreamFacts>()
    private var factsFor: DebridStreamPreferences? = null

    /** The sort chosen on this page, or remembered; null follows Settings (Arc's "Sort sources"). */
    var pageSort: SourceSort? = loadSort()
        private set

    private val _state = MutableStateFlow(State(pageSort ?: SourceSort.BUILD_ORDER, loadFilters(), prefs.getBoolean(KEY_REMEMBER, false)))
    val state: StateFlow<State> = _state.asStateFlow()

    val filters: SourceFilters get() = _state.value.filters

    /** Our part of the list is in use: a size order or a filter. Otherwise the list is exactly Arc's. */
    val active: Boolean get() = pageSort?.bySize == true || filters.active

    /** Settings' sort as the page starts, shown when nothing was chosen here. */
    fun settingsSort(sort: StreamListSort) {
        if (pageSort == null) _state.value = _state.value.copy(sort = SourceSort.of(sort))
    }

    fun setSort(sort: SourceSort) {
        pageSort = sort
        _state.value = _state.value.copy(sort = sort)
        saveIfRemembered()
    }

    fun setFilters(filters: SourceFilters) {
        _state.value = _state.value.copy(filters = filters)
        saveIfRemembered()
    }

    fun setRememberForAll(on: Boolean) {
        _state.value = _state.value.copy(rememberForAll = on)
        prefs.edit().putBoolean(KEY_REMEMBER, on).apply()
        if (on) saveIfRemembered() else prefs.edit().remove(KEY_SORT).remove(KEY_FILTERS).apply()
    }

    /** The build's order and no filters, here and for every title. */
    fun reset() {
        pageSort = SourceSort.BUILD_ORDER
        _state.value = _state.value.copy(sort = SourceSort.BUILD_ORDER, filters = SourceFilters())
        prefs.edit().remove(KEY_SORT).remove(KEY_FILTERS).apply()
    }

    fun counted(shown: Int, total: Int) {
        val current = _state.value
        if (current.shown != shown || current.total != total) _state.value = current.copy(shown = shown, total = total)
    }

    /** The size shown on the card: a field the addon sends, else the size its text marks, else Arc's reading. */
    private fun sizeOf(stream: Stream, fact: DirectDebridStreamFilter.StreamFacts): Long? =
        stream.clientResolve?.stream?.raw?.size?.takeIf { it > 0 }
            ?: stream.behaviorHints?.videoSize?.takeIf { it > 0 }
            ?: SourceRules.markedSize(listOf(stream.description, stream.title, stream.name)) {
                com.nuvio.tv.core.debrid.StreamTextSizeParser.sizeBytesFromText(it)
            }
            ?: fact.size

    /** The filters, then a size order when one is chosen. Arc's own orders are applied by the view model after this. */
    fun apply(streams: List<Stream>, preferences: DebridStreamPreferences?, keyOf: (Stream) -> String): List<Stream> {
        if (!active || streams.isEmpty()) return streams
        val facts = streams.map { factsOf(it, preferences, keyOf) }
        val f = filters
        val sizes = streams.indices.map { sizeOf(streams[it], facts[it]) }
        val kept = streams.indices.filter { i ->
            val fact = facts[i]
            SourceRules.passes(f, fact.resolution.value, fact.visualTags, sizes[i], fact.quality)
        }
        val sort = pageSort
        val ordered = if (sort != null && sort.bySize) {
            SourceRules.bySize(kept, largestFirst = sort == SourceSort.LARGEST) { sizes[it] }
        } else kept
        return ordered.map(streams::get)
    }

    /** The best link for this box and screen among [shown]: Arc's best quality order over what the screen shows as is. */
    fun bestForScreen(
        shown: List<Stream>,
        preferences: DebridStreamPreferences?,
        screen: DeviceScreen,
        keyOf: (Stream) -> String
    ): Stream? {
        if (shown.isEmpty()) return null
        val fitting = shown.filter { stream ->
            val fact = factsOf(stream, preferences, keyOf)
            !SourceRules.lowQuality(fact.quality) && SourceRules.fitsScreen(screen, fact.resolution.value, fact.visualTags)
        }
        return StreamListOrder.firstShown(fitting.ifEmpty { shown }, preferences, StreamListSort.BEST_QUALITY_FIRST)
    }

    /** "4K · Dolby Vision · 18.4 GB" for the link the button would play. */
    fun describe(stream: Stream, preferences: DebridStreamPreferences?, keyOf: (Stream) -> String): String {
        val fact = factsOf(stream, preferences, keyOf)
        val res = when (SourceRules.res(fact.resolution.value)) {
            ResBucket.UHD -> "4K"
            ResBucket.FHD -> "1080p"
            ResBucket.HD_OR_LOWER -> fact.resolution.label
            null -> null
        }
        val hdr = when (SourceRules.hdr(fact.visualTags)) {
            HdrBucket.DV -> "Dolby Vision"
            HdrBucket.HDR -> "HDR"
            HdrBucket.SDR -> null
        }
        val size = sizeOf(stream, fact)?.takeIf { it > 0 }?.let { "%.1f GB".format(java.util.Locale.US, it.toDouble() / SourceRules.GB) }
        return listOfNotNull(res, hdr, size).joinToString(" · ")
    }

    private fun factsOf(stream: Stream, preferences: DebridStreamPreferences?, keyOf: (Stream) -> String): DirectDebridStreamFilter.StreamFacts {
        val effective = preferences ?: DEFAULT_PREFERENCES
        synchronized(factsCache) {
            if (factsFor != effective) {
                factsCache.clear()
                factsFor = effective
            }
            return factsCache.getOrPut(keyOf(stream)) { DirectDebridStreamFilter.factsFor(stream, effective) }
        }
    }

    private fun saveIfRemembered() {
        if (!_state.value.rememberForAll) return
        val edit = prefs.edit()
        // Arc's three orders are remembered in Settings by the view model (auto play follows them there); the
        // size orders only here.
        val sort = pageSort
        if (sort != null && sort.bySize) edit.putString(KEY_SORT, sort.name) else edit.remove(KEY_SORT)
        edit.putString(KEY_FILTERS, encode(_state.value.filters)).apply()
    }

    private fun loadSort(): SourceSort? = if (!enabled) null else prefs.getString(KEY_SORT, null)
        ?.let { name -> SourceSort.entries.firstOrNull { it.name == name } }
        ?.takeIf { it.bySize }

    private fun loadFilters(): SourceFilters =
        if (!enabled) SourceFilters() else prefs.getString(KEY_FILTERS, null)?.let(::decode) ?: SourceFilters()

    companion object {
        private const val KEY_SORT = "sort"
        private const val KEY_FILTERS = "filters"
        private const val KEY_REMEMBER = "remember_for_all"
        private const val KEY_ENABLED = "bar_enabled"

        fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, true)

        fun setEnabled(context: Context, on: Boolean) {
            prefs(context).edit().putBoolean(KEY_ENABLED, on).apply()
        }
        private val DEFAULT_PREFERENCES = DebridStreamPreferences()

        fun prefs(context: Context): SharedPreferences =
            context.getSharedPreferences("asafnuvio_source_sort", Context.MODE_PRIVATE)

        internal fun encode(f: SourceFilters): String = listOf(
            f.resolutions.joinToString(",") { it.name },
            f.hdr.joinToString(",") { it.name },
            f.maxSizeGb?.toString().orEmpty(),
            if (f.hideLowQuality) "1" else ""
        ).joinToString(";")

        internal fun decode(text: String): SourceFilters = runCatching {
            val parts = text.split(';')
            fun <E : Enum<E>> set(part: String?, all: Array<E>): Set<E> =
                part.orEmpty().split(',').mapNotNull { name -> all.firstOrNull { it.name == name } }.toSet()
            SourceFilters(
                resolutions = set(parts.getOrNull(0), ResBucket.entries.toTypedArray()),
                hdr = set(parts.getOrNull(1), HdrBucket.entries.toTypedArray()),
                maxSizeGb = parts.getOrNull(2)?.toIntOrNull()?.takeIf { it in SourceFilters.SIZE_STEPS },
                hideLowQuality = parts.getOrNull(3) == "1"
            )
        }.getOrDefault(SourceFilters())
    }
}
