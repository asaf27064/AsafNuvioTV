package com.nuvio.tv.asafnuvio.design

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Larger text in the menus, a choice (Asaf, 2026-12-22: "כשזה על אוטומטי הכל נכנס יפה אבל הכתב קטן מדי ... שיהיה אפשר
 * להשתמש בזה אם מישהו רוצה ואם לא אז משתמש בהגדרות קנה מידה שקיימות").
 *
 * Nearly every TV box draws a 960 x 540 dp screen, so the automatic scale lands on 75% and text shrinks with the layout.
 * With a size chosen here the layout keeps its scale (it still fits the screen) and text is drawn at least this large.
 * Not in the player (it looks right at the automatic scale). 0 = off, as before: the default. Kept on the device.
 */
object MenuText {
    private const val PREFS = "asafnuvio"
    private const val KEY = "menu_text_percent"

    /** Off, then 80% to 130% in steps of 5 (Asaf, 2026-12-23: finer steps; it began as off / 90 / 100). */
    const val MIN = 80
    const val MAX = 130
    const val STEP = 5

    private fun valid(percent: Int) = percent == 0 || (percent in MIN..MAX && (percent - MIN) % STEP == 0)

    private val state = MutableStateFlow(-1)

    fun flow(context: Context): StateFlow<Int> {
        if (state.value < 0) {
            state.value = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY, 0)
                .takeIf(::valid) ?: 0
        }
        return state.asStateFlow()
    }

    fun set(context: Context, percent: Int) {
        val value = percent.takeIf(::valid) ?: 0
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, value).apply()
        state.value = value
    }

    /** The size text is drawn at: the layout's scale, or the chosen size where that is larger. */
    fun textPercent(scalePercent: Int, chosen: Int, playerOpen: Boolean): Int =
        if (playerOpen || chosen <= 0) scalePercent else maxOf(scalePercent, chosen)
}

/** How much larger than the layout text is drawn now (1 = not at all), so the system font-size cap leaves it alone. */
val LocalMenuTextFactor = staticCompositionLocalOf { 1f }
