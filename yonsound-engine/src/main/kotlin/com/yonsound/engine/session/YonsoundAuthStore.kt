package com.yonsound.engine.session

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore (AES-256-GCM) encrypted storage for YouTube Music WebView cookies.
 * Requires no Google Play Services or microG.
 */
internal class YonsoundAuthStore(context: Context? = null) : SessionStorage {
    private val prefs = context?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val keyLock = Any()
    @Volatile
    private var memorySession: YonsoundSession? = null

    override fun load(): YonsoundSession? {
        memorySession?.let { return it }
        val p = prefs ?: return null
        val encoded = p.getString(KEY_SESSION_BLOB, null) ?: return null
        val jsonStr = decrypt(encoded) ?: return null
        return runCatching {
            val obj = JSONObject(jsonStr)
            YonsoundSession(
                cookieHeader = obj.getString("cookieHeader"),
                sapisid = obj.getString("sapisid"),
                visitorData = obj.optString("visitorData").takeIf { it.isNotEmpty() },
                accountName = obj.optString("accountName").takeIf { it.isNotEmpty() },
                accountEmail = obj.optString("accountEmail").takeIf { it.isNotEmpty() },
                accountPhotoUrl = obj.optString("accountPhotoUrl").takeIf { it.isNotEmpty() },
                lastSyncedAtEpochMs = obj.optLong("lastSyncedAtEpochMs", 0L).takeIf { it > 0L },
                lastCheckedAtEpochMs = obj.optLong("lastCheckedAtEpochMs", 0L).takeIf { it > 0L }
            ).also { memorySession = it }
        }.getOrNull()
    }

    fun save(session: YonsoundSession) {
        memorySession = session
        val p = prefs ?: return
        val obj = JSONObject().apply {
            put("cookieHeader", session.cookieHeader)
            put("sapisid", session.sapisid)
            session.visitorData?.let { put("visitorData", it) }
            session.accountName?.let { put("accountName", it) }
            session.accountEmail?.let { put("accountEmail", it) }
            session.accountPhotoUrl?.let { put("accountPhotoUrl", it) }
            session.lastSyncedAtEpochMs?.let { put("lastSyncedAtEpochMs", it) }
            session.lastCheckedAtEpochMs?.let { put("lastCheckedAtEpochMs", it) }
        }
        val encrypted = encrypt(obj.toString()) ?: return
        p.edit().putString(KEY_SESSION_BLOB, encrypted).apply()
    }

    /** Simpan ke memori saja, tanpa tulis disk. Dipakai untuk pembaruan cookie yang sering. */
    override fun remember(session: YonsoundSession) {
        memorySession = session
    }

    override fun persist(session: YonsoundSession) = save(session)

    fun clear() {
        memorySession = null
        prefs?.edit()?.remove(KEY_SESSION_BLOB)?.apply()
    }

    private fun getOrCreateKey(): SecretKey = synchronized(keyLock) {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        keyGen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        keyGen.generateKey()
    }

    private fun encrypt(plaintext: String): String? = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val combined = ByteArray(1 + iv.size + ciphertext.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
        Base64.encodeToString(combined, Base64.NO_WRAP)
    }.getOrNull()

    private fun decrypt(encoded: String): String? = runCatching {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        val ivLen = combined[0].toInt() and 0xFF
        val iv = combined.copyOfRange(1, 1 + ivLen)
        val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
    }.getOrNull()

    companion object {
        private const val PREFS_NAME = "yonsound_ytm_auth"
        private const val KEY_SESSION_BLOB = "session_v1"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "yonsound_ytm_cookie_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val YTM_ORIGIN = YonsoundAuthSigner.YTM_ORIGIN

        fun parseSapisid(cookieHeader: String): String? =
            YonsoundAuthSigner.parseSapisid(cookieHeader)

        fun computeSapisidHash(
            sapisid: String,
            origin: String = YTM_ORIGIN,
            timestampSec: Long = System.currentTimeMillis() / 1000L
        ): String = YonsoundAuthSigner.computeSapisidHash(sapisid, origin, timestampSec)
    }
}
