package com.yonsound.app.ui.settings

import android.content.Context
import androidx.compose.runtime.Immutable
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.yonsound.engine.api.ProxyEndpoint
import com.yonsound.engine.api.ProxyType
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.net.IDN
import java.net.InetAddress
import java.security.KeyStore
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Immutable
internal data class ProxySettings(
    val enabled: Boolean = false,
    val endpoints: List<ProxyEndpoint> = emptyList()
)

internal class ProxySettingsStore(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "proxy_settings"))

    fun load(): ProxySettings {
        val encrypted = try {
            file.readFully()
        } catch (_: FileNotFoundException) {
            return ProxySettings()
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            checkNotNull(keyStore().getKey(KEY_ALIAS, null) as? SecretKey),
            GCMParameterSpec(128, encrypted, 0, IV_SIZE)
        )
        val json = JSONObject(cipher.doFinal(encrypted, IV_SIZE, encrypted.size - IV_SIZE).decodeToString())
        val entries = json.getJSONArray("endpoints")
        return ProxySettings(
            enabled = json.getBoolean("enabled"),
            endpoints = List(entries.length()) { index ->
                val entry = entries.getJSONObject(index)
                ProxyEndpoint(
                    host = entry.getString("host"),
                    port = entry.getInt("port"),
                    type = ProxyType.valueOf(entry.getString("type")),
                    username = if (entry.has("username")) entry.getString("username") else null,
                    password = if (entry.has("password")) entry.getString("password") else null
                )
            }
        )
    }

    fun save(settings: ProxySettings) {
        val entries = JSONArray()
        settings.endpoints.forEach { endpoint ->
            entries.put(JSONObject().apply {
                put("host", endpoint.host)
                put("port", endpoint.port)
                put("type", endpoint.type.name)
                put("username", endpoint.username)
                put("password", endpoint.password)
            })
        }
        val plain = JSONObject().put("enabled", settings.enabled).put("endpoints", entries)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        check(cipher.iv.size == IV_SIZE)
        val encrypted = cipher.iv + cipher.doFinal(plain.toString().encodeToByteArray())
        val output = file.startWrite()
        try {
            output.write(encrypted)
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun getOrCreateKey(): SecretKey {
        (keyStore().getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
        }.generateKey()
    }

    private companion object {
        const val KEY_ALIAS = "yonsound_proxy_settings"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}

internal fun validateProxyEndpoint(
    host: String,
    port: String,
    type: ProxyType,
    username: String,
    password: String,
    otherEndpoints: List<ProxyEndpoint>
): ProxyEndpoint {
    val normalizedHost = normalizeProxyHost(host)
    val normalizedPort = port.trim().takeIf { it.all { digit -> digit in '0'..'9' } }?.toIntOrNull()
    require(normalizedPort != null && normalizedPort in 1..65535) { "Port harus antara 1 dan 65535." }

    val user = username.takeIf { type == ProxyType.HTTP && it.isNotEmpty() }
    val secret = password.takeIf { type == ProxyType.HTTP && it.isNotEmpty() }
    require((user == null) == (secret == null)) { "Isi nama pengguna dan kata sandi secara berpasangan." }
    require(
        user == null || (user.isNotBlank() && ':' !in user && user.none(Char::isISOControl) &&
            secret != null && secret.isNotBlank() && secret.none(Char::isISOControl))
    ) { "Nama pengguna atau kata sandi tidak valid." }
    require(otherEndpoints.none { it.type == type && it.host == normalizedHost && it.port == normalizedPort }) {
        "Proxy dengan jenis, host, dan port ini sudah tersimpan."
    }
    return ProxyEndpoint(normalizedHost, normalizedPort, type, user, secret)
}

private fun normalizeProxyHost(input: String): String {
    val message = "Masukkan nama host atau alamat IP yang valid."
    val trimmed = input.trim()
    if (':' in trimmed) {
        val literal = trimmed.removeSurrounding("[", "]")
        require(literal.matches(Regex("[0-9a-fA-F:.]+"))) { message }
        return runCatching { InetAddress.getByName(literal).hostAddress }
            .getOrNull() ?: throw IllegalArgumentException(message)
    }

    val host = runCatching { IDN.toASCII(trimmed, IDN.USE_STD3_ASCII_RULES) }.getOrNull()
        ?.removeSuffix(".")?.lowercase(Locale.ROOT)
    require(!host.isNullOrEmpty() && host.length <= 253) { message }
    val labels = host.split('.')
    require(labels.all { it.isNotEmpty() }) { message }
    if (labels.all { label -> label.all { it in '0'..'9' } }) {
        require(labels.size == 4) { message }
        return labels.joinToString(".") { label ->
            val number = label.toIntOrNull()
            require(number != null && number in 0..255 && (label.length == 1 || label.first() != '0')) { message }
            number.toString()
        }
    }
    return host
}
