package ai.freefall.android.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object FreefallColors {
    val Canopy = Color(0xFFFF6233)
    val CanopyHi = Color(0xFFFF8F61)
    val CanopyDeep = Color(0xFFE34A1C)
    val Sky = Color(0xFF5E9BFF)
    val Hold = Color(0xFFF2A600)
    val Cutaway = Color(0xFFE3365A)
    val Landed = Color(0xFF1FA971)
    val Stratos = Color(0xFF0E1222)
    val StratosSurface = Color(0xFF151B31)
}

private val DarkPalette = darkColorScheme(
    primary = FreefallColors.Canopy,
    onPrimary = Color.White,
    secondary = FreefallColors.Sky,
    background = FreefallColors.Stratos,
    surface = FreefallColors.StratosSurface,
    onBackground = Color(0xFFF1F5F9),
    onSurface = Color(0xFFF1F5F9),
    error = FreefallColors.Cutaway,
)

private val LightPalette = lightColorScheme(
    primary = FreefallColors.Canopy,
    onPrimary = Color.White,
    secondary = FreefallColors.Sky,
    background = Color(0xFFF8FAFC),
    surface = Color.White,
    onBackground = Color(0xFF0F172A),
    onSurface = Color(0xFF0F172A),
    error = FreefallColors.Cutaway,
)

@Composable
fun FreefallTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkPalette else LightPalette,
        content = content
    )
}
