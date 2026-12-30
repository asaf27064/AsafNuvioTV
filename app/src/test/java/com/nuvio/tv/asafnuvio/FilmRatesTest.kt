package com.nuvio.tv.asafnuvio

import com.nuvio.tv.core.sync.shouldExcludePreferenceFromProfileSettingsSync
import com.nuvio.tv.data.local.FrameRateMatchingMode
import com.nuvio.tv.data.local.PlayerSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilmRatesTest {
    @Test
    fun `a film fits its own rate and whole multiples of it`() {
        listOf(23.976f, 24f, 47.952f, 48f, 71.928f, 119.88f, 120f).forEach { assertTrue("$it", FilmRates.fits(it)) }
        listOf(0f, 25f, 29.97f, 30f, 50f, 59.94f, 60f, 100f, 144.5f).forEach { assertFalse("$it", FilmRates.fits(it)) }
    }

    @Test
    fun `asked only where it helps`() {
        assertTrue(FilmRates.worthAsking(60f, listOf(23.976f, 24f, 50f, 59.94f, 60f)))
        // Two rates, neither of them for films: the old check called this supported.
        assertFalse(FilmRates.worthAsking(60f, listOf(59.94f, 60f)))
        assertFalse(FilmRates.worthAsking(60f, listOf(60f)))
        assertFalse(FilmRates.worthAsking(120f, listOf(24f, 60f, 120f)))
    }

    @Test
    fun `a channel is not a series`() {
        assertTrue(FilmRates.isChannel("tv", null, null))
        assertTrue(FilmRates.isChannel("channel", null, null))
        assertFalse(FilmRates.isChannel("tv", 1, 2))
        assertFalse(FilmRates.isChannel("series", 1, 2))
        assertFalse(FilmRates.isChannel("movie", null, null))
        assertFalse(FilmRates.isChannel(null, null, null))
    }

    @Test
    fun `the defaults Asaf chose`() {
        val settings = PlayerSettings()
        assertEquals(FrameRateMatchingMode.OFF, settings.frameRateMatchingMode)
        assertTrue(settings.streamAutoPlayNextEpisodeEnabled)
        assertTrue(settings.stillWatchingEnabled)
        assertEquals(3, settings.stillWatchingEpisodeThreshold)
        assertFalse(settings.streamAutoPlayFallbackOnFailure)
    }

    @Test
    fun `what describes the screen stays on this device`() {
        listOf(
            "frame_rate_matching_mode", "asafnuvio_afr_films_only", "afr_settle_delay_seconds", "afr_allow_seamless_switch",
            "afr_allow_25_30_hz", "dim_hdr_overlays", "subtitle_hdr_style_enabled", "subtitle_hdr_text_color",
            "subtitle_hdr_brightness", "subtitle_hdr_dim_player_controls"
        ).forEach { assertTrue(it, shouldExcludePreferenceFromProfileSettingsSync("player_settings", it)) }
        assertFalse(shouldExcludePreferenceFromProfileSettingsSync("player_settings", "still_watching_enabled"))
    }
}
