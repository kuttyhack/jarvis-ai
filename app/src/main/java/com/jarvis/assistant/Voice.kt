package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Continuous listening (Tamil / English) + voice response. Pauses listening while speaking. */
class Voice(private val ctx: Context, private val mem: Memory, private val onHeard: (String) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private var rec: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ready = false
    private var on = false
    private var pending = 0
    private val restart = Runnable { listenOnce() }

    init {
        tts = TextToSpeech(ctx) { st ->
            ready = st == TextToSpeech.SUCCESS
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { done() }
                override fun onError(id: String?) { done() }
            })
        }
    }

    private fun done() {
        main.post {
            pending = maxOf(0, pending - 1)
            if (pending == 0) { Bus.state = State.IDLE; schedule(400) }
        }
    }

    fun speak(t: String) {
        if (!ready || t.isBlank()) return
        val tamil = t.any { it in '\u0B80'..'\u0BFF' }
        tts?.language = if (tamil) Locale("ta", "IN") else Locale("en", "IN")
        rec?.cancel()
        main.removeCallbacks(restart)
        pending++
        Bus.state = State.SPEAKING
        tts?.speak(t, TextToSpeech.QUEUE_ADD, null, "j" + System.nanoTime())
    }

    fun stopSpeaking() { tts?.stop(); pending = 0; Bus.state = State.IDLE; schedule(300) }

    fun start() { on = true; main.post { if (pending == 0) listenOnce() } }

    fun stop() {
        on = false
        main.post { main.removeCallbacks(restart); rec?.cancel(); Bus.state = State.IDLE }
    }

    fun shutdown() { on = false; main.removeCallbacks(restart); rec?.destroy(); tts?.shutdown() }

    private fun schedule(ms: Long) { main.removeCallbacks(restart); main.postDelayed(restart, ms) }

    private fun listenOnce() {
        if (!on || pending > 0) return
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            Bus.log("⚠ Speech recognition not available. Install / enable the Google app.")
            return
        }
        rec?.destroy()
        rec = SpeechRecognizer.createSpeechRecognizer(ctx)
        rec?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(b: Bundle?) {}
            override fun onEvent(t: Int, b: Bundle?) {}
            override fun onRmsChanged(r: Float) { Bus.level = ((r + 2f) / 12f).coerceIn(0f, 1f) }
            override fun onResults(b: Bundle?) {
                Bus.level = 0f
                val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!t.isNullOrBlank()) onHeard(t)
                if (pending == 0) schedule(300)
            }
            override fun onError(e: Int) {
                Bus.level = 0f
                if (e == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    Bus.log("⚠ Microphone permission missing"); on = false; return
                }
                if (pending == 0) schedule(if (e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1200L else 350L)
            }
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, mem.s("lang", "ta-IN"))
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
        Bus.state = State.LISTENING
        rec?.startListening(i)
    }
}
