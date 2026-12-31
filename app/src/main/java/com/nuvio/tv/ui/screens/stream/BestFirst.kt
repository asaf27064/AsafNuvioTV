package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.core.streamrules.Reason
import com.nuvio.tv.core.streamrules.Tier

/**
 * AsafNuvio TV (Asaf, 2026-12-31): sorted by best match, the link the "Play the best for this TV" row plays, the one with
 * the tag, also stands first under the "Best match" heading. The rules' own first link knows neither the screen's
 * resolution nor the Hebrew subtitles, so the heading could stand above one file and the tag on another; that link goes
 * on to the next heading, and everything else keeps its order.
 */
internal fun <T> bestFirst(rows: List<Pair<T, StreamRowInfo>>, reasons: List<Reason>, isBest: (T) -> Boolean): List<Pair<T, StreamRowInfo>> {
    val at = rows.indexOfFirst { isBest(it.first) }
    if (at < 0) return rows
    val (link, info) = rows[at]
    if (at == 0 && info.tier == Tier.BEST) return rows
    val lead = link to if (info.tier == Tier.BEST) info else info.copy(tier = Tier.BEST, reasons = reasons)
    return listOf(lead) + rows.filterIndexed { i, _ -> i != at }
        .map { row -> if (row.second.tier == Tier.BEST) row.first to row.second.copy(tier = Tier.GOOD) else row }
}
