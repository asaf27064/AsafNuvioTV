package com.nuvio.tv.asafnuvio

import com.nuvio.tv.asafnuvio.TypePages.Kind
import com.nuvio.tv.domain.model.AddonCatalogCollectionSource
import com.nuvio.tv.domain.model.Collection
import com.nuvio.tv.domain.model.CollectionFolder
import com.nuvio.tv.domain.model.FolderViewMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TypePagesTest {
    private fun source(type: String, id: String) = AddonCatalogCollectionSource("addon", type, id)
    private fun folder(id: String, vararg sources: AddonCatalogCollectionSource) = CollectionFolder(id = id, title = id, sources = sources.toList())

    private val now = Collection("now", "Now", folders = listOf(
        folder("trending", source("movie", "trend"), source("series", "trend"), source("series", "new")),
        folder("top", source("movie", "top"), source("series", "top"), source("movie", "trend"))
    ))
    private val anime = Collection("anime", "Anime", folders = listOf(folder("genres", source("anime", "a"), source("anime", "b"))))
    private val live = Collection("live", "Live", folders = listOf(folder("news", source("tv", "news"))))

    @Test fun `a page has each row of its type once, from the first collection`() {
        val page = TypePages.page(listOf(live, now, anime), Kind.MOVIES, "Movies")
        assertEquals(listOf("trend", "top"), page.folders.single().sources.map { (it as AddonCatalogCollectionSource).catalogId })
        assertEquals(FolderViewMode.FOLLOW_LAYOUT, page.viewMode)
        assertEquals(TypePages.FOLDER_ID, page.folders.single().id)
        assertEquals(Kind.MOVIES, TypePages.pageOf(page.id))
    }

    @Test fun `tiles leave out folders and collections with nothing of the type`() {
        assertEquals(listOf("now"), TypePages.tiles(listOf(live, now, anime), Kind.MOVIES).map { TypePages.split(it.id).first })
        assertEquals(listOf("now"), TypePages.tiles(listOf(live, now, anime), Kind.SERIES).map { TypePages.split(it.id).first })
    }

    @Test fun `a tile's collection id leads back to the real one and its type`() {
        val tile = TypePages.only(now, Kind.SERIES)!!
        assertEquals("now" to Kind.SERIES, TypePages.split(tile.id))
        assertEquals("now" to null, TypePages.split("now"))
        assertTrue(tile.folders.flatMap { it.sources }.all { TypePages.holds(it, Kind.SERIES) })
        assertNull(TypePages.only(live, Kind.SERIES))
    }

    @Test fun `collections come in Home's order without the hidden ones`() {
        val pinned = Collection("pin", "Pin", pinToTop = true)
        val shown = TypePages.asOnHome(listOf(now, anime, live, pinned), listOf("collection_live", "x", "collection_now"), setOf("collection_anime"))
        assertEquals(listOf("pin", "live", "now"), shown.map { it.id })
    }

    @Test fun `the picks are the second row, and a page without them keeps its order`() {
        assertEquals(listOf("a", "picks", "b", "c"), TypePages.withPicksSecond(listOf("a", "b", "c", "picks")) { it == "picks" })
        assertEquals(listOf("picks"), TypePages.withPicksSecond(listOf("picks")) { it == "picks" })
        assertEquals(listOf("a", "b"), TypePages.withPicksSecond(listOf("a", "b")) { it == "picks" })
    }

    @Test fun `nothing of the type is an empty page, not a crash`() {
        assertTrue(TypePages.page(listOf(live), Kind.MOVIES, "Movies").folders.single().sources.isEmpty())
    }
}
