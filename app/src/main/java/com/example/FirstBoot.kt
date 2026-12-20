package com.example

import android.Manifest
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.media.*
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.*
import com.example.service.AiDeviceAccessibilityService
import kotlinx.coroutines.*
import kotlin.math.*
import kotlin.random.Random

private val mint = Color(0xFF007455)
private val ink = Color(0xFFF4F8FA)
private val mono = FontFamily.Monospace

@Composable
internal fun FirstBoot(defaultName: String, done: (String, Boolean) -> Unit) {
    val ctx = LocalContext.current
    var stage by rememberSaveable { mutableStateOf(if (Build.VERSION.SDK_INT >= 33) 0 else 1) }
    var sound by rememberSaveable { mutableStateOf(true) }
    var name by rememberSaveable { mutableStateOf(if (defaultName == "Erneys") "" else defaultName) }
    var scanEnabled by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (stage == 2) scanEnabled = granted; stage++ }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { stage = 4 }
    var time by remember { mutableStateOf(0f) }
    LaunchedEffect(stage >= 4, stage >= 5) {
        if (stage >= 5) return@LaunchedEffect
        val flight = stage >= 4
        val start = withFrameNanos { it }
        do {
            time = withFrameNanos { (it - start) / 1e9f }
        } while (!flight || time < 4.6f)
    }
    val flying = stage == 4
    LaunchedEffect(flying, sound) { if (flying && sound) bootAudio(true) }
    LaunchedEffect(flying) { if (flying) { delay(4500L); stage = 5 } }
    Box(Modifier.fillMaxSize().background(if (stage == 12) Color.Black else Color.White)) {
        if (stage < 4) {
            Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Henüz uyuyorum.." }) {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
                    color = android.graphics.Color.BLACK
                    textSize = 100f
                }
                paint.textSize *= min(size.width * .91f / paint.measureText("uyuyorum.."), size.height * .18f / 100f)
                val c = drawContext.canvas.nativeCanvas
                listOf("Henüz", "uyuyorum..").forEachIndexed { row, line ->
                    var x = (size.width - paint.measureText(line)) / 2
                    line.forEachIndexed { i, ch ->
                        val wave = sin(time * 2.7f - i * .55f + row)
                        paint.alpha = (min(1f,time * 1.4f) * (222 + wave * 32)).toInt().coerceIn(0,255)
                        c.drawText(ch.toString(), x, size.height * .32f + (row + wave * .085f) * paint.textSize, paint)
                        x += paint.measureText(ch.toString())
                    }
                }
            }
            val titles = listOf("Bildirimler","Mikrofon","Yüz taramasına izin ver","Erişilebilirlik servisi")
            val notes = listOf("Canlı oturumun durumunu gösterir.","Sesli komutlarını duymamı sağlar.","İsteğe bağlı. Ön kamera 10 saniye tarar. Yalnız yüz bölgesi cihazında şifreli saklanır.","Ekrandaki öğeleri okumamı ve senin adına dokunup kaydırmamı sağlar. Ayarlarda Erneys Asistan’ı seç.")
            key(stage) {
                var fade by remember { mutableStateOf(0f) }
                LaunchedEffect(Unit) {
                    if (stage == (if (Build.VERSION.SDK_INT >= 33) 0 else 1)) delay(1400)
                    repeat(32) { delay(16); fade = (it + 1) / 32f }
                }
                if (fade > 0f && stage < 4) Column(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(24.dp)
                    .graphicsLayer { this.alpha = fade; translationY = 40f * (1f - fade) }.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(notes[stage], color = Color(0xFF4A6173), fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    Spacer(Modifier.height(18.dp))
                    Button(onClick = {
                        if (stage == 3) {
                            if (AiDeviceAccessibilityService.isAccessibilityEnabled(ctx)) stage = 4
                            else runCatching { settings.launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }.onFailure { stage = 4 }
                        } else {
                            val permission = when (stage) {
                                0 -> Manifest.permission.POST_NOTIFICATIONS
                                1 -> Manifest.permission.RECORD_AUDIO
                                else -> Manifest.permission.CAMERA
                            }
                            if (ctx.checkSelfPermission(permission) == 0) { if (stage == 2) scanEnabled = true; stage++ } else request.launch(permission)
                        }
                    }, modifier = Modifier.fillMaxWidth().height(56.dp), colors = ButtonDefaults.buttonColors(containerColor = Color.Black, contentColor = Color.White)) {
                        Text(titles[stage], fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = { stage++ }) { Text("Şimdilik geç", color = Color(0xFF4A6173)) }
                }
            }
        } else if (stage >= 7) {
            Personalize(stage, sound, scanEnabled, { stage = it }) { done(name.trim(), it) }
        } else if (flying) {
            BootFlight { time }
        } else {
            val lines = remember { listOf("Başlatılıyor...", "Başlatıldı..", "Aranıyor..", "bulundu.", "kullanıcı hoş geldin.", "Adım ne olsun?") }
            var typed by rememberSaveable { mutableStateOf("") }
            var reply by rememberSaveable { mutableStateOf("") }
            val focus = LocalFocusManager.current
            val enabled by rememberUpdatedState(sound)
            LaunchedEffect(stage) {
                if (stage == 5 && typed.isEmpty()) { delay(950); if (enabled) launch { bootAudio(false) }; delay(580) }
                val target = if (stage == 5) lines.joinToString("\n") else "ah pekâlâ."
                val start = if (stage == 5) typed.length else reply.length
                for (i in start until target.length) {
                    if (stage == 5) typed = typed + target[i] else reply = reply + target[i]
                    if (enabled && i % 2 == 0) launch { bootAudio(false) }
                    delay(if (target[i] == '\n') 330L else 48L)
                }
                if (stage == 6) { delay(1100); stage = 7 }
            }
            Column(Modifier.align(Alignment.Center).safeDrawingPadding().imePadding().padding(16.dp).widthIn(max = 560.dp)
                .verticalScroll(rememberScrollState()).background(ink, RoundedCornerShape(16.dp)).padding(18.dp)) {
                Text("●  ●  ●     erneys@linux: ~", modifier=Modifier.dust(0), color = mint, fontFamily = mono, fontSize = 13.sp)
                Spacer(Modifier.padding(vertical = 16.dp).fillMaxWidth().height(1.dp).background(Color(0xFF303840)))
                Text(if(typed.isEmpty()) "$ ./wake  ▊" else "$ ./wake", modifier=Modifier.dust(0), color = mint, fontFamily = mono)
                Text(typed, color = Color(0xFF142836), fontFamily = mono, lineHeight = 27.sp, modifier = Modifier.fillMaxWidth().heightIn(min = 168.dp))
                if (typed.endsWith("?") && stage == 5) {
                    fun submit() { if (name.isNotBlank()) { focus.clearFocus(); stage = 6 } }
                    OutlinedTextField(name, { name = it.take(32) }, singleLine = true, modifier = Modifier.dust(0).fillMaxWidth(),
                        placeholder = { Text("Asistan adı", fontFamily = mono) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        trailingIcon = { TextButton(onClick = { submit() }, enabled = name.isNotBlank()) { Text("↵", color = mint, fontSize = 22.sp) } })
                } else if (stage == 6) Text("> " + name.trim() + "\n" + reply, color = mint, fontFamily = mono, lineHeight = 26.sp)
            }
        }
        Row(Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(8.dp)) {
            val tint = if (stage == 12) Color.LightGray else Color(0xFF54606C)
            TextButton(onClick = { sound = !sound }) { Text(if (sound) "Sesi kapat" else "Sesi aç", color = tint) }
            if (stage == 4) TextButton(onClick = { stage = 5 }) { Text("Geç", color = tint) }
        }
    }
}

@Composable
private fun BootFlight(clock: () -> Float) {
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE } }
    val logs = remember { listOf("systemctl status erneys", "[ OK ] network.target", "tty1   /dev/input", "user@linux:~$ top", "PID   CPU   MEM   COMMAND", "024   2.3   1.1   init", "128  14.2   3.1   shell", "loading modules...", "127.0.0.1   localhost", "kernel: ready") }
    Canvas(Modifier.fillMaxSize()) {
        val c = drawContext.canvas.nativeCanvas
        val t = (clock() / 4.5f).coerceIn(0f,1f)
        val travel = 1f - (1f-t).pow(1.65f)
        val w = min(size.width, size.height * 1.3f)
        fun window(x: Float, y: Float, width: Float, tilt: Float, id: Int, last: Boolean = false) {
            val h = if (last) 94f else 63f
            c.save()
            c.translate(x,y); c.rotate(tilt); c.scale(width / 100f,width / 100f)
            c.translate(-50f,-h/2)
            paint.color = 0x12203546
            c.drawRoundRect(-1f,2f,101f,h+3,5f,5f,paint)
            paint.color = if (last) 0xFFF4F8FA.toInt() else 0xFFE5EDF4.toInt()
            c.drawRoundRect(0f,0f,100f,h,4f,4f,paint)
            paint.color = 0xFF007455.toInt()
            repeat(3) { c.drawCircle(6f+it*3.6f,6f,1.1f,paint) }
            paint.textSize = 3.5f
            c.drawText("erneys@linux: ~",20f,7.3f,paint)
            if (last) c.drawText("$ ./wake",5f,18f,paint)
            else repeat(9) { i ->
                paint.color = if (i%3==0) 0xFF007455.toInt() else 0xFF466071.toInt()
                c.drawText(logs[(id+i)%logs.size],5f,16f+i*5f,paint)
                if (id%2==0) c.drawRect(72f,14f+i*5f,75f+(i*7+id)%20,16f+i*5f,paint)
            }
            c.restore()
        }
        val cx = size.width/2 + sin(t*10f)*w*.07f*(1-t)
        val cy = size.height/2 + cos(t*12f)*w*.12f*(1-t)
        window(cx,cy,w*.92f/(1+19*(1-travel)),0f,0,true)
        for (i in 47 downTo 0) {
            val z = 1.2f+i*.35f-travel*19f
            if (z < .45f) continue
            val angle = i*2.4f
            val x = cx + cos(angle)*w*2.2f/z
            val y = cy + sin(angle)*size.height*2.1f/z
            window(x,y,w*2.15f/z,sin(angle+t*3)*13f,i)
        }
    }
}

internal suspend fun bootAudio(wind: Boolean) = withContext(Dispatchers.IO) {
    val rate = 22050
    val data = ShortArray(if (wind) rate*44/10 else 900)
    var low = 0f
    val random = Random(42)
    for (i in data.indices) {
        val t = i.toDouble()/data.size
        val noise = random.nextFloat()*2-1
        low += (noise-low)*(.05f + .18f*t.toFloat())
        val v = if (wind) low * sin(Math.PI*t) * (0.65 + 0.25*sin(t*31)) else
            (noise*.28 + sin(i*.43)*.22) * exp(-t*8)
        data[i] = (v*17000).toInt().toShort()
    }
    val track = runCatching {
        AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(data.size*2).build()
    }.getOrNull() ?: return@withContext
    try {
        if (track.write(data,0,data.size) > 0) { track.play(); delay(data.size*1000L/rate+30L) }
    } catch (_: IllegalStateException) { } finally { track.release() }
}
