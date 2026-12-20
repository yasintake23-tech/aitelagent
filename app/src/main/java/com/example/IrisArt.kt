package com.example

import android.graphics.*
import kotlin.math.*
import kotlin.random.Random

/** The iris texture is generated once. Eye movement, lids and reflections are independent. */
internal class IrisArt {
    private val brush=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val lid=Path()
    private val bounds=RectF(-60f,-60f,60f,60f)
    private val clamp=Shader.TileMode.CLAMP
    private val halo=RadialGradient(0f,0f,168f,0x8859C7FA.toInt(),0x0059C7FA,clamp)
    private val white=RadialGradient(0f,25f,152f,intArrayOf(Color.WHITE,0xFFF3FAFF.toInt(),
        0xFFB2CCE8.toInt(),0xFF586E96.toInt()),floatArrayOf(0f,.48f,.83f,1f),clamp)
    private val rim=LinearGradient(0f,-64f,0f,65f,0xFF142043.toInt(),0xFFA3C6E1.toInt(),clamp)
    private val shade=LinearGradient(0f,-68f,0f,-12f,0xA7132042.toInt(),0x00132042,clamp)
    private val iris=Bitmap.createBitmap(480,480,Bitmap.Config.ARGB_8888).also { image ->
        val c=Canvas(image)
        c.translate(240f,240f)
        brush.shader=RadialGradient(0f,0f,240f,intArrayOf(0xFF06182F.toInt(),0xFF104766.toInt(),
            0xFF68F0D8.toInt(),0xFF2281C5.toInt(),0xFF163E77.toInt(),0xFF061738.toInt()),
            floatArrayOf(0f,.39f,.51f,.72f,.92f,1f),clamp)
        c.drawCircle(0f,0f,240f,brush)
        brush.shader=null
        val rng=Random(39)
        repeat(900) {
            c.rotate(137.51f)
            brush.strokeWidth=.6f+rng.nextFloat()*2.7f
            brush.color=if(rng.nextBoolean()) 0x4DBBF9FF else 0x5505204A
            c.drawLine(0f,89+rng.nextFloat()*62, rng.nextFloat()*19-9,169+rng.nextFloat()*59,brush)
        }
    }
    private fun fill(shader:Shader) {
        brush.style=Paint.Style.FILL
        brush.color=Color.WHITE
        brush.shader=shader
    }
    private fun solid(color:Int) {
        brush.shader=null
        brush.color=color
        brush.style=Paint.Style.FILL
    }
    fun draw(c:Canvas,w:Float,h:Float,t:Float,alert:Float,phase:String,dx:Float,dy:Float) {
        val s=min(w/342f,h/218f)
        val a=t*PI.toFloat()/12
        val think=phase=="Düşünüyor"
        val speak=phase=="Konuşuyor"
        val scan=phase=="Uyguluyor"
        val breathe=sin(a*6)
        val x=when {
            think -> 19f+6*sin(a*11)
            scan -> 30*sin(a*12)
            else -> (1-.86f*alert)*22*tanh(3*sin(a*4))*cos(a*3)
        }+dx*38
        val y=if(think) -13f+dy*10 else 6*cos(a*5)+dy*14
        fun blink(at:Float):Float {
            val u=(t-at)/.09f
            return exp(-u*u)
        }
        val closed=blink(2.8f)+blink(7.4f)+blink(7.73f)+blink(13.5f)+blink(18.1f)+blink(22.4f)
        val open=(1-closed).coerceIn(.008f,1f)*(1+.025f*breathe+.07f*alert)
        c.save()
        c.translate(w/2,h/2+3*breathe)
        c.scale(s,s)
        c.save()
        c.scale(1f,.64f)
        fill(halo)
        brush.alpha=(95+95*alert+18*breathe).toInt()
        c.drawCircle(0f,0f,168f,brush)
        c.restore()
        lid.rewind()
        lid.moveTo(-138f,3f)
        lid.cubicTo(-62f,18-108*open,56f,18-108*open,138f,3f)
        lid.cubicTo(56f,18+60*open,-62f,18+60*open,-138f,3f)
        lid.close()
        fill(white)
        c.drawPath(lid,brush)
        c.save()
        c.clipPath(lid)
        c.save()
        c.translate(x,y)
        solid(Color.WHITE)
        c.rotate(4*breathe+if(scan) 12*sin(a*16) else 0f)
        c.drawBitmap(iris,null,bounds,brush)
        val radius=25+2*breathe+4*alert+if(speak) 3*sin(a*48) else 0f
        solid(0xFF061327.toInt())
        c.drawCircle(0f,0f,radius,brush)
        solid(0xFF030916.toInt())
        c.drawCircle(0f,0f,radius*.79f,brush)
        c.restore()
        fill(shade)
        c.drawPath(lid,brush)
        solid(0xDCFFFFFF.toInt())
        c.drawCircle(x*.7f-19f,y*.6f-22f,9f,brush)
        c.drawCircle(x*.7f-5f,y*.6f-28f,3.6f,brush)
        solid(0x77FFFFFF)
        brush.style=Paint.Style.STROKE
        brush.strokeWidth=2f
        brush.strokeCap=Paint.Cap.ROUND
        c.drawArc(x-50,y-50,x+50,y+50,34f,48f,false,brush)
        c.restore()
        fill(rim)
        brush.style=Paint.Style.STROKE
        brush.strokeWidth=3.5f
        brush.strokeJoin=Paint.Join.ROUND
        c.drawPath(lid,brush)
        c.restore()
    }
}
