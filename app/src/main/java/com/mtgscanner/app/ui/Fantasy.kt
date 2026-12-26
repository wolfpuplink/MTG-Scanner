package com.mtgscanner.app.ui

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mtgscanner.app.LookStyle
import com.mtgscanner.app.R

/** A look with materials of its own: stone, a forest by night or the stars. What it draws is in FantasyArt.kt. */
internal class Fantasy(
    val style: LookStyle,
    val scheme: ColorScheme,
    val shapes: Shapes,
    val type: Typography,
    /** Behind headline values and tiles. */
    val panel: Brush,
    /** Edges of panels, tiles and rows. */
    val frame: Color,
    /** The main button of a page. */
    val button: Brush,
    val buttonShape: Shape,
    /** For life totals. */
    val numbers: FontFamily,
    /** How far their figures are below the middle of a line, in parts of its height. */
    val numbersLow: Float,
    val glow: Shadow,
    /** One icon for each page at the bottom, from left to right. */
    val tabs: List<ImageVector>,
)

/** Null in the classic look. */
internal val LocalFantasy = staticCompositionLocalOf<Fantasy?> { null }

private val Cream = Color(0xFFFFF3DC)
private val Night = Color(0xFF14100C)

/** On a player's colour: dark on the classic pastels, light on the deep colours of the fantasy looks. */
internal val PanelInk: Color @Composable get() = if (LocalFantasy.current == null) Ink else Cream

/** On top of [PanelInk]. */
internal val PanelBack: Color @Composable get() = if (LocalFantasy.current == null) OnInk else Night

/** For what should catch the eye without being a foil card: foil in the classic look, else the look's own metal. */
internal val AccentBrush: Brush @Composable get() = LocalFantasy.current?.button ?: FoilBrush

/** On top of [AccentBrush]. */
internal val OnAccent: Color @Composable get() = LocalFantasy.current?.scheme?.onPrimaryContainer ?: Ink

/** The colours players can have. The same places in both lists have the same names. */
internal val SeatPalette: List<Color> @Composable get() = if (LocalFantasy.current == null) SeatColors else DeepSeatColors

internal val DeepSeatColors = listOf(
    Color(0xFF14684D), Color(0xFF2251A4), Color(0xFF6137A3), Color(0xFFA02E70), Color(0xFFA34F14),
    Color(0xFF56690F), Color(0xFF9C2020), Color(0xFF856300), Color(0xFF0B6A7E), Color(0xFF66717C), Color(0xFF3B434A), Color(0xFF60391F),
)

private val Spectral = FontFamily(
    Font(R.font.spectral_regular, FontWeight.Normal), Font(R.font.spectral_medium, FontWeight.Medium), Font(R.font.spectral_bold, FontWeight.Bold),
)
private val Cinzel = FontFamily(Font(R.font.scry_hall_semibold, FontWeight.SemiBold), Font(R.font.scry_hall_bold, FontWeight.Bold))
private val Decorative = FontFamily(Font(R.font.scry_atlas_bold, FontWeight.Bold))
private val Gotisch = FontFamily(Font(R.font.grenze_gotisch_semibold, FontWeight.SemiBold))

/** [scale] evens out fonts that are bigger or smaller than others of the same size. */
private fun typography(heading: FontFamily, weight: FontWeight, scale: Float, rows: FontFamily, rowSize: TextUnit) = Typography().run {
    fun TextStyle.head() = copy(fontFamily = heading, fontWeight = weight, fontSize = fontSize * scale)
    // Spectral looks smaller than Roboto.
    fun TextStyle.text(more: Float = 0.5f) = copy(fontFamily = Spectral, fontSize = (fontSize.value + more).sp, letterSpacing = 0.1.sp)
    copy(
        displayLarge = displayLarge.head(), displayMedium = displayMedium.head(), displaySmall = displaySmall.head(),
        headlineLarge = headlineLarge.head(), headlineMedium = headlineMedium.head(), headlineSmall = headlineSmall.head(),
        titleLarge = titleLarge.head(), titleMedium = titleMedium.copy(fontFamily = rows, fontWeight = FontWeight.Bold, fontSize = rowSize, letterSpacing = 0.sp),
        titleSmall = titleSmall.text().copy(fontWeight = FontWeight.Bold),
        bodyLarge = bodyLarge.text(), bodyMedium = bodyMedium.text(), bodySmall = bodySmall.text(1f),
        labelLarge = labelLarge.text().copy(fontWeight = FontWeight.Bold), labelMedium = labelMedium.text(), labelSmall = labelSmall.text(1f),
    )
}

private fun shapes(small: Int, medium: Int, large: Int) =
    Shapes(small = RoundedCornerShape(small.dp), medium = RoundedCornerShape(medium.dp), large = RoundedCornerShape(large.dp))

private fun gradient(from: Long, to: Long) = Brush.linearGradient(listOf(Color(from), Color(to)))

private val iron by lazy {
    Fantasy(
        LookStyle.IRON,
        darkColorScheme(
            primary = Color(0xFFE6C173), onPrimary = Color(0xFF2C1D04), primaryContainer = Color(0xFFD9B25F), onPrimaryContainer = Color(0xFF2C1D04),
            secondary = Color(0xFFDCB767), onSecondary = Color(0xFF2C1D04), secondaryContainer = Color(0xFF50411F), onSecondaryContainer = Color(0xFFFBE7BC),
            tertiary = Color(0xFFE59A7A), onTertiary = Color(0xFF3A1206),
            background = Color(0xFF1B191E), onBackground = Color(0xFFECDFC3), surface = Color(0xFF1B191E), onSurface = Color(0xFFECDFC3),
            surfaceVariant = Color(0xFF38343D), onSurfaceVariant = Color(0xFFC9BDA3), surfaceTint = Color(0xFFE6C173),
            surfaceContainerLowest = Color(0xFF0D0C10), surfaceContainerLow = Color(0xFF201D23), surfaceContainer = Color(0xFF232026),
            surfaceContainerHigh = Color(0xFF29262D), surfaceContainerHighest = Color(0xFF302C34),
            outline = Color(0xFF97855C), outlineVariant = Color(0xFF4F4631),
        ),
        shapes(5, 8, 10), typography(Cinzel, FontWeight.SemiBold, 0.95f, Cinzel, 14.5.sp),
        panel = gradient(0xFF17151B, 0xFF0D0C10), frame = Color(0xFFC9A253),
        button = Brush.verticalGradient(listOf(Color(0xFFF5D98F), Color(0xFFB98630))), buttonShape = CutCornerShape(14.dp),
        numbers = Cinzel, numbersLow = 0f, glow = Shadow(Color(0xCC000000), Offset(0f, 4f), 10f),
        tabs = FantasyIcons.run { listOf(LockedChest, Cards, AllSeeingEye, CrownedHeart, RoundTable) },
    )
}

private val moon by lazy {
    Fantasy(
        LookStyle.MOON,
        darkColorScheme(
            primary = Color(0xFFA9E3DA), onPrimary = Color(0xFF06262B), primaryContainer = Color(0xFF9FE6D7), onPrimaryContainer = Color(0xFF06262B),
            secondary = Color(0xFFF3D49A), onSecondary = Color(0xFF3B2800), secondaryContainer = Color(0xFF265660), onSecondaryContainer = Color(0xFFD8FAF3),
            tertiary = Color(0xFFC9C3F5), onTertiary = Color(0xFF231C52),
            background = Color(0xFF0B222B), onBackground = Color(0xFFE2F1EF), surface = Color(0xFF0B222B), onSurface = Color(0xFFE2F1EF),
            surfaceVariant = Color(0xFF1F404A), onSurfaceVariant = Color(0xFFAFC8CA), surfaceTint = Color(0xFFA9E3DA),
            surfaceContainerLowest = Color(0xFF06161C), surfaceContainerLow = Color(0xFF0E2832), surfaceContainer = Color(0xFF112D37),
            surfaceContainerHigh = Color(0xFF15343F), surfaceContainerHighest = Color(0xFF1A3C47),
            outline = Color(0xFF6F9395), outlineVariant = Color(0xFF2B4A52),
        ),
        shapes(12, 20, 22), typography(Gotisch, FontWeight.SemiBold, 1.24f, Spectral, 16.5.sp),
        panel = gradient(0xFF143A45, 0xFF0A222B), frame = Color(0x88A9D8D2),
        button = Brush.verticalGradient(listOf(Color(0xFFD6FAF3), Color(0xFF86DCC9))), buttonShape = RoundedCornerShape(50),
        numbers = Gotisch, numbersLow = 0.08f, glow = Shadow(Color(0x99FFFFFF), Offset.Zero, 28f),
        tabs = FantasyIcons.run { listOf(Chest, Scroll, CrystalBall, HeartDrop, HowlingWolf) },
    )
}

private val stars by lazy {
    Fantasy(
        LookStyle.STARS,
        darkColorScheme(
            primary = Color(0xFFF0D08A), onPrimary = Color(0xFF1A1638), primaryContainer = Color(0xFFE8C477), onPrimaryContainer = Color(0xFF1A1638),
            secondary = Color(0xFFFFD98F), onSecondary = Color(0xFF2B1F00), secondaryContainer = Color(0xFF3B4082), onSecondaryContainer = Color(0xFFFFF0CC),
            tertiary = Color(0xFFB9C6FF), onTertiary = Color(0xFF15205A),
            background = Color(0xFF10153A), onBackground = Color(0xFFF1EAD8), surface = Color(0xFF10153A), onSurface = Color(0xFFF1EAD8),
            surfaceVariant = Color(0xFF2B3166), onSurfaceVariant = Color(0xFFBFC1DC), surfaceTint = Color(0xFFF0D08A),
            surfaceContainerLowest = Color(0xFF080C24), surfaceContainerLow = Color(0xFF141A44), surfaceContainer = Color(0xFF181E4B),
            surfaceContainerHigh = Color(0xFF1D2455), surfaceContainerHighest = Color(0xFF242B60),
            outline = Color(0xFF888DB8), outlineVariant = Color(0xFF383F76),
        ),
        shapes(8, 12, 14), typography(Decorative, FontWeight.Bold, 0.9f, Spectral, 16.5.sp),
        panel = gradient(0xFF161C4A, 0xFF0A0E28), frame = Color(0xAAE8C477),
        button = Brush.verticalGradient(listOf(Color(0xFFFFE9B5), Color(0xFFD5A94F))), buttonShape = RoundedCornerShape(50),
        numbers = Cinzel, numbersLow = 0f, glow = Shadow(Color(0x88FFE7AB), Offset.Zero, 28f),
        tabs = FantasyIcons.run { listOf(Astrolabe, StarSwirl, Spyglass, Sun, Planet) },
    )
}

internal fun fantasyOf(style: LookStyle): Fantasy? = when (style) {
    LookStyle.CLASSIC -> null
    LookStyle.IRON -> iron
    LookStyle.MOON -> moon
    LookStyle.STARS -> stars
}
