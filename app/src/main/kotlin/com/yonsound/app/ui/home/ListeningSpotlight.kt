package com.yonsound.app.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yonsound.app.state.Lane
import com.yonsound.app.state.ListeningLane
import com.yonsound.app.ui.components.LocalPlaylistAddMode
import com.yonsound.app.ui.player.areSystemAnimatorsEnabled
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.engine.api.TrackItem
import kotlinx.coroutines.launch

/** Each page is also reachable by a labelled tab. Never auto-advance under the user's finger. */
@Composable
internal fun ListeningSpotlight(
    lanes: List<ListeningLane>,
    onPlay: (ListeningLane) -> Unit,
    row: @Composable (ListeningLane, TrackItem) -> Unit
) {
    if (lanes.isEmpty()) return
    val strings = LocalYonsoundStrings.current
    val colours = MaterialTheme.colorScheme
    val motion = areSystemAnimatorsEnabled()
    val scope = rememberCoroutineScope()
    val addMode = LocalPlaylistAddMode.current
    val labels = lanes.map {
        when (it.kind) {
            Lane.REPLAY -> strings.t("Putar lagi", "Replay")
            Lane.FAVOURITES -> strings.t("Favorit", "Favourites")
            Lane.EXPLORE -> strings.t("Jelajahi", "Explore")
        }
    }
    // A fresh account can gain a new lane on its first play; keep the visible lane by ID.
    var chosen by rememberSaveable { mutableStateOf(lanes.first().kind) }
    key(lanes.map { it.kind }) {
        val initial = lanes.indexOfFirst { it.kind == chosen }.coerceAtLeast(0)
        val pager = rememberPagerState(initialPage = initial, pageCount = { lanes.size })
        androidx.compose.runtime.LaunchedEffect(pager.settledPage) {
            chosen = lanes[pager.settledPage].kind
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (lanes.size > 1) {
                Row(
                    Modifier.fillMaxWidth().selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    lanes.forEachIndexed { index, _ ->
                        val selected = index == pager.currentPage
                        val bg by animateColorAsState(
                            if (selected) colours.primary else colours.surfaceVariant.copy(alpha = .42f),
                            tween(if (motion) 170 else 0),
                            label = "listening_lane"
                        )
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(bg)
                                .selectable(selected, role = Role.Tab) {
                                    scope.launch {
                                        if (motion) pager.animateScrollToPage(index)
                                        else pager.scrollToPage(index)
                                    }
                                }.heightIn(min = 48.dp).padding(6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                labels[index],
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) colours.onPrimary else colours.onSurface,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
            HorizontalPager(
                state = pager,
                pageSpacing = 12.dp,
                verticalAlignment = Alignment.Top,
                key = { lanes[it].kind.name },
                modifier = Modifier.fillMaxWidth().animateContentSize(tween(if (motion) 180 else 0))
            ) { index ->
                val lane = lanes[index]
                var expanded by rememberSaveable(lane.kind) { mutableStateOf(false) }
                val tracks = if (expanded) lane.tracks else lane.tracks.take(3)
                val reason = when (lane.kind) {
                    Lane.REPLAY -> strings.t("Terakhir diputar", "Recently played")
                    Lane.FAVOURITES -> strings.t("Dari lagu dan artis favorit", "From songs and artists you like")
                    Lane.EXPLORE -> if (lanes.size == 1) strings.t("Mulai dari sini", "Start here")
                        else strings.t("Coba lagu lain", "Try something different")
                }
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                        .background(Brush.verticalGradient(listOf(
                            colours.primaryContainer.copy(alpha = .75f),
                            colours.surfaceVariant.copy(alpha = .36f)
                        )))
                ) {
                    Box(Modifier.fillMaxWidth()) {
                        // Grooves echo the vinyl player without covering text or loading more album art.
                        Canvas(Modifier.align(Alignment.CenterEnd).size(80.dp)) {
                            repeat(5) { i ->
                                drawCircle(
                                    colours.primary.copy(alpha = .1f), size.width * (.27f + .08f * i),
                                    style = Stroke(1.dp.toPx())
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp)
                                .heightIn(min = 52.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                reason, style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold, color = colours.onSurface,
                                modifier = Modifier.weight(1f).semantics { heading() }
                            )
                            if (!addMode.isActive) {
                                FilledIconButton(onClick = { onPlay(lane) }, modifier = Modifier.size(48.dp)) {
                                    Icon(YonsoundIcons.Play, strings.play + " · " + labels[index])
                                }
                            }
                        }
                    }
                    tracks.forEachIndexed { i, track ->
                        key(track.id) {
                            if (i > 0) HorizontalDivider(
                                Modifier.padding(horizontal = 14.dp),
                                color = colours.outlineVariant.copy(alpha = .45f)
                            )
                            row(lane, track)
                        }
                    }
                    if (lane.tracks.size > 3) {
                        TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (expanded) strings.t("Ringkas", "Show less")
                                else strings.t("Lihat semua", "See all") + " · " + lane.tracks.size)
                        }
                    }
                }
            }
        }
    }
}
