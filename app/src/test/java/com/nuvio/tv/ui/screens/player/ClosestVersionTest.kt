package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.asafnuvio.HdrBucket
import com.nuvio.tv.domain.model.DebridStreamQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClosestVersionTest {
    private fun facts(
        height: Int? = 1080,
        quality: DebridStreamQuality = DebridStreamQuality.WEB_DL,
        group: String = "NTb",
        hdr: HdrBucket = HdrBucket.SDR,
        encode: String? = "AVC",
        size: Long? = 2_000_000_000L,
        file: String = "Show.S01E01.1080p.AMZN.WEB-DL.DDP5.1.H.264-NTb.mkv",
        sameSource: Boolean = true
    ) = ClosestVersion.Facts(height, quality, group, hdr, encode, emptySet(), size, ClosestVersion.words(file), sameSource)

    private val watching = facts()

    @Test
    fun `the same group with a site tag is the same version`() {
        val list = listOf(
            facts(group = "FLUX", file = "Show.S01E02.1080p.WEB-DL.DDP5.1.H.264-FLUX.mkv"),
            facts(group = "NTb[TGx]", file = "Show.S01E02.REPACK.1080p.AMZN.WEB-DL.DDP5.1.H.264-NTb[TGx].mkv")
        )
        val pick = ClosestVersion.pick(watching, list)!!
        assertEquals(1, pick.index)
        assertEquals(true, pick.same)
    }

    @Test
    fun `another resolution is never picked`() {
        val list = listOf(facts(height = 2160, file = "Show.S01E02.2160p.AMZN.WEB-DL.DDP5.1.H.265-NTb.mkv"))
        assertNull(ClosestVersion.pick(watching, list))
    }

    @Test
    fun `another group is offered but marked not the same`() {
        val list = listOf(
            facts(group = "FLUX", quality = DebridStreamQuality.WEBRIP),
            facts(group = "SuccessfulCrab")
        )
        val pick = ClosestVersion.pick(watching, list)!!
        assertEquals(1, pick.index)
        assertEquals(false, pick.same)
        assertEquals(listOf(ClosestVersion.Diff.GROUP), pick.differs)
    }

    @Test
    fun `the same group in HDR says HDR differs`() {
        val pick = ClosestVersion.pick(watching, listOf(facts(hdr = HdrBucket.HDR)))!!
        assertEquals(false, pick.same)
        assertEquals(listOf(ClosestVersion.Diff.HDR), pick.differs)
    }

    @Test
    fun `without a group the closest source, HDR and codec win`() {
        val noGroup = facts(group = "")
        val list = listOf(
            facts(group = "", quality = DebridStreamQuality.WEBRIP),
            facts(group = "", encode = "HEVC"),
            facts(group = "")
        )
        val pick = ClosestVersion.pick(noGroup, list)!!
        assertEquals(2, pick.index)
        assertEquals(emptyList<ClosestVersion.Diff>(), pick.differs)
    }

    @Test
    fun `among the same group the closer one wins`() {
        val list = listOf(
            facts(hdr = HdrBucket.HDR, file = "Show.S01E02.1080p.WEB-DL.HDR.H.264-NTb.mkv"),
            facts(sameSource = false),
            facts(size = 2_100_000_000L),
            facts(size = 6_000_000_000L)
        )
        assertEquals(2, ClosestVersion.pick(watching, list)!!.index)
    }

    @Test
    fun `the line says what they share`() {
        val chosen = facts(group = "NTb[TGx]")
        assertEquals("1080p · WEB-DL · NTb", ClosestVersion.shared(watching, chosen))
        val dv = facts(height = 2160, hdr = HdrBucket.DV)
        assertEquals("4K · WEB-DL · Dolby Vision · NTb", ClosestVersion.shared(dv, dv))
    }

    @Test
    fun `episode numbers are not version words`() {
        assertEquals(setOf("show", "web", "dl", "ntb", "mkv"), ClosestVersion.words("Show.S01E02.WEB-DL-NTb.mkv"))
    }
}
