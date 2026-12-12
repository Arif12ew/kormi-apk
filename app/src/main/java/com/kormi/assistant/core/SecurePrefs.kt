package com.kormi.assistant.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object SecurePrefs {
    private const val PREF_NAME = "kormi_secure_prefs"
    private const val KEYSTORE_ALIAS = "kormi_api_key_aes"
    private const val KEY_PROVIDER = "ai_provider"
    private const val KEY_MODEL = "ai_model"
    private const val KEY_BASE_URL = "ai_base_url"
    private const val KEY_API_CIPHER = "ai_api_key_enc"
    private const val KEY_HANDS_FREE = "hands_free_mode"
    private const val KEY_BUBBLE_X = "bubble_x"
    private const val KEY_BUBBLE_Y = "bubble_y"

    const val PROVIDER_GEMINI = "gemini"
    const val PROVIDER_OPENAI_COMPAT = "openai_compat"
    const val PROVIDER_ANTHROPIC = "anthropic"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    private fun getOrCreateAesKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    fun saveApiKey(context: Context, rawKey: String) {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            prefs(context).edit().remove(KEY_API_CIPHER).apply()
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateAesKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
        val combined = Base64.encodeToString(iv + encrypted, Base64.NO_WRAP)
        prefs(context).edit().putString(KEY_API_CIPHER, combined).apply()
    }

    fun getApiKey(context: Context): String {
        val combined = prefs(context).getString(KEY_API_CIPHER, null) ?: return ""
        return try {
            val bytes = Base64.decode(combined, Base64.NO_WRAP)
            if (bytes.size <= 12) return ""
            val iv = bytes.copyOfRange(0, 12)
            val encrypted = bytes.copyOfRange(12, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateAesKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    fun saveAiConfig(context: Context, provider: String, model: String, baseUrl: String) {
        prefs(context).edit()
            .putString(KEY_PROVIDER, provider)
            .putString(KEY_MODEL, model.trim().ifEmpty { "gemini-2.5-flash" })
            .putString(KEY_BASE_URL, baseUrl.trim())
            .apply()
    }

    fun getProvider(context: Context): String =
        prefs(context).getString(KEY_PROVIDER, PROVIDER_GEMINI) ?: PROVIDER_GEMINI

    fun getModel(context: Context): String =
        prefs(context).getString(KEY_MODEL, "gemini-2.5-flash") ?: "gemini-2.5-flash"

    fun getBaseUrl(context: Context): String =
        prefs(context).getString(KEY_BASE_URL, "") ?: ""

    fun setHandsFree(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HANDS_FREE, enabled).apply()
    }

    fun isHandsFree(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HANDS_FREE, false)

    fun saveBubblePosition(context: Context, x: Int, y: Int) {
        prefs(context).edit().putInt(KEY_BUBBLE_X, x).putInt(KEY_BUBBLE_Y, y).apply()
    }

    fun getBubblePosition(context: Context): Pair<Int, Int> {
        val p = prefs(context)
        return Pair(p.getInt(KEY_BUBBLE_X, 24), p.getInt(KEY_BUBBLE_Y, 260))
    }
}
