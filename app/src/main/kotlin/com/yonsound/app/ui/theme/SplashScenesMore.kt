package com.yonsound.app.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import kotlin.math.*

private const val K = 259f / 928f
private const val U = 120f / 61f
private const val PI_F = PI.toFloat()
private val LX = floatArrayOf(66f, 177f, 294f, 404f, 516f, 633f, 749f, 861f)
private val Back = CubicBezierEasing(0.25f, 0.9f, 0.3f, 1.15f)
private fun mix(a: Float, b: Float, f: Float) = a + (b - a) * f
private fun pick(c: Boolean, a: Float, b: Float) = if (c) a else b
private fun unit01(x: Float) = x.coerceIn(0f, 1f)
private fun slot(i: Int) = if (i < 0) -150f else (LX[i] - 464f) * K
private fun frac(x: Float) = x - floor(x)
private fun cell(i: Int, pos: Float, j: Int) = (i + floor(pos).toInt() + j).mod(8)

private fun DrawScope.box(col: Color, x: Float, y: Float, w: Float, h: Float, a: Float) =
    drawRect(col, Offset(x, y), Size(w, h), alpha = a)
private fun DrawScope.pill(col: Color, x: Float, y: Float, w: Float, h: Float, a: Float) =
    drawRoundRect(col, Offset(x - w / 2, y - h / 2), Size(w, h), CornerRadius(min(w, h) / 2), alpha = a)
private fun DrawScope.dot(col: Color, x: Float, y: Float, r: Float, a: Float) =
    drawCircle(col, r, Offset(x, y), alpha = a)
private fun DrawScope.mark(art: Art, c: Pal, x: Float, y: Float, unit: Float, sy: Float, a: Float, top: Color = c.mark) =
    withTransform({
        translate(x, y)
        scale(unit, unit * sy, Offset.Zero)
        translate(-54f, -54f)
    }) {
        drawPath(art.emblem, top, a)
        rotate(180f, Offset(54f, 54f)) { drawPath(art.emblem, c.lower, a) }
    }
private fun DrawScope.glyph(art: Art, c: Pal, i: Int, x: Float, y: Float, k: Float, col: Color, sy: Float, a: Float) {
    if (i == 1) {
        mark(art, c, x, y, 1.78f * k, sy, a, col)
        return
    }
    val (gx, path) = art.glyphs[if (i == 0) 0 else i - 1]
    withTransform({
        translate(x, y)
        scale(k, k * sy, Offset.Zero)
        translate(gx - LX[i], -96f)
    }) { drawPath(path, col, a) }
}
private fun DrawScope.word(art: Art, c: Pal, x: Float, y: Float, k: Float, col: Color, sy: Float, a: Float) {
    for (i in 0..7) glyph(art, c, i, x + (LX[i] - 464f) * k, y, k, col, sy, a)
}

internal fun DrawScope.karaoke(t: Float, art: Art, c: Pal, hw: Float, hh: Float) {
    box(c.bg, -hw, -hh + p(t, 1680f, 1900f, In) * 2f * hh, 2f * hw, 2f * hh, 1f)
    val shrink = p(t, 0f, 300f, Move)
    if (t < 300f) {
        mark(art, c, mix(0f, -150f, shrink), mix(0f, -34f, shrink) - 50f * sin(PI_F * shrink), mix(U, 0.23f, shrink), 1f, 1f)
    }
    for (i in 0..7) {
        val hit = 410f + i * 110f
        val drop = p(t, 1600f + i * 18f, 1780f + i * 16f, In) * (hh + 80f)
        val sing = p(t, hit, hit + 120f, Out)
        val squash = 1f - 0.32f * sin(PI_F * unit01((t - hit) / 180f))
        val ghost = 0.2f * p(t, 150f + i * 20f, 330f + i * 20f, Out)
        glyph(art, c, i, slot(i), (1f - squash) * 22f + drop, K, c.mark, squash, ghost + 0.8f * sing)
    }
    for (i in 0..7) {
        val start = 300f + i * 110f
        if (t >= start && t < start + 110f) {
            val f = (t - start) / 110f
            dot(c.lower, mix(slot(i - 1), slot(i), f), -34f - 30f * sin(PI_F * f), 7f, 1f)
        }
    }
    if (t >= 1180f) {
        val f = p(t, 1180f, 1420f, Move)
        val fall = p(t, 1650f, 1880f, In) * (hh + 80f)
        dot(c.lower, mix(slot(7), 138f, f), mix(-34f, 11f, f) - 46f * sin(PI_F * f) + fall, mix(7f, 5f, f), 1f)
    }
}

internal fun DrawScope.gema(t: Float, art: Art, c: Pal, hw: Float, hh: Float) {
    val z = p(t, 1450f, 1700f, In)
    box(c.bg, -hw, -hh, 2f * hw, 2f * hh, 1f - z)
    val fold = p(t, 0f, 260f, Move)
    if (fold < 1f) {
        mark(art, c, 0f, 0f, U * (1f + 0.5f * fold), 1f - fold, 1f)
    }
    val rise = p(t, 240f, 520f, Out)
    val spread = p(t, 420f, 800f, Out) - p(t, 1000f, 1300f, Move)
    if (spread > 0f) {
        for (n in 1..6) {
            val dx = 18f * spread * sin(t / 90f - n * 0.8f)
            val soft = spread * (1f - n / 7f)
            word(art, c, dx, -46f * n * spread, K, c.lower, 1f, soft)
            word(art, c, -dx, 46f * n * spread, K, c.lower, 1f, soft)
        }
    }
    if (t > 240f) {
        val beat = 0.07f * sin(PI_F * unit01((t - 1240f) / 180f))
        word(art, c, 0f, 0f, K * (1f + beat + 5f * z), c.mark, rise, 1f - z)
    }
}

internal fun DrawScope.reel(t: Float, art: Art, c: Pal, hw: Float, hh: Float) {
    val cw = 2f * hw / 8f
    for (i in 0..7) {
        val away = p(t, 1420f + i * 25f, 1640f + i * 22f, In)
        box(c.bg, -hw + i * cw, -hh + away * pick(i % 2 == 0, -1f, 1f) * (2f * hh + 4f), cw + 0.6f, 2f * hh, 1f)
    }
    val up = p(t, 40f, 320f, In)
    if (up < 1f) {
        mark(art, c, 0f, -up * (hh + 90f), U, 1f + 0.25f * up, 1f)
    }
    val gone = p(t, 1320f, 1450f, In)
    if (t > 100f && gone < 1f) {
        clipRect(-hw, -34f, hw, 34f) {
            for (i in 0..7) {
                val pos = (5f + i) * (1f - p(t, 100f, 720f + i * 80f, Back))
                for (j in -1..1) {
                    glyph(art, c, cell(i, pos, j), slot(i), (j - frac(pos)) * 66f, K, c.mark, 1f - gone, p(t, 100f, 250f, Out))
                }
            }
        }
        pill(c.lower, 0f, 44f, 262f * p(t, 1100f, 1320f, Move) * (1f - gone), 3f, 1f)
    }
}
