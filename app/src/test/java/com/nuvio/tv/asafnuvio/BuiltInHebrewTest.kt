package com.nuvio.tv.asafnuvio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltInHebrewTest {
    @Test
    fun `a whole Hebrew subtitle counts, a forced one or another language does not`() {
        assertTrue(BuiltInHebrew.isHebrew("he", null, false))
        assertTrue(BuiltInHebrew.isHebrew("heb", "SDH", false))
        assertTrue(BuiltInHebrew.isHebrew("iw-IL", null, false))
        assertTrue(BuiltInHebrew.isHebrew("und", "Hebrew", false))
        assertTrue(BuiltInHebrew.isHebrew(null, "עברית", false))
        assertFalse(BuiltInHebrew.isHebrew("he", null, true))
        assertFalse(BuiltInHebrew.isHebrew("en", "Hebrew parts", false))
        assertFalse(BuiltInHebrew.isHebrew(null, null, false))
    }

    @Test
    fun `a file from the site's list without the mark is told once`() {
        val name = "The.Bear.S03E01.1080p.WEB-DL.DDP5.1.H.264-ONE.mkv"
        BuiltInHebrew.listed(name, embedded = false)
        assertFalse(BuiltInHebrew.shouldTell(name, hasHebrew = false))
        assertTrue(BuiltInHebrew.shouldTell(name, hasHebrew = true))
        assertFalse(BuiltInHebrew.shouldTell(name, hasHebrew = true))
    }

    @Test
    fun `nothing is told of a marked file or one that is not in the site's list`() {
        val marked = "The.Bear.S03E02.1080p.WEB-DL.DDP5.1.H.264-TWO.mkv"
        BuiltInHebrew.listed(marked, embedded = false)
        BuiltInHebrew.listed(marked, embedded = true)
        assertFalse(BuiltInHebrew.shouldTell(marked, hasHebrew = true))
        assertFalse(BuiltInHebrew.shouldTell("Holiday.2024.1080p.WEB.home-video.mkv", hasHebrew = true))
        assertFalse(BuiltInHebrew.shouldTell(null, hasHebrew = true))
    }
}
