package com.yonsound.app.update

import android.content.Context
import android.text.format.Formatter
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
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.YonsoundGlassDialog
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundWordmark
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.pressBounceScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal const val OFFICIAL_DOWNLOAD_URL = "https://yonsound.my.id/#unduh"
private const val LATEST_RELEASE_API = "https://api.github.com/repos/arisynn/yonsound/releases/latest"
private val releaseTagPattern = Regex("v[0-9]+\\.[0-9]+\\.[0-9]+")
private val semVerCorePattern = Regex("^([0-9]+)\\.([0-9]+)\\.([0-9]+)$")
private val minimumVersionPattern = Regex("<!-- yonsound-min-version-code: ([1-9][0-9]*) -->")
private val htmlCommentPattern = Regex("<!--.*?-->", setOf(RegexOption.DOT_MATCHES_ALL))
private val checksumHeaderPattern = Regex("^#+\\s*(sha-?256|checksums?)\\b.*$", RegexOption.IGNORE_CASE)
private val downloadsHeaderPattern = Regex("^#+\\s*(unduhan|downloads?|assets?)\\b.*$", RegexOption.IGNORE_CASE)
private val sha256Pattern = Regex("sha256:([0-9a-f]{64})")
private val markdownLinkPattern = Regex("\\[([^\\]]+)]\\([^)]+\\)")
private val boldOnlyLinePattern = Regex("^\\*\\*([^*]+)\\*\\*:?$")
private val fullChangelogLinePattern = Regex("^(full changelog|source code for\\b|new contributors).*$", RegexOption.IGNORE_CASE)

internal enum class UpdateRequirement {
    NONE,
    OPTIONAL,
    FORCE
}

internal data class SemVer(
    val major: Int,
    val minor: Int,
    val patch: Int
) : Comparable<SemVer> {
    override fun compareTo(other: SemVer): Int =
        compareValuesBy(this, other, SemVer::major, SemVer::minor, SemVer::patch)
}

internal fun parseSemVer(raw: String): SemVer? {
    val trimmed = raw.trim().removePrefix("v").removePrefix("V")
    if (trimmed.isEmpty()) return null
    val core = trimmed.substringBefore('-').substringBefore('+')
    val match = semVerCorePattern.matchEntire(core) ?: return null
    val major = match.groupValues[1].toIntOrNull() ?: return null
    val minor = match.groupValues[2].toIntOrNull() ?: return null
    val patch = match.groupValues[3].toIntOrNull() ?: return null
    return SemVer(major, minor, patch)
}

internal fun classifyUpdateRequirement(
    installedVersionName: String,
    installedVersionCode: Int,
    latestTag: String,
    minimumVersionCode: Int
): UpdateRequirement {
    if (installedVersionCode < minimumVersionCode) {
        return UpdateRequirement.FORCE
    }
    val installed = parseSemVer(installedVersionName)
    val latest = parseSemVer(latestTag)
    if (installed == null || latest == null) {
        return UpdateRequirement.NONE
    }
    if (latest <= installed) {
        return UpdateRequirement.NONE
    }
    if (latest.major > installed.major) {
        return UpdateRequirement.FORCE
    }
    if (latest.major == installed.major && (latest.minor - installed.minor) >= 6) {
        return UpdateRequirement.FORCE
    }
    if (latest.major == installed.major && latest.minor > installed.minor) {
        return UpdateRequirement.OPTIONAL
    }
    if (latest.major == installed.major && latest.minor == installed.minor && latest.patch > installed.patch) {
        return UpdateRequirement.OPTIONAL
    }
    return UpdateRequirement.NONE
}

internal data class AvailableUpdate(
    val update: RequiredUpdate,
    val requirement: UpdateRequirement
)

internal data class ReleaseChangelogSection(
    val title: String?,
    val items: List<String>,
    val isBulletList: Boolean = true
)

internal data class RequiredUpdate(
    val tag: String,
    val minimumVersionCode: Int,
    val apkSize: Long,
    val apkSha256: String?,
    val releaseNotes: String? = null,
    val releaseSections: List<ReleaseChangelogSection> = emptyList(),
    val publishedAtIso: String? = null,
    val releaseTitle: String? = null
) {
    val apkName: String get() = "Yonsound-$tag.apk"
}

private fun cleanInlineMarkdown(raw: String): String {
    return markdownLinkPattern.replace(raw) { it.groupValues[1].trim() }
        .replace("**", "")
        .replace("`", "")
        .replace(Regex("\\s+"), " ")
        .trim()
}

private fun isNoisyReleaseLine(trimmed: String): Boolean {
    if (trimmed.equals("sha256sums.txt", ignoreCase = true)) return true
    if (fullChangelogLinePattern.matches(trimmed)) return true
    if (trimmed.startsWith("https://github.com/") || trimmed.startsWith("http://github.com/")) return true
    return false
}

/**
 * Parses GitHub Release markdown into structured sections so the update screen can render
 * rich, categorized changelog notes without HTML comments, checksums, or GitHub URLs.
 */
internal fun parseReleaseSections(rawBody: String): List<ReleaseChangelogSection> {
    if (rawBody.isBlank()) return emptyList()
    val withoutComments = htmlCommentPattern.replace(rawBody, "").replace("\r\n", "\n")
    val sections = mutableListOf<ReleaseChangelogSection>()
    var currentTitle: String? = null
    val currentItems = mutableListOf<String>()
    var currentIsBullet = true
    var inCodeBlock = false
    var skippingSection = false

    fun flush() {
        if (currentItems.isNotEmpty()) {
            sections += ReleaseChangelogSection(
                title = currentTitle,
                items = currentItems.toList(),
                isBulletList = currentIsBullet
            )
            currentItems.clear()
        }
    }

    for (rawLine in withoutComments.lines()) {
        val trimmed = rawLine.trim()
        if (trimmed.startsWith("```")) {
            inCodeBlock = !inCodeBlock
            continue
        }
        if (inCodeBlock) continue
        if (checksumHeaderPattern.matches(trimmed)) break
        if (downloadsHeaderPattern.matches(trimmed)) {
            flush()
            skippingSection = true
            continue
        }
        if (trimmed.startsWith("#")) {
            flush()
            skippingSection = false
            val heading = cleanInlineMarkdown(trimmed.trimStart('#').trim())
            currentTitle = heading.takeIf { it.isNotBlank() }
            currentIsBullet = true
            continue
        }
        if (skippingSection || trimmed.isEmpty()) continue

        val boldHeading = boldOnlyLinePattern.matchEntire(trimmed)?.groupValues?.get(1)?.trim()
        if (boldHeading != null && boldHeading.isNotBlank()) {
            flush()
            currentTitle = boldHeading
            currentIsBullet = true
            continue
        }

        val cleanedText = cleanInlineMarkdown(
            when {
                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> trimmed.drop(2)
                else -> trimmed
            }
        )
        if (cleanedText.isBlank() || isNoisyReleaseLine(cleanedText)) continue
        if (cleanedText.contains("github.com", ignoreCase = true) && trimmed.startsWith("[")) continue

        val isBullet = trimmed.startsWith("- ") || trimmed.startsWith("* ")
        if (currentItems.isNotEmpty() && currentIsBullet != isBullet) {
            flush()
        }
        currentIsBullet = isBullet
        currentItems += cleanedText
    }
    flush()
    return sections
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
            trimmed.startsWith("#") -> cleanInlineMarkdown(trimmed.trimStart('#').trim())
            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> "• ${cleanInlineMarkdown(trimmed.drop(2).trim())}"
            else -> cleanInlineMarkdown(trimmed)
        }
        if (formatted.isNotEmpty() && isNoisyReleaseLine(formatted.removePrefix("• ").trim())) continue
        if (formatted.isEmpty() && cleanedLines.lastOrNull().isNullOrEmpty()) continue
        cleanedLines += formatted
    }
    return cleanedLines.joinToString("\n").trim().takeIf { it.isNotBlank() }
}

private fun formatPublishedDate(iso: String?): String? {
    if (iso.isNullOrBlank()) return null
    return runCatching {
        val instant = Instant.parse(iso)
        val formatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())
            .withZone(ZoneId.systemDefault())
        formatter.format(instant)
    }.getOrNull()
}

internal suspend fun checkRequiredUpdate(installedVersionCode: Int): RequiredUpdate? =
    withContext(Dispatchers.IO) {
        val connection = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 5_000
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "YonSound-Android")
        }
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("Release check HTTP $code")
            val response = connection.inputStream.bufferedReader().use { it.readText() }
            parseRequiredUpdate(JSONObject(response), installedVersionCode)
        } finally {
            connection.disconnect()
        }
    }

internal suspend fun checkAvailableUpdate(
    installedVersionName: String,
    installedVersionCode: Int
): AvailableUpdate? =
    withContext(Dispatchers.IO) {
        val connection = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 5_000
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "YonSound-Android")
        }
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("Release check HTTP $code")
            val response = connection.inputStream.bufferedReader().use { it.readText() }
            parseAvailableUpdate(JSONObject(response), installedVersionName, installedVersionCode)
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
        installedVersionCode = installedVersionCode,
        publishedAtIso = release.optString("published_at").takeIf { it.isNotBlank() },
        releaseTitle = release.optString("name").takeIf { it.isNotBlank() }
    )
}

internal fun parseRequiredUpdateFromFields(
    tagName: String,
    body: String,
    draft: Boolean,
    prerelease: Boolean,
    assets: List<ReleaseAssetMeta>,
    installedVersionCode: Int,
    publishedAtIso: String? = null,
    releaseTitle: String? = null
): RequiredUpdate? {
    if (draft || prerelease) return null
    val tag = tagName.takeIf(releaseTagPattern::matches) ?: return null
    val minimum = minimumVersionPattern.find(body)
        ?.groupValues?.get(1)?.toIntOrNull() ?: return null
    if (installedVersionCode >= minimum) return null

    val releaseNotes = parseReleaseChangelog(body)
    val releaseSections = parseReleaseSections(body)
    val apkName = "Yonsound-$tag.apk"
    val match = assets.firstOrNull { asset ->
        asset.name == apkName && asset.state == "uploaded" && asset.size > 0
    } ?: return null
    return RequiredUpdate(
        tag = tag,
        minimumVersionCode = minimum,
        apkSize = match.size,
        apkSha256 = match.digest?.let { sha256Pattern.matchEntire(it)?.groupValues?.get(1) },
        releaseNotes = releaseNotes,
        releaseSections = releaseSections,
        publishedAtIso = publishedAtIso,
        releaseTitle = releaseTitle
    )
}

internal fun parseAvailableUpdate(
    release: JSONObject,
    installedVersionName: String,
    installedVersionCode: Int
): AvailableUpdate? {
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
    return parseAvailableUpdateFromFields(
        tagName = release.optString("tag_name"),
        body = release.optString("body"),
        draft = release.optBoolean("draft"),
        prerelease = release.optBoolean("prerelease"),
        assets = assets,
        installedVersionName = installedVersionName,
        installedVersionCode = installedVersionCode,
        publishedAtIso = release.optString("published_at").takeIf { it.isNotBlank() },
        releaseTitle = release.optString("name").takeIf { it.isNotBlank() }
    )
}

internal fun parseAvailableUpdateFromFields(
    tagName: String,
    body: String,
    draft: Boolean,
    prerelease: Boolean,
    assets: List<ReleaseAssetMeta>,
    installedVersionName: String,
    installedVersionCode: Int,
    publishedAtIso: String? = null,
    releaseTitle: String? = null
): AvailableUpdate? {
    if (draft || prerelease) return null
    val tag = tagName.takeIf(releaseTagPattern::matches) ?: return null
    val minimum = minimumVersionPattern.find(body)
        ?.groupValues?.get(1)?.toIntOrNull() ?: 0
    val requirement = classifyUpdateRequirement(
        installedVersionName = installedVersionName,
        installedVersionCode = installedVersionCode,
        latestTag = tag,
        minimumVersionCode = minimum
    )
    if (requirement == UpdateRequirement.NONE) return null

    val releaseNotes = parseReleaseChangelog(body)
    val releaseSections = parseReleaseSections(body)
    val apkName = "Yonsound-$tag.apk"
    val match = assets.firstOrNull { asset ->
        asset.name == apkName && asset.state == "uploaded" && asset.size > 0
    } ?: return null
    return AvailableUpdate(
        update = RequiredUpdate(
            tag = tag,
            minimumVersionCode = minimum,
            apkSize = match.size,
            apkSha256 = match.digest?.let { sha256Pattern.matchEntire(it)?.groupValues?.get(1) },
            releaseNotes = releaseNotes,
            releaseSections = releaseSections,
            publishedAtIso = publishedAtIso,
            releaseTitle = releaseTitle
        ),
        requirement = requirement
    )
}

/**
 * Pure file-based cleanup for leftover APK/part files created by older app versions
 * that supported in-app downloads. Does not use PackageManager or install APIs.
 */
internal fun cleanupObsoleteUpdateFiles(updatesDir: File): Int {
    if (!updatesDir.isDirectory) return 0
    var removedCount = 0
    val files = updatesDir.listFiles() ?: return 0
    for (file in files) {
        if (!file.isFile) continue
        val shouldDelete = file.name.endsWith(".apk", ignoreCase = true) ||
            file.name.endsWith(".part", ignoreCase = true)
        if (shouldDelete && file.delete()) {
            removedCount++
        }
    }
    return removedCount
}

internal fun cleanupLeftoverUpdateApks(context: Context): Int {
    return cleanupObsoleteUpdateFiles(File(context.filesDir, "updates"))
}

@Composable
internal fun RequiredUpdateScreen(update: RequiredUpdate) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val strings = LocalYonsoundStrings.current
    val versionLabel = remember(update.tag) { update.tag.removePrefix("v") }
    val sizeLabel = remember(context, update.apkSize) {
        if (update.apkSize > 0L) Formatter.formatShortFileSize(context, update.apkSize) else null
    }
    val dateLabel = remember(update.publishedAtIso) { formatPublishedDate(update.publishedAtIso) }
    val sections = remember(update.releaseSections, update.releaseNotes) {
        if (update.releaseSections.isNotEmpty()) {
            update.releaseSections
        } else if (!update.releaseNotes.isNullOrBlank()) {
            parseReleaseSections(update.releaseNotes)
        } else {
            emptyList()
        }
    }
    val totalChangeItems = remember(sections) {
        sections.sumOf { section -> if (section.isBulletList) section.items.size else 0 }
    }
    val ctaInteraction = remember { MutableInteractionSource() }

    Surface(modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.90f),
                            MaterialTheme.colorScheme.background,
                            MaterialTheme.colorScheme.surfaceContainerLow
                        )
                    )
                )
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            val viewportHeight = maxHeight
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = viewportHeight)
                    .padding(horizontal = 18.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically)
            ) {
                YonsoundWordmark()

                Box(
                    modifier = Modifier
                        .widthIn(max = 460.dp)
                        .fillMaxWidth()
                        .liquidGlass(
                            shape = RoundedCornerShape(30.dp),
                            emphasized = true,
                            borderWidth = 1.1.dp,
                            elevation = 16.dp
                        )
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // Hero header
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .shadow(
                                        elevation = 10.dp,
                                        shape = RoundedCornerShape(18.dp),
                                        ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                    )
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                MaterialTheme.colorScheme.primary,
                                                MaterialTheme.colorScheme.tertiary
                                            )
                                        )
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = Color.White.copy(alpha = 0.45f),
                                        shape = RoundedCornerShape(18.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = YonsoundIcons.SystemUpdate,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = strings.t("Pembaruan diperlukan", "Update required"),
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = strings.t(
                                        "YonSound v$versionLabel siap dipasang untuk melanjutkan.",
                                        "YonSound v$versionLabel is ready to install to continue."
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // Metadata pills row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            UpdateMetaBadge(
                                text = "v$versionLabel",
                                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                contentColor = MaterialTheme.colorScheme.primary
                            )
                            dateLabel?.let {
                                UpdateMetaBadge(
                                    text = it,
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                            sizeLabel?.let {
                                UpdateMetaBadge(
                                    text = it,
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.8f),
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // Full structured changelog panel
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .liquidGlass(
                                    shape = RoundedCornerShape(22.dp),
                                    borderWidth = 0.9.dp
                                )
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = strings.t("Catatan rilis lengkap", "Full release notes"),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (totalChangeItems > 0) {
                                        UpdateMetaBadge(
                                            text = strings.t(
                                                "$totalChangeItems perubahan",
                                                "$totalChangeItems changes"
                                            ),
                                            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                            contentColor = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }

                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                                )

                                if (sections.isEmpty()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = YonsoundIcons.Info,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = strings.t(
                                                "Perbaikan performa, stabilitas, dan kompatibilitas pemutaran.",
                                                "Performance, stability, and playback compatibility improvements."
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            lineHeight = 19.sp
                                        )
                                    }
                                } else {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 320.dp)
                                            .verticalScroll(rememberScrollState()),
                                        verticalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        sections.forEachIndexed { index, section ->
                                            if (index > 0) {
                                                HorizontalDivider(
                                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                                )
                                            }
                                            ReleaseSectionBlock(section)
                                        }
                                    }
                                }
                            }
                        }

                        // Primary CTA: Official website only (no GitHub button, no in-app APK installer)
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { uriHandler.openUri(OFFICIAL_DOWNLOAD_URL) },
                                interactionSource = ctaInteraction,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .pressBounceScale(ctaInteraction, pressedScale = 0.97f)
                            ) {
                                Icon(
                                    imageVector = YonsoundIcons.PublicGlobe,
                                    contentDescription = null,
                                    modifier = Modifier.size(19.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = strings.t("Unduh di yonsound.my.id", "Download at yonsound.my.id"),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                            }
                            Text(
                                text = strings.t(
                                    "Unduh dari situs resmi YonSound lalu pasang menimpa versi sebelumnya agar koleksi & pengaturan tetap aman.",
                                    "Download from the official YonSound website and install over your current version to keep your library and settings."
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                lineHeight = 17.sp,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun OptionalUpdateDialog(
    update: RequiredUpdate,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val strings = LocalYonsoundStrings.current
    val versionLabel = remember(update.tag) { update.tag.removePrefix("v") }
    val sizeLabel = remember(context, update.apkSize) {
        if (update.apkSize > 0L) Formatter.formatShortFileSize(context, update.apkSize) else null
    }
    val dateLabel = remember(update.publishedAtIso) { formatPublishedDate(update.publishedAtIso) }
    val sections = remember(update.releaseSections, update.releaseNotes) {
        if (update.releaseSections.isNotEmpty()) {
            update.releaseSections
        } else if (!update.releaseNotes.isNullOrBlank()) {
            parseReleaseSections(update.releaseNotes)
        } else {
            emptyList()
        }
    }
    val totalChangeItems = remember(sections) {
        sections.sumOf { section -> if (section.isBulletList) section.items.size else 0 }
    }
    val ctaInteraction = remember { MutableInteractionSource() }
    val laterInteraction = remember { MutableInteractionSource() }

    YonsoundGlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .shadow(
                            elevation = 8.dp,
                            shape = RoundedCornerShape(15.dp),
                            ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                        )
                        .clip(RoundedCornerShape(15.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary,
                                    MaterialTheme.colorScheme.tertiary
                                )
                            )
                        )
                        .border(
                            width = 0.8.dp,
                            color = Color.White.copy(alpha = 0.4f),
                            shape = RoundedCornerShape(15.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = YonsoundIcons.SystemUpdate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(23.dp)
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = strings.t("Pembaruan tersedia", "Update available"),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = strings.t(
                            "YonSound v$versionLabel tersedia · disarankan jika pemutaran bermasalah.",
                            "YonSound v$versionLabel available · recommended if playback has issues."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Version, date, and size badges
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                UpdateMetaBadge(
                    text = "v$versionLabel",
                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    contentColor = MaterialTheme.colorScheme.primary
                )
                dateLabel?.let {
                    UpdateMetaBadge(
                        text = it,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                sizeLabel?.let {
                    UpdateMetaBadge(
                        text = it,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.8f),
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Scrollable structured changelog
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlass(
                        shape = RoundedCornerShape(20.dp),
                        borderWidth = 0.6.dp
                    )
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = strings.t("Catatan rilis", "Release notes"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (totalChangeItems > 0) {
                            UpdateMetaBadge(
                                text = strings.t(
                                    "$totalChangeItems perubahan",
                                    "$totalChangeItems changes"
                                ),
                                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                contentColor = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )

                    if (sections.isEmpty()) {
                        Text(
                            text = strings.t(
                                "Perbaikan performa, stabilitas, dan kompatibilitas pemutaran.",
                                "Performance, stability, and playback compatibility improvements."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 19.sp
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 240.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            sections.forEachIndexed { index, section ->
                                if (index > 0) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                    )
                                }
                                ReleaseSectionBlock(section)
                            }
                        }
                    }
                }
            }

            // Primary CTA (official website only — no GitHub button) + secondary "Nanti" button
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = {
                        uriHandler.openUri(OFFICIAL_DOWNLOAD_URL)
                        onDismiss()
                    },
                    interactionSource = ctaInteraction,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .pressBounceScale(ctaInteraction, pressedScale = 0.97f)
                ) {
                    Icon(
                        imageVector = YonsoundIcons.PublicGlobe,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = strings.t("Unduh di yonsound.my.id", "Download at yonsound.my.id"),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                }
                TextButton(
                    onClick = onDismiss,
                    interactionSource = laterInteraction,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .pressBounceScale(laterInteraction, pressedScale = 0.96f)
                ) {
                    Text(
                        text = strings.t("Nanti", "Later"),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun UpdateMetaBadge(
    text: String,
    containerColor: Color,
    contentColor: Color
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(containerColor)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ReleaseSectionBlock(section: ReleaseChangelogSection) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        section.title?.takeIf { it.isNotBlank() }?.let { title ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(14.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        if (section.isBulletList) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                section.items.forEach { item ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 7.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.78f))
                        )
                        Text(
                            text = item,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            lineHeight = 19.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        } else {
            section.items.forEach { paragraph ->
                Text(
                    text = paragraph,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 19.sp
                )
            }
        }
    }
}
