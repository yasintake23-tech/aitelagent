package com.example.live

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal class LiveMemoryStore(context: Context) {
    private val context = context.applicationContext
    private val vault = LiveKeyStore(this.context)
    private val meta = this.context.getSharedPreferences("assistant_memory_export", Context.MODE_PRIVATE)
    companion object {
        private val lock = Any()
        private const val ID = "assistant_memory"
        private const val FILE_NAME = "Erneys-Hafiza.enc"
        const val LOCATION = "Download/Erneys Asistan/Erneys-Hafiza.enc"
    }
    private fun readUnsafe(): AssistantMemory {
        val bytes = vault.local(ID) ?: run {
            check(vault.encryptedLocal(ID) == null) { "Hafıza şifresi çözülemedi" }
            return AssistantMemory()
        }
        val json = JSONObject(bytes.toString(Charsets.UTF_8))
        val list = json.optJSONArray("notes") ?: JSONArray()
        return AssistantMemory(json.optString("address", "Patron").take(48).ifBlank { "Patron" },
            (0 until list.length()).map { list.optString(it).take(300) }.filter { it.isNotBlank() }.takeLast(32))
    }
    fun read(): AssistantMemory = synchronized(lock) { readUnsafe() }
    private fun writeUnsafe(memory: AssistantMemory) {
        vault.saveLocal(ID, JSONObject().put("version", 1).put("address", memory.address)
            .put("notes", JSONArray(memory.notes)).toString().toByteArray(Charsets.UTF_8))
    }
    fun ensure(): AssistantMemory = synchronized(lock) {
        val memory = readUnsafe()
        if (vault.encryptedLocal(ID) == null) writeUnsafe(memory)
        memory
    }
    fun update(directive: MemoryDirective): AssistantMemory = synchronized(lock) {
        val value = LiveMemoryRules.apply(readUnsafe(), directive)
        writeUnsafe(value)
        value
    }
    fun reset(): AssistantMemory = synchronized(lock) { AssistantMemory().also { writeUnsafe(it) } }
    fun mirror(): Boolean = synchronized(lock) {
        runCatching {
            val bytes = vault.encryptedLocal(ID) ?: error("Hafıza henüz oluşturulmadı")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val old = meta.getString("uri", null)?.let(Uri::parse)
                val updated = old != null && runCatching {
                    resolver.openOutputStream(old, "rwt")!!.use { it.write(bytes) }
                    true
                }.getOrDefault(false)
                if (!updated) {
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, FILE_NAME)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Erneys Asistan/")
                        put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }) ?: error("Download dosyası oluşturulamadı")
                    try {
                        resolver.openOutputStream(uri, "w")!!.use { it.write(bytes) }
                        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                        meta.edit().putString("uri", uri.toString()).apply()
                    } catch (e: Exception) {
                        resolver.delete(uri, null, null)
                        throw e
                    }
                }
            } else {
                val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: error("Depolama yok"), "Erneys Asistan")
                check(dir.isDirectory || dir.mkdirs())
                val file = android.util.AtomicFile(File(dir, FILE_NAME))
                val out = file.startWrite()
                try { out.write(bytes); file.finishWrite(out) } catch (e: Exception) { file.failWrite(out); throw e }
            }
            true
        }.getOrDefault(false)
    }
}
