package com.nuvio.tv.ui.components

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.asafnuvio.telegram.TdClient
import com.nuvio.tv.asafnuvio.telegram.TelegramStreams
import com.nuvio.tv.core.build.AppFeaturePolicy
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.ratinglimit.RatingLimitGate
import com.nuvio.tv.core.streams.PlaybackAvailability
import com.nuvio.tv.core.usenet.UsenetSourceSettings
import com.nuvio.tv.data.local.PluginDataStore
import com.nuvio.tv.data.mediaserver.ServerRepository
import com.nuvio.tv.data.mediaserver.ServerStreams
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.MetaRepository
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

internal val LocalPlaybackAvailability = compositionLocalOf { PlaybackAvailability() }

@HiltViewModel
internal class PlaybackAvailabilityViewModel(
    addonRepository: AddonRepository,
    pluginDataStore: PluginDataStore,
    metaRepository: MetaRepository,
    usenetSettings: UsenetSourceSettings,
    serverRepository: ServerRepository,
    serverStreams: ServerStreams,
    private val profileManager: ProfileManager,
    private val ratingLimits: RatingLimitGate,
    builtInUsenet: Boolean,
    /** AsafNuvio TV: signed in to Telegram on this device, which is searched on play (TelegramStreams), as on the phone. */
    telegramSignedIn: Flow<Boolean> = flowOf(false)
) : ViewModel() {
    @Inject constructor(
        addonRepository: AddonRepository,
        pluginDataStore: PluginDataStore,
        metaRepository: MetaRepository,
        usenetSettings: UsenetSourceSettings,
        serverRepository: ServerRepository,
        serverStreams: ServerStreams,
        profileManager: ProfileManager,
        ratingLimits: RatingLimitGate,
        @ApplicationContext context: Context // AsafNuvio TV: only for the Telegram session
    ) : this(
        addonRepository, pluginDataStore, metaRepository, usenetSettings, serverRepository, serverStreams,
        profileManager, ratingLimits, com.nuvio.tv.core.usenet.BuiltInUsenet.available,
        TdClient.auth.map { TdClient.available() && TdClient.hasSession(context) }.distinctUntilChanged().flowOn(Dispatchers.IO)
    )

    private val enabledScrapers = if (AppFeaturePolicy.pluginsEnabled) {
        combine(
            pluginDataStore.scrapers,
            pluginDataStore.repositories,
            pluginDataStore.pluginsEnabled
        ) { scrapers, repos, enabled ->
            if (!enabled) return@combine emptyList()
            val repoIds = repos.mapTo(HashSet(repos.size)) { it.id }
            scrapers.filter { it.enabled && it.repositoryId in repoIds }
        }
    } else {
        flowOf(emptyList())
    }

    // Reading the settings decrypts them: keep it off the main thread, and only pass on changes.
    private val usenetReady = if (builtInUsenet) {
        usenetSettings.snapshots.map { (_, result) -> result.getOrNull()?.ready == true }
            .distinctUntilChanged().flowOn(Dispatchers.IO)
    } else {
        flowOf(false)
    }

    val availability = combine(
        addonRepository.getInstalledAddons(),
        enabledScrapers,
        serverRepository.uiState,
        // AsafNuvio TV: Telegram rides with the Usenet flag, as combine takes five flows.
        combine(usenetReady, telegramSignedIn) { usenet, telegram -> usenet to telegram },
        addonRepository.savedAddonCount()
    ) { addons, scrapers, servers, (usenet, telegram), savedAddons ->
        PlaybackAvailability(
            addons,
            scrapers,
            isLoaded = true,
            usenetReady = usenet,
            hasServers = servers.enabledConnections.isNotEmpty(),
            savedAddonCount = savedAddons,
            cachedMeta = metaRepository::getCachedMeta,
            // AsafNuvio TV: a title only Telegram can bring (no IMDb id, say) had its Play button off (a viewer, 2026-12-23).
            serverStreams = { type, videoId ->
                serverStreams.canServe(type, videoId) || (telegram && TelegramStreams.searches(videoId))
            }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlaybackAvailability())

    suspend fun sourceHelp(): SourceHelp = withContext(Dispatchers.IO) {
        SourceHelp.of(profileManager.activeProfile, ratingLimits.activeLimit() != null)
    }
}

/** Tells the viewer why a title can't play: with no source at all, where to add one. */
internal val LocalPlaybackUnavailable = staticCompositionLocalOf<() -> Unit> { {} }

@Composable
internal fun PlaybackAvailabilityProvider(
    onOpenAddons: () -> Unit,
    onOpenServers: () -> Unit,
    content: @Composable () -> Unit
) {
    val viewModel: PlaybackAvailabilityViewModel = hiltViewModel()
    val availability by viewModel.availability.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val asking = remember { mutableStateOf<SourceHelp?>(null) }
    val unavailable = remember(context, scope) {
        {
            if (viewModel.availability.value.hasNoSource) {
                scope.launch { asking.value = viewModel.sourceHelp() }
                Unit
            } else ArcNotice.makeText(context, R.string.playback_unavailable_message, Toast.LENGTH_SHORT).show()
        }
    }
    CompositionLocalProvider(
        LocalPlaybackAvailability provides availability,
        LocalPlaybackUnavailable provides unavailable,
        content = content
    )
    NoSourceHost(asking, onOpenAddons, onOpenServers)
}

internal fun PlaybackAvailability.canStream(item: ContinueWatchingItem): Boolean = when (item) {
    is ContinueWatchingItem.InProgress -> canStream(
        item.progress.contentType, item.progress.videoId, item.progress.contentId
    )
    is ContinueWatchingItem.NextUp -> canStream(
        item.info.contentType, item.info.videoId, item.info.contentId
    )
}
