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
import com.nuvio.tv.core.streamrules.StreamFlag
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
    BEST_MATCH(null),
    BEST_QUALITY(StreamListSort.BEST_QUALITY_FIRST),
    RESOLUTION_THEN_SIZE(StreamListSort.RESOLUTION_THEN_SIZE),
    LARGEST(null),
    SMALLEST(null);

    /** Ordered here, not by Arc: the best match and the two size orders. */
    val ownOrder: Boolean get() = arcSort == null
    val bySize: Boolean get() = this == LARGEST || this == SMALLEST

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

/** What the screen connected to this box shows: the highest resolution it lists, and its HDR kinds; and whether the box decodes AV1 in hardware. */
data class DeviceScreen(val maxHeight: Int, val dolbyVision: Boolean, val hdr: Boolean, val av1Hardware: Boolean = false) {
    companion object {
        val UNKNOWN = DeviceScreen(maxHeight = 2160, dolbyVision = true, hdr = true)

        /** The box's own decoder never changes, and listing the codecs is the slow part. */
        private val av1Hardware: Boolean by lazy { runCatching {
            android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                !info.isEncoder && info.supportedTypes.any { it.equals("video/av01", ignoreCase = true) } &&
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) info.isHardwareAccelerated
                    else !info.name.startsWith("OMX.google.", ignoreCase = true) && !info.name.startsWith("c2.android.", ignoreCase = true)
            }
        }.getOrDefault(false) }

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
            DeviceScreen(maxHeight = maxHeight, dolbyVision = dv, hdr = hdr, av1Hardware = av1Hardware)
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

    /**
     * "Best match", after the phone's Smart Streams score, for a TV box: a link that starts at once first, then the
     * sharpest picture the screen shows, an HDR kind the screen takes, a bitrate that suits the resolution, a codec
     * the box decodes in hardware, the release's source and audio. A cinema copy sinks. Higher is better.
     */
    fun matchScore(
        screen: DeviceScreen,
        startsAtOnce: Boolean,
        height: Int,
        tags: Collection<DebridStreamVisualTag>,
        quality: DebridStreamQuality,
        encode: com.nuvio.tv.domain.model.DebridStreamEncode,
        audio: Collection<com.nuvio.tv.domain.model.DebridStreamAudioTag>,
        sizeBytes: Long?,
        runtimeSeconds: Int,
        subs: SubMatch? = null
    ): Double {
        var score = if (startsAtOnce) 40.0 else 0.0

        val target = screen.maxHeight.coerceIn(720, 2160)
        score += if (height <= 0) 15.0 else 30.0 * minOf(height, target) / target
        // More lines than the screen shows: the box scales it down, and a heavier file buys nothing.
        if (height > target + 100) score -= 25.0

        val mbps = sizeBytes?.takeIf { it > 0 && runtimeSeconds > 0 }?.let { it * 8.0 / runtimeSeconds / 1_000_000.0 }
        val lines = if (height > 0) minOf(height, target) else target
        val (low, high) = when {
            lines <= 800 -> 1.5 to 5.0
            lines <= 1300 -> 4.0 to 12.0
            lines <= 1700 -> 6.0 to 25.0
            else -> 12.0 to 60.0
        }
        score += when {
            mbps == null -> 4.0
            mbps < low -> 10.0 * mbps / low
            mbps <= high -> 10.0
            else -> 10.0 - minOf(30.0, 10.0 * kotlin.math.log2(mbps / high))
        }

        score += when (encode) {
            com.nuvio.tv.domain.model.DebridStreamEncode.AV1 -> if (screen.av1Hardware) 6.0 else -40.0
            com.nuvio.tv.domain.model.DebridStreamEncode.HEVC -> 6.0
            com.nuvio.tv.domain.model.DebridStreamEncode.AVC -> 4.0
            com.nuvio.tv.domain.model.DebridStreamEncode.XVID, com.nuvio.tv.domain.model.DebridStreamEncode.DIVX -> -5.0
            com.nuvio.tv.domain.model.DebridStreamEncode.UNKNOWN -> 0.0
        }

        score += when (hdr(tags)) {
            HdrBucket.DV -> when {
                screen.dolbyVision -> 22.0
                screen.hdr && hasHdrFallback(tags) -> 14.0
                hasHdrFallback(tags) -> 0.0
                // Dolby Vision alone on a screen without it: the colours can come out wrong.
                else -> -20.0
            }
            HdrBucket.HDR -> if (screen.hdr) 14.0 else 0.0
            HdrBucket.SDR -> 0.0
        }

        score += when (quality) {
            DebridStreamQuality.BLURAY_REMUX, DebridStreamQuality.BLURAY, DebridStreamQuality.WEB_DL -> 6.0
            DebridStreamQuality.WEBRIP -> 3.0
            DebridStreamQuality.UNKNOWN -> 2.0
            else -> 1.0
        }
        val rich = setOf(
            com.nuvio.tv.domain.model.DebridStreamAudioTag.ATMOS, com.nuvio.tv.domain.model.DebridStreamAudioTag.TRUEHD,
            com.nuvio.tv.domain.model.DebridStreamAudioTag.DTS_X, com.nuvio.tv.domain.model.DebridStreamAudioTag.DTS_HD_MA,
            com.nuvio.tv.domain.model.DebridStreamAudioTag.DD_PLUS, com.nuvio.tv.domain.model.DebridStreamAudioTag.DD
        )
        score += when {
            audio.any { it in rich } -> 3.0
            audio.any { it != com.nuvio.tv.domain.model.DebridStreamAudioTag.UNKNOWN } -> 1.0
            else -> 0.0
        }

        // Between files much alike, the one whose Hebrew subtitles fit (Asaf, 2026-12-29). Never a reason for a file far
        // heavier than the resolution needs: a remux with subtitles inside would beat a good file that starts at once.
        // One nothing is known about is between the two: it may have them inside, so it is not taken for one without.
        if (mbps == null || mbps <= high) score += when (subs?.level) {
            null -> 3.0
            SubMatch.Level.GOOD -> 8.0
            SubMatch.Level.FAIR -> 5.0
            SubMatch.Level.LOW -> 0.0
        }

        if (lowQuality(quality)) score -= 100.0
        return score
    }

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

    /** For the best match: this box's screen, and how long the title runs (for the bitrate). Set by the view model. */
    @Volatile var screen: DeviceScreen = DeviceScreen.UNKNOWN
    @Volatile var runtimeSeconds: Int = 120 * 60

    private val factsCache = HashMap<String, DirectDebridStreamFilter.StreamFacts>()
    private var factsFor: DebridStreamPreferences? = null

    /** The sort chosen on this page, or remembered; null follows Settings (Arc's "Sort sources"). */
    var pageSort: SourceSort? = loadSort()
        private set

    private val _state = MutableStateFlow(State(pageSort ?: SourceSort.BUILD_ORDER, loadFilters(), prefs.getBoolean(KEY_REMEMBER, false)))
    val state: StateFlow<State> = _state.asStateFlow()

    val filters: SourceFilters get() = _state.value.filters

    /** Our part of the list is in use: our own order or a filter. Otherwise the list is exactly Arc's. */
    val active: Boolean get() = pageSort?.ownOrder == true || filters.active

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
        val ordered = when {
            sort == SourceSort.BEST_MATCH -> matchOrder(kept, { streams[it] }, { facts[it] }, { sizes[it] }, preferences)
            sort != null && sort.bySize -> SourceRules.bySize(kept, largestFirst = sort == SourceSort.LARGEST) { sizes[it] }
            else -> kept
        }
        return ordered.map(streams::get)
    }

    /**
     * Best match first; links the Quality rules exclude go last, not away (Arc drops them in its own orders).
     * Equal scores keep the build's order.
     */
    private fun <T> matchOrder(
        items: List<T>,
        stream: (T) -> Stream,
        fact: (T) -> DirectDebridStreamFilter.StreamFacts,
        size: (T) -> Long?,
        preferences: DebridStreamPreferences?
    ): List<T> {
        val effective = preferences ?: DEFAULT_PREFERENCES
        val screen = screen
        val runtime = runtimeSeconds
        val scored = items.map { item ->
            val f = fact(item)
            val kept = DirectDebridStreamFilter.passesExclusionFilters(f, effective)
            val score = SourceRules.matchScore(
                screen = screen,
                startsAtOnce = runCatching { com.nuvio.tv.core.player.StreamQualityRank.startsAtOnce(stream(item)) }.getOrDefault(false),
                height = f.resolution.value,
                tags = f.visualTags,
                quality = f.quality,
                encode = f.encode,
                audio = f.audioTags,
                sizeBytes = size(item),
                runtimeSeconds = runtime,
                subs = SubMatch.of(stream(item))
            )
            Triple(item, kept, score)
        }
        return scored.sortedWith(
            compareByDescending<Triple<T, Boolean, Double>> { it.second }
                .thenBy { runCatching { foreignDub(stream(it.first)) }.getOrDefault(false) }
                .thenByDescending { it.third }
        ).map { it.first }
    }

    /** The best link for this box and screen among [shown]: the top of the best match, the same link that order puts first. */
    fun bestForScreen(
        shown: List<Stream>,
        preferences: DebridStreamPreferences?,
        keyOf: (Stream) -> String
    ): Stream? {
        if (shown.isEmpty()) return null
        return matchOrder(
            shown,
            { it },
            { factsOf(it, preferences, keyOf) },
            { sizeOf(it, factsOf(it, preferences, keyOf)) },
            preferences
        ).firstOrNull()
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
        // best match and the size orders only here.
        val sort = pageSort
        if (sort != null && sort.ownOrder) edit.putString(KEY_SORT, sort.name) else edit.remove(KEY_SORT)
        edit.putString(KEY_FILTERS, encode(_state.value.filters)).apply()
    }

    private fun loadSort(): SourceSort? = if (!enabled) null else prefs.getString(KEY_SORT, null)
        ?.let { name -> SourceSort.entries.firstOrNull { it.name == name } }
        ?.takeIf { it.ownOrder }

    private fun loadFilters(): SourceFilters =
        if (!enabled) SourceFilters() else prefs.getString(KEY_FILTERS, null)?.let(::decode) ?: SourceFilters()

    companion object {
        private const val KEY_SORT = "sort"
        private const val KEY_FILTERS = "filters"
        private const val KEY_REMEMBER = "remember_for_all"
        private const val KEY_ENABLED = "bar_enabled"

        /** The bar's switch of the profile in use (Settings ← Playback). */
        /**
         * A link that says it is dubbed, with neither English nor Hebrew sound named and no second track: usually a dub into
         * some other language, so any other link goes before it (2026-12-26: "Avengers: Doomsday" was offered dubbed).
         */
        internal fun foreignDub(stream: Stream): Boolean {
            val traits = com.nuvio.tv.core.streamrules.StreamReader.read(stream)
            return StreamFlag.DUBBED in traits.flags && StreamFlag.MULTI !in traits.flags &&
                "en" !in traits.languages && !HEBREW_SOUND.containsMatchIn(DirectDebridStreamFilter.streamSearchText(stream))
        }

        private val HEBREW_SOUND = Regex("(^|[^a-z])(heb|hebrew|hebdub)([^a-z]|$)|עברית|מדובב|\uD83C\uDDEE\uD83C\uDDF1")

        fun isEnabled(context: Context): Boolean = prefs(context, activeProfile(context)).getBoolean(KEY_ENABLED, true)

        fun setEnabled(context: Context, on: Boolean) {
            prefs(context, activeProfile(context)).edit().putBoolean(KEY_ENABLED, on).apply()
        }
        private val DEFAULT_PREFERENCES = DebridStreamPreferences()

        @dagger.hilt.EntryPoint
        @dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
        interface Deps {
            fun profiles(): com.nuvio.tv.core.profile.ProfileManager
        }

        private fun activeProfile(context: Context): Int = runCatching {
            dagger.hilt.android.EntryPointAccessors.fromApplication(context.applicationContext, Deps::class.java)
                .profiles().activeProfileId.value
        }.getOrDefault(1)

        private const val LEGACY_FILE = "asafnuvio_source_sort"
        private const val KEY_MIGRATED = "from_device"

        /**
         * Each profile keeps its own sort, filters and switch (Asaf, 2026-12-14). Until then (an.65 to an.67) they
         * were one set for the whole device: a profile's first read takes a copy of that set, so nothing is lost.
         */
        fun prefs(context: Context, profileId: Int): SharedPreferences {
            val mine = context.getSharedPreferences("${LEGACY_FILE}_p$profileId", Context.MODE_PRIVATE)
            if (!mine.getBoolean(KEY_MIGRATED, false)) {
                val legacy = context.getSharedPreferences(LEGACY_FILE, Context.MODE_PRIVATE).all
                val edit = mine.edit()
                legacy.forEach { (key, value) ->
                    when (value) {
                        is Boolean -> edit.putBoolean(key, value)
                        is String -> edit.putString(key, value)
                        is Int -> edit.putInt(key, value)
                        is Long -> edit.putLong(key, value)
                    }
                }
                edit.putBoolean(KEY_MIGRATED, true).apply()
            }
            return mine
        }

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
