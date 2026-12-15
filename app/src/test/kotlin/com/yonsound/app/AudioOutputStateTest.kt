package com.yonsound.app

import com.yonsound.app.audio.AudioOutputKind
import com.yonsound.app.audio.DiscoveredAudioDevice
import com.yonsound.app.audio.DiscoveredMediaRoute
import com.yonsound.app.audio.readAudioOutputState
import com.yonsound.app.audio.resolveAudioOutputState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioOutputStateTest {

    @Test
    fun preferredAudioDeviceIdOverridesSystemActiveRouteCleanly() {
        val routes = listOf(
            DiscoveredMediaRoute(
                routeId = "bt-buds",
                name = "Galaxy Buds2",
                kind = AudioOutputKind.BLUETOOTH,
                isSystemSelected = true
            ),
            DiscoveredMediaRoute(
                routeId = "builtin-speaker",
                name = "Speaker Perangkat",
                kind = AudioOutputKind.SPEAKER,
                isSystemSelected = false
            )
        )
        val devices = listOf(
            DiscoveredAudioDevice(id = 99, name = "Galaxy Buds2", kind = AudioOutputKind.BLUETOOTH),
            DiscoveredAudioDevice(id = 42, name = "Speaker Perangkat", kind = AudioOutputKind.SPEAKER)
        )

        // Default (null preferred): follows system-selected Bluetooth headset
        val defaultState = resolveAudioOutputState(routes, devices, preferredAudioDeviceId = null)
        assertEquals(99, defaultState.activeDevice.id)
        assertEquals("Galaxy Buds2", defaultState.activeDevice.name)
        assertTrue(defaultState.activeDevice.isRoutableByExoPlayer)
        assertEquals(2, defaultState.connectedDevices.size)
        assertTrue(defaultState.connectedDevices.first { it.id == 99 }.isActive)
        assertFalse(defaultState.connectedDevices.first { it.id == 42 }.isActive)

        // Manual override to Speaker (id = 42): Speaker becomes active and sorted first
        val overriddenState = resolveAudioOutputState(routes, devices, preferredAudioDeviceId = 42)
        assertEquals(42, overriddenState.activeDevice.id)
        assertEquals(AudioOutputKind.SPEAKER, overriddenState.activeDevice.kind)
        assertTrue(overriddenState.activeDevice.isActive)
        assertTrue(overriddenState.activeDevice.isRoutableByExoPlayer)
        assertEquals(42, overriddenState.connectedDevices.first().id)
        assertTrue(overriddenState.connectedDevices.first { it.id == 42 }.isActive)
        assertFalse(overriddenState.connectedDevices.first { it.id == 99 }.isActive)
    }

    @Test
    fun absentPreferredAudioDeviceFallsBackCleanlyToSystemRoute() {
        val routes = listOf(
            DiscoveredMediaRoute(
                routeId = "builtin-speaker",
                name = "Speaker Perangkat",
                kind = AudioOutputKind.SPEAKER,
                isSystemSelected = true
            )
        )
        val devices = listOf(
            DiscoveredAudioDevice(id = 42, name = "Speaker Perangkat", kind = AudioOutputKind.SPEAKER)
        )

        // Previously selected Bluetooth device (id = 99) is now disconnected
        val state = resolveAudioOutputState(routes, devices, preferredAudioDeviceId = 99)
        assertEquals(42, state.activeDevice.id)
        assertEquals("Speaker Perangkat", state.activeDevice.name)
        assertTrue(state.activeDevice.isActive)
        assertEquals(1, state.connectedDevices.size)
    }

    @Test
    fun inactiveSecondaryBluetoothRouteRemainsNonRoutableByExoPlayer() {
        val routes = listOf(
            DiscoveredMediaRoute(
                routeId = "bt-primary",
                name = "Galaxy Buds2",
                kind = AudioOutputKind.BLUETOOTH,
                isSystemSelected = true
            ),
            DiscoveredMediaRoute(
                routeId = "bt-secondary",
                name = "Sony WH-1000XM5",
                kind = AudioOutputKind.BLUETOOTH,
                isSystemSelected = false
            ),
            DiscoveredMediaRoute(
                routeId = "builtin-speaker",
                name = "Speaker Perangkat",
                kind = AudioOutputKind.SPEAKER,
                isSystemSelected = false
            )
        )
        // OS only exposes active A2DP headset + speaker in GET_DEVICES_OUTPUTS
        val devices = listOf(
            DiscoveredAudioDevice(id = 77, name = "Galaxy Buds2", kind = AudioOutputKind.BLUETOOTH),
            DiscoveredAudioDevice(id = 12, name = "Speaker Perangkat", kind = AudioOutputKind.SPEAKER)
        )

        val state = resolveAudioOutputState(routes, devices, preferredAudioDeviceId = null)
        val primary = state.connectedDevices.first { it.name == "Galaxy Buds2" }
        val secondary = state.connectedDevices.first { it.name == "Sony WH-1000XM5" }
        val speaker = state.connectedDevices.first { it.name == "Speaker Perangkat" }

        assertTrue(primary.isRoutableByExoPlayer)
        assertEquals(77, primary.id)
        assertTrue(speaker.isRoutableByExoPlayer)
        assertEquals(12, speaker.id)

        assertFalse(secondary.isRoutableByExoPlayer)
        assertTrue(secondary.id < 0)
        assertFalse(secondary.isActive)
    }

    @Test
    fun genericBluetoothAudioDeviceBindsRealIdToSelectedMediaRouteWithoutDuplication() {
        val routes = listOf(
            DiscoveredMediaRoute(
                routeId = "bt-1",
                name = "Hedset ku",
                kind = AudioOutputKind.BLUETOOTH,
                isSystemSelected = true
            ),
            DiscoveredMediaRoute(
                routeId = "spk-1",
                name = "Speaker Perangkat",
                kind = AudioOutputKind.SPEAKER,
                isSystemSelected = false
            )
        )
        // Some OEMs return generic/blank productName in AudioDeviceInfo
        val devices = listOf(
            DiscoveredAudioDevice(id = 55, name = "Headset Bluetooth", kind = AudioOutputKind.BLUETOOTH),
            DiscoveredAudioDevice(id = 10, name = "Speaker Perangkat", kind = AudioOutputKind.SPEAKER)
        )

        val state = resolveAudioOutputState(routes, devices, preferredAudioDeviceId = 55)
        assertEquals(2, state.connectedDevices.size)
        assertEquals(55, state.activeDevice.id)
        assertEquals("Hedset ku", state.activeDevice.name)
        assertTrue(state.activeDevice.isRoutableByExoPlayer)
    }

    @Test
    fun bluetoothHardwareNameAndUserAliasMergeIntoSingleRoutableDevice() {
        val routes = listOf(
            DiscoveredMediaRoute(
                routeId = "bt-alias",
                name = "Hedset ku",
                kind = AudioOutputKind.BLUETOOTH,
                isSystemSelected = true
            ),
            DiscoveredMediaRoute(
                routeId = "spk-1",
                name = "Speaker Perangkat",
                kind = AudioOutputKind.SPEAKER,
                isSystemSelected = false
            )
        )
        // AudioManager exposes hardware productName while MediaRouter2 exposes custom Bluetooth alias
        val devices = listOf(
            DiscoveredAudioDevice(id = 88, name = "Baseus Bass BP1 Pro", kind = AudioOutputKind.BLUETOOTH),
            DiscoveredAudioDevice(id = 10, name = "Speaker Perangkat", kind = AudioOutputKind.SPEAKER)
        )

        val state = resolveAudioOutputState(routes, devices, preferredAudioDeviceId = null)
        assertEquals(2, state.connectedDevices.size)
        val btDevices = state.connectedDevices.filter { it.kind == AudioOutputKind.BLUETOOTH }
        assertEquals(1, btDevices.size)
        assertEquals(88, btDevices.first().id)
        assertEquals("Hedset ku", btDevices.first().name)
        assertTrue(btDevices.first().isRoutableByExoPlayer)
        assertTrue(btDevices.first().isActive)

        // Switching to built-in Speaker routes directly with AudioManager speaker ID
        val speakerState = resolveAudioOutputState(routes, devices, preferredAudioDeviceId = 10)
        assertEquals(2, speakerState.connectedDevices.size)
        assertEquals(10, speakerState.activeDevice.id)
        assertEquals(AudioOutputKind.SPEAKER, speakerState.activeDevice.kind)
        assertTrue(speakerState.activeDevice.isRoutableByExoPlayer)
        assertEquals(1, speakerState.connectedDevices.count { it.kind == AudioOutputKind.BLUETOOTH })
    }

    @Test
    fun duplicateSpeakerAndSecondaryGenericBluetoothProfileAreDeduplicated() {
        val routes = listOf(
            DiscoveredMediaRoute(
                routeId = "bt-1",
                name = "Hedset ku",
                kind = AudioOutputKind.BLUETOOTH,
                isSystemSelected = false
            ),
            DiscoveredMediaRoute(
                routeId = "spk-route",
                name = "Phone Speaker",
                kind = AudioOutputKind.SPEAKER,
                isSystemSelected = true
            )
        )
        val devices = listOf(
            DiscoveredAudioDevice(id = 61, name = "Baseus Bass BP1 Pro", kind = AudioOutputKind.BLUETOOTH),
            DiscoveredAudioDevice(id = 62, name = "Headset Bluetooth", kind = AudioOutputKind.BLUETOOTH),
            DiscoveredAudioDevice(id = 14, name = "Speaker Perangkat", kind = AudioOutputKind.SPEAKER)
        )

        val state = resolveAudioOutputState(routes, devices, preferredAudioDeviceId = null)
        assertEquals(2, state.connectedDevices.size)
        assertEquals(1, state.connectedDevices.count { it.kind == AudioOutputKind.SPEAKER })
        assertEquals(1, state.connectedDevices.count { it.kind == AudioOutputKind.BLUETOOTH })

        val speaker = state.connectedDevices.first { it.kind == AudioOutputKind.SPEAKER }
        assertEquals(14, speaker.id)
        assertTrue(speaker.isRoutableByExoPlayer)
        assertTrue(speaker.isActive)

        val bt = state.connectedDevices.first { it.kind == AudioOutputKind.BLUETOOTH }
        assertEquals(61, bt.id)
        assertEquals("Hedset ku", bt.name)
        assertTrue(bt.isRoutableByExoPlayer)
    }

    @Test
    fun readAudioOutputStateWithNullManagerAndContextReturnsFallbackSpeaker() {
        val state = readAudioOutputState(audioManager = null, context = null, preferredAudioDeviceId = 123)
        assertEquals("Speaker Perangkat", state.activeDevice.name)
        assertEquals(AudioOutputKind.SPEAKER, state.activeDevice.kind)
        assertTrue(state.activeDevice.isActive)
        assertFalse(state.activeDevice.isRoutableByExoPlayer)
    }
}
