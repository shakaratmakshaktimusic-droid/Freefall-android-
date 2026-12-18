package ai.freefall.android.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Android port of Freefall's shared design tokens (Theme.swift).
 * Keep UI colours, type scale and radii aligned with the macOS command box.
 */
object FreefallColors {
    val Canopy = Color(0xFFFF6233)
    val CanopyHi = Color(0xFFFF8F61)
    val CanopyDeep = Color(0xFFE34A1C)
    val Sky = Color(0xFF5E9BFF)
    val Hold = Color(0xFFF2A600)
    val HoldDeep = Color(0xFFD48A00)
    val Cutaway = Color(0xFFE3365A)
    val Landed = Color(0xFF1FA971)
    val Stratos = Color(0xFF0E1222)

    // Freefall typography and neutral palette.
    val InkLight = Color(0xFF15171C)
    val InkDark = Color(0xFFF3F4F7)
    val Ink2Light = Color(0xFF5A606C)
    val Ink2Dark = Color(0xFFA4A9B5)
    val Ink3 = Color(0xFF8C919C)
    val SurfaceLight = Color(0xFFFFFFFF)
    val SurfaceDark = Color(0xFF1D1F26)
    val SurfaceSunkenLight = Color(0xFFF2F3F5)
    val SurfaceSunkenDark = Color(0xFF15171C)
    val HairlineLight = Color(0x1915171C)
    val HairlineDark = Color(0x17FFFFFF)
    val HairlineStrongLight = Color(0x2915171C)
    val HairlineStrongDark = Color(0x29FFFFFF)

    @Composable
    fun surfaceSunken(): Color = if (isSystemInDarkTheme()) SurfaceSunkenDark else SurfaceSunkenLight

    @Composable
    fun hairline(): Color = if (isSystemInDarkTheme()) HairlineDark else HairlineLight
}

private val DarkPalette = darkColorScheme(
    primary = FreefallColors.CanopyHi,
    onPrimary = Color.White,
    secondary = Color(0xFF7EAFFF),
    background = FreefallColors.SurfaceSunkenDark,
    surface = FreefallColors.SurfaceDark,
    surfaceVariant = Color(0xFF252831),
    onSurfaceVariant = FreefallColors.Ink2Dark,
    onBackground = FreefallColors.InkDark,
    onSurface = FreefallColors.InkDark,
    error = Color(0xFFFF5577),
)

private val LightPalette = lightColorScheme(
    primary = FreefallColors.Canopy,
    onPrimary = Color.White,
    secondary = FreefallColors.Sky,
    background = Color(0xFFF8F8F9),
    surface = FreefallColors.SurfaceLight,
    surfaceVariant = FreefallColors.SurfaceSunkenLight,
    onSurfaceVariant = FreefallColors.Ink2Light,
    onBackground = FreefallColors.InkLight,
    onSurface = FreefallColors.InkLight,
    error = FreefallColors.Cutaway,
)

private val FreefallTypography = Typography(
    displayLarge = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun FreefallTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkPalette else LightPalette,
        typography = FreefallTypography,
        content = content,
    )
}
