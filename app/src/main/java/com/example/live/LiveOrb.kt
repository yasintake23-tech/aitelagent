package com.example.live

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import com.example.colors
import com.example.profile
import kotlin.math.*

internal enum class Reaction {
    LISTEN, THINK, WORK, STRAIN, CONFUSED, ANGRY, TALK, WIN, WAIT, OFFLINE, QUIET
}

internal fun reaction(s:LiveUiState):Reaction = when {
    !s.connected -> Reaction.OFFLINE
    s.approval.isNotEmpty() -> Reaction.WAIT
    s.userFocus && s.phase=="Dinliyor" -> Reaction.LISTEN
    s.phase=="Adımla seslen" || s.phase=="Mikrofon hazırlanıyor" -> Reaction.QUIET
    s.phase=="Konuşuyor" -> Reaction.TALK
    s.status=="Görev tamamlandı" && s.phase=="Dinliyor" -> Reaction.WIN
    s.failedAttempts>=3 -> Reaction.ANGRY
    s.failedAttempts>=2 || s.status.contains("başarısız") -> Reaction.CONFUSED
    s.waitReason.isNotBlank() -> Reaction.WAIT
    s.failedAttempts==1 && s.phase in listOf("Düşünüyor","Uyguluyor") -> Reaction.STRAIN
    s.phase=="Düşünüyor" -> Reaction.THINK
    s.phase=="Uyguluyor" -> Reaction.WORK
    !s.mic -> Reaction.QUIET
    else -> Reaction.LISTEN
}

internal class LiveOrb(context: Context) : View(context) {
    private val mood = context.profile().getInt("tone",0).coerceIn(0,5)
    private val ink=0xFF171C30.toInt()
    private val white=Color.WHITE
    private val blue=0xFF357EFF.toInt()
    private val red=0xFFFF424E.toInt()
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val speed=floatArrayOf(1.15f,.72f,.86f,1f,1.32f,.94f)[mood]
    private val amplitude=floatArrayOf(1.2f,.65f,.45f,.8f,1.5f,.95f)[mood]
    private var mode=Reaction.LISTEN
    private var since=SystemClock.uptimeMillis()
    private var workingSince=0L
    private var muted=false
    fun react(state:LiveUiState) {
        val next=reaction(state)
        muted=!state.mic
        val now=SystemClock.uptimeMillis()
        if(next!=Reaction.WORK && next!=Reaction.THINK) workingSince=0L
        else if(workingSince==0L) workingSince=now
        if(next!=mode) { mode=next; since=now; invalidate() }
    }
    override fun onDraw(canvas:Canvas) {
        val now=SystemClock.uptimeMillis()
        val elapsed=(now-since)/1000f
        val current=when {
            workingSince!=0L && now-workingSince>6500L -> Reaction.STRAIN
            mode==Reaction.WIN && elapsed>5f -> if(muted) Reaction.QUIET else Reaction.LISTEN
            else -> mode
        }
        val t=(now%600000L)/1000f*speed
        val frame=(elapsed*speed/(if(current==Reaction.WIN) .84f else 2.3f)).toInt()%4
        drawFace(canvas,current,frame,t)
        postInvalidateDelayed(if (current == Reaction.WORK || current == Reaction.TALK) 42L else 66L)
    }
    private fun drawFace(c:Canvas,r:Reaction,k:Int,t:Float) {
        val wave=sin(t*5f)
        val bob=sin(t*3f)*amplitude
        val spin=cos(t*5f)
        val cycle=(t*1.4f)%1f
        c.save()
        c.scale(width/40f,height/40f)
        c.translate(20f,20f+bob)
        fun box(x:Float,y:Float,w:Float,h:Float,color:Int=ink) {
            paint.color=color
            c.drawRoundRect(x,y,x+w,y+h,.6f,.6f,paint)
        }
        fun dot(x:Float,y:Float,radius:Float,color:Int=ink) {
            paint.color=color
            c.drawCircle(x,y,radius,paint)
        }
        fun star(x:Float,y:Float,size:Float,color:Int=white) {
            box(x-size,y-.7f,size*2,1.4f,color)
            box(x-.7f,y-size,1.4f,size*2,color)
        }
        fun slash(x:Float,y:Float,angle:Float,len:Float,color:Int=ink) {
            c.save(); c.rotate(angle,x,y); box(x-len/2,y-.75f,len,1.5f,color); c.restore()
        }
        var gaze=0f
        var up=0f
        var aperture=4f
        var mouth=1.6f
        var smile=mood==0 || mood>=4
        var tilt=bob*2f
        var hands=6f
        var wink=false
        var frown=false
        var eyesClosed=false
        var cheeks=false
        var sweat=false
        var spiral=false
        var sparkle=false
        var brows=false
        var dots=false
        var bars=false
        var surprise=false
        var blush=false
        when(r) {
            Reaction.LISTEN -> when(k) {
                0 -> { aperture=5f+wave; tilt=4f*bob }
                1 -> { tilt=9f+wave*3; hands=1f; gaze=1f }
                2 -> { gaze=wave*2; up=-.8f; brows=true }
                else -> { c.translate(0f,abs(wave)*2); wink=mood==4; smile=true }
            }
            Reaction.THINK -> when(k) {
                0 -> { gaze=2f; up=-2f; dots=true }
                1 -> { gaze=-2f; tilt=-9f; hands=3f; brows=true }
                2 -> { eyesClosed=true; dots=true; mouth=1f }
                else -> { up=-1f; sparkle=true; surprise=true }
            }
            Reaction.WORK -> when(k) {
                0 -> { gaze=2*wave; aperture=2f; hands=wave*4+4 }
                1 -> { up=2f*wave; hands=1f; tilt=spin*6 }
                2 -> { brows=true; aperture=3f; gaze=spin; bars=true }
                else -> { hands=-3f+3*wave; smile=true; wink=true }
            }
            Reaction.STRAIN -> {
                sweat=true
                when(k) {
                    0 -> { aperture=2f; frown=true }
                    1 -> { eyesClosed=true; hands=-2f; c.translate(wave,0f) }
                    2 -> { surprise=true; mouth=4+wave; tilt=-7f }
                    else -> { brows=true; hands=wave*5; up=1f; cheeks=true }
                }
            }
            Reaction.CONFUSED -> when(k) {
                0 -> { spiral=true; tilt=8*wave }
                1 -> { wink=true; up=-2f; surprise=true; dots=true }
                2 -> { gaze=spin*2; hands=-4f; frown=true; tilt=12*spin }
                else -> { spiral=true; sweat=true; hands=1f; c.rotate(12*wave) }
            }
            Reaction.ANGRY -> {
                brows=true; frown=true; blush=true
                when(k) {
                    0 -> c.translate(sin(28*t)*.8f,0f)
                    1 -> { cheeks=true; hands=-4f; aperture=2f }
                    2 -> { eyesClosed=true; c.scale(1+.05f*wave,1-.05f*wave) }
                    else -> { tilt=10*wave; mouth=3f; hands=-5f+wave*2 }
                }
            }
            Reaction.TALK -> {
                mouth=2+abs(sin(t*13))*4
                when(k) {
                    0 -> bars=true
                    1 -> { tilt=7*wave; hands=wave*4 }
                    2 -> { smile=true; wink=true; cheeks=true }
                    else -> { brows=true; up=wave; surprise=true }
                }
            }
            Reaction.WIN -> when(k) {
                0 -> { sparkle=true; hands=-7f; smile=true; c.translate(0f,-abs(wave)*3) }
                1 -> { wink=true; cheeks=true; smile=true; tilt=10f }
                2 -> { eyesClosed=true; smile=true; hands=wave*6; mouth=4f }
                else -> { sparkle=true; smile=true; tilt=wave*12; hands=-3f }
            }
            Reaction.WAIT -> when(k) {
                0 -> { tilt=-10f; brows=true; surprise=true }
                1 -> { gaze=2*spin; dots=true; hands=2f }
                2 -> { aperture=2f; tilt=6*spin; hands=7f+wave*2 }
                else -> { up=-2f; hands=-3f; mouth=1f; sweat=true }
            }
            Reaction.OFFLINE -> when(k) {
                0 -> { eyesClosed=true; dots=true }
                1 -> { gaze=2*spin; frown=true; bars=true }
                2 -> { aperture=1.5f; tilt=9*wave; sweat=true }
                else -> { surprise=true; up=wave*2; dots=true }
            }
            Reaction.QUIET -> when(k) {
                0 -> { eyesClosed=true; mouth=1f; tilt=5f }
                1 -> { aperture=2+wave; hands=8f; up=1f }
                2 -> { eyesClosed=true; surprise=true; mouth=3+wave; dots=true }
                else -> { gaze=-1f; wink=true; hands=2f; tilt=-7f }
            }
        }
        // Each personality has its own body motion and hand choreography.
        when(mood) {
            0 -> { c.translate(0f,-abs(wave)*1.25f); hands-=abs(wave)*2 }
            1 -> { tilt-=5f; hands+=1.25f; c.translate(0f,1f+spin*.45f) }
            2 -> { c.translate(0f,if(wave>.8f) .6f else 0f); aperture*=.83f }
            3 -> { gaze+=sin(t*3)*.45f; hands-=max(0f,spin)*2 }
            4 -> { c.scale(1+wave*.045f,1-wave*.045f); tilt+=spin*4 }
            5 -> { tilt+=5f; c.translate(spin*.9f,0f); hands-=wave }
        }
        c.rotate(tilt*amplitude)
        val base=colors[mood].toInt()
        box(-11f,-11f,22f,22f,base); box(-13f,-8f,26f,16f,base); box(-8f,-13f,16f,26f,base)
        box(-7f,-12f,12f,1f,0x55FFFFFF)
        if(blush) {
            box(-11f,-10f,22f,11f,0x55FF2222)
            star(10f,-11f,3+wave,red)
        }
        if(mood==3 || mood==5) box(-2f,-3f,4f,1.5f)
        for(i in 0..1) {
            val side=if(i==0) -1f else 1f
            val x=side*5.4f
            val y=-2f+up
            var pupil=ink
            when(mood) {
                0 -> dot(x*1.52f,2f,1.8f+.3f*wave,0xFFFF9371.toInt())
                1 -> slash(x,-6.5f,side*(18+wave*6),4f)
                2 -> slash(x,-6.8f,-side*(6+wave*4),6f)
                3 -> { box(x-4.5f,-6.6f,9f,8f); box(x-3.5f,-5.6f,7f,6f,0xFFA8FFED.toInt()) }
                4 -> star(x*1.55f,2.5f,1.5f+.4f*wave)
                5 -> { box(x-5f,-6f,10f,7.5f); pupil=white; slash(x+2*spin,-5f,-30f,2f,0x99FFFFFF.toInt()) }
            }
            if(brows) slash(x,-7.5f,-side*(23+wave*5),6f)
            if(cheeks) box(x*1.5f-2f,2f,4f,2f,red)
            when {
                spiral -> {
                    for(j in 0..14) {
                        val a=j*.65f+t*9
                        dot(x+cos(a)*j*.24f,-2f+sin(a)*j*.24f,.68f,pupil)
                    }
                }
                eyesClosed || (wink && i==1) || t%3.7f<.1f -> slash(x,-2f,side*5,5f,pupil)
                sparkle -> star(x,-2f,2.6f+wave*.6f,pupil)
                else -> box(x+gaze-1.45f,y-aperture/2,2.9f,aperture,pupil)
            }
            val handY=(hands+sin(t*6+side)*amplitude).coerceIn(-9f,9f)
            box(side*14-2.7f,handY,5.4f,5f,white)
            if(bars) for(j in 0..2) box(side*(12+j*2f)-.6f,-3f,1.2f,3+2*sin(t*10+j),white)
        }
        if(surprise) dot(0f,5f,1.6f+mouth*.26f)
        else {
            box(-3.3f,4f,6.6f,mouth)
            if(frown || smile) for(i in -1..1 step 2) box(i*3.7f-1f,if(frown) 5f else 3f,2f,2f)
            if(mood==4 && mouth>2f) box(-1.7f,3f+mouth,3.4f,1.6f,red)
        }
        if(dots) for(i in 0..2) dot(i*4f-4f,-15f,1.2f+.5f*sin(t*6-i),white)
        if(sweat) {
            val y=-10+cycle*14
            dot(11f,y,2.3f,blue); dot(11f,y-1.8f,1.3f,blue); dot(10.4f,y-.5f,.7f,white)
        }
        if(sparkle) star(-12f,-11f,2.4f+wave)
        c.restore()
    }
}
