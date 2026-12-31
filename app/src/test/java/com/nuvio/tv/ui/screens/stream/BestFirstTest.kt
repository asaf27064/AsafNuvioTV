package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.core.streamrules.Reason
import com.nuvio.tv.core.streamrules.ReasonKind
import com.nuvio.tv.core.streamrules.Tier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BestFirstTest {
    private fun row(name: String, tier: Tier) = name to StreamRowInfo(tier, emptyList())
    private val why = listOf(Reason(ReasonKind.MAY_BUFFER))
    private fun order(rows: List<Pair<String, StreamRowInfo>>) = rows.map { it.first to it.second.tier }

    @Test
    fun `the tagged link leads and the old first one goes on to the next heading`() {
        val rows = listOf(row("4k", Tier.BEST), row("b", Tier.GOOD), row("ours", Tier.GOOD), row("d", Tier.OTHER))
        val out = bestFirst(rows, why) { it == "ours" }
        assertEquals(listOf("ours" to Tier.BEST, "4k" to Tier.GOOD, "b" to Tier.GOOD, "d" to Tier.OTHER), order(out))
        assertEquals(why, out.first().second.reasons)
        // One link under "Best match", then one heading for the good ones.
        val view = StreamListView(rows = out.map { it.second })
        assertEquals(listOf(Tier.BEST, Tier.GOOD, null, Tier.OTHER), out.indices.map { headingAt(view, it) })
    }

    @Test
    fun `nothing changes when both agree or the link is not in the list`() {
        val rows = listOf(row("ours", Tier.BEST), row("b", Tier.GOOD))
        assertSame(rows, bestFirst(rows, why) { it == "ours" })
        assertSame(rows, bestFirst(rows, why) { it == "gone" })
        assertTrue(bestFirst(emptyList<Pair<String, StreamRowInfo>>(), why) { true }.isEmpty())
    }

    @Test
    fun `a link from a lower heading leads too, and none is lost`() {
        val rows = listOf(row("a", Tier.BEST), row("b", Tier.MAY_BUFFER), row("ours", Tier.OTHER))
        val out = bestFirst(rows, why) { it == "ours" }
        assertEquals(listOf("ours" to Tier.BEST, "a" to Tier.GOOD, "b" to Tier.MAY_BUFFER), order(out))
    }
}
