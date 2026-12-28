package com.mtgscanner.app.ui

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.Icons
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mtgscanner.app.data.DeckScore
import com.mtgscanner.app.data.ScoreKind

/** A ring for each score. Tapping one shows what it's made of; until then, it says what would help most. */
@Composable
fun ScoreRings(scores: List<DeckScore>) {
    var openKind by rememberSaveable { mutableStateOf(scores.singleOrNull()?.kind) }
    val open = scores.find { it.kind == openKind }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
        scores.forEach { score ->
            val chosen = score == open
            Column(
                Modifier.weight(1f, fill = false).widthIn(max = 150.dp).clip(RoundedCornerShape(16.dp))
                    .background(if (chosen) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
                    .selectable(chosen, role = Role.Button) { openKind = if (chosen) null else score.kind }
                    .padding(horizontal = 8.dp, vertical = 10.dp)
                    .semantics(mergeDescendants = true) { contentDescription = "${score.kind.label}: ${score.total} out of 100, ${score.word}" },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Ring(score.total / 100f, ringColour(score.kind, score.total / 100f), 9.dp, Modifier.fillMaxWidth().aspectRatio(1f)) {
                    Text("${score.total}", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                }
                Text(score.kind.label, Modifier.padding(top = 8.dp).clearAndSetSemantics { }, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(
                    score.word, Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 1,
                )
            }
        }
    }
    if (open == null) {
        val tips = scores.mapNotNull { score -> score.tip?.let { score.kind.label to it } }
        if (tips.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            tips.forEach { (label, tip) -> Tip("$label: $tip") }
        }
    } else {
        Text(open.kind.about, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        open.parts.forEach { part ->
            val share = part.points / part.max.toFloat()
            Column(Modifier.fillMaxWidth().padding(vertical = 2.dp), Arrangement.spacedBy(6.dp)) {
                Fact(part.label, part.detail)
                Bar(share, ringColour(open.kind, share), Modifier.semantics { contentDescription = "${part.points} of ${part.max} points" })
                part.tip?.let { Tip(it) }
            }
        }
    }
}

/** Something to do about the deck. */
@Composable
private fun Tip(text: String) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.Filled.Lightbulb, contentDescription = null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
    Text(text, style = MaterialTheme.typography.bodyMedium)
}

/** A name on the left and its figure on the right. */
@Composable
internal fun Fact(label: String, value: String, modifier: Modifier = Modifier) =
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }

/** Filled from the left, up to [share] of the way. */
@Composable
internal fun Bar(share: Float, colour: Color, modifier: Modifier = Modifier) =
    Box(modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(colour.copy(alpha = 0.2f))) {
        Box(Modifier.fillMaxWidth(share.coerceIn(0f, 1f)).height(6.dp).clip(CircleShape).background(colour))
    }

/** Power is neither good nor bad, so it has the app's own colour. The words say the same as the colours. */
@Composable
private fun ringColour(kind: ScoreKind, share: Float): Color {
    if (kind == ScoreKind.POWER) return MaterialTheme.colorScheme.primary
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.4f
    return when {
        share >= 0.75f -> if (dark) Color(0xFF7BD389) else Color(0xFF2E7D32)
        share >= 0.5f -> if (dark) Color(0xFFFFC15E) else Color(0xFFB26A00)
        else -> if (dark) Color(0xFFFF8A80) else Color(0xFFC62828)
    }
}

/** Fills clockwise from the top, up to [share] of the way round. */
@Composable
internal fun Ring(share: Float, colour: Color, width: Dp, modifier: Modifier, content: @Composable () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val filled by animateFloatAsState(if (shown) share else 0f, tween(700), label = "ring")
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val line = width.toPx()
            val from = Offset(line / 2, line / 2)
            val area = Size(size.width - line, size.height - line)
            drawArc(colour.copy(alpha = 0.2f), 0f, 360f, false, from, area, style = Stroke(line))
            if (filled > 0f) drawArc(colour, -90f, 360f * filled, false, from, area, style = Stroke(line, cap = StrokeCap.Round))
        }
        Box(Modifier.clearAndSetSemantics { }) { content() }
    }
}
