package com.example

import android.graphics.Bitmap
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.camera.core.*
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.face.*
import com.example.live.LiveKeyStore
import kotlinx.coroutines.*

@Composable
internal fun Portrait(sound:Boolean, next: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val preview = remember { PreviewView(ctx).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    var face by remember { mutableStateOf<Face?>(null) }
    var error by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var iris by remember { mutableStateOf(1f) }
    var scan by remember { mutableStateOf(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        while (true) scan = withFrameNanos { (it % 2100000000L) / 2100000000f }
    }
    DisposableEffect(owner) {
        val detector = FaceDetection.getClient(FaceDetectorOptions.Builder().setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL).setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL).build())
        val controller = LifecycleCameraController(ctx)
        val executor = ContextCompat.getMainExecutor(ctx)
        var active = true
        runCatching {
            controller.cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA
            controller.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
            controller.setImageAnalysisAnalyzer(executor, MlKitAnalyzer(listOf(detector), ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED, executor) { result ->
                if (active) face = result.getValue(detector)?.singleOrNull()
            })
            preview.controller = controller
            controller.bindToLifecycle(owner)
            val init = controller.initializationFuture
            init.addListener({ if (active) runCatching { init.get() }.onFailure { error = "Ön kamera açılamadı." } }, executor)
        }.onFailure { error = "Ön kamera açılamadı." }
        onDispose { active = false; controller.clearImageAnalysisAnalyzer(); controller.unbind(); preview.controller = null; detector.close() }
    }
    val points = listOf(FaceLandmark.LEFT_EYE, FaceLandmark.RIGHT_EYE, FaceLandmark.MOUTH_BOTTOM, FaceLandmark.NOSE_BASE)
        .mapNotNull { face?.getLandmark(it)?.position }
    val ready = points.size == 4 && face?.boundingBox?.let { it.left > 0 && it.top > 0 && it.right < preview.width && it.bottom < preview.height && it.width() > preview.width*.32f } == true
    var sent by rememberSaveable { mutableStateOf(false) }
    var answer by rememberSaveable { mutableStateOf("") }
    var typed by rememberSaveable { mutableStateOf("") }
    val audio by rememberUpdatedState(sound)
    val teal=Color(0xFF00775F)
    val logs=remember { mutableStateListOf("camera / front","vision / local") }
    LaunchedEffect(Unit) {
        if(sent && answer.isBlank()) answer="İstek kesildi. Fotoğraf yeniden gönderilmedi."
        var cursor=0
        while(true) {
            delay(660); cursor++
            val n=face?.allContours?.sumOf { it.points.size } ?: 0
            logs.add(when {
                sent -> if(answer.isBlank()) "gemini / waiting" else "scan / end"
                n==0 -> "frame / searching"
                else -> "mesh / $n pts   ·   "+listOf("eyes","lips","oval","nose")[cursor%4]
            })
            if(logs.size>6) logs.removeAt(0)
        }
    }
    LaunchedEffect(answer) {
        for(i in typed.length until answer.length) {
            typed += answer[i]
            if(audio && i%3==0) launch { bootAudio(false) }
            delay(42)
        }
    }
    Text(if(error.isNotBlank()) error else if(sent) "İlk karşılaşma" else if(ready) "Seni görüyorum." else "Yüzünün tamamını kadraja al.",
        modifier=Modifier.dust(0),style=MaterialTheme.typography.titleLarge)
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        Box(Modifier.weight(1f).aspectRatio(1f).graphicsLayer { scaleY=iris; alpha=iris }.clip(RoundedCornerShape(22.dp))) {
            AndroidView(factory={preview},modifier=Modifier.fillMaxSize())
            Canvas(Modifier.matchParentSize()) {
                val aqua=Color(0xFF72FFDF)
                val sweep=scan
                val y=size.height*sweep
                face?.allContours?.forEach { contour ->
                    var previous:Offset?=null
                    contour.points.forEachIndexed { index, pt ->
                        val pos=Offset(pt.x,pt.y)
                        val lit=kotlin.math.abs(pt.y-y)<size.height*.12f || (index+(sweep*32).toInt())%11==0
                        previous?.let { drawLine(aqua.copy(alpha=.4f),it,pos,1.dp.toPx()) }
                        drawCircle(aqua.copy(alpha=if(lit) 1f else .55f),if(lit) 2.dp.toPx() else .85.dp.toPx(),pos)
                        previous=pos
                    }
                }
                points.forEachIndexed { i,pt ->
                    val pulse=1f+.13f*kotlin.math.sin(sweep*12.56f+i)
                    drawCircle(aqua,(if(i<2) 12.dp else 7.dp).toPx()*pulse,Offset(pt.x,pt.y),style=Stroke(1.dp.toPx()))
                }
                drawLine(aqua.copy(alpha=.17f),Offset(0f,y),Offset(size.width,y),14.dp.toPx())
                drawLine(aqua,Offset(0f,y),Offset(size.width,y),1.dp.toPx())
            }
        }
        Column(Modifier.weight(1f).dust(2)) {
            Text("GEMINI",color=teal,fontSize=12.sp,fontFamily=FontFamily.Monospace)
            Spacer(Modifier.height(8.dp))
            Text(if(sent) typed+"▍" else "Tek kareyle sana özel bir karşılama yazabilirim.",fontSize=16.sp,lineHeight=22.sp)
        }
    }
    Column(Modifier.fillMaxWidth().dust(2).background(Color(0xFFF2F7F8),RoundedCornerShape(16.dp)).padding(14.dp)) {
        Text("lumina@linux  ~/vision",fontFamily=FontFamily.Monospace,color=teal)
        logs.forEachIndexed { i,line -> Text("> "+line,fontFamily=FontFamily.Monospace,fontSize=12.sp,color=teal.copy(alpha=.45f+.09f*i)) }
    }
    if(!sent) {
        Text("Onaylarsan bir kare cihazında şifreli saklanır ve yazılı yanıt için Google Gemini’ye gönderilir. Mikrofon kapalı.",modifier=Modifier.dust(3),fontSize=13.sp)
        Button(modifier=Modifier.dust(4),enabled=ready && !saving, onClick={
            val image=preview.bitmap
            if(image==null) error="Görüntü hazır değil." else {
                saving=true
                scope.launch {
                    val vault=LiveKeyStore(ctx)
                    try {
                        val data=withContext(Dispatchers.IO) {
                            val stream=java.io.ByteArrayOutputStream()
                            check(image.compress(Bitmap.CompressFormat.JPEG,90,stream))
                            stream.toByteArray().also { vault.saveLocal("portrait",it) }
                        }
                        sent=true
                        answer=portraitLine(withContext(Dispatchers.IO){vault.load()},data)
                    } catch(e:Exception) {
                        currentCoroutineContext().ensureActive()
                        if(sent) answer="Gemini’ye ulaşamadım. Fotoğrafın cihazında kayıtlı."
                        else error="Fotoğraf kaydedilemedi."
                    } finally { saving=false }
                }
            }
        }) { Text("Kaydet ve Gemini’ye gönder") }
        TextButton(enabled=!saving,onClick=next) { Text("Fotoğrafsız devam et") }
    } else if(answer.isNotBlank() && typed==answer) {
        Button(enabled=!saving,onClick={
            saving=true
            scope.launch { repeat(24) { delay(16); iris*=.84f }; next() }
        }) { Text("Devam et") }
    }
}
