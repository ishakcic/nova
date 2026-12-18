package com.novadesk.launcher

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore (AES-256-GCM) ile hassas ayarları (ör. Hotspot WPA2 parolası)
 * harici bağımlılık olmadan şifreli olarak saklar. (minSdk 24 uyumlu)
 */
object SecureStore {
    private const val PREFS_NAME = "novadesk_sys"
    private const val KEY_ALIAS = "novadesk_secure_key_v1"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_LENGTH_BYTES = 12
    private const val TAG_LENGTH_BITS = 128
    private const val ENC_PREFIX = "enc1:"

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    fun putString(ctx: Context, key: String, value: String): Boolean {
        return try {
            val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (value.isEmpty()) {
                prefs.edit().remove(key).apply()
                return true
            }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val ct = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(iv.size + ct.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(ct, 0, combined, iv.size, ct.size)
            val encoded = ENC_PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
            prefs.edit().putString(key, encoded).apply()
            true
        } catch (e: Throwable) {
            DiagLog.log("SecureStore", "Şifreleme hatası ($key): ${e.javaClass.simpleName}")
            false
        }
    }

    fun getString(ctx: Context, key: String, default: String = ""): String {
        return try {
            val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(key, null) ?: return default
            if (!raw.startsWith(ENC_PREFIX)) {
                // Eski sürümden kalan düz metin değeri otomatik şifreli biçime taşı.
                if (raw.isNotEmpty()) putString(ctx, key, raw)
                return raw
            }
            val combined = Base64.decode(raw.removePrefix(ENC_PREFIX), Base64.NO_WRAP)
            if (combined.size <= IV_LENGTH_BYTES) return default
            val iv = combined.copyOfRange(0, IV_LENGTH_BYTES)
            val ct = combined.copyOfRange(IV_LENGTH_BYTES, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        } catch (e: Throwable) {
            DiagLog.log("SecureStore", "Çözme hatası ($key): ${e.javaClass.simpleName}")
            default
        }
    }
}
