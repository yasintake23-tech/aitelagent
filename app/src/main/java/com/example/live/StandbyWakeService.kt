package com.example.live

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.*
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.service.AiDeviceAccessibilityService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/** Opt-in microphone foreground service. Recognition stays on the device; no Gemini connection. */
class StandbyWakeService:Service() {
    companion object {
        private const val STOP="com.example.live.STANDBY_STOP"
        private const val CHANNEL="erneys_standby"
        private const val ID=62
        const val TOKEN="standby_wake_token"
        private var instance:StandbyWakeService?=null
        private val mutableStatus=MutableStateFlow("Kapalı")
        val status=mutableStatus.asStateFlow()
        fun available(context:Context)=Build.VERSION.SDK_INT>=31 &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
        fun start(context:Context):Boolean {
            if(instance!=null) return true
            return runCatching {
                val intent=Intent(context,StandbyWakeService::class.java)
                if(Build.VERSION.SDK_INT>=26) context.startForegroundService(intent) else context.startService(intent)
                true
            }.getOrElse { mutableStatus.value="Başlatılamadı: ${it.javaClass.simpleName}"; false }
        }
        fun stop(context:Context) {
            context.stopService(Intent(context,StandbyWakeService::class.java))
            mutableStatus.value="Kapalı"
        }
        fun armed()=instance?.healthy==true
        fun suspendForLive() {
            instance?.let { it.suspendedUntil=SystemClock.elapsedRealtime()+12000; it.listener?.stop() }
        }
        fun consume(token:String?):Boolean {
            val service=instance ?: return false
            if(token==null || token!=service.pendingToken || SystemClock.elapsedRealtime()>service.pendingUntil) return false
            service.pendingToken=null
            service.suspendedUntil=SystemClock.elapsedRealtime()+60000
            service.listener?.stop()
            service.publish("Uyandırıldı • Oturum açılıyor")
            return true
        }
        fun releaseHandoff() { instance?.suspendedUntil=0 }
    }
    private val handler=Handler(Looper.getMainLooper())
    private var listener:LiveWakeListener?=null
    private var healthy=false
    private var suspendedUntil=0L
    private var pendingToken:String?=null
    private var pendingUntil=0L
    private var lastNotice=""
    private lateinit var preferences:LivePreferences
    private val tick=object:Runnable {
        override fun run() {
            if(!preferences.standby) { stopSelf(); return }
            val now=SystemClock.elapsedRealtime()
            if(now>pendingUntil) pendingToken=null
            when {
                GeminiLiveService.audioOwner() -> {
                    listener?.stop()
                    publish("Canlı oturum etkin")
                }
                now<suspendedUntil -> listener?.stop()
                !healthy -> publish("Yerel ses tanıma kullanılamıyor")
                else -> {
                    if(listener?.needsStart()==true) listener?.start()
                }
            }
            handler.postDelayed(this,500)
        }
    }
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.action==STOP) {
            LivePreferences(this).standby=false
            stopSelf()
            return START_NOT_STICKY
        }
        if(instance===this) return START_NOT_STICKY
        preferences=LivePreferences(this)
        if(!preferences.standby || !available(this) || checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
            mutableStatus.value="Yerel ses tanıma veya mikrofon izni yok"
            stopSelf()
            return START_NOT_STICKY
        }
        val nm=getSystemService(NotificationManager::class.java)
        if(Build.VERSION.SDK_INT>=26) nm.createNotificationChannel(NotificationChannel(CHANNEL,"Erneys uyandırma",NotificationManager.IMPORTANCE_LOW))
        try {
            val notice=notification("Uyandırma sözcüğü bekleniyor")
            if(Build.VERSION.SDK_INT>=30) startForeground(ID,notice,ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(ID,notice)
        } catch(e:Exception) {
            mutableStatus.value="Bekleme başlatılamadı: ${e.javaClass.simpleName}"
            stopSelf(); return START_NOT_STICKY
        }
        instance=this
        healthy=true
        listener=LiveWakeListener(this, { words ->
            if(words.any { WakeWords.matches(it,preferences.name) }) wake()
        }, { words ->
            if(words.any { WakeWords.matches(it,preferences.name) }) wake()
        }, { code ->
            if(code in setOf(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)) {
                healthy=false; publish("Cihaz içi Türkçe tanıma kullanılamıyor")
            } else publish("Yerel dinleme yeniden deneniyor")
        }, { if(healthy) publish("Yerel uyandırma bekleniyor") })
        handler.post(tick)
        return START_NOT_STICKY
    }
    private fun wake() {
        if(!healthy || !preferences.standby || GeminiLiveService.audioOwner() || SystemClock.elapsedRealtime()<suspendedUntil) return
        val now=SystemClock.elapsedRealtime()
        pendingToken=UUID.randomUUID().toString()
        pendingUntil=now+60000
        suspendedUntil=pendingUntil
        listener?.stop()
        publish("Uyandırıldım • Açmak için dokun")
        val unlocked=!getSystemService(KeyguardManager::class.java).isKeyguardLocked
        // The already-enabled accessibility service can bring the activity forward on an explicit wake.
        // If Android does not allow it, the notification remains the manual entry point.
        if(unlocked) runCatching {
            AiDeviceAccessibilityService.instance?.startActivity(activityIntent())
        }
    }
    private fun activityIntent()=Intent(this,MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .apply { pendingToken?.let { putExtra(TOKEN,it) } }
    private fun notification(message:String):Notification {
        val open=PendingIntent.getActivity(this,63,activityIntent(),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop=PendingIntent.getService(this,64,Intent(this,StandbyWakeService::class.java).setAction(STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Erneys Asistan • Bekleme").setContentText(message)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(0,"Beklemeyi kapat",stop).build()
    }
    private fun publish(message:String) {
        mutableStatus.value=message
        if(lastNotice!=message) {
            lastNotice=message
            runCatching { getSystemService(NotificationManager::class.java).notify(ID,notification(message)) }
        }
    }
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        listener?.stop(); listener=null; healthy=false
        if(instance===this) { instance=null; mutableStatus.value="Kapalı" }
        super.onDestroy()
    }
}
