package com.nuvio.tv.asafnuvio

import android.content.Context
import android.os.Build
import com.nuvio.tv.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * A test version, offered as an update to the owner's Nuvio account only (Asaf, 2027-01-02). The public update list is
 * the same for everyone, so a test version is never put there. The site marks the owner's account in the answer about
 * the designs; without that mark the app never asks about test versions. Any trouble here means "no test version", and
 * the regular update goes on as always. The installer still takes only a newer file with this app's own signature.
 */
class TestVersion @Inject constructor(@ApplicationContext private val context: Context) {

    data class Offer(val tag: String, val code: Long, val fileName: String, val url: String, val size: Long, val notes: String)

    suspend fun offer(abis: List<String>): Offer? {
        val user = testerOf(context) ?: return null
        return try {
            withContext(Dispatchers.IO) {
                val conn = URL(address(user, abis, Build.MODEL.orEmpty())).openConnection() as HttpURLConnection
                try {
                    conn.connectTimeout = 6_000; conn.readTimeout = 6_000; conn.useCaches = false
                    if (conn.responseCode != 200) null
                    else parse(conn.inputStream.bufferedReader().use { it.readText() }, BuildConfig.VERSION_CODE.toLong())
                } finally { conn.disconnect() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val PREFS = "asafnuvio_test_version"
        private const val KEY_USER = "user"
        private val FILE_ADDRESS = Regex("^" + Regex.escape(AsafNuvioLink.SITE) + "/tvapp/[0-9]{6}$")

        private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        fun testerOf(context: Context): String? = prefs(context).getString(KEY_USER, null)?.takeIf { it.isNotBlank() }

        fun forget(context: Context) {
            if (testerOf(context) != null) prefs(context).edit().remove(KEY_USER).apply()
        }

        /** [answer]: the site's answer about the designs for [user]. */
        fun remember(context: Context, user: String, answer: String) {
            if (isTester(user, answer)) prefs(context).edit().putString(KEY_USER, user).apply() else forget(context)
        }

        internal fun isTester(user: String, answer: String): Boolean =
            user.isNotBlank() && Regex("\"tester\"\\s*:\\s*true").containsMatchIn(answer)

        internal fun address(user: String, abis: List<String>, model: String): String {
            fun q(v: String) = URLEncoder.encode(v, "UTF-8")
            return "${AsafNuvioLink.SITE}/api/app/test-version?u=${q(user)}&abi=${q(abis.joinToString(","))}&m=${q(model)}"
        }

        internal fun parse(answer: String, installedCode: Long): Offer? = runCatching {
            val o = JSONObject(answer)
            Offer(
                tag = o.getString("tag"), code = o.getLong("code"), fileName = o.getString("name"),
                url = o.getString("url"), size = o.getLong("size"), notes = o.optString("notes")
            ).takeIf { it.code > installedCode && it.size > 0 && it.tag.isNotBlank() && FILE_ADDRESS.matches(it.url) }
        }.getOrNull()
    }
}
