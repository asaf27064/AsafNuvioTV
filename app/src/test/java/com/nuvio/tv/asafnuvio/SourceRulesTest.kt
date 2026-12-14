package com.nuvio.tv.asafnuvio

import com.nuvio.tv.data.local.StreamListSort
import com.nuvio.tv.domain.model.DebridStreamQuality
import com.nuvio.tv.domain.model.DebridStreamVisualTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceRulesTest {
    private val gb = SourceRules.GB

    @Test
    fun `resolution buckets`() {
        assertEquals(ResBucket.UHD, SourceRules.res(2160))
        assertEquals(ResBucket.FHD, SourceRules.res(1080))
        assertEquals(ResBucket.FHD, SourceRules.res(1440))
        assertEquals(ResBucket.HD_OR_LOWER, SourceRules.res(720))
        assertNull(SourceRules.res(0))
    }

    @Test
    fun `hdr buckets put any Dolby Vision first`() {
        assertEquals(HdrBucket.DV, SourceRules.hdr(listOf(DebridStreamVisualTag.HDR_DV)))
        assertEquals(HdrBucket.DV, SourceRules.hdr(listOf(DebridStreamVisualTag.HDR10, DebridStreamVisualTag.DV)))
        assertEquals(HdrBucket.HDR, SourceRules.hdr(listOf(DebridStreamVisualTag.HDR10_PLUS)))
        assertEquals(HdrBucket.SDR, SourceRules.hdr(listOf(DebridStreamVisualTag.TEN_BIT)))
        assertEquals(HdrBucket.SDR, SourceRules.hdr(emptyList()))
    }

    @Test
    fun `no filters lets everything through`() {
        assertTrue(SourceRules.passes(SourceFilters(), 0, emptyList(), null, DebridStreamQuality.CAM))
        assertFalse(SourceFilters().active)
    }

    @Test
    fun `a resolution filter hides links with no resolution`() {
        val f = SourceFilters(resolutions = setOf(ResBucket.UHD))
        assertTrue(SourceRules.passes(f, 2160, emptyList(), null, DebridStreamQuality.WEB_DL))
        assertFalse(SourceRules.passes(f, 1080, emptyList(), null, DebridStreamQuality.WEB_DL))
        assertFalse(SourceRules.passes(f, 0, emptyList(), null, DebridStreamQuality.WEB_DL))
    }

    @Test
    fun `size filter keeps known sizes up to the limit`() {
        val f = SourceFilters(maxSizeGb = 10)
        assertTrue(SourceRules.passes(f, 1080, emptyList(), 10 * gb, DebridStreamQuality.WEB_DL))
        assertFalse(SourceRules.passes(f, 1080, emptyList(), 10 * gb + 1, DebridStreamQuality.WEB_DL))
        assertFalse(SourceRules.passes(f, 1080, emptyList(), null, DebridStreamQuality.WEB_DL))
    }

    @Test
    fun `hide low quality drops cinema copies only`() {
        val f = SourceFilters(hideLowQuality = true)
        assertFalse(SourceRules.passes(f, 1080, emptyList(), null, DebridStreamQuality.CAM))
        assertFalse(SourceRules.passes(f, 1080, emptyList(), null, DebridStreamQuality.TS))
        assertTrue(SourceRules.passes(f, 1080, emptyList(), null, DebridStreamQuality.WEB_DL))
        assertTrue(SourceRules.passes(f, 1080, emptyList(), null, DebridStreamQuality.UNKNOWN))
    }

    @Test
    fun `filters combine`() {
        val f = SourceFilters(resolutions = setOf(ResBucket.UHD), hdr = setOf(HdrBucket.DV))
        assertTrue(SourceRules.passes(f, 2160, listOf(DebridStreamVisualTag.DV), null, DebridStreamQuality.WEB_DL))
        assertFalse(SourceRules.passes(f, 2160, listOf(DebridStreamVisualTag.HDR10), null, DebridStreamQuality.WEB_DL))
        assertEquals(2, f.count)
    }

    @Test
    fun `size order is stable and puts unknown sizes last`() {
        val items = listOf("a" to 5L, "b" to null, "c" to 9L, "d" to 5L, "e" to 0L)
        val largest = SourceRules.bySize(items, largestFirst = true) { it.second }.map { it.first }
        assertEquals(listOf("c", "a", "d", "b", "e"), largest)
        val smallest = SourceRules.bySize(items, largestFirst = false) { it.second }.map { it.first }
        assertEquals(listOf("a", "d", "c", "b", "e"), smallest)
    }

    @Test
    fun `screen fit`() {
        val hd = DeviceScreen(maxHeight = 1080, dolbyVision = false, hdr = false)
        val hdr4k = DeviceScreen(maxHeight = 2160, dolbyVision = false, hdr = true)
        val dv4k = DeviceScreen(maxHeight = 2160, dolbyVision = true, hdr = true)
        assertFalse(SourceRules.fitsScreen(hd, 2160, emptyList()))
        assertTrue(SourceRules.fitsScreen(hd, 1080, emptyList()))
        assertFalse(SourceRules.fitsScreen(hd, 1080, listOf(DebridStreamVisualTag.HDR10)))
        assertTrue(SourceRules.fitsScreen(hdr4k, 2160, listOf(DebridStreamVisualTag.HDR10)))
        assertFalse(SourceRules.fitsScreen(hdr4k, 2160, listOf(DebridStreamVisualTag.DV_ONLY)))
        assertTrue(SourceRules.fitsScreen(hdr4k, 2160, listOf(DebridStreamVisualTag.HDR_DV)))
        assertTrue(SourceRules.fitsScreen(dv4k, 2160, listOf(DebridStreamVisualTag.DV_ONLY)))
    }

    @Test
    fun `sorts map to Arc's sort and back`() {
        SourceSort.entries.filter { !it.bySize }.forEach { sort ->
            assertEquals(sort, SourceSort.of(sort.arcSort!!))
        }
        assertEquals(SourceSort.BUILD_ORDER, SourceSort.of(StreamListSort.SOURCE_ORDER))
        assertTrue(SourceSort.LARGEST.bySize)
        assertTrue(SourceSort.SMALLEST.bySize)
    }

    @Test
    fun `filters survive being saved`() {
        val f = SourceFilters(
            resolutions = setOf(ResBucket.UHD, ResBucket.FHD),
            hdr = setOf(HdrBucket.SDR),
            maxSizeGb = 20,
            hideLowQuality = true
        )
        assertEquals(f, SourceView.decode(SourceView.encode(f)))
        assertEquals(SourceFilters(), SourceView.decode(SourceView.encode(SourceFilters())))
        assertEquals(SourceFilters(), SourceView.decode("garbage;;;"))
        assertNull(SourceView.decode(";;7;").maxSizeGb)
    }

    @Test
    fun `a marked size wins over a pack size earlier in the text`() {
        val parse: (String) -> Long? = { com.nuvio.tv.core.debrid.StreamTextSizeParser.sizeBytesFromText(it) }
        val text = "500 Classic Movies 196GB\nThe Dark Knight 1080p\n\uD83D\uDC64 2 \uD83D\uDCBE 2.9 GB \u2699\uFE0F TorrentGalaxy"
        val size = SourceRules.markedSize(listOf(text), parse)!!
        assertTrue(size in (2.8 * gb).toLong()..(3.0 * gb).toLong())
        assertNull(SourceRules.markedSize(listOf("no marker 4 GB"), parse))
        assertNull(SourceRules.markedSize(listOf(null), parse))
    }
}
