package com.mdx.ai.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.*
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import java.util.Locale

data class MdxVoice(val id: String, val label: String)

class MdxSpeech(
    context: Context,
    private val onText: (String) -> Unit,
    private val onError: (String) -> Unit,
    private val onVoices: (List<MdxVoice>) -> Unit
) : TextToSpeech.OnInitListener {
    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = TextToSpeech(appContext, this)
    private var recognizer: SpeechRecognizer? =
        if (SpeechRecognizer.isRecognitionAvailable(appContext)) SpeechRecognizer.createSpeechRecognizer(appContext) else null
    private var selectedVoiceId: String = ""

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val engine = tts ?: return
            val voices = engine.voices.orEmpty()
                .filter { it.locale.language in setOf("ar", "en", "fr") }
                .sortedWith(compareBy<Voice>({ languageLabel(it.locale.language) }, { it.name }))
            onVoices(voices.map { MdxVoice(it.name, "${languageLabel(it.locale.language)} · ${it.name}") })
            if (voices.isNotEmpty()) {
                val chosen = voices.firstOrNull { it.name == selectedVoiceId } ?: voices.firstOrNull()
                chosen?.let { engine.voice = it }
            }
        }
    }

    private fun languageLabel(code: String) = when (code) {
        "ar" -> "العربية"; "fr" -> "Français"; "en" -> "English"; else -> code
    }

    fun setVoice(id: String) {
        selectedVoiceId = id
        val voice = tts?.voices?.firstOrNull { it.name == id }
        if (voice != null) tts?.voice = voice
    }

    fun listen(languageTag: String = "ar") {
        val speech = recognizer
        if (speech == null) { onError("التعرف على الصوت غير متاح على هذا الجهاز"); return }
        speech.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) { this@MdxSpeech.onError("تعذر فهم الصوت. حاول مرة أخرى.") }
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!text.isNullOrBlank()) onText(text) else onError("لم يتم التقاط كلام واضح")
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        speech.startListening(intent)
    }

    fun speak(text: String) { tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "mdx-response") }
    fun stop() { recognizer?.cancel(); tts?.stop() }
    fun release() { recognizer?.destroy(); recognizer = null; tts?.shutdown(); tts = null }
}
