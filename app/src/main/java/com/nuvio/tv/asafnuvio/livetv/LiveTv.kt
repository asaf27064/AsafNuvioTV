package com.nuvio.tv.asafnuvio.livetv

import android.content.Context
import androidx.compose.runtime.Immutable
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.AddonCatalogCollectionSource
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.Collection
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.enabledAddons
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.StreamRepository
import com.nuvio.tv.ui.navigation.Screen
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** AsafNuvio: the live channels of every installed add-on on one page, and moving between them while one plays. */
@Immutable
data class LiveChannel(
    val id: String,
    val type: String,
    val name: String,
    val card: String?,
    val backdrop: String?,
    val logo: String?,
    val group: String?,
    val description: String?,
    val addon: Addon
)

/** One live catalog of an add-on, with the group chosen in it (null for all). */
@Immutable
data class LiveTab(val addon: Addon, val catalog: CatalogDescriptor, val genre: String?) {
    val source: String get() = "${addon.baseUrl}|${catalog.apiType}|${catalog.id}"
    val key: String get() = "$source|${genre.orEmpty()}"
    val groups: List<String> get() = catalog.extra.firstOrNull { it.name.equals("genre", ignoreCase = true) }?.options.orEmpty().distinct().takeIf { it.size > 1 }.orEmpty()
}

/** What is on, read from the times an add-on writes in the channel's text ("בשידור: 21:52 הבאר · 22:17 חדשות"). */
internal object LiveSchedule {
    data class Slot(val minute: Int, val title: String) {
        val clock: String get() = "%02d:%02d".format(java.util.Locale.ROOT, minute / 60, minute % 60)
    }
    data class OnAir(val now: Slot?, val next: List<Slot>, val part: Float?)

    private val TIMED = Regex("""(?:^|\s)([01]?\d|2[0-3]):([0-5]\d)\s+(\S.*)$""")
    private const val DAY = 24 * 60

    fun slots(text: String?): List<Slot> = text?.lineSequence()?.map { line ->
        line.split(" · ").mapNotNull { part ->
            TIMED.find(part)?.let { Slot(it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt(), it.groupValues[3].trim()) }
        }
    }?.firstOrNull { it.isNotEmpty() }.orEmpty()

    /** [minute] of the day now. The list is in order and may cross midnight. */
    fun onAir(slots: List<Slot>, minute: Int): OnAir {
        if (slots.isEmpty()) return OnAir(null, emptyList(), null)
        var away = Math.floorMod(slots[0].minute - minute, DAY).let { if (it > DAY / 2) it - DAY else it }
        val distance = ArrayList<Int>(slots.size).apply { add(away) }
        for (i in 1 until slots.size) {
            away += Math.floorMod(slots[i].minute - slots[i - 1].minute, DAY)
            distance.add(away)
        }
        val at = distance.indexOfLast { it <= 0 }
        val end = distance.getOrNull(at + 1)
        val part = if (at >= 0 && end != null && end > distance[at]) -distance[at].toFloat() / (end - distance[at]) else null
        return OnAir(slots.getOrNull(at), slots.drop(at + 1), part)
    }

    /** The guide's clock is Israel's, wherever the TV is. */
    fun minuteNow(): Int = java.time.LocalTime.now(java.time.ZoneId.of("Asia/Jerusalem")).let { it.hour * 60 + it.minute }
}

object LiveTv {
    const val ROUTE = "asafnuvio_live"
    private val TYPES = setOf("tv", "channel")
    private const val PREFS = "asafnuvio"
    private val OWN_ADDONS = setOf("me.asafnuvio.live", "me.asafnuvio.live.en")
    private const val KIDS_ADDON = "me.asafnuvio.kids-il"
    private const val OWN_ID = "asafnuvio-live:"

    /** Channels of the build's "Israeli channels" add-on that stand in AsafNuvio's own lists too, by their id there. Each pair was
     * compared by its picture (2027-01-02); i24 in English is not one: ours did not open. */
    private val TWINS = mapOf(
        "il_kanTV_04" to "kan-11",
        "il_makoTV_01" to "keshet-12",
        "il_reshetTV_01" to "channel-13-israel",
        "il_14TV_01" to "now-14",
        "il_kanTV_05" to "kan-educational",
        "il_kan_TV_06" to "knesset-channel",
        "il_24_01" to "channel-24-israel",
        "il_24newsHeb_01" to "i24news-hebrew",
        "il_9TV_01" to "channel-9-israel",
        "il_10_live_01" to "economy-channel",
        "il_16TV_01" to "channel-16",
        "il_makoTV_erets" to "eretz-nehederet",
        "il_makoTV_savri" to "savri-maranan",
        "il_makoTV_comedy" to "freetv-comedy",
        "il_makoTV_drama" to "freetv-drama",
        "il_makoTV_music" to "freetv-music",
        "il_makoTV_food" to "freetv-food",
        "il_13comedy_01" to "comedy-channel",
        "il_13nofesh_01" to "vacation-channel",
        "il_13reality_01" to "reality-channel"
    )
    private const val KEY_SHOWN = "live_page"
    private const val KEY_LAST = "live_last"

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun liveAddons(): AddonRepository
        fun liveStreams(): StreamRepository
    }

    private fun deps(context: Context): Deps? =
        runCatching { EntryPointAccessors.fromApplication(context.applicationContext, Deps::class.java) }.getOrNull()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    internal fun isLive(catalog: CatalogDescriptor): Boolean =
        catalog.apiType.lowercase() in TYPES && !catalog.isSearchOnlyCatalog() && !catalog.hasRequiredExtraWithoutDefault()

    /** The live catalogs of the profile's add-ons, in their order; AsafNuvio's own channels stand first.
     * A list one add-on passes on from another is left out while the other one is here itself. */
    internal fun tabs(addons: List<Addon>): List<LiveTab> = addons.enabledAddons()
        .sortedBy { if (it.id in OWN_ADDONS) 0 else 1 }
        .flatMap { addon -> addon.catalogs.filter(::isLive).map { LiveTab(addon, it, null) } }
        .distinctBy { it.key }
        .let { all ->
            val copies = all.mapTo(HashSet()) { copyId(it.addon.id, it.catalog) }
            all.filterNot { it.catalog.id in copies }
        }

    /** The id under which AIOMetadata passes on another add-on's catalog ("custom.org_name.tv.list"). */
    private fun copyId(addonId: String, catalog: CatalogDescriptor): String =
        "custom.${addonId.replace('.', '_')}.${catalog.apiType}.${catalog.id}"

    internal fun channel(item: MetaPreview, addon: Addon) = LiveChannel(
        id = item.id, type = item.apiType, name = item.name, card = item.poster ?: item.logo, backdrop = item.background,
        logo = item.logo, group = item.genres.firstOrNull(), description = item.description, addon = addon
    )

    // ---- each channel in one place (Asaf, 2027-01-02)

    internal fun isOwn(tab: LiveTab): Boolean = tab.addon.id in OWN_ADDONS

    /** Another add-on's list without the channels AsafNuvio's own lists hold at the moment ([own]: their ids). */
    internal fun withoutTwins(channels: List<LiveChannel>, own: Set<String>): List<LiveChannel> =
        channels.filter { it.id !in own && TWINS[it.id]?.let { twin -> OWN_ID + twin in own } != true }

    /**
     * Home's collections while the page is on: without the build's tiles that only open live channels, and without a
     * row that held nothing else. Collections with other add-ons' channels are the viewer's own and stay.
     */
    fun offHome(collections: List<Collection>, pageOn: Boolean): List<Collection> {
        if (!pageOn) return collections
        return collections.mapNotNull { collection ->
            val folders = collection.folders.filterNot { folder ->
                folder.sources.isNotEmpty() && folder.sources.all { source ->
                    source is AddonCatalogCollectionSource && source.type.lowercase() in TYPES &&
                        (source.addonId in OWN_ADDONS || source.addonId == KIDS_ADDON)
                }
            }
            when {
                folders.size == collection.folders.size -> collection
                folders.isEmpty() -> null
                else -> collection.copy(folders = folders)
            }
        }
    }

    // ---- in the menu

    private val shown = MutableStateFlow<Boolean?>(null)

    fun chosen(context: Context): StateFlow<Boolean?> {
        if (shown.value == null) shown.value = prefs(context).getBoolean(KEY_SHOWN, true)
        return shown
    }

    fun set(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOWN, value).apply()
        shown.value = value
    }

    /** The page is in the menu while it is switched on and the profile has an add-on with live channels. */
    fun inMenu(context: Context): Flow<Boolean> {
        val deps = deps(context) ?: return flowOf(false)
        return combine(chosen(context), deps.liveAddons().getInstalledAddons()) { wanted, addons ->
            wanted == true && addons.enabledAddons().any { addon -> addon.catalogs.any(::isLive) }
        }.distinctUntilChanged()
    }

    // ---- playing

    fun last(context: Context): String? = prefs(context).getString(KEY_LAST, null)

    /** The player's route for the channel's first stream; null when it has none now. */
    suspend fun route(context: Context, channel: LiveChannel): String? {
        val streams = deps(context)?.liveStreams() ?: return null
        val answer = withTimeoutOrNull(15_000L) { streams.getStreamsFromAddon(channel.addon, channel.type, channel.id) }
        val stream = (answer as? NetworkResult.Success)?.data?.firstOrNull { !it.isExternal() && !it.getStreamUrl().isNullOrBlank() } ?: return null
        prefs(context).edit().putString(KEY_LAST, channel.id).apply()
        return Screen.Player.createRoute(
            streamUrl = stream.getStreamUrl().orEmpty(),
            title = channel.name,
            streamName = stream.name ?: channel.name,
            headers = stream.behaviorHints?.proxyHeaders?.request,
            contentId = channel.id,
            contentType = channel.type,
            contentName = channel.name,
            poster = channel.card,
            backdrop = channel.backdrop,
            logo = channel.logo,
            videoId = channel.id,
            startFromBeginning = true,
            addonName = stream.addonName,
            addonLogo = stream.addonLogo,
            streamDescription = stream.description ?: stream.title
        )
    }
}

/** Up, Down and the channel keys while a channel opened from the page plays. */
object LiveZap {
    @Immutable
    data class Banner(val channel: LiveChannel, val number: Int, val failed: Boolean = false)

    private const val SETTLE_MS = 700L
    private const val BANNER_MS = 4_000L
    private val scope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    private var channels: List<LiveChannel> = emptyList()
    private var aimed: Int? = null
    private var job: Job? = null
    private val _banner = MutableStateFlow<Banner?>(null)
    private val _tune = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val banner: StateFlow<Banner?> = _banner
    val tune: SharedFlow<String> = _tune

    /** The list to move in: the tab the channel was opened from. */
    fun begin(list: List<LiveChannel>) {
        job?.cancel()
        aimed = null
        _banner.value = null
        channels = list
    }

    /** Whether [id] is one of the channels of the page it was opened from, with others to move to. */
    fun plays(id: String?): Boolean = id != null && channels.size > 1 && channels.any { it.id == id }

    /** The channel [step] places from [from] in a list of [size], round its ends. */
    internal fun place(from: Int, step: Int, size: Int): Int = Math.floorMod(from + step, size)

    fun step(context: Context, playingId: String?, up: Boolean) {
        if (!plays(playingId)) return
        val from = aimed ?: channels.indexOfFirst { it.id == playingId }
        val to = place(from, if (up) 1 else -1, channels.size)
        val channel = channels[to]
        aimed = to
        _banner.value = Banner(channel, to + 1)
        job?.cancel()
        job = scope.launch {
            // Several quick presses pass over channels; only the one they end on is opened.
            delay(SETTLE_MS)
            val route = if (channel.id == playingId) null else LiveTv.route(context, channel)
            aimed = null
            if (route != null) _tune.tryEmit(route)
            else if (channel.id != playingId) _banner.value = Banner(channel, to + 1, failed = true)
            delay(BANNER_MS)
            _banner.value = null
        }
    }
}
