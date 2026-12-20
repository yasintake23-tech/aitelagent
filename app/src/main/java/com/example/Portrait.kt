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
internal fun Portrait(next: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val preview = remember { PreviewView(ctx).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    var face by remember { mutableStateOf<Face?>(null) }
    var error by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var iris by remember { mutableStateOf(1f) }
    var scan by remember { mutableStateOf(0f) }
    var lastFrame by remember { mutableStateOf(0L) }
    var elapsed by remember { mutableStateOf(0L) }
    var complete by rememberSaveable { mutableStateOf(false) }
    val currentNext by rememberUpdatedState(next)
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
                if (active) { face = result.getValue(detector)?.singleOrNull(); lastFrame = android.os.SystemClock.elapsedRealtime() }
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
    val valid by rememberUpdatedState(ready)
    val teal=Color(0xFF00775F)
    val logs=remember { mutableStateListOf("camera / front","vision / local") }
    LaunchedEffect(Unit) {
        var cursor=0
        while(true) {
            delay(660)
            val n=face?.allContours?.sumOf { it.points.size } ?: 0
            logs.add(when {
                complete -> "profile / sealed"
                !valid -> "frame / searching"
                else -> "mesh / $n pts   ·   "+listOf("eyes","lips","oval","nose")[cursor++%4]
            })
            if(logs.size>6) logs.removeAt(0)
        }
    }
    LaunchedEffect(owner) {
        var rejected=0
        var previous=android.os.SystemClock.elapsedRealtime()
        while(!complete && error.isBlank()) {
            delay(40)
            val now=android.os.SystemClock.elapsedRealtime()
            val delta=now-previous
            previous=now
            if(!owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) ||
                !valid || now-lastFrame>500L || delta>500L) continue
            elapsed=(elapsed+delta).coerceAtMost(10000L)
            if(elapsed<10000L) continue
            val image=preview.bitmap ?: continue
            saving=true
            try {
                val bytes=withContext(Dispatchers.IO) {
                    faceOnly(image)?.takeIf { com.example.live.PortraitReference.read(it)!=null }
                }
                if(bytes==null) {
                    if(++rejected>=3) error="Yüz net algılanamadı. Mevcut kayıt değiştirilmedi."
                    elapsed=9000L
                    continue
                }
                if(!owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) continue
                withContext(Dispatchers.IO) { LiveKeyStore(ctx).saveLocal("portrait",bytes) }
                complete=true
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { error="Tarama kaydedilemedi." }
            finally { saving=false }
        }
        if(error.isNotBlank()) delay(1600) else delay(450)
        repeat(20) { delay(16); iris*=.82f }
        currentNext()
    }
    Text(when { error.isNotBlank() -> error; complete -> "Tamamlandı."; saving -> "İşleniyor…"; ready -> "Seni görüyorum."; else -> "Yüzünü kadraja al." },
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
            val percent=if(complete) 100 else (elapsed/100).toInt().coerceAtMost(99)
            Text("%$percent",color=teal,fontSize=36.sp,fontFamily=FontFamily.Monospace)
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFFE0EFEB))) {
                Box(Modifier.fillMaxWidth(if(complete) 1f else (elapsed/10000f).coerceAtMost(.99f)).fillMaxHeight().background(teal))
            }
            Spacer(Modifier.height(10.dp))
            Text(if(complete) "Tamamlandı" else if(ready) "Taranıyor" else "Bekleniyor",color=teal,fontSize=14.sp)
        }
    }
    Column(Modifier.fillMaxWidth().dust(2).background(Color(0xFFF2F7F8),RoundedCornerShape(16.dp)).padding(14.dp)) {
        Text("erneys@linux  ~/vision",fontFamily=FontFamily.Monospace,color=teal)
        logs.forEachIndexed { i,line -> Text("> "+line,fontFamily=FontFamily.Monospace,fontSize=12.sp,color=teal.copy(alpha=.45f+.09f*i)) }
    }
    if(!saving && !complete && error.isBlank()) TextButton(onClick={ currentNext() }) { Text("Atla") }
}

// Re-detect on the exact bitmap being saved. Preview landmarks may belong to an earlier frame.
private fun faceOnly(image:Bitmap):ByteArray? {
    val detector=FaceDetection.getClient(FaceDetectorOptions.Builder()
        .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE).build())
    try {
        val frame=com.google.mlkit.vision.common.InputImage.fromBitmap(image,0)
        val face=com.google.android.gms.tasks.Tasks.await(detector.process(frame),5,java.util.concurrent.TimeUnit.SECONDS)
            .singleOrNull() ?: return null
        val points=face.getContour(FaceContour.FACE)?.points ?: return null
        if(points.size<10 || points.any { it.x<0 || it.y<0 || it.x>=image.width || it.y>=image.height }) return null
        val left=points.minOf { it.x }.toInt()
        val top=points.minOf { it.y }.toInt()
        val width=kotlin.math.ceil(points.maxOf { it.x }).toInt()-left
        val height=kotlin.math.ceil(points.maxOf { it.y }).toInt()-top
        if(width<image.width*.28f || height<1) return null
        val mask=android.graphics.Path()
        points.forEachIndexed { i,pt -> if(i==0) mask.moveTo(pt.x-left,pt.y-top) else mask.lineTo(pt.x-left,pt.y-top) }
        mask.close()
        val crop=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
        val canvas=android.graphics.Canvas(crop)
        canvas.clipPath(mask)
        canvas.drawBitmap(image,-left.toFloat(),-top.toFloat(),null)
        return java.io.ByteArrayOutputStream().use { stream ->
            check(crop.compress(Bitmap.CompressFormat.PNG,100,stream))
            stream.toByteArray()
        }
    } finally { detector.close() }
}
