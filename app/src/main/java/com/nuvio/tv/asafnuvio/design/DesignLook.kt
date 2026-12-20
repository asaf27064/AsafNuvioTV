package com.nuvio.tv.asafnuvio.design

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.FocusStyle
import com.nuvio.tv.domain.model.GlintRing
import com.nuvio.tv.domain.model.NavigationStyle
import com.nuvio.tv.domain.model.V2AppearancePreferences
import com.nuvio.tv.domain.model.VisualStyle
import com.nuvio.tv.ui.theme.ThemeColorPalette

/** The design the app is drawn in (STANDARD = the app's own look, untouched). */
val LocalAppDesign = staticCompositionLocalOf { AppDesign.STANDARD }
/** The design of the player's controls, chosen on its own. */
val LocalPlayerDesign = staticCompositionLocalOf { AppDesign.STANDARD }

/** What a design changes, in one place. Solid surfaces only: no live blur, so the designs cost nothing on slow boxes. */
@Immutable
data class DesignLook(
    val design: AppDesign,
    val page: Color,
    val accent: Color,
    val accentEnd: Color,
    /** The frame drawn round a focused card. */
    val focusFrame: Color,
    val focusFrameWidth: Dp,
    /** A soft light round a focused card (AURA), or none. */
    val focusGlow: Color?,
    val cardRadius: Dp,
    val progress: Color,
    val progressTrack: Color,
    val heroLogoMaxWidth: Dp,
    val heroLogoHeight: Dp,
    val heroTitleWidth: Dp
)

object DesignLooks {
    val Cinema = DesignLook(
        design = AppDesign.CINEMA,
        page = Color(0xFF141414),
        accent = Color(0xFFE50914),
        accentEnd = Color(0xFFB20710),
        focusFrame = Color.White,
        focusFrameWidth = 3.dp,
        focusGlow = null,
        cardRadius = 6.dp,
        progress = Color(0xFFE50914),
        progressTrack = Color(0x59FFFFFF),
        heroLogoMaxWidth = 400.dp,
        heroLogoHeight = 120.dp,
        heroTitleWidth = 520.dp
    )
    val Aura = DesignLook(
        design = AppDesign.AURA,
        page = Color(0xFF07090E),
        accent = Color(0xFF38A8FF),
        accentEnd = Color(0xFF7B6CFF),
        focusFrame = Color.White,
        focusFrameWidth = 2.5.dp,
        focusGlow = Color(0xFF5FB8FF),
        cardRadius = 14.dp,
        progress = Color(0xFF6FD3FF),
        progressTrack = Color(0x33FFFFFF),
        heroLogoMaxWidth = 380.dp,
        heroLogoHeight = 112.dp,
        heroTitleWidth = 540.dp
    )

    fun of(design: AppDesign): DesignLook? = when (design) {
        AppDesign.CINEMA -> Cinema
        AppDesign.AURA -> Aura
        AppDesign.STANDARD -> null
    }
}

val LocalDesignLook = staticCompositionLocalOf<DesignLook?> { null }

/** The look's knobs a design sets for as long as it is on (nothing is saved). */
fun V2AppearancePreferences.forDesign(design: AppDesign): V2AppearancePreferences = when (design) {
    AppDesign.STANDARD -> this
    AppDesign.CINEMA -> copy(visualStyle = VisualStyle.PURE_BLACK, navigationStyle = NavigationStyle.FLOATING_SIDEBAR,
        focusStyle = FocusStyle.OUTLINE, glintRing = null, matchAccentToGlass = false)
    AppDesign.AURA -> copy(visualStyle = VisualStyle.PURE_BLACK, navigationStyle = NavigationStyle.TOP_NAVIGATION,
        focusStyle = FocusStyle.GLOW, glintRing = GlintRing.PRISM, matchAccentToGlass = false)
}

/** The design's colours over the palette the look made (accent and every dark surface). */
fun ThemeColorPalette.forDesign(design: AppDesign): ThemeColorPalette = when (design) {
    AppDesign.STANDARD -> this
    AppDesign.CINEMA -> copy(
        secondary = Color(0xFFE50914), secondaryVariant = Color(0xFFB20710),
        accentGradient = listOf(Color(0xFFE50914)),
        focusRing = Color.White, focusRingGradient = listOf(Color.White),
        focusBackground = Color(0x1AFFFFFF),
        background = Color(0xFF141414), backgroundElevated = Color(0xFF1F1F1F), backgroundCard = Color(0xFF232323),
        surface = Color(0xFF181818), surfaceVariant = Color(0xFF2A2A2A), panel = Color(0xFF181818),
        field = Color(0xFF2A2A2A), menu = Color(0xFF0E0E0E), modal = Color(0xFF1C1C1C)
    )
    AppDesign.AURA -> copy(
        secondary = Color(0xFF38A8FF), secondaryVariant = Color(0xFF7B6CFF),
        accentGradient = listOf(Color(0xFF38A8FF), Color(0xFF7B6CFF)),
        focusRing = Color(0xFFEAF4FF), focusRingGradient = listOf(Color(0xFF8FD0FF), Color(0xFFA99CFF)),
        focusBackground = Color(0x1F38A8FF),
        background = Color(0xFF07090E), backgroundElevated = Color(0xFF10141C), backgroundCard = Color(0xFF141924),
        surface = Color(0xFF0E121A), surfaceVariant = Color(0xFF1C2230), panel = Color(0xFF0E121A),
        field = Color(0xFF1A2030), menu = Color(0xFF0B0E15), modal = Color(0xFF121722)
    )
}

val HeeboFamily = FontFamily(
    Font(R.font.heebo_variable, FontWeight.Normal),
    Font(R.font.heebo_variable, FontWeight.Medium),
    Font(R.font.heebo_variable, FontWeight.SemiBold),
    Font(R.font.heebo_variable, FontWeight.Bold),
    Font(R.font.heebo_variable, FontWeight.ExtraBold),
    Font(R.font.heebo_variable, FontWeight.Black)
)

val RubikFamily = FontFamily(
    Font(R.font.rubik_variable, FontWeight.Normal),
    Font(R.font.rubik_variable, FontWeight.Medium),
    Font(R.font.rubik_variable, FontWeight.SemiBold),
    Font(R.font.rubik_variable, FontWeight.Bold),
    Font(R.font.rubik_variable, FontWeight.ExtraBold)
)

/** The design's own type (both cover Hebrew and Latin), or null for the app's chosen font. */
fun AppDesign.fontFamily(): FontFamily? = when (this) {
    AppDesign.CINEMA -> HeeboFamily
    AppDesign.AURA -> RubikFamily
    AppDesign.STANDARD -> null
}
