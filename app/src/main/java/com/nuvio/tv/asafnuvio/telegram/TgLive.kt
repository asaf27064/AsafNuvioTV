package com.nuvio.tv.asafnuvio.telegram

import android.util.Base64
import android.util.Log
import com.nuvio.tv.asafnuvio.AsafNuvioLink
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap

/**
 * AsafNuvio TV: live broadcasts of the viewer's Telegram channels and groups (Asaf, 2026-12-04: "שידורים חיים שנחשבים
 * גם כשיחות וידאו"). A broadcast (a group call that streams, or a video chat) is read the way Telegram's own apps
 * read it as a listener: getGroupCallStreams says where the stream ends now, getGroupCallStreamSegment gives one
 * segment (1000/2^scale ms). Each segment is Telegram's header (tgcalls VideoStreamingPart: signature 0xa12e810d, the
 * container's name, an active mask, events) followed by a whole file in that container. [TgStreamServer] serves them
 * as a live HLS list, so the ordinary player plays it.
 *
 * First version: what the container really is in a channel's broadcast is only seen live, so the app tells the site
 * (anonymously: container name, sizes, errors; no chat, no user) the first time it plays one.
 */
object TgLive {
    private const val TAG = "AsafNuvioTgLive"
    const val WINDOW = 5

    data class LiveChat(val chatId: Long, val title: String, val groupCallId: Int, val rtmp: Boolean)
    data class Stream(val channel: Int, val scale: Int, val endMs: Long)

    /** The container named in each call's segments, as seen. */
    val containers = ConcurrentHashMap<Int, String>()
    private val reported = ConcurrentHashMap.newKeySet<String>()
    private val joined = ConcurrentHashMap.newKeySet<Int>()

    /** The viewer's chats that are broadcasting right now. */
    suspend fun liveNow(): List<LiveChat> = TdClient.allChatIds().mapNotNull { chatId -> liveChat(chatId) }

    /** The chat's broadcast, when it has one going now. */
    suspend fun liveChat(chatId: Long): LiveChat? {
        val chat = runCatching { TdClient.request(buildJsonObject { put("@type", "getChat"); put("chat_id", chatId) }) }.getOrNull() ?: return null
        val gc = chat["video_chat"]?.jsonObject?.get("group_call_id").str()?.toIntOrNull() ?: 0
        if (gc == 0) return null
        val call = runCatching { TdClient.request(buildJsonObject { put("@type", "getGroupCall"); put("group_call_id", gc) }) }.getOrNull() ?: return null
        if (call["is_active"].str() != "true") return null
        return LiveChat(chatId, chat["title"].str().orEmpty().ifBlank { "Telegram" }, gc, call["is_rtmp_stream"].str() == "true")
    }

    /** Where the call's stream is now; joins as a listener once if Telegram asks for it. */
    suspend fun stream(groupCallId: Int): Stream? {
        suspend fun ask(): List<Stream> = TdClient.request(buildJsonObject { put("@type", "getGroupCallStreams"); put("group_call_id", groupCallId) })["streams"]
            ?.jsonArray?.mapNotNull { s ->
                val o = s.jsonObject
                Stream(o["channel_id"].str()?.toIntOrNull() ?: return@mapNotNull null, o["scale"].str()?.toIntOrNull() ?: 0, o["time_offset"].str()?.toLongOrNull() ?: return@mapNotNull null)
            }.orEmpty()
        val first = runCatching { ask() }
        val streams = first.getOrNull() ?: run {
            report("streams_error", mapOf("error" to (first.exceptionOrNull()?.message ?: "?")))
            if (!joined.add(groupCallId)) return null
            val join = runCatching {
                TdClient.request(buildJsonObject {
                    put("@type", "joinVideoChat"); put("group_call_id", groupCallId)
                    put("join_parameters", buildJsonObject {
                        val ssrc = kotlin.random.Random.nextInt(100_000, 900_000)
                        put("@type", "groupCallJoinParameters"); put("audio_source_id", ssrc)
                        put("payload", joinPayload(ssrc))
                        put("is_muted", true); put("is_my_video_enabled", false)
                    })
                    put("invite_hash", "")
                })
            }
            report("join", mapOf("ok" to join.isSuccess.toString(), "error" to (join.exceptionOrNull()?.message ?: ""),
                "stream" to (join.getOrNull()?.get("text").str()?.contains("\"stream\":true") == true).toString()))
            runCatching { ask() }.getOrNull() ?: return null
        }
        if (streams.isNotEmpty()) report("streams", mapOf("count" to streams.size.toString(), "channels" to streams.joinToString(",") { "${it.channel}/${it.scale}" }))
        return streams.firstOrNull()
    }

    /**
     * A listener's join: Telegram wants a WebRTC-shaped payload whose ssrc is the audio source id. The old empty one
     * (ssrc 0) was refused as GROUPCALL_SSRC_DUPLICATE_MUCH (2026-12-06, a user's channel broadcast). A stream-only
     * listener never opens the connection, so random credentials are enough to be let in.
     */
    private fun joinPayload(ssrc: Int): String {
        val abc = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        fun word(n: Int) = (1..n).map { abc[kotlin.random.Random.nextInt(abc.length)] }.joinToString("")
        val fp = (1..32).joinToString(":") { kotlin.random.Random.nextInt(256).toString(16).padStart(2, '0').uppercase() }
        return "{\"ufrag\":\"${word(4)}\",\"pwd\":\"${word(24)}\",\"fingerprints\":[{\"hash\":\"sha-256\",\"setup\":\"active\",\"fingerprint\":\"$fp\"}],\"ssrc\":$ssrc}"
    }

    /** One segment, Telegram's header taken off; the container's name and the file. */
    suspend fun segment(groupCallId: Int, channel: Int, scale: Int, offsetMs: Long): Pair<String, ByteArray>? {
        val data = runCatching {
            TdClient.request(buildJsonObject {
                put("@type", "getGroupCallStreamSegment"); put("group_call_id", groupCallId); put("time_offset", offsetMs)
                put("scale", scale); put("channel_id", channel)
                put("video_quality", buildJsonObject { put("@type", "groupCallVideoQualityFull") })
            }, timeoutMs = 15_000)
        }.getOrElse { report("segment_error", mapOf("error" to (it.message ?: "?"))); return null }
        val raw = data["data"].str()?.let { Base64.decode(it, Base64.DEFAULT) } ?: return null
        val parsed = strip(raw)
        if (parsed == null) {
            report("header_unknown", mapOf("size" to raw.size.toString(), "head" to raw.take(16).joinToString("") { "%02x".format(it) }))
            return "raw" to raw
        }
        containers[groupCallId] = parsed.first
        report("segment", mapOf("container" to parsed.first, "size" to parsed.second.size.toString(),
            "head" to parsed.second.take(12).joinToString("") { "%02x".format(it) }, "boxes" to boxes(parsed.second)))
        return parsed
    }

    /** The file's top-level MP4 boxes and those inside moov/moof (whether it is fragmented, where time starts). */
    private fun boxes(d: ByteArray): String {
        fun walk(from: Int, to: Int, depth: Int): String {
            val out = mutableListOf<String>()
            var p = from
            while (p + 8 <= to && out.size < 12) {
                val size = ByteBuffer.wrap(d, p, 4).int.toLong() and 0xffffffffL
                val type = String(d, p + 4, 4, Charsets.ISO_8859_1)
                val end = if (size < 8) to else minOf(to.toLong(), p + size).toInt()
                out += if (depth == 0 && (type == "moov" || type == "moof" || type == "traf")) "$type(${walk(p + 8, end, 1)})"
                    else if (depth == 1 && type == "traf") "$type(${walk(p + 8, end, 2)})"
                    else if (type == "tfdt" && p + 16 <= end) "tfdt=" + (if (d[p + 8].toInt() == 1 && p + 20 <= end) ByteBuffer.wrap(d, p + 12, 8).long else (ByteBuffer.wrap(d, p + 12, 4).int.toLong() and 0xffffffffL))
                    else type
                if (size < 8) break
                p = end
            }
            return out.joinToString(",")
        }
        return runCatching { walk(0, d.size, 0) }.getOrDefault("?").take(280)
    }

    /** tgcalls consumeVideoStreamInfo, every event read. */
    internal fun strip(data: ByteArray): Pair<String, ByteArray>? {
        val b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        fun int(): Int? = if (b.remaining() >= 4) b.int else null
        fun str(): String? {
            if (b.remaining() < 1) return null
            val first = b.get().toInt() and 0xff
            val len: Int
            val pad: Int
            if (first == 254) {
                if (b.remaining() < 3) return null
                len = (b.get().toInt() and 0xff) or ((b.get().toInt() and 0xff) shl 8) or ((b.get().toInt() and 0xff) shl 16)
                pad = (4 - len % 4) % 4
            } else {
                len = first
                pad = (4 - (len + 1) % 4) % 4
            }
            if (b.remaining() < len + pad) return null
            val bytes = ByteArray(len).also { b.get(it) }
            b.position(b.position() + pad)
            return String(bytes, Charsets.UTF_8)
        }
        if (int() != 0xa12e810d.toInt()) return null
        val container = str() ?: return null
        int() ?: return null // active mask
        val events = int() ?: return null
        repeat(events.coerceIn(0, 64)) { int() ?: return null; str() ?: return null; int() ?: return null; int() ?: return null }
        val rest = ByteArray(b.remaining()).also { b.get(it) }
        return container to rest
    }

    /** Anonymous, once per kind and value: what a broadcast looks like (container, sizes, errors). */
    fun report(kind: String, info: Map<String, String>) {
        val key = kind + info.entries.joinToString { "${it.key}=${it.value.take(40)}" }
        if (!reported.add(key) || reported.size > 50) return
        Thread {
            runCatching {
                val body = buildJsonObject {
                    put("kind", "tglive.$kind")
                    put("info", JsonObject(info.mapValues { JsonPrimitive(it.value.take(300)) }))
                }.toString().toByteArray()
                val conn = (URL("${AsafNuvioLink.SITE}/api/app/diag").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; doOutput = true; connectTimeout = 10_000; readTimeout = 10_000
                    setRequestProperty("content-type", "application/json")
                }
                conn.outputStream.use { it.write(body) }
                conn.responseCode
                conn.disconnect()
            }.onFailure { Log.w(TAG, "report failed: ${it.javaClass.simpleName}") }
        }.apply { isDaemon = true }.start()
    }
}
