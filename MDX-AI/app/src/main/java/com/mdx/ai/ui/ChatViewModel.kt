package com.mdx.ai.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mdx.ai.data.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val input: String = "",
    val memoryInput: String = "",
    val memoryFacts: List<MemoryFact> = emptyList(),
    val isSending: Boolean = false,
    val error: String? = null,
    val persona: String = "comprehensive",
    val memoryConsent: Boolean = false,
    val voiceEnabled: Boolean = true,
    val voices: List<Pair<String, String>> = emptyList(),
    val selectedVoiceId: String = ""
)

class ChatViewModel(
    private val repository: ChatRepository,
    private val preferences: PersonaPreferences
) : ViewModel() {
    private val _state = MutableStateFlow(
        ChatUiState(
            persona = preferences.style(),
            memoryConsent = preferences.memoryConsent(),
            voiceEnabled = preferences.voiceEnabled(),
            selectedVoiceId = preferences.voiceId()
        )
    )
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val history = repository.loadHistory()
            val facts = repository.loadMemory()
            _state.value = _state.value.copy(
                messages = if (history.isEmpty()) listOf(
                    ChatMessage(role = "assistant", content = "مرحباً! أنا MDX، مساعدك الشخصي الشامل. كيف أستطيع مساعدتك اليوم؟")
                ) else history,
                memoryFacts = facts
            )
        }
    }

    fun updateInput(value: String) { _state.value = _state.value.copy(input = value, error = null) }
    fun updateMemoryInput(value: String) { _state.value = _state.value.copy(memoryInput = value) }
    fun setExternalError(value: String) { _state.value = _state.value.copy(error = value) }
    fun setPersona(value: String) {
        preferences.setStyle(value)
        _state.value = _state.value.copy(persona = value)
    }
    fun setMemoryConsent(value: Boolean) {
        preferences.setMemoryConsent(value)
        _state.value = _state.value.copy(memoryConsent = value)
    }
    fun setVoiceEnabled(value: Boolean) {
        preferences.setVoiceEnabled(value)
        _state.value = _state.value.copy(voiceEnabled = value)
    }
    fun setVoices(items: List<Pair<String, String>>) {
        val selected = _state.value.selectedVoiceId
        _state.value = _state.value.copy(voices = items,
            selectedVoiceId = if (items.any { it.first == selected }) selected else items.firstOrNull()?.first.orEmpty())
    }
    fun selectVoice(id: String) {
        preferences.setVoiceId(id)
        _state.value = _state.value.copy(selectedVoiceId = id)
    }
    fun addMemoryFact() {
        val fact = _state.value.memoryInput.trim()
        if (fact.isEmpty()) return
        viewModelScope.launch {
            runCatching { repository.addMemory(fact) }
                .onSuccess {
                    _state.value = _state.value.copy(memoryInput = "", memoryFacts = repository.loadMemory())
                }
                .onFailure { _state.value = _state.value.copy(error = it.message ?: "تعذر حفظ المعلومة") }
        }
    }
    fun deleteMemoryFact(id: Long) {
        viewModelScope.launch {
            repository.deleteMemory(id)
            _state.value = _state.value.copy(memoryFacts = repository.loadMemory())
        }
    }
    fun eraseAllMemory() {
        viewModelScope.launch {
            repository.clearMemory()
            _state.value = _state.value.copy(memoryFacts = emptyList())
        }
    }

    fun send() {
        val text = _state.value.input.trim()
        if (text.isEmpty() || _state.value.isSending) return
        val userMessage = ChatMessage(role = "user", content = text)
        val updated = _state.value.messages + userMessage
        _state.value = _state.value.copy(messages = updated, input = "", isSending = true, error = null)
        viewModelScope.launch {
            try {
                repository.save(userMessage)
                val answer = repository.reply(updated, _state.value.persona, _state.value.memoryConsent)
                val assistantMessage = ChatMessage(role = "assistant", content = answer)
                repository.save(assistantMessage)
                _state.value = _state.value.copy(messages = _state.value.messages + assistantMessage, isSending = false)
            } catch (error: Exception) {
                _state.value = _state.value.copy(isSending = false, error = error.message ?: "تعذر الاتصال. حاول مرة أخرى.")
            }
        }
    }
    fun clearConversation() {
        viewModelScope.launch {
            repository.clear()
            _state.value = _state.value.copy(messages = emptyList())
        }
    }
}
