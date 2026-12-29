package com.nuvio.tv.asafnuvio

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * AsafNuvio (Asaf, 2026-12-29): a file that turns out to have Hebrew subtitles inside is told to the site, so from then on
 * its row says "built-in" for everyone and the best pick counts it. Kodi's players fill the same list.
 * Only a file from the site's own sources list that has no such mark yet, once each, and only its name and movie or
 * series: nothing about the viewer. Never Telegram, a download, a home server or live TV (those are not in that list).
 */
object BuiltInHebrew {
    private const val KEPT = 4_000
    private val HEBREW = setOf("he", "heb", "iw")

    /** A whole Hebrew subtitle, by its language or, when it has none, by its name. Forced ones hold only a few lines. */
    fun isHebrew(language: String?, name: String?, forced: Boolean): Boolean {
        if (forced) return false
        val code = language?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_').orEmpty()
        if (code in HEBREW) return true
        return code in setOf("", "und", "unknown") && name != null && (name.contains("hebrew", ignoreCase = true) || name.contains("עברית"))
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val unmarked = LinkedHashSet<String>()
    private val told = HashSet<String>()

    /** A row the site sent with its subtitle match: remembered while it has no "built-in" mark. */
    fun listed(filename: String?, embedded: Boolean) {
        if (filename.isNullOrBlank()) return
        synchronized(unmarked) {
            unmarked.remove(filename)
            if (embedded) return
            unmarked.add(filename)
            if (unmarked.size > KEPT) unmarked.remove(unmarked.first())
        }
    }

    /** The playing file's own subtitles are known. True when it is one to tell (once). */
    fun shouldTell(filename: String?, hasHebrew: Boolean): Boolean {
        if (!hasHebrew || filename.isNullOrBlank()) return false
        return synchronized(unmarked) { filename in unmarked && told.add(filename) }
    }

    fun opened(filename: String?, contentType: String?, hasHebrew: Boolean) {
        if (!shouldTell(filename, hasHebrew)) return
        scope.launch {
            runCatching {
                val conn = (URL(AsafNuvioLink.SITE + "/api/app/embedded").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; doOutput = true; connectTimeout = 5_000; readTimeout = 8_000
                    setRequestProperty("Content-Type", "application/json")
                }
                try {
                    val body = JSONObject().put("name", filename).put("type", if (contentType == "movie") "movie" else "tv").toString()
                    conn.outputStream.use { it.write(body.toByteArray()) }
                    conn.responseCode
                } finally {
                    conn.disconnect()
                }
            }
        }
    }
}
