package com.yonsound.app.audio

import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.DualStateIcon
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundGlassDialog
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundStrings
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.rememberGlassPalette
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRoute2Info
import android.media.MediaRouter2
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yonsound.engine.api.TrackItem
import java.util.concurrent.Executor
import kotlin.math.roundToInt

internal enum class AudioOutputKind {
    BLUETOOTH,
    WIRED_HEADSET,
    USB_AUDIO,
    SPEAKER
}

internal data class AudioOutputDevice(
    val id: Int,
    val name: String,
    val kind: AudioOutputKind,
    val isActive: Boolean,
    val routeId: String? = null,
    val isRoutableByExoPlayer: Boolean = false
)

internal data class DiscoveredMediaRoute(
    val routeId: String,
    val name: String,
    val kind: AudioOutputKind,
    val isSystemSelected: Boolean
)

internal data class DiscoveredAudioDevice(
    val id: Int,
    val name: String,
    val kind: AudioOutputKind
)

internal data class AudioOutputState(
    val activeDevice: AudioOutputDevice,
    val connectedDevices: List<AudioOutputDevice>
)

internal fun AudioOutputKind.icon(): ImageVector = when (this) {
    AudioOutputKind.BLUETOOTH -> YonsoundIcons.Bluetooth
    AudioOutputKind.WIRED_HEADSET, AudioOutputKind.USB_AUDIO -> YonsoundIcons.Headphones
    AudioOutputKind.SPEAKER -> YonsoundIcons.Speaker
}

internal fun AudioOutputKind.dualIcon(): DualStateIcon = when (this) {
    AudioOutputKind.BLUETOOTH -> YonsoundIcons.Dual.Bluetooth
    AudioOutputKind.WIRED_HEADSET, AudioOutputKind.USB_AUDIO -> YonsoundIcons.Dual.Headphones
    AudioOutputKind.SPEAKER -> YonsoundIcons.Dual.Speaker
}

internal fun classifyAudioDeviceType(type: Int): AudioOutputKind? = when (type) {
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_HEARING_AID -> AudioOutputKind.BLUETOOTH
    AudioDeviceInfo.TYPE_WIRED_HEADSET,
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> AudioOutputKind.WIRED_HEADSET
    AudioDeviceInfo.TYPE_USB_HEADSET,
    AudioDeviceInfo.TYPE_USB_DEVICE,
    AudioDeviceInfo.TYPE_USB_ACCESSORY -> AudioOutputKind.USB_AUDIO
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioOutputKind.SPEAKER
    else -> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
        ) {
            AudioOutputKind.BLUETOOTH
        } else {
            null
        }
    }
}

private fun classifyMediaRouteType(type: Int): AudioOutputKind? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
    return when (type) {
        MediaRoute2Info.TYPE_BLUETOOTH_A2DP,
        MediaRoute2Info.TYPE_HEARING_AID -> AudioOutputKind.BLUETOOTH
        MediaRoute2Info.TYPE_WIRED_HEADSET,
        MediaRoute2Info.TYPE_WIRED_HEADPHONES -> AudioOutputKind.WIRED_HEADSET
        MediaRoute2Info.TYPE_USB_HEADSET,
        MediaRoute2Info.TYPE_USB_DEVICE,
        MediaRoute2Info.TYPE_USB_ACCESSORY -> AudioOutputKind.USB_AUDIO
        MediaRoute2Info.TYPE_BUILTIN_SPEAKER -> AudioOutputKind.SPEAKER
        else -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                type == MediaRoute2Info.TYPE_BLE_HEADSET
            ) {
                AudioOutputKind.BLUETOOTH
            } else {
                null
            }
        }
    }
}

internal fun resolveDisplayNameForOutput(kind: AudioOutputKind, rawProductName: String?): String {
    val clean = rawProductName?.trim().orEmpty()
    val genericModel = Build.MODEL.orEmpty().trim()
    val isGeneric = clean.isBlank() ||
        clean.equals(genericModel, ignoreCase = true) ||
        clean.equals("Android", ignoreCase = true) ||
        clean.equals("Speaker", ignoreCase = true) ||
        clean.equals("Phone", ignoreCase = true) ||
        clean.equals("This phone", ignoreCase = true)
    return when (kind) {
        AudioOutputKind.BLUETOOTH -> if (!isGeneric) clean else "Headset Bluetooth"
        AudioOutputKind.USB_AUDIO -> if (!isGeneric) clean else "Headset USB"
        AudioOutputKind.WIRED_HEADSET -> "Headset Kabel"
        AudioOutputKind.SPEAKER -> "Speaker Perangkat"
    }
}

internal fun resolveAudioOutputState(
    mediaRoutes: List<DiscoveredMediaRoute>,
    audioDevices: List<DiscoveredAudioDevice>,
    preferredAudioDeviceId: Int? = null
): AudioOutputState {
    val fallbackSpeaker = AudioOutputDevice(
        id = -1,
        name = "Speaker Perangkat",
        kind = AudioOutputKind.SPEAKER,
        isActive = true,
        isRoutableByExoPlayer = false
    )

    val discovered = mutableListOf<AudioOutputDevice>()
    val seenKeys = HashSet<String>()
    var activeRouteId: String? = null
    var activeRouteKind: AudioOutputKind? = null

    fun isGenericBluetoothName(name: String): Boolean =
        name.isBlank() || name.equals("Headset Bluetooth", ignoreCase = true)

    fun isGenericUsbName(name: String): Boolean =
        name.isBlank() || name.equals("Headset USB", ignoreCase = true)

    mediaRoutes.forEachIndexed { idx, route ->
        if (route.isSystemSelected) {
            activeRouteId = route.routeId
            activeRouteKind = route.kind
        }
        // Only ever emit one built-in speaker entry regardless of OEM/locale naming
        if (route.kind == AudioOutputKind.SPEAKER) {
            if (discovered.none { it.kind == AudioOutputKind.SPEAKER }) {
                seenKeys += "${route.kind.name}:${route.name.lowercase()}"
                discovered += AudioOutputDevice(
                    id = -10_000 - idx,
                    name = route.name,
                    kind = AudioOutputKind.SPEAKER,
                    isActive = route.isSystemSelected,
                    routeId = route.routeId,
                    isRoutableByExoPlayer = false
                )
            }
            return@forEachIndexed
        }
        val key = "${route.kind.name}:${route.name.lowercase()}"
        if (seenKeys.add(key)) {
            discovered += AudioOutputDevice(
                id = -10_000 - idx,
                name = route.name,
                kind = route.kind,
                isActive = route.isSystemSelected,
                routeId = route.routeId,
                isRoutableByExoPlayer = false
            )
        }
    }

    for (dev in audioDevices) {
        // 1. Built-in speaker: always merge into the single speaker entry so it is directly routable
        if (dev.kind == AudioOutputKind.SPEAKER) {
            val speakerIdx = discovered.indexOfFirst { it.kind == AudioOutputKind.SPEAKER }
            if (speakerIdx >= 0) {
                if (!discovered[speakerIdx].isRoutableByExoPlayer) {
                    discovered[speakerIdx] = discovered[speakerIdx].copy(
                        id = dev.id,
                        isRoutableByExoPlayer = true
                    )
                }
            } else {
                discovered += AudioOutputDevice(
                    id = dev.id,
                    name = dev.name,
                    kind = AudioOutputKind.SPEAKER,
                    isActive = false,
                    isRoutableByExoPlayer = true
                )
            }
            continue
        }

        val dedupeKey = "${dev.kind.name}:${dev.name.lowercase()}"
        val exactIdx = discovered.indexOfFirst {
            it.kind == dev.kind && it.name.equals(dev.name, ignoreCase = true)
        }
        if (exactIdx >= 0) {
            if (!discovered[exactIdx].isRoutableByExoPlayer) {
                discovered[exactIdx] = discovered[exactIdx].copy(
                    id = dev.id,
                    isRoutableByExoPlayer = true
                )
            }
            seenKeys += dedupeKey
            continue
        }

        // 2. Bluetooth alias deduplication:
        // AudioManager often exposes the hardware product name (e.g. "Baseus Bass BP1 Pro")
        // while MediaRouter2 exposes the user's custom Bluetooth alias (e.g. "Hedset ku").
        // Bind the real ExoPlayer deviceId to the matching unbound Bluetooth MediaRoute2 entry
        // so one physical headset never appears twice!
        if (dev.kind == AudioOutputKind.BLUETOOTH) {
            val unboundBtIdx = discovered.indexOfFirst {
                it.kind == AudioOutputKind.BLUETOOTH &&
                    !it.isRoutableByExoPlayer &&
                    activeRouteId != null &&
                    it.routeId == activeRouteId
            }.takeIf { it >= 0 } ?: discovered.indexOfFirst {
                it.kind == AudioOutputKind.BLUETOOTH && !it.isRoutableByExoPlayer
            }.takeIf { idx ->
                idx >= 0 && discovered.count { it.kind == AudioOutputKind.BLUETOOTH && !it.isRoutableByExoPlayer } == 1
            }

            if (unboundBtIdx != null) {
                val existing = discovered[unboundBtIdx]
                val preferredName = if (isGenericBluetoothName(existing.name) && !isGenericBluetoothName(dev.name)) {
                    dev.name
                } else {
                    existing.name
                }
                discovered[unboundBtIdx] = existing.copy(
                    id = dev.id,
                    name = preferredName,
                    isRoutableByExoPlayer = true
                )
                seenKeys += dedupeKey
                continue
            }

            // Skip secondary generic Bluetooth profile (e.g. BLE companion) if a routable BT device is already present
            if (isGenericBluetoothName(dev.name) &&
                discovered.any { it.kind == AudioOutputKind.BLUETOOTH && it.isRoutableByExoPlayer }
            ) {
                continue
            }
        }

        // 3. Wired / USB headset alias merge when MediaRouter2 and AudioManager report different labels
        if (dev.kind == AudioOutputKind.WIRED_HEADSET || dev.kind == AudioOutputKind.USB_AUDIO) {
            val unboundIdx = discovered.indexOfFirst {
                it.kind == dev.kind && !it.isRoutableByExoPlayer && activeRouteId != null && it.routeId == activeRouteId
            }.takeIf { it >= 0 } ?: discovered.indexOfFirst {
                it.kind == dev.kind && !it.isRoutableByExoPlayer
            }.takeIf { idx ->
                idx >= 0 && discovered.count { it.kind == dev.kind && !it.isRoutableByExoPlayer } == 1
            }
            if (unboundIdx != null) {
                val existing = discovered[unboundIdx]
                val preferredName = if (dev.kind == AudioOutputKind.USB_AUDIO &&
                    isGenericUsbName(existing.name) &&
                    !isGenericUsbName(dev.name)
                ) {
                    dev.name
                } else {
                    existing.name
                }
                discovered[unboundIdx] = existing.copy(
                    id = dev.id,
                    name = preferredName,
                    isRoutableByExoPlayer = true
                )
                seenKeys += dedupeKey
                continue
            }
        }

        if (seenKeys.add(dedupeKey)) {
            discovered += AudioOutputDevice(
                id = dev.id,
                name = dev.name,
                kind = dev.kind,
                isActive = false,
                isRoutableByExoPlayer = true
            )
        }
    }

    if (discovered.none { it.kind == AudioOutputKind.SPEAKER }) {
        discovered += fallbackSpeaker.copy(isActive = false)
    }

    val preferredMatch = preferredAudioDeviceId
        ?.takeIf { it > 0 }
        ?.let { targetId ->
            discovered.firstOrNull { it.isRoutableByExoPlayer && it.id == targetId }
        }

    val active = preferredMatch
        ?: discovered.firstOrNull { activeRouteId != null && it.routeId == activeRouteId }
        ?: discovered.firstOrNull { activeRouteKind != null && it.kind == activeRouteKind && it.isRoutableByExoPlayer }
        ?: discovered.firstOrNull { activeRouteKind != null && it.kind == activeRouteKind }
        ?: discovered.firstOrNull { it.kind == AudioOutputKind.BLUETOOTH }
        ?: discovered.firstOrNull { it.kind == AudioOutputKind.USB_AUDIO }
        ?: discovered.firstOrNull { it.kind == AudioOutputKind.WIRED_HEADSET }
        ?: discovered.firstOrNull { it.kind == AudioOutputKind.SPEAKER }
        ?: fallbackSpeaker

    val sorted = discovered
        .map {
            it.copy(
                isActive = it.id == active.id && it.kind == active.kind && it.name == active.name
            )
        }
        .sortedWith(
            compareByDescending<AudioOutputDevice> { it.isActive }
                .thenByDescending { it.isRoutableByExoPlayer }
                .thenBy { it.kind.ordinal }
        )

    return AudioOutputState(
        activeDevice = active.copy(isActive = true),
        connectedDevices = sorted
    )
}

internal fun readAudioOutputState(
    audioManager: AudioManager?,
    context: Context? = null,
    preferredAudioDeviceId: Int? = null
): AudioOutputState {
    val mediaRoutes = mutableListOf<DiscoveredMediaRoute>()
    if (context != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        runCatching {
            val router = MediaRouter2.getInstance(context)
            val selectedIds = router.systemController.selectedRoutes.map { it.id }.toSet()
            router.routes.forEach { route ->
                val kind = classifyMediaRouteType(route.type) ?: return@forEach
                val label = resolveDisplayNameForOutput(kind, route.name?.toString())
                mediaRoutes += DiscoveredMediaRoute(
                    routeId = route.id,
                    name = label,
                    kind = kind,
                    isSystemSelected = route.id in selectedIds
                )
            }
        }
    }

    val audioDevices = mutableListOf<DiscoveredAudioDevice>()
    if (audioManager != null) {
        val rawDevices = runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        }.getOrDefault(emptyArray())

        for (dev in rawDevices) {
            val kind = classifyAudioDeviceType(dev.type) ?: continue
            val label = resolveDisplayNameForOutput(kind, dev.productName?.toString())
            audioDevices += DiscoveredAudioDevice(
                id = dev.id,
                name = label,
                kind = kind
            )
        }
    }

    return resolveAudioOutputState(
        mediaRoutes = mediaRoutes,
        audioDevices = audioDevices,
        preferredAudioDeviceId = preferredAudioDeviceId
    )
}


@Composable
internal fun rememberAudioOutputState(preferredAudioDeviceId: Int? = null): AudioOutputState {
    val context = LocalContext.current
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    var state by remember(audioManager, context, preferredAudioDeviceId) {
        mutableStateOf(readAudioOutputState(audioManager, context, preferredAudioDeviceId))
    }

    DisposableEffect(audioManager, context, preferredAudioDeviceId) {
        val handler = Handler(Looper.getMainLooper())
        val mainExecutor = Executor { handler.post(it) }
        val refresh = { state = readAudioOutputState(audioManager, context, preferredAudioDeviceId) }

        val deviceCallback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = refresh()
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = refresh()
        }
        if (audioManager != null) {
            runCatching { audioManager.registerAudioDeviceCallback(deviceCallback, handler) }
        }

        var routeCallback: MediaRouter2.RouteCallback? = null
        var transferCallback: MediaRouter2.TransferCallback? = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val router = MediaRouter2.getInstance(context)
                val rCb = object : MediaRouter2.RouteCallback() {
                    override fun onRoutesAdded(routes: MutableList<MediaRoute2Info>) = refresh()
                    override fun onRoutesRemoved(routes: MutableList<MediaRoute2Info>) = refresh()
                    override fun onRoutesChanged(routes: MutableList<MediaRoute2Info>) = refresh()
                }
                val tCb = object : MediaRouter2.TransferCallback() {
                    override fun onTransfer(
                        oldController: MediaRouter2.RoutingController,
                        newController: MediaRouter2.RoutingController
                    ) = refresh()

                    override fun onStop(controller: MediaRouter2.RoutingController) = refresh()
                }
                val pref = android.media.RouteDiscoveryPreference.Builder(
                    listOf(MediaRoute2Info.FEATURE_LIVE_AUDIO),
                    false
                ).build()
                router.registerRouteCallback(mainExecutor, rCb, pref)
                router.registerTransferCallback(mainExecutor, tCb)
                routeCallback = rCb
                transferCallback = tCb
            }
        }
        refresh()
        onDispose {
            if (audioManager != null) {
                runCatching { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching {
                    val router = MediaRouter2.getInstance(context)
                    routeCallback?.let { router.unregisterRouteCallback(it) }
                    transferCallback?.let { router.unregisterTransferCallback(it) }
                }
            }
        }
    }
    return state
}

private fun localizedOutputDeviceName(
    device: AudioOutputDevice,
    strings: YonsoundStrings
): String = when (device.kind) {
    AudioOutputKind.SPEAKER -> strings.deviceSpeaker
    AudioOutputKind.WIRED_HEADSET -> strings.t("Headset Kabel", "Wired Headset")
    AudioOutputKind.USB_AUDIO -> if (device.name.equals("Headset USB", ignoreCase = true)) {
        strings.t("Headset USB", "USB Audio")
    } else {
        device.name
    }
    AudioOutputKind.BLUETOOTH -> if (device.name.equals("Headset Bluetooth", ignoreCase = true)) {
        strings.t("Headset Bluetooth", "Bluetooth")
    } else {
        device.name
    }
}

@Composable
internal fun AudioOutputControlCard(
    currentTrack: TrackItem? = null,
    preferredAudioDeviceId: Int? = null,
    onSelectPreferredAudioDevice: (Int?) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val strings = LocalYonsoundStrings.current
    val outputState = rememberAudioOutputState(preferredAudioDeviceId)
    val palette = rememberGlassPalette()
    var showOutputPopup by remember { mutableStateOf(false) }
    val active = outputState.activeDevice
    val isExternal = active.kind != AudioOutputKind.SPEAKER

    val cardInteraction = remember { MutableInteractionSource() }
    PastelClickableSurface(
        onClick = { showOutputPopup = true },
        interactionSource = cardInteraction,
        shape = RoundedCornerShape(18.dp),
        color = palette.fillBase,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(0.9.dp, palette.borderColor),
        pressedScale = 0.975f,
        hapticOnTap = true,
        contentAlignment = Alignment.CenterStart,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(
                        if (isExternal) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant
                    ),
                contentAlignment = Alignment.Center
            ) {
                PressableDualStateIcon(
                    icon = active.kind.dualIcon(),
                    active = isExternal || showOutputPopup,
                    interactionSource = cardInteraction,
                    contentDescription = null,
                    tint = if (isExternal) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = strings.audioOutput,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = localizedOutputDeviceName(active, strings),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isExternal) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.88f))
                    .padding(horizontal = 11.dp, vertical = 5.dp)
            ) {
                Text(
                    text = strings.t("Pindah", "Switch"),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }

    if (showOutputPopup) {
        AudioOutputDialog(
            outputState = outputState,
            currentTrack = currentTrack,
            preferredAudioDeviceId = preferredAudioDeviceId,
            onSelectPreferredAudioDevice = onSelectPreferredAudioDevice,
            onDismiss = { showOutputPopup = false }
        )
    }
}

/**
 * Custom YonSound Solid Pastel Blue Mist Audio Output Switcher popup:
 * - Single clean popup (zero overlapping Android SystemUI output switcher popups)
 * - Active device card with live interactive STREAM_MUSIC volume slider
 * - Tappable deduplicated device list routed directly via ExoPlayer.setPreferredAudioDevice
 */
@Composable
internal fun AudioOutputDialog(
    outputState: AudioOutputState,
    currentTrack: TrackItem? = null,
    preferredAudioDeviceId: Int? = null,
    onSelectPreferredAudioDevice: (Int?) -> Unit = {},
    onDismiss: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val palette = rememberGlassPalette()
    val maxDialogHeight = (LocalConfiguration.current.screenHeightDp * 0.72f).dp.coerceIn(320.dp, 580.dp)
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    val maxVol = remember(audioManager) {
        (audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15).coerceAtLeast(1)
    }
    var volumeLevel by remember(audioManager) {
        mutableFloatStateOf(
            ((audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0).toFloat() / maxVol.toFloat())
                .coerceIn(0f, 1f)
        )
    }
    var lastVolumeStep by remember { mutableIntStateOf((volumeLevel * maxVol).roundToInt()) }

    // Keep live volume slider synchronized with hardware volume buttons
    DisposableEffect(context, audioManager) {
        if (audioManager == null) return@DisposableEffect onDispose {}
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                lastVolumeStep = cur
                volumeLevel = (cur.toFloat() / maxVol.toFloat()).coerceIn(0f, 1f)
            }
        }
        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(receiver, filter)
            }
        }
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    YonsoundGlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxDialogHeight)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (currentTrack != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TrackArtwork(
                        url = currentTrack.thumbnailUrl,
                        contentDescription = currentTrack.title,
                        modifier = Modifier.size(40.dp),
                        cornerRadius = 10.dp,
                        smartCenterSquare = true
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = currentTrack.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = currentTrack.artist,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = strings.audioOutput,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnimatedDualStateIcon(
                        icon = YonsoundIcons.Dual.AudioControls,
                        active = true,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp)
                    )
                    Text(
                        text = strings.audioOutput,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Active Device + Interactive Blue Mist Volume Bar
            val activeDevice = outputState.activeDevice
            val isManualPreferred = preferredAudioDeviceId != null &&
                activeDevice.isRoutableByExoPlayer &&
                activeDevice.id == preferredAudioDeviceId

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlass(
                        shape = RoundedCornerShape(20.dp),
                        tintedAccent = MaterialTheme.colorScheme.primary,
                        borderWidth = 1.dp
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedDualStateIcon(
                            icon = activeDevice.kind.dualIcon(),
                            active = true,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = localizedOutputDeviceName(activeDevice, strings),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isManualPreferred) {
                                "${strings.activeDevice} · ${strings.t("Manual", "Manual")}"
                            } else {
                                strings.activeDevice
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Text(
                        text = "${(volumeLevel * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Slider(
                    value = volumeLevel,
                    onValueChange = { fraction ->
                        volumeLevel = fraction.coerceIn(0f, 1f)
                        val step = (volumeLevel * maxVol).roundToInt().coerceIn(0, maxVol)
                        if (step != lastVolumeStep) {
                            lastVolumeStep = step
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            runCatching {
                                audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0)
                            }
                        }
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Device List (100% direct ExoPlayer.setPreferredAudioDevice routing — no OS switcher popup)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = strings.t("Perangkat", "Devices"),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (preferredAudioDeviceId != null) {
                    PastelClickableSurface(
                        onClick = { onSelectPreferredAudioDevice(null) },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        pressedScale = 0.94f,
                        hapticOnTap = true
                    ) {
                        Text(
                            text = strings.autoOutput,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlass(shape = RoundedCornerShape(18.dp), borderWidth = 0.9.dp)
            ) {
                outputState.connectedDevices.forEachIndexed { idx, device ->
                    val isSelected = device.isActive
                    val canRouteDirectly = device.isRoutableByExoPlayer && device.id > 0
                    val rowBg by animateColorAsState(
                        targetValue = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.62f)
                        } else {
                            Color.Transparent
                        },
                        animationSpec = tween(200),
                        label = "audio_dev_bg_$idx"
                    )
                    val rowInteraction = remember { MutableInteractionSource() }
                    PastelClickableSurface(
                        onClick = {
                            if (!isSelected && canRouteDirectly) {
                                onSelectPreferredAudioDevice(device.id)
                            }
                        },
                        interactionSource = rowInteraction,
                        enabled = isSelected || canRouteDirectly,
                        shape = RoundedCornerShape(0.dp),
                        color = rowBg,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        pressedScale = 0.985f,
                        hapticOnTap = canRouteDirectly,
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 13.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(11.dp)
                        ) {
                            PressableDualStateIcon(
                                icon = device.kind.dualIcon(),
                                active = isSelected,
                                interactionSource = rowInteraction,
                                contentDescription = null,
                                tint = when {
                                    isSelected -> MaterialTheme.colorScheme.primary
                                    canRouteDirectly -> MaterialTheme.colorScheme.onSurfaceVariant
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                },
                                modifier = Modifier.size(19.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = localizedOutputDeviceName(device, strings),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected || canRouteDirectly) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val sub = when {
                                    isSelected -> strings.activeDevice
                                    !canRouteDirectly -> strings.t("Sambungkan di Bluetooth", "Connect in Bluetooth")
                                    else -> null
                                }
                                if (sub != null) {
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (isSelected) {
                                AnimatedDualStateIcon(
                                    icon = YonsoundIcons.Dual.Check,
                                    active = true,
                                    contentDescription = strings.activeDevice,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    if (idx < outputState.connectedDevices.lastIndex) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                    }
                }
            }

            // Footer Actions: Bluetooth & Done
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val btInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = {
                        onDismiss()
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    },
                    interactionSource = btInteraction,
                    shape = CircleShape,
                    color = palette.fillBase,
                    contentColor = MaterialTheme.colorScheme.primary,
                    border = BorderStroke(0.9.dp, palette.borderColor),
                    pressedScale = 0.95f,
                    hapticOnTap = true,
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.Bluetooth,
                            active = activeDevice.kind == AudioOutputKind.BLUETOOTH,
                            interactionSource = btInteraction,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = strings.t("Bluetooth", "Bluetooth"),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                PastelClickableSurface(
                    onClick = onDismiss,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    pressedScale = 0.94f,
                    hapticOnTap = true
                ) {
                    Text(
                        text = strings.done,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}
