package com.nuvio.tv.asafnuvio

import android.content.SharedPreferences
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBehaviorHints
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test

/** The link "Play the best" offers, on a real list's shape (one episode, 2026-12-29), for the screens people have. */
class PlayBestSubtitlesTest {
    private val prefs = mockk<SharedPreferences>(relaxed = true).also { every { it.getString(any(), any()) } returns null }

    private fun file(name: String, gb: Double, percent: Int?, embedded: Boolean = false) = Stream(
        "⚡ TB", null, name, "http://localhost/${name.hashCode()}", null, null, null, null,
        StreamBehaviorHints(null, null, null, null, videoSize = (gb * SourceRules.GB).toLong(), filename = name,
            subMatch = percent?.let { SubMatch(it, "Wizdom", embedded) }), "Example", null
    )

    private val list = listOf(
        file("Harbour.S08E06.FiNAL.MULTi.HDR.DV.2160p.WEB-DL.DDP5.1.Atmos.x265-GRP.mkv", 12.2, 64),
        file("Harbour S08E06 [10Bit DV] [2160p.WEB-DL.H265-FT] [ENG-Lektor PL].mkv", 3.1, 55),
        file("Harbour_S08E06 [10Bit DV-HDR QHD] [1440p.WEB-DL.H265-FT] [ENG-Lektor PL].mkv", 1.3, 34),
        file("Harbour.S08E06.2160p.TrueHD.Atmos.7.1.DV.HEVC.BluRay.REMUX-GRP.mkv", 54.8, 73, embedded = true),
        file("Harbour S08E06 1080p AMZN WEB-DL DD 5 1 H 264-GRP.mkv", 4.1, 75),
        file("Harbour.S08E06.1080p.BluRay.DTS5.1.x264-GRP.mkv", 16.6, 83),
        file("harbour.s08e06.1080p.bluray.DD5.1.x264-grp.mkv", 5.9, 100)
    )

    private fun best(screen: DeviceScreen, list: List<Stream> = this.list): String? {
        val view = SourceView(prefs)
        view.screen = screen
        view.runtimeSeconds = 78 * 60
        return view.bestForScreen(list, null) { it.url.orEmpty() }?.behaviorHints?.filename
    }

    @Test
    fun `on a Full HD screen the good file whose subtitles fit`() =
        assertEquals("harbour.s08e06.1080p.bluray.DD5.1.x264-grp.mkv", best(DeviceScreen(1080, dolbyVision = false, hdr = false)))

    @Test
    fun `a file nothing is known about comes after a fitting one and before one that has none`() {
        val screen = DeviceScreen(1080, dolbyVision = false, hdr = false)
        val unknown = file("Harbour.S08E06.1080p.WEB-DL.DD5.1.H.264-ONE.mkv", 4.0, null)
        fun other(percent: Int) = file("Harbour.S08E06.1080p.WEB-DL.DD5.1.H.264-TWO.mkv", 4.0, percent)
        assertEquals("Harbour.S08E06.1080p.WEB-DL.DD5.1.H.264-ONE.mkv", best(screen, listOf(other(0), unknown)))
        assertEquals("Harbour.S08E06.1080p.WEB-DL.DD5.1.H.264-TWO.mkv", best(screen, listOf(unknown, other(72))))
    }

    @Test
    fun `on a 4K screen the good 4K file, not the heavy remux and not the small one`() {
        val expected = "Harbour.S08E06.FiNAL.MULTi.HDR.DV.2160p.WEB-DL.DDP5.1.Atmos.x265-GRP.mkv"
        assertEquals(expected, best(DeviceScreen(2160, dolbyVision = true, hdr = true)))
        assertEquals(expected, best(DeviceScreen(2160, dolbyVision = false, hdr = true)))
    }
}
