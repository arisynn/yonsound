package com.yonsound.app.ui.components

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.engine.playback.YonsoundMediaService

internal const val PLAYBACK_NOTIFICATION_CHANNEL_ID = YonsoundMediaService.PLAYBACK_NOTIFICATION_CHANNEL_ID
private const val UI_PREFS_NAME = "yonsound_ui_prefs"
private const val KEY_NOTIF_PERM_REQUESTED = "post_notifications_requested_v1"
private const val KEY_NOTIF_REMINDER_SHOWN = "post_notifications_reminder_shown_v1"

internal data class MediaNotificationStatus(
    val appNotificationsEnabled: Boolean,
    val playbackChannelBlocked: Boolean,
    val needsRuntimePermission: Boolean
) {
    val isBlocked: Boolean
        get() = !appNotificationsEnabled || playbackChannelBlocked || needsRuntimePermission
}

internal fun checkMediaNotificationStatus(context: Context): MediaNotificationStatus {
    val appEnabled = runCatching {
        NotificationManagerCompat.from(context).areNotificationsEnabled()
    }.getOrDefault(true)

    val needsRuntimePermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) != PackageManager.PERMISSION_GRANTED
    } else {
        false
    }

    val channelBlocked = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        runCatching {
            val nm = context.getSystemService(NotificationManager::class.java)
            val channel = nm?.getNotificationChannel(PLAYBACK_NOTIFICATION_CHANNEL_ID)
            channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE
        }.getOrDefault(false)
    } else {
        false
    }

    return MediaNotificationStatus(
        appNotificationsEnabled = appEnabled,
        playbackChannelBlocked = channelBlocked,
        needsRuntimePermission = needsRuntimePermission
    )
}

internal fun hasRequestedMediaNotificationPermission(context: Context): Boolean =
    context.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)
        .getBoolean(KEY_NOTIF_PERM_REQUESTED, false)

internal fun markMediaNotificationPermissionRequested(context: Context) {
    context.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KEY_NOTIF_PERM_REQUESTED, true)
        .apply()
}

internal fun hasShownMediaNotificationReminder(context: Context): Boolean =
    context.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)
        .getBoolean(KEY_NOTIF_REMINDER_SHOWN, false)

internal fun markMediaNotificationReminderShown(context: Context) {
    context.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KEY_NOTIF_REMINDER_SHOWN, true)
        .apply()
}

internal fun openMediaNotificationSettings(context: Context) {
    val status = checkMediaNotificationStatus(context)
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        if (status.appNotificationsEnabled && status.playbackChannelBlocked) {
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                putExtra(Settings.EXTRA_CHANNEL_ID, PLAYBACK_NOTIFICATION_CHANNEL_ID)
            }
        } else {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        }
    } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
        }
    }.apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    val opened = runCatching { context.startActivity(intent); true }.getOrDefault(false)
    if (!opened) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }
    }
}

@Composable
internal fun MediaNotificationStatusBanner(
    status: MediaNotificationStatus,
    onActionClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!status.isBlocked) return
    val strings = LocalYonsoundStrings.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.52f),
        border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = YonsoundIcons.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = strings.t(
                        "Notifikasi kontrol media nonaktif",
                        "Media playback controls are off"
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = strings.t(
                    "Aktifkan izin notifikasi agar kontrol pemutar musik tampil di panel notifikasi, layar kunci, dan Control Center.",
                    "Enable notification permission so playback controls appear in the notification shade, lock screen, and Control Center."
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FilledTonalButton(
                onClick = onActionClick,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    text = strings.t("Aktifkan Notifikasi Media", "Enable Media Controls"),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
