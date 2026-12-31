package com.nuvio.tv.asafnuvio

import org.junit.Assert.assertEquals
import org.junit.Test

class SiteStreamRowsTest {
    private val site = AsafNuvioLink.SITE
    private fun keep(vararg urls: String) = SiteStreamRows.withoutSpareBackup(urls.toList()) { it }

    @Test
    fun `main and backup on, the backup is left out`() {
        assertEquals(listOf("$site/streams/u1~a/p", "https://other.example/x"),
            keep("$site/streams/u1~a/p", "$site/streams/u1~a/b", "https://other.example/x"))
    }

    @Test
    fun `marks and variants count as main rows`() {
        assertEquals(listOf("$site/streams/u1~a/pn/sdr", "$site/streams/u1~a/pr/dub/ru"),
            keep("$site/streams/u1~a/pn/sdr", "$site/streams/u1~a/pr/dub/ru", "$site/streams/u1~a/br"))
    }

    @Test
    fun `a backup row on its own stays`() {
        assertEquals(listOf("$site/streams/u1~a/b"), keep("$site/streams/u1~a/b"))
    }

    @Test
    fun `another account's backup row stays`() {
        assertEquals(listOf("$site/streams/u1~a/p", "$site/streams/u2~b/b"), keep("$site/streams/u1~a/p", "$site/streams/u2~b/b"))
    }

    @Test
    fun `other sites and look-alike paths are untouched`() {
        val list = listOf("https://evil.example/streams/u1~a/b", "$site/streamsx/u1~a/b", "$site/streams/u1~a/p")
        assertEquals(list, keep(*list.toTypedArray()))
    }

    private fun asked(noHdr: Boolean, vararg urls: String) =
        SiteStreamRows.asked(urls.toList(), noHdr, { it }) { _, twin -> twin }.let { it.rows to it.noHdrRows }

    @Test
    fun `the no-HDR row is left out beside its main row`() {
        assertEquals(listOf("$site/streams/u1~a/p", "https://x.example") to emptyList<String>(),
            asked(false, "$site/streams/u1~a/p", "$site/streams/u1~a/p/sdr", "https://x.example"))
        assertEquals(listOf("https://aio.example/stremio/u/p") to emptyList<String>(),
            asked(false, "https://aio.example/stremio/u/p", "https://aio.example/stremio/u/p/v/sdr"))
    }

    @Test
    fun `with the choice on it is asked in the main row's place`() {
        assertEquals(listOf("https://x.example", "$site/streams/u1~a/pn/sdr") to listOf("$site/streams/u1~a/pn/sdr"),
            asked(true, "https://x.example", "$site/streams/u1~a/pn", "$site/streams/u1~a/pn/sdr"))
    }

    @Test
    fun `a dub view of the main row has the same no-HDR row`() {
        assertEquals(listOf("$site/streams/u1~a/p/dub/ru") to emptyList<String>(),
            asked(false, "$site/streams/u1~a/p/dub/ru", "$site/streams/u1~a/p/sdr"))
        assertEquals(listOf("$site/streams/u1~a/p/sdr") to listOf("$site/streams/u1~a/p/sdr"),
            asked(true, "$site/streams/u1~a/p/dub/ru", "$site/streams/u1~a/p/sdr"))
    }

    @Test
    fun `a no-HDR row without its main row stays, and so does another account's`() {
        for (on in listOf(false, true)) {
            val list = listOf("$site/streams/u1~a/p/sdr", "$site/streams/u2~b/p")
            assertEquals(list to emptyList<String>(), asked(on, *list.toTypedArray()))
        }
    }
}
