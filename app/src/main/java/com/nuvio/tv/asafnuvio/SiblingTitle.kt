package com.nuvio.tv.asafnuvio

import com.nuvio.tv.asafnuvio.telegram.TgStreamServer
import com.nuvio.tv.core.streamrules.FileTitle
import com.nuvio.tv.core.streamrules.FileTitles
import com.nuvio.tv.core.streamrules.TitleNames
import com.nuvio.tv.domain.model.Stream

/**
 * AsafNuvio (Asaf, 2026-12-29): "The Wonderfully Weird World of Gumball" was offered as the best link of "The Amazing World
 * of Gumball". [FileTitles] takes one shared word for the same title, on purpose: what it finds is marked and left out, so it
 * must be sure. Here the question is softer: a file that shares words with the title, misses some of them and has words of
 * its own is most likely a sequel or a sister show. It is only not the best link while a file with the whole title is there;
 * the list, its order and its marks stay as they are.
 */
internal object SiblingTitle {
    /** The files of [streams] to pick the best link from. Never empty when [streams] is not. */
    fun <T> stepBack(items: List<T>, titles: TitleNames?, stream: (T) -> Stream): List<T> {
        if (titles == null || items.size < 2) return items
        val known = titles.names.map { FileTitles.titleOf(it) }.filter { title -> title.words.any { word -> word.any { it in 'a'..'z' } } }
        if (known.isEmpty()) return items
        var whole = 0
        val siblings = items.filterTo(ArrayList()) { item ->
            val file = titleOf(stream(item)) ?: return@filterTo false
            if (known.any { isWhole(file, it) }) {
                whole++
                false
            } else known.any { shares(file, it) } && !titles.mayBeTranslated(stream(item))
        }
        if (whole == 0 || siblings.isEmpty()) return items
        val out = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Any, Boolean>()).apply { siblings.forEach { add(it as Any) } }
        return items.filterNot { it as Any in out }
    }

    /** The title in the file's own name, else in its torrent's. A Telegram file was found by the title's own names already. */
    private fun titleOf(stream: Stream): FileTitle? {
        if (stream.url?.let(TgStreamServer::isTelegramUrl) == true) return null
        return sequenceOf(stream.behaviorHints?.filename, stream.clientResolve?.filename, stream.clientResolve?.torrentName)
            .filterNotNull().firstNotNullOfOrNull { FileTitles.read(it) }
    }

    /** One title holds the other, as "The Office US" and "The Office" do, or it is the title's initials. */
    internal fun isWhole(file: FileTitle, known: FileTitle): Boolean =
        file.telling.containsAll(known.telling) || known.telling.containsAll(file.telling) ||
            known.joined in file.joined || file.joined in known.joined ||
            file.words.size == 1 && file.joined == known.initials || known.words.size == 1 && known.joined == file.initials

    private fun shares(file: FileTitle, known: FileTitle): Boolean = file.telling.any { it in known.telling }
}
