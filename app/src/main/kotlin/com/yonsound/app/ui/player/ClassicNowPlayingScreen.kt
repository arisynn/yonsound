@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class
)

package com.yonsound.app.ui.player

import android.content.Context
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
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.ui.semantics.Role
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
import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.components.formatDuration
import com.yonsound.app.ui.theme.YonsoundIcons

@Composable
internal fun NowPlayingScreen(
    track: TrackItem,
    playback: PlaybackState,
    flags: EngineFlags,
    isDark: Boolean,
    isLiked: Boolean,
    onClose: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleLike: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenAudioControls: () -> Unit,
    onOpenArtist: (String) -> Unit = {}
) {
    val context = LocalContext.current
    var artistPickerChoices by remember { mutableStateOf<List<String>?>(null) }
    val handleArtistTap: (String) -> Unit = { rawArtist ->
        val artists = splitArtistNames(rawArtist)
        when {
            artists.size > 1 -> artistPickerChoices = artists
            artists.size == 1 -> onOpenArtist(artists.first())
            rawArtist.isNotBlank() -> onOpenArtist(rawArtist.trim())
        }
    }
    val baseBg = MaterialTheme.colorScheme.background
    val defaultTint = MaterialTheme.colorScheme.primary
    val defaultSecondary = MaterialTheme.colorScheme.tertiary
    var extractedPrimary by remember(track.thumbnailUrl) { mutableStateOf<Color?>(null) }
    var extractedSecondary by remember(track.thumbnailUrl) { mutableStateOf<Color?>(null) }

    LaunchedEffect(track.thumbnailUrl) {
        val url = track.thumbnailUrl ?: return@LaunchedEffect
        val request = ImageRequest.Builder(context).data(url).size(96).allowHardware(false).build()
        val bitmap = (context.imageLoader.execute(request).drawable as? BitmapDrawable)?.bitmap
            ?: return@LaunchedEffect
        val palette = withContext(Dispatchers.Default) { Palette.from(bitmap).generate() }
        val primarySwatch = palette.vibrantSwatch ?: palette.dominantSwatch ?: palette.mutedSwatch
        val secondarySwatch = palette.lightVibrantSwatch ?: palette.mutedSwatch ?: palette.darkVibrantSwatch ?: primarySwatch
        extractedPrimary = primarySwatch?.let { Color(it.rgb) }
        extractedSecondary = secondarySwatch?.let { Color(it.rgb) }
    }

    val isPlaying = playback.status == PlaybackStatus.PLAYING
    val primaryTint by animateColorAsState(
        targetValue = extractedPrimary ?: defaultTint,
        animationSpec = tween(durationMillis = 650),
        label = "np_primary_tint"
    )
    val secondaryTint by animateColorAsState(
        targetValue = extractedSecondary ?: defaultSecondary,
        animationSpec = tween(durationMillis = 750),
        label = "np_secondary_tint"
    )

    val artworkScale by animateFloatAsState(
        targetValue = if (isPlaying) 1.0f else 0.90f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "artwork_scale"
    )
    val artworkShadow by animateDpAsState(
        targetValue = if (isPlaying) 22.dp else 8.dp,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "artwork_shadow"
    )
    val playCorner by animateDpAsState(
        targetValue = if (isPlaying) 20.dp else 36.dp,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "play_morph"
    )
    val likeScale by animateFloatAsState(
        targetValue = if (isLiked) 1.14f else 1.0f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium),
        label = "like_pop"
    )

    var dragging by remember { mutableStateOf(false) }
    var dragPos by remember { mutableFloatStateOf(0f) }
    val duration = playback.durationMs.coerceAtLeast(1L)
    val currentSlider = if (dragging) dragPos else (playback.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    val bufferedSlider = (playback.bufferedPositionMs.toFloat() / duration.toFloat()).coerceIn(currentSlider, 1f)

    Surface(modifier = Modifier.fillMaxSize(), color = baseBg) {
        Box(modifier = Modifier.fillMaxSize()) {
            AmbientPlayerBackground(
                baseBg = baseBg,
                primaryTint = primaryTint,
                secondaryTint = secondaryTint,
                isPlaying = isPlaying,
                isDark = isDark
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = onClose) {
                        Icon(YonsoundIcons.ArrowBack, contentDescription = "Tutup pemutar")
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "Sedang diputar",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        val subtitle = buildString {
                            when {
                                flags.isArtistQueue -> append("Antrean artis")
                                flags.isRadioActive -> append("Radio ${flags.radioMood.label}")
                            }
                            if (flags.playbackSpeed != 1.0f) {
                                if (isNotEmpty()) append(" · ")
                                append("${flags.playbackSpeed}x")
                            }
                        }
                        if (subtitle.isNotEmpty()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onOpenSleepTimer) {
                            Icon(
                                YonsoundIcons.SleepTimer,
                                contentDescription = "Timer tidur",
                                tint = if (flags.sleepTimerEndsAtEpochMs != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(onClick = onOpenAudioControls) {
                            Icon(
                                YonsoundIcons.AudioControls,
                                contentDescription = "Kontrol audio",
                                tint = if (flags.playbackSpeed != 1.0f || flags.skipSilence) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                AnimatedContent(
                    targetState = track.id to track.thumbnailUrl,
                    transitionSpec = {
                        fadeIn(tween(260)) togetherWith fadeOut(tween(180))
                    },
                    label = "artwork_switch"
                ) { (_, artworkUrl) ->
                    Box(
                        modifier = Modifier
                            .widthIn(max = 350.dp)
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .scale(artworkScale)
                            .shadow(
                                elevation = artworkShadow,
                                shape = RoundedCornerShape(26.dp),
                                ambientColor = primaryTint,
                                spotColor = primaryTint
                            )
                    ) {
                        TrackArtwork(
                            url = artworkUrl,
                            contentDescription = track.title,
                            modifier = Modifier.fillMaxSize(),
                            cornerRadius = 26.dp
                        )
                    }
                }

                Spacer(Modifier.height(24.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        AnimatedContent(
                            targetState = track.title,
                            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(140)) },
                            label = "title_switch"
                        ) { titleText ->
                            Text(
                                titleText,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val classicArtistInteraction = remember { MutableInteractionSource() }
                        val classicArtistPressed by classicArtistInteraction.collectIsPressedAsState()
                        Text(
                            track.artist,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                alpha = if (classicArtistPressed) 0.58f else 1f
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(
                                    enabled = track.artist.isNotBlank(),
                                    interactionSource = classicArtistInteraction,
                                    indication = null,
                                    role = Role.Button
                                ) {
                                    handleArtistTap(track.artist)
                                }
                        )
                    }
                    IconButton(onClick = onToggleLike) {
                        Icon(
                            imageVector = if (isLiked) YonsoundIcons.FavoriteFilled else YonsoundIcons.FavoriteOutline,
                            contentDescription = "Suka",
                            tint = if (isLiked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.scale(likeScale)
                        )
                    }
                    IconButton(onClick = onAddToPlaylist) {
                        Icon(YonsoundIcons.PlaylistAdd, contentDescription = "Tambah ke playlist")
                    }
                }

                Spacer(Modifier.height(14.dp))

                WavyPlaybackSlider(
                    value = currentSlider,
                    bufferedValue = bufferedSlider,
                    isPlaying = isPlaying && !dragging,
                    activeColor = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                    bufferedColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                    onValueChange = {
                        dragging = true
                        dragPos = it
                    },
                    onValueChangeFinished = {
                        dragging = false
                        onSeek((dragPos * duration).toLong())
                    }
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        formatDuration(if (dragging) (dragPos * duration).toLong() else playback.positionMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (flags.isResolvingStream || playback.status == PlaybackStatus.BUFFERING) {
                        Text(
                            "Memuat audio…",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Text(
                        formatDuration(playback.durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    IconButton(onClick = onToggleShuffle) {
                        Icon(
                            YonsoundIcons.Shuffle,
                            contentDescription = "Acak",
                            tint = if (flags.isShuffleEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onPrevious, modifier = Modifier.size(50.dp)) {
                        Icon(YonsoundIcons.SkipPrevious, contentDescription = "Sebelumnya", modifier = Modifier.size(34.dp))
                    }
                    FilledIconButton(
                        onClick = onTogglePlay,
                        modifier = Modifier.size(72.dp),
                        shape = RoundedCornerShape(playCorner),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(
                            imageVector = if (isPlaying) YonsoundIcons.Pause else YonsoundIcons.Play,
                            contentDescription = "Putar atau jeda",
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    IconButton(onClick = onNext, modifier = Modifier.size(50.dp)) {
                        Icon(YonsoundIcons.SkipNext, contentDescription = "Berikutnya", modifier = Modifier.size(34.dp))
                    }
                    IconButton(onClick = onCycleRepeat) {
                        Icon(
                            imageVector = if (flags.repeatMode == RepeatMode.ONE) YonsoundIcons.RepeatOne else YonsoundIcons.Repeat,
                            contentDescription = "Ulangi",
                            tint = if (flags.repeatMode != RepeatMode.OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(22.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)
                ) {
                    FilledTonalButton(
                        onClick = onOpenLyrics,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(YonsoundIcons.Lyrics, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Lirik")
                    }
                    FilledTonalButton(
                        onClick = onOpenQueue,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(YonsoundIcons.QueueMusic, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        val qLabel = if (playback.queue.size > 1) "Antrean (${playback.queue.size})" else "Antrean"
                        Text(qLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            artistPickerChoices?.let { choices ->
                ArtistPickerDialog(
                    artists = choices,
                    onSelectArtist = { chosen ->
                        artistPickerChoices = null
                        onOpenArtist(chosen)
                    },
                    onDismiss = { artistPickerChoices = null }
                )
            }
        }
    }
}

