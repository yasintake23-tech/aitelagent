package com.example

import android.content.Context
import androidx.compose.runtime.saveable.rememberSaveable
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
internal fun Personalize(stage:Int, sound:Boolean, scanEnabled:Boolean, go:(Int)->Unit, finish:(Boolean)->Unit) {
    val ctx = LocalContext.current
    val vault = remember { LiveKeyStore(ctx) }
    var key by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val greeting = "Merhaba kullanıcı, hadi seninle beni renklendirelim."
    var silent by rememberSaveable { mutableStateOf(false) }
    var audioFailed by remember { mutableStateOf(false) }
    if(stage == 12) {
        LaunchedEffect(Unit) { delay(3550); go(9) }
        LaunchedEffect(sound) { if(sound) runCatching { playBootPcm(withContext(Dispatchers.Default) { machineSound() }) } }
        return
    }
    if(stage == 9) {
        LaunchedEffect(sound) {
            if(sound && !silent) {
                silent=true
                try {
                    val bytes=greetingAudio(withContext(Dispatchers.IO){vault.load()},greeting)
                    playBootPcm(bytes)
                } catch(e:Exception) { currentCoroutineContext().ensureActive(); audioFailed=true; delay(2200) }
            } else delay(3200)
            delay(450); go(10)
        }
    }
    androidx.compose.runtime.key(stage) {
    Column(Modifier.fillMaxSize().background(Color.White).safeDrawingPadding().imePadding()
        .verticalScroll(rememberScrollState()).padding(horizontal=24.dp,vertical=64.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        when(stage) {
            7 -> {
                val exists = remember { vault.load().isNotBlank() }
                Text("erneys@linux: ~",modifier=Modifier.dust(0),color=Color(0xFF006C54),fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace)
                Text("API gir ve beynimi başlat", modifier=Modifier.dust(1), style=MaterialTheme.typography.headlineSmall)
                OutlinedTextField(key,{ key=it },singleLine=true, visualTransformation=PasswordVisualTransformation(),
                    label={ Text("Gemini API anahtarı") },modifier=Modifier.dust(2).fillMaxWidth())
                if (error.isNotEmpty()) Text(error,color=MaterialTheme.colorScheme.error)
                Button(modifier=Modifier.dust(3),enabled=!busy && (exists || key.isNotBlank()), onClick={
                    busy=true
                    scope.launch {
                        val saved=withContext(Dispatchers.IO) { runCatching { if(key.isNotBlank()) vault.save(key); check(vault.load().isNotBlank()) }.isSuccess }
                        busy=false
                        if(saved) { key=""; go(8) } else error="Anahtar kaydedilemedi."
                    }
                }) { Text(if(exists && key.isBlank()) "Kayıtlı anahtarla devam et" else "Onayla") }
            }
            8 -> if(scanEnabled && ctx.checkSelfPermission(android.Manifest.permission.CAMERA)==0) Portrait() { go(12) }
                else LaunchedEffect(Unit) { go(12) }
            9 -> {
                Text(greeting, modifier=Modifier.dust(0), style=MaterialTheme.typography.headlineLarge)
                if(audioFailed) Text("Gemini sesi alınamadı.",color=MaterialTheme.colorScheme.error)
                TextButton(onClick={go(10)}) { Text("Devam et") }
            }
            10 -> {
                Text("Nasıl biri olayım?",modifier=Modifier.dust(0),style=MaterialTheme.typography.headlineMedium)
                repeat(3) { row ->
                    Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        repeat(2) { col ->
                            val i=row*2+col
                            Column(Modifier.weight(1f).dust(i+1).background(Color(colors[i]).copy(alpha=.13f),RoundedCornerShape(24.dp))
                                .clickable { ctx.profile().edit().putInt("tone",i).apply(); go(11) }.padding(12.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                                Canvas(Modifier.size(94.dp)) { drawContext.canvas.nativeCanvas.let { pixelFace(it,size.width,i,0f,"") } }
                                Text(tones[i],color=Color(0xFF162B39),fontSize=17.sp)
                            }
                        }
                    }
                }
            }
            else -> {
                Text("Evimi tanıyabilir miyim?",modifier=Modifier.dust(0),style=MaterialTheme.typography.headlineMedium)
                Text("Ana ekrana geçip cihaz modelini, Android sürümünü ve açılabilen uygulamaların adlarını öğrenirim. Bu bilgiler şifreli saklanır ve canlı oturumlarda Gemini’ye iletilir. Ekran paylaşımı için Android onayı gerekir.",modifier=Modifier.dust(2))
                Button(modifier=Modifier.dust(3),onClick={finish(true)}) { Text("Tanı") }
                TextButton(modifier=Modifier.dust(4),onClick={finish(false)}) { Text("Şimdi değil") }
            }
        }
    }
}

}

@Composable
internal fun ProfileControls(active:Boolean, learn:()->Unit) {
    val ctx=LocalContext.current
    var msg by remember { mutableStateOf("") }
    var tone by remember { mutableStateOf(ctx.profile().getInt("tone",0)) }
    Text(if(active) "Karakter seçimin sonraki oturumda geçerli olur." else "Karakter seç")
    tones.forEachIndexed { index, title ->
        Row(Modifier.fillMaxWidth().clickable {
            tone=index
            ctx.profile().edit().putInt("tone",index).apply()
        }.padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
            Canvas(Modifier.size(42.dp)) { pixelFace(drawContext.canvas.nativeCanvas,size.width,index,0f,"Dinliyor") }
            Column(Modifier.weight(1f).padding(horizontal=8.dp)) {
                Text(title)
                Text(styles[index],fontSize=12.sp)
            }
            RadioButton(selected=tone==index,onClick=null)
        }
    }
    HorizontalDivider()
    Text("Cihaz ve uygulama adlarını Gemini ile paylaşarak cihaz belleğini güncelle.")
    OutlinedButton(enabled=!active,onClick=learn) { Text("Telefonu tanı") }
    TextButton(onClick={ LiveKeyStore(ctx).forget("portrait"); msg="Profil fotoğrafı silindi." }) { Text("Profil fotoğrafını sil") }
    TextButton(onClick={ LiveKeyStore(ctx).forget("device"); msg="Cihaz belleği silindi." }) { Text("Cihaz belleğini sil") }
    if(msg.isNotBlank()) Text(msg)
}
