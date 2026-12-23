package com.mtgscanner.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em

private val SYMBOL = Regex("""\{([^{}\s]{1,5})\}""")

/** Shows Scryfall's "{2}{R}" codes as coloured pips. Screen readers and copying still get the codes. */
@Composable
fun ManaText(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    val codes = remember(text) { SYMBOL.findAll(text).map { it.groupValues[1] }.toSet() }
    val annotated = remember(text) {
        buildAnnotatedString {
            var end = 0
            SYMBOL.findAll(text).forEach { match ->
                append(text.substring(end, match.range.first))
                appendInlineContent(match.groupValues[1], match.value)
                end = match.range.last + 1
            }
            append(text.substring(end))
        }
    }
    val content = codes.associateWith { code ->
        InlineTextContent(Placeholder(1.2.em, 1.1.em, PlaceholderVerticalAlign.TextCenter)) { Pip(code, style) }
    }
    Text(annotated, modifier, style = style, inlineContent = content)
}

@Composable
private fun Pip(code: String, style: TextStyle) {
    val colours = code.split("/").mapNotNull(::pipColour).ifEmpty { listOf(GREY) }
    // Hybrid symbols are split down the middle.
    val fill = Brush.linearGradient(0f to colours.first(), 0.5f to colours.first(), 0.5f to colours.last(), 1f to colours.last())
    val size = with(LocalDensity.current) { (style.fontSize * 0.68f).toDp().toSp() }
    Box(Modifier.fillMaxSize().padding(horizontal = 0.75.dp).clip(CircleShape).background(fill)
        .border(0.5.dp, Color(0x40000000), CircleShape), Alignment.Center) {
        Text(
            code.replace("/", ""),
            color = Color(0xFF16110D),
            fontSize = if (code.length > 2) size * 0.72f else size,
            lineHeight = size,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
        )
    }
}

private val GREY = Color(0xFFCFCAC5)

private fun pipColour(letter: String): Color? = when (letter) {
    "W" -> Color(0xFFF8F1CF)
    "U" -> Color(0xFFA6D5F0)
    "B" -> Color(0xFFB9ADAB)
    "R" -> Color(0xFFF3A389)
    "G" -> Color(0xFF97CFA8)
    else -> if (letter == "P") null else GREY
}
