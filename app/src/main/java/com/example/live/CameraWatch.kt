package com.example.live

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.*
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.*
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.*

internal class CameraWatch(
    private val context:Context, private val front:Boolean, private val guarded:Boolean,
    private val result:(Bitmap,Match,Float?)->Unit, private val failed:(String)->Unit
):LifecycleOwner {
    private val registry=LifecycleRegistry(this)
    override val lifecycle:Lifecycle get()=registry
    private val main=ContextCompat.getMainExecutor(context)
    private val worker=Executors.newSingleThreadExecutor()
    private var provider:ProcessCameraProvider?=null
    private val analysis=ImageAnalysis.Builder().setTargetResolution(android.util.Size(640,480))
        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
    private val detectorHandle=lazy { FaceDetection.getClient(FaceDetectorOptions.Builder()
        .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL).build()) }
    private val detector by detectorHandle
    private val classifier by lazy { ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(.18f).build()) }
    @Volatile var birds=false
    @Volatile private var closed=false
    private var consecutiveErrors=0
    private var last=0L
    private var lastBird=0L
    private var reference:FloatArray?=null
    enum class Match { YES, UNKNOWN, OTHER }
    fun start() {
        registry.currentState=Lifecycle.State.RESUMED
        if(guarded) {
            worker.execute {
                val ref=runCatching { PortraitReference.read(LiveKeyStore(context).local("portrait")) }.getOrNull()
                main.execute {
                    if(!closed) {
                        if(ref==null) failed("Kayıtlı yüz okunamadı. Ayarlar → Güvenlik ve izinler → Yüzü yeniden tara.")
                        else {
                            reference=ref
                            runCatching { bindCamera() }.onFailure { failed("Ön kamera başlatılamadı.") }
                        }
                    }
                }
            }
        } else bindCamera()
    }
    private fun bindCamera() {
        val future=ProcessCameraProvider.getInstance(context)
        future.addListener({
            if(!closed) runCatching {
                val p=future.get()
                provider=p
                analysis.setAnalyzer(worker) { image ->
                    try {
                        val now=SystemClock.elapsedRealtime()
                        if(!closed && now-last>=150) {
                            last=now
                            val raw=image.toBitmap()
                            val matrix=Matrix().apply { postRotate(image.imageInfo.rotationDegrees.toFloat()) }
                            val frame=Bitmap.createBitmap(raw,0,0,raw.width,raw.height,matrix,true)
                            val verify=if(guarded) compare(frame) else Match.YES
                            val confidence=if(birds && verify==Match.YES && now-lastBird>=950) {
                                lastBird=now
                                val labels=Tasks.await(classifier.process(InputImage.fromBitmap(frame,0)),3,TimeUnit.SECONDS)
                                labels.firstOrNull { it.index==20 }?.confidence ?: 0f
                            } else null
                            consecutiveErrors=0
                            main.execute {
                                if(!closed) runCatching { result(frame,verify,confidence) }
                                    .onFailure { failed("Önizleme hatası (" + it.javaClass.simpleName + ")") }
                            }
                        }
                    } catch(e:Exception) {
                        if(++consecutiveErrors>=5) main.execute {
                            if(!closed) failed("Kamera analizi başarısız ("+e.javaClass.simpleName+")")
                        }
                    } finally { image.close() }
                }
                p.bindToLifecycle(this,if(front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA,analysis)
            }.onFailure { failed("Kamera bağlanamadı ("+it.javaClass.simpleName+")") }
        },main)
    }
    private fun faces(bitmap:Bitmap)=Tasks.await(detector.process(InputImage.fromBitmap(bitmap,0)),4,TimeUnit.SECONDS)

    // Experimental similarity filter only. Never used to unlock Android or authorize a payment.
    private fun compare(frame:Bitmap):Match {
        val ref=reference ?: return Match.UNKNOWN
        val list=faces(frame)
        if(list.size>1) return Match.OTHER
        val face=list.singleOrNull() ?: return Match.UNKNOWN
        if(abs(face.headEulerAngleY)>22 || abs(face.headEulerAngleX)>22) return Match.UNKNOWN
        val current=PortraitReference.patch(frame,face) ?: return Match.UNKNOWN
        var direct=0f
        var mirror=0f
        for(i in current.indices) {
            direct+=current[i]*ref[i]
            mirror+=current[i]*ref[i/32*32+31-i%32]
        }
        val score=max(direct,mirror)
        return when {
            score>.77f -> Match.YES
            score<.48f -> Match.OTHER
            else -> Match.UNKNOWN
        }
    }
    fun close() {
        if(closed) return
        closed=true
        runCatching { analysis.clearAnalyzer() }
        runCatching { provider?.unbind(analysis) }
        runCatching { registry.currentState=Lifecycle.State.DESTROYED }
        worker.execute { if(detectorHandle.isInitialized()) runCatching { detector.close() }; if(lastBird>0) runCatching { classifier.close() } }
        worker.shutdown()
    }
}
