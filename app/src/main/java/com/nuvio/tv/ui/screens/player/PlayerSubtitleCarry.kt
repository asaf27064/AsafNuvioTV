package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.domain.model.Subtitle

/*
 * AsafNuvio TV (Asaf, 2026-12-18): after a long pause the player rebuilds the same file (a fresh link for an expired
 * one, or the decoder given back while the app was away). Each rebuild used to forget the subtitles and ask the add-ons
 * again from nothing, and when that one ask failed or came late (rarely) the episode went on with no Hebrew until the
 * source was chosen again. Now the same file keeps the list it had and the subtitle that was on: the add-ons are still
 * asked, their answer comes first, and the earlier rows only fill what is missing from it.
 */
internal data class SubtitleCarry(val videoId: String?, val streamKey: String?, val list: List<Subtitle>, val chosen: Subtitle?)

/** Keeps the subtitles of the file on screen for the rebuild that follows. Nothing is kept without a list. */
internal fun PlayerRuntimeController.carrySubtitlesForRebuild(streamKey: String?) {
    val state = _uiState.value
    subtitleCarry = state.addonSubtitles.takeIf { it.isNotEmpty() }?.let { list ->
        SubtitleCarry(currentVideoId, streamKey, list, state.selectedAddonSubtitle)
    }
}

/**
 * Called as the rebuilt playback resets its subtitles: the subtitle that was on is restored once the list is in, the
 * way a remembered subtitle is. A carry for another episode or another file is dropped.
 */
internal fun PlayerRuntimeController.applySubtitleCarryOnRebuild(streamKey: String?) {
    val carry = subtitleCarry ?: return
    if (carry.videoId != currentVideoId || carry.streamKey != streamKey) {
        subtitleCarry = null
        return
    }
    val chosen = carry.chosen ?: return
    subtitleAddonRestoredByPersistedPreference = true
    pendingRestoredAddonSubtitle = chosen
}

/** The add-ons' answer first, then the earlier rows it lacks (by address). Used once. */
internal fun PlayerRuntimeController.withCarriedSubtitles(fetched: List<Subtitle>): List<Subtitle> {
    val carry = subtitleCarry ?: return fetched
    subtitleCarry = null
    if (carry.videoId != currentVideoId) return fetched
    val have = fetched.mapTo(HashSet()) { it.url }
    val added = carry.list.filter { it.url !in have }
    queuePlaybackRawEventLine("SUBTITLE_CARRY fetched=${fetched.size} kept=${added.size} chosen=${carry.chosen?.lang ?: "none"}")
    return fetched + added
}
