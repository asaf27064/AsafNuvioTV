package com.nuvio.tv.asafnuvio.design

import android.content.Context
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.asafnuvio.AsafNuvioLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * AsafNuvio designs (Asaf, 2026-12-20): besides the app's own look, two whole designs, each for the app and for the
 * player on its own, so the two can be compared on the same screen:
 *  - CINEMA: a dark streaming-service look: a big billboard, wide cards, a white focus frame, a red accent.
 *  - AURA: our own: the focused title's colour lights the page, a top menu, rounded posters with a soft glow.
 * Picking one changes nothing that is saved in the app's own settings: switching back to STANDARD shows the app exactly
 * as it was.
 *
 * While the designs are being tried they are shown only where the site says so (admin_settings tv_designs: 'owner' =
 * a device signed in to a Nuvio account linked to the owner's site account, '1' = everyone). Anywhere else, or signed
 * out, the choice is ignored and the app looks as it always did.
 */
enum class AppDesign(val key: String) {
    STANDARD("standard"), CINEMA("cinema"), AURA("aura");

    companion object {
        fun of(key: String?): AppDesign = entries.firstOrNull { it.key == key } ?: STANDARD
    }
}

object Designs {
    private const val PREFS = "asafnuvio"
    private const val KEY_APP = "design_app"
    private const val KEY_PLAYER = "design_player"
    private const val KEY_GATE = "design_gate"
    private const val KEY_CINEMA_TITLE_TOP = "design_cinema_title_top"
    private const val KEY_REGULAR_TITLE_RIGHT = "design_regular_title_right"
    private const val KEY_GATE_USER = "design_gate_user"
    private const val KEY_GATE_AT = "design_gate_at"
    private const val GATE_MAX_AGE_MS = 6 * 3600_000L

    private val chosenApp = MutableStateFlow(AppDesign.STANDARD)
    private val chosenPlayer = MutableStateFlow(AppDesign.STANDARD)
    private val gate = MutableStateFlow(false)
    private val cinemaTitleTopFlow = MutableStateFlow(false)
    private val regularTitleRightFlow = MutableStateFlow<Boolean?>(null)
    private val effectiveApp = MutableStateFlow(AppDesign.STANDARD)
    private val effectivePlayer = MutableStateFlow(AppDesign.STANDARD)
    @Volatile private var loaded = false

    /** The design the app is drawn in now: the chosen one where the designs may be shown, STANDARD anywhere else. */
    val app: StateFlow<AppDesign> = effectiveApp.asStateFlow()
    val player: StateFlow<AppDesign> = effectivePlayer.asStateFlow()
    /** Whether this device may show the designs (the picker in Settings is shown only then). */
    val available: StateFlow<Boolean> = gate.asStateFlow()
    val chosenAppDesign: StateFlow<AppDesign> = chosenApp.asStateFlow()
    val chosenPlayerDesign: StateFlow<AppDesign> = chosenPlayer.asStateFlow()
    /** Cinema's player: the show's name on top in the middle (true), or on the side above the bar (false, the default). */
    val cinemaTitleTop: StateFlow<Boolean> = cinemaTitleTopFlow.asStateFlow()
    /**
     * The app's own player: the show's name on the right above the bar (true) or the left (false); unset follows the
     * language (Hebrew on the right). Only where the designs may be shown.
     */
    val regularTitleRight: StateFlow<Boolean?> = regularTitleRightFlow.asStateFlow()

    fun load(context: Context) {
        if (loaded) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        chosenApp.value = AppDesign.of(prefs.getString(KEY_APP, null))
        chosenPlayer.value = AppDesign.of(prefs.getString(KEY_PLAYER, null))
        gate.value = BuildConfig.IS_DEBUG_BUILD || prefs.getBoolean(KEY_GATE, false)
        cinemaTitleTopFlow.value = prefs.getBoolean(KEY_CINEMA_TITLE_TOP, false)
        regularTitleRightFlow.value = if (prefs.contains(KEY_REGULAR_TITLE_RIGHT)) prefs.getBoolean(KEY_REGULAR_TITLE_RIGHT, false) else null
        loaded = true
        publish()
    }

    fun setApp(context: Context, design: AppDesign) {
        load(context)
        chosenApp.value = design
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_APP, design.key).apply()
        publish()
    }

    fun setPlayer(context: Context, design: AppDesign) {
        load(context)
        chosenPlayer.value = design
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_PLAYER, design.key).apply()
        publish()
    }

    fun setCinemaTitleTop(context: Context, top: Boolean) {
        load(context)
        cinemaTitleTopFlow.value = top
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_CINEMA_TITLE_TOP, top).apply()
    }

    fun setRegularTitleRight(context: Context, right: Boolean) {
        load(context)
        regularTitleRightFlow.value = right
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_REGULAR_TITLE_RIGHT, right).apply()
    }

    /**
     * Asks the site whether this account may see the designs. The answer is kept, so the app opens in
     * the same design offline; it is asked again after six hours, or at once when the account changes.
     */
    suspend fun refreshGate(context: Context, nuvioUserId: String?, force: Boolean = false) {
        load(context)
        if (BuildConfig.IS_DEBUG_BUILD) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Signed out asks too (as no one): the site says yes to everyone when the designs are open to all.
        val user = nuvioUserId?.trim().orEmpty()
        val sameUser = prefs.getString(KEY_GATE_USER, null) == user
        if (!force && sameUser && System.currentTimeMillis() - prefs.getLong(KEY_GATE_AT, 0L) < GATE_MAX_AGE_MS) return
        if (!sameUser && gate.value) { gate.value = false; publish() }
        if (!sameUser) com.nuvio.tv.asafnuvio.TestVersion.forget(context)
        val answer = withContext(Dispatchers.IO) {
            runCatching {
                val url = URL("${AsafNuvioLink.SITE}/api/app/designs?u=" + URLEncoder.encode(user, "UTF-8"))
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6_000; readTimeout = 6_000; useCaches = false
                }
                try {
                    if (conn.responseCode != 200) null
                    else conn.inputStream.bufferedReader().use { it.readText() }.let {
                        com.nuvio.tv.asafnuvio.TestVersion.remember(context, user, it)
                        Regex("\"designs\"\\s*:\\s*true").containsMatchIn(it)
                    }
                } finally { conn.disconnect() }
            }.getOrNull()
        } ?: return // No answer (offline, site down): keep what we had.
        prefs.edit().putBoolean(KEY_GATE, answer).putString(KEY_GATE_USER, user)
            .putLong(KEY_GATE_AT, System.currentTimeMillis()).apply()
        if (gate.value != answer) { gate.value = answer; publish() }
    }

    private fun publish() {
        effectiveApp.value = if (gate.value) chosenApp.value else AppDesign.STANDARD
        effectivePlayer.value = if (gate.value) chosenPlayer.value else AppDesign.STANDARD
    }
}
