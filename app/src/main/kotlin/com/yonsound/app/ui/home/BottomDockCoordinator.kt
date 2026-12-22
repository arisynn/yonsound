/**
 * Side NavigationRail and scroll-reactive bottom dock bar for [YonsoundApp].
 *
 * Role: Renders [YonsoundNavigationRail] on wide layouts, coordinates scroll-driven collapse/expand
 * via [rememberDockCollapseState] (`28.dp` collapse / `20.dp` expand / `220ms` debounce),
 * and renders [YonsoundBottomDockBar] switching between [CompactUnifiedBottomDock] and
 * [MiniPlayerBar] + [FloatingGlassNavigationBar].
 */
package com.yonsound.app.ui.home

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yonsound.app.state.AlbumCatalogState
import com.yonsound.app.state.ArtistCatalogState
import com.yonsound.app.ui.components.CompactUnifiedBottomDock
import com.yonsound.app.ui.components.FloatingGlassNavigationBar
import com.yonsound.app.ui.components.MiniPlayerBar
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.ProvideClampedFontScale
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.rememberGlassPalette
import com.yonsound.engine.api.PlaybackState

@Stable
internal class DockCollapseState(
    collapsedState: MutableState<Boolean>,
    private val scrollAccumState: MutableFloatState,
    val nestedScrollConnection: NestedScrollConnection
) {
    var dockCollapsed by collapsedState

    fun expand() {
        dockCollapsed = false
        scrollAccumState.floatValue = 0f
    }
}

@Composable
internal fun rememberDockCollapseState(
    hasTrack: Boolean,
    sideNavigation: Boolean,
    uiState: YonsoundUiState,
    artistCatalog: ArtistCatalogState?,
    albumCatalog: AlbumCatalogState?
): DockCollapseState {
    val collapsedState = rememberSaveable { mutableStateOf(false) }
    val scrollAccumState = remember { mutableFloatStateOf(0f) }
    var lastDockToggleAtMs by remember { mutableStateOf(0L) }
    val dockDensity = LocalDensity.current
    val collapseThresholdPx = with(dockDensity) { 28.dp.toPx() }
    val expandThresholdPx = with(dockDensity) { 20.dp.toPx() }
    val accumCapPx = collapseThresholdPx * 2f

    LaunchedEffect(
        hasTrack,
        uiState.currentTab,
        uiState.openedPlaylistId,
        uiState.openedFolderId,
        uiState.openedMixId,
        uiState.openedChartId,
        uiState.showSettingsPage,
        uiState.showSupportScreen,
        artistCatalog != null,
        albumCatalog != null,
        artistCatalog?.artist?.id,
        albumCatalog?.album?.id
    ) {
        collapsedState.value = false
        scrollAccumState.floatValue = 0f
        lastDockToggleAtMs = 0L
    }

    val nestedScroll = remember(hasTrack, sideNavigation, collapseThresholdPx, expandThresholdPx) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (sideNavigation || !hasTrack) return Offset.Zero
                val now = SystemClock.uptimeMillis()
                if (now - lastDockToggleAtMs < 220L) return Offset.Zero

                if (!collapsedState.value) {
                    // Accumulate every slow/fast downward scroll frame (UserInput + fling) ONLY from actual scrollable content (consumed.y).
                    // Slight opposite micro-jitter decays smoothly instead of wiping accumulated progress.
                    val delta = if (consumed.y < 0f) consumed.y else (consumed.y + available.y).coerceAtLeast(0f)
                    if (delta != 0f) {
                        scrollAccumState.floatValue = (scrollAccumState.floatValue + delta).coerceIn(-accumCapPx, 0f)
                        if (scrollAccumState.floatValue <= -collapseThresholdPx) {
                            collapsedState.value = true
                            scrollAccumState.floatValue = 0f
                            lastDockToggleAtMs = now
                        }
                    }
                } else {
                    // Expand on ANY upward scroll or fling (including overscroll at top of list so dock NEVER gets stuck).
                    val upDy = consumed.y + available.y
                    val delta = if (upDy > 0f) upDy else consumed.y.coerceAtMost(0f)
                    if (delta != 0f) {
                        scrollAccumState.floatValue = (scrollAccumState.floatValue + delta).coerceIn(0f, accumCapPx)
                        if (scrollAccumState.floatValue >= expandThresholdPx) {
                            collapsedState.value = false
                            scrollAccumState.floatValue = 0f
                            lastDockToggleAtMs = now
                        }
                    }
                }
                return Offset.Zero
            }
        }
    }

    return remember(collapsedState, scrollAccumState, nestedScroll) {
        DockCollapseState(
            collapsedState = collapsedState,
            scrollAccumState = scrollAccumState,
            nestedScrollConnection = nestedScroll
        )
    }
}

@Composable
internal fun YonsoundNavigationRail(
    currentTab: YonsoundTab,
    showSettingsPage: Boolean,
    isSessionActive: Boolean = false,
    onSelectTab: (YonsoundTab) -> Unit,
    onOpenSession: () -> Unit = {},
    onSelectSettings: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    NavigationRail(
        containerColor = rememberGlassPalette(emphasized = true).fillBase.copy(alpha = 0.94f),
        modifier = Modifier.fillMaxHeight()
    ) {
        Spacer(Modifier.height(10.dp))
        val colors = NavigationRailItemDefaults.colors(
            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
        YonsoundTab.entries.forEach { tab ->
            val tabSelected = currentTab == tab && !showSettingsPage
            val railInteraction = remember(tab) { MutableInteractionSource() }
            NavigationRailItem(
                selected = tabSelected,
                onClick = { onSelectTab(tab) },
                interactionSource = railInteraction,
                icon = {
                    PressableDualStateIcon(
                        icon = tab.dualIcon,
                        active = tabSelected,
                        interactionSource = railInteraction,
                        contentDescription = tab.label(strings),
                        modifier = Modifier.size(21.dp)
                    )
                },
                label = {
                    ProvideClampedFontScale(1.1f) {
                        Text(tab.label(strings), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                colors = colors
            )
        }
        Spacer(Modifier.weight(1f))
        val sessionRailInteraction = remember { MutableInteractionSource() }
        NavigationRailItem(
            selected = isSessionActive,
            onClick = onOpenSession,
            interactionSource = sessionRailInteraction,
            icon = {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.Session,
                    active = isSessionActive,
                    interactionSource = sessionRailInteraction,
                    contentDescription = strings.t("Sesi", "Session"),
                    modifier = Modifier.size(20.dp)
                )
            },
            label = {
                ProvideClampedFontScale(1.1f) {
                    Text(strings.t("Sesi", "Session"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            colors = colors
        )
        val settingsRailInteraction = remember { MutableInteractionSource() }
        NavigationRailItem(
            selected = showSettingsPage,
            onClick = onSelectSettings,
            interactionSource = settingsRailInteraction,
            icon = {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.Settings,
                    active = showSettingsPage,
                    interactionSource = settingsRailInteraction,
                    contentDescription = strings.settings,
                    modifier = Modifier.size(20.dp)
                )
            },
            label = {
                ProvideClampedFontScale(1.1f) {
                    Text(strings.settings, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            colors = colors
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
internal fun YonsoundBottomDockBar(
    playback: PlaybackState,
    isResolvingStream: Boolean,
    hasTrack: Boolean,
    sideNavigation: Boolean,
    currentTab: YonsoundTab,
    dockState: DockCollapseState,
    onSelectTab: (YonsoundTab) -> Unit,
    onOpenPlayer: () -> Unit,
    onPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit
) {
    var lastRenderedPlayback by remember { mutableStateOf(playback) }
    if (playback.currentTrack != null) {
        lastRenderedPlayback = playback
    }
    if (hasTrack || !sideNavigation) {
        val bgColor = MaterialTheme.colorScheme.background
        val fadeOverhangPx = with(LocalDensity.current) { 24.dp.toPx() }
        val scrimBrush = remember(bgColor) {
            Brush.verticalGradient(
                0.00f to Color.Transparent,
                0.28f to bgColor.copy(alpha = 0.42f),
                0.56f to bgColor.copy(alpha = 0.85f),
                1.00f to bgColor.copy(alpha = 0.96f)
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawRect(
                        brush = scrimBrush,
                        topLeft = Offset(0f, -fadeOverhangPx),
                        size = Size(size.width, size.height + fadeOverhangPx)
                    )
                }
                .navigationBarsPadding()
        ) {
            AnimatedContent(
                targetState = !sideNavigation && hasTrack && dockState.dockCollapsed,
                transitionSpec = {
                    (fadeIn(
                        tween(220, easing = YonsoundMotion.EmphasizedDecelerate)
                    ) + slideInVertically(
                        spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow)
                    ) { fullHeight -> if (targetState) fullHeight / 3 else -fullHeight / 5 }).togetherWith(
                        fadeOut(
                            tween(150, easing = YonsoundMotion.EmphasizedAccelerate)
                        ) + slideOutVertically(
                            tween(170, easing = YonsoundMotion.EmphasizedAccelerate)
                        ) { fullHeight -> if (targetState) -fullHeight / 5 else fullHeight / 3 }
                    ).using(
                        SizeTransform(
                            clip = false,
                            sizeAnimationSpec = { _, _ ->
                                spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow)
                            }
                        )
                    )
                },
                label = "bottom_dock_mode"
            ) { isUnifiedCompact ->
                if (isUnifiedCompact) {
                    CompactUnifiedBottomDock(
                        currentTab = currentTab,
                        playback = if (hasTrack) playback else lastRenderedPlayback,
                        isResolving = isResolvingStream,
                        onExpandDock = dockState::expand,
                        onQuickRightAction = {
                            dockState.expand()
                            onSelectTab(
                                if (currentTab == YonsoundTab.SEARCH) YonsoundTab.HOME
                                else YonsoundTab.SEARCH
                            )
                        },
                        onOpenPlayer = onOpenPlayer,
                        onPrevious = onPrevious,
                        onTogglePlay = onTogglePlay,
                        onNext = onNext
                    )
                } else {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        AnimatedVisibility(
                            visible = hasTrack,
                            enter = slideInVertically(
                                spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow)
                            ) { it / 2 } + expandVertically(
                                spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
                            ) + fadeIn(tween(220, easing = YonsoundMotion.EmphasizedDecelerate)),
                            exit = slideOutVertically(
                                tween(190, easing = YonsoundMotion.EmphasizedAccelerate)
                            ) { it / 2 } + shrinkVertically(
                                tween(200, easing = YonsoundMotion.EmphasizedAccelerate)
                            ) + fadeOut(tween(150))
                        ) {
                            MiniPlayerBar(
                                playback = if (hasTrack) playback else lastRenderedPlayback,
                                isResolving = isResolvingStream,
                                onOpen = onOpenPlayer,
                                onPrevious = onPrevious,
                                onTogglePlay = onTogglePlay,
                                onNext = onNext
                            )
                        }
                        if (!sideNavigation) {
                            FloatingGlassNavigationBar(
                                currentTab = currentTab,
                                onSelectTab = onSelectTab
                            )
                        }
                    }
                }
            }
        }
    }
}
