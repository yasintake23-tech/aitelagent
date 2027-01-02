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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.live.GeminiLiveService
import com.example.live.LiveKeyStore
import com.example.live.LiveUpdater
import com.example.live.StandbyWakeService
import com.example.live.LivePreferences
import com.example.live.LiveVoices
import com.example.live.LiveMemoryStore
import com.example.live.AssistantMemory
import com.example.live.MemoryDirective
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import com.example.service.AiDeviceAccessibilityService
import com.example.data.security.AgentLogStore

class MainActivity : ComponentActivity() {
    private lateinit var keys: LiveKeyStore
    private var hasKey by mutableStateOf(false)
    private var accessibility by mutableStateOf(false)
    private var permissionError by mutableStateOf("")
    private var startup by mutableStateOf("")
    private var launchGeneration = 0
    private var wakeLaunch by mutableStateOf(false)
    private var wakeFocusAfterConnect by mutableStateOf(false)
    private val standbyPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if(granted) configureStandby(true) else permissionError="Arka plan uyandırma için mikrofon izni gerekli."
    }
    private fun configureStandby(enable:Boolean) {
        val prefs=LivePreferences(this)
        if(!enable) {
            prefs.standby=false; StandbyWakeService.stop(this); return
        }
        if(!StandbyWakeService.available(this)) {
            prefs.standby=false
            permissionError="Cihazda çevrimdışı ses tanıma bulunamadı (Android 12+ gerekli)."
            return
        }
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
            standbyPermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        prefs.standby=true
        lifecycle.runOnceOnResume {
            if(!StandbyWakeService.start(this)) prefs.standby=false
        }
    }
    override fun onNewIntent(intent:Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receiveWake()
    }
    private fun receiveWake() {
        val token=intent.getStringExtra(StandbyWakeService.TOKEN) ?: return
        intent.removeExtra(StandbyWakeService.TOKEN)
        if(StandbyWakeService.consume(token)) wakeLaunch=true
    }
    private fun startupLog(message: String) {
        runCatching { AgentLogStore.record(this, "INFO", "GeminiLive", message) }
    }
    private var learnDevice = false
    private var lens by mutableStateOf(0)
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) begin(true, true) else { wakeFocusAfterConnect=false; StandbyWakeService.releaseHandoff(); permissionError = "Kamera izni verilmedi. Ayarlardan kamera modunu kapatabilir veya izin verebilirsin." }
    }
    private var requestedShare = false
    private var requestedControl = false
    private val recordPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) continueStart() else { learnDevice = false; wakeFocusAfterConnect=false; StandbyWakeService.releaseHandoff(); permissionError = "Canlı konuşma için mikrofon izni gerekli." }
    }
    private val capturePermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        startup = ""
        if (result.resultCode == RESULT_OK && data != null) {
            startupLog("Ekran paylaşımı onaylandı")
            launchSession(data)
        }
        else { learnDevice = false; wakeFocusAfterConnect=false; StandbyWakeService.releaseHandoff(); permissionError = "Ekran paylaşımı iptal edildi." }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        keys = LiveKeyStore(this)
        lens = savedInstanceState?.getInt("lens") ?: 0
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
                LaunchedEffect(state.active, state.status) {
                    if (state.active || (!state.active && state.status != "Hazır" && startup == "Asistan başlatılıyor…")) {
                        startup = ""
                    }
                }
                var changeKey by remember { mutableStateOf(false) }
                var keyInput by remember { mutableStateOf("") }
                var prompt by remember { mutableStateOf("") }

                val preferences = remember { com.example.live.LivePreferences(this@MainActivity) }
                var assistantName by remember { mutableStateOf(preferences.name) }
                var selectedVoice by remember { mutableStateOf(preferences.voice) }
                var wakeEnabled by remember { mutableStateOf(preferences.wake) }
                val standbyStatus by StandbyWakeService.status.collectAsState()
                var standbyEnabled by remember { mutableStateOf(preferences.standby) }
                LaunchedEffect(standbyStatus) { standbyEnabled=preferences.standby }
                LaunchedEffect(wakeFocusAfterConnect,state.connected) {
                    if(wakeFocusAfterConnect && state.connected) {
                        wakeFocusAfterConnect=false
                        GeminiLiveService.listenNow()
                    }
                }
                var routineAllowed by remember { mutableStateOf(preferences.routineAutoApproval) }
                var experimentalAutonomy by remember { mutableStateOf(preferences.experimentalAutonomy) }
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
                val vision = remember { getSharedPreferences("vision", MODE_PRIVATE) }
                var guard by remember { mutableStateOf(vision.getBoolean("guard",false)) }
                LaunchedEffect(guard) { if(guard) lens=1 }
                var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("home") }
                fun navigate(to: String) {
                    if (page == "voice") assistantName = preferences.name
                    changeKey = false
                    keyInput = ""
                    page = to
                }
                var scanning by remember { mutableStateOf(false) }
                var scanMessage by remember { mutableStateOf("") }
                val confirmRescan = androidx.activity.compose.rememberLauncherForActivityResult(
                    ActivityResultContracts.StartActivityForResult()
                ) { result ->
                    if(result.resultCode == RESULT_OK && !GeminiLiveService.state.value.active) scanning=true
                    else scanMessage="Doğrulama iptal edildi. Portre değiştirilmedi."
                }
                @Suppress("DEPRECATION")
                fun rescan() {
                    if(GeminiLiveService.state.value.active) return
                    val lock=getSystemService(android.app.KeyguardManager::class.java)
                    val prompt=lock.createConfirmDeviceCredentialIntent("Erneys Asistan","Yeni yüz kaydı için cihaz kilidini doğrula.")
                    if(prompt!=null) confirmRescan.launch(prompt)
                    else scanMessage="Yüzü yenilemek için önce cihaz kilidi ayarla."
                }
                val scanPermission = androidx.activity.compose.rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted ->
                    if(granted) rescan() else scanMessage="Kamera izni gerekli."
                }
                if(scanning) {
                    androidx.activity.compose.BackHandler { scanning=false }
                    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
                        .padding(24.dp), verticalArrangement=Arrangement.spacedBy(18.dp)) {
                        Portrait { scanning=false }
                    }
                    return@MaterialTheme
                }
                fun back() = navigate(if (page == "menu") "home" else "menu")
                androidx.activity.compose.BackHandler(page != "home") { back() }
                LaunchedEffect(wakeLaunch) {
                    if(wakeLaunch) {
                        wakeLaunch=false
                        if(state.active) GeminiLiveService.listenNow()
                        else if(hasKey) {
                            page="home"
                            wakeFocusAfterConnect=true
                            begin(true,true)
                        } else navigate("key")
                    }
                }
                if (page == "home") {
                    EyeHome(state, permissionError.ifBlank { startup }, {
                        navigate(if (state.approval.isNotBlank()) "session" else "menu")
                    }) {
                        when {
                            state.active -> stopSession()
                            !hasKey -> navigate("key")
                            else -> begin(true, true)
                        }
                    }
                    return@MaterialTheme
                }
                SettingsCatalog(page, assistantName, state.active, hasKey, accessibility, update != null,
                { navigate(it) }, { back() }) {
                    when (page) {
                        "updates" -> {
                            if (state.active) Text("Güncelleme için oturumu durdur.")
                            if (!state.active) {
                                val available = update
                                if (available != null) {
                                    Card(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                                        Column(Modifier.padding(12.dp)) {
                                            Text(available.title, fontWeight = FontWeight.SemiBold)
                                            if (updateStatus.isNotBlank()) Text(updateStatus, fontSize = 12.sp)
                                            Button(modifier = Modifier, enabled = !updateBusy, onClick = {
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
                                } else TextButton(modifier = Modifier, enabled = !updateBusy, onClick = { checkUpdate() }) { Text(if (updateBusy) "Sürüm kontrol ediliyor" else updateStatus.ifBlank { "Güncellemeyi kontrol et" }) }
                            }
                        }
                        "key" -> {
                            if (state.active) Text("Anahtar değişikliği için oturumu durdur.")
                            else if (hasKey && !changeKey) {
                                Text("API anahtarın kayıtlı.")
                                OutlinedButton(onClick = { changeKey = true }) { Text("Anahtarı değiştir") }
                            } else {
                                OutlinedTextField(value = keyInput, onValueChange = { keyInput = it },
                                modifier = Modifier.fillMaxWidth(), label = { Text("Gemini API anahtarı") },
                                singleLine = true, visualTransformation = PasswordVisualTransformation())
                                Spacer(Modifier.height(12.dp))
                                Button(modifier = Modifier.fillMaxWidth(), enabled = keyInput.trim().length >= 10, onClick = {
                                    runCatching { keys.save(keyInput.trim()); hasKey = true; changeKey = false; keyInput = ""; permissionError = ""; navigate("menu") }
                                    .onFailure { permissionError = "Anahtar güvenli şekilde kaydedilemedi." }
                                }) { Text("Kaydet ve devam et") }
                                TextButton(modifier = Modifier, onClick = {
                                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://aistudio.google.com/apikey"))) }
                                }) { Text("Gemini API anahtarı al") }
                                if (hasKey) TextButton(modifier = Modifier, onClick = { changeKey = false; keyInput = "" }) { Text("Vazgeç") }
                            }
                        }
                        "voice" -> {
                            OutlinedTextField(value = assistantName, onValueChange = { assistantName = it.take(32) },
                            label = { Text("Asistan adı") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Adıyla seslen", Modifier.weight(1f))
                                Switch(checked = wakeEnabled, onCheckedChange = { wakeEnabled = it; preferences.wake = it })
                            }
                            Text("Açıkken cihaz içi Türkçe konuşma tanıma gerekir. Adınla veya Hey buraya bak diyerek seslen.", fontSize = 12.sp)
                            HorizontalDivider()
                            Text("Asistan sesi", fontWeight = FontWeight.Bold)
                            Text("Ses değişikliği bir sonraki canlı oturumda uygulanır.", fontSize = 12.sp)
                            LiveVoices.options.forEach { (voice, description) ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = selectedVoice == voice, enabled = !state.active, onClick = { selectedVoice = voice; preferences.voice = voice })
                                    Column { Text(voice, fontWeight = FontWeight.Medium); Text(description, fontSize = 12.sp) }
                                }
                            }
                            HorizontalDivider()
                            Text("Arka planda uyandırma",fontWeight=FontWeight.Bold)
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                Text("Her zaman hazır ol",Modifier.weight(1f))
                                Switch(checked=standbyEnabled,onCheckedChange={
                                    configureStandby(it)
                                    standbyEnabled=preferences.standby
                                })
                            }
                            Text(standbyStatus,fontSize=13.sp)
                            Text("90 saniye görev ve konuşma olmadığında canlı oturum kapanır. Cihaz içi tanıma mikrofonu kullanarak yalnızca uyandırma sözcüklerini bekler. Ses Gemini’ye gönderilmez. Yeniden uyandığında Android ekran paylaşımı onayı gerekir. Beklemeyi bildirimden kapatabilirsin.",fontSize=12.sp)
                            if(permissionError.isNotBlank()) Text(permissionError,color=MaterialTheme.colorScheme.error)
                            TextButton(onClick={
                                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    android.net.Uri.parse("package:"+packageName)))
                            }) { Text("Pil ve bildirim ayarları") }
                            Button(enabled = assistantName.isNotBlank(), onClick = {
                                preferences.name = assistantName
                                assistantName = preferences.name
                                navigate("menu")
                            }) { Text("Adı kaydet") }
                            if (state.active) Text("Yeni ayarlar sonraki oturumda geçerli olur.")
                        }
                        "camera" -> {
                            Text("Başla ile seçtiğin kamera açılır. Görüntü yüzen panelde görünür ve ekranla birlikte Gemini’ye iletilir. Oturumu durdurunca kamera kapanır.")
                            listOf("Kapalı","Ön kamera","Arka kamera").forEachIndexed { index, title ->
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    RadioButton(selected=lens==index,enabled=!state.active && !guard,onClick={lens=index})
                                    Text(title)
                                }
                            }
                            if (guard) Text("Ben miyim? açıkken ön kamera kullanılır.")
                            Text("Örnek komut • Kuşumu 30 dakika izle. Kadrajdan çıkınca YouTube’da kuş sesi aç, dönünce duraklat.")
                            Text("Önce kuşu net göster. Küçük veya örtülü kuşlar algılanamayabilir. Süreli kuş takibi bitince oturum kapanır. Diğer kullanımlarda kamerayı kapatmak için oturumu durdur.")
                        }
                        "privacy" -> {
                            var warning by remember { mutableStateOf("") }
                            Text("Ben miyim? · Deneysel",fontWeight=FontWeight.Bold)
                            Text("Otonom oturumda ön kamerayı açar. Yüzün yerel portreyle karşılaştırılır. Yüz yoksa komutlar engellenir. Tekrarlanan uyumsuzluk oturumu bitirir ve ekranı kilitlemeyi dener. Fotoğrafla yanıltılabilir veya seni yanlış tanıyabilir. Kilit açma yöntemini Android belirler.")
                            Switch(checked=guard, enabled=!state.active,onCheckedChange={ enable ->
                                warning = when {
                                    enable && Build.VERSION.SDK_INT < 28 -> "Android 9 veya üzeri gerekir."
                                    enable && !getSystemService(android.app.KeyguardManager::class.java).isDeviceSecure -> "Önce cihaz kilidi ayarla."
                                    enable && keys.local("portrait")==null -> "Kayıtlı bir yüz portresi gerekiyor."
                                    else -> ""
                                }
                                if(warning.isBlank()) {
                                    guard=enable
                                    vision.edit().putBoolean("guard",enable).apply()
                                    lens=if(enable) 1 else 0
                                }
                            })
                            if(warning.isNotEmpty()) Text(warning)
                            OutlinedButton(enabled=!state.active,onClick={
                                scanMessage=""
                                warning=""
                                if(checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED) rescan()
                                else scanPermission.launch(Manifest.permission.CAMERA)
                            }) { Text("Yüzü yeniden tara") }
                            Text("Yeni portre yalnızca tek yüz okunabilirse cihazda şifreli kaydedilir.",fontSize=12.sp)
                            if(scanMessage.isNotBlank()) Text(scanMessage)
                            HorizontalDivider()
                            Text(if (accessibility) "Erişilebilirlik servisi açık" else "Erişilebilirlik servisi kapalı")
                            OutlinedButton(onClick = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                                Text("Erişilebilirlik ayarları")
                            }
                            val powerManager = getSystemService(android.os.PowerManager::class.java)
                            val ignoringBattery = powerManager?.isIgnoringBatteryOptimizations(packageName) == true
                            Text(
                                if (ignoringBattery) "Arka plan koruması açık (pil kısıtlaması yok)"
                                else "Pil kısıtlaması aktif — Android arka planda yavaşlatabilir",
                                fontSize = 12.sp
                            )
                            if (!ignoringBattery) {
                                OutlinedButton(onClick = {
                                    runCatching {
                                        startActivity(
                                            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                                                .setData(android.net.Uri.parse("package:" + packageName))
                                        )
                                    }.onFailure {
                                        runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                                    }
                                }) {
                                    Text("Pil kısıtlamasını kaldır")
                                }
                            }
                            TextButton(onClick = { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.parse("package:" + packageName))) }) { Text("Uygulama izinleri") }
                            HorizontalDivider()
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Rutin işlemlere önceden izin ver", Modifier.weight(1f))
                                Switch(checked = routineAllowed, onCheckedChange = { routineAllowed = it; preferences.routineAutoApproval = it })
                            }
                            Text("Açıkken açıkça istediğin ücretsiz yükleme/güncelleme ve WhatsApp mesajları için tekrar onay sorulmaz. Silme, ödeme ve hassas ekranlar kapsam dışıdır.", fontSize = 12.sp)
                            HorizontalDivider()
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Full otonom · Deneysel", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                                Switch(checked = experimentalAutonomy, onCheckedChange = {
                                    experimentalAutonomy = it; preferences.experimentalAutonomy = it
                                })
                            }
                            Text("Açıkken yalnızca verdiğin görevdeki ücretsiz kurulum, indirme, mesaj gönderme ve normal cihaz eylemleri tekrar onay olmadan yürütülür. Ödeme, hassas veriler, silme ve Android'in zorunlu izinleri ayrı kalır. İstediğin an kapatabilirsin.", fontSize = 12.sp)
                        }
                        "memory" -> MemoryControls(state.active)
                        "profile" -> ProfileControls(state.active) {
                            if (!hasKey) navigate("key")
                            else if (!state.active) { learnDevice = true; begin(true, true) }
                        }
                        "session" -> {
                            Text(state.status, style = MaterialTheme.typography.titleLarge)
                            if (state.remaining > 0) Text("Kalan süre: %02d:%02d".format(state.remaining / 60, state.remaining % 60))
                            if (state.planProgress.isNotBlank()) Text(state.planProgress + if (state.taskStep.isNotBlank()) " · " + state.taskStep else "")
                            if (state.approval.isNotBlank()) {
                                Card(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text("İşlemi onaylıyor musunuz?", fontWeight = FontWeight.SemiBold)
                                        Text(state.approval)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(modifier = Modifier, onClick = { GeminiLiveService.confirmAction(true) }, enabled = state.phase != "Uyguluyor") { Text("Onayla") }
                                            OutlinedButton(modifier = Modifier, onClick = { GeminiLiveService.confirmAction(false) }, enabled = state.phase != "Uyguluyor") { Text("Reddet") }
                                        }
                                    }
                                }
                            }
                            if (!state.active && !hasKey) {
                                Button(onClick = { navigate("key") }) { Text("API anahtarını ekle") }
                            } else if (!state.active) {
                                Text("Ekran paylaşımı, mikrofon ve cihaz kontrolü için ana ekrandaki Başla düğmesini kullan.")
                                OutlinedButton(modifier = Modifier.fillMaxWidth().height(50.dp), onClick = { begin(false, false) }) {
                                    Icon(Icons.Default.Mic, null); Spacer(Modifier.width(10.dp)); Text("Sadece canlı konuş")
                                }
                                OutlinedButton(modifier = Modifier.fillMaxWidth().height(50.dp), onClick = { begin(true, false) }) {
                                    Icon(Icons.Default.Visibility, null); Spacer(Modifier.width(10.dp)); Text("Sadece ekranı paylaş")
                                }
                                Text("Ekran ve ses Gemini'ye iletilir. Ödeme, parola ve hassas işlemleri kendin yap.",
                                color = Color(0xFF516576), fontSize = 12.sp)
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedButton(modifier = Modifier, onClick = { GeminiLiveService.toggleMicrophone() }) {
                                        Text(if (state.mic) "Sustur" else "Mikrofonu aç")
                                    }
                                    Button(modifier = Modifier, onClick = { stopSession() }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC54F58), contentColor = Color.White)) {
                                        Icon(Icons.Default.Stop, null); Spacer(Modifier.width(6.dp)); Text("Durdur")
                                    }
                                }
                                if (state.sharing) Text(if (state.control) "Ekran paylaşımı · Kontrol açık" else "Ekran paylaşımı · Salt izleme",
                                color = Color(0xFF135D80), modifier = Modifier.padding(top = 12.dp))
                                TextButton(modifier = Modifier, onClick = { GeminiLiveService.toggleSpeaker() }) { Text(if (state.speaker) "Asistan sesini kapat" else "Asistan sesini aç") }
                                Spacer(Modifier.height(20.dp))
                                OutlinedTextField(value = prompt, onValueChange = { prompt = it },
                                modifier = Modifier.fillMaxWidth(), label = { Text(if (state.control) "Görev yaz • Örn. YouTube'u aç" else "Gemini'ye yaz") }, enabled = state.connected,
                                trailingIcon = { IconButton(modifier = Modifier, enabled = state.connected && prompt.isNotBlank(), onClick = {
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
                        }
                        "logs" -> {
                            Text("Model · " + com.example.live.LiveProtocol.MODEL)
                            Text(state.status)
                            TextButton(modifier = Modifier, onClick = { showLogs = true }) { Text("Tanılama kayıtları") }
                        }
                    }
                    if (startup.isNotBlank() && !state.active) Text(startup)
                    if (permissionError.isNotBlank() && page in listOf("key","session","profile"))
                    Text(permissionError, color = MaterialTheme.colorScheme.error)
                }
                if (showLogs) {
                    val logs = remember { AgentLogStore.read(this@MainActivity).filter { it.tag == "GeminiLive" }.take(40) }
                    AlertDialog(onDismissRequest = { showLogs = false }, title = { Text("Tanılama") },
                    text = { Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
                            if (logs.isEmpty()) Text("Henüz kayıt yok.")
                            logs.forEach { Text(AgentLogStore.formatTimestamp(it.timestamp) + " · " + it.level + " · " + it.message,
                                modifier = Modifier.padding(bottom = 8.dp), fontSize = 12.sp) }
                        } }, confirmButton = { TextButton(modifier = Modifier, onClick = { showLogs = false }) { Text("Kapat") } })
                }
            }
        }
    }
    override fun onResume() {
        super.onResume()
        receiveWake()
        if(LivePreferences(this).standby && getSharedPreferences("first_boot",MODE_PRIVATE).getBoolean("cinematic_v3",false)) {
            lifecycle.runOnceOnResume { StandbyWakeService.start(this) }
        }
        accessibility = AiDeviceAccessibilityService.isAccessibilityEnabled(this)
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("lens", lens)
        outState.putBoolean("share", requestedShare)
        outState.putBoolean("control", requestedControl)
        outState.putBoolean("learn", learnDevice)
        super.onSaveInstanceState(outState)
    }
    private fun begin(share: Boolean, control: Boolean) {
        if (GeminiLiveService.state.value.active || startup.isNotEmpty()) return
        permissionError = ""
        startupLog("Başlatma isteği: ekran=$share kontrol=$control")
        if (share && control && !AiDeviceAccessibilityService.isAccessibilityEnabled(this)) {
            learnDevice = false
            permissionError = "Erneys Asistan erişilebilirlik iznini açıp dönün ve ana ekrandaki Başla düğmesine tekrar basın."
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); return
        }
        if (control && getSharedPreferences("vision", MODE_PRIVATE).getBoolean("guard", false)) {
            if(keys.local("portrait")==null) {
                permissionError="Portre yok. Güvenlik ve izinler bölümünde Ben miyim? ayarını kontrol et."
                learnDevice=false
                return
            }
            lens=1
        }
        if (control && lens!=0 && checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED) {
            cameraPermission.launch(Manifest.permission.CAMERA)
            return
        }
        requestedShare = share; requestedControl = control
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) continueStart()
        else recordPermission.launch(Manifest.permission.RECORD_AUDIO)
    }
    private fun continueStart() {
        if (!requestedShare) { launchSession(null); return }
        val requestId = ++launchGeneration
        startup = "Ekran paylaşımı onayı bekleniyor…"
        lifecycle.runOnceOnResume {
            runCatching {
                val manager = getSystemService(MediaProjectionManager::class.java)
                val request = if (Build.VERSION.SDK_INT >= 34)
                    manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                else manager.createScreenCaptureIntent()
                capturePermission.launch(request)
                startupLog("Ekran paylaşımı iletişim kutusu istendi")
                window.decorView.postDelayed({
                    if (!isDestroyed && requestId == launchGeneration && startup.isNotEmpty() &&
                        lifecycle.currentState == androidx.lifecycle.Lifecycle.State.RESUMED && hasWindowFocus()) {
                        startup = ""
                        learnDevice = false
                        permissionError = "Android paylaşım onayı alınamadı. Başla’ya tekrar dokun."
                        startupLog(permissionError)
                    }
                }, 8000L)
            }.onFailure {
                startup = ""
                learnDevice = false
                permissionError = "Ekran paylaşımı açılamadı (${it.javaClass.simpleName}). Tekrar dene."
                startupLog(permissionError)
            }
        }
    }

    private fun launchSession(data: Intent?) {
        startup = "Asistan başlatılıyor…"
        val generation = ++launchGeneration
        lifecycle.runOnceOnResume {
            if (generation == launchGeneration) startLiveService(data, generation)
        }
    }

    private fun startLiveService(data: Intent?, generation: Int) {
        if (GeminiLiveService.state.value.active) {
            startup = ""
            return
        }
        StandbyWakeService.suspendForLive()
        val intent = Intent(this, GeminiLiveService::class.java).setAction(GeminiLiveService.START)
        .putExtra("learn_device", learnDevice && requestedControl && data != null)
        .putExtra("lens", if(requestedControl && data!=null) lens else 0)
        .putExtra(GeminiLiveService.EXTRA_CONTROL, requestedControl && data != null)
        learnDevice = false
        if (data != null) intent.putExtra(GeminiLiveService.EXTRA_PROJECTION, data)
        runCatching {
            checkNotNull(if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent))
            startupLog("Canlı servis başlatma isteği gönderildi")
            window.decorView.postDelayed({
                if (!isDestroyed && generation == launchGeneration && startup.isNotBlank()) {
                    startup = ""
                    val current = GeminiLiveService.state.value
                    if (!current.active) {
                        permissionError = current.status.takeUnless { it == "Hazır" || it == "Oturum durduruldu" }
                            ?: "Asistan başlatılamadı. Başla’ya tekrar dokun."
                        startupLog(permissionError)
                    }
                }
            }, 8000L)
        }.onFailure {
            startup = ""
            permissionError = "Canlı servis başlatılamadı (${it.javaClass.simpleName})."
            startupLog(permissionError)
        }
    }
    private fun stopSession() {
        startService(Intent(this, GeminiLiveService::class.java).setAction(GeminiLiveService.STOP))
    }
}





@Composable
private fun MemoryControls(active: Boolean) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember(context) { LiveMemoryStore(context) }
    val scope = rememberCoroutineScope()
    var memory by remember { mutableStateOf(AssistantMemory()) }
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var confirmReset by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        runCatching { withContext(Dispatchers.IO) { store.ensure() to store.mirror() } }
            .onSuccess { (value, exported) -> memory=value; ready=true; message=if(exported) "Şifreli kopya güncel." else "Yerel hafıza hazır; Download kopyası oluşturulamadı." }
            .onFailure { message="Hafıza okunamadı." }
    }
    fun edit(directive: MemoryDirective?) {
        if (active || busy) return
        busy=true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val value=if(directive==null) store.reset() else store.update(directive)
                    value to store.mirror()
                }
                memory=result.first
                message=if(result.second) "Hafıza ve şifreli kopya güncellendi." else "Yerel hafıza güncel; Download kopyası yazılamadı."
            } catch (e: CancellationException) { throw e }
            catch (_:Exception) { message="Hafıza güncellenemedi." }
            finally { busy=false }
        }
    }
    Text("Kayıtlı hitap",fontWeight=FontWeight.Bold)
    if(ready) Text(memory.address,fontSize=23.sp,fontWeight=FontWeight.SemiBold)
    Text("Örnek: Bundan sonra bana Kaptan de. Her zaman kısa cevap ver.")
    HorizontalDivider()
    Text("Öğrenilen tercihler",fontWeight=FontWeight.Bold)
    if(ready && memory.notes.isEmpty()) Text("Henüz kayıtlı tercih yok.")
    memory.notes.forEach { note ->
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text(note,Modifier.weight(1f))
            TextButton(enabled=ready && !active && !busy,onClick={edit(MemoryDirective.Forget(note))}) { Text("Sil") }
        }
    }
    HorizontalDivider()
    Text("Şifreli hafıza",fontWeight=FontWeight.Bold)
    Text(if(Build.VERSION.SDK_INT>=29) LiveMemoryStore.LOCATION else "Uygulamaya özel Downloads klasörü",fontSize=12.sp)
    Text("Cihazdaki Android Keystore anahtarıyla şifrelenir. API anahtarı, parolalar ve sohbet kayıtları burada saklanmaz. Uygulama kaldırılırsa bu cihaz anahtarı silinebilir.",fontSize=12.sp)
    if(message.isNotBlank()) Text(message,color=MaterialTheme.colorScheme.primary,fontSize=12.sp)
    if(active) Text("Hafızayı düzenlemek için canlı oturumu durdur. Yeni tercihleri konuşurken de söyleyebilirsin.",fontSize=12.sp)
    OutlinedButton(enabled=ready && !active && !busy,onClick={confirmReset=true}) { Text("Hafızayı sıfırla") }
    if(confirmReset) AlertDialog(onDismissRequest={confirmReset=false},title={Text("Kalıcı hafızayı sıfırla?")},
        text={Text("Öğrenilmiş tercihler silinecek ve hitap Patron olarak ayarlanacak.")},
        confirmButton={TextButton(onClick={confirmReset=false;edit(null)}){Text("Sıfırla")}},
        dismissButton={TextButton(onClick={confirmReset=false}){Text("Vazgeç")}})
}
