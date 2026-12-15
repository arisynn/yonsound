package com.yonsound.app.ui.settings

import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.DualStateIcon
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundGlassDialog
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.app.ui.theme.rememberGlassPalette
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yonsound.engine.api.LocalAudioState
import com.yonsound.engine.api.LocalFolderEntry
import com.yonsound.engine.library.PlaylistFileCodec
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Settings card for opt-in Hybrid Local + Streaming music ("Gabungkan Musik Lokal").
 * Only user-selected SAF folders are scanned — never whole device storage.
 */
@Composable
internal fun LocalMusicSettingsCard(
    localAudioState: LocalAudioState,
    onToggleEnabled: (Boolean) -> Unit,
    onAddFolder: (treeUri: String, displayName: String) -> Unit,
    onRemoveFolder: (treeUri: String) -> Unit,
    onRescan: () -> Unit,
    modifier: Modifier = Modifier,
    embeddedInGroup: Boolean = false
) {
    val context = LocalContext.current
    val palette = rememberGlassPalette()

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val displayName = resolveTreeDisplayName(context, treeUri)
            onAddFolder(treeUri.toString(), displayName)
        }
    }

    val cardContent: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AnimatedDualStateIcon(
                    icon = YonsoundIcons.Dual.FolderMusic,
                    active = localAudioState.enabled,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(19.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Gabungkan Musik Lokal",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    val subtitle = when {
                        localAudioState.isScanning -> "Memindai folder pilihan…"
                        localAudioState.enabled && localAudioState.tracks.isNotEmpty() ->
                            "${localAudioState.tracks.size} lagu · ${localAudioState.folders.size} folder"
                        localAudioState.enabled && localAudioState.folders.isEmpty() ->
                            "Pilih folder musik agar file lokal menyatu"
                        localAudioState.folders.isNotEmpty() ->
                            "Nonaktif · ${localAudioState.folders.size} folder tersimpan"
                        else -> "Hanya memindai folder pilihanmu, bukan seluruh penyimpanan"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (localAudioState.enabled && !localAudioState.isScanning) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = localAudioState.enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.semantics { contentDescription = "Gabungkan Musik Lokal" }
                )
            }

            AnimatedVisibility(
                visible = localAudioState.enabled || localAudioState.folders.isNotEmpty(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "YonSound hanya memindai folder yang kamu pilih (FLAC, MP3, M4A, OPUS, WAV, dll.) agar tidak tercampur rekaman atau audio aplikasi lain. Lagu yang ada di HP otomatis diputar dari lokal tanpa kuota.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (localAudioState.folders.isNotEmpty()) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            localAudioState.folders.forEach { folder ->
                                LocalFolderRow(
                                    folder = folder,
                                    enabled = !localAudioState.isScanning,
                                    onRemove = { onRemoveFolder(folder.treeUri) }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val addFolderInteraction = remember { MutableInteractionSource() }
                        PastelClickableSurface(
                            onClick = { folderPickerLauncher.launch(null) },
                            interactionSource = addFolderInteraction,
                            enabled = !localAudioState.isScanning,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            pressedScale = 0.94f,
                            hapticOnTap = true
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.Add,
                                    interactionSource = addFolderInteraction,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Tambah folder",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        val rescanInteraction = remember { MutableInteractionSource() }
                        PastelClickableSurface(
                            onClick = onRescan,
                            interactionSource = rescanInteraction,
                            enabled = !localAudioState.isScanning && localAudioState.folders.isNotEmpty(),
                            shape = CircleShape,
                            color = palette.fillBase,
                            contentColor = if (localAudioState.folders.isNotEmpty()) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                            },
                            border = BorderStroke(0.85.dp, palette.borderColor),
                            pressedScale = 0.94f,
                            hapticOnTap = true
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (localAudioState.isScanning) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 1.8.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                } else {
                                    PressableDualStateIcon(
                                        icon = YonsoundIcons.Dual.Refresh,
                                        interactionSource = rescanInteraction,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                Text(
                                    text = if (localAudioState.isScanning) "Memindai…" else "Pindai ulang",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (embeddedInGroup) {
        Box(modifier = modifier.fillMaxWidth()) { cardContent() }
    } else {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .liquidGlass(shape = RoundedCornerShape(18.dp), borderWidth = 0.95.dp)
        ) {
            cardContent()
        }
    }
}

@Composable
private fun LocalFolderRow(
    folder: LocalFolderEntry,
    enabled: Boolean,
    onRemove: () -> Unit
) {
    val deleteInteraction = remember { MutableInteractionSource() }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AnimatedDualStateIcon(
                icon = YonsoundIcons.Dual.FolderMusic,
                active = folder.trackCount > 0,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = folder.displayName,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${folder.trackCount} lagu terindeks",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onRemove,
                enabled = enabled,
                interactionSource = deleteInteraction,
                modifier = Modifier
                    .size(34.dp)
                    .pressBounceScale(deleteInteraction, pressedScale = 0.88f)
            ) {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.Delete,
                    interactionSource = deleteInteraction,
                    contentDescription = "Hapus folder ${folder.displayName}",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/**
 * Settings card for full `.json` library backup and non-destructive merge restore.
 * Owns Android SAF `CreateDocument` / `OpenDocument` launchers and delivers chosen [Uri]s to callbacks.
 */
@Composable
internal fun LibraryBackupSettingsCard(
    onExportBackup: (targetUri: Uri) -> Unit,
    onRestoreBackup: (sourceUri: Uri) -> Unit,
    busy: Boolean = false,
    statusMessage: String? = null,
    modifier: Modifier = Modifier,
    embeddedInGroup: Boolean = false
) {
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) onExportBackup(uri)
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onRestoreBackup(uri)
    }

    val cardContent: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxWidth()) {
            val exportInteraction = remember { MutableInteractionSource() }
            PastelClickableSurface(
                onClick = { exportLauncher.launch(PlaylistFileCodec.defaultBackupFileName()) },
                interactionSource = exportInteraction,
                enabled = !busy,
                shape = RoundedCornerShape(0.dp),
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
                pressedScale = 0.99f,
                hapticOnTap = true,
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.BackupExport,
                        interactionSource = exportInteraction,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Text(
                            text = "Cadangkan Pustaka (.json)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Simpan semua playlist, lagu disukai, artis & album ke 1 file",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = YonsoundIcons.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                modifier = Modifier.padding(horizontal = 14.dp)
            )

            val restoreInteraction = remember { MutableInteractionSource() }
            PastelClickableSurface(
                onClick = {
                    restoreLauncher.launch(
                        arrayOf("application/json", "application/octet-stream", "*/*")
                    )
                },
                interactionSource = restoreInteraction,
                enabled = !busy,
                shape = RoundedCornerShape(0.dp),
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
                pressedScale = 0.99f,
                hapticOnTap = true,
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.RestoreImport,
                        interactionSource = restoreInteraction,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Text(
                            text = "Pulihkan Cadangan (.json)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Mode gabung aman — tidak menghapus koleksi yang sudah ada",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = YonsoundIcons.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            if (!statusMessage.isNullOrBlank()) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
    }

    if (embeddedInGroup) {
        Box(modifier = modifier.fillMaxWidth()) { cardContent() }
    } else {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .liquidGlass(shape = RoundedCornerShape(18.dp), borderWidth = 0.95.dp)
        ) {
            cardContent()
        }
    }
}

/**
 * Reusable Solid Pastel Blue Mist dialog for playlist file actions:
 * export to `.m3u8` / `.txt` and optional import from `.m3u` / `.m3u8` / `.txt`.
 */
@Composable
internal fun PlaylistFileActionsDialog(
    playlistTitle: String,
    onDismiss: () -> Unit,
    onExportM3u8: (targetUri: Uri) -> Unit,
    onExportTxt: (targetUri: Uri) -> Unit,
    onImportPlaylistFile: ((sourceUri: Uri, displayName: String, extension: String) -> Unit)? = null
) {
    val context = LocalContext.current

    val exportM3u8Launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/x-mpegurl")
    ) { uri ->
        if (uri != null) {
            onExportM3u8(uri)
            onDismiss()
        }
    }

    val exportTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            onExportTxt(uri)
            onDismiss()
        }
    }

    val importLauncher = rememberPlaylistFileImportLauncher { uri, displayName, ext ->
        onImportPlaylistFile?.invoke(uri, displayName, ext)
        onDismiss()
    }

    YonsoundGlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = YonsoundIcons.Share,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = "File Playlist",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = playlistTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            PlaylistActionRow(
                icon = YonsoundIcons.Dual.BackupExport,
                title = "Ekspor ke .m3u8",
                subtitle = "Format universal standar untuk semua pemutar musik",
                onClick = {
                    exportM3u8Launcher.launch(sanitizeExportFileName(playlistTitle, "m3u8"))
                }
            )

            PlaylistActionRow(
                icon = YonsoundIcons.Dual.Copy,
                title = "Ekspor ke .txt",
                subtitle = "Daftar teks bersih (Artis - Judul)",
                onClick = {
                    exportTxtLauncher.launch(sanitizeExportFileName(playlistTitle, "txt"))
                }
            )

            if (onImportPlaylistFile != null) {
                PlaylistActionRow(
                    icon = YonsoundIcons.Dual.RestoreImport,
                    title = "Impor file (.m3u / .m3u8 / .txt)",
                    subtitle = "Cocokkan otomatis ke musik lokal lalu streaming",
                    onClick = {
                        importLauncher.launch(PLAYLIST_IMPORT_MIME_TYPES)
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                val closeInteraction = remember { MutableInteractionSource() }
                TextButton(
                    onClick = onDismiss,
                    interactionSource = closeInteraction,
                    modifier = Modifier.pressBounceScale(closeInteraction, pressedScale = 0.94f)
                ) {
                    Text("Tutup")
                }
            }
        }
    }
}

@Composable
private fun PlaylistActionRow(
    icon: DualStateIcon,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val palette = rememberGlassPalette()
    val rowInteraction = remember { MutableInteractionSource() }
    PastelClickableSurface(
        onClick = onClick,
        interactionSource = rowInteraction,
        shape = RoundedCornerShape(14.dp),
        color = palette.fillBase,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(0.85.dp, palette.borderColor),
        pressedScale = 0.97f,
        hapticOnTap = true,
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PressableDualStateIcon(
                icon = icon,
                interactionSource = rowInteraction,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = YonsoundIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

internal val PLAYLIST_IMPORT_MIME_TYPES: Array<String> = arrayOf(
    "audio/x-mpegurl",
    "audio/mpegurl",
    "application/vnd.apple.mpegurl",
    "text/plain",
    "application/octet-stream",
    "*/*"
)

/**
 * Convenience SAF `OpenDocument` launcher for importing `.m3u`, `.m3u8`, or `.txt` playlist files
 * from `LibraryMinimalScreen` or any dialog.
 */
@Composable
internal fun rememberPlaylistFileImportLauncher(
    onFileSelected: (uri: Uri, displayName: String, extension: String) -> Unit
): ManagedActivityResultLauncher<Array<String>, Uri?> {
    val context = LocalContext.current
    return rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val fullName = resolveDocumentDisplayName(context, uri)
            val ext = fullName.substringAfterLast('.', "").lowercase(Locale.ROOT)
            val baseName = fullName.substringBeforeLast('.').ifBlank { "Playlist Impor" }
            onFileSelected(uri, baseName, ext)
        }
    }
}

/**
 * Safely reads UTF-8 text from an Android SAF [Uri].
 */
internal fun readTextFromUri(context: Context, uri: Uri): Result<String> = runCatching {
    val stream = context.contentResolver.openInputStream(uri)
        ?: error("Gagal membuka file untuk dibaca.")
    stream.use { input ->
        BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).use { reader ->
            reader.readText()
        }
    }
}

/**
 * Safely writes UTF-8 text to an Android SAF [Uri], truncating any previous contents.
 */
internal fun writeTextToUri(context: Context, uri: Uri, content: String): Result<Unit> = runCatching {
    val stream = context.contentResolver.openOutputStream(uri, "wt")
        ?: context.contentResolver.openOutputStream(uri)
        ?: error("Gagal membuka file untuk disimpan.")
    stream.use { output ->
        OutputStreamWriter(output, StandardCharsets.UTF_8).use { writer ->
            writer.write(content)
            writer.flush()
        }
    }
}

/**
 * Resolves a human-friendly folder label from a SAF `treeUri`, e.g. `primary:Music/FLAC` -> `Music/FLAC`.
 */
internal fun resolveTreeDisplayName(context: Context, treeUri: Uri): String {
    val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
    if (!docId.isNullOrBlank()) {
        val afterVolume = docId.substringAfter(':', docId).trim('/')
        if (afterVolume.isNotBlank()) return afterVolume
    }
    val docUri = runCatching {
        val id = DocumentsContract.getTreeDocumentId(treeUri)
        DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
    }.getOrNull()
    if (docUri != null) {
        val queried = runCatching {
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        if (!queried.isNullOrBlank()) return queried
    }
    val decoded = Uri.decode(treeUri.lastPathSegment ?: treeUri.toString())
    return decoded.substringAfterLast(':').trim('/').ifBlank { "Folder Musik" }
}

/**
 * Resolves a document filename from a SAF document [Uri].
 */
internal fun resolveDocumentDisplayName(context: Context, uri: Uri): String {
    val queried = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
    if (!queried.isNullOrBlank()) return queried
    val fallback = Uri.decode(uri.lastPathSegment ?: "").substringAfterLast('/').substringAfterLast(':')
    return fallback.ifBlank { "playlist.m3u8" }
}

/**
 * Produces a filesystem-safe export filename with the given extension.
 */
internal fun sanitizeExportFileName(rawName: String, extension: String): String {
    val cleanExt = extension.trim().removePrefix(".").lowercase(Locale.ROOT)
    val sanitized = rawName
        .trim()
        .replace(Regex("""[\\/:*?"<>|]+"""), "_")
        .replace(Regex("""\s+"""), " ")
        .trim('.', ' ')
        .ifBlank { "yonsound-playlist" }
    return "$sanitized.$cleanExt"
}
