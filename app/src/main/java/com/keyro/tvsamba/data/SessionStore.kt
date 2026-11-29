package com.keyro.tvsamba.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SessionStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun save(config: ConnectionConfig) {
        val (cipherText, iv) = encrypt(config.password)
        prefs.edit()
            .putString(KEY_HOST, config.host.trim())
            .putInt(KEY_PORT, config.port)
            .putString(KEY_SHARE, config.share.trim())
            .putString(KEY_USERNAME, config.username.trim())
            .putString(KEY_PASSWORD_CIPHER, cipherText)
            .putString(KEY_PASSWORD_IV, iv)
            .apply()
    }

    fun load(): ConnectionConfig? {
        val host = prefs.getString(KEY_HOST, null) ?: return null
        val share = prefs.getString(KEY_SHARE, null) ?: return null
        val cipherText = prefs.getString(KEY_PASSWORD_CIPHER, null) ?: return null
        val iv = prefs.getString(KEY_PASSWORD_IV, null) ?: return null

        return runCatching {
            ConnectionConfig(
                host = host,
                port = prefs.getInt(KEY_PORT, 445),
                share = share,
                username = prefs.getString(KEY_USERNAME, "").orEmpty(),
                password = decrypt(cipherText, iv),
            )
        }.getOrNull()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private fun encrypt(value: String): Pair<String, String> {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(encrypted, Base64.NO_WRAP) to
            Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
    }

    private fun decrypt(
        cipherText: String,
        ivText: String,
    ): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val iv = Base64.decode(ivText, Base64.NO_WRAP)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        val encrypted = Base64.decode(cipherText, Base64.NO_WRAP)
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        if (keyStore.containsAlias(KEY_ALIAS)) {
            (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec =
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private companion object {
        const val PREFS_NAME = "tv_smb_session"
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val KEY_ALIAS = "tv_smb_session_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"

        const val KEY_HOST = "host"
        const val KEY_PORT = "port"
        const val KEY_SHARE = "share"
        const val KEY_USERNAME = "username"
        const val KEY_PASSWORD_CIPHER = "password_cipher"
        const val KEY_PASSWORD_IV = "password_iv"
    }
}
