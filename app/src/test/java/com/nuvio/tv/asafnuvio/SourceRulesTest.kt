package com.nuvio.tv.asafnuvio

import com.nuvio.tv.data.local.StreamListSort
import com.nuvio.tv.domain.model.DebridStreamEncode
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
        SourceSort.entries.filter { !it.ownOrder }.forEach { sort ->
            assertEquals(sort, SourceSort.of(sort.arcSort!!))
        }
        assertEquals(SourceSort.BUILD_ORDER, SourceSort.of(StreamListSort.SOURCE_ORDER))
        assertTrue(SourceSort.LARGEST.bySize)
        assertTrue(SourceSort.SMALLEST.bySize)
        assertTrue(SourceSort.BEST_MATCH.ownOrder)
        assertFalse(SourceSort.BEST_MATCH.bySize)
    }

    private fun score(
        screen: DeviceScreen,
        height: Int,
        tags: List<DebridStreamVisualTag> = emptyList(),
        instant: Boolean = true,
        quality: DebridStreamQuality = DebridStreamQuality.WEB_DL,
        encode: DebridStreamEncode = DebridStreamEncode.HEVC,
        sizeGb: Double? = null
    ) = SourceRules.matchScore(
        screen = screen, startsAtOnce = instant, height = height, tags = tags, quality = quality, encode = encode,
        audio = emptyList(), sizeBytes = sizeGb?.let { (it * 1_000_000_000).toLong() }, runtimeSeconds = 120 * 60
    )

    private val hd = DeviceScreen(maxHeight = 1080, dolbyVision = false, hdr = false)
    private val hdr4k = DeviceScreen(maxHeight = 2160, dolbyVision = false, hdr = true)
    private val dv4k = DeviceScreen(maxHeight = 2160, dolbyVision = true, hdr = true)

    @Test
    fun `best match puts a link that starts at once first`() {
        assertTrue(score(dv4k, 1080, instant = true) > score(dv4k, 2160, instant = false))
    }

    @Test
    fun `best match gives a 1080p screen 1080p, not 4K`() {
        assertTrue(score(hd, 1080, sizeGb = 8.0) > score(hd, 2160, sizeGb = 20.0))
        assertTrue(score(dv4k, 2160, sizeGb = 20.0) > score(dv4k, 1080, sizeGb = 8.0))
    }

    @Test
    fun `best match weighs HDR by what the screen shows`() {
        val dvOnly = listOf(DebridStreamVisualTag.DV_ONLY)
        val hdr10 = listOf(DebridStreamVisualTag.HDR10)
        assertTrue(score(dv4k, 2160, dvOnly) > score(dv4k, 2160, hdr10))
        assertTrue(score(hdr4k, 2160, hdr10) > score(hdr4k, 2160, dvOnly))
        assertTrue(score(hdr4k, 2160, listOf(DebridStreamVisualTag.HDR_DV)) > score(hdr4k, 2160, emptyList()))
    }

    @Test
    fun `best match sinks cinema copies and AV1 the box can't decode`() {
        assertTrue(score(dv4k, 1080) > score(dv4k, 2160, quality = DebridStreamQuality.CAM))
        assertTrue(score(dv4k, 1080, encode = DebridStreamEncode.HEVC) > score(dv4k, 2160, encode = DebridStreamEncode.AV1))
        val av1Box = dv4k.copy(av1Hardware = true)
        assertTrue(score(av1Box, 2160, encode = DebridStreamEncode.AV1) > score(av1Box, 1080, encode = DebridStreamEncode.HEVC))
    }

    @Test
    fun `best match prefers a sensible size to a huge one at the same resolution`() {
        assertTrue(score(dv4k, 2160, sizeGb = 25.0) > score(dv4k, 2160, sizeGb = 90.0))
        assertTrue(score(dv4k, 2160, sizeGb = 25.0) > score(dv4k, 2160, sizeGb = 2.0))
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

    @Test
    fun `a dub into another language goes after the rest, a Hebrew dub does not`() {
        fun dub(name: String) = SourceView.foreignDub(com.nuvio.tv.core.streamrules.StreamRulesFixtures.stream(name))
        assertTrue(dub("Avengers: Doomsday (2026) FHD Hc Hd-rip AAC 2.0 Dubbed 8.58 GB"))
        assertTrue(dub("Movie 2026 1080p Hindi Dubbed"))
        assertFalse(dub("Movie 2026 1080p WEB-DL English"))
        assertFalse(dub("Movie 2026 1080p English Dubbed"))
        assertFalse(dub("Movie 2026 1080p Dual Audio Dubbed"))
        assertFalse(dub("Movie 2026 1080p Hebrew Dubbed"))
        assertFalse(dub("Movie 2026 1080p HebDub Dubbed"))
        assertFalse(dub("Movie 2026 1080p Dubbed \uD83C\uDDEE\uD83C\uDDF1"))
    }
}
