package com.mtgscanner.app.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val Bands = mapOf(
    'W' to ("White" to Color(0xFFF6EDCB)), 'U' to ("Blue" to Color(0xFF1F74DB)), 'B' to ("Black" to Color(0xFF3A3642)),
    'R' to ("Red" to Color(0xFFDD3A2E)), 'G' to ("Green" to Color(0xFF23914F)),
)
private val Colourless = "Colourless" to Color(0xFFA7A9AE)

private fun bandsOf(colours: String) = colours.mapNotNull { Bands[it] }.ifEmpty { listOf(Colourless) }

/** Five are a little narrower, which leaves room for a line of text beside them. */
internal fun bandsWidth(colours: String): Dp = bandsOf(colours).size.let { minOf(9.dp * it, 38.dp) }

/** A band for each of a deck's colours, side by side from top to bottom. */
@Composable
internal fun ColourBands(colours: String) {
    val bands = bandsOf(colours)
    Spacer(
        Modifier.width(bandsWidth(colours)).fillMaxHeight()
            .semantics { contentDescription = bands.joinToString { it.first } }
            .drawBehind {
                val each = size.width / bands.size
                bands.forEachIndexed { i, (_, colour) ->
                    drawRect(colour, Offset(each * i, 0f), Size(each, size.height))
                    // A thin light edge keeps black apart from a dark picture.
                    drawRect(Color.White.copy(alpha = 0.6f), Offset(each * i, 0f), Size(1.dp.toPx(), size.height))
                }
                drawRect(Color.White.copy(alpha = 0.6f), Offset(size.width - 1.dp.toPx(), 0f), Size(1.dp.toPx(), size.height))
            },
    )
}
