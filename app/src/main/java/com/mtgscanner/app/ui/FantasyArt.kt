package com.mtgscanner.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.mtgscanner.app.LookStyle
import com.mtgscanner.app.R
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// Everything is drawn from a fixed start, so it's the same each time.

private val Moonlight = Color(0xFFEAF4F2)
private val Brass = Color(0xFFE8C477)
private val Starlight = Color(0xFFFFE7AB)

@Composable
private fun stone(): Brush {
    val image = ImageBitmap.imageResource(R.drawable.stone)
    return ShaderBrush(ImageShader(image, TileMode.Repeated, TileMode.Repeated))
}

/** The last page background drawn. Every page has the same, so it's only drawn again when the screen turns or the look changes. */
private var lastBackdrop: Pair<Any, ImageBitmap>? = null

/** What's behind every page. */
@Composable
internal fun Modifier.backdrop(): Modifier {
    val look = LocalFantasy.current ?: return background(MaterialTheme.colorScheme.background)
    val stone = if (look.style == LookStyle.IRON) stone() else null
    return clipToBounds().drawWithCache {
        val wide = size.width.roundToInt()
        val high = size.height.roundToInt()
        // Pages open and close with sizes of nothing.
        if (wide < 1 || high < 1) return@drawWithCache onDrawBehind {}
        val key = listOf(look.style, wide, high)
        val image = lastBackdrop?.takeIf { it.first == key }?.second ?: run {
            // Nothing in it is sharp, so half the detail does.
            val small = Size((wide / 2f).coerceAtLeast(1f), (high / 2f).coerceAtLeast(1f))
            ImageBitmap(small.width.roundToInt().coerceAtLeast(1), small.height.roundToInt().coerceAtLeast(1)).also { bitmap ->
                CanvasDrawScope().draw(Density(density / 2, fontScale), LayoutDirection.Ltr, Canvas(bitmap), small) {
                    when (look.style) {
                        LookStyle.IRON -> { drawRect(Brush.verticalGradient(listOf(Color(0xFF312D36), Color(0xFF1C1A20)))); drawRect(stone!!) }
                        LookStyle.STARS -> nightSky()
                        else -> forest()
                    }
                }
                lastBackdrop = key to bitmap
            }
        }
        onDrawBehind { drawImage(image, dstOffset = IntOffset.Zero, dstSize = IntSize(wide, high)) }
    }
}

private fun DrawScope.forest() {
    drawRect(Brush.verticalGradient(0f to Color(0xFF14404C), 0.34f to Color(0xFF0B222B), 1f to Color(0xFF081A21)))
    val random = Random(3)
    // Dim, as titles and buttons can be in front of it.
    moon(Offset(size.width * 0.53f, 58.dp.toPx()), 24.dp.toPx(), 0.3f)
    pines(random, 250.dp.toPx(), 84.dp.toPx(), Color(0xFF17404A))
    pines(random, 278.dp.toPx(), 70.dp.toPx(), Color(0xFF0F2F39))
    // Mist, down to the plain colour that lists are on.
    drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to Color(0xFF0A1F27), startY = 160.dp.toPx(), endY = 300.dp.toPx()), Offset(0f, 0f))
}

private fun DrawScope.nightSky() {
    drawRect(Color(0xFF0D1230))
    drawRect(Brush.radialGradient(listOf(Color(0xFF37336F), Color(0xFF161C48), Color(0xFF0D1230)), Offset(size.width * 0.7f, size.height * 0.04f), size.maxDimension * 0.8f))
    stars(Random(5), (size.width * size.height / (44.dp.toPx() * 44.dp.toPx())).toInt(), 0.75f)
    orbit(Offset(size.width, 30.dp.toPx()), listOf(120f, 95f, 60f).map { it.dp.toPx() }, 0.3f)
    orbit(Offset(size.width / 2, size.height + 40.dp.toPx()), listOf(330f, 290f, 240f, 180f).map { it.dp.toPx() }, 0.25f)
}

private fun DrawScope.moon(at: Offset, radius: Float, alpha: Float = 1f) {
    drawCircle(Brush.radialGradient(listOf(Moonlight.copy(alpha = 0.5f * alpha), Color.Transparent), at, radius * 2.6f), radius * 2.6f, at)
    drawCircle(Moonlight, radius, at, alpha)
    listOf(Triple(-0.3f, -0.15f, 0.22f), Triple(0.32f, 0.35f, 0.15f), Triple(0.2f, -0.45f, 0.1f)).forEach { (x, y, r) ->
        drawCircle(Color(0xFFC5D8D8), radius * r, at + Offset(radius * x, radius * y), alpha)
    }
}

/** A row of trees standing on [ground], up to about 1.4 times [tall]. */
private fun DrawScope.pines(random: Random, ground: Float, tall: Float, color: Color) {
    val path = Path()
    var x = -10f
    while (x < size.width + tall) {
        val height = tall * (0.7f + random.nextFloat() * 0.7f)
        val base = ground + tall * 0.25f * random.nextFloat()
        val half = height * 0.26f
        val top = base - height
        path.moveTo(x, top)
        for (k in 1..4) {
            path.lineTo(x + half * k / 4, top + height * k / 4.4f)
            path.lineTo(x + half * k / 4 * 0.55f, top + height * k / 4.4f - height * 0.015f)
        }
        path.lineTo(x + half * 0.1f, size.height)
        path.lineTo(x - half * 0.1f, size.height)
        for (k in 4 downTo 1) {
            path.lineTo(x - half * k / 4 * 0.55f, top + height * k / 4.4f - height * 0.015f)
            path.lineTo(x - half * k / 4, top + height * k / 4.4f)
        }
        path.close()
        x += tall * (0.32f + random.nextFloat() * 0.3f)
    }
    drawPath(path, color)
    drawRect(color, Offset(0f, ground - tall * 0.12f))
}

private fun DrawScope.stars(random: Random, count: Int, alpha: Float = 1f) = repeat(count) {
    drawCircle(
        Color(0xFFFFF3D0), (0.4f + random.nextFloat() * 1.1f).dp.toPx(), Offset(random.nextFloat() * size.width, random.nextFloat() * size.height),
        (0.25f + random.nextFloat() * 0.7f) * alpha,
    )
}

/** Rings round [at], the first with a scale on it. */
private fun DrawScope.orbit(at: Offset, radii: List<Float>, alpha: Float) {
    val line = 1.dp.toPx()
    radii.forEachIndexed { i, r ->
        drawCircle(Brass, r, at, alpha, Stroke(line, pathEffect = if (i % 2 == 1) PathEffect.dashPathEffect(floatArrayOf(2 * line, 5 * line)) else null))
    }
    repeat(36) { n ->
        val turn = Math.PI.toFloat() * n / 18
        val way = Offset(sin(turn), -cos(turn))
        drawLine(Brass, at + way * radii[0], at + way * (radii[0] - (if (n % 3 == 0) 8 else 4).dp.toPx()), line, alpha = alpha)
    }
}

private fun DrawScope.spark(at: Offset, reach: Float) = drawPath(
    Path().apply {
        moveTo(at.x, at.y - reach)
        quadraticTo(at.x, at.y, at.x + reach, at.y)
        quadraticTo(at.x, at.y, at.x, at.y + reach)
        quadraticTo(at.x, at.y, at.x - reach, at.y)
        quadraticTo(at.x, at.y, at.x, at.y - reach)
    },
    Starlight,
)

private val Constellations = listOf(
    listOf(196 to 86, 214 to 48, 238 to 62, 250 to 28), listOf(186 to 30, 214 to 52, 204 to 84, 244 to 92), listOf(180 to 78, 206 to 58, 222 to 24, 248 to 46),
)
private val Gems = listOf(0xFFD8362F, 0xFF1FA862, 0xFF2F74E0, 0xFF9A45D8, 0xFFE59A22, 0xFF19A9B8).map { Color(it) }
private val Dusk = listOf(0xFF2F6A72 to 0xFF16414B, 0xFF4A4F86 to 0xFF242C57, 0xFF7A5C7C to 0xFF3A2F55, 0xFF7C6A55 to 0xFF3A3A48, 0xFF3F7A5C to 0xFF173F3C)
private val Heavens = listOf(0xFF1C2560 to 0xFF3F3480, 0xFF123A5E to 0xFF1F5A80, 0xFF3A1F52 to 0xFF7A3A62, 0xFF1B4A4A to 0xFF2A6B70, 0xFF4A2A2A to 0xFF80503A)
private val Planets = listOf(0xFFF6E3B4, 0xFF9FC4F2, 0xFFE59A7A, 0xFF9FE0C4, 0xFFF0B0C0).map { Color(it) }

/** The picture on a tile that has none of its own. [variant] tells them apart, [small] leaves more room for text. */
@Composable
internal fun Modifier.tileArt(variant: Int, small: Boolean = false): Modifier {
    val look = LocalFantasy.current ?: return this
    val stone = if (look.style == LookStyle.IRON) stone() else null
    return clipToBounds().drawWithCache {
        val wolf = if (look.style == LookStyle.MOON) FantasyIcons.HowlingWolf.root.first().let { (it as VectorPath).pathData.toPath() } else null
        onDrawBehind {
            when (look.style) {
                LookStyle.IRON -> {
                    drawRect(Brush.verticalGradient(listOf(Color(0xFF4F4A56), Color(0xFF2B2830))))
                    drawRect(stone!!)
                    if (small) gem(Offset(size.width - 36.dp.toPx(), 36.dp.toPx()), 12.dp.toPx(), Gems[variant.mod(Gems.size)])
                    else gem(Offset(size.width - 57.dp.toPx(), size.height / 2), 23.dp.toPx(), Gems[variant.mod(Gems.size)])
                }
                LookStyle.STARS -> {
                    val random = Random(variant + 11)
                    val sky = Heavens[variant.mod(Heavens.size)]
                    drawRect(Brush.linearGradient(listOf(Color(sky.first), Color(sky.second))))
                    stars(random, (size.width / 5.dp.toPx()).toInt())
                    val part = if (small) 0.5f else 1f
                    val at = if (small) Offset(size.width - 34.dp.toPx(), 34.dp.toPx()) else Offset(size.width - 68.dp.toPx(), size.height / 2)
                    orbit(at, listOf(50f, 40f, 28f).map { it.dp.toPx() * part }, 0.8f)
                    drawCircle(Planets[variant.mod(Planets.size)], 20.dp.toPx() * part, at)
                    val turn = variant * 2.1f
                    drawCircle(Color.Black, 19.dp.toPx() * part, at + Offset(cos(turn), sin(turn)) * (10.dp.toPx() * part), 0.5f)
                    drawCircle(Brass, 5.dp.toPx() * part, at - Offset(cos(turn), sin(turn)) * (40.dp.toPx() * part))
                    val points = Constellations[variant.mod(3)].map { (x, y) -> Offset(size.width - (380 - x).dp.toPx(), size.height / 2 + (y - 59).dp.toPx()) }
                    if (!small && size.width > 300.dp.toPx()) {
                        points.zipWithNext { a, b -> drawLine(Brass, a, b, 1.dp.toPx(), alpha = 0.75f) }
                        points.forEachIndexed { i, p -> spark(p, (if (i % 2 == 0) 8 else 5).dp.toPx()) }
                    }
                }
                else -> {
                    val random = Random(variant + 3)
                    val sky = Dusk[variant.mod(Dusk.size)]
                    drawRect(Brush.verticalGradient(listOf(Color(sky.first), Color(sky.second))))
                    val at = Offset(size.width - (if (small) 40 + 12 * variant.mod(3) else 58 + 22 * variant.mod(3)).dp.toPx(), if (small) 33.dp.toPx() else size.height * 0.36f)
                    if (variant.mod(2) == 0) {
                        // The wolf is the part of the moon that's left out.
                        val radius = (if (small) 19 else 29).dp.toPx()
                        drawCircle(Brush.radialGradient(listOf(Moonlight.copy(alpha = 0.5f), Color.Transparent), at, radius * 2.2f), radius * 2.2f, at)
                        drawCircle(Color(0xFF0B252E), radius * 0.97f, at)
                        translate(at.x - radius * 1.1f, at.y - radius * 1.1f) { scale(radius * 2.2f / 512, Offset.Zero) { drawPath(wolf!!, Moonlight) } }
                    } else moon(at, 17.dp.toPx())
                    pines(random, size.height * 0.95f, (46 + 14 * variant.mod(3)).dp.toPx(), Color(0xFF1D4C55))
                    pines(random, size.height * 1.02f, 46.dp.toPx(), Color(0xFF123640))
                    pines(random, size.height * 1.12f, 40.dp.toPx(), Color(0xFF0A222B))
                }
            }
        }
    }
}

private fun DrawScope.gem(at: Offset, half: Float, color: Color) {
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.75f), Color.Transparent), at, half * 2.6f), half * 2.6f, at)
    rotate(45f, at) {
        fun square(reach: Float, fill: Color, round: Float) =
            drawRoundRect(fill, at - Offset(reach, reach), Size(reach * 2, reach * 2), CornerRadius(round))
        square(half + 5.dp.toPx(), Color(0xFF3C2D10), 10.dp.toPx())
        square(half + 3.dp.toPx(), Color(0xFFD9B25F), 9.dp.toPx())
        square(half, color, 6.dp.toPx())
        val cut = half * 0.62f
        fun facet(fill: Color, p: List<Offset>) = drawPath(Path().apply { p.forEachIndexed { i, o -> (at + o).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }; close() }, fill)
        val edge = half * 0.96f
        facet(Color.White.copy(alpha = 0.42f), listOf(Offset(-edge, -edge), Offset(edge, -edge), Offset(cut, -cut), Offset(-cut, -cut)))
        facet(Color.White.copy(alpha = 0.25f), listOf(Offset(-edge, -edge), Offset(-cut, -cut), Offset(-cut, cut), Offset(-edge, edge)))
        facet(Color.Black.copy(alpha = 0.28f), listOf(Offset(edge, -edge), Offset(edge, edge), Offset(cut, cut), Offset(cut, -cut)))
        facet(Color.Black.copy(alpha = 0.42f), listOf(Offset(-edge, edge), Offset(edge, edge), Offset(cut, cut), Offset(-cut, cut)))
    }
}

/** The edge of a tile, over its picture. */
@Composable
internal fun TileFrame(modifier: Modifier) {
    val look = LocalFantasy.current ?: return
    if (look.style != LookStyle.IRON) return Spacer(modifier.border(1.dp, look.frame, MaterialTheme.shapes.large))
    Spacer(modifier.drawBehind {
        val inset = 9.dp.toPx()
        val line = 1.5.dp.toPx()
        drawRoundRect(look.frame, Offset(inset, inset), Size(size.width - 2 * inset, size.height - 2 * inset), CornerRadius(5.dp.toPx()), Stroke(line))
        listOf(inset, size.width - inset).forEach { x ->
            listOf(inset, size.height - inset).forEach { y ->
                drawCircle(Color.Black, 5.dp.toPx(), Offset(x, y + 1.dp.toPx()), 0.6f)
                drawCircle(Brush.radialGradient(listOf(Color(0xFFFFE9AE), Color(0xFF8A6420)), Offset(x - line, y - line), 5.dp.toPx()), 4.5.dp.toPx(), Offset(x, y))
            }
        }
    })
}

private val CornerLines by lazy { PathParser().parsePathString("M2 32V9C2 5 5 2 9 2H32M7 26V13C7 9 9 7 13 7H26").toPath() }
private val CornerLeaf by lazy { PathParser().parsePathString("M7 7c6 0 9 3 9 9-6 0-9-3-9-9z").toPath() }

/** Round the panel with a page's headline: a thin line, with an ornament in each corner on stone and among the stars. */
@Composable
internal fun Modifier.panelFrame(): Modifier {
    val look = LocalFantasy.current ?: return this
    val edge = border(1.dp, look.frame, MaterialTheme.shapes.medium)
    if (look.style == LookStyle.MOON) return edge
    return edge.drawBehind {
        val each = 20.dp.toPx() / 34
        val inset = 4.dp.toPx()
        listOf(1f to 1f, -1f to 1f, 1f to -1f, -1f to -1f).forEach { (x, y) ->
            translate(if (x > 0) inset else size.width - inset, if (y > 0) inset else size.height - inset) {
                scale(each * x, each * y, Offset.Zero) {
                    drawPath(CornerLines, look.frame, style = Stroke(1.8f, cap = StrokeCap.Round))
                    drawPath(CornerLeaf, look.frame)
                }
            }
        }
    }
}

/** A card's row in a list: a slab, lightly framed. In the classic look it has no edge. */
@Composable
internal fun Modifier.slab(): Modifier {
    val look = LocalFantasy.current ?: return this
    val shape = MaterialTheme.shapes.medium
    return background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.6f), shape)
        .border(1.dp, look.frame.copy(alpha = look.frame.alpha * 0.35f), shape)
}

private val Runes = listOf("M-3 0v11M-3 0l6 4-6 3", "M0 0v11M-4 3l8 5", "M-4 11V2l8 9V0", "M0 0v11M0 0l-4 5M0 0l4 5", "M-4 0l8 11M4 0l-8 11")

/** A player's panel, in their colour. [out] is for those who have lost, [plain] for a page of rows, which leaves out what goes round the life total. */
@Composable
internal fun Modifier.seatPanel(color: Color, out: Boolean, plain: Boolean = false): Modifier {
    val look = LocalFantasy.current ?: return background(color)
    val stone = if (look.style == LookStyle.IRON) stone() else null
    return clipToBounds().drawWithCache {
        val at = Offset(size.width / 2, size.height / 2)
        val radius = minOf(size.height * 0.36f, size.width * 0.3f)
        val runes = if (stone != null) Runes.map { PathParser().parsePathString(it).toPath() } else emptyList()
        val strength = if (out) 0.4f else 1f
        onDrawBehind {
            drawRect(color)
            // Only ever darker than the plain colour, so what's written on it can be read.
            drawRect(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.42f)), at, size.maxDimension * 0.6f))
            when (look.style) {
                LookStyle.IRON -> {
                    drawRect(stone!!, alpha = 0.85f)
                    if (plain) return@onDrawBehind
                    val gold = Color(0xFFE2BD6D)
                    drawCircle(gold, radius, at, 0.4f * strength, Stroke(1.5.dp.toPx()))
                    drawCircle(gold, radius * 0.78f, at, 0.28f * strength, Stroke(1.dp.toPx()))
                    val each = radius * 0.135f / 11
                    repeat(24) { n ->
                        rotate(n * 15f, at) {
                            translate(at.x, at.y - radius * 0.955f) { scale(each, Offset.Zero) { drawPath(runes[n % 5], gold, 0.4f * strength, Stroke(1.6f)) } }
                        }
                    }
                }
                LookStyle.STARS -> {
                    stars(Random(size.width.toInt()), (size.width * size.height / (30.dp.toPx() * 30.dp.toPx())).toInt(), 0.7f)
                    if (plain) return@onDrawBehind
                    orbit(at, listOf(radius, radius * 0.86f, radius * 0.72f), 0.55f * strength)
                    if (!out) {
                        // Clear of the life total, the name and the buttons.
                        drawCircle(Starlight, 5.dp.toPx(), at + Offset(-1f, 0f) * radius)
                        drawCircle(Color.White, 3.5.dp.toPx(), at + Offset(0.77f, -0.64f) * radius)
                    }
                }
                else -> if (!plain) {
                    // A pool with the moon in it.
                    drawCircle(Brush.radialGradient(0f to Color.White.copy(alpha = 0.16f * strength), 0.7f to Color.White.copy(alpha = 0.03f), 1f to Color.Transparent, center = at, radius = radius), radius, at)
                    drawCircle(Color.White, radius, at, 0.32f * strength, Stroke(1.dp.toPx()))
                    drawCircle(Color.White, radius * 1.08f, at, 0.07f * strength, Stroke(radius * 0.12f))
                }
            }
        }
    }.border(1.5.dp, look.frame, MaterialTheme.shapes.medium)
}

/** The edge of a row on a player's page. */
@Composable
internal fun Modifier.rowEdge(): Modifier {
    val look = LocalFantasy.current ?: return this
    return border(1.dp, look.frame.copy(alpha = look.frame.alpha * 0.6f), RoundedCornerShape(12.dp))
}

/** Damage from another player's commander, in a colour close to theirs. */
@Composable
internal fun damageShade(color: Color) = if (LocalFantasy.current == null) lerp(color, Color.White, 0.25f) else color

/** Rounds and edges what's on a player's panel. In the classic look those are only shaded. */
@Composable
internal fun Modifier.studded(round: Int): Modifier {
    val look = LocalFantasy.current ?: return this
    return background(Color.Black.copy(alpha = 0.38f)).border(1.dp, look.frame, RoundedCornerShape(round))
}
