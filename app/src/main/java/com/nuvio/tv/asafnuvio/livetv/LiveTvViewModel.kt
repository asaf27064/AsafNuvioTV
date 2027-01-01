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

    /** Where the focus returns to: the channel played last, here or by moving between channels in the player. */
    fun last(): String? = LiveTv.last(context)

    init {
        viewModelScope.launch {
            addons.getInstalledAddons().map(LiveTv::tabs).distinctUntilChanged { a, b -> a.map { it.key } == b.map { it.key } }.collect { tabs ->
                _state.update { it.copy(tabs = tabs) }
                val keep = tabs.firstOrNull { it.key == _state.value.tab?.key }
                if (keep == null) tabs.firstOrNull()?.let(::choose) ?: _state.update { it.copy(tab = null, channels = emptyList()) }
            }
        }
    }

    fun choose(tab: LiveTab) {
        if (_state.value.tab?.key == tab.key && _state.value.channels != null) return
        _state.update { it.copy(tab = tab, channels = null, failed = null) }
        load(tab)
    }

    /** Coming back to the page: what is on may have changed. The shown list stays until the new one is here. */
    fun refresh() { _state.value.takeIf { it.channels != null }?.tab?.let(::load) }

    private fun load(tab: LiveTab) {
        loading?.cancel()
        loading = viewModelScope.launch {
            val found = LinkedHashMap<String, LiveChannel>()
            var skip = 0
            while (found.size < MOST) {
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
                    page = row
                    row.items.forEach { found[it.id] = LiveTv.channel(it, tab.addon) }
                }
                val got = page ?: break
                skip += got.items.size
                if (!got.supportsSkip || !got.hasMore || found.size == before) break
            }
            _state.update { if (it.tab?.key != tab.key || (found.isEmpty() && !it.channels.isNullOrEmpty())) it else it.copy(channels = found.values.toList()) }
        }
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
