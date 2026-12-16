package com.akashic.records.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * MiniHub(Midnight Dark / Daylight Light) 시각 토큰을 그대로 반영한
 * Akashic Re Cords 전용 시맨틱 컬러 팔레트입니다.
 */
@Immutable
data class AkashicExtendedColors(
    val editorBg: Color,
    val editorSidebar: Color,
    val editorHeader: Color,
    val editorBorder: Color,
    val editorAccent: Color,
    val editorText: Color,
    val editorMuted: Color,
    val panel: Color,
    val hover: Color,
    val green: Color,
    val red: Color,
    val amber: Color,
    val syntaxHtml: Color,
    val syntaxCss: Color,
    val syntaxJs: Color,
    val syntaxJson: Color,
    val syntaxKt: Color
)

val MidnightDarkExtendedColors = AkashicExtendedColors(
    editorBg = Color(0xFF14151D),
    editorSidebar = Color(0xFF111219),
    editorHeader = Color(0xFF171820),
    editorBorder = Color(0xFF292A36),
    editorAccent = Color(0xFFAB91FF),
    editorText = Color(0xFFD8D9E6),
    editorMuted = Color(0xFF797D94),
    panel = Color(0xFF1B1C27),
    hover = Color(0xFF252633),
    green = Color(0xFF75D7B0),
    red = Color(0xFFFF7D93),
    amber = Color(0xFFE6BB76),
    syntaxHtml = Color(0xFFEFAE82),
    syntaxCss = Color(0xFF83B5FA),
    syntaxJs = Color(0xFFE4CB78),
    syntaxJson = Color(0xFFB6A0EF),
    syntaxKt = Color(0xFFC5A0ED)
)

val DaylightLightExtendedColors = AkashicExtendedColors(
    editorBg = Color(0xFFFAFBFE),
    editorSidebar = Color(0xFFF2F3F8),
    editorHeader = Color(0xFFFFFFFF),
    editorBorder = Color(0xFFE2E4EC),
    editorAccent = Color(0xFF7958DC),
    editorText = Color(0xFF232638),
    editorMuted = Color(0xFF7B8195),
    panel = Color(0xFFFFFFFF),
    hover = Color(0xFFE9EAF3),
    green = Color(0xFF238D75),
    red = Color(0xFFD85065),
    amber = Color(0xFFC98A2C),
    syntaxHtml = Color(0xFFD46A28),
    syntaxCss = Color(0xFF2B6CB0),
    syntaxJs = Color(0xFFB7791F),
    syntaxJson = Color(0xFF6B46C1),
    syntaxKt = Color(0xFF7958DC)
)

private val MidnightDarkColorScheme = darkColorScheme(
    primary = Color(0xFFAB91FF),
    onPrimary = Color(0xFF20143F),
    primaryContainer = Color(0xFF2A2344),
    onPrimaryContainer = Color(0xFFD8D9E6),
    secondary = Color(0xFF75D7B0),
    onSecondary = Color(0xFF0E2A20),
    background = Color(0xFF14151D),
    onBackground = Color(0xFFD8D9E6),
    surface = Color(0xFF171820),
    onSurface = Color(0xFFD8D9E6),
    surfaceVariant = Color(0xFF1B1C27),
    onSurfaceVariant = Color(0xFF797D94),
    outline = Color(0xFF292A36),
    outlineVariant = Color(0xFF252633),
    error = Color(0xFFFF7D93),
    onError = Color(0xFF3B0914)
)

private val DaylightLightColorScheme = lightColorScheme(
    primary = Color(0xFF7958DC),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFECE6FF),
    onPrimaryContainer = Color(0xFF232638),
    secondary = Color(0xFF238D75),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFFAFBFE),
    onBackground = Color(0xFF232638),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF232638),
    surfaceVariant = Color(0xFFF2F3F8),
    onSurfaceVariant = Color(0xFF7B8195),
    outline = Color(0xFFE2E4EC),
    outlineVariant = Color(0xFFE9EAF3),
    error = Color(0xFFD85065),
    onError = Color(0xFFFFFFFF)
)

val LocalAkashicColors = staticCompositionLocalOf { MidnightDarkExtendedColors }

object AkashicTheme {
    val colors: AkashicExtendedColors
        @Composable
        get() = LocalAkashicColors.current
}

@Composable
fun AkashicAppTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val extendedColors = if (darkTheme) MidnightDarkExtendedColors else DaylightLightExtendedColors
    val colorScheme = if (darkTheme) MidnightDarkColorScheme else DaylightLightColorScheme

    CompositionLocalProvider(LocalAkashicColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}
