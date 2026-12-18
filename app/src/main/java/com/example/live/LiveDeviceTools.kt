package com.example.live

import android.content.Context
import android.content.Intent
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.SystemClock
import com.example.agent.brain.SafetyGuardian
import com.example.agent.core.ScreenFingerprintGenerator
import com.example.service.AiDeviceAccessibilityService
import com.example.service.ScreenSnapshot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

internal class LiveDeviceTools(private val context: Context, private val enabled: () -> Boolean) {
    private var observation: ScreenSnapshot? = null
    private var observationId = ""
    private var observedAt = 0L
    private var failures = 0
    private var steps = 0
    private fun fingerprint(s: ScreenSnapshot) = ScreenFingerprintGenerator.generateFingerprint(s).value
    private fun blocked(message: String) = json("ok" to false, "error" to message)
    private fun sensitive(s: ScreenSnapshot): Boolean {
        val pkg = s.packageName.lowercase(Locale.ROOT)
        val risky = listOf("bank", "wallet", "password", "authenticator", "packageinstaller", "permissioncontroller")
        val words = listOf("password", "şifre", "parola", "pin kodu", "payment", "ödeme", "satın al", "purchase", "credit card", "kredi kartı")
        return risky.any { pkg.contains(it) } || s.texts.any { t -> words.any { t.lowercase(Locale.ROOT).contains(it) } }
    }
    private fun summary(s: ScreenSnapshot): JSONObject {
        if (sensitive(s) || s.packageName == context.packageName) return blocked("Bu ekran elle kullanılmalı.")
        observation = s
        observationId = java.util.UUID.randomUUID().toString()
        observedAt = SystemClock.elapsedRealtime()
        return json("ok" to true, "screen_id" to observationId, "package" to s.packageName,
            "texts" to JSONArray(s.texts.take(35).map { it.take(160) }),
            "nodes" to JSONArray().apply {
                s.clickableNodes.take(80).forEachIndexed { i, n ->
                    put(json("id" to i, "label" to n.text.ifBlank { n.contentDescription }.take(160),
                        "view_id" to n.viewId, "bounds" to n.bounds.flattenToString()))
                }
            }, "editable_count" to s.editableNodes.size)
    }
    private fun validTarget(label: String): Boolean {
        val l = label.lowercase(Locale.ROOT)
        return l.isNotBlank() && listOf("send", "gönder", "sil", "delete", "pay", "satın", "purchase", "confirm", "onay", "install", "yükle", "izin ver", "allow", "share", "paylaş", "call", "ara", "transfer", "subscribe", "abone", "reset", "sıfırla").none { l == it || l.startsWith("$it ") }
    }
    suspend fun execute(name: String, args: JSONObject): JSONObject = withContext(Dispatchers.Main) {
        if (!enabled()) return@withContext blocked("Ekran paylaşımı ve cihaz kontrolü açık değil.")
        val svc = AiDeviceAccessibilityService.instance ?: return@withContext blocked("Erişilebilirlik izni kapalı.")
        if (name == "read_screen") return@withContext summary(svc.inspectCurrentScreen())
        if (steps >= 30 || failures >= 3) return@withContext blocked("Kontrol güvenlik sınırına ulaştı. Oturumu yeniden başlatın.")
        val before = svc.inspectCurrentScreen()
        if (sensitive(before)) return@withContext blocked("Hassas ekran: işlemi kullanıcı yapmalı.")
        val beforeFp = fingerprint(before)
        if (name != "open_app") {
            val old = observation
            if (old == null || args.optString("screen_id") != observationId || SystemClock.elapsedRealtime() - observedAt > 15000 ||
                fingerprint(old) != beforeFp || old.clickableNodes.take(80) != before.clickableNodes.take(80))
                return@withContext blocked("Ekran değişti veya kimlik geçersiz. read_screen çağır.")
            if (before.packageName == context.packageName) return@withContext blocked("Lumina ayarları otomatik değiştirilemez.")
        }
        if (!enabled()) return@withContext blocked("Kontrol kapatıldı.")
        steps++
        var expectedPackage: String? = null
        val executed = when (name) {
            "click_node" -> {
                val i = args.optInt("node_id", -1)
                val node = before.clickableNodes.take(80).getOrNull(i)
                    ?: return@withContext blocked("Geçersiz düğme.")
                val label = node.text.ifBlank { node.contentDescription }
                if (!validTarget(label) || !SafetyGuardian.evaluateAction("CLICK_NODE", label, node, before).allowed)
                    return@withContext blocked("Bu düğme güvenli değil; kullanıcı elle işlem yapmalı.")
                svc.performNativeNodeClick(node)
            }
            "type_text" -> {
                val text = args.optString("text")
                if (before.editableNodes.size != 1 || text.isBlank() || text.length > 1000 ||
                    !SafetyGuardian.evaluateAction("TYPE_TEXT", text, snapshot = before).allowed)
                    return@withContext blocked("Tek, güvenli ve belirli metin alanı gerekli.")
                svc.typeTextIntoNode(text)
            }
            "navigate" -> when (args.optString("direction")) {
                "home" -> svc.pressHome()
                "back" -> svc.pressBack()
                "up", "down", "left", "right" -> swipe(svc, args.optString("direction"))
                else -> return@withContext blocked("Geçersiz yön.")
            }
            "open_app" -> {
                val query = args.optString("app_name").trim()
                val pm = context.packageManager
                val matches = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                    .filter { it.loadLabel(pm).toString().equals(query, ignoreCase = true) }
                    .distinctBy { it.activityInfo.packageName }
                val match = matches.singleOrNull() ?: return@withContext blocked("Uygulama adı bulunamadı veya belirsiz.")
                val pkg = match.activityInfo.packageName
                expectedPackage = pkg
                if (pkg == context.packageName || listOf("bank", "wallet", "authenticator", "password").any { pkg.contains(it, true) })
                    return@withContext blocked("Bu uygulamayı kullanıcı açmalı.")
                runCatching {
                    svc.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                        .setClassName(pkg, match.activityInfo.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                }.getOrDefault(false)
            }
            else -> return@withContext blocked("Bilinmeyen araç.")
        }
        if (!executed) { failures++; return@withContext blocked("Android eylemi kabul etmedi.") }
        svc.awaitScreenSettled(1100, 250)
        val after = svc.inspectCurrentScreen()
        val changed = fingerprint(after) != beforeFp
        val verified = if (name == "open_app") after.packageName == expectedPackage else if (name == "type_text") after.editableNodes.any { it.text == args.optString("text") } ||
            after.texts.any { it == args.optString("text") } else changed
        failures = if (verified) 0 else failures + 1
        observation = null
        json("ok" to verified, "dispatched" to true, "screen_changed" to changed,
            "status" to if (verified) "Gözlenen ekran değişikliği; ana hedefi ayrıca doğrula." else "Eylem kabul edildi, sonuç kesin doğrulanamadı.",
            "screen" to summary(after))
    }
    private suspend fun swipe(svc: AiDeviceAccessibilityService, direction: String): Boolean {
        val dm = svc.resources.displayMetrics
        val w = dm.widthPixels.toFloat(); val h = dm.heightPixels.toFloat()
        val path = Path().apply {
            when (direction) {
                "up" -> { moveTo(w*.5f,h*.72f); lineTo(w*.5f,h*.3f) }
                "down" -> { moveTo(w*.5f,h*.3f); lineTo(w*.5f,h*.72f) }
                "left" -> { moveTo(w*.8f,h*.5f); lineTo(w*.2f,h*.5f) }
                else -> { moveTo(w*.2f,h*.5f); lineTo(w*.8f,h*.5f) }
            }
        }
        val done = CompletableDeferred<Boolean>()
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 320)).build()
        if (!svc.dispatchGesture(gesture, object : android.accessibilityservice.AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) { done.complete(true) }
            override fun onCancelled(gestureDescription: GestureDescription?) { done.complete(false) }
        }, null)) return false
        return withTimeoutOrNull(2000) { done.await() } ?: false
    }
}
