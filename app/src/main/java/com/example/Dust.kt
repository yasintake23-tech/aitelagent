package com.example

import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import kotlin.math.*

internal fun Modifier.dust(order:Int):Modifier = composed {
    var p by remember { mutableStateOf(0f) }
    LaunchedEffect(order) {
        kotlinx.coroutines.delay(order*85L)
        val start=withFrameNanos { it }
        while(p<1f) p=withFrameNanos { ((it-start)/850000000f).coerceIn(0f,1f) }
    }
    graphicsLayer {
        val q=(1f-p).pow(3)
        translationX=(if(order%2==0) -1 else 1)*size.width*.32f*q
        translationY=90f*q
        scaleX=1f-.16f*q+.035f*sin(p*8)*(1-p)
        scaleY=scaleX
    }.drawWithContent {
        val a=p
        if(a<1f) {
            repeat(95) { i ->
                val x=size.width*((i*37)%97)/97f
                val y=size.height*((i*19)%71)/71f
                val r=(1-a)*size.width*.4f
                drawCircle(Color(0xFF398BBA).copy(alpha=sin(a*3.14159f)*.55f),1f+(i%5),
                    Offset(x+cos(i*2.4f)*r,y+sin(i*2.4f)*r))
            }
        }
        if(a>.18f) {
            if(a>=1f) drawContent() else {
                val layer=Paint().apply { alpha=((a-.18f)/.82f).coerceIn(0f,1f) }
                drawContext.canvas.saveLayer(androidx.compose.ui.geometry.Rect(Offset.Zero,size),layer)
                drawContent()
                drawContext.canvas.restore()
            }
        }
    }
}
