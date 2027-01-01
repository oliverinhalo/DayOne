package com.dayone.app.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.dayone.app.data.ThemeMode

const val DEFAULT_ACCENT_ARGB: Int = 0xFF00E5A0.toInt()

/** WCAG contrast ratio, 1 (identical) to 21 (black on white). */
private fun contrast(a: Color, b: Color): Float {
    val lighter = maxOf(a.luminance(), b.luminance())
    val darker = minOf(a.luminance(), b.luminance())
    return (lighter + 0.05f) / (darker + 0.05f)
}

/**
 * This colour, darkened just far enough to be read on a light [background]. The accents
 * are bright enough for a dark theme; on white, the default green text had a contrast of
 * about 1.6 to 1 where 4.5 is the usual minimum.
 */
fun Color.readableOn(background: Color, minimum: Float = 4.5f): Color {
    if (background.luminance() < 0.5f) return this
    var step = 0
    var colour = this
    while (contrast(colour, background) < minimum && step < 20) {
        step++
        colour = lerp(this, Color.Black, step / 20f)
    }
    return colour
}

private fun onColourFor(fill: Color) =
    if (contrast(fill, Color.Black) >= contrast(fill, Color.White)) Color.Black else Color.White

private fun schemeFor(accent: Color, dark: Boolean, amoled: Boolean) = if (dark) {
    val surface = if (amoled) Color.Black else Color(0xFF15151C)
    val tint = lerp(surface, accent, 0.28f)
    darkColorScheme(
        primary = accent,
        onPrimary = onColourFor(accent),
        primaryContainer = tint,
        onPrimaryContainer = Color(0xFFEDEDF2),
        secondary = lerp(surface, accent, 0.85f),
        onSecondary = onColourFor(accent),
        // Selected chips and tonal buttons. Left to Material's defaults these were lavender
        // whatever accent had been picked.
        secondaryContainer = tint,
        onSecondaryContainer = Color(0xFFEDEDF2),
        tertiary = accent,
        background = if (amoled) Color.Black else Color(0xFF0E0E14),
        surface = surface,
        surfaceVariant = if (amoled) Color(0xFF101014) else Color(0xFF23232D),
        surfaceContainer = if (amoled) Color(0xFF0A0A0C) else Color(0xFF1A1A22),
        surfaceContainerHigh = if (amoled) Color(0xFF121216) else Color(0xFF212129),
        surfaceContainerHighest = if (amoled) Color(0xFF1A1A1F) else Color(0xFF2B2B35),
        outline = Color(0xFF7A7A88)
    )
} else {
    val container = Color(0xFFF1F2F6)
    val primary = accent.readableOn(container)
    val tint = lerp(Color.White, accent, 0.35f)
    lightColorScheme(
        primary = primary,
        onPrimary = onColourFor(primary),
        primaryContainer = tint,
        onPrimaryContainer = Color(0xFF16161C),
        secondary = primary,
        secondaryContainer = tint,
        onSecondaryContainer = Color(0xFF16161C),
        tertiary = primary,
        background = Color(0xFFF7F8FA),
        surface = Color.White,
        surfaceVariant = Color(0xFFE9EAEF),
        surfaceContainer = container,
        surfaceContainerHigh = Color(0xFFE9EAF0),
        surfaceContainerHighest = Color(0xFFE1E2E9),
        outline = Color(0xFF7C7C88)
    )
}

private val DayOneTypography = Typography().let { base ->
    base.copy(
        headlineMedium = base.headlineMedium.merge(TextStyle(fontWeight = FontWeight.SemiBold)),
        titleLarge = base.titleLarge.merge(TextStyle(fontWeight = FontWeight.SemiBold)),
        titleMedium = base.titleMedium.merge(TextStyle(fontWeight = FontWeight.Medium)),
        labelLarge = base.labelLarge.merge(TextStyle(fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp))
    )
}

@Composable
fun DayOneTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
    amoledDark: Boolean = false,
    accentArgb: Int = DEFAULT_ACCENT_ARGB,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val context = LocalContext.current
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> schemeFor(Color(accentArgb), dark, amoledDark)
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            // Status/navigation icons flip to dark on light themes so they stay readable.
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }

    MaterialTheme(colorScheme = colors, typography = DayOneTypography, content = content)
}
