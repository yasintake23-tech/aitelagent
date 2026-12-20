package com.example.live

import android.graphics.*
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.*
import java.util.concurrent.TimeUnit
import kotlin.math.*

internal object PortraitReference {
    // Old PNGs were cropped at the face contour with transparent corners.
    // Restore detection margins without recovering or storing any background.
    fun read(bytes:ByteArray?):FloatArray? {
        if(bytes==null || bytes.isEmpty()) return null
        val image=BitmapFactory.decodeByteArray(bytes,0,bytes.size) ?: return null
        val detector=FaceDetection.getClient(FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL).build())
        try {
            return findSingle(listOf(0.32f,0.12f,0f), { padding ->
                val candidate=if(padding==0f) image else padded(image,padding)
                val faces=Tasks.await(detector.process(InputImage.fromBitmap(candidate,0)),4,TimeUnit.SECONDS)
                faces.map { candidate to it }
            }, { (bitmap,face) -> patch(bitmap,face) })
        } finally { detector.close() }
    }

    internal fun <T> findSingle(attempts:List<Float>, detect:(Float)->List<T>, extract:(T)->FloatArray?):FloatArray? {
        for (attempt in attempts) {
            val faces=detect(attempt)
            if(faces.size>1) return null
            val only=faces.singleOrNull() ?: continue
            extract(only)?.let { return it }
        }
        return null
    }

    private fun padded(image:Bitmap,padding:Float):Bitmap {
        val scale=360f/max(image.width,image.height)
        val w=scale*image.width
        val h=scale*image.height
        val margin=360f*padding
        val out=Bitmap.createBitmap(ceil(w+2*margin).toInt(),ceil(h+2*margin).toInt(),Bitmap.Config.ARGB_8888)
        val canvas=Canvas(out)
        canvas.drawColor(Color.rgb(155,155,155))
        canvas.drawBitmap(image,null,RectF(margin,margin,margin+w,margin+h),Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }
    fun patch(b:Bitmap,face:Face):FloatArray? {
        val l=face.getLandmark(FaceLandmark.LEFT_EYE)?.position ?: return null
        val r=face.getLandmark(FaceLandmark.RIGHT_EYE)?.position ?: return null
        val dx=r.x-l.x
        val dy=r.y-l.y
        if(hypot(dx,dy)<36f) return null
        val samples=FloatArray(32*36)
        for(i in samples.indices) {
            val u=(i%32-15.5f)/20
            val v=(i/32-9f)/20
            val x=((l.x+r.x)/2+u*dx-v*dy).roundToInt()
            val y=((l.y+r.y)/2+u*dy+v*dx).roundToInt()
            if(x !in 0 until b.width || y !in 0 until b.height) return null
            val rgb=b.getPixel(x,y)
            samples[i]=(Color.red(rgb)+2*Color.green(rgb)+Color.blue(rgb))/4f
        }
        val mean=samples.average().toFloat()
        var sum=0f
        for(i in samples.indices) { samples[i]-=mean; sum+=samples[i]*samples[i] }
        val norm=sqrt(sum)
        if(norm<250f) return null
        for(i in samples.indices) samples[i]/=norm
        return samples
    }
}
