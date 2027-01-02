package com.example.live

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import com.example.data.security.CredentialStore

internal class LiveKeyStore(context: Context) {
    private val prefs = context.getSharedPreferences("gemini_live_credentials", Context.MODE_PRIVATE)
    private val legacy = CredentialStore(context)
    private val alias = "lumina_live_gemini_key"
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun saveLocal(id: String, bytes: ByteArray) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val file = android.util.AtomicFile(java.io.File(directory, id))
        val out = file.startWrite()
        try { out.write(cipher.iv + cipher.doFinal(bytes)); file.finishWrite(out) }
        catch (e: Exception) { file.failWrite(out); throw e }
    }
    fun encryptedLocal(id: String): ByteArray? = runCatching {
        android.util.AtomicFile(java.io.File(directory, id)).readFully()
    }.getOrNull()
    private val directory = context.noBackupFilesDir
    fun forget(id: String) = android.util.AtomicFile(java.io.File(directory, id)).delete()
    fun local(id: String): ByteArray? = runCatching {
        val bytes = android.util.AtomicFile(java.io.File(directory, id)).readFully()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        cipher.doFinal(bytes.copyOfRange(12, bytes.size))
    }.getOrNull()
    fun save(value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(value.trim().toByteArray(Charsets.UTF_8))
        check(prefs.edit().putString("cipher", Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)).commit())
        legacy.saveApiKey("gemini", "")
        legacy.saveApiKey("groq", "")
        legacy.saveApiKey("huggingface", "")
    }
    fun load(): String = runCatching {
        val encoded = prefs.getString("cipher", null)
        if (encoded == null) {
            val old = legacy.getApiKey("gemini")
            if (old.isNotBlank()) save(old)
            old
        } else {
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
        }
    }.getOrDefault("")
    fun clear() { prefs.edit().clear().apply(); legacy.saveApiKey("gemini", "") }
}
