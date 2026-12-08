package com.jimboyo.localbeat.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.jimboyo.localbeat.AppFont
import com.jimboyo.localbeat.ColorStyle
import com.jimboyo.localbeat.R
import com.jimboyo.localbeat.ThemeMode

@OptIn(ExperimentalTextApi::class)
fun fontFamily(font: AppFont): FontFamily {
    val res = when (font) {
        AppFont.FIGTREE -> R.font.figtree
        AppFont.INTER -> R.font.inter
        AppFont.NUNITO_SANS -> R.font.nunito_sans
        AppFont.ATKINSON -> R.font.atkinson
    }
    // The bundled fonts are variable fonts: one file, any weight.
    return FontFamily(
        listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { w ->
            Font(res, w, variationSettings = FontVariation.Settings(FontVariation.weight(w.weight)))
        }
    )
}

fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

private fun typography(family: FontFamily): Typography {
    val d = Typography()
    return Typography(
        displayLarge = d.displayLarge.copy(fontFamily = family),
        displayMedium = d.displayMedium.copy(fontFamily = family),
        displaySmall = d.displaySmall.copy(fontFamily = family),
        headlineLarge = d.headlineLarge.copy(fontFamily = family, fontWeight = FontWeight.Bold),
        headlineMedium = d.headlineMedium.copy(fontFamily = family, fontWeight = FontWeight.Bold),
        headlineSmall = d.headlineSmall.copy(fontFamily = family, fontWeight = FontWeight.Bold),
        titleLarge = d.titleLarge.copy(fontFamily = family, fontWeight = FontWeight.SemiBold),
        titleMedium = d.titleMedium.copy(fontFamily = family, fontWeight = FontWeight.SemiBold),
        titleSmall = d.titleSmall.copy(fontFamily = family, fontWeight = FontWeight.SemiBold),
        bodyLarge = d.bodyLarge.copy(fontFamily = family),
        bodyMedium = d.bodyMedium.copy(fontFamily = family),
        bodySmall = d.bodySmall.copy(fontFamily = family),
        labelLarge = d.labelLarge.copy(fontFamily = family, fontWeight = FontWeight.SemiBold),
        labelMedium = d.labelMedium.copy(fontFamily = family),
        labelSmall = d.labelSmall.copy(fontFamily = family),
    )
}

/**
 * "Listening Room", the LocalBeat suite's look (same as LocalBeat Studio on the
 * desktop): the room the records live in. Walnut-dark ground, turntable-felt
 * green fields that own the player strip and the bottom bar, and brass only on
 * play actions and what is playing. Flat fills, no gradients. Keep in step with
 * LocalBeatStudio `gui/src/theme.rs`.
 */
object Room {
    val walnut = Color(0xFF1C1612)
    val felt = Color(0xFF2E4636)
    val feltDeep = Color(0xFF24382B)
    val brass = Color(0xFFC9A04E)
    /** Brass for text and fills on the light ground (contrast). */
    val brassDark = Color(0xFF7E5B12)
    val cream = Color(0xFFEDE6DA)
    val dust = Color(0xFFA39887)
    val feltText = Color(0xFFB9C4B6)
    val ok = Color(0xFF7FB58C)
    val brandGold = Color(0xFFF2B33D)
    val brandNavy = Color(0xFF1B2A3A)

    /** Sage: the interface accent (links, selection, switches, headings); brass is kept for playing. */
    val sage = Color(0xFF9CC2A5)

    val dark = darkColorScheme(
        primary = sage, onPrimary = Color(0xFF13241A),
        primaryContainer = Color(0xFF2A3A2E), onPrimaryContainer = Color(0xFFD5E3D8),
        secondary = sage, onSecondary = Color(0xFF13241A),
        secondaryContainer = Color(0xFF262A21), onSecondaryContainer = Color(0xFFD5E3D8),
        tertiary = Color(0xFFD9937A), onTertiary = Color(0xFF2A130B),
        tertiaryContainer = Color(0xFF4A2A1E), onTertiaryContainer = Color(0xFFFFDBCF),
        background = walnut, onBackground = cream,
        surface = walnut, onSurface = cream,
        // Not exactly surfaceContainerHigh: Material picks a panel's text colour by
        // matching its colour, and surfaceVariant (muted text) would win.
        surfaceVariant = Color(0xFF31281F), onSurfaceVariant = dust,
        surfaceContainerLowest = Color(0xFF15100C), surfaceContainerLow = Color(0xFF211A15),
        surfaceContainer = Color(0xFF261E18), surfaceContainerHigh = Color(0xFF2D241D),
        surfaceContainerHighest = Color(0xFF362B23),
        surfaceTint = sage, inverseSurface = cream, inverseOnSurface = walnut,
        inversePrimary = felt,
        outline = Color(0xFF6E6256), outlineVariant = Color(0xFF3A3029),
        error = Color(0xFFE5735F), onError = Color(0xFF2B0E08),
        errorContainer = Color(0xFF4D2219), onErrorContainer = Color(0xFFFFDAD3),
        scrim = Color.Black,
    )

    val light = lightColorScheme(
        primary = felt, onPrimary = Color.White,
        primaryContainer = Color(0xFFD7E5DA), onPrimaryContainer = Color(0xFF16291D),
        secondary = felt, onSecondary = Color.White,
        secondaryContainer = Color(0xFFE4E9E0), onSecondaryContainer = Color(0xFF1E3326),
        tertiary = Color(0xFF9A4B30), onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFFDBCF), onTertiaryContainer = Color(0xFF3A1206),
        background = Color(0xFFF3EFE8), onBackground = Color(0xFF1F1A15),
        surface = Color(0xFFF3EFE8), onSurface = Color(0xFF1F1A15),
        surfaceVariant = Color(0xFFE5DED3), onSurfaceVariant = Color(0xFF6B6156),
        surfaceContainerLowest = Color(0xFFFBF9F5), surfaceContainerLow = Color(0xFFEEE9E1),
        surfaceContainer = Color(0xFFE9E3DA), surfaceContainerHigh = Color(0xFFE3DCD2),
        surfaceContainerHighest = Color(0xFFDCD4C9),
        surfaceTint = felt, inverseSurface = Color(0xFF2D241D), inverseOnSurface = cream,
        inversePrimary = sage,
        outline = Color(0xFF8F8478), outlineVariant = Color(0xFFD8D0C4),
        error = Color(0xFFB3261E), onError = Color.White,
        errorContainer = Color(0xFFF9DEDC), onErrorContainer = Color(0xFF410E0B),
        scrim = Color.Black,
    )

    /** The felt fields (player strip, bottom bar): the same in light and dark mode. */
    val felted = dark.copy(
        primary = cream, onPrimary = felt,
        surface = felt, onSurface = cream, background = felt, onBackground = cream,
        surfaceContainer = felt, surfaceContainerHigh = felt, surfaceContainerLow = felt,
        surfaceVariant = feltDeep, onSurfaceVariant = feltText,
        secondaryContainer = brass, onSecondaryContainer = walnut,
        outlineVariant = feltDeep,
    )
}

/** The colours of play actions and of what is playing: brass in Listening Room, primary with Material You. */
data class PlayColors(val fill: Color, val onFill: Color)

val LocalPlayColors = androidx.compose.runtime.staticCompositionLocalOf { PlayColors(Room.brass, Room.walnut) }

/**
 * Lays the content on a felt field (Listening Room); with Material You colours it
 * keeps the wallpaper scheme.
 */
@Composable
fun Felt(content: @Composable () -> Unit) {
    if (!LocalRoom.current) return content()
    androidx.compose.runtime.CompositionLocalProvider(LocalPlayColors provides PlayColors(Room.brass, Room.walnut)) {
        MaterialTheme(colorScheme = Room.felted, typography = MaterialTheme.typography, content = content)
    }
}

/** Listening Room or Material You colours, in the chosen light/dark mode and font. */
@Composable
fun LocalBeatTheme(mode: ThemeMode, style: ColorStyle, font: AppFont, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val colors = when (style) {
        ColorStyle.ROOM -> if (dark) Room.dark else Room.light
        ColorStyle.WALLPAPER -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }
    val type = remember(font) { typography(fontFamily(font)) }
    val play = when {
        style != ColorStyle.ROOM -> PlayColors(colors.primary, colors.onPrimary)
        dark -> PlayColors(Room.brass, Room.walnut)
        else -> PlayColors(Room.brassDark, Color.White)
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalRoom provides (style == ColorStyle.ROOM), LocalPlayColors provides play) {
        MaterialTheme(colorScheme = colors, typography = type, content = content)
    }
}
