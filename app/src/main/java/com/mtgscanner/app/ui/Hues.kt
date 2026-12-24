package com.mtgscanner.app.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import com.mtgscanner.app.Look
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** The hue of the app's own green. */
internal const val OWN_HUE = 178

/** The themes to pick from. Null is the app's own. */
internal val THEMES = listOf(
    "Wolf green" to Look(), "Ocean" to Look(hue = 245), "Violet" to Look(hue = 300), "Rose" to Look(hue = 0),
    "Ember" to Look(hue = 32), "Gold" to Look(hue = 85), "Forest" to Look(hue = 145), "Stone" to Look(grey = true),
)

/**
 * The same shade in the theme's colour. It works in Oklab, which goes by how bright colours look, so text stands out
 * from its background as well as it did before.
 */
internal fun Color.themed(look: Look): Color {
    if (look.hue == null && !look.grey) return this
    val lab = convert(ColorSpaces.Oklab)
    val angle = look.hue?.let { it * PI.toFloat() / 180 } ?: atan2(lab.blue, lab.green)
    var strength = hypot(lab.green, lab.blue) * if (look.grey) 0.2f else 1.25f
    // A screen can't show every hue as strongly at every brightness.
    repeat(40) {
        val rgb = Color(lab.red, strength * cos(angle), strength * sin(angle), alpha, ColorSpaces.Oklab).convert(ColorSpaces.LinearExtendedSrgb)
        if (listOf(rgb.red, rgb.green, rgb.blue).all { it in -0.001f..1.001f }) return rgb.convert(ColorSpaces.Srgb)
        strength *= 0.93f
    }
    return Color(lab.red, 0f, 0f, alpha, ColorSpaces.Oklab).convert(ColorSpaces.Srgb)
}

/** Prices keep their gold and mistakes their red. */
internal fun ColorScheme.themed(look: Look): ColorScheme {
    if (look.hue == null && !look.grey) return this
    fun Color.t() = themed(look)
    return copy(
        primary = primary.t(), onPrimary = onPrimary.t(), primaryContainer = primaryContainer.t(), onPrimaryContainer = onPrimaryContainer.t(),
        secondaryContainer = secondaryContainer.t(), onSecondaryContainer = onSecondaryContainer.t(),
        background = background.t(), onBackground = onBackground.t(), surface = surface.t(), onSurface = onSurface.t(),
        surfaceVariant = surfaceVariant.t(), onSurfaceVariant = onSurfaceVariant.t(), surfaceTint = surfaceTint.t(),
        surfaceContainerLowest = surfaceContainerLowest.t(), surfaceContainerLow = surfaceContainerLow.t(), surfaceContainer = surfaceContainer.t(),
        surfaceContainerHigh = surfaceContainerHigh.t(), surfaceContainerHighest = surfaceContainerHighest.t(),
        outline = outline.t(), outlineVariant = outlineVariant.t(),
    )
}
