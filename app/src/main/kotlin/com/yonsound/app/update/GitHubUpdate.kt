package com.yonsound.app.update

import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.YonsoundWordmark
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.pressBounceScale
import android.text.format.Formatter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

internal const val GITHUB_RELEASES_URL = "https://github.com/arisynn/yonsound/releases"
private const val LATEST_RELEASE_API = "https://api.github.com/repos/arisynn/yonsound/releases/latest"
private val releaseTagPattern = Regex("v[0-9]+\\.[0-9]+\\.[0-9]+")
private val minimumVersionPattern = Regex("<!-- yonsound-min-version-code: ([1-9][0-9]*) -->")
private val htmlCommentPattern = Regex("<!--.*?-->", setOf(RegexOption.DOT_MATCHES_ALL))
private val checksumHeaderPattern = Regex("^#+\\s*(sha-?256|checksums?)\\b.*$", RegexOption.IGNORE_CASE)
private val sha256Pattern = Regex("sha256:([0-9a-f]{64})")

internal data class RequiredUpdate(
    val tag: String,
    val minimumVersionCode: Int,
    val apkSize: Long,
    val apkSha256: String?,
    val releaseNotes: String? = null
) {
    val apkName: String get() = "Yonsound-$tag.apk"
    val downloadUrl: String get() = "$GITHUB_RELEASES_URL/download/$tag/$apkName"
    val releaseUrl: String get() = "$GITHUB_RELEASES_URL/tag/$tag"
}

/**
 * Extracts clean, human-readable release changelog notes from GitHub Release markdown body,
 * stripping internal version metadata comments, checksum blocks, and noisy markdown formatting.
 */
internal fun parseReleaseChangelog(rawBody: String): String? {
    if (rawBody.isBlank()) return null
    val withoutComments = htmlCommentPattern.replace(rawBody, "").replace("\r\n", "\n")
    val cleanedLines = mutableListOf<String>()
    var inCodeBlock = false
    for (rawLine in withoutComments.lines()) {
        val trimmed = rawLine.trim()
        if (trimmed.startsWith("```")) {
            inCodeBlock = !inCodeBlock
            continue
        }
        if (inCodeBlock) continue
        if (checksumHeaderPattern.matches(trimmed)) break
        if (trimmed.equals("sha256sums.txt", ignoreCase = true)) break

        val formatted = when {
            trimmed.isEmpty() -> ""
            trimmed.startsWith("#") -> trimmed.trimStart('#').trim()
            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> "• ${trimmed.drop(2).trim()}"
            else -> trimmed
        }
            .replace("**", "")
            .replace("`", "")

        if (formatted.isEmpty() && cleanedLines.lastOrNull().isNullOrEmpty()) continue
        cleanedLines += formatted
    }
    return cleanedLines.joinToString("\n").trim().takeIf { it.isNotBlank() }
}

internal suspend fun checkRequiredUpdate(installedVersionCode: Int): RequiredUpdate? =
    withContext(Dispatchers.IO) {
        val connection = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 5_000
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("GitHub Releases HTTP $code")
            val response = connection.inputStream.bufferedReader().use { it.readText() }
            parseRequiredUpdate(JSONObject(response), installedVersionCode)
        } finally {
            connection.disconnect()
        }
    }

internal data class ReleaseAssetMeta(
    val name: String,
    val state: String,
    val size: Long,
    val digest: String?
)

internal fun parseRequiredUpdate(release: JSONObject, installedVersionCode: Int): RequiredUpdate? {
    val assetsJson = release.optJSONArray("assets") ?: return null
    val assets = buildList(assetsJson.length()) {
        for (index in 0 until assetsJson.length()) {
            val asset = assetsJson.optJSONObject(index) ?: continue
            add(
                ReleaseAssetMeta(
                    name = asset.optString("name"),
                    state = asset.optString("state"),
                    size = asset.optLong("size"),
                    digest = asset.optString("digest")
                )
            )
        }
    }
    return parseRequiredUpdateFromFields(
        tagName = release.optString("tag_name"),
        body = release.optString("body"),
        draft = release.optBoolean("draft"),
        prerelease = release.optBoolean("prerelease"),
        assets = assets,
        installedVersionCode = installedVersionCode
    )
}

internal fun parseRequiredUpdateFromFields(
    tagName: String,
    body: String,
    draft: Boolean,
    prerelease: Boolean,
    assets: List<ReleaseAssetMeta>,
    installedVersionCode: Int
): RequiredUpdate? {
    if (draft || prerelease) return null
    val tag = tagName.takeIf(releaseTagPattern::matches) ?: return null
    val minimum = minimumVersionPattern.find(body)
        ?.groupValues?.get(1)?.toIntOrNull() ?: return null
    if (installedVersionCode >= minimum) return null

    val releaseNotes = parseReleaseChangelog(body)
    val apkName = "Yonsound-$tag.apk"
    val match = assets.firstOrNull { asset ->
        asset.name == apkName && asset.state == "uploaded" && asset.size > 0
    } ?: return null
    return RequiredUpdate(
        tag = tag,
        minimumVersionCode = minimum,
        apkSize = match.size,
        apkSha256 = match.digest?.let { sha256Pattern.matchEntire(it)?.groupValues?.get(1) },
        releaseNotes = releaseNotes
    )
}

@Composable
internal fun RequiredUpdateScreen(update: RequiredUpdate, downloader: UpdateDownloader) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val download by downloader.state.collectAsStateWithLifecycle()
    val status = download?.takeIf { it.update == update }?.status
    var installError by remember(update) { mutableStateOf<String?>(null) }

    val size = remember(context, update.apkSize) { Formatter.formatShortFileSize(context, update.apkSize) }
    val openRelease = { uriHandler.openUri(update.releaseUrl) }
    val versionLabel = remember(update.tag) { update.tag.removePrefix("v") }

    Surface(modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(
            Modifier.fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                            MaterialTheme.colorScheme.background
                        )
                    )
                )
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            val viewportHeight = maxHeight
            Column(
                modifier = Modifier.fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = viewportHeight)
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically)
            ) {
                YonsoundWordmark()
                Box(
                    modifier = Modifier
                        .widthIn(max = 420.dp)
                        .fillMaxWidth()
                        .liquidGlass(
                            shape = RoundedCornerShape(28.dp),
                            emphasized = true,
                            borderWidth = 1.1.dp,
                            elevation = 14.dp
                        )
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .shadow(
                                    elevation = 10.dp,
                                    shape = RoundedCornerShape(18.dp),
                                    ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                                )
                                .clip(RoundedCornerShape(18.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.88f))
                                .border(
                                    width = 1.dp,
                                    color = Color.White.copy(alpha = 0.45f),
                                    shape = RoundedCornerShape(18.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                YonsoundIcons.SystemUpdate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Text(
                            "Pembaruan diperlukan",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            "Pasang YonSound versi $versionLabel untuk melanjutkan.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )

                        if (!update.releaseNotes.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .liquidGlass(shape = RoundedCornerShape(18.dp), borderWidth = 0.85.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Apa yang baru",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = "v$versionLabel",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 210.dp)
                                            .verticalScroll(rememberScrollState())
                                    ) {
                                        Text(
                                            text = update.releaseNotes,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.size(2.dp))

                        val actionStateKey = when {
                            status is DownloadStatus.Progress -> "progress"
                            status is DownloadStatus.Ready -> "ready"
                            update.apkSha256 != null && status is DownloadStatus.Failed -> "failed"
                            update.apkSha256 != null -> "download"
                            else -> "github"
                        }
                        AnimatedContent(
                            targetState = actionStateKey,
                            transitionSpec = { YonsoundMotion.contentStateTransition() },
                            modifier = Modifier.fillMaxWidth(),
                            label = "update_action_state"
                        ) { stateKey ->
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                val primaryInteraction = remember { MutableInteractionSource() }
                                when (stateKey) {
                                    "progress" -> {
                                        val pct = (status as? DownloadStatus.Progress)?.percent ?: 0
                                        val smoothPct by animateFloatAsState(
                                            targetValue = (pct / 100f).coerceIn(0f, 1f),
                                            animationSpec = tween(220, easing = YonsoundMotion.EmphasizedDecelerate),
                                            label = "update_download_pct"
                                        )
                                        LinearProgressIndicator(
                                            progress = { smoothPct },
                                            modifier = Modifier.fillMaxWidth().clip(CircleShape)
                                        )
                                        Text("Mengunduh · $pct%", style = MaterialTheme.typography.labelLarge)
                                    }
                                    "ready" -> {
                                        val apk = (status as? DownloadStatus.Ready)?.apk
                                        Button(
                                            onClick = { if (apk != null) installError = launchUpdateInstaller(context, apk) },
                                            interactionSource = primaryInteraction,
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .pressBounceScale(primaryInteraction, pressedScale = 0.96f)
                                        ) {
                                            Text("Pasang pembaruan", textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                    "failed", "download" -> {
                                        if (stateKey == "failed") {
                                            Text("Unduhan gagal. Coba lagi.", color = MaterialTheme.colorScheme.error)
                                        }
                                        Button(
                                            onClick = { downloader.download(update) },
                                            interactionSource = primaryInteraction,
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .pressBounceScale(primaryInteraction, pressedScale = 0.96f)
                                        ) {
                                            Text(
                                                if (stateKey == "failed") "Unduh ulang" else "Unduh pembaruan · $size",
                                                textAlign = TextAlign.Center,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                    else -> Button(
                                        onClick = openRelease,
                                        interactionSource = primaryInteraction,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .pressBounceScale(primaryInteraction, pressedScale = 0.96f)
                                    ) {
                                        Text("Buka di GitHub", textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                        installError?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                        }
                        if (status !is DownloadStatus.Progress && update.apkSha256 != null) {
                            TextButton(onClick = openRelease) { Text("Buka di GitHub") }
                        }
                    }
                }
            }
        }
    }
}
