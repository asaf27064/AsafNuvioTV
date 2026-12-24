package com.nuvio.tv.asafnuvio.telegram

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * AsafNuvio TV: a local index of the videos in the viewer's Telegram groups and channels (Asaf, 2026-12-06: "תבנה
 * אינדקס מקומי במכשיר"). Telegram's own search finds a file only when its words match the query; the index reads
 * every video and video file of every group and channel once (main list and archive), keeps its name and caption,
 * and then only what is new. A title's sources then come from the index as well as from Telegram's search.
 *
 * Everything stays on this device, next to the profile's Telegram session (and goes with it on disconnect). A pass
 * runs in the background at most every [PASS_GAP_MS], spends at most [PASS_REQUESTS] requests (Telegram limits how
 * fast one may read), and goes on where the last one stopped: a large account fills its index over a few passes.
 */
object TgIndex {
    private const val TAG = "AsafNuvioTgIndex"
    private const val FILE = "asafnuvio-index.tsv"
    private const val PASS_GAP_MS = 20 * 60_000L
    private const val PASS_REQUESTS = 1_500
    private const val PAGE = 100
    private const val NEW_PAGES = 20          // newest messages per chat and kind, each pass
    private const val OLD_PAGES = 10          // going back in time per chat and kind, each pass
    private const val MAX_ENTRIES = 250_000
    private const val MIN_SIZE_BYTES = 40L * 1024 * 1024
    private const val STEP_DELAY_MS = 120L
    private const val PEEK = 10               // a chat already read: a few newest first, a whole page only when needed
    private val KINDS = listOf("v" to "searchMessagesFilterVideo", "d" to "searchMessagesFilterDocument")
    private val VIDEO_EXTENSIONS = setOf("mkv", "mp4", "avi", "m4v", "ts", "webm", "mov", "wmv")

    class Entry(val chatId: Long, val messageId: Long, val text: String)
    private class Cursor(var newest: Long = 0, var oldest: Long = 0, var done: Boolean = false)

    private val lock = Any()
    private var loadedProfile = -1
    private val entries = ArrayList<Entry>()
    private val keys = HashSet<Long>()          // key(chatId, messageId)
    private val cursors = HashMap<String, Cursor>()
    @Volatile private var running = false
    @Volatile private var lastPass = 0L
    /** The native heap before this run's first pass: what the passes added is measured from here. */
    @Volatile private var heapAtFirst = -1L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** How many videos the index holds for the active profile. */
    fun size(): Int = synchronized(lock) { entries.size }

    /** Starts a background pass if none runs and the last one is old enough. Cheap to call often. */
    fun kick(context: Context) {
        if (running || System.currentTimeMillis() - lastPass < PASS_GAP_MS) return
        if (!TdClient.available() || !TdClient.hasSession(context)) return
        running = true
        scope.launch {
            try {
                pass(context.applicationContext)
            } catch (t: Throwable) {
                Log.w(TAG, "pass failed: ${t.javaClass.simpleName} ${t.message}")
            } finally {
                lastPass = System.currentTimeMillis()
                running = false
            }
        }
    }

    /**
     * The indexed videos whose name or caption holds one of [names] (normalized, as TelegramStreams.normalize), and
     * that [keep] accepts; newest first, at most [limit].
     */
    fun find(context: Context, names: List<String>, limit: Int, keep: (String) -> Boolean): List<Entry> {
        if (names.isEmpty()) return emptyList()
        load(context)
        val wanted = names.map { " $it " }
        val out = ArrayList<Entry>()
        synchronized(lock) {
            for (i in entries.indices.reversed()) {
                val e = entries[i]
                val padded = " ${e.text} "
                if (wanted.any { padded.contains(it) } && keep(e.text)) {
                    out += e
                    if (out.size >= limit) break
                }
            }
        }
        return out
    }

    // ------------------------------------------------------------------ the pass

    private suspend fun pass(context: Context) {
        if (!TdClient.ensureReady(context, 10_000)) return
        load(context)
        val chats = TdClient.allChatIds()
        if (chats.isEmpty()) return
        // Chats the viewer left take their videos with them.
        val present = chats.toHashSet()
        synchronized(lock) {
            if (entries.removeAll { it.chatId !in present }) rebuildKeys()
            cursors.keys.removeAll { it.substringBefore(':').toLongOrNull() !in present }
        }
        if (heapAtFirst < 0) heapAtFirst = android.os.Debug.getNativeHeapAllocatedSize()
        var budget = PASS_REQUESTS
        var added = 0
        for ((i, chatId) in chats.withIndex()) {
            if (budget <= 0) break
            val chat = runCatching { TdClient.request(buildJsonObject { put("@type", "getChat"); put("chat_id", chatId) }) }.getOrNull() ?: continue
            val type = chat["type"]?.jsonObject?.get("@type").str()
            if (type != "chatTypeSupergroup" && type != "chatTypeBasicGroup") continue
            for ((kind, filter) in KINDS) {
                if (budget <= 0) break
                if (!roomLeft(context)) {
                    Log.i(TAG, "pass stopped: memory")
                    save(context)
                    return
                }
                val (spent, got) = indexChat(chatId, kind, filter, budget)
                budget -= spent
                added += got
            }
            if (i % 20 == 19) save(context)
        }
        save(context)
        Log.i(TAG, "pass done: +$added, ${size()} in all, ${PASS_REQUESTS - budget} requests")
    }

    /**
     * TDLib keeps the details of every file it has read about until the app closes, so a long pass over a large account
     * fills a small box: a 2 GB Xiaomi TV closed the app for memory with 500 MB of native heap (a report, 2026-12-24).
     * The pass stops when this run's passes added too much for this box, or the box itself is short; the next run of
     * the app goes on from there.
     */
    private fun roomLeft(context: Context): Boolean {
        val info = android.app.ActivityManager.MemoryInfo()
        runCatching { (context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(info) }
            .onFailure { return true }
        val grown = android.os.Debug.getNativeHeapAllocatedSize() - heapAtFirst
        return hasRoom(grown, info.totalMem, info.availMem, info.threshold)
    }

    internal fun hasRoom(grown: Long, total: Long, available: Long, threshold: Long): Boolean {
        val mb = 1024L * 1024
        val allowed = (total / 20).coerceIn(80 * mb, 256 * mb)
        return grown < allowed && available > threshold * 2
    }

    /** One chat and one kind: the newest messages since last time, then a stretch further back. (requests, added) */
    private suspend fun indexChat(chatId: Long, kind: String, filter: String, budget: Int): Pair<Int, Int> {
        val key = "$chatId:$kind"
        val cursor = synchronized(lock) { cursors.getOrPut(key) { Cursor() } }
        var spent = 0
        var added = 0
        // 1. What is new since the newest message seen.
        var from = 0L
        var newestNow = cursor.newest
        run {
            repeat(NEW_PAGES) {
                if (spent >= budget) return@run
                val page = page(chatId, filter, from, if (from == 0L && cursor.newest != 0L) PEEK else PAGE) ?: return@run
                spent++
                if (page.first.isEmpty()) return@run
                for (m in page.first) {
                    val id = m["id"].str()?.toLongOrNull() ?: continue
                    if (id > newestNow) newestNow = id
                    if (cursor.newest == 0L && (cursor.oldest == 0L || id < cursor.oldest)) cursor.oldest = id
                    if (add(m)) added++
                }
                val lowest = page.first.mapNotNull { it["id"].str()?.toLongOrNull() }.minOrNull() ?: return@run
                if (cursor.newest != 0L && lowest <= cursor.newest) return@run
                val next = page.second
                if (next == 0L) { if (cursor.newest == 0L) cursor.done = true; return@run }
                from = next
            }
        }
        cursor.newest = newestNow
        // 2. Back in time, from the oldest message seen, until the chat's start.
        if (!cursor.done && cursor.oldest != 0L) {
            run {
                repeat(OLD_PAGES) {
                    if (spent >= budget) return@run
                    val page = page(chatId, filter, cursor.oldest) ?: return@run
                    spent++
                    val ids = page.first.mapNotNull { it["id"].str()?.toLongOrNull() }.filter { it < cursor.oldest }
                    if (ids.isEmpty()) { cursor.done = true; return@run }
                    page.first.forEach { if (add(it)) added++ }
                    cursor.oldest = ids.min()
                    if (page.second == 0L) { cursor.done = true; return@run }
                }
            }
        }
        return spent to added
    }

    /** One page of a chat's videos or files, newest first, from [from] (0 = the newest); null on a lasting error. */
    private suspend fun page(chatId: Long, filter: String, from: Long, count: Int = PAGE): Pair<List<JsonObject>, Long>? {
        repeat(2) {
            delay(STEP_DELAY_MS)
            try {
                val answer = TdClient.request(buildJsonObject {
                    put("@type", "searchChatMessages"); put("chat_id", chatId); put("query", "")
                    put("from_message_id", from); put("offset", 0); put("limit", count)
                    put("filter", buildJsonObject { put("@type", filter) })
                }, timeoutMs = 30_000)
                val messages = answer["messages"]?.jsonArray?.map { it.jsonObject }.orEmpty()
                return messages to (answer["next_from_message_id"].str()?.toLongOrNull() ?: 0L)
            } catch (e: TdException) {
                // Telegram's "too many requests, retry after N": wait it out once, unless it is long.
                val wait = Regex("""retry after (\d+)""", RegexOption.IGNORE_CASE).find(e.message.orEmpty())?.groupValues?.get(1)?.toLongOrNull()
                if (e.code != 429 || wait == null || wait > 120) return null
                delay(wait * 1000 + 500)
            } catch (_: Exception) {
                return null
            }
        }
        return null
    }

    /** Keeps a message when it is a video (or a video file) big enough to be a film or an episode. */
    private fun add(message: JsonObject): Boolean {
        val chatId = message["chat_id"].str()?.toLongOrNull() ?: return false
        val id = message["id"].str()?.toLongOrNull() ?: return false
        val content = message["content"]?.jsonObject ?: return false
        val media: JsonObject
        val file: JsonObject
        when (content["@type"].str()) {
            "messageVideo" -> { media = content["video"]?.jsonObject ?: return false; file = media["video"]?.jsonObject ?: return false }
            "messageDocument" -> {
                media = content["document"]?.jsonObject ?: return false
                file = media["document"]?.jsonObject ?: return false
                val ext = media["file_name"].str().orEmpty().substringAfterLast('.', "").lowercase()
                if (!media["mime_type"].str().orEmpty().startsWith("video/") && ext !in VIDEO_EXTENSIONS) return false
            }
            else -> return false
        }
        val size = file["size"].str()?.toLongOrNull()?.takeIf { it > 0 } ?: file["expected_size"].str()?.toLongOrNull() ?: 0L
        if (size in 1 until MIN_SIZE_BYTES) return false
        val caption = content["caption"]?.jsonObject?.get("text").str().orEmpty().take(300)
        val text = TelegramStreams.normalize(media["file_name"].str().orEmpty() + " " + caption)
        if (text.isBlank()) return false
        synchronized(lock) {
            if (!keys.add(key(chatId, id))) return false
            entries += Entry(chatId, id, text)
            if (entries.size > MAX_ENTRIES) { entries.subList(0, entries.size - MAX_ENTRIES).clear(); rebuildKeys() }
        }
        return true
    }

    /** One number per (chat, message); a clash is as rare as a 64-bit hash clash. */
    private fun key(chatId: Long, messageId: Long): Long = (chatId * -7046029254386353131L) xor messageId

    private fun rebuildKeys() {
        keys.clear()
        entries.forEach { keys += key(it.chatId, it.messageId) }
    }

    // ------------------------------------------------------------------ the file

    /** Reads the active profile's index once (again after a profile switch); none without a session. */
    private fun load(context: Context) {
        val (profile, file) = TdClient.profileFile(context, FILE)
        synchronized(lock) {
            if (profile == loadedProfile) return
            loadedProfile = profile
            entries.clear(); keys.clear(); cursors.clear()
            if (!TdClient.hasSession(context)) { runCatching { file.delete() }; return }
            if (!file.exists()) return
            runCatching {
                file.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        val p = line.split('\t')
                        when (p.firstOrNull()) {
                            "S" -> if (p.size >= 5) cursors[p[1]] = Cursor(p[2].toLongOrNull() ?: 0, p[3].toLongOrNull() ?: 0, p[4] == "1")
                            "E" -> if (p.size >= 4) {
                                val c = p[1].toLongOrNull() ?: continue
                                val m = p[2].toLongOrNull() ?: continue
                                if (keys.add(key(c, m))) entries += Entry(c, m, p[3])
                            }
                        }
                    }
                }
            }.onFailure { entries.clear(); keys.clear(); cursors.clear() }
        }
    }

    private fun save(context: Context) {
        val (profile, file) = TdClient.profileFile(context, FILE)
        val text = synchronized(lock) {
            if (profile != loadedProfile) return
            buildString {
                append("V\t1\n")
                cursors.forEach { (k, c) -> append("S\t").append(k).append('\t').append(c.newest).append('\t').append(c.oldest).append('\t').append(if (c.done) "1" else "0").append('\n') }
                entries.forEach { e -> append("E\t").append(e.chatId).append('\t').append(e.messageId).append('\t').append(e.text).append('\n') }
            }
        }
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "$FILE.tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }.onFailure { Log.w(TAG, "save failed: ${it.message}") }
    }
}
