package com.mdx.ai.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.mdx.ai.MdxUiState
import com.mdx.ai.domain.BasketDraft
import com.mdx.ai.domain.BasketMapper
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

@Composable
fun BasketScreen(
    state: MdxUiState,
    onTakePhoto: () -> Unit,
    onPickPhoto: () -> Unit,
    onRecognize: () -> Unit,
    onAddDraft: (BasketDraft) -> Unit,
    onUpdateDraft: (String, BasketDraft) -> Unit,
    onRemoveDraft: (String) -> Unit,
    onCommit: () -> Unit,
    onClear: () -> Unit,
    onUpdateReminderText: (String) -> Unit,
    onUpdateNote: (String) -> Unit,
    onSaveReminder: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "photo") {
            PhotoArea(
                path = state.basketPhotoPath,
                busy = state.basketBusy,
                onTakePhoto = onTakePhoto,
                onPickPhoto = onPickPhoto
            )
        }

        item(key = "note") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("ملاحظة", style = MaterialTheme.typography.titleSmall)
                TextField(
                    value = state.basketNote,
                    onValueChange = onUpdateNote,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("مثلاً: شوف واش ناقص فالثلاجة") }
                )
            }
        }

        item(key = "actions") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = onRecognize,
                    enabled = state.basketPhotoPath != null && !state.basketBusy,
                    modifier = Modifier.weight(1f).height(48.dp)
                ) { Text(if (state.basketReply == null) "تعرّف على الصورة" else "صوّر مرة أخرى") }
                Button(
                    onClick = onCommit,
                    enabled = state.basketDrafts.isNotEmpty() && !state.basketBusy,
                    modifier = Modifier.weight(1f).height(48.dp)
                ) { Text("زيدهم (${state.basketDrafts.size}) للناقص") }
            }
        }

        item(key = "actions2") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onClear,
                    enabled = (state.basketDrafts.isNotEmpty() || state.basketPhotoPath != null || state.basketReply != null) && !state.basketBusy,
                    modifier = Modifier.height(44.dp)
                ) { Text("امسح السلة") }
                if (state.basketBusy) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.height(20.dp).width(20.dp), strokeWidth = 2.dp)
                        Text("راهي تتقرا...", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        if (state.basketError != null) {
            item(key = "error") {
                Text(state.basketError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
        }

        if (!state.basketReply.isNullOrBlank()) {
            item(key = "reply") {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                    Text(
                        state.basketReply,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }

        item(key = "drafts") {
            Text("السلة (${state.basketDrafts.size})", style = MaterialTheme.typography.titleMedium)
        }

        items(state.basketDrafts, key = { "d-${it.name}-${it.manual}" }) { draft ->
            DraftRow(
                draft = draft,
                onUpdate = { updated -> onUpdateDraft(draft.name, updated) },
                onRemove = { onRemoveDraft(draft.name) }
            )
        }

        item(key = "manual") {
            ManualAddRow(onAdd = { draft -> onAddDraft(draft) })
        }

        item(key = "reminder") {
            ReminderCard(
                text = state.basketReminderText ?: BasketMapper.reminderMessage(state.basketDrafts).orEmpty(),
                onTextChange = onUpdateReminderText,
                onSave = { triggerAt -> onSaveReminder(triggerAt) }
            )
        }

        item(key = "bottom-space") { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun PhotoArea(
    path: String?,
    busy: Boolean,
    onTakePhoto: () -> Unit,
    onPickPhoto: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (path != null) {
            val bitmap = remember(path) { BitmapFactory.decodeFile(path) }
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "الصورة",
                    modifier = Modifier.fillMaxWidth().height(220.dp)
                )
            }
        } else {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().height(140.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text("صوّر السلعة ولا اختار صورة من المعرض", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onPickPhoto, enabled = !busy, modifier = Modifier.weight(1f).height(48.dp)) {
                Icon(Icons.Filled.PhotoLibrary, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("من المعرض")
            }
            OutlinedButton(onClick = onTakePhoto, enabled = !busy, modifier = Modifier.weight(1f).height(48.dp)) {
                Icon(Icons.Filled.PhotoCamera, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("بالكاميرا")
            }
        }
    }
}

@Composable
private fun DraftRow(
    draft: BasketDraft,
    onUpdate: (BasketDraft) -> Unit,
    onRemove: () -> Unit
) {
    var editing by remember { mutableStateOf(false) }
    if (editing) {
        EditDraftDialog(
            draft = draft,
            onDismiss = { editing = false },
            onSave = { updated ->
                editing = false
                onUpdate(updated)
            }
        )
    }
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp, shape = MaterialTheme.shapes.small) {
        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    draft.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { editing = true }) { Text("تعديل") }
                IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, contentDescription = "امسح") }
            }
            val qtyText = buildQtyText(draft)
            if (qtyText.isNotEmpty()) {
                Text(qtyText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun buildQtyText(draft: BasketDraft): String {
    val parts = mutableListOf<String>()
    if (draft.quantity != null) {
        val q = draft.quantity
        parts += if (q % 1.0 == 0.0) q.toInt().toString() else q.toString()
    }
    val unit = draft.unit?.trim().orEmpty()
    if (unit.isNotEmpty()) parts += unit
    return parts.joinToString(" ")
}

@Composable
private fun EditDraftDialog(
    draft: BasketDraft,
    onDismiss: () -> Unit,
    onSave: (BasketDraft) -> Unit
) {
    var quantityText by remember { mutableStateOf(draft.quantity?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() } ?: "") }
    var unit by remember { mutableStateOf(draft.unit ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تعديل السلعة") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(draft.name, style = MaterialTheme.typography.titleMedium)
                TextField(
                    value = quantityText,
                    onValueChange = { quantityText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("الكمية") }
                )
                TextField(
                    value = unit,
                    onValueChange = { unit = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("الوحدة") }
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                val qty = quantityText.trim().toDoubleOrNull()
                onSave(
                    draft.copy(
                        quantity = qty?.takeIf { it > 0.0 },
                        unit = unit.trim().ifEmpty { null }
                    )
                )
            }) { Text("حفظ") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}

@Composable
private fun ManualAddRow(
    onAdd: (BasketDraft) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var quantityText by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("إضافة يدوية", style = MaterialTheme.typography.titleSmall)
        TextField(value = name, onValueChange = { name = it }, modifier = Modifier.fillMaxWidth(), label = { Text("الاسم") })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextField(value = quantityText, onValueChange = { quantityText = it }, modifier = Modifier.weight(1f), label = { Text("الكمية") })
            TextField(value = unit, onValueChange = { unit = it }, modifier = Modifier.weight(1f), label = { Text("الوحدة") })
        }
        Button(onClick = {
            val cleanName = name.trim()
            if (cleanName.isEmpty()) return@Button
            val qty = quantityText.trim().toDoubleOrNull()
            val draft = runCatching {
                BasketMapper.manualDraft(
                    name = cleanName,
                    quantity = qty,
                    unit = unit,
                    priority = null,
                    aliases = emptyList()
                )
            }.getOrNull() ?: return@Button
            onAdd(draft)
            name = ""
            quantityText = ""
            unit = ""
        }) { Text("زيد للسلة") }
    }
}

@Composable
private fun ReminderCard(
    text: String,
    onTextChange: (String) -> Unit,
    onSave: (Long) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("التذكير", style = MaterialTheme.typography.titleSmall)
        TextField(
            value = text,
            onValueChange = onTextChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("رسالة التذكير") }
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onSave(presetTriggerAt("بعد ساعة")) }, modifier = Modifier.weight(1f).height(44.dp)) {
                Text("بعد ساعة")
            }
            OutlinedButton(onClick = { onSave(presetTriggerAt("غدوة على 9 تاع الصباح")) }, modifier = Modifier.weight(1f).height(44.dp)) {
                Text("غدوة 9")
            }
            OutlinedButton(onClick = { onSave(presetTriggerAt("على 6 تاع العشية")) }, modifier = Modifier.weight(1f).height(44.dp)) {
                Text("6 تاع العشية")
            }
        }
    }
}

private fun presetTriggerAt(preset: String): Long {
    val zone = ZoneId.systemDefault()
    val now = System.currentTimeMillis()
    return when (preset) {
        "بعد ساعة" -> now + 60L * 60L * 1000L
        "غدوة على 9 تاع الصباح" -> nextDailyAt(9, now, zone)
        else -> nextDailyAt(18, now, zone)
    }
}

private fun nextDailyAt(hour: Int, now: Long, zone: ZoneId): Long {
    val zdt = Instant.ofEpochMilli(now).atZone(zone)
    val date = zdt.toLocalDate()
    val candidate = LocalDateTime.of(date, LocalTime.of(hour, 0)).atZone(zone).toInstant().toEpochMilli()
    if (candidate > now) return candidate
    val nextDate = date.plusDays(1)
    return LocalDateTime.of(nextDate, LocalTime.of(hour, 0)).atZone(zone).toInstant().toEpochMilli()
}
