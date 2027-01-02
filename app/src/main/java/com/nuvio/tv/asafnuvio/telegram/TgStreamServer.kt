package com.nuvio.tv.asafnuvio.telegram

import android.content.Context
import android.util.Log
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * AsafNuvio TV: plays a Telegram file in the ordinary player.
 *
 * A small HTTP server on 127.0.0.1 answers Range requests from TDLib: it asks TDLib to download from the
 * requested byte (highest priority, to the end of the file, so it reads ahead by itself), and hands bytes
 * to the player as soon as they are on disk. A seek opens a new request and moves TDLib's download there.
 * Only this app can use it: every address carries a random key kept on this device.
 */
object TgStreamServer {
    private const val TAG = "AsafNuvioTgStream"
    private const val PREFERRED_PORT = 47913
    private const val CHUNK = 512 * 1024
    private const val IDLE_CANCEL_MS = 30_000L
    private const val IDLE_TIDY_MS = 20 * 60_000L
    private const val WAIT_STEP_MS = 400L
    private const val STALL_LIMIT_MS = 60_000L

    @Volatile private var socket: ServerSocket? = null
    private lateinit var key: String
    private lateinit var appContext: Context
    private val workers = Executors.newCachedThreadPool { r -> Thread(r, "tg-stream").apply { isDaemon = true } }
    private val timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "tg-stream-idle").apply { isDaemon = true } }
    private val readers = ConcurrentHashMap<Int, AtomicInteger>()
    private val idleCancels = ConcurrentHashMap<Int, ScheduledFuture<*>>()
    private val signals = ConcurrentHashMap<Int, Object>()
    /** The newest reader of each file: an older one that is still waiting for bytes leaves (see [pump]). */
    private val generations = ConcurrentHashMap<Int, AtomicInteger>()
    @Volatile private var lastTidy = 0L
    @Volatile private var idleTidy: ScheduledFuture<*>? = null
    @Volatile private var lastRead = 0L
    @Volatile private var lastFileId = 0
    /** The readers of each file that are still open (see [pump]). */
    private val liveReaders = ConcurrentHashMap<Int, MutableSet<Int>>()

    /** Wakes readers waiting for bytes when TDLib reports progress. */
    internal fun onFileUpdate(file: JsonObject) {
        val id = file["id"].str()?.toIntOrNull() ?: return
        signals[id]?.let { lock -> synchronized(lock) { lock.notifyAll() } }
    }

    /** Whether [url] is one of this server's addresses (the player streams those over a single connection). */
    fun isTelegramUrl(url: String): Boolean =
        url.startsWith("http://127.0.0.1:") && url.indexOf("/tg/", startIndex = 17) in 17..30

    /** A live broadcast (a group call's stream) as a live HLS list, see [TgLive]. */
    fun liveUrlFor(context: Context, groupCallId: Int): String {
        val port = ensureStarted(context)
        return "http://127.0.0.1:$port/tg/$key/live/$groupCallId/index.m3u8"
    }

    /** A video's cover image (its Telegram thumbnail), for the rows of the Telegram connection. */
    fun thumbUrlFor(context: Context, fileId: Int): String {
        val port = ensureStarted(context)
        return "http://127.0.0.1:$port/tg/$key/thumb/$fileId.jpg"
    }

    fun urlFor(context: Context, fileId: Int, fileName: String, chatId: Long = 0, messageId: Long = 0): String {
        val port = ensureStarted(context)
        val safeName = URLEncoder.encode(fileName.ifBlank { "video" }, "UTF-8").replace("+", "%20")
        val where = if (chatId != 0L && messageId != 0L) "?c=$chatId&m=$messageId" else ""
        return "http://127.0.0.1:$port/tg/$key/$fileId/$safeName$where"
    }

    /**
     * The file's id now (2026-12-12): an address saved for Continue watching can hold an id from an earlier Telegram
     * session, which TDLib no longer knows (a film on a TV box would not start after a resume). With the chat and the
     * message in the address, the message is read again for its file.
     */
    private fun currentFileId(fileId: Int, chatId: Long?, messageId: Long?): Int {
        if (chatId == null || messageId == null || chatId == 0L || messageId == 0L) return fileId
        val message = runCatching {
            runBlocking { TdClient.request(buildJsonObject { put("@type", "getMessage"); put("chat_id", chatId); put("message_id", messageId) }) }
        }.getOrNull() ?: return fileId
        val content = message["content"]?.jsonObject ?: return fileId
        val file = when (content["@type"].str()) {
            "messageVideo" -> content["video"]?.jsonObject?.get("video")?.jsonObject
            "messageDocument" -> content["document"]?.jsonObject?.get("document")?.jsonObject
            else -> null
        }
        return file?.get("id").str()?.toIntOrNull() ?: fileId
    }

    @Synchronized
    private fun ensureStarted(context: Context): Int {
        socket?.takeIf { !it.isClosed }?.let { return it.localPort }
        appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences("asafnuvio", Context.MODE_PRIVATE)
        key = prefs.getString("tg_stream_key", null) ?: ByteArray(16)
            .also { SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }
            .also { prefs.edit().putString("tg_stream_key", it).apply() }
        val loopback = InetAddress.getByName("127.0.0.1")
        // A steady port keeps addresses saved for resuming valid after the app restarts.
        val server = runCatching { ServerSocket(PREFERRED_PORT, 32, loopback) }.getOrElse { ServerSocket(0, 32, loopback) }
        socket = server
        Thread({
            while (!server.isClosed) {
                val client = try { server.accept() } catch (e: IOException) {
                    // A dead socket must not stay the answer of ensureStarted: the next address starts a new one.
                    runCatching { server.close() }
                    synchronized(this) { if (socket === server) socket = null }
                    break
                }
                workers.execute { handle(client) }
            }
        }, "tg-stream-accept").apply { isDaemon = true; start() }
        return server.localPort
    }

    private fun handle(client: Socket) {
        client.use { s ->
            s.tcpNoDelay = true
            s.soTimeout = 30_000
            val input = s.getInputStream()
            val out = BufferedOutputStream(s.getOutputStream(), 256 * 1024)
            try {
                val requestLine = readLine(input) ?: return
                val headers = mutableMapOf<String, String>()
                while (true) {
                    val line = readLine(input) ?: return
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                }
                val parts = requestLine.split(' ')
                val method = parts.getOrNull(0).orEmpty()
                val path = parts.getOrNull(1).orEmpty().substringBefore('?').split('/').filter { it.isNotEmpty() }
                if (method != "GET" && method != "HEAD") return status(out, 405, "Method Not Allowed")
                if (path.size < 3 || path[0] != "tg" || path[1] != key) return status(out, 404, "Not Found")
                if (path[2] == "live") {
                    val gc = path.getOrNull(3)?.toIntOrNull() ?: return status(out, 404, "Not Found")
                    return when {
                        path.getOrNull(4) == "index.m3u8" -> serveLiveList(gc, out)
                        path.getOrNull(4) == "init.mp4" -> serveLiveInit(gc, out)
                        else -> serveLiveSegment(gc, path.getOrNull(4)?.toIntOrNull(), path.getOrNull(5)?.toIntOrNull(),
                            path.getOrNull(6)?.substringBefore('.')?.toLongOrNull(), path.getOrNull(6)?.substringAfter('.', "") == "m4s", out)
                    }
                }
                if (path[2] == "thumb") {
                    val thumbId = path.getOrNull(3)?.substringBefore('.')?.toIntOrNull() ?: return status(out, 404, "Not Found")
                    return serveThumb(thumbId, method == "HEAD", out)
                }
                val query = parts.getOrNull(1).orEmpty().substringAfter('?', "").split('&')
                    .mapNotNull { kv -> kv.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
                val savedId = path[2].toIntOrNull() ?: return status(out, 404, "Not Found")
                val fileId = currentFileId(savedId, query["c"]?.toLongOrNull(), query["m"]?.toLongOrNull())
                serve(fileId, path.getOrNull(3).orEmpty(), headers["range"], method == "HEAD", out, query["c"]?.toLongOrNull() ?: 0L)
            } catch (_: IOException) {
                // The player closed the connection (a seek, or playback stopped).
            } catch (t: Throwable) {
                Log.w(TAG, "stream failed: ${t.javaClass.simpleName}")
                runCatching { status(out, 502, "Bad Gateway") }
            }
        }
    }

    private fun serve(fileId: Int, name: String, range: String?, headOnly: Boolean, out: OutputStream, chatId: Long = 0L) {
        val info = runBlocking { TdClient.request(buildJsonObject { put("@type", "getFile"); put("file_id", fileId) }) }
        val size = info.long("size").takeIf { it > 0 } ?: info.long("expected_size")
        if (size <= 0) return status(out, 404, "Not Found")

        var start = 0L
        var end = size - 1
        val ranged = range?.startsWith("bytes=") == true
        if (ranged) {
            val spec = range!!.removePrefix("bytes=").substringBefore(',').trim()
            val a = spec.substringBefore('-').trim()
            val b = spec.substringAfter('-', "").trim()
            if (a.isEmpty()) {
                start = (size - (b.toLongOrNull() ?: 0L)).coerceAtLeast(0)
            } else {
                start = a.toLongOrNull() ?: 0L
                b.toLongOrNull()?.let { end = minOf(it, size - 1) }
            }
            if (start >= size || start > end) {
                write(out, "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$size\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                return
            }
        }
        val length = end - start + 1
        val head = StringBuilder()
            .append(if (ranged) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            .append("Content-Type: ").append(mimeOf(name)).append("\r\n")
            .append("Accept-Ranges: bytes\r\n")
            .append("Content-Length: ").append(length).append("\r\n")
            .apply { if (ranged) append("Content-Range: bytes ").append(start).append('-').append(end).append('/').append(size).append("\r\n") }
            .append("Connection: close\r\n\r\n")
        write(out, head.toString())
        // At once, not with the first bytes: while Telegram was slow the player saw no answer at all and gave up after
        // 15 s (a 4K film on a Shield, 2026-12-09).
        out.flush()
        if (headOnly) return

        val onDisk = (info["local"]?.jsonObject?.get("downloaded_size").str()?.toLongOrNull() ?: 0L) > 0L
        val need = (size - (info["local"]?.jsonObject?.get("downloaded_size").str()?.toLongOrNull() ?: 0L)).coerceAtLeast(0L)
        beginReading(fileId, chatId, onDisk, need)
        try {
            pump(fileId, start, end, out, need)
        } catch (e: IOException) {
            throw e
        } catch (t: Throwable) {
            // The headers are out: an error page now would reach the player as video bytes. Just close.
            Log.w(TAG, "stream failed: ${t.javaClass.simpleName}")
        } finally {
            endReading(fileId)
        }
    }

    /** The last [TgLive.WINDOW] segments before where the broadcast is now, as a live HLS list. */
    private fun serveLiveList(groupCallId: Int, out: OutputStream) {
        val stream = runBlocking { TgLive.stream(groupCallId) } ?: return status(out, 404, "Not Found")
        val durMs = (1000L shr stream.scale.coerceIn(0, 6)).coerceAtLeast(1)
        val last = (stream.endMs / durMs) - 1 // the segment that ends where the stream is now
        val first = last - TgLive.WINDOW + 1
        // An ordinary MP4 per second (what channels' broadcasts send) is rewritten as fragmented MP4 behind one init
        // file (Mp4Frag); anything else is listed as it comes.
        val fragmented = runBlocking { liveInit(groupCallId, stream, first * durMs) } != null
        val ext = if (fragmented) "m4s" else if (TgLive.containers[groupCallId] == "mp4") "mp4" else "ts"
        val list = StringBuilder()
            .append(if (fragmented) "#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-MAP:URI=\"init.mp4\"\n" else "#EXTM3U\n#EXT-X-VERSION:3\n")
            .append("#EXT-X-TARGETDURATION:").append(((durMs + 999) / 1000).coerceAtLeast(1)).append('\n')
            .append("#EXT-X-MEDIA-SEQUENCE:").append(first).append('\n')
        for (i in first..last) {
            list.append("#EXTINF:").append(String.format(java.util.Locale.US, "%.3f", durMs / 1000.0)).append(",\n")
                .append(stream.channel).append('/').append(stream.scale).append('/').append(i * durMs).append('.').append(ext).append('\n')
        }
        val bytes = list.toString().toByteArray(Charsets.UTF_8)
        write(out, "HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\nContent-Length: ${bytes.size}\r\nCache-Control: no-cache\r\nConnection: close\r\n\r\n")
        out.write(bytes)
        out.flush()
    }

    /** The init file of a broadcast, made once from one of its seconds (the tracks and codecs do not change). */
    private val liveInits = ConcurrentHashMap<Int, ByteArray>()

    private suspend fun liveInit(groupCallId: Int, stream: TgLive.Stream, offsetMs: Long): ByteArray? {
        liveInits[groupCallId]?.let { return it }
        val seg = TgLive.segment(groupCallId, stream.channel, stream.scale, offsetMs) ?: return null
        if (seg.first != "mp4" && seg.first != "mov") return null
        val movie = Mp4Frag.parse(seg.second) ?: return null
        return Mp4Frag.init(movie).also { liveInits[groupCallId] = it }
    }

    private fun serveLiveInit(groupCallId: Int, out: OutputStream) {
        val init = liveInits[groupCallId] ?: return status(out, 404, "Not Found")
        write(out, "HTTP/1.1 200 OK\r\nContent-Type: video/mp4\r\nContent-Length: ${init.size}\r\nCache-Control: max-age=3600\r\nConnection: close\r\n\r\n")
        out.write(init)
        out.flush()
    }

    private fun serveLiveSegment(groupCallId: Int, channel: Int?, scale: Int?, offsetMs: Long?, fragmented: Boolean, out: OutputStream) {
        if (channel == null || scale == null || offsetMs == null) return status(out, 404, "Not Found")
        val got = runBlocking { TgLive.segment(groupCallId, channel, scale, offsetMs) } ?: return status(out, 404, "Not Found")
        val seg = if (!fragmented) got else {
            val movie = Mp4Frag.parse(got.second) ?: return status(out, 404, "Not Found")
            val durMs = (1000L shr scale.coerceIn(0, 6)).coerceAtLeast(1)
            "fmp4" to Mp4Frag.fragment(got.second, movie, (offsetMs / durMs % Int.MAX_VALUE).toInt(), offsetMs)
        }
        val type = when (seg.first) { "mpegts" -> "video/mp2t"; "mp4", "mov", "fmp4" -> "video/mp4"; else -> "application/octet-stream" }
        write(out, "HTTP/1.1 200 OK\r\nContent-Type: $type\r\nContent-Length: ${seg.second.size}\r\nCache-Control: max-age=60\r\nConnection: close\r\n\r\n")
        out.write(seg.second)
        out.flush()
    }

    /** A small image file: downloaded whole (synchronously, low priority), then sent as it is. */
    private fun serveThumb(fileId: Int, headOnly: Boolean, out: OutputStream) {
        val file = runBlocking {
            TdClient.request(buildJsonObject {
                put("@type", "downloadFile"); put("file_id", fileId); put("priority", 1)
                put("offset", 0); put("limit", 0); put("synchronous", true)
            }, timeoutMs = 20_000)
        }
        val path = file.localPath()
        val bytes = if (path.isNotEmpty()) runCatching { File(path).readBytes() }.getOrNull() else null
        if (bytes == null || bytes.isEmpty()) return status(out, 404, "Not Found")
        val type = if (bytes.size > 3 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte()) "image/png"
            else if (bytes.size > 11 && bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte()) "image/webp" else "image/jpeg"
        write(out, "HTTP/1.1 200 OK\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\nCache-Control: max-age=86400\r\nConnection: close\r\n\r\n")
        if (!headOnly) out.write(bytes)
        out.flush()
    }

    private fun pump(fileId: Int, start: Long, end: Long, out: OutputStream, need: Long) {
        val lock = signals.getOrPut(fileId) { Object() }
        val gen = generations.getOrPut(fileId) { AtomicInteger() }.incrementAndGet()
        val live = liveReaders.getOrPut(fileId) { ConcurrentHashMap.newKeySet() }
        live.add(gen)
        // More than the box has room for: taken in parts, see [TgDisk.window].
        val window = TgDisk.window(freeSpace(), need, reserve())
        var askedTo = start + window
        var file = download(fileId, start, window)
        var pos = start
        var raf: RandomAccessFile? = null
        val buffer = ByteArray(CHUNK)
        // Real time (2026-12-21): progress updates wake the wait early, so counting wake-ups ended a "60 s" wait
        // in far less.
        var waitingSince = 0L
        var lastAsk = 0L
        var gone = 0
        /**
         * TDLib goes on counting bytes of a file that is not there any more (Android emptied the cache while the film
         * played), and the film hung for good. Three looks in a row, as TDLib itself moves a file when it is complete.
         */
        fun lost(): Boolean {
            val path = file.localPath()
            if (path.isEmpty() || File(path).exists()) { gone = 0; return false }
            file = runBlocking { TdClient.request(buildJsonObject { put("@type", "getFile"); put("file_id", fileId) }) }
            if (file.localPath().let { it.isEmpty() || File(it).exists() }) { gone = 0; return false }
            if (++gone < 3) return true
            gone = 0
            deleteLocal(fileId)
            file = download(fileId, pos, window)
            askedTo = pos + window
            return true
        }
        fun waitForBytes(askAgain: Boolean) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (waitingSince == 0L) { waitingSince = now; lastAsk = now }
            if (now - waitingSince >= STALL_LIMIT_MS) throw IOException("Telegram download stalled")
            // TDLib may have moved to another reader's offset or stopped: ask again for ours.
            if (askAgain && now - lastAsk >= 4_000L) { file = download(fileId, pos, window); askedTo = pos + window; lastAsk = now }
            synchronized(lock) { lock.wait(WAIT_STEP_MS) }
        }
        try {
            while (pos <= end) {
                if (lost()) {
                    runCatching { raf?.close() }
                    raf = null
                    waitForBytes(askAgain = false)
                    continue
                }
                val ready = runBlocking {
                    TdClient.request(buildJsonObject {
                        put("@type", "getFileDownloadedPrefixSize"); put("file_id", fileId); put("offset", pos)
                    })
                }.long("size")
                if (ready <= 0) {
                    // A newer reader that is still open (the player seeked and opened another connection): this one's
                    // player is gone, and asking TDLib for this offset again would pull the download away from it
                    // (2026-12-09). One that already closed (a short probe) does not count.
                    if (live.any { it > gen }) throw IOException("a newer reader took over")
                    if (window > 0L && pos >= askedTo) {
                        // All of this part was handed over. Without room for the next one, what is on disk goes first.
                        if (TgDisk.dropPlayed(freeSpace(), window, reserve())) {
                            runCatching { raf?.close() }
                            raf = null
                            deleteLocal(fileId)
                        }
                        file = download(fileId, pos, window)
                        askedTo = pos + window
                    }
                    waitForBytes(askAgain = true)
                    continue
                }
                var reader = raf
                if (reader == null) {
                    var path = file.localPath()
                    if (path.isEmpty()) {
                        file = runBlocking { TdClient.request(buildJsonObject { put("@type", "getFile"); put("file_id", fileId) }) }
                        path = file.localPath()
                    }
                    reader = if (path.isEmpty()) null else runCatching { RandomAccessFile(File(path), "r") }.getOrNull()
                    if (reader == null) {
                        // Not on disk where TDLib said (moved when it finished, or tidied): ask again for where it is.
                        file = runBlocking { TdClient.request(buildJsonObject { put("@type", "getFile"); put("file_id", fileId) }) }
                        waitForBytes(askAgain = false)
                        continue
                    }
                    raf = reader
                }
                val want = minOf(ready, end - pos + 1, CHUNK.toLong()).toInt()
                reader.seek(pos)
                val n = reader.read(buffer, 0, want)
                if (n <= 0) {
                    // The open file is not the one TDLib is writing any more (replaced or re-downloaded): open it again.
                    runCatching { reader.close() }
                    raf = null
                    file = runBlocking { TdClient.request(buildJsonObject { put("@type", "getFile"); put("file_id", fileId) }) }
                    waitForBytes(askAgain = false)
                    continue
                }
                waitingSince = 0L
                // The next part is asked for before this one ends, while there is room for both.
                if (window > 0L && pos + ready in askedTo..end && ready < window / 2 && !TgDisk.dropPlayed(freeSpace(), window, reserve())) {
                    file = download(fileId, pos + ready, window)
                    askedTo = pos + ready + window
                }
                out.write(buffer, 0, n)
                out.flush()
                pos += n
            }
            out.flush()
        } finally {
            live.remove(gen)
            runCatching { raf?.close() }
        }
    }

    private fun freeSpace(): Long = runCatching { appContext.cacheDir.usableSpace }.getOrDefault(Long.MAX_VALUE / 4)

    private fun reserve(): Long = TgDisk.reserve(runCatching { appContext.cacheDir.totalSpace }.getOrDefault(0L))

    private fun deleteLocal(fileId: Int) {
        runCatching { runBlocking { TdClient.request(buildJsonObject { put("@type", "deleteFile"); put("file_id", fileId) }) } }
    }

    /** Starts (or moves) TDLib's download of [fileId] to [offset], to the end of the file or for [limit] bytes. */
    private fun download(fileId: Int, offset: Long, limit: Long = 0L): JsonObject = runBlocking {
        TdClient.makeFolders()
        TdClient.request(buildJsonObject {
            put("@type", "downloadFile")
            put("file_id", fileId)
            put("priority", 32)
            put("offset", offset)
            put("limit", limit)
            put("synchronous", false)
        })
    }

    /**
     * A new viewing (nothing read for [IDLE_TIDY_MS], say the app was closed before its idle tidy) tidies too, sparing
     * the chat of the film about to play, so that film cannot be the one removed.
     */
    private fun beginReading(fileId: Int, chatId: Long, onDisk: Boolean, need: Long) {
        idleCancels.remove(fileId)?.cancel(false)
        idleTidy?.cancel(false); idleTidy = null
        val now = System.currentTimeMillis()
        val fresh = readers.values.all { it.get() <= 0 } && now - lastRead > IDLE_TIDY_MS
        val newFile = fileId != lastFileId
        lastFileId = fileId
        lastRead = now
        readers.getOrPut(fileId) { AtomicInteger() }.incrementAndGet()
        // A new film (or a new viewing) tidies too, so back-to-back films do not fill the box. The film about to play
        // is spared by its chat when part of it is already on disk; one not downloaded yet has nothing to lose.
        if (fresh || newFile) tidyCache(spareChat = if (onDisk) chatId else 0L, need = need)
    }

    /**
     * When nobody has read a file for a while (playback stopped), stop downloading it; once nothing at all is being
     * read, tidy the cache. Never while a film plays (2026-12-21): Telegram's cleanup removes any file not written
     * for an hour once the cache is over its limit, and a 4 GB film fully downloaded early in the evening is exactly
     * that, so a seek after the first hour deleted the film under the player (a Shield: freezes at 1:35, then it
     * would not start again). The tidy waits [IDLE_TIDY_MS] of nothing read, so a paused film is there to resume.
     */
    private fun endReading(fileId: Int) {
        lastRead = System.currentTimeMillis()
        val left = readers[fileId]?.decrementAndGet() ?: 0
        if (left > 0) return
        idleCancels[fileId] = timer.schedule({
            if ((readers[fileId]?.get() ?: 0) == 0) {
                TdClient.send(buildJsonObject { put("@type", "cancelDownloadFile"); put("file_id", fileId); put("only_if_pending", false) })
                idleCancels.remove(fileId)
                if (liveReaders[fileId].isNullOrEmpty()) { signals.remove(fileId); generations.remove(fileId); liveReaders.remove(fileId) }
                if (readers.values.all { it.get() <= 0 }) {
                    idleTidy?.cancel(false)
                    // Checked again when it fires: a reader that began and ended meanwhile must not count as idle.
                    idleTidy = timer.schedule({
                        if (readers.values.all { it.get() <= 0 } && System.currentTimeMillis() - lastRead >= IDLE_TIDY_MS) tidyCache()
                    }, IDLE_TIDY_MS, TimeUnit.MILLISECONDS)
                }
            }
        }, IDLE_CANCEL_MS, TimeUnit.MILLISECONDS)
    }

    /**
     * Keeps Telegram's films within their share of the storage ([TgDisk.tidy]), oldest first; only when idle, or before
     * a film starts ([need]: bytes it still has to bring). Films left in the middle are TDLib's "unknown" files: until
     * 2027-01-02 they were not in the list, so they stayed on the box for good.
     */
    private fun tidyCache(spareChat: Long = 0L, need: Long = 0L) {
        val now = System.currentTimeMillis()
        val free = freeSpace()
        val tidy = TgDisk.tidy(free, TgDisk.held(appContext.cacheDir), need, reserve())
        if (now - lastTidy < 10 * 60_000L && free - need >= reserve()) return
        lastTidy = now
        TdClient.send(buildJsonObject {
            put("@type", "optimizeStorage")
            put("size", tidy.maxBytes)
            put("ttl", 3 * 24 * 3600)
            put("count", -1)
            put("immunity_delay", tidy.immunitySeconds)
            put("file_types", JsonArray(listOf(
                buildJsonObject { put("@type", "fileTypeVideo") },
                buildJsonObject { put("@type", "fileTypeDocument") },
                buildJsonObject { put("@type", "fileTypeUnknown") }
            )))
            put("chat_ids", JsonArray(emptyList()))
            put("exclude_chat_ids", JsonArray(if (spareChat != 0L) listOf(kotlinx.serialization.json.JsonPrimitive(spareChat)) else emptyList()))
            put("return_deleted_file_statistics", false)
            put("chat_limit", 0)
        })
    }

    private fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "avi" -> "video/x-msvideo"
        "ts" -> "video/mp2t"
        "mov" -> "video/quicktime"
        else -> "video/mp4"
    }

    private fun status(out: OutputStream, code: Int, text: String) {
        write(out, "HTTP/1.1 $code $text\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
        out.flush()
    }

    private fun write(out: OutputStream, text: String) = out.write(text.toByteArray(Charsets.ISO_8859_1))

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString().trimEnd('\r')
            if (sb.length > 8192) throw IOException("header too long")
            sb.append(c.toChar())
        }
    }

    private fun JsonObject.long(name: String): Long = this[name].str()?.toLongOrNull() ?: 0L
    private fun JsonObject.localPath(): String = this["local"]?.jsonObject?.get("path").str().orEmpty()
}
