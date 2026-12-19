package com.lagradost.cloudstream3.designsystem

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.lagradost.cloudstream3.R

/**
 * Roboto variable fonts (axis `wght`, Latin + Latin Extended + Cyrillic subset); weights below
 * API 26 fall back to the font default. Other scripts fall back to the system font.
 */
@OptIn(ExperimentalTextApi::class)
private fun roboto(resId: Int, weight: FontWeight) = Font(
    resId = resId,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

private fun family(resId: Int) = FontFamily(
    roboto(resId, FontWeight.Normal),
    roboto(resId, FontWeight.Medium),
    roboto(resId, FontWeight.SemiBold),
    roboto(resId, FontWeight.Bold),
    roboto(resId, FontWeight.ExtraBold),
)

/** Default UI font: headings, buttons, rows, body text. */
val RobotoFontFamily = family(R.font.roboto_variable)

/**
 * Narrow companion for content titles, player data (source, quality, time), uppercase labels,
 * badges and grey metadata lines. Do not use it for headings, buttons or body text.
 */
val RobotoCondensedFontFamily = family(R.font.roboto_condensed_variable)
