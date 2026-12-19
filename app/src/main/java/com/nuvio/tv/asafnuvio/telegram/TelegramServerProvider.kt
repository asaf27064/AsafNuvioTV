package com.nuvio.tv.asafnuvio.telegram

import android.content.Context
import com.nuvio.tv.data.mediaserver.ServerCandidate
import com.nuvio.tv.data.mediaserver.ServerCapability
import com.nuvio.tv.data.mediaserver.ServerException
import com.nuvio.tv.data.mediaserver.ServerFailure
import com.nuvio.tv.data.mediaserver.ServerItemDetails
import com.nuvio.tv.data.mediaserver.ServerItemRef
import com.nuvio.tv.data.mediaserver.ServerLibrary
import com.nuvio.tv.data.mediaserver.ServerLibraryFilter
import com.nuvio.tv.data.mediaserver.ServerMediaKind
import com.nuvio.tv.data.mediaserver.ServerPage
import com.nuvio.tv.data.mediaserver.ServerPlayMethod
import com.nuvio.tv.data.mediaserver.ServerPlaybackRequest
import com.nuvio.tv.data.mediaserver.ServerPlaybackSession
import com.nuvio.tv.data.mediaserver.ServerPlaybackTarget
import com.nuvio.tv.data.mediaserver.ServerProvider
import com.nuvio.tv.data.mediaserver.ServerSession
import com.nuvio.tv.data.mediaserver.ServerSort
import com.nuvio.tv.data.mediaserver.ServerThumbnailFormat
import com.nuvio.tv.data.mediaserver.ServerTitle
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * AsafNuvio TV: the viewer's Telegram groups and channels as a media server (Asaf, 2026-12-04: "קבוצות שיש לי בטלגרם
 * יופיעו באפליקציה כמו שמופיע סרט וסדרה"). Each group or channel is a library the viewer can switch on, which becomes
 * a row on Home; each video in it is a title that plays through [TgStreamServer]. The connection lives on this device
 * only (never synced to the account): the Telegram session is this device's.
 */
class TelegramServerProvider(private val context: Context) : ServerProvider {
    override val id: String = ID
    override val displayName: String = "Telegram"
    // SEARCH: the app's search asks Telegram with exactly what was typed.
    override val capabilities: Set<ServerCapability> = setOf(ServerCapability.SEARCH)
    override val minimumVersion: String = "0"
    override val thumbnailFormat: ServerThumbnailFormat? = null

    private class Item(val chatId: Long, val messageId: Long, val fileId: Int, val name: String, val caption: String,
                       val size: Long, val durationS: Int, val date: Long, val thumbFileId: Int?, val height: Int)

    /** Per chat, the videos read so far, newest first, and where TDLib's search goes on from. */
    private class ChatList(val items: MutableList<Item> = mutableListOf(), var fromVideo: Long = 0, var fromDoc: Long = 0,
                           var videoDone: Boolean = false, var docDone: Boolean = false, val at: Long = System.currentTimeMillis(),
                           @Volatile var live: TgLive.LiveChat? = null)
    private val lists = ConcurrentHashMap<Long, ChatList>()

    private suspend fun ready() {
        if (!TdClient.ensureReady(context, 8_000)) throw ServerException(ServerFailure.AUTH_REQUIRED, "Telegram is not signed in")
    }

    override suspend fun libraries(session: ServerSession): List<ServerLibrary> {
        ready()
        val chats = TdClient.allChatIds()
        // The viewer's Telegram folders first, then each group and channel.
        val folders = TdClient.folders().map { (id, name) -> ServerLibrary(id = "f$id", name = "📁 $name", kind = ServerMediaKind.MOVIE, selected = false) }
        // The broadcasts going on now in all the viewer's chats, as on the phone: on from the start (every broadcast in
        // one row, a viewer asked, 2026-12-11).
        val live = ServerLibrary(id = LIVE_LIBRARY, name = "🔴 שידורים חיים עכשיו", kind = ServerMediaKind.MOVIE, selected = true)
        return listOf(live) + folders + chats.mapNotNull { chatId ->
            val chat = runCatching { TdClient.request(buildJsonObject { put("@type", "getChat"); put("chat_id", chatId) }) }.getOrNull() ?: return@mapNotNull null
            val type = chat["type"]?.jsonObject?.get("@type").str()
            // Groups and channels; private chats and bots stay out.
            if (type != "chatTypeSupergroup" && type != "chatTypeBasicGroup") return@mapNotNull null
            ServerLibrary(id = chatId.toString(), name = chat["title"].str().orEmpty().ifBlank { "Telegram" }, kind = ServerMediaKind.MOVIE, selected = false)
        }
    }

    override suspend fun libraryPage(
        session: ServerSession,
        library: ServerLibrary,
        start: Int,
        limit: Int,
        sort: ServerSort,
        genreId: String?,
        filter: ServerLibraryFilter
    ): ServerPage<ServerTitle> {
        ready()
        if (library.id == LIVE_LIBRARY) {
            val live = if (start == 0) TgLive.liveNow() else emptyList()
            return ServerPage(live.map { liveTitle(session, it) }, live.size)
        }
        if (library.id.startsWith("f")) return folderPage(session, library.id.drop(1).toIntOrNull() ?: throw ServerException(ServerFailure.NOT_FOUND), start, limit)
        val chatId = library.id.toLongOrNull() ?: throw ServerException(ServerFailure.NOT_FOUND)
        var list = lists[chatId]
        if (list == null || (start == 0 && System.currentTimeMillis() - list.at > REFRESH_MS)) list = ChatList().also { lists[chatId] = it }
        // A channel's broadcast stands first in its own row, and a channel with neither a broadcast now nor videos
        // shows one tile that says so (D Av, 2026-12-08: sports channels switched on in the Home layout never showed
        // on Home, because Home drops an empty row). Asked again at the row's first page; later pages keep the count.
        if (start == 0) list.live = runCatching { TgLive.liveChat(chatId) }.getOrNull()
        val shift = if (list.live != null) 1 else 0
        val from = (start - shift).coerceAtLeast(0)
        val want = if (start == 0) limit - shift else limit
        while (list.items.size < from + want && !(list.videoDone && list.docDone)) more(chatId, list)
        val page = list.items.drop(from).take(want).map { title(session, it) }
        val head = if (start == 0) listOfNotNull(list.live?.let { liveTitle(session, it) }) else emptyList()
        if (start == 0 && head.isEmpty() && page.isEmpty()) return ServerPage(listOf(idleTitle(session, chatId, library.name)), 1)
        return ServerPage(head + page, if (list.videoDone && list.docDone) list.items.size + shift else null)
    }

    /**
     * A folder's videos, newest first: a search over the folder's chats (no words), then its chats one by one if Telegram wants words.
     * The folder's broadcasts going now stand first (D Av, 2026-12-19: a folder of the sports channels he picked is then a live
     * row of those channels only, where the "live now" row holds every broadcast of every chat). Asked again at the first page.
     */
    private suspend fun folderPage(session: ServerSession, folderId: Int, start: Int, limit: Int): ServerPage<ServerTitle> {
        val key = -1_000_000L - folderId
        if (start == 0) folderLive[folderId] = runCatching { folderChatIds(folderId).mapNotNull { TgLive.liveChat(it) } }.getOrDefault(emptyList())
        val live = folderLive[folderId].orEmpty()
        var list = lists[key]
        if (list == null || (start == 0 && System.currentTimeMillis() - list.at > REFRESH_MS)) {
            val items = runCatching { globalSearch("", 100, buildJsonObject { put("@type", "chatListFolder"); put("chat_folder_id", folderId) }) }.getOrNull()?.takeIf { it.isNotEmpty() }
                ?: run {
                    val chats = folderChatIds(folderId, 30)
                    chats.flatMap { c -> runCatching { search(c, "searchMessagesFilterVideo", 0) + search(c, "searchMessagesFilterDocument", 0) }.getOrDefault(emptyList()) }
                        .mapNotNull(::item).sortedByDescending { it.date }
                }
            list = ChatList(items.toMutableList(), videoDone = true, docDone = true).also { lists[key] = it }
        }
        val head = if (start == 0) live.map { liveTitle(session, it) } else emptyList()
        val page = list.items.drop((start - live.size).coerceAtLeast(0)).take((limit - head.size).coerceAtLeast(0)).map { title(session, it) }
        return ServerPage(head + page, list.items.size + live.size)
    }

    /** The groups and channels in one of the viewer's Telegram folders. */
    private suspend fun folderChatIds(folderId: Int, limit: Int = 100): List<Long> = TdClient.request(buildJsonObject {
        put("@type", "getChats"); put("chat_list", buildJsonObject { put("@type", "chatListFolder"); put("chat_folder_id", folderId) }); put("limit", limit)
    })["chat_ids"]?.jsonArray.orEmpty().mapNotNull { it.str()?.toLongOrNull() }

    /** Per folder, its broadcasts going now, read at the folder row's first page. */
    private val folderLive = java.util.concurrent.ConcurrentHashMap<Int, List<TgLive.LiveChat>>()

    /** Telegram's own message search over [chatList] (all chats when null): videos and video files. */
    private suspend fun globalSearch(query: String, limit: Int, chatList: JsonObject? = null): List<Item> {
        val seen = HashSet<Long>()
        return listOf("searchMessagesFilterVideo", "searchMessagesFilterDocument").flatMap { filter ->
            TdClient.request(buildJsonObject {
                put("@type", "searchMessages")
                put("chat_list", chatList ?: kotlinx.serialization.json.JsonNull)
                put("query", query)
                put("offset", "")
                put("limit", limit)
                put("filter", buildJsonObject { put("@type", filter) })
                put("chat_type_filter", kotlinx.serialization.json.JsonNull)
                put("min_date", 0)
                put("max_date", 0)
            })["messages"]?.jsonArray.orEmpty().mapNotNull { item(it.jsonObject) }
        }.filter { seen.add(it.chatId * 1_000_003L + it.messageId) }.sortedByDescending { it.date }
    }

    override suspend fun search(
        session: ServerSession,
        kind: ServerMediaKind,
        libraries: List<ServerLibrary>,
        query: String,
        limit: Int
    ): List<ServerTitle> {
        if (kind != ServerMediaKind.MOVIE || query.isBlank()) return emptyList()
        ready()
        return globalSearch(query.trim(), 50).take(limit).map { title(session, it) }
    }

    /** One more batch of the chat's videos and video files, merged newest first. */
    private suspend fun more(chatId: Long, list: ChatList) {
        val got = mutableListOf<Item>()
        if (!list.videoDone) {
            val msgs = search(chatId, "searchMessagesFilterVideo", list.fromVideo)
            if (msgs.isEmpty()) list.videoDone = true else list.fromVideo = msgs.last()["id"].str()?.toLongOrNull() ?: 0
            got += msgs.mapNotNull(::item)
        }
        if (!list.docDone) {
            val msgs = search(chatId, "searchMessagesFilterDocument", list.fromDoc)
            if (msgs.isEmpty()) list.docDone = true else list.fromDoc = msgs.last()["id"].str()?.toLongOrNull() ?: 0
            got += msgs.mapNotNull(::item)
        }
        val seen = list.items.map { it.messageId }.toHashSet()
        list.items += got.filter { seen.add(it.messageId) }
        list.items.sortByDescending { it.messageId }
    }

    private suspend fun search(chatId: Long, filter: String, from: Long): List<JsonObject> =
        TdClient.request(buildJsonObject {
            put("@type", "searchChatMessages")
            put("chat_id", chatId)
            put("query", "")
            put("from_message_id", from)
            put("offset", 0)
            put("limit", 50)
            put("filter", buildJsonObject { put("@type", filter) })
        })["messages"]?.jsonArray.orEmpty().map { it.jsonObject }

    private fun item(message: JsonObject): Item? {
        val content = message["content"]?.jsonObject ?: return null
        val chatId = message["chat_id"].str()?.toLongOrNull() ?: return null
        val messageId = message["id"].str()?.toLongOrNull() ?: return null
        val caption = content["caption"]?.jsonObject?.get("text").str().orEmpty()
        val (media, file) = when (content["@type"].str()) {
            "messageVideo" -> content["video"]?.jsonObject?.let { it to it["video"]?.jsonObject } ?: return null
            "messageDocument" -> {
                val doc = content["document"]?.jsonObject ?: return null
                val mime = doc["mime_type"].str().orEmpty()
                val ext = doc["file_name"].str().orEmpty().substringAfterLast('.', "").lowercase()
                if (!mime.startsWith("video/") && ext !in VIDEO_EXT) return null
                doc to doc["document"]?.jsonObject
            }
            else -> return null
        }
        file ?: return null
        val size = file["size"].str()?.toLongOrNull()?.takeIf { it > 0 } ?: file["expected_size"].str()?.toLongOrNull() ?: 0L
        if (size in 1 until MIN_BYTES) return null
        return Item(
            chatId = chatId,
            messageId = messageId,
            fileId = file["id"].str()?.toIntOrNull() ?: return null,
            name = media["file_name"].str().orEmpty(),
            caption = caption,
            size = size,
            durationS = media["duration"].str()?.toIntOrNull() ?: 0,
            date = message["date"].str()?.toLongOrNull() ?: 0L,
            thumbFileId = media["thumbnail"]?.jsonObject?.get("file")?.jsonObject?.get("id").str()?.toIntOrNull(),
            height = media["height"].str()?.toIntOrNull() ?: 0
        )
    }

    private fun shownName(it: Item): String =
        it.caption.lineSequence().map { l -> l.trim() }.firstOrNull { l -> l.isNotEmpty() }?.take(90)
            ?: it.name.substringBeforeLast('.').replace('.', ' ').replace('_', ' ').trim().ifBlank { "Telegram" }

    private fun thumb(it: Item): String? = it.thumbFileId?.let { id -> TgStreamServer.thumbUrlFor(context, id) }

    private fun released(it: Item): String? = it.date.takeIf { d -> d > 0 }?.let { d -> SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(d * 1000)) }

    private fun title(session: ServerSession, it: Item): ServerTitle = ServerTitle(
        MetaPreview(
            id = ServerItemRef(session.connection.id, "${it.chatId}_${it.messageId}").encode(),
            type = ContentType.MOVIE,
            name = shownName(it),
            poster = thumb(it),
            posterShape = PosterShape.LANDSCAPE,
            background = thumb(it),
            logo = null,
            description = it.caption.ifBlank { null },
            releaseInfo = released(it)?.take(4),
            imdbRating = null,
            genres = emptyList()
        )
    )

    private fun liveTitle(session: ServerSession, chat: TgLive.LiveChat): ServerTitle = ServerTitle(
        MetaPreview(
            id = ServerItemRef(session.connection.id, "live_${chat.chatId}").encode(),
            type = ContentType.MOVIE,
            name = "🔴 ${chat.title}",
            poster = null,
            posterShape = PosterShape.LANDSCAPE,
            background = null,
            logo = null,
            description = LIVE_TEXT,
            releaseInfo = null,
            imdbRating = null,
            genres = emptyList()
        )
    )

    private fun idleTitle(session: ServerSession, chatId: Long, name: String): ServerTitle = ServerTitle(
        MetaPreview(
            id = ServerItemRef(session.connection.id, "live_$chatId").encode(),
            type = ContentType.MOVIE,
            name = name,
            poster = null,
            posterShape = PosterShape.LANDSCAPE,
            background = null,
            logo = null,
            description = IDLE_TEXT,
            releaseInfo = null,
            imdbRating = null,
            genres = emptyList()
        )
    )

    private suspend fun chatTitle(chatId: Long): String =
        runCatching { TdClient.request(buildJsonObject { put("@type", "getChat"); put("chat_id", chatId) })["title"].str() }
            .getOrNull().orEmpty().ifBlank { "Telegram" }

    private fun liveChatId(itemId: String): Long = itemId.removePrefix("live_").toLongOrNull() ?: throw ServerException(ServerFailure.NOT_FOUND)

    private fun simpleMeta(id: String, name: String, description: String): Meta = Meta(
        id = id,
        type = ContentType.MOVIE,
        name = name,
        poster = null,
        posterShape = PosterShape.LANDSCAPE,
        background = null,
        logo = null,
        description = description,
        releaseInfo = null,
        imdbRating = null,
        genres = emptyList(),
        runtime = null,
        director = emptyList(),
        cast = emptyList(),
        videos = emptyList(),
        country = null,
        awards = null,
        language = null,
        links = emptyList(),
        released = null
    )

    private suspend fun message(itemId: String): Item {
        val chatId = itemId.substringBefore('_').toLongOrNull()
        val messageId = itemId.substringAfter('_', "").toLongOrNull()
        if (chatId == null || messageId == null) throw ServerException(ServerFailure.NOT_FOUND)
        ready()
        val msg = runCatching { TdClient.request(buildJsonObject { put("@type", "getMessage"); put("chat_id", chatId); put("message_id", messageId) }) }
            .getOrElse { throw ServerException(ServerFailure.NOT_FOUND) }
        return item(msg) ?: throw ServerException(ServerFailure.NOT_FOUND)
    }

    override suspend fun details(session: ServerSession, itemId: String): ServerItemDetails {
        if (itemId.startsWith("live_")) {
            ready()
            val chatId = liveChatId(itemId)
            val id = ServerItemRef(session.connection.id, itemId).encode()
            val chat = TgLive.liveChat(chatId)
            val meta = if (chat != null) simpleMeta(id, "🔴 ${chat.title}", LIVE_TEXT) else simpleMeta(id, chatTitle(chatId), IDLE_TEXT)
            return ServerItemDetails(meta, com.nuvio.tv.core.tracking.TrackingExternalIds())
        }
        val it = message(itemId)
        val meta = Meta(
            id = ServerItemRef(session.connection.id, itemId).encode(),
            type = ContentType.MOVIE,
            name = shownName(it),
            poster = thumb(it),
            posterShape = PosterShape.LANDSCAPE,
            background = thumb(it),
            logo = null,
            description = listOf(it.caption, it.name).filter { s -> s.isNotBlank() }.distinct().joinToString("\n\n").ifBlank { null },
            releaseInfo = released(it)?.take(4),
            imdbRating = null,
            genres = emptyList(),
            runtime = it.durationS.takeIf { d -> d > 0 }?.let { d -> "${(d / 60).coerceAtLeast(1)} min" },
            director = emptyList(),
            cast = emptyList(),
            videos = emptyList(),
            country = null,
            awards = null,
            language = null,
            links = emptyList(),
            released = released(it)
        )
        return ServerItemDetails(meta, com.nuvio.tv.core.tracking.TrackingExternalIds())
    }

    override suspend fun candidates(session: ServerSession, itemId: String): List<ServerCandidate> {
        if (itemId.startsWith("live_")) {
            ready()
            val chat = TgLive.liveChat(liveChatId(itemId)) ?: return emptyList()
            return listOf(
                ServerCandidate(
                    target = ServerPlaybackTarget(ServerItemRef(session.connection.id, itemId), "live:${chat.groupCallId}"),
                    title = "🔴 Telegram",
                    filename = null,
                    sizeBytes = null,
                    durationMs = null
                )
            )
        }
        val it = message(itemId)
        return listOf(
            ServerCandidate(
                target = ServerPlaybackTarget(ServerItemRef(session.connection.id, itemId), it.fileId.toString()),
                title = listOfNotNull("Telegram", quality(it)).joinToString(" "),
                filename = it.name.ifBlank { null },
                sizeBytes = it.size.takeIf { s -> s > 0 },
                durationMs = it.durationS.takeIf { d -> d > 0 }?.times(1000L)
            )
        )
    }

    private fun quality(it: Item): String? {
        val t = "${it.name} ${it.caption}".lowercase(Locale.ROOT)
        return when {
            it.height >= 1800 || "2160p" in t -> "4K"
            it.height >= 1000 || "1080p" in t -> "1080p"
            it.height >= 700 || "720p" in t -> "720p"
            else -> null
        }
    }

    override suspend fun preparePlayback(session: ServerSession, request: ServerPlaybackRequest): ServerPlaybackSession {
        val itemId = request.target.item.itemId
        if (itemId.startsWith("live_")) {
            ready()
            val chat = TgLive.liveChat(liveChatId(itemId)) ?: throw ServerException(ServerFailure.NOT_FOUND, "The broadcast has ended")
            return ServerPlaybackSession(
                target = request.target,
                mediaSourceId = "live:${chat.groupCallId}",
                url = TgStreamServer.liveUrlFor(context, chat.groupCallId),
                headers = emptyMap(),
                subtitles = emptyList(),
                playSessionId = null,
                playMethod = ServerPlayMethod.DIRECT_PLAY
            )
        }
        val it = message(itemId)
        return ServerPlaybackSession(
            target = request.target,
            mediaSourceId = it.fileId.toString(),
            url = TgStreamServer.urlFor(context, it.fileId, it.name.ifBlank { "video.mp4" }, it.chatId, it.messageId),
            headers = emptyMap(),
            subtitles = emptyList(),
            playSessionId = null,
            playMethod = ServerPlayMethod.DIRECT_PLAY
        )
    }

    companion object {
        const val ID = "asafnuvio-telegram"
        // "live-now" since 2026-12-11 (was "live"): a new id, so the row starts on once for everyone who had it off.
        private const val LIVE_LIBRARY = "live-now"
        private const val LIVE_TEXT = "שידור חי בטלגרם"
        private const val IDLE_TEXT = "הערוץ לא משדר כרגע. כשיתחיל שידור, הוא יופיע כאן ראשון."
        private const val REFRESH_MS = 10 * 60_000L
        private const val MIN_BYTES = 20L * 1024 * 1024
        private val VIDEO_EXT = setOf("mkv", "mp4", "avi", "m4v", "ts", "webm", "mov", "wmv")
    }
}

private fun JsonArray?.orEmpty(): JsonArray = this ?: JsonArray(emptyList())
