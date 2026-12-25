package com.mdx.ai.voice

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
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
    private var pendingText: String? = null

    companion object {
        // Slightly slower than default with a touch higher pitch: clearer and
        // friendlier for Darja replies than the flat engine defaults.
        private const val SPEECH_RATE = 0.92f
        private const val SPEECH_PITCH = 1.05f
        private const val SENTENCE_PAUSE_MS = 180L
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        val engine = tts ?: return
        ttsReady = true
        val voices: List<Voice> = try {
            engine.voices.orEmpty()
                .filter { it.locale.language in setOf("ar", "fr", "en") }
                .filter { "notInstalled" !in it.features }
                .sortedByDescending { voiceScore(it) }
        } catch (_: Exception) {
            emptyList()
        }
        onVoices(voices.map { MdxVoice(it.name, voiceLabel(it)) })
        try {
            val chosen = voices.firstOrNull { it.name == selectedVoiceId }
                ?: voices.firstOrNull { it.locale.language == "ar" }
                ?: voices.firstOrNull()
            if (chosen != null) {
                engine.voice = chosen
            } else {
                engine.language = Locale("ar")
            }
        } catch (_: Exception) {
            // Keep the engine default voice.
        }
        configureEngine(engine)
        pendingText?.let { text ->
            pendingText = null
            speak(text)
        }
    }

    /** Clear, pleasant delivery: speech audio attributes, gentle rate/pitch. */
    private fun configureEngine(engine: TextToSpeech) {
        try {
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            engine.setSpeechRate(SPEECH_RATE)
            engine.setPitch(SPEECH_PITCH)
        } catch (_: Exception) {
            // Engine defaults are acceptable.
        }
    }

    /**
     * Ranks voices so the clearest Arabic one wins: Algerian Arabic first,
     * then any Arabic, preferring high quality, low latency and offline
     * voices (no network hiccups mid-sentence).
     */
    private fun voiceScore(voice: Voice): Int {
        var score = 0
        when (voice.locale.language) {
            "ar" -> score += 1000
            "fr" -> score += 200
            else -> score += 100
        }
        if (voice.locale.country.equals("DZ", ignoreCase = true)) score += 300
        score += voice.quality / 5            // 100..500 -> 20..100
        score -= voice.latency / 10           // lower latency is better
        if (!voice.isNetworkConnectionRequired) score += 150
        return score
    }

    private fun voiceLabel(voice: Voice): String {
        val lang = languageLabel(voice.locale.language)
        val country = voice.locale.getDisplayCountry(Locale("ar"))
            .takeIf { it.isNotBlank() }
        val quality = when {
            voice.quality >= Voice.QUALITY_HIGH -> "جودة عالية"
            voice.quality >= Voice.QUALITY_NORMAL -> "جودة متوسطة"
            else -> "جودة عادية"
        }
        val offline = if (voice.isNetworkConnectionRequired) "" else " · بلا إنترنت"
        return listOfNotNull(lang, country).joinToString(" ") + " · " + quality + offline
    }

    private fun languageLabel(language: String) = when (language) {
        "ar" -> "عربية"; "fr" -> "Français"; "en" -> "English"; else -> language
    }

    fun setVoice(id: String) {
        selectedVoiceId = id
        if (!ttsReady) return
        try {
            val engine = tts ?: return
            engine.voices?.firstOrNull { it.name == id }?.let { engine.voice = it }
            configureEngine(engine)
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
        if (text.isBlank()) return
        if (!ttsReady) {
            // Engine still initialising: keep the latest reply and say it
            // as soon as onInit completes instead of dropping it.
            pendingText = text
            return
        }
        val engine = tts ?: return
        val sentences = VoiceText.sentences(text)
        if (sentences.isEmpty()) return
        try {
            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            }
            sentences.forEachIndexed { index, sentence ->
                val mode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                engine.speak(sentence, mode, params, "mdx-${System.nanoTime()}-$index")
                if (index < sentences.lastIndex) {
                    engine.playSilentUtterance(
                        SENTENCE_PAUSE_MS,
                        TextToSpeech.QUEUE_ADD,
                        "mdx-pause-${System.nanoTime()}-$index"
                    )
                }
            }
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
