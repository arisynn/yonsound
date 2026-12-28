@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class
)

package com.yonsound.app.ui.home

import android.content.Context
import com.yonsound.engine.core.withArtworkSize
import com.yonsound.app.ui.components.UnifiedBlueMistHeader
import com.yonsound.app.ui.components.UnifiedHeaderActionOrb
import com.yonsound.app.ui.player.MiniPeekingVinylCover
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.sp
import android.content.Intent
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.palette.graphics.Palette
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.AuthState
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.EqPreset
import com.yonsound.engine.api.HomeRecommendations
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.LocalAudioState
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.PlaybackStatus
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.PlaylistSource
import com.yonsound.engine.api.QueueMoodChip
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.RepeatMode
import com.yonsound.engine.api.RewindArtistStat
import com.yonsound.engine.api.RewindPeriod
import com.yonsound.engine.api.RewindSummary
import com.yonsound.engine.api.SessionHealth
import com.yonsound.engine.api.SmartMix
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.library.PlaylistFileCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.exp
import com.yonsound.app.R
import com.yonsound.app.state.artistCreditMatches
import com.yonsound.app.state.normalizeArtistKey
import com.yonsound.app.ui.components.AlbumCardItem
import com.yonsound.app.ui.components.GroupedTrackRow
import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.player.CollapsibleMenuContainer
import com.yonsound.app.ui.components.LocalBottomDockInset
import com.yonsound.app.ui.components.LocalPlaylistAddMode
import com.yonsound.app.ui.player.SmartMixCard
import com.yonsound.app.ui.player.YonsoundLayoutSpec
import com.yonsound.app.ui.theme.ExploreLoadingSkeleton
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundBrandColors
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.YonsoundWordmark
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.pressBounceClickable
import com.yonsound.app.ui.theme.rememberGlassPalette

// =============================================================================
// 1. EXPLORE & SEARCH SCREEN
// =============================================================================

internal data class ExploreArtistShortcut(
    val id: String? = null,
    val name: String,
    val thumbnailUrl: String?,
    val fromHistory: Boolean
)

internal val invalidArtistNames = setOf(
    "unknown artist",
    "artis tidak diketahui",
    "youtube music",
    "various artists",
    "berbagai artis",
    "unknown",
    "va",
    "topic"
)
internal val artistCollabSplitRegex = Regex("(?:,|;|\\s+(?:feat\\.?|ft\\.?|featuring|x|×|&|with)\\s+)", RegexOption.IGNORE_CASE)
internal val topicSuffixRegex = Regex("\\s*-\\s*topic$", RegexOption.IGNORE_CASE)

/**
 * Extracts a clean, single primary artist name suitable for opening an artist profile catalog
 * (removes "- Topic" suffixes, splits multi-artist collaboration credits, rejects generic placeholders).
 */
internal fun extractPrimaryArtistName(rawName: String): String? {
    val stripped = topicSuffixRegex.replace(rawName.trim(), "").replace(Regex("\\s+"), " ").trim()
    if (stripped.isBlank()) return null
    val primary = artistCollabSplitRegex.split(stripped).firstOrNull()?.trim().orEmpty()
    if (primary.length < 2) return null
    if (primary.lowercase() in invalidArtistNames) return null
    if (primary.all { it.isDigit() || !it.isLetterOrDigit() }) return null
    return primary
}

internal fun buildExploreArtists(
    rewindArtists: List<RewindArtistStat>,
    recentTracks: List<TrackItem>,
    homeRecs: HomeRecommendations,
    limit: Int = 10
): List<ExploreArtistShortcut> {
    if (limit <= 0) return emptyList()
    val allCandidateTracks = recentTracks + homeRecs.forYouTracks + homeRecs.mixes.flatMap { it.tracks }
    fun matchingTrackFor(normalizedKey: String): TrackItem? =
        allCandidateTracks.firstOrNull { artistCreditMatches(it.artist, normalizedKey) }

    val ordered = mutableListOf<ExploreArtistShortcut>()
    val seenIds = HashSet<String>()
    val seenNames = HashSet<String>()

    fun addArtist(
        rawName: String,
        thumb: String?,
        fromHistory: Boolean,
        artistId: String? = null,
        hasConfirmedPlays: Boolean = false
    ) {
        val clean = extractPrimaryArtistName(rawName) ?: return
        val nameKey = normalizeArtistKey(clean)
        val matchedTrack = matchingTrackFor(nameKey)
        // Require either a backing track in catalog/history or confirmed rewind play count > 0
        if (matchedTrack == null && !hasConfirmedPlays) return
        val stableId = artistId?.trim()?.takeIf { it.isNotBlank() && !it.startsWith("lookup:") }
        if (stableId != null && stableId in seenIds) return
        if (nameKey in seenNames) return
        if (stableId != null) seenIds += stableId
        seenNames += nameKey
        val resolvedThumb = thumb?.takeIf { it.isNotBlank() } ?: matchedTrack?.thumbnailUrl
        ordered += ExploreArtistShortcut(
            id = stableId,
            name = clean,
            thumbnailUrl = resolvedThumb,
            fromHistory = fromHistory
        )
    }

    rewindArtists.forEach { stat ->
        if (stat.playCount > 0) {
            addArtist(stat.artist, stat.thumbnailUrl, fromHistory = true, hasConfirmedPlays = true)
        }
    }
    recentTracks.forEach { track ->
        addArtist(track.artist, track.thumbnailUrl, fromHistory = true)
    }
    (homeRecs.forYouTracks + homeRecs.mixes.flatMap { it.tracks }).forEach { track ->
        addArtist(track.artist, track.thumbnailUrl, fromHistory = false)
    }
    return ordered.take(limit)
}

@Composable
internal fun ExploreArtistStatusStrip(
    artists: List<ExploreArtistShortcut>,
    hasRewindHistory: Boolean,
    hasHistoryRanking: Boolean,
    onOpenRewind: () -> Unit,
    onOpenArtistByName: (String, String?, String?) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 2.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "Artis",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = 2.dp, vertical = 2.dp)
        ) {
            // Pintu masuk Rekap Musik memakai logo aplikasi terbaru tepat di dekat deretan artis
            item(key = "status_rewind_app_badge") {
                val ringBrush = Brush.linearGradient(
                    colors = if (hasRewindHistory) {
                        listOf(
                            YonsoundBrandColors.DarkWaveFront,
                            MaterialTheme.colorScheme.primary,
                            YonsoundBrandColors.SlateDeep,
                            YonsoundBrandColors.IceTint
                        )
                    } else {
                        listOf(
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.72f),
                            MaterialTheme.colorScheme.primaryContainer
                        )
                    }
                )
                Column(
                    modifier = Modifier
                        .width(72.dp)
                        .pressBounceClickable(pressedScale = 0.92f, hapticOnTap = true, onClick = onOpenRewind),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(modifier = Modifier.size(66.dp), contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .border(
                                    width = if (hasRewindHistory) 2.2.dp else 1.5.dp,
                                    brush = ringBrush,
                                    shape = CircleShape
                                )
                                .padding(4.dp)
                                .clip(CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_launcher_background),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Image(
                                painter = painterResource(R.drawable.ic_launcher_foreground),
                                contentDescription = "Buka Rekap Musik",
                                modifier = Modifier.size(56.dp)
                            )
                        }
                    }
                    Text(
                        text = "Rekapmu",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (hasRewindHistory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }

            itemsIndexed(
                artists,
                key = { _, item -> "status_artist_${item.id ?: normalizeArtistKey(item.name)}" }
            ) { index, artist ->
                val ringBrush = if (artist.fromHistory) {
                    Brush.linearGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primary,
                            YonsoundBrandColors.DarkWaveFront,
                            YonsoundBrandColors.MistLight
                        )
                    )
                } else {
                    Brush.linearGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.72f),
                            MaterialTheme.colorScheme.primaryContainer
                        )
                    )
                }
                val isVerifiedTopOne = index == 0 && artist.fromHistory && hasHistoryRanking

                Column(
                    modifier = Modifier
                        .width(72.dp)
                        .pressBounceClickable(pressedScale = 0.92f, hapticOnTap = true) {
                            onOpenArtistByName(artist.name, artist.thumbnailUrl, artist.id)
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(modifier = Modifier.size(66.dp), contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .border(
                                    width = if (artist.fromHistory) 2.2.dp else 1.5.dp,
                                    brush = ringBrush,
                                    shape = CircleShape
                                )
                                .padding(4.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(
                                        colors = listOf(
                                            MaterialTheme.colorScheme.primaryContainer,
                                            MaterialTheme.colorScheme.surfaceVariant
                                        )
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = artist.name.firstOrNull()?.uppercase() ?: "?",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            if (!artist.thumbnailUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = artist.thumbnailUrl.withArtworkSize(180),
                                    contentDescription = artist.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        if (isVerifiedTopOne) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .border(1.2.dp, MaterialTheme.colorScheme.background, CircleShape)
                            ) {
                                Text(
                                    text = "#1",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = artist.name,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (artist.fromHistory) FontWeight.SemiBold else FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
internal fun HomeScreen(
    listState: LazyListState,
    layout: YonsoundLayoutSpec,
    library: LibraryState,
    homeRecs: HomeRecommendations,
    homeLoading: Boolean,
    activeTrackId: String?,
    likedIds: Set<String>,
    onOpenSettings: () -> Unit,
    isSessionActive: Boolean = false,
    sessionParticipantCount: Int = 0,
    onOpenSession: () -> Unit = {},
    onOpenAlbum: (AlbumItem) -> Unit,
    onOpenMix: (SmartMix) -> Unit,
    onOpenPinnedPlaylist: (String) -> Unit,
    onPlayPinnedPlaylist: (PlaylistItem) -> Unit,
    onRefreshHome: () -> Unit,
    onPlayMix: (SmartMix) -> Unit,
    onPlayTrack: (TrackItem, List<TrackItem>) -> Unit,
    onToggleLike: (TrackItem) -> Unit,
    onAddToQueue: (TrackItem) -> Unit,
    onPlayNext: (TrackItem) -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit,
    onTrackInfo: (TrackItem) -> Unit = {}
) {
    val strings = LocalYonsoundStrings.current
    val addMode = LocalPlaylistAddMode.current
    var collapsed by rememberSaveable { mutableFloatStateOf(0f) }
    val palette = rememberGlassPalette()
    val recentTracks = library.recentTracks.take(6)
    val pinnedPlaylists = remember(library.playlists) { library.playlists.filter { it.isPinned } }
    val spotlightTrack = remember(library.recentTracks, homeRecs.forYouTracks, library.likedTracks) {
        library.recentTracks.firstOrNull()
            ?: homeRecs.forYouTracks.firstOrNull()
            ?: library.likedTracks.firstOrNull()
    }
    val spotlightQueue = remember(library.recentTracks, homeRecs.forYouTracks, library.likedTracks) {
        when {
            library.recentTracks.isNotEmpty() -> library.recentTracks
            homeRecs.forYouTracks.isNotEmpty() -> homeRecs.forYouTracks
            else -> library.likedTracks
        }
    }

    CollapsibleMenuContainer(
        collapsed = collapsed,
        onCollapsedChange = { collapsed = it }
    ) {
        UnifiedBlueMistHeader(
            compactHeight = layout.isCompactHeight,
            titleContent = {
                YonsoundWordmark(
                    width = if (layout.isCompactHeight) 116.dp else 132.dp
                )
            }
        ) {
            if (isSessionActive) {
                val homeSesiInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = onOpenSession,
                    interactionSource = homeSesiInteraction,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    border = BorderStroke(0.85.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.36f)),
                    pressedScale = 0.89f,
                    hapticOnTap = true,
                    modifier = Modifier.height(38.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF34A853))
                        )
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.Session,
                            active = true,
                            interactionSource = homeSesiInteraction,
                            contentDescription = strings.t("Sesi", "Session"),
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            text = "${sessionParticipantCount.coerceAtLeast(1)}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else {
                UnifiedHeaderActionOrb(
                    icon = YonsoundIcons.Dual.Session,
                    contentDescription = strings.t("Sesi", "Session"),
                    onClick = onOpenSession
                )
            }
            if (!layout.useNavigationRail) {
                UnifiedHeaderActionOrb(
                    icon = YonsoundIcons.Dual.Settings,
                    contentDescription = strings.settings,
                    onClick = onOpenSettings
                )
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 6.dp,
                bottom = 20.dp + LocalBottomDockInset.current
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 0. Blue Mist Sleeve + Peeking Vinyl Hero Spotlight Card
            if (spotlightTrack != null && addMode == null) {
                item(key = "home_sleeve_spotlight") {
                    val spotInteraction = remember(spotlightTrack.id) { MutableInteractionSource() }
                    val isSpotActive = spotlightTrack.id == activeTrackId
                    val isFromRecent = library.recentTracks.firstOrNull()?.id == spotlightTrack.id
                    PastelClickableSurface(
                        onClick = { onPlayTrack(spotlightTrack, spotlightQueue) },
                        interactionSource = spotInteraction,
                        shape = RoundedCornerShape(26.dp),
                        color = palette.fillBase,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(0.85.dp, palette.borderColor.copy(alpha = 0.72f)),
                        pressedScale = 0.98f,
                        hapticOnTap = true,
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            MiniPeekingVinylCover(
                                artworkUrl = spotlightTrack.thumbnailUrl,
                                contentDescription = spotlightTrack.title,
                                isDark = palette.isDark,
                                sleeveSize = 72.dp,
                                cornerRadius = 18.dp,
                                peekOffset = 20.dp
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = if (isSpotActive) {
                                        strings.t("SEDANG DIPUTAR", "NOW PLAYING")
                                    } else if (isFromRecent) {
                                        strings.t("LANJUTKAN DENGAR", "CONTINUE LISTENING")
                                    } else {
                                        strings.t("SOROTAN HARI INI", "TODAY'S SPOTLIGHT")
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.0.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = spotlightTrack.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = spotlightTrack.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            val spotPlayInteraction = remember(spotlightTrack.id) { MutableInteractionSource() }
                            PastelClickableSurface(
                                onClick = { onPlayTrack(spotlightTrack, spotlightQueue) },
                                interactionSource = spotPlayInteraction,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                pressedScale = 0.90f,
                                hapticOnTap = true,
                                modifier = Modifier
                                    .size(44.dp)
                                    .shadow(
                                        elevation = 8.dp,
                                        shape = CircleShape,
                                        ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.42f),
                                        spotColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
                                    )
                            ) {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.Play,
                                    active = true,
                                    interactionSource = spotPlayInteraction,
                                    contentDescription = strings.play,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
            // 1. Pinned Playlists Quick Access (only shown when user pinned >= 1 playlist)
            if (pinnedPlaylists.isNotEmpty()) {
                item(key = "home_pinned_header") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = YonsoundIcons.PinSolid,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = strings.pinnedPlaylists,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                item(key = "home_pinned_row") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(pinnedPlaylists, key = { "pin_home_${it.id}" }) { pl ->
                            PastelClickableSurface(
                                onClick = { onOpenPinnedPlaylist(pl.id) },
                                shape = RoundedCornerShape(16.dp),
                                color = palette.fillBase,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                border = BorderStroke(0.9.dp, palette.borderColor),
                                pressedScale = 0.96f,
                                hapticOnTap = true,
                                modifier = Modifier.width(184.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    TrackArtwork(
                                        url = pl.thumbnailUrl ?: pl.tracks.firstOrNull()?.thumbnailUrl,
                                        contentDescription = pl.title,
                                        modifier = Modifier.size(40.dp),
                                        cornerRadius = 10.dp
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(1.dp)
                                    ) {
                                        Text(
                                            text = pl.title,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = strings.songCount(pl.tracks.size),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (pl.tracks.isNotEmpty()) {
                                        val pinnedPlayInteraction = remember(pl.id) { MutableInteractionSource() }
                                        PastelClickableSurface(
                                            onClick = { onPlayPinnedPlaylist(pl) },
                                            interactionSource = pinnedPlayInteraction,
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                            pressedScale = 0.9f,
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            PressableDualStateIcon(
                                                icon = YonsoundIcons.Dual.Play,
                                                active = true,
                                                interactionSource = pinnedPlayInteraction,
                                                contentDescription = strings.play,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. Mix Untukmu / Your Mix (uniform height cards; tap body -> Mix Detail, tap play -> Quick Play)
            item(key = "mixes_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = strings.mixForYou,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    val homeRefreshInteraction = remember { MutableInteractionSource() }
                    PastelClickableSurface(
                        onClick = onRefreshHome,
                        enabled = !homeLoading,
                        interactionSource = homeRefreshInteraction,
                        shape = CircleShape,
                        color = palette.fillBase,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(0.85.dp, palette.borderColor),
                        pressedScale = 0.89f,
                        modifier = Modifier.size(34.dp)
                    ) {
                        if (homeLoading) {
                            CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp)
                        } else {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.Refresh,
                                interactionSource = homeRefreshInteraction,
                                contentDescription = strings.refresh,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            item(key = "mixes_section") {
                AnimatedContent(
                    targetState = homeRecs.mixes.isNotEmpty() to homeLoading,
                    transitionSpec = { YonsoundMotion.contentStateTransition() },
                    label = "home_mixes_state"
                ) { (hasMixes, isLoadingHome) ->
                    if (hasMixes) {
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val cardWidth = when {
                                layout.gridColumns >= 4 -> (maxWidth / 4.2f).coerceIn(138.dp, 180.dp)
                                layout.gridColumns == 3 -> (maxWidth / 3.2f).coerceIn(134.dp, 174.dp)
                                else -> (maxWidth * 0.43f).coerceIn(128.dp, 172.dp)
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(homeRecs.mixes, key = { it.id }) { mix ->
                                    SmartMixCard(
                                        mix = mix,
                                        onClick = { onOpenMix(mix) },
                                        onQuickPlay = { onPlayMix(mix) },
                                        modifier = Modifier.width(cardWidth),
                                        compact = layout.isCompactHeight
                                    )
                                }
                            }
                        }
                    } else if (isLoadingHome) {
                        ExploreLoadingSkeleton(compactLayout = layout.isCompactHeight)
                    }
                }
            }

            // 3. Putar Cepat / Quick Play — compact 2-row horizontal shelf
            if (homeRecs.forYouTracks.isNotEmpty()) {
                item(key = "foryou_header") {
                    Text(
                        text = strings.quickPlay,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                item(key = "foryou_quick_shelf") {
                    val columns = remember(homeRecs.forYouTracks) {
                        homeRecs.forYouTracks.take(16).chunked(2)
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val colWidth = if (layout.isExpandedWidth) {
                            (maxWidth * 0.46f).coerceIn(260.dp, 340.dp)
                        } else {
                            (maxWidth * 0.84f).coerceIn(248.dp, 332.dp)
                        }
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            itemsIndexed(columns, key = { colIdx, col -> "qp_col_${colIdx}_${col.first().id}" }) { _, pair ->
                                Column(
                                    modifier = Modifier
                                        .width(colWidth)
                                        .liquidGlass(shape = RoundedCornerShape(18.dp), borderWidth = 0.85.dp)
                                ) {
                                    pair.forEachIndexed { idx, track ->
                                        GroupedTrackRow(
                                            track = track,
                                            isPlaying = track.id == activeTrackId,
                                            isLiked = track.id in likedIds,
                                            onClick = { onPlayTrack(track, homeRecs.forYouTracks) },
                                            onToggleLike = { onToggleLike(track) },
                                            onAddToQueue = { onAddToQueue(track) },
                                            onPlayNext = { onPlayNext(track) },
                                            onAddToPlaylist = { onAddToPlaylist(track) },
                                            onTrackInfo = { onTrackInfo(track) }
                                        )
                                        if (idx < pair.lastIndex) {
                                            HorizontalDivider(
                                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                                modifier = Modifier.padding(horizontal = 12.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. Rilis Baru Artis Favorit / New Releases from Favorite Artists
            if (homeRecs.favoriteArtistReleases.isNotEmpty()) {
                item(key = "home_new_releases_header") {
                    Text(
                        text = strings.newReleases,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                item(key = "home_new_releases_row") {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val albumW = when {
                            layout.gridColumns >= 4 -> 148.dp
                            layout.gridColumns == 3 -> 142.dp
                            else -> (maxWidth * 0.39f).coerceIn(124.dp, 154.dp)
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(homeRecs.favoriteArtistReleases, key = { "home_rel_${it.id}" }) { album ->
                                AlbumCardItem(
                                    album = album,
                                    onClick = { onOpenAlbum(album) },
                                    modifier = Modifier.width(albumW)
                                )
                            }
                        }
                    }
                }
            }

            // 5. Riwayat / Recent
            if (recentTracks.isNotEmpty()) {
                item(key = "recent_header") {
                    Text(
                        text = strings.recent,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                item(key = "recent_grouped_card") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .liquidGlass(shape = RoundedCornerShape(20.dp), borderWidth = 0.9.dp)
                    ) {
                        recentTracks.forEachIndexed { idx, track ->
                            GroupedTrackRow(
                                track = track,
                                isPlaying = track.id == activeTrackId,
                                isLiked = track.id in likedIds,
                                onClick = { onPlayTrack(track, library.recentTracks) },
                                onToggleLike = { onToggleLike(track) },
                                onAddToQueue = { onAddToQueue(track) },
                                onPlayNext = { onPlayNext(track) },
                                onAddToPlaylist = { onAddToPlaylist(track) },
                                onTrackInfo = { onTrackInfo(track) }
                            )
                            if (idx < recentTracks.lastIndex) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.padding(horizontal = 12.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 6. Album Pilihan / Featured Albums
            if (homeRecs.albums.isNotEmpty()) {
                item(key = "home_albums_header") {
                    Text(
                        text = strings.featuredAlbums,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                item(key = "home_albums_row") {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val albumW = when {
                            layout.gridColumns >= 4 -> 148.dp
                            layout.gridColumns == 3 -> 142.dp
                            else -> (maxWidth * 0.39f).coerceIn(124.dp, 154.dp)
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(homeRecs.albums, key = { "home_alb_${it.id}" }) { album ->
                                AlbumCardItem(
                                    album = album,
                                    onClick = { onOpenAlbum(album) },
                                    modifier = Modifier.width(albumW)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
internal fun QuickShortcutCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val cardShape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .pressBounceClickable(pressedScale = 0.965f, onClick = onClick)
            .liquidGlass(shape = cardShape, borderWidth = 0.9.dp)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Column {
                Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

