package com.example

import android.content.Context
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.*
import com.example.live.LiveKeyStore
import kotlinx.coroutines.*

internal val tones = listOf("Mutlu","Depresif","Ciddi","Uzman","Eğlenceli","Karizmatik")
internal val colors = listOf(0xFFFFD76B,0xFF91B7FA,0xFFC5CFDA,0xFF86EBD1,0xFFFF92BF,0xFFC39AFF)
internal val styles = listOf("Neşeli ve sıcak","Melankolik, sakin ve empatik","Ciddi ve kısa","Teknik, kesin ve açıklayıcı","Oyuncu ve esprili","Kendinden emin ve zarif")
internal fun Context.profile() = getSharedPreferences("assistant_profile", Context.MODE_PRIVATE)

@Composable
internal fun Personalize(stage:Int, sound:Boolean, go:(Int)->Unit, finish:(Boolean)->Unit) {
    val ctx = LocalContext.current
    val vault = remember { LiveKeyStore(ctx) }
    var key by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val greeting = "Merhaba kullanıcı, hadi seninle beni renklendirelim."
    if (stage == 9) {
        DisposableEffect(sound) {
            var voice: TextToSpeech? = null
            var alive = true
            if (sound) voice = TextToSpeech(ctx) { status ->
                if (alive && status == TextToSpeech.SUCCESS) {
                    voice?.language = java.util.Locale("tr","TR")
                    voice?.speak(greeting,TextToSpeech.QUEUE_FLUSH,null,"welcome")
                }
            }
            onDispose { alive = false; voice?.stop(); voice?.shutdown() }
        }
        LaunchedEffect(Unit) { delay(4200); go(10) }
    }
    Column(Modifier.fillMaxSize().background(Color(0xFF0B1016)).safeDrawingPadding().imePadding()
        .verticalScroll(rememberScrollState()).padding(horizontal=24.dp,vertical=64.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        when(stage) {
            7 -> {
                val exists = remember { vault.load().isNotBlank() }
                Text("lumina@linux: ~",color=Color(0xFF90FAD0),fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace)
                Text("API gir ve beynimi başlat", style=MaterialTheme.typography.headlineSmall)
                OutlinedTextField(key,{ key=it },singleLine=true, visualTransformation=PasswordVisualTransformation(),
                    label={ Text("Gemini API anahtarı") },modifier=Modifier.fillMaxWidth())
                if (error.isNotEmpty()) Text(error,color=MaterialTheme.colorScheme.error)
                Button(enabled=!busy && (exists || key.isNotBlank()), onClick={
                    busy=true
                    scope.launch {
                        val saved=withContext(Dispatchers.IO) { runCatching { if(key.isNotBlank()) vault.save(key); check(vault.load().isNotBlank()) }.isSuccess }
                        busy=false
                        if(saved) { key=""; go(8) } else error="Anahtar kaydedilemedi."
                    }
                }) { Text(if(exists && key.isBlank()) "Kayıtlı anahtarla devam et" else "Onayla") }
            }
            8 -> if(ctx.checkSelfPermission(android.Manifest.permission.CAMERA)==0) Portrait { go(9) }
                else { Text("Kamera izni kapalı. Fotoğraf eklemek isteğe bağlı."); Button(onClick={go(9)}) { Text("Devam et") } }
            9 -> Text(greeting, style=MaterialTheme.typography.headlineLarge)
            10 -> {
                Text("Nasıl biri olayım?",style=MaterialTheme.typography.headlineMedium)
                repeat(3) { row ->
                    Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        repeat(2) { col ->
                            val i=row*2+col
                            Column(Modifier.weight(1f).background(Color(colors[i]).copy(alpha=.13f),RoundedCornerShape(24.dp))
                                .clickable { ctx.profile().edit().putInt("tone",i).apply(); go(11) }.padding(12.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                                Canvas(Modifier.size(94.dp)) { drawContext.canvas.nativeCanvas.let { pixelFace(it,size.width,i,0f,"") } }
                                Text(tones[i],color=Color(colors[i]),fontSize=17.sp)
                            }
                        }
                    }
                }
            }
            else -> {
                Text("Evimi tanıyabilir miyim?",style=MaterialTheme.typography.headlineMedium)
                Text("Ana ekrana geçip cihaz modelini, Android sürümünü ve açılabilen uygulamaların adlarını öğrenirim. Bu bilgiler şifreli saklanır ve canlı oturumlarda Gemini’ye iletilir. Ekran paylaşımı için Android onayı gerekir.")
                Button(onClick={finish(true)}) { Text("Tanı") }
                TextButton(onClick={finish(false)}) { Text("Şimdi değil") }
            }
        }
    }
}

@Composable
internal fun ProfileControls(learn:()->Unit) {
    val ctx=LocalContext.current
    var msg by remember { mutableStateOf("") }
    var tone by remember { mutableStateOf(ctx.profile().getInt("tone",0)) }
    TextButton(onClick={ tone=(tone+1)%6; ctx.profile().edit().putInt("tone",tone).apply() }) { Text("Karakteri değiştir · "+tones[tone]) }
    TextButton(onClick=learn) { Text("Telefonu tanı · cihaz ve uygulama adlarını Gemini ile paylaş") }
    TextButton(onClick={ LiveKeyStore(ctx).forget("portrait"); msg="Profil fotoğrafı silindi." }) { Text("Profil fotoğrafını sil") }
    TextButton(onClick={ LiveKeyStore(ctx).forget("device"); msg="Cihaz belleği silindi." }) { Text("Cihaz belleğini sil") }
    if(msg.isNotBlank()) Text(msg)
}
