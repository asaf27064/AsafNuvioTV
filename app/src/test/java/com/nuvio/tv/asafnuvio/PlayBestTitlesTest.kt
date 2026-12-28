package com.nuvio.tv.asafnuvio

import com.nuvio.tv.core.streamrules.FileTitles
import com.nuvio.tv.core.streamrules.RankedStream
import com.nuvio.tv.core.streamrules.StreamReader
import com.nuvio.tv.core.streamrules.StreamRulesFixtures.stream
import com.nuvio.tv.core.streamrules.Tier
import com.nuvio.tv.core.streamrules.TitleNames
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Play the best" follows Arc's rule: never a file of another title, another language only when nothing else is left. */
class PlayBestTitlesTest {
    @After
    fun tearDown() = PlayBestForScreen.setScreen(null)

    private fun row(name: String, foreign: Boolean = false, other: Boolean = false) = stream(name, filename = "$name.mkv").let {
        RankedStream(it, StreamReader.read(it), Tier.GOOD, emptyList(), foreign = foreign, anotherTitle = other)
    }

    @Test
    fun `another title is never left, another language only alone`() {
        val right = row("Right.2020.1080p.WEB-DL")
        val foreign = row("Right.2020.FRENCH.1080p.WEB-DL", foreign = true)
        val other = row("Other.2020.1080p.WEB-DL", other = true)
        assertEquals(listOf(right), PlayBestForScreen.fit(listOf(other, foreign, right)))
        assertEquals(listOf(foreign), PlayBestForScreen.fit(listOf(other, foreign)))
        assertEquals(emptyList<RankedStream>(), PlayBestForScreen.fit(listOf(other)))
    }

    @Test
    fun `the row on a Full HD screen passes over a fitting file of another title`() {
        PlayBestForScreen.setScreen(DeviceScreen(maxHeight = 1080, dolbyVision = false, hdr = false))
        val uhd = row("Right.2020.2160p.WEB-DL")
        val other = row("Other.2020.1080p.WEB-DL", other = true)
        val hd = row("Right.2020.1080p.WEB-DL")
        assertEquals(hd, PlayBestForScreen.pick(listOf(uhd, other, hd), custom = false, arcPick = uhd, preferences = null))
        assertNull(PlayBestForScreen.pick(listOf(uhd, other), custom = false, arcPick = uhd, preferences = null))
    }

    @Test
    fun `a Telegram file is not judged by a name in other letters`() {
        val titles = TitleNames(setOf("Checkout"), originalKnown = true, othersKnown = true)
        val right = stream("a", addon = "A", filename = "Checkout.S02E01.1080p.WEB-DL.mkv")
        val web = stream("b", addon = "B", filename = "Kupa.Rashit.S02E01.1080p.WEB-DL.mkv")
        val telegram = stream("c", addon = "T", filename = "Kupa.Rashit.S02E01.1080p.WEB-DL.mkv", url = "http://127.0.0.1:41234/tg/key/file/1")
        assertEquals(setOf(web), FileTitles.another(listOf(right, web, telegram), titles).keys.toSet())
    }
}
