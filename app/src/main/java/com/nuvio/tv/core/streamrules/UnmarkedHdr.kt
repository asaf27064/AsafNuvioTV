package com.nuvio.tv.core.streamrules

import com.nuvio.tv.domain.model.DebridStreamVisualTag

/** Release groups that leave the HDR mark out of their names (the same list as the site's no-HDR list). */
private val NO_MARK_GROUPS = setOf("framestor", "hqmux", "sicfoi")

/**
 * AsafNuvio (Asaf, 2026-12-31): a 4K file from a disc whose name says neither HDR nor SDR is nearly always HDR, so it
 * is not counted as a regular one. A 4K web release without a mark is regular by convention.
 */
val StreamTraits.likelyUnmarkedHdr: Boolean
    get() = hdr.isEmpty() && (resolution ?: 0) >= 1800 &&
        (source == SourceType.REMUX || source == SourceType.BLURAY || group?.lowercase() in NO_MARK_GROUPS) &&
        DebridStreamVisualTag.SDR !in legacy.visualTags
