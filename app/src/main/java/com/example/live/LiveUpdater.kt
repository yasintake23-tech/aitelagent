package com.example.live

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import android.content.pm.PackageInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

internal object LiveUpdater {
    private const val repo = "yasintake23-tech/aitelagent"
    private val client = OkHttpClient.Builder().callTimeout(5, TimeUnit.MINUTES).build()
    private const val cert = "f3963a598e944dc7eea7735967b1b45805b8d247c1619c839b9dd48a4c03d4af"
    data class Update(val code: Int, val title: String, val url: String, val size: Long)
    @Suppress("DEPRECATION")
    private fun signingFlag() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    @Suppress("DEPRECATION")
    private fun version(info: PackageInfo) = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    @Suppress("DEPRECATION")
    private fun signer(info: PackageInfo): String? {
        val signers = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        return signers?.singleOrNull()?.toByteArray()?.let {
            MessageDigest.getInstance("SHA-256").digest(it).joinToString("") { b -> "%02x".format(b.toInt() and 255) }
        }
    }
    @Suppress("DEPRECATION")
    private fun installed(context: Context) = context.packageManager.getPackageInfo(context.packageName, signingFlag())
    private fun requireReleaseSigner(context: Context): PackageInfo = installed(context).also {
        check(signer(it) == cert) { "Kurulu APK farklı imzalı. Otomatik güncelleme için Releases bölümündeki imzalı Erneys Asistan APK gerekli." }
    }
    internal fun newer(installed: Long, offered: Long) = offered > installed
    suspend fun check(context: Context): Update? = withContext(Dispatchers.IO) {
        val current = requireReleaseSigner(context)

        client.newCall(Request.Builder().url("https://api.github.com/repos/$repo/releases/latest").build()).execute().use { response ->
            check(response.code != 404) { "Henüz imzalı sürüm yayımlanmamış." }
            check(response.isSuccessful) { "Güncelleme sunucusu: HTTP ${response.code}" }
            val data = JSONObject(response.body?.string().orEmpty())
            val tag = data.optString("tag_name")
            val code = tag.removePrefix("v").toIntOrNull() ?: error("Sürüm numarası geçersiz")
            if (!newer(version(current), code.toLong())) return@withContext null
            val assets = data.getJSONArray("assets")
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                val url = "https://github.com/$repo/releases/download/$tag/lumina.apk"
                if (asset.optString("name") == "lumina.apk" && asset.optString("browser_download_url") == url)
                    return@withContext Update(code, data.optString("name"), url, asset.optLong("size"))
            }
            error("Yayımlanan sürümde imzalı APK bulunamadı")
        }
    }
    @Suppress("DEPRECATION")
    private fun validate(context: Context, file: File, code: Int) {
        val current = requireReleaseSigner(context)
        val info = context.packageManager.getPackageArchiveInfo(file.absolutePath, signingFlag()) ?: error("APK okunamadı")
        check(info.packageName == context.packageName && version(info) == code.toLong() &&
            newer(version(current), version(info)) && signer(info) == cert && signer(info) == signer(current)) {
            "APK imzası, paket veya sürüm doğrulanamadı"
        }
    }
    suspend fun download(context: Context, update: Update, progress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        requireReleaseSigner(context)
        check(newer(version(installed(context)), update.code.toLong())) { "Bu sürüm zaten kurulu." }
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val file = File(dir, "lumina-${update.code}.apk")
        if (file.isFile && file.length() == update.size && runCatching { validate(context, file, update.code) }.isSuccess) {
            progress(100); return@withContext file
        }
        file.delete()
        val tmp = File(dir, "download.apk")
        try {
            client.newCall(Request.Builder().url(update.url).build()).execute().use { response ->
                check(response.isSuccessful)
                val body = response.body ?: error("APK boş")
                val expected = update.size
                check(expected in 1..500_000_000)
                var total = 0L; var last = -1
                body.byteStream().use { input -> tmp.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        val n = input.read(buffer); if (n < 0) break
                        total += n; check(total <= expected); output.write(buffer, 0, n)
                        val percent = (total * 100 / expected).toInt()
                        if (percent != last) { last = percent; progress(percent) }
                    }
                } }
                check(total == expected)
            }
            validate(context, tmp, update.code)
            check(tmp.renameTo(file))
            file
        } finally { tmp.delete() }
    }
    fun install(context: Context, file: File, update: Update) {
        check(file.name == "lumina-${update.code}.apk" && file.length() == update.size) { "APK dosyası geçersiz." }
        validate(context, file, update.code)
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName)))
            return
        }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", file)
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
}

