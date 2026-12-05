package com.vdm.mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.vdm.mobile.data.AccentTheme
import com.vdm.mobile.data.SurfaceMood

@Immutable
data class AccentPalette(
    val neon: Color,
    val dim: Color,
    val secondary: Color,
    val onPrimary: Color
)

@Immutable
data class AetherColors(
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val glassFill: Color,
    val glassStrong: Color,
    val glassBorder: Color,
    val dockFill: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentDim: Color,
    val accentSecondary: Color,
    val onAccent: Color,
    val success: Color,
    val danger: Color,
    val warning: Color
)

fun accentPaletteFor(accent: AccentTheme): AccentPalette = when (accent) {
    AccentTheme.MERCURY -> AccentPalette(
        neon = Color(0xFFE2E8F4),
        dim = Color(0xFFB8C4DB),
        secondary = Color(0xFF7AA7FF),
        onPrimary = Color(0xFF06080D)
    )
    AccentTheme.COBALT -> AccentPalette(
        neon = Color(0xFF5B9AFF),
        dim = Color(0xFF3B82F6),
        secondary = Color(0xFFA5C8FF),
        onPrimary = Color(0xFF050914)
    )
    AccentTheme.ROSE -> AccentPalette(
        neon = Color(0xFFF472B6),
        dim = Color(0xFFDB2777),
        secondary = Color(0xFFFDA4AF),
        onPrimary = Color(0xFF180610)
    )
    AccentTheme.SOLAR -> AccentPalette(
        neon = Color(0xFFF5C26B),
        dim = Color(0xFFD99B38),
        secondary = Color(0xFFFDE68A),
        onPrimary = Color(0xFF140D04)
    )
    AccentTheme.JADE -> AccentPalette(
        neon = Color(0xFF34D399),
        dim = Color(0xFF10B981),
        secondary = Color(0xFF99F6E4),
        onPrimary = Color(0xFF041C13)
    )
    AccentTheme.IRIS -> AccentPalette(
        neon = Color(0xFFA78BFA),
        dim = Color(0xFF7C3AED),
        secondary = Color(0xFFC4B5FD),
        onPrimary = Color(0xFF0C071C)
    )
}

fun aetherColorsFor(mood: SurfaceMood, accent: AccentTheme): AetherColors {
    val ap = accentPaletteFor(accent)
    return when (mood) {
        SurfaceMood.OBSIDIAN -> AetherColors(
            isDark = true,
            bg = Color(0xFF07080C),
            surface = Color(0xFF0F1219),
            surfaceElevated = Color(0xFF161A24),
            glassFill = Color(0xCC111520),
            glassStrong = Color(0xE8151A27),
            glassBorder = Color(0x24FFFFFF),
            dockFill = Color(0xE610141F),
            textPrimary = Color(0xFFF4F7FD),
            textSecondary = Color(0xFF9CA8BF),
            textMuted = Color(0xFF69758E),
            accent = ap.neon,
            accentDim = ap.dim,
            accentSecondary = ap.secondary,
            onAccent = ap.onPrimary,
            success = Color(0xFF34D399),
            danger = Color(0xFFF87171),
            warning = Color(0xFFFBBF24)
        )
        SurfaceMood.PORCELAIN -> {
            val lightAccent = if (accent == AccentTheme.MERCURY) Color(0xFF1E293B) else ap.dim
            val lightOnAccent = Color(0xFFFFFFFF)
            AetherColors(
                isDark = false,
                bg = Color(0xFFF4F5F8),
                surface = Color(0xFFFFFFFF),
                surfaceElevated = Color(0xFFF8F9FC),
                glassFill = Color(0xD9FFFFFF),
                glassStrong = Color(0xF2FFFFFF),
                glassBorder = Color(0x1E0D111C),
                dockFill = Color(0xEBFFFFFF),
                textPrimary = Color(0xFF0D111C),
                textSecondary = Color(0xFF4B5568),
                textMuted = Color(0xFF7D879A),
                accent = lightAccent,
                accentDim = ap.dim,
                accentSecondary = ap.secondary,
                onAccent = lightOnAccent,
                success = Color(0xFF059669),
                danger = Color(0xFFDC2626),
                warning = Color(0xFFD97706)
            )
        }
        SurfaceMood.MIDNIGHT -> AetherColors(
            isDark = true,
            bg = Color(0xFF050915),
            surface = Color(0xFF0B1224),
            surfaceElevated = Color(0xFF111B34),
            glassFill = Color(0xCC0D1730),
            glassStrong = Color(0xE8101C3A),
            glassBorder = Color(0x2E8AB4FF),
            dockFill = Color(0xEB0A1329),
            textPrimary = Color(0xFFF0F6FF),
            textSecondary = Color(0xFF95ABD2),
            textMuted = Color(0xFF60769E),
            accent = ap.neon,
            accentDim = ap.dim,
            accentSecondary = ap.secondary,
            onAccent = ap.onPrimary,
            success = Color(0xFF34D399),
            danger = Color(0xFFFB7185),
            warning = Color(0xFFFBBF24)
        )
    }
}

val LocalAetherColors = staticCompositionLocalOf {
    aetherColorsFor(SurfaceMood.OBSIDIAN, AccentTheme.MERCURY)
}

private val AetherTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.4).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 21.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp
    )
)

@Composable
fun VdmAetherTheme(
    surfaceMood: SurfaceMood,
    accentTheme: AccentTheme,
    content: @Composable () -> Unit
) {
    val aether = aetherColorsFor(surfaceMood, accentTheme)
    val materialScheme = if (aether.isDark) {
        darkColorScheme(
            primary = aether.accent,
            onPrimary = aether.onAccent,
            secondary = aether.accentSecondary,
            background = aether.bg,
            onBackground = aether.textPrimary,
            surface = aether.surface,
            onSurface = aether.textPrimary,
            surfaceVariant = aether.surfaceElevated,
            onSurfaceVariant = aether.textSecondary,
            error = aether.danger
        )
    } else {
        lightColorScheme(
            primary = aether.accent,
            onPrimary = aether.onAccent,
            secondary = aether.accentSecondary,
            background = aether.bg,
            onBackground = aether.textPrimary,
            surface = aether.surface,
            onSurface = aether.textPrimary,
            surfaceVariant = aether.surfaceElevated,
            onSurfaceVariant = aether.textSecondary,
            error = aether.danger
        )
    }

    CompositionLocalProvider(LocalAetherColors provides aether) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = AetherTypography,
            content = content
        )
    }
}
