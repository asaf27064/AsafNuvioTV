package com.nuvio.tv.asafnuvio

import android.content.Context
import android.util.Log
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.data.local.AddonPreferences
import com.nuvio.tv.data.local.CollectionsDataStore
import com.nuvio.tv.domain.model.AuthState
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.HttpURLConnection
import java.net.URL

/**
 * AsafNuvio TV: the free build inside the app (Asaf, 2026-12-04: "כן תוסיף את זה"). Started without a Nuvio account,
 * the app installs the AsafNuvio free build by itself: the add-ons and collections of the site's template account
 * (/api/app/free-build). A newer build version replaces them while the viewer is still without an account and has not
 * changed the list; signing in (the one scan) brings the account's own build instead.
 */
object AsafNuvioFreeBuild {
    private const val TAG = "AsafNuvioFreeBuild"
    private const val URL_FREE = "${AsafNuvioLink.SITE}/api/app/free-build"
    private val DEFAULT_ADDONS = setOf("https://v3-cinemeta.strem.io", "https://opensubtitles-v3.strem.io")
    private val json = Json { ignoreUnknownKeys = true }

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun auth(): AuthManager
        fun addons(): AddonPreferences
        fun collections(): CollectionsDataStore
    }

    fun start(context: Context) {
        val app = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { run(app) }.onFailure { Log.w(TAG, "free build not applied: ${it.javaClass.simpleName}") }
        }
    }

    private suspend fun run(context: Context) {
        val deps = EntryPointAccessors.fromApplication(context, Deps::class.java)
        // Wait until the saved session is known: a signed-in viewer gets the account's build, never this one.
        val state = withTimeoutOrNull(20_000) { deps.auth().authState.first { it !is AuthState.Loading } } ?: return
        if (state !is AuthState.SignedOut) return
        delay(1_500) // the add-on list is read from disk at start
        val prefs = context.getSharedPreferences("asafnuvio", Context.MODE_PRIVATE)
        val applied = prefs.getString("free_build_addons", null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
        val current = deps.addons().installedAddonUrls.first().map { it.trimEnd('/').lowercase() }
        val untouched = current.toSet() == DEFAULT_ADDONS.map { it.lowercase() }.toSet() || current.isEmpty() ||
            (applied.isNotEmpty() && current == applied.map { it.trimEnd('/').lowercase() })
        if (!untouched) return
        val body = fetch(URL_FREE) ?: return
        val obj = json.parseToJsonElement(body).jsonObject
        val version = obj["version"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (applied.isNotEmpty() && version.isNotEmpty() && version == prefs.getString("free_build_version", null)) return
        val urls = obj["addons"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf { u -> u.startsWith("https://") } }.orEmpty()
        if (urls.isEmpty()) return
        val names = (obj["names"] as? JsonObject)?.mapNotNull { (k, v) -> v.jsonPrimitive.contentOrNull?.let { k to it } }?.toMap().orEmpty()
        deps.addons().setAddonOrder(urls)
        if (names.isNotEmpty()) deps.addons().setUserSetNames(names)
        obj["collections"]?.let { collections ->
            val parsed = deps.collections().importFromJson(collections.toString())
            if (parsed.isNotEmpty()) deps.collections().setCollections(parsed)
        }
        prefs.edit()
            .putString("free_build_addons", urls.joinToString("\n"))
            .putString("free_build_version", version)
            .apply()
        Log.i(TAG, "free build $version applied: ${urls.size} add-ons")
    }

    private fun fetch(url: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("accept", "application/json")
        }
        return try {
            if (conn.responseCode == 200) conn.inputStream.bufferedReader().use { it.readText() } else null
        } finally {
            conn.disconnect()
        }
    }
}
