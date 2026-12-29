package com.nuvio.tv.asafnuvio

import com.nuvio.tv.data.mapper.toDomain
import com.nuvio.tv.data.remote.dto.BehaviorHintsDto
import com.nuvio.tv.data.remote.dto.StreamResponseDto
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBadge
import com.nuvio.tv.domain.model.StreamBehaviorHints
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubMatchTest {
    private fun source(text: String?, match: SubMatch? = null) = Stream(
        "⚡ TB ⭐⭐", null, text, "http://localhost/a", null, null, null, null,
        StreamBehaviorHints(null, null, null, null, subMatch = match), "Example", null
    )

    @Test
    fun `read from the text when the site sends no data`() {
        assertEquals(SubMatch(79, "OpenSubtitles"), SubMatch.of(source("a\n💬 כתוביות עברית: 79% [OpenSubtitles]")))
        assertEquals(SubMatch(0, null, embedded = true), SubMatch.of(source("a\n💬 כתוביות עברית: מוטמע")))
        assertEquals(SubMatch(92, "Ktuvit", embedded = true), SubMatch.of(source("a\n💬 כתוביות עברית: מוטמע · חיצוני 92% [Ktuvit]")))
        assertEquals(SubMatch(81, "Wizdom", embedded = true), SubMatch.of(source("a\n💬 Hebrew subtitles: embedded · external 81% [Wizdom]")))
        assertNull(SubMatch.of(source("💬 🇮🇱 Hebrew\n4K 90%")))
        assertNull(SubMatch.of(source(null)))
    }

    @Test
    fun `the data comes before the text`() {
        val low = SubMatch(64, "Wizdom")
        assertEquals(low, SubMatch.of(source("💬 כתוביות עברית: 79% [Ktuvit]", low)))
    }

    @Test
    fun `an answer with and without the data is read`() {
        val adapter = Moshi.Builder().add(KotlinJsonAdapterFactory()).build().adapter(StreamResponseDto::class.java)
        val hints = adapter.fromJson(
            """{"streams":[{"behaviorHints":{"filename":"a.mkv","hebSubs":{"percent":64,"source":"Wizdom","embedded":false,"found":13}}},
            {"behaviorHints":{"filename":"b.mkv","hebSubs":{"percent":0,"source":null,"embedded":false,"found":0}}},{"behaviorHints":{"filename":"c.mkv"}}]}"""
        )!!.streams!!.map { it.behaviorHints!!.toDomain().subMatch }
        assertEquals(listOf(SubMatch(64, "Wizdom"), SubMatch(0, null, found = false), null), hints)
        assertNull(BehaviorHintsDto().toDomain().subMatch)
    }

    @Test
    fun `the colours follow the number`() {
        assertEquals(
            listOf(SubMatch.Level.LOW, SubMatch.Level.FAIR, SubMatch.Level.FAIR, SubMatch.Level.GOOD, SubMatch.Level.GOOD),
            listOf(SubMatch(69), SubMatch(70), SubMatch(79), SubMatch(80), SubMatch(0, embedded = true)).map { it.level }
        )
    }

    @Test
    fun `what the badge says is not said again`() {
        assertEquals("⚡ TB ⭐⭐\n4K\nEnglish", SubMatch.without("⚡ TB ⭐⭐ · 💬 97%\n4K\nEnglish\n💬 כתוביות עברית: 97% [Ktuvit]"))
        assertEquals("⚡ TB\n💬 🇮🇱 Hebrew", SubMatch.without("⚡ TB · 💬 מוטמע\n💬 🇮🇱 Hebrew\n💬 כתוביות עברית: מוטמע"))
        val hd = StreamBadge("4K", "https://example.com/4k.png")
        assertEquals(listOf(hd), SubMatch.without(listOf(StreamBadge("x", "https://example.com/badges/hebsub-90.png"), hd)))
    }

    @Test
    fun `a release name without its title`() {
        fun same(expected: String, file: String) = assertEquals(expected, ShortRelease.of(file, ShortRelease.commonTitle(listOf(file, file))))
        same("FiNAL.MULTi.HDR.DV.2160p.WEB.x265-GRP", "The.Long.Harbour.S08E06.FiNAL.MULTi.HDR.DV.2160p.WEB.x265-GRP.mkv")
        same("[10Bit DV] [2160p.WEB-DL]", "The Long Harbour S08E06 [10Bit DV] [2160p.WEB-DL].mkv")
        same("El Puerto BDR1080", "El Largo Puerto 8x06 El Puerto BDR1080.mkv")
        same("1080p.WEB-GRP", "The.Long.Harbour.S01E01-E02.1080p.WEB-GRP.mkv")
        same("IMAX (2160p UHD BluRay x265)", "The Long Harbour (2026) IMAX (2160p UHD BluRay x265).mkv")
        same("2160p.WEB-DL.DV-GRP", "The.Long.Harbour.2026.2160p.WEB-DL.DV-GRP.mkv")
        same("1080p.BluRay-GRP", "Harbour.2049.2017.1080p.BluRay-GRP.mkv")
        same("1080p.BluRay.x264-GRP", "2012.2009.1080p.BluRay.x264-GRP.mkv")
        // Nothing left to tell it by: the whole name.
        same("The.Long.Harbour.S01E02", "The.Long.Harbour.S01E02.mkv")
        same("Harbour.1080p.BluRay-GRP", "Harbour.1080p.BluRay-GRP.mkv")
        same("1917.1080p", "1917.1080p.mkv")
    }

    @Test
    fun `another title stays in sight`() {
        val list = listOf(
            "The.Long.Harbour.S01E01.1080p.WEB-GRP.mkv", "Long Harbour 2018 S01E01 Pilot 1080p BluRay.mkv",
            "The Wonderful Long Harbour S01E01 The Boat 1080p WEB-GRP.mkv", "S01E01 - The First Day.mkv"
        )
        val title = ShortRelease.commonTitle(list)
        assertEquals(
            listOf("1080p.WEB-GRP", "Pilot 1080p BluRay", "The Wonderful Long Harbour S01E01 The Boat 1080p WEB-GRP", "The First Day"),
            list.map { ShortRelease.of(it, title) }
        )
        assertNull(ShortRelease.commonTitle(listOf("A.2020.1080p.mkv", "B.2020.1080p.mkv")))
        assertEquals("A.2020.1080p.WEB-GRP", ShortRelease.of("A.2020.1080p.WEB-GRP.mkv", null))
    }
}
