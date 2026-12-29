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

    private val gumball = TitleNames(setOf("The Amazing World of Gumball", "העולם המדהים של גאמבול"), originalKnown = true, othersKnown = true)

    private fun left(titles: TitleNames, vararg names: String) =
        SiblingTitle.stepBack(names.toList(), titles) { stream(it, filename = "$it.mkv") }

    @Test
    fun `a sister show is not the best link while the show itself is there`() {
        val sister = "The.Wonderfully.Weird.World.of.Gumball.S01E01.1080p.WEB-DL"
        val show = "The.Amazing.World.of.Gumball.S01E01.720p.WEB-DL"
        assertEquals(listOf(show), left(gumball, sister, show))
        assertEquals("nothing else is there", listOf(sister, sister), left(gumball, sister, sister))
        assertEquals("a name that says nothing stays", listOf(show, "S01E01.1080p"), left(gumball, sister, show, "S01E01.1080p"))
        assertEquals(listOf(sister, show), SiblingTitle.stepBack(listOf(sister, show), null) { stream(it, filename = "$it.mkv") })
    }

    @Test
    fun `other ways to write the title stay`() {
        fun stays(title: String, vararg names: String) =
            assertEquals(title, names.toList(), left(TitleNames(setOf(title), originalKnown = true, othersKnown = true), *names))
        stays("The Office", "The.Office.S01E01.1080p", "The.Office.US.S01E01.1080p")
        stays("Marvel's Daredevil", "Daredevil.S01E01.1080p", "Marvels.Daredevil.S01E01.1080p")
        stays("Game of Thrones", "GOT.S01E01.1080p", "Game.of.Thrones.S01E01.1080p")
        stays("Law & Order", "Law.and.Order.S01E01.1080p", "Law.Order.S01E01.1080p")
        stays("Spider-Man: No Way Home", "Spiderman.No.Way.Home.2021.1080p", "Spider-Man.No.Way.Home.2021.1080p")
    }

    @Test
    fun `the name of one season is not the title's`() {
        fun alternative(title: String, type: String?) = com.nuvio.tv.data.remote.api.TmdbAlternativeTitle("US", title, type)
        assertEquals(true, alternative("The Wonderfully Weird World of Gumball", "season 7").ofOneSeason)
        assertEquals(false, alternative("Harry Potter and the Sorcerer's Stone", "").ofOneSeason)
        assertEquals(false, alternative("Harry Potter 1", "short title").ofOneSeason)
        assertEquals(false, alternative("Money Heist", null).ofOneSeason)
    }

    @Test
    fun `the row passes over the sister show in Arc's other styles too`() {
        PlayBestForScreen.setScreen(DeviceScreen(maxHeight = 1080, dolbyVision = false, hdr = false))
        val sister = row("The.Wonderfully.Weird.World.of.Gumball.S01E01.1080p.WEB-DL")
        val show = row("The.Amazing.World.of.Gumball.S01E01.1080p.WEB-DL")
        assertEquals(show, PlayBestForScreen.pick(listOf(sister, show), custom = false, arcPick = sister, preferences = null, titles = gumball))
        assertNull("Arc's pick stays", PlayBestForScreen.pick(listOf(sister, show), custom = false, arcPick = show, preferences = null, titles = gumball))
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
