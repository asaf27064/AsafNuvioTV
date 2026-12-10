package com.nuvio.tv.ui.screens.player

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.LineBackgroundSpan
import android.text.style.UpdateAppearance
import androidx.media3.ui.CaptionStyleCompat
import com.nuvio.tv.data.local.SubtitleOutlineSize
import com.nuvio.tv.data.local.SubtitleStyleSettings
import com.nuvio.tv.data.local.normalizeSubtitleShadowOpacity
import com.nuvio.tv.data.local.subtitleShadowScale

/** Outline stroke width as a share of the text size; Normal is Media3's 2 dp at the 24 sp base size. */
internal fun subtitleOutlineStrokeRatio(size: SubtitleOutlineSize): Float = when (size) {
    SubtitleOutlineSize.OFF -> 0f
    SubtitleOutlineSize.THIN -> 1f / 24f
    SubtitleOutlineSize.NORMAL -> 2f / 24f
    SubtitleOutlineSize.MEDIUM -> 3f / 24f
    SubtitleOutlineSize.THICK -> 4f / 24f
}

internal const val SUBTITLE_SHADOW_OFFSET_RATIO = 2f / 24f

/** Behind an outline the shadow sits closer, about where MPV draws it. */
internal const val SUBTITLE_SHADOW_OFFSET_OUTLINED_RATIO = 1f / 24f
internal const val SUBTITLE_SHADOW_RADIUS_RATIO = 0.75f / 24f

internal fun subtitleShadowColor(opacity: Int): Int =
    ((normalizeSubtitleShadowOpacity(opacity) * 255 + 50) / 100) shl 24

private fun hasSubtitleBackground(style: SubtitleStyleSettings): Boolean = (style.backgroundColor ushr 24) > 0

/** A background box replaces the shadow, on every engine. */
internal fun drawsSubtitleShadow(style: SubtitleStyleSettings): Boolean =
    style.effectiveShadowEnabled && !hasSubtitleBackground(style)

internal data class ExoSubtitleEdges(
    val edgeType: Int,
    val edgeColor: Int,
    val background: Int,
    /** Media3's window box: the whole subtitle in one box (the background-per-line choice off). */
    val window: Int = android.graphics.Color.TRANSPARENT
)

/**
 * Where the background goes (AsafNuvio, 2026-12-10): one box around the whole subtitle is Media3's window colour; a
 * box per line is its background colour, or, with rounded corners, drawn by [SubtitleEdgeSpan] instead.
 */
internal fun ExoSubtitleEdges.withBackgroundLayout(style: SubtitleStyleSettings): ExoSubtitleEdges = when {
    !hasSubtitleBackground(style) -> this
    !style.backgroundPerLine -> copy(background = android.graphics.Color.TRANSPARENT, window = style.backgroundColor)
    style.backgroundRadius > 0 -> copy(background = android.graphics.Color.TRANSPARENT)
    else -> this
}

/** Outline softness as a share of the text size per level, and how much the outline fades as it softens. */
internal fun subtitleOutlineBlurRatio(level: Int): Float = level.coerceIn(0, 10) * (0.9f / 24f)
internal fun subtitleOutlineBlurAlpha(level: Int): Float = 1f / (1f + level.coerceIn(0, 10) * 0.4f)

internal fun exoSubtitleEdges(style: SubtitleStyleSettings): ExoSubtitleEdges = when {
    style.effectiveOutlineSize != SubtitleOutlineSize.OFF ->
        ExoSubtitleEdges(CaptionStyleCompat.EDGE_TYPE_OUTLINE, style.outlineColor, style.backgroundColor)
    drawsSubtitleShadow(style) ->
        ExoSubtitleEdges(CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW, subtitleShadowColor(style.shadowOpacity), style.backgroundColor)
    else -> ExoSubtitleEdges(CaptionStyleCompat.EDGE_TYPE_NONE, style.outlineColor, style.backgroundColor)
}.withBackgroundLayout(style)

/** Null when Media3's own drawing already matches the style. */
internal fun subtitleEdgeSpan(style: SubtitleStyleSettings): SubtitleEdgeSpan? {
    val stroke = subtitleOutlineStrokeRatio(style.effectiveOutlineSize)
    val shadow = if (drawsSubtitleShadow(style)) subtitleShadowColor(style.shadowOpacity) else 0
    val blur = if (stroke > 0f) style.outlineBlur.coerceIn(0, 10) else 0
    val rounded = if (hasSubtitleBackground(style) && style.backgroundPerLine && style.backgroundRadius > 0) style.backgroundColor else 0
    return if (stroke == 0f && shadow == 0 && rounded == 0) null else SubtitleEdgeSpan(
        stroke, shadow, subtitleShadowScale(style.shadowSize),
        blurRatio = subtitleOutlineBlurRatio(blur), blurAlpha = subtitleOutlineBlurAlpha(blur),
        roundedBackground = rounded, radiusRatio = style.backgroundRadius.coerceIn(0, 24) / 48f
    )
}

/**
 * Media3 draws an outlined cue twice: first with a FILL_AND_STROKE paint in the edge colour, then filled in the
 * text colour. This span sets the stroke width of the first pass from the text size and adds the shadow to it,
 * so the shadow sits behind the outline. Without an outline it sizes Media3's drop shadow on the fill pass.
 */
internal class SubtitleEdgeSpan(
    val strokeRatio: Float,
    val shadowColor: Int,
    val shadowScale: Float = 1f,
    /** A soft outline: the outline pass blurred by this share of the text size, and faded by [blurAlpha]. */
    val blurRatio: Float = 0f,
    val blurAlpha: Float = 1f,
    /** A per-line background with rounded corners (Media3 draws only square ones), drawn here; 0 = none. */
    val roundedBackground: Int = 0,
    val radiusRatio: Float = 0f
) : CharacterStyle(), UpdateAppearance, LineBackgroundSpan {
    override fun updateDrawState(tp: TextPaint) {
        val outlinePass = tp.style == Paint.Style.FILL_AND_STROKE
        if (outlinePass != (strokeRatio > 0f)) return
        val textSize = tp.textSize
        if (outlinePass) tp.strokeWidth = textSize * strokeRatio
        if (outlinePass && blurRatio > 0f) {
            tp.maskFilter = BlurMaskFilter(textSize * blurRatio, BlurMaskFilter.Blur.NORMAL)
            tp.alpha = (tp.alpha * blurAlpha).toInt().coerceIn(0, 255)
        }
        if (shadowColor != 0) {
            val offset = textSize * shadowScale *
                if (outlinePass) SUBTITLE_SHADOW_OFFSET_OUTLINED_RATIO else SUBTITLE_SHADOW_OFFSET_RATIO
            tp.setShadowLayer(textSize * SUBTITLE_SHADOW_RADIUS_RATIO * shadowScale, offset, offset, shadowColor)
        }
    }

    override fun drawBackground(
        canvas: Canvas, paint: Paint, left: Int, right: Int, top: Int, baseline: Int, bottom: Int,
        text: CharSequence, start: Int, end: Int, lineNumber: Int
    ) {
        if (roundedBackground == 0) return
        // Media3 draws an outlined cue twice (the outline, then the text over it): the box goes under the first only.
        if (strokeRatio > 0f && paint.style != Paint.Style.FILL_AND_STROKE) return
        var last = end
        while (last > start && text[last - 1].isWhitespace()) last--
        if (last <= start) return
        val width = paint.measureText(text, start, last)
        val pad = paint.textSize * 0.25f
        val centre = (left + right) / 2f
        val box = RectF(centre - width / 2f - pad, top.toFloat(), centre + width / 2f + pad, bottom.toFloat())
        val radius = paint.textSize * radiusRatio
        // Its own paint: the text paint's colour, style and shadow stay as Media3 set them.
        canvas.drawRoundRect(box, radius, radius, backgroundPaint.apply { color = roundedBackground })
    }

    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    override fun equals(other: Any?): Boolean =
        other is SubtitleEdgeSpan && other.strokeRatio == strokeRatio && other.shadowColor == shadowColor &&
            other.shadowScale == shadowScale && other.blurRatio == blurRatio && other.blurAlpha == blurAlpha &&
            other.roundedBackground == roundedBackground && other.radiusRatio == radiusRatio

    override fun hashCode(): Int =
        ((((31 * strokeRatio.hashCode() + shadowColor) * 31 + shadowScale.hashCode()) * 31 + blurRatio.hashCode()) * 31 +
            roundedBackground) * 31 + radiusRatio.hashCode()
}

/** libass shadow offset of the size-2 shadow, matched to ExoPlayer's. */
internal const val MPV_SUBTITLE_SHADOW_OFFSET = 1.5

internal data class MpvSubtitleEdges(
    val outlineSize: Double, val shadowOffset: Double,
    val borderStyle: String, val backColor: Int
)

internal fun mpvSubtitleOutlineSize(size: SubtitleOutlineSize): Double = when (size) {
    SubtitleOutlineSize.OFF -> 0.0
    SubtitleOutlineSize.THIN -> 0.5
    SubtitleOutlineSize.NORMAL -> 1.0
    SubtitleOutlineSize.MEDIUM -> 1.5
    SubtitleOutlineSize.THICK -> 2.0
}

internal fun mpvSubtitleEdges(style: SubtitleStyleSettings, ass: Boolean): MpvSubtitleEdges {
    // sub-ass-override=no leaves authored ASS styles intact.
    val size = style.effectiveOutlineSize
    val outline = when {
        size == SubtitleOutlineSize.OFF -> 0.0
        ass -> style.outlineWidth.coerceIn(1, 6).toDouble()
        else -> mpvSubtitleOutlineSize(size)
    }
    // libass has no text shadow inside a background box, so the box wins when one is set.
    if (hasSubtitleBackground(style)) return MpvSubtitleEdges(outline, 5.0, "background-box", style.backgroundColor)
    if (style.effectiveShadowEnabled) {
        return MpvSubtitleEdges(
            outline, MPV_SUBTITLE_SHADOW_OFFSET * subtitleShadowScale(style.shadowSize),
            "outline-and-shadow", subtitleShadowColor(style.shadowOpacity)
        )
    }
    return MpvSubtitleEdges(outline, 0.0, "outline-and-shadow", style.backgroundColor)
}
