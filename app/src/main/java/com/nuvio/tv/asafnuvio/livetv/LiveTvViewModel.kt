package com.nuvio.tv.asafnuvio.livetv

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.CatalogRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class LiveTvState(
    val tabs: List<LiveTab> = emptyList(),
    val tab: LiveTab? = null,
    /** Null while they load. */
    val channels: List<LiveChannel>? = null,
    /** The channel being opened, and the last one that could not be. */
    val opening: String? = null,
    val failed: String? = null
)

@HiltViewModel
class LiveTvViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    addons: AddonRepository,
    private val catalogs: CatalogRepository
) : ViewModel() {
    private val _state = MutableStateFlow(LiveTvState())
    val state: StateFlow<LiveTvState> = _state
    private var loading: Job? = null
    private var open: Job? = null
    private var all: List<LiveTab> = emptyList()
    /** Catalogs that answered with no channels: left off the page until it is opened again. */
    private val empty = mutableSetOf<String>()
    private var chosenByUser = false
    private var checking: Job? = null
    /** The ids in each of AsafNuvio's own lists, so that no other tab shows the same channel again. */
    private val ownIds = mutableMapOf<String, Set<String>>()

    /** Where the focus returns to: the channel played last, here or by moving between channels in the player. */
    fun last(): String? = LiveTv.last(context)

    init {
        viewModelScope.launch {
            addons.getInstalledAddons().map(LiveTv::tabs).distinctUntilChanged { a, b -> a.map { it.key } == b.map { it.key } }.collect { tabs ->
                all = tabs
                showTabs()
                if (tabs.none { it.source == _state.value.tab?.source }) openFirst()
            }
        }
    }

    private fun showTabs() = _state.update { it.copy(tabs = all.filter { tab -> tab.source !in empty }) }

    private fun openFirst() {
        val first = all.firstOrNull { it.source !in empty }
        if (first != null) show(first) else _state.update { it.copy(tab = null, channels = emptyList()) }
    }

    fun choose(tab: LiveTab) {
        chosenByUser = true
        show(tab)
    }

    private fun show(tab: LiveTab) {
        if (_state.value.tab?.key == tab.key && _state.value.channels != null) return
        _state.update { it.copy(tab = tab, channels = null, failed = null) }
        load(tab)
    }

    /** Coming back to the page: what is on may have changed. The shown list stays until the new one is here. */
    fun refresh() {
        val now = _state.value
        if (now.channels == null) return
        // Nothing was found last time, perhaps for want of a connection: everything is asked again.
        now.tab?.let(::load) ?: run { empty.clear(); showTabs(); openFirst() }
    }

    private fun load(tab: LiveTab) {
        loading?.cancel()
        loading = viewModelScope.launch {
            val found = withoutTwins(tab, fetch(tab).orEmpty())
            if (found.isEmpty() && tab.genre == null && !chosenByUser && _state.value.channels.isNullOrEmpty()) {
                // Nothing in the catalog the page opened on: on to the next one.
                empty += tab.source
                showTabs()
                openFirst()
                return@launch
            }
            _state.update { if (it.tab?.key != tab.key || (found.isEmpty() && !it.channels.isNullOrEmpty())) it else it.copy(channels = found) }
            if (found.isNotEmpty() && checking == null) checking = viewModelScope.launch { leaveOutEmpty() }
        }
    }

    /** Once a page: a list with nothing of its own gets no tab. One that did not answer keeps its tab. */
    private suspend fun leaveOutEmpty() {
        for (tab in all) {
            if (LiveTv.isOwn(tab) || tab.source in empty || _state.value.tab?.source == tab.source) continue
            val first = fetch(tab, 1) ?: continue
            if (withoutTwins(tab, first).isNotEmpty()) continue
            if (first.isNotEmpty() && withoutTwins(tab, fetch(tab) ?: continue).isNotEmpty()) continue
            if (_state.value.tab?.source == tab.source) continue
            empty += tab.source
            showTabs()
        }
    }

    /** Null when the add-on did not answer. */
    private suspend fun fetch(tab: LiveTab, most: Int = MOST): List<LiveChannel>? {
        var answered = false
        val found = LinkedHashMap<String, LiveChannel>()
        var skip = 0
        while (found.size < most) {
            val before = found.size
            var page: CatalogRow? = null
            catalogs.getCatalog(
                addonBaseUrl = tab.addon.baseUrl, addonId = tab.addon.id, addonName = tab.addon.displayName,
                catalogId = tab.catalog.id, catalogName = tab.catalog.name, type = tab.catalog.apiType, skip = skip,
                extraArgs = tab.genre?.let { mapOf("genre" to it) }.orEmpty(),
                supportsSkip = tab.catalog.extra.any { it.name.equals("skip", ignoreCase = true) }
            ).collect { answer ->
                // A saved answer may come first and the fresh one after it.
                val row = (answer as? NetworkResult.Success)?.data ?: return@collect
                answered = true
                page = row
                row.items.forEach { found[it.id] = LiveTv.channel(it, tab.addon) }
            }
            val got = page ?: break
            skip += got.items.size
            if (!got.supportsSkip || !got.hasMore || found.size == before) break
        }
        if (!answered) return null
        if (tab.genre == null && found.isNotEmpty() && LiveTv.isOwn(tab)) ownIds[tab.source] = found.keys.toSet()
        return found.values.toList()
    }

    private suspend fun withoutTwins(tab: LiveTab, channels: List<LiveChannel>): List<LiveChannel> {
        if (LiveTv.isOwn(tab) || channels.isEmpty()) return channels
        all.filter { LiveTv.isOwn(it) && it.source !in ownIds }.forEach { fetch(it) }
        return LiveTv.withoutTwins(channels, ownIds.values.flatten().toSet())
    }

    fun play(channel: LiveChannel, onRoute: (String) -> Unit) {
        if (_state.value.opening != null) return
        val list = _state.value.channels.orEmpty()
        _state.update { it.copy(opening = channel.id, failed = null) }
        open = viewModelScope.launch {
            val route = try { LiveTv.route(context, channel) } finally { _state.update { it.copy(opening = null) } }
            if (route == null) _state.update { it.copy(failed = channel.id) }
            else { LiveZap.begin(list); onRoute(route) }
        }
    }

    /** Back while a channel is being opened. */
    fun cancelOpening() { open?.cancel() }

    private companion object { const val MOST = 1000 }
}
