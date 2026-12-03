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
    data class Password(val hint: String) : TgAuth()
    data class Ready(val name: String) : TgAuth()
    data class Error(val message: String) : TgAuth()
}

class TdException(val code: Int, message: String) : Exception(message)

/**
 * AsafNuvio TV: one TDLib client for the app (TDLib, Telegram's official library, through its JSON interface).
 * The session lives only on this device, in TDLib's own database under the app's files.
 */
object TdClient {
    private const val TAG = "AsafNuvioTd"
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile private var clientId = -1
    @Volatile private var receiver: Thread? = null
    private lateinit var appContext: Context
    private val nextExtra = AtomicLong(1)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JsonObject>>()

    private val _auth = MutableStateFlow<TgAuth>(if (available()) TgAuth.Idle else TgAuth.Unavailable)
    val auth: StateFlow<TgAuth> = _auth.asStateFlow()

    private val _updates = MutableSharedFlow<JsonObject>(extraBufferCapacity = 512)
    /** Every TDLib update, for the parts that follow files and messages. */
    val updates: SharedFlow<JsonObject> = _updates.asSharedFlow()

    fun available(): Boolean = BuildConfig.TELEGRAM_API_ID != 0 && BuildConfig.TELEGRAM_API_HASH.isNotEmpty()

    /** True when this device has signed in to Telegram before (TDLib keeps its database). */
    fun hasSession(context: Context): Boolean = File(context.applicationContext.filesDir, "tdlib/td.binlog").exists()

    /** Starts a saved session if needed and waits until it is signed in; false when there is none. */
    suspend fun ensureReady(context: Context, timeoutMs: Long = 6_000): Boolean {
        if (!available()) return false
        if (auth.value is TgAuth.Ready) return true
        if (!hasSession(context)) return false
        start(context)
        val settled = kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
            auth.first { it is TgAuth.Ready || it == TgAuth.NeedLogin || it is TgAuth.Qr || it is TgAuth.Password || it is TgAuth.Error }
        }
        return settled is TgAuth.Ready
    }

    /** Starts TDLib once; the sign-in state follows in [auth]. Safe to call again. */
    @Synchronized
    fun start(context: Context) {
        if (!available() || clientId >= 0) return
        appContext = context.applicationContext
        _auth.value = TgAuth.Starting
        runCatching {
            JsonClient.td_execute("""{"@type":"setLogVerbosityLevel","new_verbosity_level":1}""")
        }
        clientId = JsonClient.td_create_client_id()
        receiver = Thread({ receiveLoop() }, "tdlib-receive").apply { isDaemon = true; start() }
        // Any request wakes the client; the authorization updates drive the rest.
        send(buildJsonObject { put("@type", "getOption"); put("name", "version") })
    }

    private fun receiveLoop() {
        while (true) {
            val raw = try { JsonClient.td_receive(1.0) } catch (t: Throwable) { Log.w(TAG, "receive failed", t); null } ?: continue
            val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: continue
            val extra = obj["@extra"]?.jsonPrimitive?.contentOrNull
            if (extra != null) {
                pending.remove(extra)?.complete(obj)
                continue
            }
            when (obj.type()) {
                "updateAuthorizationState" -> obj["authorization_state"]?.jsonObject?.let(::onAuthorizationState)
                "updateFile" -> obj["file"]?.jsonObject?.let(TgStreamServer::onFileUpdate)
            }
            _updates.tryEmit(obj)
        }
    }

    private fun onAuthorizationState(state: JsonObject) {
        when (state.type()) {
            "authorizationStateWaitTdlibParameters" -> send(tdlibParameters())
            "authorizationStateWaitPhoneNumber" -> _auth.value = TgAuth.NeedLogin
            "authorizationStateWaitOtherDeviceConfirmation" ->
                _auth.value = TgAuth.Qr(state["link"]?.jsonPrimitive?.contentOrNull.orEmpty())
            "authorizationStateWaitPassword" ->
                _auth.value = TgAuth.Password(state["password_hint"]?.jsonPrimitive?.contentOrNull.orEmpty())
            "authorizationStateReady" -> {
                _auth.value = TgAuth.Ready("")
                Thread {
                    runCatching {
                        kotlinx.coroutines.runBlocking { request(buildJsonObject { put("@type", "getMe") }) }
                    }.onSuccess { me ->
                        val first = me["first_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val last = me["last_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        _auth.value = TgAuth.Ready("$first $last".trim())
                    }
                }.start()
            }
            "authorizationStateLoggingOut", "authorizationStateClosing" -> _auth.value = TgAuth.Starting
            "authorizationStateClosed" -> {
                synchronized(this) { clientId = -1 }
                _auth.value = TgAuth.Idle
            }
        }
    }

    private fun tdlibParameters(): JsonObject = buildJsonObject {
        put("@type", "setTdlibParameters")
        put("use_test_dc", false)
        put("database_directory", File(appContext.filesDir, "tdlib").absolutePath)
        put("files_directory", File(appContext.cacheDir, "tdlib-files").absolutePath)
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

    /** A request and its answer; an "error" answer throws [TdException]. */
    suspend fun request(request: JsonObject, timeoutMs: Long = 30_000): JsonObject {
        val id = clientId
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
    fun startQrLogin() = send(buildJsonObject {
        put("@type", "requestQrCodeAuthentication")
        put("other_user_ids", kotlinx.serialization.json.JsonArray(emptyList()))
    })

    suspend fun submitPassword(password: String) {
        request(buildJsonObject { put("@type", "checkAuthenticationPassword"); put("password", password) })
    }

    /** Signs out and deletes the session from this device. */
    fun logOut() = send(buildJsonObject { put("@type", "logOut") })

    internal fun JsonObject.type(): String? = this["@type"]?.jsonPrimitive?.contentOrNull
}

internal fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull
