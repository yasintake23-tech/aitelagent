package com.example

import android.graphics.Bitmap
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
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        while (true) scan = withFrameNanos { (it % 2100000000L) / 2100000000f }
    }
    DisposableEffect(owner) {
        val detector = FaceDetection.getClient(FaceDetectorOptions.Builder().setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL).build())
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
    Text(if (error.isNotBlank()) error else if (ready) "Seni görüyorum." else "Yüzünün tamamını kadraja al.", style = MaterialTheme.typography.titleLarge)
    Box(Modifier.widthIn(max = 310.dp).fillMaxWidth().aspectRatio(.84f).graphicsLayer { scaleY = iris; alpha = iris }.clip(RoundedCornerShape(48.dp))) {
        AndroidView(factory = { preview }, modifier = Modifier.fillMaxSize())
        Canvas(Modifier.matchParentSize()) {
            val green = Color(0xFF87FFD8)
            points.forEachIndexed { i, pt -> drawCircle(green, (if (i < 2) 19.dp else 10.dp).toPx(), Offset(pt.x,pt.y), style = Stroke(1.5.dp.toPx())) }
            val y = size.height*scan
            drawLine(green.copy(alpha=.15f), Offset(0f,y), Offset(size.width,y), 16.dp.toPx())
            drawLine(green, Offset(0f,y), Offset(size.width,y), 1.dp.toPx())
        }
    }
    Text("Tek fotoğraf cihazında şifreli saklanır. Gemini’ye gönderilmez.")
    Button(enabled = ready && !saving, onClick = {
        val image = preview.bitmap
        if (image == null) error = "Görüntü hazır değil." else {
            saving = true
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val data = java.io.ByteArrayOutputStream()
                        check(image.compress(Bitmap.CompressFormat.JPEG,90,data))
                        LiveKeyStore(ctx).saveLocal("portrait",data.toByteArray())
                    }.isSuccess
                }
                if (ok) { repeat(24) { delay(16); iris *= .84f }; next() }
                else { saving = false; error = "Fotoğraf kaydedilemedi." }
            }
        }
    }) { Text("Fotoğraf çek ve sakla") }
    TextButton(enabled = !saving, onClick = next) { Text("Fotoğrafsız devam et") }
}
