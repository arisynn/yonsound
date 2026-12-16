package com.yonsound.desktop.studio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yonsound.engine.api.TrackItem

internal data class PaneAction(
    val title: String,
    val destructive: Boolean = false,
    val enabled: Boolean = true,
    val invoke: () -> Unit
)

@Composable
internal fun PaneMenu(label: String, actions: List<PaneAction>) {
    if (actions.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.size(36.dp).semantics { contentDescription = label }) {
            Canvas(Modifier.size(20.dp)) {
                for (n in -1..1) drawCircle(ink, size.width * .085f, center + Offset(size.width * .28f * n, 0f))
            }
        }
        DropdownMenu(expanded, { expanded = false }) {
            actions.forEach { item ->
                DropdownMenuItem(
                    text = {
                        Text(item.title, color = if (item.destructive && item.enabled) MaterialTheme.colorScheme.error
                            else LocalContentColor.current)
                    },
                    enabled = item.enabled,
                    onClick = { expanded = false; item.invoke() }
                )
            }
        }
    }
}

/** The active marker reflects queue selection, not a simulated audio level. */
@Composable
internal fun PaneRow(
    title: String,
    subtitle: String,
    url: String?,
    modifier: Modifier = Modifier,
    trailing: String = "",
    ordinal: Int? = null,
    active: Boolean = false,
    portrait: Boolean = false,
    actions: List<PaneAction> = emptyList(),
    actionLabel: String = "Putar",
    onSelect: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val shape = RoundedCornerShape(13.dp)
    val tint = when {
        active -> colors.primaryContainer
        hovered || focused -> colors.surfaceVariant
        else -> Color.Transparent
    }
    val main = if (active) colors.onPrimaryContainer else colors.onSurface
    Row(
        modifier.fillMaxWidth().clip(shape).background(tint)
            .then(if (focused) Modifier.border(2.dp, colors.primary, shape) else Modifier)
            .semantics { if (active) { selected = true; stateDescription = "Lagu aktif" } }
            .then(if (onSelect == null) Modifier else Modifier.clickable(
                interactionSource = interactions, indication = null, role = Role.Button,
                onClickLabel = actionLabel, onClick = onSelect
            ))
            .padding(start = 8.dp, top = 7.dp, end = 4.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (ordinal != null) {
            Box(Modifier.width(25.dp), contentAlignment = Alignment.Center) {
                if (active) {
                    Canvas(Modifier.size(16.dp)) {
                        val arrow = Path().apply {
                            moveTo(size.width * .2f, size.height * .07f)
                            lineTo(size.width * .93f, center.y)
                            lineTo(size.width * .2f, size.height * .93f)
                            close()
                        }
                        drawPath(arrow, main)
                    }
                } else Text(ordinal.toString(), fontSize = 11.sp, maxLines = 1, color = colors.onSurfaceVariant)
            }
        }
        StudioCover(url, Modifier.size(if (ordinal == null) 46.dp else 38.dp)
            .clip(if (portrait) CircleShape else RoundedCornerShape(9.dp)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title.ifBlank { "Tanpa judul" }, color = main, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            if (subtitle.isNotBlank()) Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp,
                color = if (active) main.copy(alpha = .82f) else colors.onSurfaceVariant)
        }
        if (trailing.isNotBlank()) Text(trailing, maxLines = 1, fontSize = 12.sp, color = colors.onSurfaceVariant)
        PaneMenu("Opsi untuk $title", actions)
    }
}

/** Supply the absolute index to rows. IDs alone are not unique in queues or imported playlists. */
@Composable
internal fun PaneList(
    size: Int,
    key: (Int) -> String,
    state: LazyListState = rememberLazyListState(),
    row: @Composable (Int) -> Unit
) {
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().padding(end = 10.dp), state = state,
            verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(vertical = 3.dp)) {
            items(count = size, key = key) { row(it) }
        }
        VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
internal fun PaneMessage(title: String, body: String = "", loading: Boolean = false,
                         actionLabel: String = "", onAction: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 380.dp).verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (loading) {
                CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp)
            } else {
                // A small sleeve & record, drawn with the current Blue Mist palette in either mode.
                Canvas(Modifier.size(width = 100.dp, height = 76.dp)) {
                    val r = size.height * .42f
                    val centerDisc = center + Offset(r * .39f, 0f)
                    drawCircle(colors.onSurface, r, centerDisc)
                    for (i in 4..8) drawCircle(colors.surface.copy(alpha = .22f), i * r / 9f,
                        centerDisc, style = Stroke(1.dp.toPx()))
                    drawCircle(colors.primary, r * .39f, centerDisc)
                    drawCircle(colors.surface, r * .07f, centerDisc)
                    val sleeve = center - Offset(r * .50f, 0f)
                    rotate(-10f, sleeve) {
                        drawRect(colors.primaryContainer, sleeve - Offset(r, r), androidx.compose.ui.geometry.Size(2*r, 2*r))
                        for (i in -2..2) {
                            val h = when (i) { -2, 2 -> .13f; 0 -> .44f; else -> .28f } * r
                            val p = sleeve + Offset(i * r * .24f, 0f)
                            drawLine(colors.onPrimaryContainer, p - Offset(0f,h), p + Offset(0f,h), r * .11f, StrokeCap.Round)
                        }
                    }
                }
            }
            Text(title, textAlign = TextAlign.Center, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
            if (body.isNotBlank()) Text(body, textAlign = TextAlign.Center, fontSize = 13.sp, lineHeight = 19.sp,
                color = colors.onSurfaceVariant)
            if (onAction != null) TextButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

internal fun paneTime(ms: Long): String {
    if (ms <= 0L) return ""
    val seconds = ms / 1000L
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

internal fun paneSummary(tracks: List<TrackItem>): String {
    val count = "${tracks.size} lagu"
    if (tracks.isEmpty() || tracks.any { it.durationMs <= 0L }) return count
    val min = tracks.sumOf { it.durationMs / 1000L } / 60
    return when {
        min >= 60 -> "$count  ·  ${min/60} jam ${min%60} mnt"
        min > 0 -> "$count  ·  $min mnt"
        else -> count
    }
}
