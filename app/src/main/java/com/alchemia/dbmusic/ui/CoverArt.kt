package com.alchemia.dbmusic.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import com.alchemia.dbmusic.core.CoverArt
import kotlin.random.Random

/** A cover of coloured shapes for a song that has none. Same song, same cover. */
@Composable
fun GenCover(seed: String, modifier: Modifier = Modifier.fillMaxSize()) {
    val colors = remember(seed) { CoverArt.colors(seed) }
    val style = remember(seed) { CoverArt.random(seed + "#style").nextInt(6) }
    Canvas(modifier) {
        val r = CoverArt.random(seed + "#shapes")
        clipRect {
            drawRect(Brush.linearGradient(listOf(colors[0], colors[0].darker(0.25f)), Offset.Zero, Offset(size.width, size.height)))
            when (style) {
                0 -> bauhaus(r, colors)
                1 -> stripes(r, colors)
                2 -> rings(r, colors)
                3 -> grid(r, colors)
                4 -> waves(r, colors)
                else -> quarters(r, colors)
            }
        }
    }
}

private fun Color.darker(k: Float) = Color(red * (1 - k), green * (1 - k), blue * (1 - k), 1f)
private fun Random.pick(c: List<Color>) = c[1 + nextInt(c.size - 1)]

private fun DrawScope.bauhaus(r: Random, c: List<Color>) {
    val w = size.width; val h = size.height
    drawCircle(c[1], w * (0.28f + r.nextFloat() * 0.12f), Offset(w * (0.25f + r.nextFloat() * 0.5f), h * (0.25f + r.nextFloat() * 0.5f)))
    val tri = Path().apply {
        val x = w * r.nextFloat(); val y = h * (0.5f + r.nextFloat() * 0.5f)
        moveTo(x, y - h * 0.45f); lineTo(x + w * 0.4f, y); lineTo(x - w * 0.4f, y); close()
    }
    drawPath(tri, c[2].copy(alpha = 0.92f))
    rotate(r.nextFloat() * 90f) {
        val s = w * (0.22f + r.nextFloat() * 0.15f)
        drawRect(c[3], Offset(w * r.nextFloat() * 0.7f, h * r.nextFloat() * 0.7f), Size(s, s))
    }
    drawArc(c[1].copy(alpha = 0.85f), 180f * r.nextInt(2), 180f, true, Offset(w * 0.55f, -h * 0.15f), Size(w * 0.6f, w * 0.6f))
}

private fun DrawScope.stripes(r: Random, c: List<Color>) {
    val w = size.width; val n = 4 + r.nextInt(5)
    rotate(listOf(0f, 45f, -45f, 90f)[r.nextInt(4)]) {
        val step = w * 1.6f / n
        for (i in 0 until n) if (i % 2 == 0 || r.nextBoolean()) drawRect(r.pick(c), Offset(-w * 0.3f + i * step, -w * 0.3f), Size(step * (0.4f + r.nextFloat() * 0.5f), w * 1.6f))
    }
    drawCircle(c[1], w * (0.18f + r.nextFloat() * 0.12f), Offset(w * (0.3f + r.nextFloat() * 0.4f), size.height * (0.3f + r.nextFloat() * 0.4f)))
}

private fun DrawScope.rings(r: Random, c: List<Color>) {
    val w = size.width
    val center = Offset(w * (0.2f + r.nextFloat() * 0.6f), size.height * (0.2f + r.nextFloat() * 0.6f))
    val n = 4 + r.nextInt(4)
    for (i in n downTo 1) drawCircle(c[1 + (i % (c.size - 1))], w * 0.12f * i, center)
    drawCircle(r.pick(c), w * (0.08f + r.nextFloat() * 0.08f), Offset(w * r.nextFloat(), size.height * r.nextFloat()))
}

private fun DrawScope.grid(r: Random, c: List<Color>) {
    val n = 3 + r.nextInt(2)
    val cell = size.width / n
    for (i in 0 until n) for (j in 0 until n) {
        val o = Offset(i * cell, j * cell)
        val col = r.pick(c)
        when (r.nextInt(5)) {
            0 -> drawCircle(col, cell * 0.38f, o + Offset(cell / 2, cell / 2))
            1 -> drawRect(col, o + Offset(cell * 0.12f, cell * 0.12f), Size(cell * 0.76f, cell * 0.76f))
            2 -> drawArc(col, 90f * r.nextInt(4), 180f, true, o, Size(cell, cell))
            3 -> drawPath(Path().apply { moveTo(o.x, o.y + cell); lineTo(o.x + cell / 2, o.y); lineTo(o.x + cell, o.y + cell); close() }, col)
            else -> drawCircle(col, cell * 0.36f, o + Offset(cell / 2, cell / 2), style = Stroke(cell * 0.12f))
        }
    }
}

private fun DrawScope.waves(r: Random, c: List<Color>) {
    val w = size.width; val h = size.height
    val n = 3 + r.nextInt(3)
    for (i in 0 until n) {
        val y = h * (i + 1) / (n + 1)
        val amp = h * (0.06f + r.nextFloat() * 0.1f)
        val p = Path().apply {
            moveTo(0f, y)
            cubicTo(w * 0.3f, y - amp * 2, w * 0.6f, y + amp * 2, w, y - amp)
            lineTo(w, h); lineTo(0f, h); close()
        }
        drawPath(p, c[1 + (i % (c.size - 1))].copy(alpha = 0.9f))
    }
    drawCircle(r.pick(c), w * (0.1f + r.nextFloat() * 0.08f), Offset(w * (0.15f + r.nextFloat() * 0.7f), h * 0.2f))
}

private fun DrawScope.quarters(r: Random, c: List<Color>) {
    val n = 2 + r.nextInt(2)
    val cell = size.width / n
    for (i in 0 until n) for (j in 0 until n) {
        val corner = r.nextInt(4)
        val ox = i * cell + if (corner == 1 || corner == 2) 0f else -cell
        val oy = j * cell + if (corner >= 2) 0f else -cell
        drawRect(r.pick(c).copy(alpha = 0.35f), Offset(i * cell, j * cell), Size(cell, cell))
        clipRect(i * cell, j * cell, (i + 1) * cell, (j + 1) * cell) {
            drawCircle(r.pick(c), cell, Offset(ox + cell, oy + cell))
        }
    }
}
