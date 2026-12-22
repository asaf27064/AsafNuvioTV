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
}
