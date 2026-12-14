package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.model.AppFont
import com.nuvio.tv.domain.model.AppTheme
import com.nuvio.tv.domain.model.CustomThemeColors
import com.nuvio.tv.domain.model.SettingsUiStyle
import com.nuvio.tv.domain.model.ThemeSelection
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ThemeDataStore @Inject constructor(
    private val factory: ProfileDataStoreFactory,
    private val profileManager: ProfileManager
) {
    companion object {
        private const val FEATURE = "theme_settings"
        const val DEFAULT_SCREENSAVER_TIMEOUT_MINUTES = 1 // AsafNuvio (Asaf, 2026-12-13): one minute, was 5
        const val DEFAULT_SCREENSAVER_DIM_PERCENT = 70
        /** AsafNuvio: the 'screen off (pure black)' strength. */
        const val SCREENSAVER_BLACK_PERCENT = 100
    }

    private fun store(profileId: Int = profileManager.activeProfileId.value) =
        factory.get(profileId, FEATURE)

    @Volatile
    internal var storeLookupDispatcher: CoroutineDispatcher = Dispatchers.IO

    private fun profileData(profileId: Int): Flow<Preferences> =
        factory.dataOffMain(profileId, FEATURE, storeLookupDispatcher)

    /**
     * Arc writes its old colour theme and screensaver (5 minutes, 70%) into a profile that has none on an updated box,
     * before its new defaults. AsafNuvio TV keeps its own defaults instead (the AsafNuvio theme, one minute of no use,
     * Asaf 2026-12-13), so nothing is written here.
     */
    @Suppress("UNUSED_PARAMETER")
    suspend fun keepPreviousDefaults(profileId: Int) = Unit

    private val themeKey = stringPreferencesKey("selected_theme")
    private val customThemeColorsKey = stringPreferencesKey("custom_theme_colors")
    private val fontKey = stringPreferencesKey("selected_font")
    private val amoledModeKey = booleanPreferencesKey("amoled_mode")
    private val amoledSurfacesModeKey = booleanPreferencesKey("amoled_surfaces_mode")
    private val settingsUiStyleKey = stringPreferencesKey("settings_ui_style")
    private val screensaverEnabledKey = booleanPreferencesKey("oled_screensaver_enabled")
    private val screensaverTimeoutKey = intPreferencesKey("oled_screensaver_timeout_min")
    private val screensaverDimKey = intPreferencesKey("oled_screensaver_dim_percent")
    private val screensaverClockKey = booleanPreferencesKey("asafnuvio_screensaver_clock")
    // AsafNuvio TV: the one-time switch to our theme (Asaf, 2026-12-06: the AsafNuvio theme was not chosen).
    private val asafNuvioThemeOnceKey = booleanPreferencesKey("asafnuvio_theme_v1")

    val themeSelection: Flow<ThemeSelection> = profileManager.activeProfileId.flatMapLatest { pid ->
        profileData(pid).map { prefs ->
            ThemeSelection(
                theme = AppTheme.decode(prefs[themeKey]),
                customColors = CustomThemeColors.decode(prefs[customThemeColorsKey])
            )
        }
    }

    val selectedFont: Flow<AppFont> = profileManager.activeProfileId.flatMapLatest { pid ->
        profileData(pid).map { prefs ->
            val fontName = prefs[fontKey] ?: AppFont.INTER.name
            try {
                AppFont.valueOf(fontName)
            } catch (e: IllegalArgumentException) {
                AppFont.INTER
            }
        }
    }

    val amoledMode: Flow<Boolean> = profileManager.activeProfileId.flatMapLatest { pid ->
        profileData(pid).map { prefs ->
            prefs[amoledModeKey] ?: false
        }
    }

    val amoledSurfacesMode: Flow<Boolean> = profileManager.activeProfileId.flatMapLatest { pid ->
        profileData(pid).map { prefs ->
            prefs[amoledSurfacesModeKey] ?: false
        }
    }

    val screensaverEnabled: Flow<Boolean> = profileManager.activeProfileId.flatMapLatest { pid ->
        profileData(pid).map { prefs ->
            prefs[screensaverEnabledKey] ?: true
        }
    }

    val screensaverTimeoutMinutes: Flow<Int> = profileManager.activeProfileId.flatMapLatest { pid ->
        profileData(pid).map { prefs ->
            prefs[screensaverTimeoutKey] ?: DEFAULT_SCREENSAVER_TIMEOUT_MINUTES
        }
    }

    val screensaverDimPercent: Flow<Int> = profileManager.activeProfileId.flatMapLatest { pid ->
        profileData(pid).map { prefs ->
            prefs[screensaverDimKey] ?: DEFAULT_SCREENSAVER_DIM_PERCENT
        }
    }

    /** AsafNuvio: a small clock that moves around the dimmed screen. Off unless chosen. */
    val screensaverClock: Flow<Boolean> = profileManager.activeProfileId.flatMapLatest { pid ->
        profileData(pid).map { prefs ->
            prefs[screensaverClockKey] ?: false
        }
    }

    val settingsUiStyle: Flow<SettingsUiStyle> = profileManager.activeProfileId.flatMapLatest { pid ->
        profileData(pid).map { prefs ->
            prefs[settingsUiStyleKey]
            SettingsUiStyle.CLASSIC
        }
    }

    suspend fun setTheme(theme: AppTheme) {
        store().edit { prefs ->
            prefs[themeKey] = theme.name
        }
    }

    suspend fun setCustomTheme(colors: CustomThemeColors) {
        store().edit { prefs ->
            prefs[customThemeColorsKey] = colors.encode()
            prefs[themeKey] = AppTheme.CUSTOM.name
        }
    }

    suspend fun setFont(font: AppFont) {
        store().edit { prefs ->
            prefs[fontKey] = font.name
        }
    }

    suspend fun setAmoledMode(enabled: Boolean) {
        store().edit { prefs ->
            prefs[amoledModeKey] = enabled
            if (!enabled) {
                prefs[amoledSurfacesModeKey] = false
            }
        }
    }

    suspend fun setAmoledSurfacesMode(enabled: Boolean) {
        store().edit { prefs ->
            prefs[amoledSurfacesModeKey] = enabled
        }
    }

    suspend fun setScreensaverEnabled(enabled: Boolean) {
        store().edit { prefs ->
            prefs[screensaverEnabledKey] = enabled
        }
    }

    suspend fun setScreensaverTimeoutMinutes(minutes: Int) {
        store().edit { prefs ->
            prefs[screensaverTimeoutKey] = minutes
        }
    }

    suspend fun setScreensaverDimPercent(percent: Int) {
        store().edit { prefs ->
            prefs[screensaverDimKey] = percent
        }
    }

    /** AsafNuvio: whether this profile picked a dim strength itself (then the one-time screen question is not asked). */
    fun hasOwnScreensaverDim(): Flow<Boolean> = profileManager.activeProfileId.flatMapLatest { pid ->
        profileData(pid).map { prefs -> prefs[screensaverDimKey] != null }
    }

    /** AsafNuvio: the screen question's answer, written to every profile on this device that has no strength of its own. */
    suspend fun setScreensaverDimForUnsetProfiles(percent: Int) {
        val ids = (profileManager.profiles.value.map { it.id } + profileManager.activeProfileId.value).distinct()
        ids.forEach { pid ->
            store(pid).edit { prefs ->
                if (prefs[screensaverDimKey] == null) prefs[screensaverDimKey] = percent
            }
        }
    }

    suspend fun setScreensaverClock(enabled: Boolean) {
        store().edit { prefs ->
            prefs[screensaverClockKey] = enabled
        }
    }

    suspend fun setSettingsUiStyle(style: SettingsUiStyle) {
        store().edit { prefs ->
            prefs[settingsUiStyleKey] = style.name
        }
    }

    /**
     * AsafNuvio TV: once per profile, the AsafNuvio theme, whatever was saved before (the old default, white, stayed on
     * devices that had saved it). A custom theme the viewer made is kept. After this, every choice stays as chosen.
     */
    suspend fun asafNuvioThemeOnce(profileId: Int) {
        factory.get(profileId, FEATURE).edit { prefs ->
            if (prefs[asafNuvioThemeOnceKey] == true) return@edit
            if (prefs[themeKey] != AppTheme.CUSTOM.name) prefs[themeKey] = AppTheme.ASAFNUVIO.name
            prefs[asafNuvioThemeOnceKey] = true
        }
    }

    /** The theme name as stored, before the old Glass and Obsidian themes are read as Silver. */
    internal suspend fun storedThemeName(profileId: Int): String? = factory.get(profileId, FEATURE).data.first()[themeKey]

    internal suspend fun settleSilver(profileId: Int) {
        factory.get(profileId, FEATURE).edit {
            if (it[themeKey] == "GLASS" || it[themeKey] == "OBSIDIAN") it[themeKey] = AppTheme.SILVER.name
        }
    }

    suspend fun getThemeForProfile(profileId: Int): AppTheme? {
        val prefs = factory.get(profileId, FEATURE).data.first()
        return AppTheme.decode(prefs[themeKey])
    }

    fun observeThemeForProfile(profileId: Int): Flow<AppTheme?> =
        factory.get(profileId, FEATURE).data.map { prefs ->
            AppTheme.decode(prefs[themeKey])
        }
}
