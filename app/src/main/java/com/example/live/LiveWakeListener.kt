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
internal class LiveWakeListener(private val context: Context, private val onText: (List<String>) -> Unit, private val onPartial: (List<String>) -> Unit, private val onError: () -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var active = false
    private val restart = Runnable { listen() }
    private fun listen() {
        if (!active) return
        runCatching { recognizer?.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }) }.onFailure { onError(); stop() }
    }
    private fun again(delay: Long = 250) { handler.removeCallbacks(restart); if (active) handler.postDelayed(restart, delay) }
    fun start(): Boolean {
        if (active) return true
        if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) return false
        return runCatching {
            recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) {
                        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS || error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) { stop(); this@LiveWakeListener.onError() } else again(if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1200 else 350)
                    }
                    override fun onResults(results: Bundle?) {
                        if (active) results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.takeIf { it.isNotEmpty() }?.let(onText)
                        again()
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        if (active) partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.takeIf { it.isNotEmpty() }?.let(onPartial)
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }
            active = true; listen(); active
        }.getOrDefault(false)
    }
    fun stop() { active = false; handler.removeCallbacks(restart); runCatching { recognizer?.cancel(); recognizer?.destroy() }; recognizer = null }
}
