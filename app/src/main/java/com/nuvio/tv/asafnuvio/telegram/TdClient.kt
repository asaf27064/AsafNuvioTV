package com.nuvio.tv.asafnuvio.telegram

import android.content.Context
import android.os.Build
import android.util.Log
import com.nuvio.tv.BuildConfig
import io.github.up9cloud.td.JsonClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** Where the viewer's Telegram sign-in stands. */
sealed class TgAuth {
    data object Unavailable : TgAuth()          // this build has no Telegram app id
    data object Idle : TgAuth()                 // not started
    data object Starting : TgAuth()
    data object NeedLogin : TgAuth()            // signed out: offer the QR
    data class Qr(val link: String) : TgAuth()  // scan this in Telegram on the phone
    data class Code(val phone: String, val viaApp: Boolean) : TgAuth() // the code Telegram sent (to its app, or by SMS)
    data class Password(val hint: String) : TgAuth()
    data class Ready(val name: String) : TgAuth()
    data class Error(val message: String) : TgAuth()
}

class TdException(val code: Int, message: String) : Exception(message)

/**
 * AsafNuvio TV: TDLib (Telegram's official library) through its JSON interface, one client per Nuvio profile
 * (Asaf, 2026-12-05: a Telegram signed in on one profile showed on every profile). Each profile keeps its own session
 * in its own TDLib database on this device (profile 1 in "tdlib", as before, the others in "tdlib-p<id>"); the
 * active profile's client answers [request], and [auth] is the active profile's sign-in.
 */
object TdClient {
    private const val TAG = "AsafNuvioTd"
    /** [TgAuth.Error] for a step only Telegram's own app can do. */
    const val STEP_NEEDS_TELEGRAM = "STEP_NEEDS_TELEGRAM"
    private val json = Json { ignoreUnknownKeys = true }

    @dagger.hilt.EntryPoint
    @dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
    interface Profiles {
        fun profiles(): com.nuvio.tv.core.profile.ProfileManager
    }

    private val clients = ConcurrentHashMap<Int, Int>()          // profile -> TDLib client
    private val profileOfClient = ConcurrentHashMap<Int, Int>()  // TDLib client -> profile
    private val authOf = ConcurrentHashMap<Int, TgAuth>()        // profile -> its sign-in
    private val foldersOf = ConcurrentHashMap<Int, List<Pair<Int, String>>>() // profile -> its chat folders (id, name)

    /** The active profile's Telegram folders (id, name), as TDLib last sent them. */
    fun folders(): List<Pair<Int, String>> = foldersOf[profile].orEmpty()
    @Volatile private var profile = 1
    @Volatile private var receiver: Thread? = null
    @Volatile private var watching = false
    private lateinit var appContext: Context
    private val nextExtra = AtomicLong(1)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JsonObject>>()

    private val clientId: Int get() = clients[profile] ?: -1

    private val signInScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    /** TDLib's own word on the way to Telegram's servers ("connectionStateReady"...), for a sign-in that does not move. */
    @Volatile var connection: String = ""
        private set
    private val messagesRead = AtomicLong(0)

    /** For problem reports: TDLib keeps the file details of every message it read in memory until the app closes. */
    fun reportLine(): String? = if (clients.isEmpty()) null else
        "on, ${messagesRead.get()} messages read this run, index ${TgIndex.size()}"

    private val _auth = MutableStateFlow<TgAuth>(if (available()) TgAuth.Idle else TgAuth.Unavailable)
    val auth: StateFlow<TgAuth> = _auth.asStateFlow()

    private val _updates = MutableSharedFlow<JsonObject>(extraBufferCapacity = 512)
    /** Every TDLib update, for the parts that follow files and messages. */
    val updates: SharedFlow<JsonObject> = _updates.asSharedFlow()

    fun available(): Boolean = BuildConfig.TELEGRAM_API_ID != 0 && BuildConfig.TELEGRAM_API_HASH.isNotEmpty()

    private fun dbDir(context: Context, p: Int) = File(context.applicationContext.filesDir, if (p == 1) "tdlib" else "tdlib-p$p")
    private fun filesDir(context: Context, p: Int) = File(context.applicationContext.cacheDir, if (p == 1) "tdlib-files" else "tdlib-files-p$p")

    /** A file kept next to the active profile's Telegram session (the local index); [profile] says whose it is. */
    fun profileFile(context: Context, name: String): Pair<Int, File> = profile to File(dbDir(context, profile), name)

    /** True when the active profile has signed in to Telegram on this device before. */
    fun hasSession(context: Context): Boolean {
        watchProfiles(context)
        return File(dbDir(context, profile), "td.binlog").exists()
    }

    /** Starts the active profile's saved session if needed and waits until it is signed in; false when there is none. */
    suspend fun ensureReady(context: Context, timeoutMs: Long = 6_000): Boolean {
        if (!available()) return false
        watchProfiles(context)
        if (auth.value is TgAuth.Ready) return true
        if (!hasSession(context)) return false
        start(context)
        val settled = kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
            auth.first { it is TgAuth.Ready || it == TgAuth.NeedLogin || it is TgAuth.Qr || it is TgAuth.Code || it is TgAuth.Password || it is TgAuth.Error }
        }
        return settled is TgAuth.Ready
    }

    /** Follows the active Nuvio profile: [auth] and every request move to that profile's Telegram. */
    @Synchronized
    private fun watchProfiles(context: Context) {
        if (watching) return
        watching = true
        appContext = context.applicationContext
        val manager = runCatching {
            dagger.hilt.android.EntryPointAccessors.fromApplication(appContext, Profiles::class.java).profiles()
        }.getOrNull() ?: return
        profile = manager.activeProfileId.value
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default).launch {
            manager.activeProfileId.collect { p ->
                if (p == profile) return@collect
                profile = p
                _auth.value = authOf[p] ?: if (available()) TgAuth.Idle else TgAuth.Unavailable
                if (File(dbDir(appContext, p), "td.binlog").exists()) start(appContext)
            }
        }
    }

    /** Starts the active profile's TDLib client once; the sign-in state follows in [auth]. Safe to call again. */
    @Synchronized
    fun start(context: Context) {
        if (!available()) return
        appContext = context.applicationContext
        watchProfiles(appContext)
        val p = profile
        if (clients.containsKey(p)) return
        authOf[p] = TgAuth.Starting
        _auth.value = TgAuth.Starting
        runCatching {
            JsonClient.td_execute("""{"@type":"setLogVerbosityLevel","new_verbosity_level":1}""")
        }
        connection = ""
        val id = JsonClient.td_create_client_id()
        clients[p] = id
        profileOfClient[id] = p
        if (receiver == null) receiver = Thread({ receiveLoop() }, "tdlib-receive").apply { isDaemon = true; start() }
        // Any request wakes the client; the authorization updates drive the rest.
        JsonClient.td_send(id, buildJsonObject { put("@type", "getOption"); put("name", "version") }.toString())
    }

    private fun receiveLoop() {
        while (true) {
            val raw = try { JsonClient.td_receive(1.0) } catch (t: Throwable) { Log.w(TAG, "receive failed", t); null } ?: continue
            val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: continue
            val extra = obj["@extra"]?.jsonPrimitive?.contentOrNull
            if (extra != null) {
                (obj["messages"] as? kotlinx.serialization.json.JsonArray)?.let { messagesRead.addAndGet(it.size.toLong()) }
                pending.remove(extra)?.complete(obj)
                continue
            }
            val client = obj["@client_id"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
            // An answer in a shape never seen must not end this thread: Telegram, and the app with it, would stop.
            runCatching { when (obj.type()) {
                "updateAuthorizationState" -> if (client != null) obj["authorization_state"]?.jsonObject?.let { onAuthorizationState(client, it) }
                "updateConnectionState" -> if (client != null && client == clientId) connection = obj["state"]?.jsonObject?.type().orEmpty()
                "updateFile" -> obj["file"]?.jsonObject?.let(TgStreamServer::onFileUpdate)
                "updateChatFolders" -> client?.let { profileOfClient[it] }?.let { p ->
                    foldersOf[p] = obj["chat_folders"]?.let { it as? kotlinx.serialization.json.JsonArray }.orEmpty().mapNotNull { f ->
                        val o = f.jsonObject
                        val id = o["id"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: return@mapNotNull null
                        val name = o["name"]?.jsonObject?.get("text")?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull.orEmpty()
                        id to name.ifBlank { "Telegram" }
                    }
                }
            } }.onFailure { Log.w(TAG, "update ${obj.type()} not read: ${it.javaClass.simpleName}") }
            _updates.tryEmit(obj)
        }
    }

    private fun setAuth(p: Int, value: TgAuth) {
        authOf[p] = value
        if (p == profile) _auth.value = value
    }

    private fun onAuthorizationState(client: Int, state: JsonObject) {
        val p = profileOfClient[client] ?: return
        when (state.type()) {
            "authorizationStateWaitTdlibParameters" -> signInStep(p, client, "parameters", tdlibParameters(p))
            "authorizationStateWaitPhoneNumber" -> setAuth(p, TgAuth.NeedLogin)
            "authorizationStateWaitOtherDeviceConfirmation" ->
                setAuth(p, TgAuth.Qr(state["link"]?.jsonPrimitive?.contentOrNull.orEmpty()))
            "authorizationStateWaitCode" -> {
                val info = state["code_info"]?.jsonObject
                val viaApp = info?.get("type")?.jsonObject?.type() == "authenticationCodeTypeTelegramMessage"
                setAuth(p, TgAuth.Code(info?.get("phone_number").str().orEmpty(), viaApp))
            }
            "authorizationStateWaitPassword" ->
                setAuth(p, TgAuth.Password(state["password_hint"]?.jsonPrimitive?.contentOrNull.orEmpty()))
            "authorizationStateReady" -> {
                setAuth(p, TgAuth.Ready(""))
                Thread {
                    runCatching {
                        kotlinx.coroutines.runBlocking { requestOn(client, buildJsonObject { put("@type", "getMe") }) }
                    }.onSuccess { me ->
                        val first = me["first_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val last = me["last_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        setAuth(p, TgAuth.Ready("$first $last".trim()))
                    }
                }.start()
            }
            "authorizationStateLoggingOut", "authorizationStateClosing" -> setAuth(p, TgAuth.Starting)
            "authorizationStateClosed" -> {
                synchronized(this) { clients.remove(p, client); profileOfClient.remove(client) }
                setAuth(p, TgAuth.Idle)
            }
            // A step this window has no screen for: said, not "connecting" forever.
            else -> {
                TgLive.report("signin_error", mapOf("step" to "state", "error" to state.type().orEmpty()))
                setAuth(p, TgAuth.Error(STEP_NEEDS_TELEGRAM))
            }
        }
    }

    /**
     * A sign-in request whose refusal reaches the viewer (2026-12-24, a user: "the Telegram connection does not work"):
     * sent and forgotten, an error left the window on "connecting" for good, with nothing to press.
     */
    private fun signInStep(p: Int, client: Int, step: String, request: JsonObject) {
        signInScope.launch {
            try {
                requestOn(client, request)
            } catch (e: TdException) {
                // Moved on meanwhile (signed in, closed): an old refusal must not cover it.
                val at = authOf[p]
                if (profileOfClient[client] != p || (at != TgAuth.Starting && at != TgAuth.NeedLogin)) return@launch
                TgLive.report("signin_error", mapOf("step" to step, "error" to "${e.code} ${e.message}"))
                setAuth(p, TgAuth.Error(e.message.orEmpty()))
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                // No answer yet: the window says so by itself, and TDLib keeps trying.
            }
        }
    }

    /** A new attempt after an error or a long silence: closes the client (never signs out); [start] opens a new one. */
    fun retry(context: Context) {
        val id = clientId
        if (id < 0) start(context) else JsonClient.td_send(id, buildJsonObject { put("@type", "close") }.toString())
    }

    /** TDLib makes its folders once, at its start; when Android empties the cache it could not write a film until the app restarted. */
    fun makeFolders() {
        runCatching { listOf("temp", "videos", "documents", "thumbnails").forEach { File(filesDir(appContext, profile), it).mkdirs() } }
    }

    private fun tdlibParameters(p: Int): JsonObject = buildJsonObject {
        put("@type", "setTdlibParameters")
        put("use_test_dc", false)
        put("database_directory", dbDir(appContext, p).absolutePath)
        put("files_directory", filesDir(appContext, p).absolutePath)
        put("database_encryption_key", "")
        put("use_file_database", true)
        put("use_chat_info_database", true)
        put("use_message_database", true)
        put("use_secret_chats", false)
        put("api_id", BuildConfig.TELEGRAM_API_ID)
        put("api_hash", BuildConfig.TELEGRAM_API_HASH)
        put("system_language_code", "he")
        put("device_model", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
        put("system_version", "Android ${Build.VERSION.RELEASE}")
        put("application_version", "AsafNuvio TV ${BuildConfig.VERSION_NAME}")
    }

    /** Fire and forget. */
    fun send(request: JsonObject) {
        val id = clientId
        if (id < 0) return
        JsonClient.td_send(id, request.toString())
    }

    /** The viewer's chats: the main list, then the archive (where Telegram puts many channels by itself). */
    suspend fun allChatIds(limit: Int = 500): List<Long> = listOf("chatListMain", "chatListArchive").flatMap { list ->
        runCatching {
            request(buildJsonObject { put("@type", "getChats"); put("chat_list", buildJsonObject { put("@type", list) }); put("limit", limit) })["chat_ids"]
                ?.let { it as? kotlinx.serialization.json.JsonArray }.orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.toLongOrNull() }
        }.getOrDefault(emptyList())
    }.distinct()

    /** A request and its answer; an "error" answer throws [TdException]. */
    suspend fun request(request: JsonObject, timeoutMs: Long = 30_000): JsonObject = requestOn(clientId, request, timeoutMs)

    private suspend fun requestOn(id: Int, request: JsonObject, timeoutMs: Long = 30_000): JsonObject {
        if (id < 0) throw TdException(0, "Telegram is not started")
        val extra = nextExtra.getAndIncrement().toString()
        val waiter = CompletableDeferred<JsonObject>()
        pending[extra] = waiter
        val withExtra = JsonObject(request + ("@extra" to JsonPrimitive(extra)))
        JsonClient.td_send(id, withExtra.toString())
        val answer = try {
            withTimeout(timeoutMs) { waiter.await() }
        } finally {
            pending.remove(extra)
        }
        if (answer.type() == "error") {
            throw TdException(
                answer["code"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0,
                answer["message"]?.jsonPrimitive?.contentOrNull ?: "Telegram error"
            )
        }
        return answer
    }

    // ------------------------------------------------------------------ sign-in

    /** Asks for a QR link; [auth] turns into [TgAuth.Qr]. */
    fun startQrLogin() {
        val p = profile
        val id = clients[p] ?: return
        signInStep(p, id, "qr", buildJsonObject {
            put("@type", "requestQrCodeAuthentication")
            put("other_user_ids", kotlinx.serialization.json.JsonArray(emptyList()))
        })
    }

    /**
     * Signing in with a phone number, for a box whose owner is somewhere else (a viewer, 2026-12-27): Telegram sends a
     * code to that number's Telegram, and it is read out over the phone. Only before a QR was asked for; after one,
     * [restartSignIn] first.
     */
    suspend fun submitPhone(phone: String) {
        request(buildJsonObject { put("@type", "setAuthenticationPhoneNumber"); put("phone_number", normalizePhone(phone)) })
    }

    suspend fun submitCode(code: String) {
        request(buildJsonObject { put("@type", "checkAuthenticationCode"); put("code", code.filter { it.isDigit() }) })
    }

    /** Back from the QR, code or password step to the start: drops the unfinished sign-in; the window starts a new one. */
    fun restartSignIn() = send(buildJsonObject { put("@type", "logOut") })

    /** A local Israeli number (050...) becomes +97250...; anything already international stays as typed. */
    internal fun normalizePhone(raw: String): String {
        val digits = raw.filter { it.isDigit() || it == '+' }
        return when {
            digits.startsWith("+") -> digits
            digits.startsWith("00") -> "+" + digits.drop(2)
            digits.startsWith("0") && digits.length == 10 -> "+972" + digits.drop(1)
            else -> digits
        }
    }

    suspend fun submitPassword(password: String) {
        request(buildJsonObject { put("@type", "checkAuthenticationPassword"); put("password", password) })
    }

    /** Signs out and deletes the session from this device. */
    fun logOut() = send(buildJsonObject { put("@type", "logOut") })

    internal fun JsonObject.type(): String? = this["@type"]?.jsonPrimitive?.contentOrNull
}

internal fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull
