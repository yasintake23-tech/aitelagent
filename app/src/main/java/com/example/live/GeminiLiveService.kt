package com.example.live

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.ImageReader
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.Base64
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.data.security.AgentLogStore
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.ConcurrentHashMap

data class LiveUiState(
    val active: Boolean = false, val connected: Boolean = false,
    val sharing: Boolean = false, val control: Boolean = false,
    val mic: Boolean = false, val status: String = "Hazır",
    val userText: String = "", val assistantText: String = ""
)

class GeminiLiveService : Service() {
    companion object {
        const val START = "com.example.live.START"
        const val STOP = "com.example.live.STOP"
        const val EXTRA_PROJECTION = "projection"
        const val EXTRA_CONTROL = "control"
        private val mutableState = MutableStateFlow(LiveUiState())
        val state = mutableState.asStateFlow()
        @Volatile private var instance: GeminiLiveService? = null
        fun sendText(text: String) { instance?.sendPrompt(text) }
        fun toggleMicrophone() { instance?.toggleMic() }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val client = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).build()
    private val toolLock = Mutex()
    private val cancelledCalls = ConcurrentHashMap.newKeySet<String>()
    private val completedCalls = HashSet<String>()
    private lateinit var tools: LiveDeviceTools
    @Volatile private var socket: WebSocket? = null
    @Volatile private var ready = false
    @Volatile private var muted = false
    @Volatile private var running = false
    @Volatile private var frameAt = 0L
    @Volatile private var projectionActive = false
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var playback: AudioTrack? = null
    private var audioJob: Job? = null
    private var playbackJob: Job? = null
    private var setupTimer: Job? = null
    private var toolJob: Job? = null
    private val audioQueue = Channel<ByteArray>(64)
    private var newTurn = true
    private var taskActive = false
    private var taskFinished = false
    private var taskEpoch = 0L
    private var taskCalls = 0
    private var continuations = 0
    private var userCommand = ""
    private fun isDeviceTask(text: String): Boolean {
        val lower = text.lowercase(java.util.Locale("tr", "TR"))
        return Regex("""(?:^|[\s,])(?:aç|gir|git|bul|ara|arat|yaz|dokun|bas|kaydır|çevir|oku|göster|seç|başlat|kapat|izle|oynat|çalıştır|görev|yap)(?:[\s,.!?]|$)""").containsMatchIn(lower) ||
            listOf("açar mısın", "girer misin", "arar mısın", "yazar mısın", "yapabilir misin", "açmanı", "girmeni", "bulmanı").any { lower.contains(it) }
    }
    private fun beginUserTurn(command: String) {
        toolJob?.cancel()
        taskEpoch++
        taskCalls = 0
        continuations = 0
        taskFinished = false
        userCommand = command
        taskActive = mutableState.value.control && isDeviceTask(command)
        if (::tools.isInitialized) tools.resetTask()
    }
    private var startedAt = 0L
    private var toolCount = 0
    private var frameCount = 0
    private fun log(message: String, level: String = "INFO") = AgentLogStore.record(this, level, "GeminiLive", message)
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { finish("Oturum durduruldu"); return START_NOT_STICKY }
        if (intent?.action != START || running) return START_NOT_STICKY
        val key = LiveKeyStore(this).load()
        if (key.isBlank() || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            finish("Gemini anahtarı ve mikrofon izni gerekli."); return START_NOT_STICKY
        }
        val data = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(EXTRA_PROJECTION, Intent::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra<Intent>(EXTRA_PROJECTION)
        try {
            val notificationManager = getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= 26) notificationManager.createNotificationChannel(
                NotificationChannel("lumina_live", "Lumina canlı oturum", NotificationManager.IMPORTANCE_LOW))
            val notification = notification(data != null)
            if (Build.VERSION.SDK_INT >= 29) {
                var type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
                if (data != null) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                startForeground(61, notification, type)
            } else startForeground(61, notification)
            running = true
            startedAt = SystemClock.elapsedRealtime()
            log("Oturum başlatıldı; ekran=" + (data != null))
            instance = this
            mutableState.value = LiveUiState(active = true, mic = true, status = "Gemini Live bağlanıyor…")
            if (data != null) startProjection(data)
            val control = projectionActive && intent.getBooleanExtra(EXTRA_CONTROL, false)
            mutableState.value = mutableState.value.copy(sharing = projectionActive, control = control)
            tools = LiveDeviceTools(this) { running && ready && projectionActive && mutableState.value.control &&
                !getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked }
            connect(key)
        } catch (_: Exception) {
            finish("Canlı oturum başlatılamadı. İzinleri kontrol edin.")
        }
        return START_NOT_STICKY
    }

    private fun notification(sharing: Boolean): Notification {
        val flag = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return NotificationCompat.Builder(this, "lumina_live")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Lumina · Gemini Live")
            .setContentText(if (sharing) "Mikrofon ve ekran paylaşımı açık" else "Canlı mikrofon oturumu")
            .setOngoing(true).setContentIntent(PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), flag))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Durdur",
                PendingIntent.getService(this, 2, Intent(this, GeminiLiveService::class.java).setAction(STOP), flag))
            .build()
    }

    private fun connect(key: String) {
        val url = "https://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
            .toHttpUrl().newBuilder().addQueryParameter("key", key).build()
        socket = client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (running) webSocket.send(LiveProtocol.setup(mutableState.value.control).toString()) else webSocket.cancel()
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                scope.launch { if (running) handle(text) }
            }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) = onMessage(webSocket, bytes.utf8())
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                scope.launch { if (running) finish("Gemini bağlantısı başarısız" + (response?.code?.let { " (HTTP $it)" } ?: "") + ". Anahtar, kota ve ağı kontrol edin.") }
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                scope.launch { if (running) finish("Gemini oturumu kapandı ($code). Yeniden başlatabilirsiniz.") }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                scope.launch { if (running) finish("Gemini oturumu kapandı ($code).") }
            }
        })
        setupTimer = scope.launch { delay(18000); if (!ready) finish("Gemini Live bağlantı zaman aşımı.") }
    }

    private fun send(data: JSONObject): Boolean = running && socket?.send(data.toString()) == true
    private fun sendPrompt(prompt: String) {
        if (!ready || prompt.isBlank()) return
        val value = prompt.trim().take(4000)
        if (value.lowercase() in setOf("dur", "durdur", "iptal")) { finish("Oturum durduruldu"); return }
        beginUserTurn(value)
        mutableState.value = mutableState.value.copy(userText = value, assistantText = "", status = if (taskActive) "Görev başlatılıyor…" else "Gemini düşünüyor…")
        newTurn = false
        if (!send(LiveProtocol.text(value))) finish("Mesaj gönderilemedi.")
    }
    private fun toggleMic() {
        if (!running) return
        muted = !muted
        mutableState.value = mutableState.value.copy(mic = !muted)
        if (muted && ready) send(json("realtimeInput" to json("audioStreamEnd" to true)))
    }
    private fun drainPlayback() {
        while (audioQueue.tryReceive().isSuccess) { }
        runCatching { playback?.pause(); playback?.flush(); playback?.play() }
    }

    private fun handle(raw: String) {
        val message = runCatching { JSONObject(raw) }.getOrNull() ?: return
        if (message.has("setupComplete")) {
            if (ready) return
            ready = true; setupTimer?.cancel()
            log("WebSocket setup tamamlandı; ms=" + (SystemClock.elapsedRealtime() - startedAt))
            mutableState.value = mutableState.value.copy(connected = true, status = "Canlı • Dinliyor")
            try { startAudio() } catch (_: Exception) { finish("Mikrofon veya ses çıkışı başlatılamadı.") }
        }
        if (message.has("error")) { finish("Gemini API hatası. Model erişimi ve kotayı kontrol edin."); return }
        if (message.has("goAway")) { finish("Gemini oturum süresi doluyor. Yeni oturum başlatın."); return }
        val cancellation = message.optJSONObject("toolCallCancellation")?.optJSONArray("ids")
        if (cancellation != null) {
            for (i in 0 until cancellation.length()) cancelledCalls.add(cancellation.optString(i))
            toolJob?.cancel()
        }
        val content = message.optJSONObject("serverContent")
        if (content != null) {
            if (content.optBoolean("interrupted")) { drainPlayback(); toolJob?.cancel(); taskActive = false; taskEpoch++; newTurn = true }
            val input = content.optJSONObject("inputTranscription")?.optString("text").orEmpty()
            if (input.isNotBlank()) {
                if (newTurn) { beginUserTurn(""); mutableState.value = mutableState.value.copy(userText = "", assistantText = ""); newTurn = false }
                mutableState.value = mutableState.value.copy(userText = (mutableState.value.userText + input).takeLast(3000))
                userCommand = mutableState.value.userText
                if (!taskFinished && mutableState.value.control && isDeviceTask(userCommand)) taskActive = true
                val spoken = mutableState.value.userText.trim().trimEnd('.', '!', '?').lowercase(java.util.Locale("tr"))
                if (spoken in setOf("dur", "durdur", "iptal", "oturumu durdur")) { finish("Sesli komutla durduruldu."); return }
            }
            val output = content.optJSONObject("outputTranscription")?.optString("text").orEmpty()
            if (output.isNotBlank()) mutableState.value = mutableState.value.copy(
                assistantText = (mutableState.value.assistantText + output).takeLast(6000), status = "Gemini konuşuyor…")
            val parts = content.optJSONObject("modelTurn")?.optJSONArray("parts")
            if (parts != null) for (i in 0 until parts.length()) {
                val inline = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
                if (inline.optString("mimeType").startsWith("audio/")) {
                    val bytes = runCatching { Base64.decode(inline.optString("data"), Base64.DEFAULT) }.getOrNull()
                    if (bytes != null) audioQueue.trySend(bytes)
                }
            }
            if (content.optBoolean("turnComplete")) {
                if (taskActive && !taskFinished && continuations < 3 && taskCalls < 60 && mutableState.value.control) {
                    val epoch = taskEpoch
                    continuations++
                    mutableState.value = mutableState.value.copy(status = "Görev sürüyor • adım " + taskCalls)
                    scope.launch {
                        delay(350)
                        if (running && ready && taskEpoch == epoch && taskActive && !taskFinished) {
                            send(LiveProtocol.text("Önceki kullanıcı görevini sürdür. Ekranı yeniden okuyarak kalan güvenli adımları araçlarla tamamla. Sonucu finish_task ile bildir."))
                        }
                    }
                } else {
                    if (taskActive && !taskFinished) log("Görev ilerleme sınırına ulaştı.", "WARN")
                    taskActive = false
                    newTurn = true
                    mutableState.value = mutableState.value.copy(status = if (taskFinished) "Görev sonlandı • Dinliyor" else "Canlı • Dinliyor")
                }
            }
        }
        val calls = message.optJSONObject("toolCall")?.optJSONArray("functionCalls") ?: return
        val requestEpoch = taskEpoch
        toolJob = scope.launch {
            toolLock.withLock {
                val responses = JSONArray()
                for (i in 0 until calls.length()) {
                    val call = calls.optJSONObject(i) ?: continue
                    val id = call.optString("id"); val name = call.optString("name")
                    if (id.isBlank() || id in completedCalls || id in cancelledCalls || !running || taskEpoch != requestEpoch) continue
                    completedCalls.add(id)
                    toolCount++
                    val toolStart = SystemClock.elapsedRealtime()
                    mutableState.value = mutableState.value.copy(status = "Cihaz işlemi: $name")
                    val args = call.optJSONObject("args") ?: JSONObject()
                    val result = try {
                        when {
                            name == "finish_task" -> {
                                val status = args.optString("status")
                                if (status !in setOf("completed", "blocked")) json("ok" to false, "error" to "Durum geçersiz.")
                                else if (status == "completed" && taskCalls == 0 && taskActive) json("ok" to false, "error" to "Henüz hiçbir cihaz aracı kullanılmadı; önce görevi gerçekten uygula.")
                                else {
                                    taskFinished = true; taskActive = false
                                    log("Model görev sonucunu bildirdi: " + status + "; çağrı=" + taskCalls)
                                    json("ok" to true, "status" to status)
                                }
                            }
                            taskFinished -> json("ok" to false, "error" to "Görev sona erdi; yeni komut bekleniyor.")
                            !mutableState.value.control -> json("ok" to false, "error" to "Cihaz görevi modunu başlat; canlı konuşma modu cihaz kontrolü yapmaz.")
                            userCommand.isBlank() -> json("ok" to false, "error" to "Kullanıcı komutunun transkripsiyonu bekleniyor.")
                            taskCalls >= 60 -> json("ok" to false, "error" to "Görev araç sınırı. finish_task ile dur.")
                            else -> {
                                taskActive = true
                                taskCalls++
                                withTimeoutOrNull(10000) { tools.execute(name, args) }
                                    ?: json("ok" to false, "error" to "Eylem zaman aşımı")
                            }
                        }
                    }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { json("ok" to false, "error" to "Cihaz işlemi başarısız") }
                    log("Araç #" + toolCount + ": " + name.take(40).filter { it.isLetterOrDigit() || it == '_' } + "; ok=" + result.optBoolean("ok") + "; ms=" + (SystemClock.elapsedRealtime() - toolStart) + if (result.has("error")) "; hata=" + result.optString("error").take(120) else "")
                    if (id !in cancelledCalls && running) responses.put(json("id" to id, "name" to name, "response" to result))
                }
                if (responses.length() > 0 && taskEpoch == requestEpoch) send(LiveProtocol.response(responses))
            }
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun startAudio() {
        val recSize = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(6400)
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, recSize)
        audioRecord = rec
        check(rec.state == AudioRecord.STATE_INITIALIZED)
        if (AcousticEchoCanceler.isAvailable()) echoCanceler = runCatching { AcousticEchoCanceler.create(rec.audioSessionId)?.apply { setEnabled(true) } }.getOrNull()
        val playSize = AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(9600)
        val track = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(24000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(playSize).setTransferMode(AudioTrack.MODE_STREAM).build()
        playback = track
        check(track.state == AudioTrack.STATE_INITIALIZED)
        track.play(); rec.startRecording()
        playbackJob = scope.launch(Dispatchers.IO) {
            for (bytes in audioQueue) if (running) runCatching { track.write(bytes, 0, bytes.size) }
        }
        audioJob = scope.launch(Dispatchers.IO) {
            val buffer = ByteArray(3200)
            try {
                while (isActive && running) {
                    val n = rec.read(buffer, 0, buffer.size)
                    if (n < 0) throw IllegalStateException("audio")
                    if (n > 0 && !muted && ready && (socket?.queueSize() ?: 0) < 300000) {
                        if (!send(LiveProtocol.media("audio", "audio/pcm;rate=16000", Base64.encodeToString(buffer, 0, n, Base64.NO_WRAP))))
                            throw IllegalStateException("socket")
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { withContext(Dispatchers.Main) { if (running) finish("Ses akışı kesildi.") } }
        }
    }

    private fun startProjection(data: Intent) {
        val manager = getSystemService(MediaProjectionManager::class.java)
        val p = manager.getMediaProjection(android.app.Activity.RESULT_OK, data) ?: error("projection")
        projection = p
        val thread = HandlerThread("LuminaScreen").apply { start() }
        captureThread = thread
        val handler = Handler(thread.looper)
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { scope.launch { if (running) finish("Ekran paylaşımı sonlandı.") } }
            override fun onCapturedContentResize(width: Int, height: Int) {
                if (Build.VERSION.SDK_INT >= 34 && width > 0 && height > 0) scope.launch {
                    if (running) resizeProjection(width, height)
                }
            }
        }, handler)
        val dm = resources.displayMetrics
        val scale = minOf(1f, 900f / maxOf(dm.widthPixels, dm.heightPixels))
        val w = (dm.widthPixels * scale).toInt().coerceAtLeast(1)
        val h = (dm.heightPixels * scale).toInt().coerceAtLeast(1)
        val r = createReader(w, h, handler)
        reader = r
        display = p.createVirtualDisplay("LuminaLive", w, h, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler)
        projectionActive = true
    }
    private fun resizeProjection(width: Int, height: Int) {
        val vd = display ?: return
        val thread = captureThread ?: return
        val scale = minOf(1f, 900f / maxOf(width, height))
        val w = (width * scale).toInt().coerceAtLeast(1)
        val h = (height * scale).toInt().coerceAtLeast(1)
        if (reader?.width == w && reader?.height == h) return
        runCatching {
            val old = reader
            val replacement = createReader(w, h, Handler(thread.looper))
            vd.resize(w, h, resources.displayMetrics.densityDpi)
            vd.surface = replacement.surface
            reader = replacement
            old?.close()
        }.onFailure { finish("Ekran akışı yeniden boyutlandırılamadı.") }
    }
    private fun createReader(w: Int, h: Int, handler: Handler): ImageReader =
        ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener({ source ->
                runCatching {
                    source.acquireLatestImage()?.use { image ->
                        val now = SystemClock.elapsedRealtime()
                        if (!running || !ready || getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked || now - frameAt < 1000 || (socket?.queueSize() ?: 0) > 300000) return@use
                        val plane = image.planes[0]
                        val paddedWidth = plane.rowStride / plane.pixelStride
                        val raw = Bitmap.createBitmap(paddedWidth, h, Bitmap.Config.ARGB_8888)
                        try {
                            raw.copyPixelsFromBuffer(plane.buffer)
                            val cropped = Bitmap.createBitmap(raw, 0, 0, w, h)
                            try {
                                val stream = ByteArrayOutputStream()
                                cropped.compress(Bitmap.CompressFormat.JPEG, 75, stream)
                                if (send(LiveProtocol.media("video", "image/jpeg", Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)))) { frameAt = now; frameCount++ }
                            } finally { if (cropped !== raw) cropped.recycle() }
                        } finally { raw.recycle() }
                    }
                }
            }, handler)
        }

    private fun finish(status: String) {
        if (running) log(status + "; araç=" + toolCount + "; kare=" + frameCount)
        running = false; ready = false; projectionActive = false
        mutableState.value = mutableState.value.copy(active = false, connected = false, sharing = false, control = false, mic = false, status = status)
        stopSelf()
    }
    override fun onDestroy() {
        running = false; ready = false; projectionActive = false
        if (instance === this) instance = null
        scope.cancel()
        socket?.close(1000, "Session ended"); socket = null
        audioQueue.close()
        runCatching { audioRecord?.stop() }; runCatching { playback?.stop() }
        runCatching { echoCanceler?.release() }; runCatching { audioRecord?.release() }; runCatching { playback?.release() }
        runCatching { display?.release() }; runCatching { reader?.close() }; runCatching { projection?.stop() }
        captureThread?.quitSafely()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
        mutableState.value = mutableState.value.copy(active = false, connected = false, sharing = false, control = false, mic = false)
        super.onDestroy()
    }
}
