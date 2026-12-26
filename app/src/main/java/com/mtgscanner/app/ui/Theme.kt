package com.mtgscanner.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.mtgscanner.app.Brightness
import com.mtgscanner.app.Look
import com.mtgscanner.app.LookStyle
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mtgscanner.app.R

/** The look is foil on dark ink: quiet surfaces, with the shimmer kept for foils, packs and headline values. */
val Ink = Color(0xFF0E1518)
val OnInk = Color(0xFFF2FBF9)

val FoilColors = listOf(
    Color(0xFF7FE7D0), Color(0xFF8CC8FF), Color(0xFFC6A8FF), Color(0xFFFFB0D0), Color(0xFFFFD9A0),
)
val FoilBrush = Brush.linearGradient(FoilColors)

private val LocalInkBrush = staticCompositionLocalOf { inkBrush(Look()) }
private fun inkBrush(look: Look) = Brush.linearGradient(listOf(Color(0xFF1D3F44).themed(look), Color(0xFF15262B).themed(look)))
val InkBrush: Brush @Composable get() = LocalInkBrush.current

private val dark = darkColorScheme(
    primary = Color(0xFF86DCC9), onPrimary = Color(0xFF00382F),
    primaryContainer = Color(0xFF17453D), onPrimaryContainer = Color(0xFFB9F3E5),
    secondary = Color(0xFFEBC284), onSecondary = Color(0xFF432C00),
    secondaryContainer = Color(0xFF234247), onSecondaryContainer = Color(0xFFD5EEF0),
    tertiary = Color(0xFFC6A8FF), onTertiary = Color(0xFF2F1563),
    background = Ink, onBackground = Color(0xFFE4ECEC),
    surface = Ink, onSurface = Color(0xFFE4ECEC),
    surfaceVariant = Color(0xFF263438), onSurfaceVariant = Color(0xFFA3B5B7),
    surfaceTint = Color(0xFF86DCC9),
    surfaceContainerLowest = Color(0xFF0A1012), surfaceContainerLow = Color(0xFF141D21),
    surfaceContainer = Color(0xFF172226), surfaceContainerHigh = Color(0xFF1C292E),
    surfaceContainerHighest = Color(0xFF1C292E),
    outline = Color(0xFF6A7F82), outlineVariant = Color(0xFF2B3A3E),
)

private val light = lightColorScheme(
    primary = Color(0xFF0B6B5D), onPrimary = Color.White,
    primaryContainer = Color(0xFFC8F0E6), onPrimaryContainer = Color(0xFF06382F),
    secondary = Color(0xFF875900), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3E8E6), onSecondaryContainer = Color(0xFF10363A),
    tertiary = Color(0xFF6A4BB0), onTertiary = Color.White,
    background = Color(0xFFF3F7F6), onBackground = Color(0xFF132023),
    surface = Color(0xFFF3F7F6), onSurface = Color(0xFF132023),
    surfaceVariant = Color(0xFFDFE8E7), onSurfaceVariant = Color(0xFF4C5F63),
    surfaceTint = Color(0xFF0B6B5D),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFBFDFC),
    surfaceContainer = Color(0xFFE9F0EF), surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color.White,
    outline = Color(0xFF6E8285), outlineVariant = Color(0xFFD0DCDB),
)

val HeadingFont = FontFamily(
    Font(R.font.bricolage_semibold, FontWeight.SemiBold),
    Font(R.font.bricolage_bold, FontWeight.Bold),
)

private val type = Typography().run {
    fun androidx.compose.ui.text.TextStyle.heading(weight: FontWeight = FontWeight.SemiBold) =
        copy(fontFamily = HeadingFont, fontWeight = weight)
    copy(
        displaySmall = displaySmall.heading(FontWeight.Bold),
        headlineMedium = headlineMedium.heading(FontWeight.Bold),
        headlineSmall = headlineSmall.heading(),
        titleLarge = titleLarge.heading(),
        titleMedium = titleMedium.heading(),
    )
}

private val shapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
)

@Composable
fun AppTheme(look: Look = Look(), content: @Composable () -> Unit) {
    val fantasy = fantasyOf(look.style)
    if (fantasy != null) {
        CompositionLocalProvider(LocalFantasy provides fantasy, LocalInkBrush provides fantasy.panel) {
            MaterialTheme(fantasy.scheme, fantasy.shapes, fantasy.type, content)
        }
        return
    }
    val darkTheme = look.isDark()
    val scheme = remember(look, darkTheme) { (if (darkTheme) dark else light).themed(look) }
    CompositionLocalProvider(LocalFantasy provides null, LocalInkBrush provides remember(look) { inkBrush(look) }) { MaterialTheme(scheme, shapes, type, content) }
}

@Composable
fun Look.isDark() = if (style != LookStyle.CLASSIC) true else when (brightness) {
    Brightness.PHONE -> isSystemInDarkTheme()
    Brightness.LIGHT -> false
    Brightness.DARK -> true
}
