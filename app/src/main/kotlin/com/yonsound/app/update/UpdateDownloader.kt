package com.yonsound.app.update

import com.yonsound.app.BuildConfig
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

internal sealed interface DownloadStatus {
    data class Progress(val percent: Int) : DownloadStatus
    data class Ready(val apk: File) : DownloadStatus
    data object Failed : DownloadStatus
}

internal data class UpdateDownload(val update: RequiredUpdate, val status: DownloadStatus)

internal class UpdateDownloader(private val app: Application) : AndroidViewModel(app) {
    private val downloadState = MutableStateFlow<UpdateDownload?>(null)
    val state = downloadState.asStateFlow()

    fun download(update: RequiredUpdate) {
        if (downloadState.value?.status is DownloadStatus.Progress) return
        val checksum = update.apkSha256 ?: return
        downloadState.value = UpdateDownload(update, DownloadStatus.Progress(0))
        viewModelScope.launch {
            try {
                val apk = withContext(Dispatchers.IO) {
                    val directory = File(app.filesDir, "updates").apply { mkdirs() }
                    val target = File(directory, update.apkName)
                    if (target.isFile && target.length() == update.apkSize && target.sha256() == checksum) {
                        verifyPackage(target, update)
                        return@withContext target
                    }
                    directory.listFiles()?.filter { it.isFile && (it.name.endsWith(".apk") || it.name.endsWith(".part")) }
                        ?.forEach { it.delete() }
                    val temp = File(directory, "${update.apkName}.part")
                    try {
                        downloadApk(update, temp)
                        if (temp.sha256() != checksum) throw IOException("APK checksum mismatch")
                        if (!temp.renameTo(target)) throw IOException("Could not save APK")
                        verifyPackage(target, update)
                        target
                    } finally {
                        temp.delete()
                    }
                }
                downloadState.value = UpdateDownload(update, DownloadStatus.Ready(apk))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                downloadState.value = UpdateDownload(update, DownloadStatus.Failed)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun verifyPackage(file: File, update: RequiredUpdate) {
        val info = app.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
        if (info == null || info.packageName != app.packageName ||
            PackageInfoCompat.getLongVersionCode(info) < update.minimumVersionCode ||
            PackageInfoCompat.getLongVersionCode(info) <= BuildConfig.VERSION_CODE
        ) {
            file.delete()
            throw IOException("APK is not a valid YonSound update")
        }
    }

    private suspend fun downloadApk(update: RequiredUpdate, file: File) {
        val connection = openReleaseAsset(URL(update.downloadUrl))
        try {
            connection.inputStream.use { input ->
                file.outputStream().buffered().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 4)
                    var downloaded = 0L
                    var lastPercent = -1
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        downloaded += count
                        if (downloaded > update.apkSize) throw IOException("Unexpected APK size")
                        output.write(buffer, 0, count)
                        val percent = (downloaded * 100 / update.apkSize).toInt()
                        if (percent != lastPercent) {
                            downloadState.value = UpdateDownload(update, DownloadStatus.Progress(percent))
                            lastPercent = percent
                        }
                    }
                    if (downloaded != update.apkSize) throw IOException("Incomplete APK")
                }
            }
        } finally {
            connection.disconnect()
        }
    }
}

private val releaseHosts = setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")

private fun openReleaseAsset(initial: URL): HttpURLConnection {
    var url = initial
    repeat(5) {
        if (url.protocol != "https" || url.host !in releaseHosts || (url.port != -1 && url.port != 443)) {
            throw IOException("Unexpected release asset host")
        }
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            instanceFollowRedirects = false
        }
        try {
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_OK) return connection
            val location = connection.getHeaderField("Location")
            if (code !in setOf(301, 302, 303, 307, 308) || location.isNullOrBlank()) {
                throw IOException("APK HTTP $code")
            }
            url = URL(url, location)
        } catch (error: IOException) {
            connection.disconnect()
            throw error
        }
        connection.disconnect()
    }
    throw IOException("Too many redirects")
}

private fun File.sha256(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().use { input ->
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 4)
        while (true) {
            val size = input.read(buffer)
            if (size < 0) break
            digest.update(buffer, 0, size)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal fun cleanupObsoleteUpdateFiles(
    updatesDir: File,
    installedVersionCode: Int,
    readApkVersionCode: (File) -> Long?
): Int {
    if (!updatesDir.isDirectory) return 0
    var removedCount = 0
    val files = updatesDir.listFiles() ?: return 0
    for (file in files) {
        if (!file.isFile) continue
        val shouldDelete = when {
            file.name.endsWith(".part", ignoreCase = true) -> true
            file.name.endsWith(".apk", ignoreCase = true) -> {
                val apkVer = readApkVersionCode(file)
                apkVer == null || apkVer <= installedVersionCode.toLong()
            }
            else -> false
        }
        if (shouldDelete && file.delete()) {
            removedCount++
        }
    }
    return removedCount
}

@Suppress("DEPRECATION")
internal fun cleanupInstalledUpdateApks(context: Context, installedVersionCode: Int = BuildConfig.VERSION_CODE): Int {
    val updatesDir = File(context.filesDir, "updates")
    return cleanupObsoleteUpdateFiles(updatesDir, installedVersionCode) { apkFile ->
        runCatching {
            val info = context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
            if (info != null && info.packageName == context.packageName) {
                PackageInfoCompat.getLongVersionCode(info)
            } else {
                null
            }
        }.getOrNull()
    }
}

internal fun launchUpdateInstaller(context: Context, file: File): String? = try {
    if (!context.packageManager.canRequestPackageInstalls()) {
        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
        "Izinkan pemasangan dari YonSound, lalu kembali dan pilih Pasang pembaruan."
    } else {
        val content = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        context.startActivity(Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(content, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
        null
    }
} catch (_: ActivityNotFoundException) {
    "Pemasang Android tidak dapat dibuka."
} catch (_: SecurityException) {
    "Android belum mengizinkan pemasangan."
}
