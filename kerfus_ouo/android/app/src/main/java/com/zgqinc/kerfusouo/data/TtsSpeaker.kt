package com.zgqinc.kerfusouo.data

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Lazy system TextToSpeech wrapper following the device locale.
 * Queues a single pending utterance if called before initialization completes.
 */
class TtsSpeaker(private val appContext: Context) {
    private var tts: TextToSpeech? = null
    @Volatile private var ready = false
    @Volatile private var pendingText: String? = null

    fun speak(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val cur = tts
        if (cur == null) {
            pendingText = clean
            tts = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    ready = true
                    tts?.language = Locale.getDefault()
                    pendingText?.let { queued ->
                        pendingText = null
                        tts?.speak(queued, TextToSpeech.QUEUE_FLUSH, null, "kerfus_tts")
                    }
                } else {
                    ready = false
                    pendingText = null
                }
            }
        } else if (ready) {
            cur.language = Locale.getDefault()
            cur.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "kerfus_tts")
        } else {
            pendingText = clean
        }
    }

    fun stop() {
        runCatching { tts?.stop() }
    }

    fun shutdown() {
        pendingText = null
        ready = false
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
    }
}
