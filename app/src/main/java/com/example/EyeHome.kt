package com.example

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.example.live.GeminiLiveService
import com.example.live.LiveUiState
import kotlin.math.*

private val cyan = Color(0xFF43E5FF)
private val ice = Color(0xFFDAFAFF)
private val ocean = Color(0xFF087EBF)
private const val TAU = 6.2831855f

@Composable
private fun ReactorButton(modifier: Modifier, click: () -> Unit, body: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .92f else 1f, spring(.52f, 360f))
    Box(modifier.graphicsLayer { scaleX = scale; scaleY = scale }
        .shadow(12.dp, CircleShape, ambientColor = ocean.copy(alpha=.3f), spotColor = ocean.copy(alpha=.5f))
        .clip(CircleShape)
        .background(Brush.verticalGradient(listOf(Color(0xFF173852), Color(0xFF0B1B2B), Color(0xFF071321))))
        .border(1.dp, Brush.verticalGradient(listOf(cyan.copy(alpha=.7f), Color(0xFF244B66), cyan.copy(alpha=.25f))), CircleShape)
        .clickable(source, null, role = Role.Button, onClick = click), contentAlignment = Alignment.Center) { body() }
}

private class ReactorArt {
    private val path = Path()
    private var envelope = 0f
    private var previousTime = -1f
    private var angularTime = 0f
    private var packetTime = 0f
    fun draw(scope: DrawScope, seconds: Float, phase: String, active: Boolean, voice: Float) = with(scope) {
        envelope += (voice.coerceIn(0f,1f)-envelope)*.16f
        val thinking = phase in listOf("Düşünüyor", "Analiz", "Uyguluyor")
        val speaking = phase == "Konuşuyor" || envelope > .025f
        val strength = if (speaking) (.62f+envelope*.55f) else if (thinking) .58f else if(active) .42f else .22f
        val beat = .5f+.5f*sin(seconds*2.6f)
        val w = size.width; val h = size.height
        val center = Offset(w*.5f,h*.46f)
        val r = min(w*.30f,h*.22f)
        val px = (r/150f).coerceAtLeast(.6f)
        val delta = if(previousTime < 0f) 0f else if(seconds < previousTime) 120f-previousTime+seconds else seconds-previousTime
        previousTime=seconds
        angularTime = (angularTime+delta.coerceIn(0f,.1f)*(if(speaking) 2.2f+envelope else if(thinking) 1.4f else .65f))%60f
        packetTime = (packetTime+delta.coerceIn(0f,.1f)*(if(speaking) .7f else .23f))%1f
        val spin = angularTime * (TAU/12f)
        val orbit = angularTime * (TAU/20f)
        fun polar(a: Float, distance: Float) = center + Offset(cos(a)*distance,sin(a)*distance)
        drawRect(Brush.verticalGradient(listOf(Color(0xFF020407),Color(0xFF04111D),Color(0xFF010509))))
        drawCircle(Brush.radialGradient(listOf(ocean.copy(alpha=.14f+strength*.11f),Color.Transparent),center,r*2.1f),r*2.1f,center)

        // Orthogonal circuit traces, in the background. Moving light packets follow their path.
        for (i in 0 until 8) {
            val side = if(i%2==0) -1f else 1f
            val band = i/2
            val upper = band<2
            val y = if(upper) h*(.06f+band*.095f) else h*(.77f+(band-2)*.085f)
            val x = w*.5f+side*w*(.35f+band%2*.075f)
            val end = polar((if(upper) -1f else 1f)*(1.02f+side*.45f),r*1.49f)
            val elbow=Offset(x,y)
            val run=Offset(end.x,y)
            drawLine(cyan.copy(alpha=.12f),Offset(x,if(upper) 0f else h),elbow,px)
            drawLine(cyan.copy(alpha=.24f),elbow,run,px)
            drawLine(cyan.copy(alpha=.13f),run,end,px)
            drawCircle(cyan.copy(alpha=.5f),2.1f*px,elbow)
            val u=(packetTime+i*.17f)%1f
            val dot=elbow+(run-elbow)*u
            drawCircle(cyan.copy(alpha=.12f),7f*px,dot)
            drawCircle(ice,1.6f*px,dot)
        }
        // Crosshair and concentric telemetry rings.
        drawLine(cyan.copy(alpha=.13f),Offset(center.x,0f),Offset(center.x,h*.85f),px)
        drawLine(cyan.copy(alpha=.16f),Offset(0f,center.y),Offset(w,center.y),px)
        for(i in 1..9) {
            val radius=r*(.23f+i*.17f)
            drawCircle(cyan.copy(alpha=if(i%3==0) .27f else .10f),radius,center,style=Stroke(px))
            val direction=if(i%2==0) 1 else -1
            val degrees=spin*180f/PI.toFloat()*direction+i*43f
            val bounds=Size(radius*2,radius*2)
            val start=center-Offset(radius,radius)
            drawArc(cyan.copy(alpha=.12f),degrees,48f+i*4f,false,start,bounds,style=Stroke(4f*px,cap=StrokeCap.Round))
            drawArc(cyan.copy(alpha=.48f+strength*.45f),degrees,48f+i*4f,false,start,bounds,style=Stroke(1.45f*px,cap=StrokeCap.Round))
        }
        for(i in 0 until 64) {
            val a=i*TAU/64f
            val p=polar(a,r*1.58f)
            drawCircle(cyan.copy(alpha=if(i%8==0) .75f else .19f),if(i%8==0) 2.2f*px else .9f*px,p)
        }

        // Luminous sphere, with a projected 3-D mesh and rotating curved filaments.
        val sphere = r*(1f+envelope*.065f+beat*.012f)
        drawCircle(Brush.radialGradient(listOf(Color(0xFF061624),Color(0xFF021321),ocean.copy(alpha=.36f),cyan.copy(alpha=.12f),Color.Transparent),
            center,sphere*1.12f),sphere*1.12f,center)
        drawCircle(cyan.copy(alpha=.10f),sphere,center,style=Stroke(12f*px))
        drawCircle(cyan.copy(alpha=.26f),sphere,center,style=Stroke(5f*px))
        drawCircle(cyan.copy(alpha=.90f),sphere,center,style=Stroke(1.6f*px))
        for (j in 0 until 9) {
            val tilt = j*TAU/9f+orbit*.42f
            val depth = .2f+.72f*abs(sin(orbit+j*.73f))
            path.reset()
            for (i in 0..80) {
                val a=i*TAU/80f
                val wave=if(j%3==0) .09f*sin(a*3+spin+j) else .025f*sin(a*2+orbit+j)
                val x=cos(a)*sphere*(.97f+wave)
                val y=sin(a)*sphere*depth
                val p=center+Offset(cos(tilt)*x-sin(tilt)*y,sin(tilt)*x+cos(tilt)*y)
                if(i==0) path.moveTo(p.x,p.y) else path.lineTo(p.x,p.y)
            }
            drawPath(path,cyan.copy(alpha=.045f+strength*.04f),style=Stroke(8f*px))
            drawPath(path,cyan.copy(alpha=.13f+strength*.20f),style=Stroke(1.4f*px))
            val a=spin*(if(j%2==0) 1 else -1)+j*.7f
            val x=cos(a)*sphere*.97f; val y=sin(a)*sphere*depth
            val p=center+Offset(cos(tilt)*x-sin(tilt)*y,sin(tilt)*x+cos(tilt)*y)
            drawCircle(cyan.copy(alpha=.09f),9f*px,p); drawCircle(ice.copy(alpha=.85f),1.65f*px,p)
        }
        val core = r*(.14f+envelope*.10f+beat*.012f)
        drawCircle(Brush.radialGradient(listOf(ice,cyan,ocean.copy(alpha=.65f),Color.Transparent),center,core*3.2f),core*3.2f,center)
        drawCircle(Color.White.copy(alpha=.9f),core*.32f,center)
        for(i in 0..2) {
            val pulse=(seconds*.55f+i/3f)%1f
            drawCircle(cyan.copy(alpha=(1-pulse)*(.13f+strength*.19f)),core+radiusSafe(r*.82f*pulse),center,style=Stroke(px))
        }
    }
    private fun radiusSafe(value:Float) = value.coerceAtLeast(0f)
}

@Composable
internal fun EyeHome(state: LiveUiState, error: String, settings: () -> Unit, startStop: () -> Unit) {
    val art = remember { ReactorArt() }
    val motion = rememberInfiniteTransition()
    val clock = motion.animateFloat(0f,120f,infiniteRepeatable(tween(120000,easing=LinearEasing)))
    Box(Modifier.fillMaxSize().background(Color(0xFF020609))) {
        Canvas(Modifier.fillMaxSize()) {
            art.draw(this,clock.value,state.phase,state.active,GeminiLiveService.visualLevel())
        }
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal=22.dp,vertical=18.dp)) {
            ReactorButton(Modifier.align(Alignment.TopEnd).size(50.dp), settings) {
                Icon(Icons.Filled.Settings,"Ayarlar",tint=ice,modifier=Modifier.size(22.dp))
            }
            Column(Modifier.align(Alignment.TopStart).padding(top=7.dp)) {
                Text("ERNEYS",fontSize=18.sp,letterSpacing=4.sp,color=ice,fontWeight=FontWeight.SemiBold)
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).background(if(state.connected) cyan else Color(0xFF4D6C80),CircleShape))
                    Spacer(Modifier.width(7.dp))
                    Text(if(state.connected) "ÇEVRİM İÇİ" else "BEKLEMEDE",fontSize=10.sp,letterSpacing=2.sp,color=Color(0xFF7FBDD1))
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).padding(bottom=14.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                val message = when {
                    !state.active && error.isNotBlank() -> error
                    state.active && state.approval.isNotBlank() -> "Onay için ayarları aç"
                    state.active && !state.mic -> "Mikrofon kapalı"
                    state.active && state.connected -> if(state.phase=="Dinliyor") "İstediğini söyle" else state.phase
                    state.active -> "Bağlanıyor…"
                    state.status !in setOf("Hazır","Oturum durduruldu") -> state.status
                    else -> ""
                }
                if(message.isNotBlank()) Text(message,Modifier.padding(bottom=14.dp),color=ice,textAlign=TextAlign.Center,fontSize=17.sp)
                if(state.remaining>0) Text("%02d:%02d".format(state.remaining/60,state.remaining%60),color=cyan,fontSize=17.sp,modifier=Modifier.padding(bottom=8.dp))
                ReactorButton(Modifier.width(218.dp).height(60.dp),startStop) {
                    Text(if(state.active) "Durdur" else "Başla",color=ice,fontWeight=FontWeight.SemiBold,fontSize=18.sp,letterSpacing=1.sp)
                }
            }
        }
    }
}
