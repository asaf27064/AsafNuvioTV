package com.nuvio.tv.asafnuvio

import com.nuvio.tv.core.streamrules.StreamReader
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.screens.stream.StreamListView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoHdrListTest {
    private fun stream(name: String, addon: String = "Other") = Stream(
        name = name, title = null, description = null, url = "https://x.example/$name", ytId = null, infoHash = null,
        fileIdx = null, externalUrl = null, behaviorHints = null, addonName = addon, addonLogo = null
    )
    private fun regular(name: String) = NoHdrList.isRegular(StreamReader.read(stream(name)))

    @After
    fun off() = NoHdrList.set("tt1", NoHdrList.Mode.OFF)

    @Test
    fun `off, this title, always, off`() {
        assertEquals(NoHdrList.Mode.OFF, NoHdrList.mode("tt1:1:1"))
        assertTrue(NoHdrList.cycle("tt1:1:1"))
        assertEquals(NoHdrList.Mode.TITLE, NoHdrList.mode("tt1:1:1"))
        assertFalse(NoHdrList.cycle("tt1:1:1"))   // the list on screen is already the right one
        assertEquals(NoHdrList.Mode.ALWAYS, NoHdrList.mode("tt2"))
        assertTrue(NoHdrList.cycle("tt1:1:1"))
        assertEquals(NoHdrList.Mode.OFF, NoHdrList.mode("tt1:1:1"))
        assertEquals("", NoHdrList.keyPart("tt1"))
    }

    @Test
    fun `this title is the whole series and nothing else`() {
        NoHdrList.set("tt1:1:1", NoHdrList.Mode.TITLE)
        assertTrue(NoHdrList.isOn("tt1:4:12"))
        assertFalse(NoHdrList.isOn("tt12:1:1"))
        assertEquals("kitsu:5", NoHdrList.titleOf("kitsu:5:7"))
        assertEquals("tt0903747", NoHdrList.titleOf("tt0903747:1:1"))
    }

    @Test
    fun `an unmarked 4K disc file is not a regular one`() {
        assertTrue(regular("Dune.Part.Two.2024.2160p.AMZN.WEB-DL.DDP5.1.H.265-FLUX.mkv"))
        assertTrue(regular("Dune.Part.Two.2024.1080p.BluRay.REMUX.AVC.mkv"))
        assertTrue(regular("Film.2010.2160p.SDR.BluRay.x265.mkv"))
        assertFalse(regular("Film.2010.2160p.BluRay.REMUX.HEVC.mkv"))
        assertFalse(regular("Film.2010.2160p.WEB-DL.DV.H.265.mkv"))
        assertFalse(regular("Film.2010.2160p.WEB-DL.HDR10.H.265.mkv"))
    }

    @Test
    fun `other sources are filtered, the site's own no-HDR list is passed on`() {
        val hdr = "Film.2010.2160p.WEB-DL.HDR10.mkv"
        val plain = "Film.2010.1080p.WEB-DL.mkv"
        val groups = listOf(
            AddonStreams("Site", null, listOf(stream(hdr, "Site"))),
            AddonStreams("Other", null, listOf(stream(hdr), stream(plain))),
            AddonStreams("Only HDR", null, listOf(stream(hdr)))
        )
        val kept = NoHdrList.keep(groups, setOf("Site"))
        assertEquals(listOf("Site", "Other"), kept.map { it.addonName })
        assertEquals(listOf(plain), kept[1].streams.map { it.name })
    }

    @Test
    fun `the Filter button counts the choice, the list's own count does not`() {
        val on = StreamListView(noHdr = NoHdrList.Mode.ALWAYS)
        assertEquals(1 to 0, on.filterCount to on.visitFilterCount)
        assertEquals(0, StreamListView(noHdr = NoHdrList.Mode.OFF).filterCount)
        assertEquals(0, StreamListView().filterCount)
    }
}
