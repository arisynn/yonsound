package com.yonsound.app.session

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.pressBounceClickable
import com.yonsound.app.ui.theme.pressBounceScale
import kotlinx.coroutines.delay
import java.util.Locale

private val ActiveStatusGreen = Color(0xFF34A853)

/**
 * Liquid-glass bottom sheet content for YonSound Sesi (Listen Together).
 */
@Composable
internal fun SesiSheetContent(
    state: SesiState,
    initialDisplayName: String,
    isCurrentTrackLocalOnly: Boolean = false,
    onSaveDisplayName: (String) -> Unit,
    onStartSession: (displayName: String) -> Unit,
    onJoinSession: (codeOrLink: String, displayName: String) -> Unit,
    onLeaveOrCloseSession: () -> Unit,
    onDismiss: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val strings = LocalYonsoundStrings.current
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    var displayNameDraft by rememberSaveable(initialDisplayName) {
        mutableStateOf(sanitizeDisplayName(initialDisplayName))
    }
    var showManualJoin by rememberSaveable { mutableStateOf(false) }
    var joinCodeDraft by rememberSaveable { mutableStateOf("") }
    var linkCopied by remember { mutableStateOf(false) }

    LaunchedEffect(linkCopied) {
        if (linkCopied) {
            delay(2_000L)
            linkCopied = false
        }
    }

    val effectiveDisplayName = sanitizeDisplayName(displayNameDraft).ifBlank {
        if (strings.isIndonesian) "Pendengar" else "Listener"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = YonsoundIcons.Headphones,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(21.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.t("Sesi", "Session"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (state.isActive) {
                        strings.t("Dengar bersama", "Listening together")
                    } else {
                        strings.t("Dengar bareng teman", "Listen with friends")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = YonsoundIcons.Close,
                    contentDescription = strings.close,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Error banner (if any)
        AnimatedVisibility(
            visible = !state.errorMessage.isNullOrBlank(),
            enter = expandVertically(tween(180)) + fadeIn(tween(160)),
            exit = shrinkVertically(tween(150)) + fadeOut(tween(120))
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = YonsoundIcons.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = state.errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (!state.isActive) {
            // Joining progress banner (shown clearly when opening via join link or manual code)
            AnimatedVisibility(
                visible = state.isBusy && state.busyAction == SesiBusyAction.JOINING,
                enter = expandVertically(tween(180)) + fadeIn(tween(160)),
                exit = shrinkVertically(tween(150)) + fadeOut(tween(120))
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = strings.t("Menghubungkan ke sesi…", "Joining session…"),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            // Display Name input (100% local)
            OutlinedTextField(
                value = displayNameDraft,
                onValueChange = { raw ->
                    val next = raw.take(32)
                    displayNameDraft = next
                },
                label = {
                    Text(strings.t("Nama tampilan", "Display name"))
                },
                supportingText = {
                    Text(strings.t("Tersimpan lokal", "Saved locally"))
                },
                leadingIcon = {
                    Icon(
                        imageVector = YonsoundIcons.Person,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                },
                singleLine = true,
                enabled = !state.isBusy,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        onSaveDisplayName(sanitizeDisplayName(displayNameDraft))
                        focusManager.clearFocus()
                    }
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )

            // Local-only track notice
            if (isCurrentTrackLocalOnly) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = YonsoundIcons.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .size(16.dp)
                        )
                        Text(
                            text = strings.t(
                                "Lagu lokal tidak bisa dibagikan. Putar lagu streaming.",
                                "Local tracks can't be shared. Play a streaming track."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 17.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Primary Start Session button
            val startInteraction = remember { MutableInteractionSource() }
            Button(
                onClick = {
                    focusManager.clearFocus()
                    onSaveDisplayName(effectiveDisplayName)
                    onStartSession(effectiveDisplayName)
                },
                enabled = !state.isBusy,
                shape = RoundedCornerShape(999.dp),
                interactionSource = startInteraction,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .pressBounceScale(startInteraction, pressedScale = 0.97f)
            ) {
                if (state.isBusy && state.busyAction == SesiBusyAction.CREATING) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    text = if (state.isBusy && state.busyAction == SesiBusyAction.CREATING) {
                        strings.t("Membuat Sesi…", "Starting…")
                    } else {
                        strings.t("Mulai Sesi", "Start Session")
                    },
                    fontWeight = FontWeight.SemiBold
                )
            }

            // Subtle collapsible manual join toggle (collapsed by default)
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .pressBounceClickable(
                            shape = RoundedCornerShape(999.dp),
                            onClick = { showManualJoin = !showManualJoin }
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = strings.t("Gabung pakai kode", "Join with code"),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        imageVector = if (showManualJoin) YonsoundIcons.ChevronUp else YonsoundIcons.ChevronDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            AnimatedVisibility(
                visible = showManualJoin,
                enter = expandVertically(
                    spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
                ) + fadeIn(tween(200)),
                exit = shrinkVertically(
                    tween(180, easing = YonsoundMotion.EmphasizedAccelerate)
                ) + fadeOut(tween(150))
            ) {
                val extractedCode = extractSessionCode(joinCodeDraft)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = joinCodeDraft,
                        onValueChange = { raw ->
                            val fromLink = if (raw.contains("/join/", ignoreCase = true)) {
                                extractSessionCode(raw)
                            } else {
                                null
                            }
                            joinCodeDraft = fromLink
                                ?: raw.uppercase(Locale.ROOT)
                                    .filter { it.isLetterOrDigit() }
                                    .take(6)
                        },
                        label = { Text(strings.t("Kode 6 karakter", "6-character code")) },
                        placeholder = { Text("ABC123") },
                        singleLine = true,
                        enabled = !state.isBusy,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Characters,
                            imeAction = ImeAction.Go
                        ),
                        keyboardActions = KeyboardActions(
                            onGo = {
                                if (extractedCode != null && !state.isBusy) {
                                    focusManager.clearFocus()
                                    onSaveDisplayName(effectiveDisplayName)
                                    onJoinSession(extractedCode, effectiveDisplayName)
                                }
                            }
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(
                        onClick = {
                            if (extractedCode != null) {
                                focusManager.clearFocus()
                                onSaveDisplayName(effectiveDisplayName)
                                onJoinSession(extractedCode, effectiveDisplayName)
                            }
                        },
                        enabled = !state.isBusy && extractedCode != null,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.height(50.dp)
                    ) {
                        Text(
                            text = strings.t("Gabung", "Join"),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        } else {
            // Active session view
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = ActiveStatusGreen.copy(alpha = 0.14f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (state.isConnected) ActiveStatusGreen else Color(0xFFE09F3E)
                                )
                        )
                        Text(
                            text = if (state.isConnected) {
                                strings.t(
                                    "${state.participants.size.coerceAtLeast(1)} terhubung",
                                    "${state.participants.size.coerceAtLeast(1)} connected"
                                )
                            } else {
                                strings.t("Menyambungkan...", "Connecting...")
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (state.isHost) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    }
                ) {
                    Text(
                        text = if (state.isHost) {
                            strings.t("Host", "Host")
                        } else {
                            strings.t("Pendengar", "Listener")
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (state.isHost) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            // Code & Invite Link card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlass(shape = RoundedCornerShape(18.dp))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = strings.t("Kode Sesi", "Session Code"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = state.code.chunked(1).joinToString(" "),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 3.sp,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = YonsoundIcons.Link,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "yonsound.my.id/join/${state.code}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Share & Copy Link side-by-side (system share sheet so user chooses any app)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val shareInteraction = remember { MutableInteractionSource() }
                Button(
                    onClick = {
                        shareSessionLink(
                            context = context,
                            message = strings.t(
                                "Gabung sesi musikku di YonSound: ${state.joinUrl}",
                                "Join my music session on YonSound: ${state.joinUrl}"
                            ),
                            chooserTitle = strings.t("Bagikan tautan Sesi", "Share Session link")
                        )
                    },
                    shape = RoundedCornerShape(999.dp),
                    interactionSource = shareInteraction,
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .pressBounceScale(shareInteraction, pressedScale = 0.96f)
                ) {
                    Icon(
                        imageVector = YonsoundIcons.Share,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = strings.t("Bagikan", "Share"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                val copyInteraction = remember { MutableInteractionSource() }
                OutlinedButton(
                    onClick = {
                        copyTextToClipboard(
                            context = context,
                            label = "YonSound Sesi",
                            text = state.joinUrl
                        )
                        linkCopied = true
                    },
                    shape = RoundedCornerShape(999.dp),
                    interactionSource = copyInteraction,
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .pressBounceScale(copyInteraction, pressedScale = 0.96f)
                ) {
                    Icon(
                        imageVector = if (linkCopied) YonsoundIcons.Check else YonsoundIcons.Copy,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = if (linkCopied) {
                            strings.t("Tersalin!", "Copied!")
                        } else {
                            strings.t("Salin Link", "Copy Link")
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Participants list
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = strings.t("Peserta", "Participants"),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val entries = state.participants.ifEmpty {
                        listOf(
                            SesiParticipant(
                                id = state.myParticipantId.ifBlank { "me" },
                                name = effectiveDisplayName,
                                isHost = state.isHost,
                                lastSeenMs = System.currentTimeMillis()
                            )
                        )
                    }
                    entries.forEach { participant ->
                        ParticipantRow(
                            participant = participant,
                            isMe = participant.id == state.myParticipantId && state.myParticipantId.isNotBlank()
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            // Close / Leave Session button
            val leaveInteraction = remember { MutableInteractionSource() }
            TextButton(
                onClick = onLeaveOrCloseSession,
                enabled = !state.isBusy,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
                interactionSource = leaveInteraction,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .pressBounceScale(leaveInteraction, pressedScale = 0.97f)
            ) {
                Text(
                    text = if (state.isHost) {
                        strings.t("Tutup Sesi", "Close Session")
                    } else {
                        strings.t("Keluar Sesi", "Leave Session")
                    },
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun ParticipantRow(
    participant: SesiParticipant,
    isMe: Boolean
) {
    val strings = LocalYonsoundStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(
                    if (participant.isHost) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = participantInitials(participant.name),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (participant.isHost) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                }
            )
        }
        Text(
            text = if (isMe) {
                "${participant.name} (${strings.t("Anda", "You")})"
            } else {
                participant.name
            },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (participant.isHost) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
            ) {
                Text(
                    text = "Host",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}

private fun participantInitials(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    return when {
        parts.isEmpty() -> "Y"
        parts.size == 1 -> parts[0].take(2).uppercase(Locale.ROOT)
        else -> "${parts[0].first()}${parts[1].first()}".uppercase(Locale.ROOT)
    }
}

private fun shareSessionLink(
    context: Context,
    message: String,
    chooserTitle: String
) {
    val baseIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, message)
    }
    val chooser = Intent.createChooser(baseIntent, chooserTitle)
    runCatching { context.startActivity(chooser) }
}

private fun copyTextToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
