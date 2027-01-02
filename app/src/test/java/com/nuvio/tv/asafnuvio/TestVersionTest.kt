package com.nuvio.tv.asafnuvio

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class TestVersionTest {
    private val site = AsafNuvioLink.SITE
    private fun answer(code: Long = 10, url: String = "$site/tvapp/123456", size: Long = 5) =
        """{"tag":"1.2.0-an.10","code":$code,"name":"t.apk","url":"$url","size":$size,"notes":"n"}"""

    @Test fun `only the account the site marks is a tester`() {
        val context = RuntimeEnvironment.getApplication()
        TestVersion.remember(context, "someone", """{"designs":true}""")
        assertNull(TestVersion.testerOf(context))
        TestVersion.remember(context, "", """{"designs":true,"tester":true}""")
        assertNull(TestVersion.testerOf(context))
        TestVersion.remember(context, "owner", """{"designs":true,"tester":true}""")
        assertEquals("owner", TestVersion.testerOf(context))
        TestVersion.remember(context, "someone", """{"designs":true}""")
        assertNull(TestVersion.testerOf(context))
    }

    @Test fun `only a newer file from the site itself is taken`() {
        assertEquals(10L, TestVersion.parse(answer(), 9)?.code)
        assertNull(TestVersion.parse(answer(), 10))
        assertNull(TestVersion.parse("{}", 9))
        assertNull(TestVersion.parse("<html>", 9))
        assertNull(TestVersion.parse(answer(size = 0), 9))
        for (url in listOf("http://asafnuvio.asaf27064.workers.dev/tvapp/123456", "$site.evil.example/tvapp/123456", "$site/tvapp/12345", "$site/tvapp/123456?x=1"))
            assertNull(url, TestVersion.parse(answer(url = url), 9))
    }
}
