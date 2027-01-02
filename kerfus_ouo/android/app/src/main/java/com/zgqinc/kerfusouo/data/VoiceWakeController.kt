package com.zgqinc.kerfusouo.data

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

/**
 * Wake-word voice controller backed by Android's native SpeechRecognizer.
 * Runs only while explicitly enabled by the user with RECORD_AUDIO granted.
 */
class VoiceWakeController(
    private val context: Context,
    private val onWakeDetected: () -> Unit,
    private val onCommandRecognized: (String) -> Unit,
    private val onUnavailable: () -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var enabled = false
    private var awaitingCommand = false
    private var wakeWords: List<String> = parseWakeWords(DEFAULT_WAKE_WORDS)
    private var directCaptureOnly = false
    private var partialWakeNotified = false

    fun updateConfig(isEnabled: Boolean, rawWakeWords: String) {
        wakeWords = parseWakeWords(rawWakeWords)
        if (enabled == isEnabled) return
        enabled = isEnabled
        handler.post {
            if (enabled) {
                directCaptureOnly = false
                startListening()
            } else {
                stopInternal()
            }
        }
    }

    fun triggerManualListen() {
        handler.post {
            directCaptureOnly = true
            awaitingCommand = true
            onWakeDetected()
            startListening()
        }
    }

    fun release() {
        enabled = false
        handler.post { stopInternal() }
    }

    private fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onUnavailable()
            enabled = false
            return
        }
        handler.removeCallbacks(restartRunnable)
        val rec = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { created ->
            recognizer = created
            created.setRecognitionListener(listener)
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        runCatching { rec.startListening(intent) }
            .onFailure { scheduleRestart(900L) }
    }

    private fun stopInternal() {
        handler.removeCallbacks(restartRunnable)
        awaitingCommand = false
        directCaptureOnly = false
        runCatching {
            recognizer?.stopListening()
            recognizer?.cancel()
            recognizer?.destroy()
        }
        recognizer = null
    }

    private val restartRunnable = Runnable {
        if (enabled || directCaptureOnly) startListening()
    }

    private fun scheduleRestart(delayMs: Long) {
        handler.removeCallbacks(restartRunnable)
        if (enabled || awaitingCommand) {
            handler.postDelayed(restartRunnable, delayMs)
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onPartialResults(partialResults: Bundle?) {
            if (awaitingCommand || partialWakeNotified) return
            val hits = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            if (hits.any { matchWakePhrase(it, wakeWords) != null }) {
                partialWakeNotified = true
                onWakeDetected()
            }
        }

        override fun onResults(results: Bundle?) {
            val wasPartialNotified = partialWakeNotified
            partialWakeNotified = false
            val hits = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val best = hits.firstOrNull().orEmpty().trim()
            if (awaitingCommand) {
                awaitingCommand = false
                directCaptureOnly = false
                if (best.isNotEmpty()) onCommandRecognized(best)
                if (enabled) scheduleRestart(350L)
                return
            }
            val matched = hits.firstNotNullOfOrNull { matchWakePhrase(it, wakeWords) }
            if (matched != null) {
                val remainder = matched.trim()
                if (remainder.isNotEmpty()) {
                    if (!wasPartialNotified) onWakeDetected()
                    onCommandRecognized(remainder)
                    if (enabled) scheduleRestart(400L)
                } else {
                    awaitingCommand = true
                    if (!wasPartialNotified) onWakeDetected()
                    scheduleRestart(200L)
                }
            } else if (enabled) {
                scheduleRestart(350L)
            }
        }

        override fun onError(error: Int) {
            partialWakeNotified = false
            val wasDirect = directCaptureOnly
            if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                if (awaitingCommand) {
                    awaitingCommand = false
                    directCaptureOnly = false
                }
                if (enabled) scheduleRestart(400L)
                else if (wasDirect) directCaptureOnly = false
            } else {
                awaitingCommand = false
                directCaptureOnly = false
                if (enabled) scheduleRestart(1200L)
            }
        }
    }

    companion object {
        const val DEFAULT_WAKE_WORDS = "hey bella,bella,hey kerfus,kerfus,小贝小贝,科夫科夫"

        fun parseWakeWords(raw: String): List<String> = raw
            .split(',', '，', ';', '；', '\n')
            .map { normalize(it) }
            .filter { it.isNotEmpty() }
            .ifEmpty { parseWakeWords(DEFAULT_WAKE_WORDS) }

        /**
         * Returns the command substring after the first matching wake word,
         * empty string if only the wake word was spoken, or null if no wake word matched.
         */
        fun matchWakePhrase(transcript: String, wakeWords: List<String>): String? {
            val cleanOrig = transcript.trim()
            val norm = normalize(cleanOrig)
            if (norm.isEmpty()) return null
            // Check longest wake phrases first so "hey bella" wins over "bella".
            val ordered = wakeWords.sortedByDescending { it.length }
            for (wake in ordered) {
                val idx = norm.indexOf(wake)
                if (idx >= 0) {
                    val after = norm.substring(idx + wake.length).trim()
                    return after
                }
            }
            return null
        }

        private fun normalize(text: String): String = text
            .lowercase(Locale.ROOT)
            .replace("ś", "s")
            .replace(Regex("[\\p{Punct}，。！？、；：“”‘’]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
