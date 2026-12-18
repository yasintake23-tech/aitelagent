package com.example.live

import android.content.Context
import android.content.Intent
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.SystemClock
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import android.graphics.Rect
import com.example.service.ScreenNodeData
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
    fun resetTask() { observation = null; observationId = ""; steps = 0; failures = 0 }
    private fun fingerprint(s: ScreenSnapshot) = ScreenFingerprintGenerator.generateFingerprint(s).value
    private fun nodes(s: ScreenSnapshot) = s.clickableNodes.filter { it.isClickable || it.isEditable || it.text.isNotBlank() || it.contentDescription.isNotBlank() }.take(80)
    private fun label(n: ScreenNodeData) = n.text.ifBlank { n.contentDescription }.ifBlank { n.viewId }
    private fun findLiveNode(root: AccessibilityNodeInfo?, wanted: ScreenNodeData): AccessibilityNodeInfo? {
        if (root == null) return null
        val bounds = Rect()
        root.getBoundsInScreen(bounds)
        val id = root.viewIdResourceName?.substringAfterLast("/")?.take(40) ?: ""
        val sameLabel = (wanted.viewId.isNotBlank() && id == wanted.viewId) ||
            (wanted.text.isNotBlank() && root.text?.toString()?.trim()?.take(80) == wanted.text) ||
            (wanted.contentDescription.isNotBlank() && root.contentDescription?.toString()?.trim()?.take(80) == wanted.contentDescription)
        if (root.isVisibleToUser && !root.isPassword && bounds == wanted.bounds && sameLabel &&
            root.packageName?.toString() == wanted.packageName) return root
        for (i in 0 until root.childCount) findLiveNode(root.getChild(i), wanted)?.let { return it }
        return null
    }
    private fun safeField(node: AccessibilityNodeInfo): Boolean =
        node.isEditable && !node.isPassword && node.isVisibleToUser &&
            !listOf("password", "parola", "şifre", "otp", "pin", "card_number", "cvv").any {
                ((node.viewIdResourceName ?: "") + " " + (node.contentDescription ?: "")).contains(it, true)
            }
    private fun appMatches(query: String): List<android.content.pm.ResolveInfo> {
        val normalized = query.trim().lowercase(Locale("tr", "TR"))
        val pm = context.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .distinctBy { it.activityInfo.packageName }
        val exact = apps.filter { it.loadLabel(pm).toString().lowercase(Locale("tr", "TR")) == normalized ||
            it.activityInfo.packageName.equals(query.trim(), true) }
        if (exact.isNotEmpty()) return exact
        return apps.filter { normalized.isBlank() || it.loadLabel(pm).toString().lowercase(Locale("tr", "TR")).contains(normalized) ||
            it.activityInfo.packageName.contains(query.trim(), true) }
    }
    private fun blocked(message: String) = json("ok" to false, "error" to message)
    private fun sensitive(s: ScreenSnapshot): Boolean {
        if (s.packageName == context.packageName) return false
        val pkg = s.packageName.lowercase(Locale.ROOT)
        val risky = listOf("bank", "wallet", "password", "authenticator", "packageinstaller", "permissioncontroller")
        val words = listOf("password", "şifre", "parola", "pin kodu", "payment", "ödeme", "satın al", "purchase", "credit card", "kredi kartı")
        return risky.any { pkg.contains(it) } || s.texts.any { t -> words.any { t.lowercase(Locale.ROOT).contains(it) } }
    }
    private fun summary(s: ScreenSnapshot): JSONObject {
        observation = null
        if (sensitive(s)) return blocked("Hassas ekran: kullanıcı devam etmeli.")
        if (s.packageName.isBlank() || s.nodeCount == 0) return blocked("Erişilebilirlik ekranı henüz hazır değil. Yeniden oku.")
        observation = s
        observationId = java.util.UUID.randomUUID().toString()
        observedAt = SystemClock.elapsedRealtime()
        return json("ok" to true, "screen_id" to observationId, "package" to s.packageName,
            "own_screen" to (s.packageName == context.packageName),
            "texts" to JSONArray(if (s.packageName == context.packageName) listOf("Lumina açık. open_app ile uygulama aç veya navigate home kullan.") else s.texts.take(35).map { it.take(160) }),
            "nodes" to JSONArray().apply {
                if (s.packageName != context.packageName) nodes(s).forEachIndexed { i, n ->
                    put(json("id" to i, "label" to label(n).take(160), "clickable" to n.isClickable,
                        "view_id" to n.viewId, "bounds" to n.bounds.flattenToString()))
                }
            }, "editable_fields" to JSONArray().apply {
                if (s.packageName != context.packageName) s.editableNodes.forEachIndexed { i, n ->
                    put(json("id" to i, "label" to label(n), "view_id" to n.viewId, "bounds" to n.bounds.flattenToString()))
                }
            })
    }
    private fun validTarget(label: String): Boolean {
        val l = label.lowercase(Locale.ROOT)
        return l.isNotBlank() && listOf("send", "gönder", "sil", "delete", "pay", "satın", "purchase", "confirm", "onay", "install", "yükle", "izin ver", "allow", "share", "paylaş", "call", "telefon et", "transfer", "subscribe", "abone", "reset", "sıfırla").none { l == it || l.startsWith("$it ") }
    }
    suspend fun execute(name: String, args: JSONObject): JSONObject = withContext(Dispatchers.Main) {
        if (!enabled()) return@withContext blocked("Ekran paylaşımı ve cihaz kontrolü açık değil.")
        val svc = AiDeviceAccessibilityService.instance ?: return@withContext blocked("Erişilebilirlik izni kapalı.")
        if (name == "read_screen") return@withContext summary(svc.inspectCurrentScreen())
        if (name == "list_apps") return@withContext json("ok" to true, "apps" to JSONArray().apply {
            appMatches(args.optString("query")).take(60).forEach {
                put(json("name" to it.loadLabel(context.packageManager).toString(), "package" to it.activityInfo.packageName))
            }
        })
        if (steps >= 30 || failures >= 3) return@withContext blocked("Kontrol güvenlik sınırına ulaştı. Oturumu yeniden başlatın.")
        val before = svc.inspectCurrentScreen()
        val leavingScreen = name == "navigate" && args.optString("direction") in setOf("home", "back")
        if (sensitive(before) && !leavingScreen) return@withContext blocked("Hassas ekran: işlemi kullanıcı yapmalı.")
        val beforeFp = fingerprint(before)
        if (name != "open_app" && !leavingScreen) {
            val old = observation
            if (old == null || args.optString("screen_id") != observationId || SystemClock.elapsedRealtime() - observedAt > 15000 ||
                old.packageName != before.packageName || old.activityName != before.activityName)
                return@withContext blocked("Ekran değişti veya kimlik geçersiz. read_screen çağır.")
            if (before.packageName == context.packageName) return@withContext blocked("Lumina ayarları otomatik değiştirilemez.")
        }
        if (!enabled()) return@withContext blocked("Kontrol kapatıldı.")
        steps++
        var expectedPackage: String? = null
        val executed = when (name) {
            "click_node" -> {
                val i = args.optInt("node_id", -1)
                val observed = observation?.let { nodes(it).getOrNull(i) }
                    ?: return@withContext blocked("Geçersiz düğme. Ekranı yeniden oku.")
                val node = nodes(before).firstOrNull { it == observed }
                    ?: return@withContext blocked("Hedef değişti. read_screen çağır.")
                val label = label(node)
                if (!validTarget(label) || !SafetyGuardian.evaluateAction("CLICK_NODE", label, node, before).allowed)
                    return@withContext blocked("Bu düğme güvenli değil; kullanıcı elle işlem yapmalı.")
                val native = findLiveNode(svc.rootInActiveWindow, node)
                    ?: return@withContext blocked("Düğme artık görünür değil. Yeniden oku.")
                if (native.isClickable) native.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                else {
                    val parent = native.parent
                    if (parent != null && parent.isClickable && !parent.isPassword &&
                        SafetyGuardian.evaluateAction("CLICK_NODE", parent.text?.toString() ?: parent.contentDescription?.toString(), snapshot = before).allowed &&
                        validTarget(parent.text?.toString()?.takeIf { it.isNotBlank() } ?: parent.contentDescription?.toString()?.takeIf { it.isNotBlank() } ?: label))
                        parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    else native.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
            }
            "type_text", "submit_search" -> {
                val fieldId = args.optInt("field_id", -1)
                val selected = observation?.editableNodes?.getOrNull(fieldId)
                    ?: return@withContext blocked("Geçersiz alan; editable_fields listesini oku.")
                val field = before.editableNodes.firstOrNull { it == selected }
                    ?: return@withContext blocked("Metin alanı değişti. Ekranı yeniden oku.")
                val native = findLiveNode(svc.rootInActiveWindow, field)
                    ?: return@withContext blocked("Metin alanı artık görünür değil.")
                if (!safeField(native)) return@withContext blocked("Hassas veya düzenlenemeyen alan.")
                if (name == "type_text") {
                    val text = args.optString("text")
                    if (text.isBlank() || text.length > 1000 ||
                        !SafetyGuardian.evaluateAction("TYPE_TEXT", label(field), field, before).allowed)
                        return@withContext blocked("Güvenli bir metin alanı gerekli.")
                    native.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                    native.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
                    })
                } else {
                    val description = (field.viewId + " " + field.contentDescription + " " + (if (Build.VERSION.SDK_INT >= 26) native.hintText ?: "" else "")).lowercase(Locale.ROOT)
                    if (Build.VERSION.SDK_INT < 30 || !SafetyGuardian.evaluateAction("TYPE_TEXT", label(field), field, before).allowed ||
                        listOf("search", "ara", "arama").none { description.contains(it) })
                        return@withContext blocked("Bu alan arama alanı olarak doğrulanmadı. Ekrandaki Arama düğmesini kullan.")
                    native.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                }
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
                val matches = appMatches(query)
                val match = matches.singleOrNull() ?: return@withContext json("ok" to false, "error" to "Uygulama adı bulunamadı veya belirsiz; list_apps ile ara.", "candidates" to JSONArray(matches.take(10).map { it.loadLabel(pm).toString() }))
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
        svc.awaitScreenSettled(if (name == "open_app") 2200 else 1400, 300)
        val after = svc.inspectCurrentScreen()
        val changed = fingerprint(after) != beforeFp
        val verified = if (name == "open_app") after.packageName == expectedPackage else if (name == "type_text") after.editableNodes.any { it.text == args.optString("text") } ||
            after.texts.any { it == args.optString("text") } else changed
        failures = 0
        observation = null
        json("ok" to verified, "dispatched" to true, "screen_changed" to changed,
            "status" to if (verified) "Gözlenen ekran değişikliği; ana hedefi ayrıca doğrula." else "Android eylemi kabul etti; tekrar etme, yeni ekranı inceleyip sonucu doğrula.",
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
