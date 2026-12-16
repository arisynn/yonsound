package com.yonsound.desktop.studio

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yonsound.engine.api.TrackItem
import kotlinx.coroutines.launch

/** Pass an immutable snapshot. Each callback uses zero-based indices in that exact snapshot. */
@Composable
internal fun StudioQueue(
    queue: List<TrackItem>,
    index: Int,
    onJump: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onRemove: (Int) -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    error: String? = null,
    onRetry: (() -> Unit)? = null,
    showTitle: Boolean = true
) {
    val colors = MaterialTheme.colorScheme
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val summary = remember(queue) { paneSummary(queue) }
    val keys = remember(queue) {
        // A user may queue a track multiple times. Keep focus for unique rows on reorder.
        val occurrences = mutableMapOf<String, Int>()
        queue.map { track ->
            val n = (occurrences[track.id] ?: 0) + 1
            occurrences[track.id] = n
            "$n:${track.id}"
        }
    }
    val currentKey = keys.getOrNull(index)
    val ready = !loading && error.isNullOrBlank()
    LaunchedEffect(currentKey, index, ready) {
        if (ready && currentKey != null && state.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            state.scrollToItem((index - 1).coerceAtLeast(0))
        }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val displayTime = maxWidth >= 354.dp
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (showTitle) Text("Antrean", Modifier.semantics { heading() }, color = colors.onSurface,
                        fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    if (ready && queue.isNotEmpty()) Text(summary, color = colors.onSurfaceVariant,
                        fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (ready && currentKey != null) {
                    TextButton(
                        onClick = { scope.launch { state.animateScrollToItem(index) } },
                        modifier = Modifier.semantics { contentDescription = "Temukan lagu aktif, nomor ${index + 1}" }
                    ) { Text("Ke #${index + 1}", fontSize = 12.sp) }
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                when {
                    !error.isNullOrBlank() -> PaneMessage("Antrean tidak tersedia", error,
                        actionLabel = "Coba lagi", onAction = onRetry)
                    loading -> PaneMessage("Memuat antrean…", loading = true)
                    queue.isEmpty() -> PaneMessage("Antrean kosong", "Putar lagu atau pilih “Tambah ke antrean” dari daftar lagu.")
                    else -> PaneList(queue.size, key = { keys[it] }, state = state) { pos ->
                        val track = queue[pos]
                        val active = pos == index
                        val up = pos > 0
                        val down = pos < queue.lastIndex
                        val actions = buildList {
                            if (up) add(PaneAction("Geser ke atas") { onMove(pos, pos - 1) })
                            if (down) add(PaneAction("Geser ke bawah") { onMove(pos, pos + 1) })
                            if (!active) add(PaneAction("Hapus dari antrean", destructive = true) { onRemove(pos) })
                        }
                        PaneRow(
                            title = track.title, subtitle = track.artist, url = track.thumbnailUrl,
                            ordinal = pos + 1, active = active,
                            trailing = if (displayTime) paneTime(track.durationMs) else "",
                            actions = actions, onSelect = { onJump(pos) },
                            modifier = Modifier.onKeyEvent { event ->
                                when {
                                    event.type != KeyEventType.KeyDown -> false
                                    event.isCtrlPressed && event.key == Key.DirectionUp && up -> {
                                        onMove(pos, pos - 1); true
                                    }
                                    event.isCtrlPressed && event.key == Key.DirectionDown && down -> {
                                        onMove(pos, pos + 1); true
                                    }
                                    event.key == Key.Delete && !active -> { onRemove(pos); true }
                                    else -> false
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
