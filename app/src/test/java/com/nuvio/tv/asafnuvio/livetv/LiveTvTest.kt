package com.nuvio.tv.asafnuvio.livetv

import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.AddonCatalogCollectionSource
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.CatalogExtra
import com.nuvio.tv.domain.model.Collection
import com.nuvio.tv.domain.model.CollectionFolder
import com.nuvio.tv.domain.model.ContentType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTvTest {
    private val text = "בשידור: 21:52 הבאר · 22:17 חדשות הלילה · 23:40 סרט: 12 קופים\nחדשות"

    @Test fun `times and names are read from the channel's text`() {
        val slots = LiveSchedule.slots(text)
        assertEquals(listOf("21:52" to "הבאר", "22:17" to "חדשות הלילה", "23:40" to "סרט: 12 קופים"), slots.map { it.clock to it.title })
        assertTrue(LiveSchedule.slots("ערוץ ילדים").isEmpty())
        assertTrue(LiveSchedule.slots(null).isEmpty())
    }

    @Test fun `what is on now and how far it is`() {
        val air = LiveSchedule.onAir(LiveSchedule.slots(text), 22 * 60 + 2)
        assertEquals("הבאר", air.now?.title)
        assertEquals("חדשות הלילה", air.next.first().title)
        assertEquals(.4f, air.part!!, .001f)
    }

    @Test fun `after midnight and after the first has ended`() {
        val late = LiveSchedule.slots("23:40 סרט · 01:10 חדשות · 02:00 שידור חוזר")
        assertEquals("סרט", LiveSchedule.onAir(late, 30).now?.title)
        assertEquals("חדשות", LiveSchedule.onAir(late, 80).now?.title)
        assertEquals("סרט", LiveSchedule.onAir(late, 23 * 60 + 50).now?.title)
    }

    @Test fun `nothing on yet, and the last one has no end`() {
        val slots = LiveSchedule.slots("08:00 בוקר · 09:00 בישול")
        LiveSchedule.onAir(slots, 7 * 60 + 30).let { assertNull(it.now); assertEquals(2, it.next.size) }
        LiveSchedule.onAir(slots, 9 * 60 + 30).let { assertEquals("בישול", it.now?.title); assertNull(it.part) }
    }

    private fun addon(id: String, vararg catalogs: CatalogDescriptor) = Addon(
        id = id, name = id, version = "1", description = null, logo = null, baseUrl = "https://$id", catalogs = catalogs.toList(),
        types = emptyList(), resources = emptyList())
    private fun live(id: String, vararg extra: CatalogExtra) = CatalogDescriptor(ContentType.TV, "tv", id, id, extra.toList())

    @Test fun `our channels stand first and a catalog that only searches is left out`() {
        val tabs = LiveTv.tabs(listOf(
            addon("other", live("a"), live("find", CatalogExtra("search", isRequired = true)), CatalogDescriptor(ContentType.MOVIE, "movie", "m", "m")),
            addon("me.asafnuvio.live", live("il", CatalogExtra("genre", options = listOf("חדשות", "ספורט"))), live("world", CatalogExtra("genre", options = listOf("one")))),
            addon("off", live("b")).copy(enabled = false)))
        assertEquals(listOf("il", "world", "a"), tabs.map { it.catalog.id })
        assertEquals(listOf(2, 0, 0), tabs.map { it.groups.size })
    }

    @Test fun `a list passed on from another add-on is left out only while that add-on is here`() {
        val passedOn = addon("aio-metadata", live("custom.community_StremioIsraeliTV.tv.TV_Broadcast"), live("custom.org_other.tv.list"))
        val source = addon("community.StremioIsraeliTV", live("TV_Broadcast"))
        assertEquals(listOf("custom.org_other.tv.list", "TV_Broadcast"), LiveTv.tabs(listOf(passedOn, source)).map { it.catalog.id })
        assertEquals(2, LiveTv.tabs(listOf(passedOn)).size)
        assertEquals(2, LiveTv.tabs(listOf(passedOn, source.copy(enabled = false))).size)
    }

    private fun channel(id: String) = LiveChannel(id, "tv", id, null, null, null, null, null, addon("x"))

    @Test fun `a channel our own lists hold is not shown again by another add-on`() {
        val own = setOf("asafnuvio-live:kan-11", "asafnuvio-live:now-14")
        val others = listOf("il_kanTV_04", "il_14TV_01", "il_ynetTv_01", "asafnuvio-live:kan-11").map(::channel)
        assertEquals(listOf("il_ynetTv_01"), LiveTv.withoutTwins(others, own).map { it.id })
        // Ours is off the air, or our list did not load: the other add-on's stays.
        assertEquals(listOf("il_kanTV_04", "il_ynetTv_01"), LiveTv.withoutTwins(others, own - "asafnuvio-live:kan-11").map { it.id }.filter { it.startsWith("il_") })
        assertEquals(others, LiveTv.withoutTwins(others, emptySet()))
    }

    private fun tile(id: String, vararg sources: Pair<String, String>) =
        CollectionFolder(id = id, title = id, sources = sources.map { AddonCatalogCollectionSource(it.first, it.second, "c") })

    @Test fun `Home has no live tiles while the page is on, and keeps everything else`() {
        val israel = Collection(id = "il", title = "il", folders = listOf(
            tile("live", "me.asafnuvio.live" to "tv"), tile("films", "catalogs" to "movie"), tile("mixed", "me.asafnuvio.live" to "tv", "catalogs" to "series")))
        val world = Collection(id = "world", title = "world", folders = listOf(tile("news", "me.asafnuvio.live" to "tv"), tile("sports", "me.asafnuvio.live.en" to "tv")))
        val kids = Collection(id = "kids", title = "kids", folders = listOf(tile("kan", "me.asafnuvio.kids-il" to "series"), tile("channels", "me.asafnuvio.kids-il" to "tv")))
        val sport = Collection(id = "sport", title = "sport", folders = listOf(tile("games", "community.sports.fly" to "sport")))
        val own = Collection(id = "own", title = "own", folders = listOf(tile("iptv", "someone.else" to "tv"), tile("empty")))
        val all = listOf(israel, world, kids, sport, own)
        val home = LiveTv.offHome(all, true)
        assertEquals(listOf("il" to listOf("films", "mixed"), "kids" to listOf("kan"), "sport" to listOf("games"), "own" to listOf("iptv", "empty")),
            home.map { c -> c.id to c.folders.map { it.id } })
        assertEquals(all, LiveTv.offHome(all, false))
    }

    @Test fun `moving goes round the ends`() {
        assertEquals(0, LiveZap.place(4, 1, 5))
        assertEquals(4, LiveZap.place(0, -1, 5))
    }
}
