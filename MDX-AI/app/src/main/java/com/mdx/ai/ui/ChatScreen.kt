package com.mdx.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.mdx.ai.data.ChatMessage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(viewModel: ChatViewModel, onListen: () -> Unit, onSpeak: (String) -> Unit) {
    val state by viewModel.state.collectAsState()
    var voiceMenu by remember { mutableStateOf(false) }
    var memoryDialog by remember { mutableStateOf(false) }

    if (memoryDialog) {
        AlertDialog(
            onDismissRequest = { memoryDialog = false },
            title = { Text("إدارة الذاكرة طويلة المدى") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("تُحفظ المعلومات التي تضيفها هنا محلياً على هذا الجهاز. لا تُرسل إلى الخادم إلا عند تفعيل الموافقة.")
                    if (state.memoryFacts.isEmpty()) Text("لا توجد معلومات محفوظة.")
                    state.memoryFacts.forEach { fact ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(fact.fact, modifier = Modifier.weight(1f))
                            TextButton(onClick = { viewModel.deleteMemoryFact(fact.id) }) { Text("حذف") }
                        }
                    }
                    TextButton(onClick = viewModel::eraseAllMemory) { Text("حذف جميع معلومات الذاكرة") }
                }
            },
            confirmButton = { TextButton(onClick = { memoryDialog = false }) { Text("إغلاق") } }
        )
    }

    Scaffold(
        containerColor = Color(0xFF090909),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("MDX AI V3", color = Color.White)
                        Text("مساعد شخصي شامل · ذاكرة بموافقتك",
                            style = MaterialTheme.typography.labelSmall, color = Color.LightGray)
                    }
                },
                actions = {
                    TextButton(onClick = { memoryDialog = true }) { Text("الذاكرة") }
                    IconButton(onClick = viewModel::clearConversation) {
                        Icon(Icons.Default.Delete, contentDescription = "مسح سجل المحادثة", tint = Color.LightGray)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF141414))
            )
        },
        bottomBar = {
            Column(Modifier.fillMaxWidth().background(Color(0xFF141414)).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = state.input, onValueChange = viewModel::updateInput,
                        modifier = Modifier.weight(1f), placeholder = { Text("اكتب رسالتك...") },
                        maxLines = 4, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { viewModel.send() })
                    )
                    IconButton(onClick = onListen, enabled = state.voiceEnabled) {
                        Icon(Icons.Default.Mic, contentDescription = "تحدث إلى MDX", tint = Color(0xFFFF7777))
                    }
                    IconButton(onClick = viewModel::send, enabled = state.input.isNotBlank() && !state.isSending) {
                        Icon(Icons.Default.Send, contentDescription = "إرسال", tint = Color(0xFFFF4545))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("الشخصية: مساعد شامل", color = Color.LightGray, style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.weight(1f))
                    Text("الصوت", color = Color.LightGray)
                    Switch(checked = state.voiceEnabled, onCheckedChange = viewModel::setVoiceEnabled)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        OutlinedButton(onClick = { voiceMenu = true }, enabled = state.voices.isNotEmpty()) {
                            Text(state.voices.firstOrNull { it.first == state.selectedVoiceId }?.second ?: "اختيار صوت")
                        }
                        DropdownMenu(expanded = voiceMenu, onDismissRequest = { voiceMenu = false }) {
                            state.voices.forEach { (id, label) ->
                                DropdownMenuItem(text = { Text(label) }, onClick = {
                                    viewModel.selectVoice(id); voiceMenu = false
                                })
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text("السماح باستخدام الذاكرة", color = Color.LightGray, style = MaterialTheme.typography.labelSmall)
                    Switch(checked = state.memoryConsent, onCheckedChange = viewModel::setMemoryConsent)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = state.memoryInput, onValueChange = viewModel::updateMemoryInput,
                        modifier = Modifier.weight(1f), singleLine = true,
                        placeholder = { Text("أضف معلومة تريد من MDX تذكرها...") }
                    )
                    TextButton(onClick = viewModel::addMemoryFact, enabled = state.memoryInput.isNotBlank()) { Text("حفظ") }
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(state.messages, key = { it.id }) { message -> MessageBubble(message, onSpeak) }
                if (state.isSending) item { Text("MDX يكتب الآن…", color = Color.LightGray) }
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp)) }
        }
    }
}

@Composable
private fun MessageBubble(message: ChatMessage, onSpeak: (String) -> Unit) {
    val isUser = message.role == "user"
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically) {
        Surface(color = if (isUser) Color(0xFF542020) else Color(0xFF202020),
            shape = RoundedCornerShape(16.dp), modifier = Modifier.widthIn(max = 320.dp)) {
            Column(Modifier.padding(12.dp)) {
                Text(message.content, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                if (!isUser) TextButton(onClick = { onSpeak(message.content) }) {
                    Icon(Icons.Default.VolumeUp, contentDescription = null)
                    Spacer(Modifier.width(4.dp)); Text("استمع")
                }
            }
        }
    }
}
