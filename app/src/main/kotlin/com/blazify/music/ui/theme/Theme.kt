/**
 * Blazify Project (C) 2026
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See NOTICE for contributors
 */

package com.blazify.music.ui.theme

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.rememberDynamicColorScheme
import com.materialkolor.score.Score

val DefaultThemeColor = Color(0xFFED5564)

// Pookify Sakura base theme colors (soft sakura pink -> lavender gradient)
val BlazeThemeColor = Color(0xFFF9A8D4)
val BlazeGradientEnd = Color(0xFFC4B5FD)

/**
 * Cards and sheets in pure-black dark.
 *
 * The iPhone uses #0A0A0A here, but it reaches that colour from a #000000 page
 * only when someone has deliberately turned pure black on — its own dark mode
 * is a tonal one that starts the page at 4% and the card at 9%, so the card is
 * more than twice the brightness of what it sits on. Copying the iPhone's
 * pure-black number onto a page that is genuinely #000000 left a 4% card that
 * did not read as a card at all. These keep the true-black page and restore
 * the step up to it.
 */
val BlazeBlackSurface = Color(0xFF141414)

/** A step above a card: search fields, chips, anything resting on one. */
val BlazeBlackSurfaceHigh = Color(0xFF1F1F1F)

@Composable
fun BlazifyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    pureBlack: Boolean = false,
    themeColor: Color = DefaultThemeColor,
    paletteStyle: PaletteStyle = PaletteStyle.TonalSpot,
    uiOpacity: Float = 1.0f,
    customSurfaceColor: Color? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    // Determine if system dynamic colors should be used (Android S+ and default theme color)
    val useSystemDynamicColor =
        (themeColor == DefaultThemeColor && customSurfaceColor == null && paletteStyle == PaletteStyle.TonalSpot && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)

    // Select the appropriate color scheme generation method
    val baseColorScheme = if (useSystemDynamicColor) {
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        rememberDynamicColorScheme(
            seedColor = themeColor,
            isDark = darkTheme,
            specVersion = ColorSpec.SpecVersion.SPEC_2025,
            style = paletteStyle,
        )
    }

    val colorScheme = remember(baseColorScheme, pureBlack, darkTheme, uiOpacity, customSurfaceColor) {
        val withBlack = if (darkTheme && pureBlack) baseColorScheme.pureBlack(true) else baseColorScheme
        val withCustomSurface = if (customSurfaceColor != null) {
            withBlack.withCustomSurface(customSurfaceColor, darkTheme, pureBlack)
        } else {
            withBlack
        }
        val clampedAlpha = uiOpacity.coerceIn(0.45f, 1.0f)
        if (clampedAlpha < 0.995f) withCustomSurface.withUiOpacity(clampedAlpha) else withCustomSurface
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        content = content
    )
}

fun ColorScheme.withCustomSurface(
    tint: Color,
    darkTheme: Boolean,
    pureBlack: Boolean,
): ColorScheme {
    val bgBase = if (darkTheme) {
        if (pureBlack) Color.Black else Color(0xFF0B0A0F)
    } else {
        Color(0xFFFAF8FB)
    }
    val cardBase = if (darkTheme) Color(0xFF14131A) else Color.White
    val bg = androidx.compose.ui.graphics.lerp(bgBase, tint, if (darkTheme) 0.22f else 0.10f)
    val low = androidx.compose.ui.graphics.lerp(cardBase, tint, if (darkTheme) 0.28f else 0.12f)
    val mid = androidx.compose.ui.graphics.lerp(cardBase, tint, if (darkTheme) 0.34f else 0.15f)
    val high = androidx.compose.ui.graphics.lerp(cardBase, tint, if (darkTheme) 0.42f else 0.18f)
    return copy(
        background = bg,
        surface = bg,
        surfaceDim = bg,
        surfaceContainerLowest = bg,
        surfaceContainerLow = low,
        surfaceContainer = mid,
        surfaceContainerHigh = high,
        surfaceContainerHighest = high,
        surfaceVariant = high,
    )
}

fun ColorScheme.withUiOpacity(alpha: Float): ColorScheme {
    val cardAlpha = alpha.coerceIn(0.45f, 1.0f)
    val elevatedAlpha = (cardAlpha + 0.08f).coerceAtMost(0.98f)
    return copy(
        surfaceContainerLowest = surfaceContainerLowest.copy(alpha = cardAlpha),
        surfaceContainerLow = surfaceContainerLow.copy(alpha = cardAlpha),
        surfaceContainer = surfaceContainer.copy(alpha = cardAlpha),
        surfaceContainerHigh = surfaceContainerHigh.copy(alpha = elevatedAlpha),
        surfaceContainerHighest = surfaceContainerHighest.copy(alpha = elevatedAlpha),
        surfaceVariant = surfaceVariant.copy(alpha = elevatedAlpha),
    )
}

fun Bitmap.extractThemeColor(): Color {
    val colorsToPopulation = Palette.from(this)
        .maximumColorCount(8)
        .generate()
        .swatches
        .associate { it.rgb to it.population }
    val rankedColors = Score.score(colorsToPopulation)
    return Color(rankedColors.first())
}

fun Bitmap.extractGradientColors(): List<Color> {
    val extractedColors = Palette.from(this)
        .maximumColorCount(64)
        .generate()
        .swatches
        .associate { it.rgb to it.population }

    val orderedColors = Score.score(extractedColors, 2, 0xff4285f4.toInt(), true)
        .sortedByDescending { Color(it).luminance() }

    return if (orderedColors.size >= 2)
        listOf(Color(orderedColors[0]), Color(orderedColors[1]))
    else
        listOf(Color(0xFF595959), Color(0xFF0D0D0D))
}

/**
 * The pure-black dark scheme, matched to the iPhone build.
 *
 * Material generates every surface tone from the seed colour, so with an amber
 * seed a "black" theme still drew its cards in a warm brown-grey, and album-art
 * theming moved them about as the artwork changed. Blacking out `surface` and
 * `background` alone left every container role behind, which is most of what a
 * settings page is made of.
 *
 * These are the three steps the iPhone uses — black page, #0A0A0A card,
 * #121212 for anything sitting on a card — applied across the whole ramp so a
 * card is the same colour whatever is playing.
 */
fun ColorScheme.pureBlack(apply: Boolean) =
    if (apply) copy(
        background = Color.Black,
        surface = Color.Black,
        surfaceDim = Color.Black,
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = BlazeBlackSurface,
        surfaceContainer = BlazeBlackSurface,
        surfaceContainerHigh = BlazeBlackSurfaceHigh,
        surfaceContainerHighest = BlazeBlackSurfaceHigh,
        surfaceBright = BlazeBlackSurfaceHigh,
        surfaceVariant = BlazeBlackSurfaceHigh,
    ) else this

val ColorSaver = object : Saver<Color, Int> {
    override fun restore(value: Int): Color = Color(value)
    override fun SaverScope.save(value: Color): Int = value.toArgb()
}
