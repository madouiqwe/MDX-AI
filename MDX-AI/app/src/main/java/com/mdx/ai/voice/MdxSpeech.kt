package com.mdx.ai.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import java.util.Locale

data class MdxVoice(val id: String, val label: String)

/**
 * Speech input (SpeechRecognizer) and speech output (TextToSpeech).
 * Voice input auto-submits through [onText]; errors are short Darja sentences.
 */
class MdxSpeech(
    context: Context,
    private val onText: (String) -> Unit,
    private val onError: (String) -> Unit,
    private val onVoices: (List<MdxVoice>) -> Unit,
    private val onListeningChanged: (Boolean) -> Unit
) : TextToSpeech.OnInitListener {
    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = runCatching { TextToSpeech(appContext, this) }.getOrNull()
    private var ttsReady = false
    private val recognizer: SpeechRecognizer? = runCatching {
        if (SpeechRecognizer.isRecognitionAvailable(appContext)) SpeechRecognizer.createSpeechRecognizer(appContext) else null
    }.getOrNull()
    private var selectedVoiceId: String = ""
    private var listening = false

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        val engine = tts ?: return
        ttsReady = true
        val voices: List<Voice> = try {
            engine.voices.orEmpty()
                .filter { it.locale.language in setOf("ar", "fr", "en") }
                .sortedWith(
                    compareBy<Voice>(
                        { languageOrder(it.locale.language) },
                        { it.locale.country },
                        { it.name }
                    )
                )
        } catch (_: Exception) {
            emptyList()
        }
        onVoices(voices.map { MdxVoice(it.name, "${languageLabel(it.locale.language)} · ${it.name}") })
        try {
            val chosen = voices.firstOrNull { it.name == selectedVoiceId }
                ?: voices.firstOrNull { it.locale.language == "ar" }
            if (chosen != null) {
                engine.voice = chosen
            } else {
                engine.language = Locale("ar")
            }
        } catch (_: Exception) {
            // Keep the engine default voice.
        }
    }

    private fun languageOrder(language: String) = when (language) {
        "ar" -> 0; "fr" -> 1; else -> 2
    }

    private fun languageLabel(language: String) = when (language) {
        "ar" -> "عربية"; "fr" -> "Français"; "en" -> "English"; else -> language
    }

    fun setVoice(id: String) {
        selectedVoiceId = id
        if (!ttsReady) return
        try {
            tts?.voices?.firstOrNull { it.name == id }?.let { tts?.voice = it }
        } catch (_: Exception) {
        }
    }

    fun isListening(): Boolean = listening

    fun listen() {
        val speech = recognizer
        if (speech == null) {
            onError("المايكرو ماشي متوفر في الهاتف.")
            return
        }
        if (listening) {
            stopListening()
        }
        speech.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}

            override fun onError(error: Int) {
                listening = false
                onListeningChanged(false)
                onError(
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "ما سمعتش. عاود قولها."
                        SpeechRecognizer.ERROR_AUDIO -> "مشكل في المايكرو."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "ما عندناش إذن المايكرو."
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                        SpeechRecognizer.ERROR_SERVER -> "التعرف على الصوت ما خدمش. جرّب تكتب ولا تحقق من النت."
                        else -> "ما فهمتش الصوت. عاود."
                    }
                )
            }

            override fun onResults(results: Bundle?) {
                listening = false
                onListeningChanged(false)
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
                if (!text.isNullOrBlank()) onText(text) else onError("ما سمعتش مليح. عاود.")
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-DZ")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-DZ")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 800L)
        }
        try {
            listening = true
            onListeningChanged(true)
            speech.startListening(intent)
        } catch (_: Exception) {
            listening = false
            onListeningChanged(false)
            onError("ما قدرتش نبدا التسجيل. عاود.")
        }
    }

    fun stopListening() {
        if (listening) {
            listening = false
            onListeningChanged(false)
        }
        try {
            recognizer?.cancel()
        } catch (_: Exception) {
        }
    }

    fun speak(text: String) {
        if (!ttsReady || text.isBlank()) return
        try {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "mdx-${System.nanoTime()}")
        } catch (_: Exception) {
        }
    }

    fun stop() {
        stopListening()
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
    }

    fun release() {
        stopListening()
        try {
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        try {
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
    }
}
