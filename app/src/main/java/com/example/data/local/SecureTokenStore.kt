package com.example.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts OAuth tokens using Android Keystore AES-256-GCM before storing in SharedPreferences.
 * Never stores tokens or credentials in plaintext.
 */
class SecureTokenStore(context: Context) {

    private val prefs = context.getSharedPreferences("livepulse_secure_tokens", Context.MODE_PRIVATE)

    data class OAuthTokens(
        val accessToken: String = "",
        val refreshToken: String = "",
        val expiresAtMs: Long = 0L,
        val channelId: String = "",
        val channelTitle: String = ""
    ) {
        val isValid: Boolean
            get() = accessToken.isNotBlank() && System.currentTimeMillis() < (expiresAtMs - 60_000L)
    }

    fun saveTokens(tokens: OAuthTokens) {
        require(tokens.accessToken.isNotBlank()) { "Token de acesso vazio; os tokens existentes foram preservados." }

        val encryptedAccess = encrypt(tokens.accessToken)
        val encryptedRefresh = if (tokens.refreshToken.isNotBlank()) {
            encrypt(tokens.refreshToken)
        } else {
            prefs.getString(KEY_REFRESH, null)
        }

        val editor = prefs.edit()
            .putString(KEY_ACCESS, encryptedAccess)
            .putLong(KEY_EXPIRES, tokens.expiresAtMs)
            .putString(KEY_CHANNEL_ID, tokens.channelId)
            .putString(KEY_CHANNEL_TITLE, tokens.channelTitle)

        if (!encryptedRefresh.isNullOrBlank()) {
            editor.putString(KEY_REFRESH, encryptedRefresh)
        }

        check(editor.commit()) { "Não foi possível salvar os tokens com segurança." }
    }

    fun loadTokens(): OAuthTokens {
        val access = decrypt(prefs.getString(KEY_ACCESS, null))
        val refresh = decrypt(prefs.getString(KEY_REFRESH, null))
        return OAuthTokens(
            accessToken = access,
            refreshToken = refresh,
            expiresAtMs = prefs.getLong(KEY_EXPIRES, 0L),
            channelId = prefs.getString(KEY_CHANNEL_ID, "") ?: "",
            channelTitle = prefs[KEY_CHANNEL_TITLE] ?: ""
        )
    }

    fun clearTokens() {
        check(
            prefs.edit()
                .remove(KEY_ACCESS)
                .remove(KEY_REFRESH)
                .remove(KEY_EXPIRES)
                .remove(KEY_CHANNEL_ID)
                .remove(KEY_CHANNEL_TITLE)
                .commit()
        ) { "Não foi possível remover os tokens armazenados." }
    }

    private operator fun android.content.SharedPreferences.get(key: String): String? = getString(key, null)

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plainText: String): String {
        if (plainText.isBlank()) return ""
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            val combined = ByteBuffer.allocate(4 + iv.size + encrypted.size)
                .putInt(iv.size)
                .put(iv)
                .put(encrypted)
                .array()
            Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (error: Exception) {
            throw IllegalStateException("Falha ao criptografar os tokens OAuth.", error)
        }
    }

    private fun decrypt(encoded: String?): String {
        if (encoded.isNullOrBlank()) return ""
        return runCatching {
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            val buffer = ByteBuffer.wrap(bytes)
            val ivLen = buffer.int
            if (ivLen <= 0 || ivLen > 32) return ""
            val iv = ByteArray(ivLen)
            buffer.get(iv)
            val cipherBytes = ByteArray(buffer.remaining())
            buffer.get(cipherBytes)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        }.getOrDefault("")
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "livepulse_oauth_aes_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_ACCESS = "enc_access_token"
        private const val KEY_REFRESH = "enc_refresh_token"
        private const val KEY_EXPIRES = "expires_at_ms"
        private const val KEY_CHANNEL_ID = "channel_id"
        private const val KEY_CHANNEL_TITLE = "channel_title"
    }
}
