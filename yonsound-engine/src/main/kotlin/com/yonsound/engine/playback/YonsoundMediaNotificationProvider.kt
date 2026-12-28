package com.yonsound.engine.playback

import android.content.Context
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import java.util.concurrent.atomic.AtomicLong

/**
 * Pure-JVM generation gate preventing stale async artwork callbacks from an earlier track
 * or earlier artwork revision from overwriting the active notification on Android 17 / HyperOS.
 */
internal class NotificationUpdateGate {
    private val generation = AtomicLong(0L)

    fun nextGeneration(): Long = generation.incrementAndGet()

    fun isCurrent(token: Long): Boolean = generation.get() == token

    fun invalidate() {
        generation.incrementAndGet()
    }
}

/**
 * Thin [MediaNotification.Provider] wrapper around [DefaultMediaNotificationProvider] that guards
 * async `onNotificationChangedCallback` emissions with [NotificationUpdateGate].
 *
 * Ensures rapid track skips and cold artwork downloads on Android 13–17 / HyperOS never let a
 * slow bitmap callback from Track A clobber Track B's notification card or Hyper Island icon.
 */
@OptIn(UnstableApi::class)
internal class YonsoundMediaNotificationProvider(
    context: Context,
    notificationId: Int,
    channelId: String
) : MediaNotification.Provider {
    private val delegate = DefaultMediaNotificationProvider.Builder(context)
        .setNotificationId(notificationId)
        .setChannelId(channelId)
        .build()

    private val updateGate = NotificationUpdateGate()

    fun invalidatePendingCallbacks() {
        updateGate.invalidate()
    }

    override fun createNotification(
        mediaSession: MediaSession,
        customLayout: ImmutableList<CommandButton>,
        actionFactory: MediaNotification.ActionFactory,
        onNotificationChangedCallback: MediaNotification.Provider.Callback
    ): MediaNotification {
        val token = updateGate.nextGeneration()
        val gatedCallback = MediaNotification.Provider.Callback { updatedNotification ->
            if (updateGate.isCurrent(token)) {
                onNotificationChangedCallback.onNotificationChanged(updatedNotification)
            }
        }
        return delegate.createNotification(mediaSession, customLayout, actionFactory, gatedCallback)
    }

    override fun handleCustomCommand(
        session: MediaSession,
        action: String,
        extras: Bundle
    ): Boolean = delegate.handleCustomCommand(session, action, extras)
}
