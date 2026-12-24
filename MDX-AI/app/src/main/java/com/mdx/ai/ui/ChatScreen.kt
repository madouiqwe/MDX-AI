package com.mdx.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mdx.ai.MdxUiState
import com.mdx.ai.PendingDelete

@Composable
fun ChatScreen(
    state: MdxUiState,
    onSend: (String) -> Unit,
    onMic: () -> Unit,
    onStopMic: () -> Unit,
    onConfirmDelete: () -> Unit,
    onCancelDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    var input by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val focus = LocalFocusManager.current

    LaunchedEffect(state.messages.size, state.thinking, state.pendingDelete) {
        val total = listState.layoutInfo.totalItemsCount
        if (total > 0) listState.animateScrollToItem(total - 1)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (state.messages.isEmpty()) {
                item(key = "welcome") { WelcomeCard() }
            }
            items(state.messages, key = { it.id }) { message ->
                MessageBubble(text = message.content, isUser = message.role == "user")
            }
            if (state.thinking) {
                item(key = "thinking") { ThinkingBubble() }
            }
        }

        state.pendingDelete?.let { pending ->
            DeleteConfirmCard(
                pending = pending,
                onConfirm = onConfirmDelete,
                onCancel = onCancelDelete
            )
        }

        Surface(tonalElevation = 3.dp, shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it.take(600) },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("اكتب واش ناقصك…") },
                        textStyle = MaterialTheme.typography.bodyLarge,
                        maxLines = 4,
                        shape = RoundedCornerShape(18.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = {
                            val text = input.trim()
                            if (text.isNotEmpty() && !state.thinking) {
                                onSend(text)
                                input = ""
                            }
                        })
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledIconButton(
                        onClick = {
                            val text = input.trim()
                            if (text.isNotEmpty() && !state.thinking) {
                                onSend(text)
                                input = ""
                                focus.clearFocus()
                            }
                        },
                        enabled = input.isNotBlank() && !state.thinking,
                        modifier = Modifier.size(58.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = "صيفط",
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Big microphone button: speak -> auto-send -> voice reply.
                Surface(
                    onClick = { if (state.listening) onStopMic() else onMic() },
                    enabled = !state.thinking,
                    shape = CircleShape,
                    color = if (state.listening) Color(0xFF101010) else MaterialTheme.colorScheme.primary,
                    contentColor = Color.White,
                    shadowElevation = 8.dp,
                    modifier = Modifier.size(92.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (state.listening) Icons.Filled.Stop else Icons.Filled.Mic,
                            contentDescription = if (state.listening) "وقّف التسجيل" else "تكلم",
                            modifier = Modifier.size(48.dp)
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = when {
                        state.listening -> "راني نسمع… تكلم"
                        state.thinking -> "راني نفكر…"
                        else -> "دوس وتكلم"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (state.listening) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun WelcomeCard() {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("أهلا! أنا MDX، نساعدك تتبع السلع الناقصة.", style = MaterialTheme.typography.titleMedium)
            Text(
                "جرّب تكتب ولا تهدر:",
                style = MaterialTheme.typography.bodyMedium
            )
            listOf(
                "خلاص السكر",
                "زيد 10 كرطونات زيت، مستعجلة",
                "واش ناقصنا؟",
                "جبت السكر",
                "فكرني غدوة على 6 تاع العشية نشري القهوة",
                "وقتاش جبت السكر آخر مرة؟",
                "نحّي الزيت"
            ).forEach { example ->
                Text(
                    "• $example",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun MessageBubble(text: String, isUser: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (isUser) 18.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 18.dp
            ),
            color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = if (isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.widthIn(max = 320.dp)
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun ThinkingBubble() {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.clip(RoundedCornerShape(18.dp))
        ) {
            Text(
                "MDX يكتب…",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun DeleteConfirmCard(pending: PendingDelete, onConfirm: () -> Unit, onCancel: () -> Unit) {
    Surface(
        color = Color(0xFFFFF1F0),
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        shadowElevation = 4.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "متأكد تحب تنحّي \"${pending.name}\" من القائمة؟",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f).height(54.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("أيّه، نحّي") }
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f).height(54.dp)
                ) { Text("لا خلّي") }
            }
        }
    }
}
