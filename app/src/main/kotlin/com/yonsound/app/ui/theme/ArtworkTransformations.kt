package com.yonsound.app.ui.theme

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import coil.size.Size
import coil.transform.Transformation
import kotlin.math.abs

internal data class CropBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(1)
    val height: Int get() = (bottom - top).coerceAtLeast(1)
}

/**
 * Pure-pixel analyzer that trims baked-in dark YouTube letterbox/pillarbox bars
 * (e.g., 45px black bands on 480x360 hqdefault.jpg or 16:9 MV frames) and computes
 * an exact centered 1:1 square crop so album covers sit dead-center inside the vinyl
 * label and square thumbnails without ugly black bars.
 */
internal fun computeSmartCenterSquareCrop(
    width: Int,
    height: Int,
    pixelAt: (x: Int, y: Int) -> Int
): CropBounds {
    if (width <= 2 || height <= 2) return CropBounds(0, 0, width.coerceAtLeast(1), height.coerceAtLeast(1))

    fun luma(argb: Int): Int {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return (r * 77 + g * 150 + b * 29) ushr 8
    }

    fun isDarkBarRow(y: Int): Boolean {
        val step = (width / 24).coerceAtLeast(1)
        var minL = 255
        var maxL = 0
        var sumL = 0
        var count = 0
        var x = 0
        while (x < width) {
            val l = luma(pixelAt(x, y))
            if (l < minL) minL = l
            if (l > maxL) maxL = l
            sumL += l
            count++
            x += step
        }
        if (count == 0) return false
        val avg = sumL / count
        return avg <= 18 && (maxL - minL) <= 22 && maxL <= 30
    }

    fun isDarkBarCol(x: Int, top: Int, bottom: Int): Boolean {
        val span = (bottom - top).coerceAtLeast(1)
        val step = (span / 24).coerceAtLeast(1)
        var minL = 255
        var maxL = 0
        var sumL = 0
        var count = 0
        var y = top
        while (y < bottom) {
            val l = luma(pixelAt(x, y))
            if (l < minL) minL = l
            if (l > maxL) maxL = l
            sumL += l
            count++
            y += step
        }
        if (count == 0) return false
        val avg = sumL / count
        return avg <= 18 && (maxL - minL) <= 22 && maxL <= 30
    }

    val maxTrimY = (height * 0.24f).toInt()
    val maxTrimX = (width * 0.24f).toInt()

    var top = 0
    while (top < maxTrimY && isDarkBarRow(top)) top++

    var bottom = height
    while (bottom > height - maxTrimY && isDarkBarRow(bottom - 1)) bottom--

    // Only apply vertical letterbox trim when bars are roughly symmetric or significant,
    // guarding against accidentally trimming a genuine dark sky/floor on a square cover.
    val trimTop = top
    val trimBot = height - bottom
    val isSymmetricVerticalBars = trimTop >= 4 && trimBot >= 4 && abs(trimTop - trimBot) <= (height * 0.08f).toInt().coerceAtLeast(6)
    val isWide43Letterbox = width > height && (trimTop >= (height * 0.08f).toInt() || trimBot >= (height * 0.08f).toInt())
    if (!isSymmetricVerticalBars && !isWide43Letterbox) {
        top = 0
        bottom = height
    } else if (bottom - top < (height * 0.45f).toInt()) {
        // Safety fallback: image is mostly solid black; do not over-trim.
        top = 0
        bottom = height
    }

    var left = 0
    while (left < maxTrimX && isDarkBarCol(left, top, bottom)) left++

    var right = width
    while (right > width - maxTrimX && isDarkBarCol(right - 1, top, bottom)) right--

    val trimLeft = left
    val trimRight = width - right
    val isSymmetricSideBars = trimLeft >= 4 && trimRight >= 4 && abs(trimLeft - trimRight) <= (width * 0.08f).toInt().coerceAtLeast(6)
    if (!isSymmetricSideBars || (right - left) < (width * 0.45f).toInt()) {
        left = 0
        right = width
    }

    // Center 1:1 square crop inside the clean active artwork region
    val cleanW = (right - left).coerceAtLeast(1)
    val cleanH = (bottom - top).coerceAtLeast(1)
    val side = minOf(cleanW, cleanH)
    val sqLeft = left + (cleanW - side) / 2
    val sqTop = top + (cleanH - side) / 2
    return CropBounds(
        left = sqLeft.coerceIn(0, width - 1),
        top = sqTop.coerceIn(0, height - 1),
        right = (sqLeft + side).coerceIn(1, width),
        bottom = (sqTop + side).coerceIn(1, height)
    )
}

/**
 * Coil Transformation that removes dark YouTube letterbox/pillarbox bars and returns
 * a crisp centered 1:1 square bitmap so covers fit vinyl labels & cards seamlessly.
 */
internal object SmartCenterSquareTransformation : Transformation {
    override val cacheKey: String = "yonsound_smart_center_square_v1"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val readable = if (input.config == Bitmap.Config.HARDWARE) {
            input.copy(Bitmap.Config.ARGB_8888, false) ?: return input
        } else {
            input
        }
        return try {
            val bounds = computeSmartCenterSquareCrop(readable.width, readable.height) { x, y ->
                readable.getPixel(x, y)
            }
            if (bounds.left == 0 && bounds.top == 0 &&
                bounds.right == readable.width && bounds.bottom == readable.height
            ) {
                if (readable !== input) readable else input
            } else {
                Bitmap.createBitmap(readable, bounds.left, bounds.top, bounds.width, bounds.height)
            }
        } catch (_: Throwable) {
            input
        }
    }
}
