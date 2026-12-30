package com.nuvio.tv.asafnuvio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBadge
import com.nuvio.tv.ui.components.LocalPanelRowSubtitleColor
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * AsafNuvio (Asaf, 2026-12-29): how well the Hebrew subtitles fit a source, said clearly on Arc's source cards. The site
 * sends it as data with every source; from a site that doesn't, it is read from the line it writes in the text (70 and up).
 */
@Immutable
data class SubMatch(val percent: Int, val source: String? = null, val embedded: Boolean = false, val found: Boolean = true) {
    enum class Level { GOOD, FAIR, LOW }

    val level: Level get() = if (embedded || percent >= 80) Level.GOOD else if (percent >= 70) Level.FAIR else Level.LOW

    companion object {
        private const val LINE = "💬 (?:כתוביות עברית|Hebrew subtitles): "
        private val SAID = Regex("$LINE(מוטמע|embedded)?[^\\n\\d]*(?:(\\d{1,3})% ?(?:\\[([^]\\n]+)])?)?")
        private val WHOLE_LINE = Regex("(?m)^$LINE.*(?:\\n|$)")
        private val ON_NAME = Regex(" · 💬 (?:\\d{1,3}%|מוטמע|embedded)(?=\\n|$)")

        fun of(stream: Stream): SubMatch? {
            stream.behaviorHints?.subMatch?.let { return it }
            val said = SAID.find(stream.description ?: return null) ?: return null
            val embedded = said.groupValues[1].isNotEmpty()
            val percent = said.groupValues[2].toIntOrNull()
            return if (percent == null && !embedded) null else SubMatch(percent ?: 0, said.groupValues[3].ifEmpty { null }, embedded)
        }

        /** The add-on's text without what the badge says already. */
        fun without(text: String): String = text.replace(WHOLE_LINE, "").replace(ON_NAME, "").trimEnd()

        /** The build's own subtitle pills say the same in tens: not beside the exact number. */
        fun without(badges: List<StreamBadge>): List<StreamBadge> = badges.filterNot { "/hebsub-" in it.imageURL }
    }
}

@Composable
private fun SubMatch.words(): String = when {
    embedded -> stringResource(R.string.asafnuvio_subs_embedded)
    !found || percent <= 0 -> stringResource(R.string.asafnuvio_subs_none)
    else -> stringResource(R.string.asafnuvio_subs_percent, percent)
}

private fun SubMatch.color(): Color = if (embedded) EMBEDDED_COLOR else when (level) {
    SubMatch.Level.GOOD -> Color(0xFF26854C)
    SubMatch.Level.FAIR -> Color(0xFF94690B)
    SubMatch.Level.LOW -> Color(0xFF4A4F58)
}

/** On a card: never higher than its line of text, so the card keeps its height. */
@Composable
internal fun SubMatchBadge(match: SubMatch, modifier: Modifier = Modifier) {
    Box(modifier.background(match.color(), RoundedCornerShape(5.dp)).padding(horizontal = 8.dp)) {
        Text(
            text = match.words(),
            style = NuvioTheme.textStyles.metadata.copy(
                fontWeight = FontWeight.Bold,
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
            ),
            color = Color.White,
            maxLines = 1
        )
    }
}

/** What stands beside the badge where there is room: where the subtitles are from, or that they may not fit. */
@Composable
private fun SubMatch.more(): String? = when {
    embedded -> percent.takeIf { it >= 70 }?.let { listOfNotNull(stringResource(R.string.asafnuvio_subs_external, it), source).joinToString(" · ") }
    !found || percent <= 0 -> null
    level == SubMatch.Level.LOW -> listOfNotNull(source, stringResource(R.string.asafnuvio_subs_may_be_off)).joinToString(" · ")
    else -> source
}

/** On a row of the player's side panels (sources, an episode's sources), which have no block beside the list. */
@Composable
internal fun SubMatchLine(match: SubMatch) {
    val more = match.more()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SubMatchBadge(match)
        if (more != null) Text(
            text = more,
            style = NuvioTheme.textStyles.metadata,
            color = LocalPanelRowSubtitleColor.current.takeOrElse { Color.White },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** In the block beside the list: large, with where the subtitles are from. */
@Composable
internal fun SubMatchHeadline(match: SubMatch, modifier: Modifier = Modifier) {
    val more = match.more()
    Row(
        modifier = modifier.background(match.color(), RoundedCornerShape(7.dp)).padding(horizontal = 11.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(text = match.words(), style = NuvioTheme.textStyles.cardTitle.copy(fontWeight = FontWeight.Bold), color = Color.White, maxLines = 1)
        if (more != null) Text(text = more, style = NuvioTheme.textStyles.metadata, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The part of a release's name that tells it from the others: without the title, the episode and the file's ending. Only
 * for a file whose title is the one most of the list has: another title (a sequel series, a name in another language)
 * stays in sight.
 */
internal object ShortRelease {
    private val ENDING = Regex("\\.(mkv|mp4|m4v|avi|ts|m2ts|mov|wmv|webm|iso)$", RegexOption.IGNORE_CASE)
    private val EPISODE = Regex("(?<![\\p{L}\\p{N}])(?:s\\d{1,2}[ ._-]?e\\d{1,4}(?:[ ._-]?e\\d{1,4})*|\\d{1,2}x\\d{1,3})(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
    private val YEAR = Regex("(?<![\\p{L}\\p{N}])(?:19|20)\\d{2}(?![\\p{L}\\p{N}])")
    private val NOT_A_WORD = Regex("[^\\p{L}\\p{N}]+")
    private const val WORTH_SHOWING = 6

    /** The title most of [fileNames] carry, as [of] compares it; null when none is there twice. */
    fun commonTitle(fileNames: List<String>): String? = fileNames.mapNotNull { file -> titleOf(file)?.takeIf { it.isNotEmpty() } }
        .groupingBy { it }.eachCount().maxByOrNull { it.value }?.takeIf { it.value > 1 }?.key

    /** Letters and digits of what stands before the episode or the year. Null when neither is there. */
    private fun titleOf(fileName: String): String? {
        val name = fileName.replace(ENDING, "")
        val end = EPISODE.find(name)?.range?.first ?: YEAR.findAll(name).firstOrNull { it.range.first > 0 }?.range?.first ?: return null
        val words = name.substring(0, end).lowercase().split(NOT_A_WORD).filter { it.isNotEmpty() }
        return words.dropLastWhile { YEAR.matches(it) }.ifEmpty { words }.filterNot { it == "the" }.joinToString("")
    }

    fun of(fileName: String, commonTitle: String?): String {
        val name = fileName.replace(ENDING, "")
        val title = titleOf(fileName) ?: return name
        // A file named by its episode alone says no title.
        if (title.isNotEmpty() && title != commonTitle) return name
        val cut = EPISODE.find(name)?.range?.last ?: YEAR.findAll(name).filter { it.range.first > 0 }.map { it.range.last }.toList().let { ends ->
            // "Blade.Runner.2049.2017": the last of years that stand together.
            ends.firstOrNull()?.let { first -> ends.fold(first) { at, end -> if (end - at == 5) end else at } }
        } ?: return name
        val rest = name.substring(cut + 1).trimStart(' ', '.', '_', '-', ')', ']')
        return if (rest.length < WORTH_SHOWING) name else rest
    }
}

/** Subtitles inside the file are another thing than a high match: their own colour (Asaf, 2026-12-29). */
private val EMBEDDED_COLOR = Color(0xFF6B47B8)
