package com.lagradost.cloudstream3.tv.presentation.common

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.lagradost.cloudstream3.tv.presentation.theme.TvColors
import com.lagradost.cloudstream3.tv.presentation.theme.TvDimens
import com.lagradost.cloudstream3.tv.presentation.theme.TvTextStyles
import kotlin.math.cos
import kotlin.math.sin

private const val STAR_POINTS = 5
private const val STAR_INNER_RATIO = 0.42f
/** Star height relative to the label line height (mockup: ★ about the cap height of 20 px text). */
private const val STAR_TO_LINE_RATIO = 0.72f

/**
 * Rating badge in the top-right corner of a poster (mockup "Cards / Rating badge").
 *
 * Drawn on the poster itself instead of a child `Text`: no extra layout node per poster, the star is a
 * path (Figtree has no U+2605, a font-fallback run costs a lot more to shape), and the label layout is
 * shared by all posters with the same value. Static: nothing here reads focus.
 */
internal fun Modifier.posterRatingBadge(
    ratingLabel: String?,
    fontFamilyResolver: FontFamily.Resolver,
): Modifier {
    if (ratingLabel == null) return this
    return drawWithCache {
        val text = PosterRatingLayoutCache.layout(ratingLabel, fontFamilyResolver, this, layoutDirection)
        val paddingH = TvDimens.BadgeHorizontalPadding.toPx()
        val paddingV = TvDimens.BadgeVerticalPadding.toPx()
        val gap = TvDimens.BadgeStarGap.toPx()
        val starSize = text.size.height * STAR_TO_LINE_RATIO
        val badgeSize = Size(
            width = paddingH + starSize + gap + text.size.width + paddingH,
            height = text.size.height + 2 * paddingV,
        )
        val margin = TvDimens.BadgeMargin.toPx()
        val topLeft = Offset(size.width - margin - badgeSize.width, margin)
        val radius = CornerRadius(TvDimens.BadgeRadius.toPx())
        val star = starPath(
            center = Offset(topLeft.x + paddingH + starSize / 2f, topLeft.y + badgeSize.height / 2f),
            outerRadius = starSize / 2f,
        )
        val textTopLeft = Offset(topLeft.x + paddingH + starSize + gap, topLeft.y + paddingV)

        onDrawWithContent {
            drawContent()
            drawRoundRect(TvColors.PosterRatingBadge, topLeft, badgeSize, radius)
            drawPath(star, TvColors.Accent)
            drawText(text, topLeft = textTopLeft)
        }
    }
}

private fun starPath(center: Offset, outerRadius: Float): Path {
    val innerRadius = outerRadius * STAR_INNER_RATIO
    val step = Math.PI / STAR_POINTS
    return Path().apply {
        for (i in 0 until STAR_POINTS * 2) {
            val r = if (i % 2 == 0) outerRadius else innerRadius
            val angle = -Math.PI / 2 + i * step
            val x = center.x + (r * cos(angle)).toFloat()
            val y = center.y + (r * sin(angle)).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
}

/**
 * Ratings repeat a lot ("7.4" on many posters, at most ~90 distinct labels), so each label is laid out once.
 * Draw runs on the main thread only; the cache is dropped when density, font scale or fonts change.
 */
private object PosterRatingLayoutCache {
    private val layouts = HashMap<String, TextLayoutResult>()
    private var measurer: TextMeasurer? = null
    private var resolver: FontFamily.Resolver? = null
    private var density = 0f
    private var fontScale = 0f
    private var direction: LayoutDirection? = null

    fun layout(
        label: String,
        fontFamilyResolver: FontFamily.Resolver,
        density: Density,
        layoutDirection: LayoutDirection,
    ): TextLayoutResult {
        if (resolver !== fontFamilyResolver || this.density != density.density ||
            fontScale != density.fontScale || direction != layoutDirection
        ) {
            layouts.clear()
            resolver = fontFamilyResolver
            this.density = density.density
            fontScale = density.fontScale
            direction = layoutDirection
            measurer = TextMeasurer(fontFamilyResolver, density, layoutDirection, cacheSize = 0)
        }
        return layouts.getOrPut(label) {
            measurer!!.measure(
                text = label,
                style = TvTextStyles.Badge.copy(color = TvColors.Text),
                maxLines = 1,
            )
        }
    }
}
