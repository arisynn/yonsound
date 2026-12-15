package com.yonsound.app.ui.theme

import com.yonsound.app.R
import android.content.Context
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import kotlin.math.roundToInt

// Matches the viewport of ic_yonsound_wordmark.
internal const val YonsoundWordmarkAspectRatio = 928f / 208f

@Composable
internal fun YonsoundWordmark(
    modifier: Modifier = Modifier,
    width: Dp = 136.dp,
    tintColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Image(
        painter = painterResource(R.drawable.ic_yonsound_wordmark),
        contentDescription = "YonSound",
        modifier = modifier.width(width).aspectRatio(YonsoundWordmarkAspectRatio),
        colorFilter = ColorFilter.tint(tintColor)
    )
}

internal fun drawYonsoundWordmark(
    canvas: Canvas,
    context: Context,
    left: Float,
    top: Float,
    width: Float,
    tint: Color
) {
    val wordmark = ContextCompat.getDrawable(context, R.drawable.ic_yonsound_wordmark)?.mutate() ?: return
    DrawableCompat.setTint(wordmark, tint.toArgb())
    wordmark.setBounds(
        left.roundToInt(),
        top.roundToInt(),
        (left + width).roundToInt(),
        (top + width / YonsoundWordmarkAspectRatio).roundToInt()
    )
    wordmark.draw(canvas)
}
