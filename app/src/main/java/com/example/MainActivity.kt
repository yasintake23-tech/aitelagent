package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.live.GeminiLiveService
import com.example.live.LiveKeyStore
import com.example.live.LiveUpdater
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import com.example.service.AiDeviceAccessibilityService
import com.example.data.security.AgentLogStore

class MainActivity : ComponentActivity() {
    private lateinit var keys: LiveKeyStore
    private var hasKey by mutableStateOf(false)
    private var accessibility by mutableStateOf(false)
    private var permissionError by mutableStateOf("")
    private var learnDevice = false
    private var requestedShare = false
    private var requestedControl = false
    private val recordPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) continueStart() else { learnDevice = false; permissionError = "Canlı konuşma için mikrofon izni gerekli." }
    }
    private val capturePermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) launchSession(data)
        else { learnDevice = false; permissionError = "Ekran paylaşımı iptal edildi." }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        keys = LiveKeyStore(this)
        hasKey = keys.load().isNotBlank()
        learnDevice = savedInstanceState?.getBoolean("learn") ?: false
        requestedShare = savedInstanceState?.getBoolean("share") ?: false
        requestedControl = savedInstanceState?.getBoolean("control") ?: false
        enableEdgeToEdge()
        val bootPrefs = getSharedPreferences("first_boot", MODE_PRIVATE)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(
                primary = Color(0xFF135D80), onPrimary = Color(0xFFFFFFFF),
                background = Color(0xFFFFFFFF), surface = Color(0xFFFFFFFF),
                onSurface = Color(0xFF132330), onBackground = Color(0xFF132330)
            )) {
                var showBoot by remember { mutableStateOf(!bootPrefs.getBoolean("cinematic_v3", false) && !GeminiLiveService.state.value.active) }
                if (showBoot) {
                    val prefs = remember { com.example.live.LivePreferences(this@MainActivity) }
                    FirstBoot(prefs.name) { chosen, learn ->
                        prefs.name = chosen
                        bootPrefs.edit().putBoolean("cinematic_v3", true).apply()
                        hasKey = keys.load().isNotBlank()
                        if (learn) { learnDevice = true; begin(true, true) }
                        showBoot = false
                    }
                    return@MaterialTheme
                }
                val state by GeminiLiveService.state.collectAsState()
                var changeKey by remember { mutableStateOf(false) }
                var keyInput by remember { mutableStateOf("") }
                var prompt by remember { mutableStateOf("") }
                 
                val preferences = remember { com.example.live.LivePreferences(this@MainActivity) }
                var assistantName by remember { mutableStateOf(preferences.name) }
                var wakeEnabled by remember { mutableStateOf(preferences.wake) }
                var routineAllowed by remember { mutableStateOf(preferences.routineAutoApproval) }
                var showAssistantSettings by remember { mutableStateOf(false) }
                var showLogs by remember { mutableStateOf(false) }
                val updateScope = rememberCoroutineScope()
                var update by remember { mutableStateOf<LiveUpdater.Update?>(null) }
                var updateFile by remember { mutableStateOf<java.io.File?>(null) }
                var updateBusy by remember { mutableStateOf(false) }
                var updateStatus by remember { mutableStateOf("") }
                fun checkUpdate() {
                    if (updateBusy) return
                    updateScope.launch {
                        updateBusy = true
                        try {
                            val latest = LiveUpdater.check(this@MainActivity)
                            if (latest?.code != update?.code || latest == null) updateFile = null
                            update = latest
                            updateStatus = if (latest == null) "Son sürümdesin" else if (updateFile != null) "İmza doğrulandı. Kurulum için dokun." else ""
                        }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) { update = null; updateFile = null; updateStatus = e.message ?: "Güncelleme kontrol edilemedi" }
                        finally { updateBusy = false }
                    }
                }
                DisposableEffect(Unit) {
                    val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                        if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) checkUpdate()
                    }
                    lifecycle.addObserver(observer)
                    onDispose { lifecycle.removeObserver(observer) }
                }
                var settingsOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                androidx.activity.compose.BackHandler(settingsOpen) { settingsOpen = false }
                if (!settingsOpen) {
                    HeartHome(state, permissionError, { settingsOpen = true }) {
                        when {
                            state.active -> GeminiLiveService.stopLive()
                            !hasKey -> settingsOpen = true
                            else -> begin(false, false)
                        }
                    }
                    return@MaterialTheme
                }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()
                        .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        TextButton(onClick = { settingsOpen = false }, modifier = Modifier.align(Alignment.Start)) { Text("‹  Ana ekran") }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(assistantName, modifier=Modifier.dust(0), fontSize = 29.sp, fontWeight = FontWeight.SemiBold)
                                Text("Gemini Live", color = Color(0xFF135D80), fontSize = 13.sp)
                            }
                            if (hasKey && !changeKey) IconButton(modifier = Modifier.dust(1), enabled = !state.active, onClick = { changeKey = true; keyInput = "" }) {
                                Icon(Icons.Default.Settings, "Gemini API ayarları")
                            }
                        }
                        if (!state.active) {
                            val available = update
                            if (available != null) {
                                Card(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(available.title, fontWeight = FontWeight.SemiBold)
                                        if (updateStatus.isNotBlank()) Text(updateStatus, fontSize = 12.sp)
                                        Button(modifier = Modifier.dust(2), enabled = !updateBusy, onClick = {
                                            val downloaded = updateFile
                                            if (downloaded != null) {
                                                runCatching { LiveUpdater.install(this@MainActivity, downloaded, available) }
                                                    .onFailure { updateFile = null; updateStatus = it.message ?: "Kurulum ekranı açılamadı"; checkUpdate() }
                                            } else updateScope.launch {
                                                updateBusy = true
                                                try {
                                                    val file = LiveUpdater.download(this@MainActivity, available) { percent ->
                                                        updateScope.launch { updateStatus = "İndiriliyor · $percent%" }
                                                    }
                                                    updateFile = file; updateStatus = "İmza doğrulandı. Kurulum için dokun."
                                                } catch (e: CancellationException) { throw e }
                                                catch (e: Exception) { updateFile = null; updateStatus = e.message ?: "İndirme veya APK doğrulama başarısız" }
                                                finally { updateBusy = false }
                                            }
                                        }) { Text(if (updateFile == null) "Güncellemeyi indir" else "Güncellemeyi kur") }
                                    }
                                }
                            } else TextButton(modifier = Modifier.dust(3), enabled = !updateBusy, onClick = { checkUpdate() }) { Text(if (updateBusy) "Sürüm kontrol ediliyor" else updateStatus.ifBlank { "Güncellemeyi kontrol et" }) }
                        }
                        Spacer(Modifier.height(28.dp))
                        Box(Modifier.dust(2).size(144.dp).background(Brush.radialGradient(listOf(
                            if (state.connected) Color(0xFF97C1FF) else Color(0xFF657DAB),
                            Color(0xFF347A99), Color(0xFFFFFFFF))), CircleShape),
                            contentAlignment = Alignment.Center) {
                            Icon(if (state.sharing) Icons.Default.Visibility else Icons.Default.Mic,
                                contentDescription = null, modifier = Modifier.size(52.dp), tint = Color.White)
                        }
                        Spacer(Modifier.height(24.dp))
                        if (!hasKey || changeKey) {
                            Text("Gemini API anahtarını ekle", style = MaterialTheme.typography.headlineSmall)
                            Spacer(Modifier.height(12.dp))
                            OutlinedTextField(value = keyInput, onValueChange = { keyInput = it },
                                modifier = Modifier.fillMaxWidth(), label = { Text("Gemini API anahtarı") },
                                singleLine = true, visualTransformation = PasswordVisualTransformation())
                            Spacer(Modifier.height(12.dp))
                            Button(modifier = Modifier.dust(4).fillMaxWidth(), enabled = keyInput.trim().length >= 10, onClick = {
                                runCatching { keys.save(keyInput); hasKey = true; changeKey = false; keyInput = ""; permissionError = "" }
                                    .onFailure { permissionError = "Anahtar güvenli şekilde kaydedilemedi." }
                            }) { Text("Kaydet ve devam et") }
                            TextButton(modifier = Modifier.dust(5), onClick = {
                                runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://aistudio.google.com/apikey"))) }
                            }) { Text("Gemini API anahtarı al") }
                            if (hasKey) TextButton(modifier = Modifier.dust(6), onClick = { changeKey = false; keyInput = "" }) { Text("Vazgeç") }
                        } else {
                            Text(state.status, style = MaterialTheme.typography.titleLarge)
                            if (state.remaining > 0) Text("Kalan süre: %02d:%02d".format(state.remaining / 60, state.remaining % 60))
                            if (state.planProgress.isNotBlank()) Text(state.planProgress + " tamamlandı" + if (state.taskStep.isNotBlank()) " · " + state.taskStep else "")
                            if (state.approval.isNotBlank()) {
                                Card(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text("İşlemi onaylıyor musunuz?", fontWeight = FontWeight.SemiBold)
                                        Text(state.approval)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(modifier = Modifier.dust(7), onClick = { GeminiLiveService.confirmAction(true) }, enabled = state.phase != "Uyguluyor") { Text("Onayla") }
                                            OutlinedButton(modifier = Modifier.dust(8), onClick = { GeminiLiveService.confirmAction(false) }, enabled = state.phase != "Uyguluyor") { Text("Reddet") }
                                        }
                                    }
                                }
                            }
                            Text(if (state.connected) "Bağlandı" else "Tek model · " + com.example.live.LiveProtocol.MODEL,
                                color = Color(0xFF516576), fontSize = 13.sp)
                            Spacer(Modifier.height(24.dp))
                            if (!state.active) {
                                TextButton(modifier = Modifier.dust(9), onClick = { showAssistantSettings = !showAssistantSettings }) { Text("Asistan ayarları") }
                                if (showAssistantSettings) {
                                    ProfileControls { learnDevice = true; begin(true, true) }
                                    OutlinedTextField(value = assistantName, onValueChange = { assistantName = it.take(32) },
                                        label = { Text("Asistan adı") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text("Adıyla seslen", Modifier.weight(1f))
                                        Switch(checked = wakeEnabled, onCheckedChange = { wakeEnabled = it })
                                    }
                                    Text("Açıkken cihaz içi Türkçe konuşma tanıma gerekir. Yalnızca adıyla başlayan komutlar Gemini'ye iletilir.", fontSize = 12.sp)
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text("Rutin işlemlere önceden izin ver", Modifier.weight(1f))
                                        Switch(checked = routineAllowed, onCheckedChange = { routineAllowed = it })
                                    }
                                    Text("Açıkken açıkça istediğin ücretsiz yükleme/güncelleme ve WhatsApp mesajları için tekrar onay sorulmaz. Silme, ödeme ve hassas ekranlar kapsam dışıdır.", fontSize = 12.sp)
                                    Button(modifier = Modifier.dust(10), onClick = { preferences.name = assistantName; preferences.wake = wakeEnabled; preferences.routineAutoApproval = routineAllowed; assistantName = preferences.name; showAssistantSettings = false }) { Text("Kaydet") }
                                }
                                Button(modifier = Modifier.dust(11).fillMaxWidth().height(54.dp), onClick = { begin(true, true) }) {
                                    Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(10.dp)); Text("Otonom cihaz görevi")
                                }
                                Text("Gemini ekranı görür ve izin verdiğin işlemleri gerçekleştirir.", color = Color(0xFF516576), fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                                Spacer(Modifier.height(10.dp))
                                OutlinedButton(modifier = Modifier.dust(12).fillMaxWidth().height(50.dp), onClick = { begin(false, false) }) {
                                    Icon(Icons.Default.Mic, null); Spacer(Modifier.width(10.dp)); Text("Sadece canlı konuş")
                                }
                                OutlinedButton(modifier = Modifier.dust(13).fillMaxWidth().height(50.dp), onClick = { begin(true, false) }) {
                                    Icon(Icons.Default.Visibility, null); Spacer(Modifier.width(10.dp)); Text("Sadece ekranı paylaş")
                                }
                                if (!accessibility) TextButton(modifier = Modifier.dust(2), onClick = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                                    Text("Erişilebilirlik iznini aç")
                                }
                                Text("Ekran ve ses Gemini'ye iletilir. Ödeme, parola ve hassas işlemleri kendin yap.",
                                    color = Color(0xFF516576), fontSize = 12.sp)
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedButton(modifier = Modifier.dust(3), onClick = { GeminiLiveService.toggleMicrophone() }) {
                                        Text(if (state.mic) "Sustur" else "Mikrofonu aç")
                                    }
                                    Button(modifier = Modifier.dust(4), onClick = { stopSession() }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC54F58), contentColor = Color.White)) {
                                        Icon(Icons.Default.Stop, null); Spacer(Modifier.width(6.dp)); Text("Durdur")
                                    }
                                }
                                if (state.sharing) Text(if (state.control) "Ekran paylaşımı · Kontrol açık" else "Ekran paylaşımı · Salt izleme",
                                    color = Color(0xFF135D80), modifier = Modifier.padding(top = 12.dp))
                                TextButton(modifier = Modifier.dust(5), onClick = { GeminiLiveService.toggleSpeaker() }) { Text(if (state.speaker) "Asistan sesini kapat" else "Asistan sesini aç") }
                                Spacer(Modifier.height(20.dp))
                                OutlinedTextField(value = prompt, onValueChange = { prompt = it },
                                    modifier = Modifier.fillMaxWidth(), label = { Text(if (state.control) "Görev yaz • Örn. YouTube'u aç" else "Gemini'ye yaz") }, enabled = state.connected,
                                    trailingIcon = { IconButton(modifier = Modifier.dust(6), enabled = state.connected && prompt.isNotBlank(), onClick = {
                                        GeminiLiveService.sendText(prompt); prompt = ""
                                    }) { Icon(Icons.Default.Send, "Gönder") } })
                            }
                            if (state.userText.isNotBlank() || state.assistantText.isNotBlank()) {
                                Spacer(Modifier.height(24.dp))
                                Card(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (state.userText.isNotBlank()) {
                                            Text("Sen", fontSize = 12.sp, color = Color(0xFF516576)); Text(state.userText)
                                        }
                                        if (state.assistantText.isNotBlank()) {
                                            Text(assistantName, fontSize = 12.sp, color = Color(0xFF135D80)); Text(state.assistantText)
                                        }
                                    }
                                }
                            }
                            TextButton(modifier = Modifier.dust(7), onClick = { showLogs = true }) { Text("Tanılama kayıtları") }
                        }
                        if (permissionError.isNotBlank()) Text(permissionError, color = MaterialTheme.colorScheme.error)
                    }
                }
                if (showLogs) {
                    val logs = remember { AgentLogStore.read(this@MainActivity).filter { it.tag == "GeminiLive" }.take(40) }
                    AlertDialog(onDismissRequest = { showLogs = false }, title = { Text("Tanılama") },
                        text = { Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
                            if (logs.isEmpty()) Text("Henüz kayıt yok.")
                            logs.forEach { Text(AgentLogStore.formatTimestamp(it.timestamp) + " · " + it.level + " · " + it.message,
                                modifier = Modifier.padding(bottom = 8.dp), fontSize = 12.sp) }
                        } }, confirmButton = { TextButton(modifier = Modifier.dust(8), onClick = { showLogs = false }) { Text("Kapat") } })
                }
            }
        }
    }
    override fun onResume() {
        super.onResume()
        accessibility = AiDeviceAccessibilityService.isAccessibilityEnabled(this)
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("share", requestedShare)
        outState.putBoolean("control", requestedControl)
        outState.putBoolean("learn", learnDevice)
        super.onSaveInstanceState(outState)
    }
    private fun begin(share: Boolean, control: Boolean) {
        if (GeminiLiveService.state.value.active) return
        permissionError = ""
        if (share && control && !AiDeviceAccessibilityService.isAccessibilityEnabled(this)) {
            learnDevice = false
            permissionError = "Lumina erişilebilirlik iznini açıp dönün ve Otonom cihaz görevi düğmesine tekrar basın."
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); return
        }
        requestedShare = share; requestedControl = control
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) continueStart()
        else recordPermission.launch(Manifest.permission.RECORD_AUDIO)
    }
    private fun continueStart() {
        if (!requestedShare) { launchSession(null); return }
        val manager = getSystemService(MediaProjectionManager::class.java)
        val intent = if (Build.VERSION.SDK_INT >= 34) manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            else manager.createScreenCaptureIntent()
        capturePermission.launch(intent)
    }
    private fun launchSession(data: Intent?) {
        val intent = Intent(this, GeminiLiveService::class.java).setAction(GeminiLiveService.START)
            .putExtra("learn_device", learnDevice && requestedControl && data != null)
            .putExtra(GeminiLiveService.EXTRA_CONTROL, requestedControl && data != null)
        learnDevice = false
        if (data != null) intent.putExtra(GeminiLiveService.EXTRA_PROJECTION, data)
        runCatching { if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent) }
            .onFailure { permissionError = "Canlı servis başlatılamadı." }
    }
    private fun stopSession() {
        startService(Intent(this, GeminiLiveService::class.java).setAction(GeminiLiveService.STOP))
    }
}




