package com.nuvio.tv.ui.screens.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PostPlayResetRulesTest {

    private val nextInfo = NextEpisodeInfo(
        videoId = "v1",
        season = 1,
        episode = 2,
        title = "Ep",
        thumbnail = null,
        overview = null,
        released = null,
        hasAired = true,
        unairedMessage = null,
    )

    @Test
    fun `ended playback does not reset while next episode autoplay search is active`() {
        val state = PlayerUiState(
            postPlayMode = PostPlayMode.AutoPlay(
                nextEpisode = nextInfo,
                searching = true,
            )
        )

        assertFalse(
            shouldResetPostPlayStateAfterPlaybackEnded(
                state = state,
                hasInFlightNextEpisodeAutoPlay = true
            )
        )
    }

    @Test
    fun `ended playback does not reset during next episode autoplay countdown`() {
        val state = PlayerUiState(
            postPlayMode = PostPlayMode.AutoPlay(
                nextEpisode = nextInfo,
                countdownSec = 2,
            )
        )

        assertFalse(
            shouldResetPostPlayStateAfterPlaybackEnded(
                state = state,
                hasInFlightNextEpisodeAutoPlay = true
            )
        )
    }

    @Test
    fun `ended playback resets when no post play flow is active`() {
        assertTrue(
            shouldResetPostPlayStateAfterPlaybackEnded(
                state = PlayerUiState(),
                hasInFlightNextEpisodeAutoPlay = false
            )
        )
    }

    @Test
    fun `ended playback does not reset while still watching prompt is active`() {
        assertFalse(
            shouldResetPostPlayStateAfterPlaybackEnded(
                state = PlayerUiState(
                    postPlayMode = PostPlayMode.StillWatching(nextEpisode = nextInfo)
                ),
                hasInFlightNextEpisodeAutoPlay = false
            )
        )
    }

    @Test
    fun `a cancelled next episode stays cancelled for that episode only`() {
        val state = PlayerUiState(
            currentVideoId = "v0",
            streamAutoPlayNextEpisodeEnabled = true,
            nextEpisodeStoppedAfter = "v0",
        )

        assertTrue(state.nextEpisodeStopped())
        assertFalse(state.copy(currentVideoId = "v1").nextEpisodeStopped())
        assertFalse(state.copy(nextEpisodeStoppedAfter = null).nextEpisodeStopped())
        // Without automatic play the end of the episode asks, as before.
        assertFalse(state.copy(streamAutoPlayNextEpisodeEnabled = false).nextEpisodeStopped())
    }

    @Test
    fun `as it comes the next episode starts by itself only from the source being watched`() {
        val settings = com.nuvio.tv.data.local.PlayerSettings()

        assertTrue(settings.streamAutoPlayNextEpisodeEnabled)
        assertTrue(NextEpisodeSource.sameSourceOnly(settings))
        // The same choice as a press on Next episode made before it started by itself.
        assertTrue(NextEpisodeSource.sameSourceOnly(settings.copy(streamAutoPlayNextEpisodeEnabled = false)))
    }

    @Test
    fun `the card offers to cancel only while the next episode is on its way`() {
        val card = PostPlayMode.AutoPlay(nextEpisode = nextInfo)

        assertFalse(card.isUnderWay)
        assertTrue(card.copy(searching = true).isUnderWay)
        assertTrue(card.copy(countdownSec = 3).isUnderWay)
    }
}
