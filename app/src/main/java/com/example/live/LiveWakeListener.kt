package com.example.live

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/** On-device speech recognition; no audio is forwarded to Gemini in wake mode. */
internal class LiveWakeListener(private val context: Context, private val onText: (List<String>) -> Unit, private val onPartial: (List<String>) -> Unit, private val onError: (Int) -> Unit, private val onReady: () -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var active = false
    private var listening = false
    fun isListening(): Boolean = active && listening
    private var generation = 0L
    private var fatal = false
    private var retryAt = 0L
    fun requestRetry() { fatal = false; retryAt = 0L }
    fun needsStart(): Boolean = !active && !fatal && android.os.SystemClock.elapsedRealtime() >= retryAt
    private val restart = Runnable { listen() }
    private val watchdog = Runnable {
        if(active) {
            stop()
            retryAt=android.os.SystemClock.elapsedRealtime()+250L
            onError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
        }
    }
    private fun listen() {
        if (!active) return
        listening = false
        handler.removeCallbacks(watchdog)
        handler.postDelayed(watchdog, 24000L)
        runCatching { recognizer?.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }) }.onFailure { stop(); retryAt = android.os.SystemClock.elapsedRealtime() + 1500; onError(SpeechRecognizer.ERROR_CLIENT) }
    }
    private fun again(delay: Long = 120) { handler.removeCallbacks(watchdog); handler.removeCallbacks(restart); if (active) handler.postDelayed(restart, delay) }
    fun start(): Boolean {
        if (active) return true
        if (!needsStart()) return false
        if (Build.VERSION.SDK_INT < 31 || !runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)) { fatal = true; onError(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE); return false }
        val token = ++generation
        return runCatching {
            recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) { if (active && token == generation) { listening = true; onReady() } }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() { if (active && token == generation) listening = false }
                    override fun onError(error: Int) {
                        if (!active || token != generation) return
                        listening = false
                        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS || error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) {
                            fatal = true; stop(); this@LiveWakeListener.onError(error)
                        } else if (error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_AUDIO) {
                            stop(); retryAt = android.os.SystemClock.elapsedRealtime() + 1000L
                        } else again(200)
                    }
                    override fun onResults(results: Bundle?) {
                        if (!active || token != generation) return
                        listening = false
                        if (active) results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.takeIf { it.isNotEmpty() }?.let(onText)
                        again()
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        if (active && token == generation) partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.takeIf { it.isNotEmpty() }?.let(onPartial)
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }
            active = true; listen(); active
        }.onFailure { stop(); retryAt = android.os.SystemClock.elapsedRealtime() + 1500; onError(SpeechRecognizer.ERROR_CLIENT) }.getOrDefault(false)
    }
    fun stop() {
        active = false; listening = false; generation++; handler.removeCallbacks(restart); handler.removeCallbacks(watchdog)
        val old = recognizer; recognizer = null
        runCatching { old?.cancel() }; runCatching { old?.destroy() }
    }
}
