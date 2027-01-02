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
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

internal class LiveDeviceTools(private val context: Context, private val frameAt: () -> Long, private val frameSize: () -> Pair<Int, Int>?, private val autoApproval: (String) -> Boolean, private val experimentalDownloads: () -> Boolean = { false }, private val enabled: () -> Boolean) {
    private var observation: ScreenSnapshot? = null
    private var observationId = ""
    private var observedAt = 0L
    private data class Observation(val screen: ScreenSnapshot, val time: Long)
    private val observations = LinkedHashMap<String, Observation>()
    private var lastGestureAt = 0L
    private var failures = 0
    private var steps = 0
    private data class Approval(val node: ScreenNodeData, val screen: ScreenSnapshot, val text: String, val expires: Long)
    private var pending: Approval? = null
    private val recovery = LiveRecovery()
    private val uncertainAuto = LinkedHashSet<String>()
    fun cancelApproval() { pending = null }
    private fun screenMatches(a: ScreenSnapshot, b: ScreenSnapshot) =
        a.packageName == b.packageName && a.activityName == b.activityName && a.texts == b.texts &&
            a.clickableNodes == b.clickableNodes && a.editableNodes == b.editableNodes
    private fun approvalKind(pkg: String, node: ScreenNodeData): String? {
        val kind = LiveActionPolicy.approvalKind(pkg, node.text) ?: LiveActionPolicy.approvalKind(pkg, node.contentDescription) ?:
            (if (LiveActionPolicy.isWhatsApp(pkg) && node.isClickable) LiveActionPolicy.approvalKind(pkg, node.viewId) else null)
        return if (kind == "Tarayıcı dosya indirme" && !experimentalDownloads()) null else kind
    }
    private suspend fun requestApproval(node: ScreenNodeData, screen: ScreenSnapshot, kind: String): JSONObject {
        val details = screen.texts.filter { it.isNotBlank() }.take(8).joinToString(" • ").take(220)
        val draft = if (screen.packageName in setOf("com.whatsapp", "com.whatsapp.w4b")) screen.editableNodes.map { it.text }.filter { it.isNotBlank() }.joinToString(" ").take(250) else ""
        val text = "$kind — ${label(node)}\nEkran: $details" + if (draft.isNotBlank()) "\nMesaj: $draft" else ""
        val autoKey = "$kind:${fingerprint(screen)}"
        if (autoKey in uncertainAuto) return blocked("Önceki otomatik işlem kesin doğrulanmadı; tekrar etme. Sonucu kontrol et.")
        pending = Approval(node, screen, text, SystemClock.elapsedRealtime() + 90000)
        if (autoApproval(kind) && !sensitive(screen) && !LiveActionPolicy.paymentScreen(screen.texts)) {
            com.example.data.security.AgentLogStore.record(context, "INFO", "GeminiLive", "Ön izin kapsamındaki işlem: $kind")
            // Reserve this exact action before dispatch, even if the connection drops mid-flight.
            uncertainAuto.add(autoKey)
            while (uncertainAuto.size > 64) uncertainAuto.remove(uncertainAuto.first())
            val result = resolveApproval(true).put("auto_authorized", true)
            if (result.optBoolean("ok") || !result.optBoolean("dispatched")) uncertainAuto.remove(autoKey)
            return result
        }
        return json("ok" to false, "confirmation_required" to true, "confirmation_text" to text,
            "status" to "Kullanıcının gerçek onayını bekle; başka eylem yapma.")
    }
    suspend fun resolveApproval(approved: Boolean): JSONObject = withContext(Dispatchers.Main) {
        val action = pending ?: return@withContext blocked("Bekleyen onay yok.")
        pending = null
        if (!approved) return@withContext blocked("Kullanıcı işlemi reddetti.")
        if (!enabled() || SystemClock.elapsedRealtime() > action.expires) return@withContext blocked("Onay süresi doldu veya kontrol kapalı.")
        val svc = AiDeviceAccessibilityService.instance ?: return@withContext blocked("Erişilebilirlik kapalı.")
        val now = svc.inspectCurrentScreen()
        if (sensitive(now) || LiveActionPolicy.paymentScreen(now.texts) || !screenMatches(action.screen, now) ||
            approvalKind(now.packageName, action.node) == null)
            return@withContext blocked("Ekran değişti; işlem yapılmadı. Yeni onay iste.")
        val native = findLiveNode(svc.rootInActiveWindow, action.node)
            ?: return@withContext blocked("Onaylanan hedef artık görünmüyor.")
        val clickTarget = if (native.isClickable) native else native.parent?.takeIf {
            it.isClickable && !it.isPassword && it.packageName == native.packageName
        }
        if (!enabled() || clickTarget == null || !clickTarget.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            return@withContext blocked("Onaylanan düğmeye basılamadı.")
        lastGestureAt = SystemClock.elapsedRealtime()
        delay(350)
        svc.awaitScreenSettled(2000, 300)
        val after = svc.inspectCurrentScreen()
        val isMessage = LiveActionPolicy.isWhatsApp(now.packageName)
        val draft = now.editableNodes.map { it.text }.filter { it.isNotBlank() }
        val verified = if (isMessage) draft.isNotEmpty() && after.packageName == now.packageName &&
            after.editableNodes.isNotEmpty() && after.editableNodes.none { it.text in draft }
            else fingerprint(after) != fingerprint(now)
        return@withContext json("ok" to verified, "dispatched" to true, "verified" to verified, "screen_changed" to (fingerprint(after) != fingerprint(now)), "screen" to summary(after),
            "status" to if (verified) "Onaylanan eylemin sonucu ekranda görüldü." else
                "Android onaylı eylemi kabul etti, sonuç henüz doğrulanamadı. Tekrar gönderme/silme/yükleme yapma; ekranı incele.")
    }
    fun invalidateObservation() { observation = null; observationId = ""; observations.clear() }
    fun resetTask() { pending = null; invalidateObservation(); steps = 0; failures = 0; recovery.clear(); uncertainAuto.clear() }
    private fun fingerprint(s: ScreenSnapshot) = ScreenFingerprintGenerator.generateFingerprint(s).value
    private fun isStoreSearchNode(n: ScreenNodeData): Boolean =
        !n.isEditable && (LiveActionPolicy.isPlayStoreSearchControl(n.packageName, n.text) ||
            LiveActionPolicy.isPlayStoreSearchControl(n.packageName, n.contentDescription))
    private fun nodes(s: ScreenSnapshot): List<ScreenNodeData> {
        val visible = s.clickableNodes.filter { it.isClickable || it.isEditable || it.text.isNotBlank() || it.contentDescription.isNotBlank() }
        return (if (s.packageName == LiveActionPolicy.PLAY_STORE) visible.sortedBy { !isStoreSearchNode(it) } else visible).take(80)
    }
    private suspend fun clickStoreSearch(svc: AiDeviceAccessibilityService, before: ScreenSnapshot, node: ScreenNodeData): JSONObject {
        if (!enabled() || before.packageName != LiveActionPolicy.PLAY_STORE || sensitive(before) || !isStoreSearchNode(node))
            return blocked("Arama düğmesi doğrulanamadı; ekranı yeniden oku.")
        val native = findLiveNode(svc.rootInActiveWindow, node) ?: return blocked("Arama düğmesi artık görünmüyor; ekranı yeniden oku.")
        if (native.isPassword || !native.isVisibleToUser || native.packageName?.toString() != LiveActionPolicy.PLAY_STORE ||
            !(LiveActionPolicy.isPlayStoreSearchControl(LiveActionPolicy.PLAY_STORE, native.text?.toString().orEmpty()) ||
              LiveActionPolicy.isPlayStoreSearchControl(LiveActionPolicy.PLAY_STORE, native.contentDescription?.toString().orEmpty())))
            return blocked("Güncel arama düğmesi doğrulanamadı.")
        val x = node.bounds.exactCenterX()
        val y = node.bounds.exactCenterY()
        if (node.bounds.isEmpty || LiveOverlay.blocks(x,y) || passwordAt(svc.rootInActiveWindow, x.toInt(), y.toInt()) || !enabled())
            return blocked("Arama düğmesi örtülü veya erişilemiyor.")
        val accepted = (native.isClickable && native.performAction(AccessibilityNodeInfo.ACTION_CLICK)) ||
            gesture(svc, Path().apply { moveTo(x,y) }, 90L)
        if (!accepted) return blocked("Arama düğmesi Android tarafından kabul edilmedi; search_play_store kullan.")
        lastGestureAt = SystemClock.elapsedRealtime()
        delay(250)
        svc.awaitScreenSettled(1800, 250)
        val after = svc.inspectCurrentScreen()
        val verified = after.packageName == LiveActionPolicy.PLAY_STORE && !sensitive(after) &&
            (fingerprint(after) != fingerprint(before) || after.editableNodes.isNotEmpty())
        return json("ok" to verified, "dispatched" to true, "verified" to verified, "screen_changed" to (fingerprint(after) != fingerprint(before)),
            "screen" to summary(after), "status" to if (verified) "Play Store araması açıldı" else "Arama açıldığı doğrulanamadı; search_play_store kullan.")
    }
    private fun label(n: ScreenNodeData) = n.text.ifBlank { n.contentDescription }.ifBlank { n.viewId }
    private fun findLiveNode(root: AccessibilityNodeInfo?, wanted: ScreenNodeData): AccessibilityNodeInfo? {
        if (root == null) return null
        val bounds = Rect()
        root.getBoundsInScreen(bounds)
        val id = root.viewIdResourceName?.substringAfterLast("/")?.take(40) ?: ""
        val sameLabel = (wanted.viewId.isBlank() && wanted.text.isBlank() && wanted.contentDescription.isBlank() && root.className?.toString() == wanted.className && root.isClickable == wanted.isClickable) ||
            (wanted.viewId.isNotBlank() && id == wanted.viewId) ||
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
    private suspend fun appMatches(query: String): List<android.content.pm.ResolveInfo> = withContext(Dispatchers.IO) {
        val normalized = query.trim().lowercase(Locale("tr", "TR"))
        val pm = context.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .distinctBy { it.activityInfo.packageName }
        val exact = apps.filter { it.loadLabel(pm).toString().lowercase(Locale("tr", "TR")) == normalized ||
            it.activityInfo.packageName.equals(query.trim(), true) }
        if (exact.isNotEmpty()) return@withContext exact
        apps.filter { normalized.isBlank() || it.loadLabel(pm).toString().lowercase(Locale("tr", "TR")).contains(normalized) ||
            it.activityInfo.packageName.contains(query.trim(), true) }
    }
    private fun blocked(message: String): JSONObject {
        com.example.data.security.AgentLogStore.record(context, "WARN", "GeminiLive", "Action blocked: $message")
        return json("ok" to false, "error" to message)
    }
    private fun sensitive(s: ScreenSnapshot): Boolean {
        if (s.packageName == context.packageName) return false
        val pkg = s.packageName.lowercase(Locale.ROOT)
        if (pkg == LiveActionPolicy.PLAY_STORE) return LiveActionPolicy.paymentScreen(s.texts) || s.editableNodes.any { it.viewId.contains("password", true) }
        val risky = listOf("bank", "wallet", "password", "authenticator", "packageinstaller", "permissioncontroller")
        val words = listOf("enter password", "şifrenizi girin", "parolanızı girin", "pin kodunu gir", "ödemeyi onayla", "confirm purchase", "kart numarası", "credit card number")
        return risky.any { pkg.contains(it) } || s.texts.any { t -> words.any { t.lowercase(Locale.ROOT).contains(it) } }
    }
    private fun summary(s: ScreenSnapshot): JSONObject {
        observation = null
        if (sensitive(s)) return blocked("Hassas ekran: kullanıcı devam etmeli.")
        if (s.packageName.isBlank() || s.nodeCount == 0) return blocked("Erişilebilirlik ekranı henüz hazır değil. Yeniden oku.")
        val size = AiDeviceAccessibilityService.instance?.let { fullDisplaySize(it) } ?: (0 to 0)
        fun bounds(n: ScreenNodeData): JSONObject = json(
            "left" to LiveGeometry.normalize(n.bounds.left, size.first),
            "top" to LiveGeometry.normalize(n.bounds.top, size.second),
            "right" to LiveGeometry.normalize(n.bounds.right - 1, size.first),
            "bottom" to LiveGeometry.normalize(n.bounds.bottom - 1, size.second),
            "center_x" to LiveGeometry.normalize(n.bounds.centerX(), size.first),
            "center_y" to LiveGeometry.normalize(n.bounds.centerY(), size.second))
        observation = s
        observationId = java.util.UUID.randomUUID().toString()
        observedAt = SystemClock.elapsedRealtime()
        observations[observationId] = Observation(s, observedAt)
        while (observations.size > 12) observations.remove(observations.keys.first())
        return json("ok" to true, "screen_id" to observationId, "screen_state" to fingerprint(s).hashCode().toString(), "package" to s.packageName,
            "visual_available" to (SystemClock.elapsedRealtime() - frameAt() < 5000 && frameAt() > lastGestureAt && frameSize() == size),
            "coordinate_space" to "normalized 0..1000 full display; use normalized_bounds centers, NOT pixels",
            "display_width_px" to size.first, "display_height_px" to size.second,
            "frame_age_ms" to (if (frameAt() > 0L) SystemClock.elapsedRealtime() - frameAt() else -1L),
            "own_screen" to (s.packageName == context.packageName),
            "texts" to JSONArray(if (s.packageName == context.packageName) listOf("Erneys Asistan açık. open_app ile uygulama aç veya navigate home kullan.") else s.texts.take(35).map { it.take(160) }),
            "nodes" to JSONArray().apply {
                if (s.packageName != context.packageName) nodes(s).forEachIndexed { i, n ->
                    put(json("id" to i, "label" to label(n).take(160), "clickable" to n.isClickable,
                        "view_id" to n.viewId, "normalized_bounds" to bounds(n)))
                }
            }, "editable_fields" to JSONArray().apply {
                if (s.packageName != context.packageName) s.editableNodes.forEachIndexed { i, n ->
                    put(json("id" to i, "label" to label(n), "view_id" to n.viewId, "normalized_bounds" to bounds(n)))
                }
            })
    }
    private fun safeTarget(action: String, target: String, node: ScreenNodeData?, screen: ScreenSnapshot): Boolean {
        if (target.isNotBlank() && !validTarget(target)) return false
        // Store catalog navigation is not itself a purchase. Actual financial targets remain blocked.
        val actualLabel = node?.let { label(it).trim().lowercase(Locale.ROOT) }.orEmpty()
        val searchControl = node != null && (actualLabel in setOf("ara", "arama", "search", "search button", "arama yap") ||
            (node.isEditable && node.viewId.lowercase(Locale.ROOT).let { it.contains("search") || it.contains("arama") }))
        // A verified search control is not a financial transaction merely because unrelated chat or catalog text shows a price.
        val guardedScreen = if ((screen.packageName == LiveActionPolicy.PLAY_STORE || (searchControl && LiveActionPolicy.isWhatsApp(screen.packageName))) && !LiveActionPolicy.paymentScreen(screen.texts) && !sensitive(screen)) null else screen
        return SafetyGuardian.evaluateAction(action, target, node, guardedScreen).allowed
    }
    private fun validTarget(label: String): Boolean {
        val l = label.lowercase(Locale.ROOT).replace('_', ' ').replace('-', ' ')
        return l.isNotBlank() && listOf("send", "gönder", "sil", "delete", "pay", "satın", "purchase", "confirm", "onay", "install", "yükle", "izin ver", "allow", "share", "paylaş", "call", "telefon et", "transfer", "subscribe", "abone", "reset", "sıfırla", "trash", "remove", "uninstall", "kaldır", "güncelle", "update", "çöp kutusuna taşı").none { l == it || l.startsWith("$it ") }
    }
    suspend fun execute(name: String, args: JSONObject): JSONObject = withContext(Dispatchers.Main) {
        // Ignore scroll/read operations: repeated scrolling can be intentional.
        val tracked = name in setOf("search_play_store", "open_app", "click_node", "tap_at", "long_press_node", "long_press_at", "type_text", "submit_search")
        val known = observations[args.optString("screen_id")]?.screen ?: observation
        val targetKey = when (name) {
            "open_app" -> args.optString("app_name").lowercase(Locale.ROOT)
            "search_play_store" -> args.optString("query").lowercase(Locale.ROOT)
            "click_node", "long_press_node" -> known?.let { nodes(it).getOrNull(args.optInt("node_id", -1)) }?.let { "${it.viewId}:${it.bounds}:${label(it).hashCode()}" } ?: args.optString("node_id")
            "type_text", "submit_search" -> args.optString("field_id") + ":" + args.optString("text").hashCode()
            else -> "${args.optInt("x")}:${args.optInt("y")}"
        }
        val key = if (tracked && known != null) "${fingerprint(known)}:$name:$targetKey" else null
        if (key != null && recovery.blocked(key)) return@withContext json("ok" to false, "error" to "Bu hedef aynı ekranda sonuç vermedi; farklı yol gerekli.",
            "recovery" to LiveRecovery.advice(name, "", false), "repeat_blocked" to true)
        val result = executeInternal(name, args)
        if (key != null && !result.optBoolean("confirmation_required")) {
            val dispatched = result.optBoolean("dispatched")
            recovery.record(key, result.optBoolean("ok") && !result.optBoolean("already_open"),
                result.optBoolean("auto_authorized") && dispatched && !result.optBoolean("ok"))
        }
        if (!result.optBoolean("ok") && !result.optBoolean("confirmation_required"))
            result.put("recovery", LiveRecovery.advice(name, result.optString("error"), result.optBoolean("dispatched")))
        result
    }
    private suspend fun executeInternal(name: String, args: JSONObject): JSONObject = withContext(Dispatchers.Main) {
        if (!enabled()) return@withContext blocked("Cihaz oturumu hazır değil, kapalı, kilitli veya görev süresi doldu; durumunu task_status ile kontrol et.")
        val svc = AiDeviceAccessibilityService.instance ?: return@withContext blocked("Erişilebilirlik izni kapalı.")
        if (pending != null) return@withContext blocked("Kullanıcı onayı bekleniyor.")
        if (name == "read_screen") {
            if (lastGestureAt > 0 && frameAt() <= lastGestureAt)
                withTimeoutOrNull(1800) { while (frameAt() <= lastGestureAt) delay(80) }
            return@withContext summary(svc.inspectCurrentScreen())
        }
        if (name == "list_apps") return@withContext withContext(Dispatchers.IO) {
            json("ok" to true, "apps" to JSONArray().apply {
                appMatches(args.optString("query")).take(60).forEach {
                    put(json("name" to it.loadLabel(context.packageManager).toString(), "package" to it.activityInfo.packageName))
                }
            })
        }
        val direction = args.optString("direction").trim().lowercase(Locale.ROOT)
        if (name == "navigate" && direction in setOf("home", "back", "recents", "notifications", "quick_settings")) {
            LiveFinger.close()
            val before = svc.inspectCurrentScreen()
            val accepted = when (direction) {
                "home" -> svc.pressHome()
                "back" -> svc.pressBack()
                "recents" -> svc.pressRecents()
                "notifications" -> svc.openNotifications()
                else -> svc.openQuickSettings()
            }
            com.example.data.security.AgentLogStore.record(context, if (accepted) "INFO" else "WARN", "GeminiLive", "Global action $direction accepted=$accepted")
            if (!accepted) return@withContext blocked("Android sistem eylemini kabul etmedi: $direction")
            lastGestureAt = SystemClock.elapsedRealtime()
            delay(300)
            svc.awaitScreenSettled(1200, 200)
            val after = svc.inspectCurrentScreen()
            val changed = after.nodeCount > 0 && fingerprint(after) != fingerprint(before)
            val homePackage = if (direction == "home") context.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName else null
            val verified = if (direction == "home") after.nodeCount > 0 && homePackage != null && after.packageName == homePackage else changed
            return@withContext json("ok" to true, "dispatched" to true, "verified" to verified, "screen_changed" to changed, "screen" to summary(after), "status" to if (verified) "Sistem eylemi doğrulandı." else "Android sistem eylemini kabul etti; sonucu ekrandan kontrol et.")
        }
        val before = svc.inspectCurrentScreen()
        val leavingScreen = name == "open_app" || (name == "navigate" && args.optString("direction") in setOf("home", "back"))
        if (sensitive(before) && !leavingScreen) return@withContext blocked("Hassas ekran: işlemi kullanıcı yapmalı.")
        val beforeFp = fingerprint(before)
        val id = args.optString("screen_id")
        val known = observations[id] ?: if (name == "navigate" && id.isBlank() && direction in setOf("up", "down", "left", "right")) Observation(before, SystemClock.elapsedRealtime()) else null
        val old = known?.screen
        if (name !in setOf("open_app", "web_research", "search_play_store") && !leavingScreen) {
            if (old == null || SystemClock.elapsedRealtime() - (known?.time ?: 0L) > 30000 ||
                old.packageName != before.packageName || old.activityName != before.activityName)
                return@withContext blocked("Ekran değişti veya kimlik geçersiz. read_screen çağır.")
            if (before.packageName == context.packageName) return@withContext blocked("Erneys Asistan ayarları otomatik değiştirilemez.")
        }
        if (!enabled()) return@withContext blocked("Kontrol kapatıldı.")
        steps++
        var expectedPackage: String? = null
        val executed = when (name) {
            "tap_at", "swipe_at", "long_press_at" -> {
                if (frameAt() <= lastGestureAt) withTimeoutOrNull(1200) { while (frameAt() <= lastGestureAt) delay(70) }
                val sameScreen = old != null && screenMatches(old, before)
                if (frameAt() <= 0L || (!sameScreen && frameAt() <= lastGestureAt) || SystemClock.elapsedRealtime() - frameAt() > (if (sameScreen) 12000 else 5000) ||
                    (name != "swipe_at" && old?.let { fingerprint(it) } != beforeFp))
                    return@withContext blocked("Görsel güncel değil. Yeni video karesini ve ekranı oku.")
                val size = fullDisplaySize(svc)
                if (frameSize() != size) return@withContext blocked("Video ve dokunma ekranı boyutları eşleşmiyor; read_screen çağır.")
                fun point(x: String, y: String): Pair<Float, Float>? =
                    LiveGeometry.point(args.optInt(x, -1), args.optInt(y, -1), size.first, size.second)
                val start = (if (name != "swipe_at") point("x", "y") else point("x1", "y1"))
                    ?: return@withContext blocked("Koordinatlar 0–1000 aralığında olmalı.")
                val end = (if (name != "swipe_at") start else point("x2", "y2"))
                    ?: return@withContext blocked("Bitiş koordinatı geçersiz.")
                if (LiveOverlay.blocks(start.first, start.second) || LiveOverlay.blocks(end.first, end.second))
                    return@withContext blocked("Yüzen panel burada; kullanıcı paneli taşıyabilir.")
                if (name == "tap_at") {
                    if (before.packageName == LiveActionPolicy.PLAY_STORE) {
                        val search = nodes(before).filter { isStoreSearchNode(it) && it.bounds.contains(start.first.toInt(), start.second.toInt()) }.minByOrNull { it.bounds.width().toLong() * it.bounds.height() }
                        if (search != null && old?.let { nodes(it).contains(search) } == true) return@withContext clickStoreSearch(svc, before, search)
                    }
                    val candidate = nodes(before).filter { it.bounds.contains(start.first.toInt(), start.second.toInt()) }
                        .firstOrNull { approvalKind(before.packageName, it) != null }
                    if (candidate != null) return@withContext requestApproval(candidate, before,
                        approvalKind(before.packageName, candidate)!!)
                }
                val target = if (name != "swipe_at") args.optString("target") else "Kaydırma"
                if (!safeTarget(if (name != "swipe_at") "CLICK_COORD" else "SWIPE", target, null, before))
                    return@withContext blocked("Bu görsel eylem güvenli değil.")
                if (name == "tap_at" || name == "long_press_at") {
                    val tx = start.first.toInt(); val ty = start.second.toInt()
                    fun targets(snapshot: ScreenSnapshot) = (snapshot.clickableNodes + snapshot.editableNodes).filter { (it.isClickable || it.isEditable) && it.bounds.contains(tx, ty) }.toSet()
                    if (old != null && targets(old) != targets(before)) return@withContext blocked("Dokunma konumundaki hedef değişti; güncel ekranı oku.")
                    val hits = (before.clickableNodes + before.editableNodes).filter { (it.isClickable || it.isEditable) && it.bounds.contains(start.first.toInt(), start.second.toInt()) }
                    if (hits.any { label(it).isNotBlank() && (!safeTarget("CLICK_COORD", label(it), it, before) ||
                        approvalKind(before.packageName, it) != null) } ||
                        (before.packageName == LiveActionPolicy.PLAY_STORE && hits.none { it.isClickable && label(it).isNotBlank() }))

                        return@withContext blocked("Koordinatta hassas veya doğrulanamayan hedef var; etiketli düğme için click_node kullan. Onay gerekirse uygulama sorar.")
                    if (passwordAt(svc.rootInActiveWindow, start.first.toInt(), start.second.toInt()))
                        return@withContext blocked("Hassas alan.")
                }
                com.example.data.security.AgentLogStore.record(context, "INFO", "GeminiLive", "Gesture $name: normalized=${args.optInt(if (name == "swipe_at") "x1" else "x")},${args.optInt(if (name == "swipe_at") "y1" else "y")} mapped=${start.first.toInt()},${start.second.toInt()} to ${end.first.toInt()},${end.second.toInt()}; display=${size.first}x${size.second}")
                gesture(svc, Path().apply { moveTo(start.first, start.second)
                    if (name == "swipe_at") lineTo(end.first, end.second) }, when (name) { "tap_at" -> 80L; "long_press_at" -> 650L; else -> args.optLong("duration_ms", 400L).coerceIn(150L, 1800L) })
            }
            "click_node", "long_press_node" -> {
                val i = args.optInt("node_id", -1)
                val observed = old?.let { nodes(it).getOrNull(i) }
                    ?: return@withContext blocked("Geçersiz düğme. Ekranı yeniden oku.")
                val node = nodes(before).firstOrNull { it == observed } ?: nodes(before).filter { it.packageName == observed.packageName && it.className == observed.className && it.viewId.isNotBlank() && it.viewId == observed.viewId && it.text == observed.text && it.contentDescription == observed.contentDescription }.singleOrNull()
                    ?: return@withContext blocked("Hedef değişti. read_screen çağır.")
                if (name == "click_node" && isStoreSearchNode(node)) return@withContext clickStoreSearch(svc, before, node)
                val label = label(node)
                val kind = approvalKind(before.packageName, node)
                if (kind != null && name == "click_node") {
                    
                    return@withContext requestApproval(node, before, kind)
                }
                if (kind != null || (before.packageName == LiveActionPolicy.PLAY_STORE && node.text.isBlank() && node.contentDescription.isBlank()) ||
                    !safeTarget("CLICK_NODE", label, node, before))
                    return@withContext blocked("Bu düğme güvenli değil; kullanıcı elle işlem yapmalı.")
                val native = findLiveNode(svc.rootInActiveWindow, node)
                    ?: return@withContext blocked("Düğme artık görünür değil. Yeniden oku.")
                if (name == "long_press_node") {
                    if (native.isLongClickable) native.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK).also { accepted ->
                        if (accepted) LiveFinger.show(svc, Path().apply { moveTo(node.bounds.exactCenterX(),node.bounds.exactCenterY()) },650L)
                    }
                    else if (!node.bounds.isEmpty && !LiveOverlay.blocks(node.bounds.centerX().toFloat(), node.bounds.centerY().toFloat()))
                        gesture(svc, Path().apply { moveTo(node.bounds.centerX().toFloat(), node.bounds.centerY().toFloat()) }, 650L)
                    else false
                } else if (native.isClickable) {
                    val ok = native.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    val x = node.bounds.centerX(); val y = node.bounds.centerY()
                    if (ok) { LiveFinger.show(svc, Path().apply { moveTo(x.toFloat(), y.toFloat()) }, 100); true }
                    else if (!node.bounds.isEmpty && !LiveOverlay.blocks(x.toFloat(), y.toFloat()) && !passwordAt(svc.rootInActiveWindow, x, y) &&
                        before.clickableNodes.filter { it.isClickable && it.bounds.contains(x,y) }.none { approvalKind(before.packageName,it) != null || !safeTarget("CLICK_COORD", label(it), it, before) })
                        gesture(svc, Path().apply { moveTo(x.toFloat(), y.toFloat()) }, 90L)
                    else false
                }
                else {
                    val parent = native.parent
                    if (parent != null && parent.isClickable && !parent.isPassword &&
                        safeTarget("CLICK_NODE", parent.text?.toString()?.takeIf { it.isNotBlank() } ?: parent.contentDescription?.toString()?.takeIf { it.isNotBlank() } ?: label, null, before) &&
                        LiveActionPolicy.approvalKind(before.packageName, parent.text?.toString().orEmpty()) == null &&
                        LiveActionPolicy.approvalKind(before.packageName, parent.contentDescription?.toString().orEmpty()) == null &&
                        (!LiveActionPolicy.isWhatsApp(before.packageName) || LiveActionPolicy.approvalKind(before.packageName, parent.viewIdResourceName?.substringAfterLast("/").orEmpty()) == null))
                        parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    else native.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
            }
            "type_text", "submit_search" -> {
                val fieldId = args.optInt("field_id", -1)
                val selected = old?.editableNodes?.getOrNull(fieldId)
                    ?: return@withContext blocked("Geçersiz alan; editable_fields listesini oku.")
                val field = before.editableNodes.firstOrNull { it == selected }
                    ?: return@withContext blocked("Metin alanı değişti. Ekranı yeniden oku.")
                val native = findLiveNode(svc.rootInActiveWindow, field)
                    ?: return@withContext blocked("Metin alanı artık görünür değil.")
                if (!safeField(native)) return@withContext blocked("Hassas veya düzenlenemeyen alan.")
                if (name == "type_text") {
                    val text = args.optString("text")
                    if (text.isBlank() || text.length > 1000 ||
                        !safeTarget("TYPE_TEXT", label(field), field, before))
                        return@withContext blocked("Güvenli bir metin alanı gerekli.")
                    native.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                    native.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
                    })
                } else {
                    val description = (field.viewId + " " + field.contentDescription + " " + (if (Build.VERSION.SDK_INT >= 26) native.hintText ?: "" else "")).lowercase(Locale.ROOT)
                    if (Build.VERSION.SDK_INT < 30 || !safeTarget("TYPE_TEXT", label(field), field, before) ||
                        listOf("search", "ara", "arama").none { description.contains(it) })
                        return@withContext blocked("Bu alan arama alanı olarak doğrulanmadı. Ekrandaki Arama düğmesini kullan.")
                    native.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                }
            }
            "navigate" -> when (args.optString("direction")) {
                "home" -> svc.pressHome()
                "back" -> svc.pressBack()
                "up", "down", "left", "right" -> {
                    val direction = args.optString("direction")
                    val action = if (direction == "up" || direction == "left") AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                    swipe(svc, direction) || (direction in setOf("up", "down") && scrollNode(svc.rootInActiveWindow, action))
                }
                else -> return@withContext blocked("Geçersiz yön.")
            }
            "search_play_store" -> {
                val query = args.optString("query").trim()
                if (!LiveActionPolicy.validStoreQuery(query)) return@withContext blocked("Yalnızca uygulama veya oyun adıyla ara.")
                if (!enabled()) return@withContext blocked("Kontrol kapatıldı.")
                expectedPackage = LiveActionPolicy.PLAY_STORE
                runCatching {
                    val uri = android.net.Uri.parse("https://play.google.com/store/search").buildUpon()
                        .appendQueryParameter("q", query).appendQueryParameter("c", "apps").build()
                    svc.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(LiveActionPolicy.PLAY_STORE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                }.getOrDefault(false)
            }
            "web_research" -> {
                val query = args.optString("query").trim().take(180)
                if (query.isBlank() || query.contains('@') || Regex("""\d{5,}""").containsMatchIn(query) ||
                    listOf("password","parola","şifre","telefon numarası","özel mesaj","api key").any { query.contains(it, true) })
                    return@withContext blocked("Araştırma sorgusu genel teknik bilgi olmalı.")
                runCatching {
                    val url = android.net.Uri.parse("https://www.google.com/search").buildUpon().appendQueryParameter("q", query).build()
                    svc.startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
                }.getOrDefault(false)
            }
            "open_app" -> {
                val query = args.optString("app_name").trim()
                val pm = context.packageManager
                val matches = appMatches(query)
                val match = matches.singleOrNull() ?: return@withContext json("ok" to false, "error" to "Uygulama adı bulunamadı veya belirsiz; list_apps ile ara.", "candidates" to withContext(Dispatchers.IO) { JSONArray(matches.take(10).map { it.loadLabel(pm).toString() }) })
                if (!enabled()) return@withContext blocked("Kontrol kapatıldı.")
                val pkg = match.activityInfo.packageName
                expectedPackage = pkg
                if (pkg == context.packageName || listOf("bank", "wallet", "authenticator", "password").any { pkg.contains(it, true) })
                    return@withContext blocked("Bu uygulamayı kullanıcı açmalı.")
                if (before.packageName == pkg && before.nodeCount > 0) return@withContext json("ok" to true, "verified" to true, "already_open" to true, "screen" to summary(before), "status" to "Hedef uygulama zaten açık. Uygulamayı tekrar açma; mevcut ekrandan ilerle.")
                runCatching {
                    val intent = pm.getLaunchIntentForPackage(pkg) ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(pkg, match.activityInfo.name)
                    svc.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                }.getOrDefault(false)
            }
            else -> return@withContext blocked("Bilinmeyen araç.")
        }
        if (executed) lastGestureAt = SystemClock.elapsedRealtime()
        if (!executed) { failures++; return@withContext blocked("Android eylemi kabul etmedi.") }
        delay(if (name in setOf("open_app", "web_research", "search_play_store")) 450 else 220)
        svc.awaitScreenSettled(if (name in setOf("open_app", "web_research", "search_play_store")) 3000 else 1600, 260)
        if (frameAt() <= lastGestureAt) withTimeoutOrNull(1500) { while (frameAt() <= lastGestureAt) delay(80) }
        var after = svc.inspectCurrentScreen()
        if (name in setOf("open_app", "search_play_store") && expectedPackage != null && after.packageName != expectedPackage) {
            withTimeoutOrNull(3000) { while (after.packageName != expectedPackage || after.nodeCount == 0) { delay(250); after = svc.inspectCurrentScreen() } }
        }
        val changed = after.nodeCount > 0 && (fingerprint(after) != beforeFp ||
            before.clickableNodes.map { it.bounds } != after.clickableNodes.map { it.bounds })
        val verified = if (name == "search_play_store") after.packageName == expectedPackage && after.nodeCount > 0 && !sensitive(after) && (changed || after.texts.any { it.contains(args.optString("query"), true) }) else if (name == "open_app") after.packageName == expectedPackage && after.nodeCount > 0 else if (name == "type_text") after.editableNodes.any { it.text == args.optString("text") } ||
            after.texts.any { it == args.optString("text") } else changed
        failures = if (verified) 0 else failures + 1
        observation = null
        json("ok" to verified, "dispatched" to true, "verified" to verified, "screen_changed" to changed,
            "status" to if (verified) "Gözlenen ekran değişikliği; ana hedefi ayrıca doğrula." else "Android eylemi kabul etti ama sonuç doğrulanmadı. Güncel ekranı incele; aynı hedef hâlâ görünüyorsa alternatif güvenli yöntem dene. Tekrar gönderme/silme/yükleme yapma.",
            "screen" to summary(after))
    }
    private fun scrollNode(root: AccessibilityNodeInfo?, action: Int): Boolean {
        if (root == null) return false
        if (root.isVisibleToUser && root.isScrollable && root.performAction(action)) return true
        return (0 until root.childCount).any { scrollNode(root.getChild(it), action) }
    }
    private suspend fun swipe(svc: AiDeviceAccessibilityService, direction: String): Boolean {
        val (width, height) = fullDisplaySize(svc)
        val w = width.toFloat(); val h = height.toFloat()
        val path = Path().apply {
            when (direction) {
                "up" -> { moveTo(w*.5f,h*.72f); lineTo(w*.5f,h*.3f) }
                "down" -> { moveTo(w*.5f,h*.3f); lineTo(w*.5f,h*.72f) }
                "left" -> { moveTo(w*.8f,h*.5f); lineTo(w*.2f,h*.5f) }
                else -> { moveTo(w*.2f,h*.5f); lineTo(w*.8f,h*.5f) }
            }
        }
        val measure = android.graphics.PathMeasure(path, false)
        val start = FloatArray(2)
        if (measure.getPosTan(0f, start, null) && LiveOverlay.blocks(start[0], start[1])) return false
        return gesture(svc, path, 400)
    }
    private fun passwordAt(root: AccessibilityNodeInfo?, x: Int, y: Int): Boolean {
        if (root == null) return false
        val bounds = Rect()
        root.getBoundsInScreen(bounds)
        if (root.isPassword && bounds.contains(x, y)) return true
        return (0 until root.childCount).any { passwordAt(root.getChild(it), x, y) }
    }
    @Suppress("DEPRECATION")
    private fun fullDisplaySize(svc: AiDeviceAccessibilityService): Pair<Int, Int> {
        val metrics = android.util.DisplayMetrics()
        (svc.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.getRealMetrics(metrics)
        return metrics.widthPixels to metrics.heightPixels
    }
    private suspend fun gesture(svc: AiDeviceAccessibilityService, path: Path, duration: Long): Boolean {
        if (!enabled()) return false
        LiveFinger.close()
        val done = CompletableDeferred<Boolean>()
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, duration)).build()
        if (!svc.dispatchGesture(gesture, object : android.accessibilityservice.AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) { done.complete(true) }
            override fun onCancelled(gestureDescription: GestureDescription?) { done.complete(false) }
        }, null)) {
            com.example.data.security.AgentLogStore.record(context, "WARN", "GeminiLive", "Gesture rejected by Android before callback")
            return false
        }
        LiveFinger.show(svc, path, duration)
        val completed = withTimeoutOrNull(duration + 1500) { done.await() } ?: false
        com.example.data.security.AgentLogStore.record(context, if (completed) "INFO" else "WARN", "GeminiLive", "Gesture callback: completed=$completed, duration_ms=$duration")
        if (!completed) LiveFinger.close()
        return completed
    }
}




