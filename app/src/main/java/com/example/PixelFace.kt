package com.example

import android.graphics.*
import kotlin.math.*

internal fun pixelFace(c: Canvas, width: Float, mood: Int, t: Float, phase: String) {
    val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    c.save()
    c.scale(width/32f,width/32f)
    c.translate(16f,16f+sin(t)*.8f)
    val bounce = sin(t*2)*.035f
    c.scale(1+bounce,1-bounce)
    fun rect(x:Int,y:Int,w:Int,h:Int,color:Int=colors[mood].toInt()) {
        paint.color=color
        c.drawRoundRect(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat(),.45f,.45f,paint)
    }
    rect(-10,-10,20,20);rect(-12,-7,24,14);rect(-7,-12,14,24)
    val black=0xFF121723.toInt()
    val blink=cos(t) < -0.98f
    for (x in listOf(-6,3)) {
        rect(x,-4,3,if(blink || mood==4 && x>0) 1 else 4,black)
        if(mood==2) rect(x,-6,4,1,black)
        if(mood==3) { rect(x-2,-5,7,6,black);rect(x-1,-4,5,4,0xFF41777B.toInt());rect(-1,-3,2,1,black) }
        if(mood==5) { rect(x-3,-5,9,5,black);rect(x,-4,2,1,Color.WHITE);rect(-1,-4,2,1,black) }
    }
    if(mood==1) {rect(-7,0,2,3,0xFF3782FB.toInt()); rect(-3,3,6,1,black);rect(-4,4,1,1,black);rect(3,4,1,1,black)}
    else if(phase=="Konuşuyor") rect(-3,3,6,2+(abs(sin(t*4))*3).toInt(),black)
    else if(mood==2 || mood==3) rect(-3,4,6,1,black)
    else {rect(-4,3,8,2,black);rect(-3,5,6,1,black);if(mood==4) rect(-2,5,4,2,0xFFEF517E.toInt())}
    if(mood==0) {rect(-9,1,3,2,0xFFFF966D.toInt());rect(6,1,3,2,0xFFFF966D.toInt())}
    if(mood==5) rect(3,2,2,2,black)
    for (x in listOf(-15,10)) rect(x,5+(sin(t*2+x)*2).toInt(),5,5,0xEEFFFFFF.toInt())
    c.restore()
}
