package com.yonsound.app.ui.theme

import androidx.compose.animation.core.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import kotlin.math.*

// Satuan = dp, titik (0,0) = tengah layar. t = milidetik.
internal class Art(val emblem: Path, val glyphs: List<Pair<Float, Path>>)
internal class Pal(val bg: Color, val mark: Color, val lower: Color)

private const val K = 259f / 928f
private const val U = 120f / 61f
private val LX = floatArrayOf(66f, 177f, 294f, 404f, 516f, 633f, 749f, 861f)
internal val Out = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
internal val Move = CubicBezierEasing(0.65f, 0f, 0.2f, 1f)
internal val In = CubicBezierEasing(0.4f, 0f, 1f, 1f)
internal fun p(t: Float, a: Float, b: Float, e: Easing) = e.transform(((t - a) / (b - a)).coerceIn(0f, 1f))
private fun mix(a: Float, b: Float, f: Float) = a + (b - a) * f

private fun DrawScope.box(c: Color, x: Float, y: Float, w: Float, h: Float) =
    drawRect(c, Offset(x, y), Size(w, h))

private fun DrawScope.emblem(
    art: Art, x: Float, y: Float, unit: Float, c1: Color, c2: Color,
    alpha: Float = 1f, split: Float = 0f, style: DrawStyle = Fill
) {
    withTransform({
        translate(x, y - split)
        scale(unit, unit, Offset.Zero)
        translate(-54f, -54f)
    }) { drawPath(art.emblem, c1, alpha, style) }
    withTransform({
        translate(x, y + split)
        scale(unit, unit, Offset.Zero)
        translate(-54f, -54f)
        rotate(180f, Offset(54f, 54f))
    }) { drawPath(art.emblem, c2, alpha, style) }
}

private fun DrawScope.letter(
    art: Art, i: Int, x: Float, y: Float, k: Float, c1: Color, c2: Color,
    alpha: Float = 1f, style: DrawStyle = Fill
) {
    val (gx, path) = art.glyphs[if (i < 2) 0 else i - 1]
    withTransform({
        translate(x - (LX[i] - gx) * k, y - 96f * k)
        scale(k, k, Offset.Zero)
    }) { if (i != 1) drawPath(path, c1, alpha, style) }
    if (i == 1) emblem(art, x, y, 1.78f * k, c1, c2, alpha)
}

private fun DrawScope.word(art: Art, k: Float, c1: Color, c2: Color, alpha: Float = 1f) {
    for (i in 0..7) letter(art, i, (LX[i] - 464f) * k, 0f, k, c1, c2, alpha)
}

// V1: logo terbelah, layar membuka seperti pintu
internal fun DrawScope.belah(t: Float, art: Art, c: Pal, hw: Float, hh: Float) {
    val g = p(t, 200f, 620f, Out)
    val x = p(t, 1100f, 1600f, Move)
    val unit = U * (1f - 0.08f * p(t, 0f, 200f, Move) * (1f - g)) * (1f - 0.45f * g)
    box(c.bg, -hw, -hh - x * (hh + 10f), 2 * hw, hh + 0.5f)
    box(c.bg, -hw, x * (hh + 10f), 2 * hw, hh)
    emblem(art, 0f, 0f, unit, c.mark, c.lower, split = 85f * g + (hh + 10f) * x)
    if (g > 0f) clipRect(-hw, -68f * g, hw, 68f * g) {
        word(art, K * (0.85f + 0.15f * g + 0.1f * x), c.mark, c.lower, (1f - 2f * x).coerceAtLeast(0f))
    }
}

// V2: dua dentuman, warna meledak, dibuka lewat lubang lingkaran
internal fun DrawScope.dentum(t: Float, art: Art, c: Pal, hw: Float, hh: Float) {
    fun kick(a: Float) = sin(PI.toFloat() * ((t - a) / 200f).coerceIn(0f, 1f))
    val full = hypot(hw, hh)
    val hole = full * p(t, 1150f, 1500f, In)
    val cut = Path().apply { addOval(Rect(Offset.Zero, hole)) }
    clipPath(cut, ClipOp.Difference) {
        box(c.bg, -hw, -hh, 2 * hw, 2 * hh)
        emblem(art, 0f, 0f, U * (1f + 0.25f * kick(80f) + 0.4f * kick(300f)), c.mark, c.lower)
        val r = full * p(t, 430f, 700f, Move)
        if (r > 0f) drawCircle(c.lower, r, Offset.Zero)
        if (t > 640f) {
            val a = p(t, 640f, 920f, Out)
            word(art, K * (2.4f - 1.4f * a), c.bg, c.mark, a)
        }
    }
    if (hole > 0f && hole < full) drawCircle(c.mark, hole, Offset.Zero, style = Stroke(6f * (1f - hole / full)))
}

// V3: tulisan digambar lalu terisi air
internal fun DrawScope.goresan(t: Float, art: Art, c: Pal, hw: Float, hh: Float) {
    box(c.bg, -hw, -hh, 2 * hw, 2 * hh)
    scale(1f + 0.3f * p(t, 1700f, 2000f, In), Offset.Zero) {
        val shrink = p(t, 0f, 350f, Move)
        if (shrink < 1f) emblem(art, 0f, 0f, U * (1f - shrink), c.mark, c.lower)
        for (i in 0..7) {
            val a = p(t, 300f + i * 80f, 800f + i * 80f, Move)
            if (a <= 0f) continue
            val len = if (i == 1) 420f else 1000f
            val pen = Stroke(
                width = if (i == 1) 2.4f else 5f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(len, len), len * (1f - a))
            )
            val x = (LX[i] - 464f) * K
            if (i == 1) emblem(art, x, 0f, 1.78f * K, c.lower, c.lower, style = pen)
            else letter(art, i, x, 0f, K, c.lower, c.lower, style = pen)
        }
        if (t > 1150f) {
            val y = 45f - 100f * p(t, 1150f, 1600f, Move)
            val water = Path().apply {
                moveTo(-180f, y)
                cubicTo(-120f, y - 16f, -60f, y + 16f, 0f, y)
                cubicTo(60f, y - 16f, 120f, y + 16f, 180f, y)
                lineTo(180f, 400f)
                lineTo(-180f, 400f)
                close()
            }
            clipPath(water) { word(art, K, c.mark, c.lower) }
        }
    }
}

// V4: huruf raksasa "yon / sound" menyatu jadi logo
internal fun DrawScope.poster(t: Float, art: Art, c: Pal, hw: Float, hh: Float) {
    translate(left = -2 * hw * p(t, 1520f, 1800f, In)) {
        box(c.bg, -hw, -hh, 2 * hw, 2 * hh)
        emblem(art, 0f, 0f, U, c.mark, c.lower)
        val wipe = p(t, 120f, 420f, Move)
        if (wipe > 0f) clipRect(-hw, -hh, -hw + 2 * hw * wipe, hh) {
            box(c.lower, -hw, -hh, 2 * hw, 2 * hh)
            val mx = p(t, 980f, 1280f, Move)
            val my = p(t, 1100f, 1400f, Move)
            for (i in 0..7) {
                val top = i < 3
                val big = if (top) 0.74f else 0.56f
                val a = if (top) p(t, 300f, 640f, Out) else p(t, 420f, 760f, Out)
                val from = (if (top) -1f else 1f) * (hw + 240f)
                val x = (LX[i] - if (top) 177f else 634f) * big + (1f - a) * from
                letter(
                    art, i, mix(x, (LX[i] - 464f) * K, mx), mix(if (top) -70f else 80f, 0f, my),
                    mix(big, K, mx), c.bg, c.mark
                )
            }
        }
    }
}
