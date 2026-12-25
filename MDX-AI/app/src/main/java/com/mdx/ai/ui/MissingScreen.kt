package com.mdx.ai.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mdx.ai.MdxUiState
import com.mdx.ai.data.ItemEntity
import com.mdx.ai.data.ItemStatus
import com.mdx.ai.data.PendingNoteEntity
import com.mdx.ai.domain.ReplyFormatter
import java.time.ZoneId

@Composable
fun MissingScreen(
    state: MdxUiState,
    onBought: (Long) -> Unit,
    onOrdered: (Long) -> Unit,
    onBringNeeded: (Long) -> Unit,
    onEdit: (Long) -> Unit,
    onDeleteNote: (Long) -> Unit,
    onShare: () -> Unit,
    onOpenBasket: () -> Unit,
    modifier: Modifier = Modifier
) {
    val now = System.currentTimeMillis()
    val zone = ZoneId.systemDefault()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "header") {
            SummaryHeader(state = state, onShare = onShare, onOpenBasket = onOpenBasket)
        }

        if (state.items.isEmpty() && state.notes.isEmpty()) {
            item(key = "empty") {
                EmptyCard()
            }
        }

        if (state.urgent.isNotEmpty()) {
            item(key = "h-urgent") { SectionTitle("مستعجل (${state.urgent.size})", urgent = true) }
            items(state.urgent, key = { "u-${it.id}" }) { item ->
                ItemCard(item, now, zone, onBought, onOrdered, onBringNeeded, onEdit)
            }
        }

        if (state.normal.isNotEmpty()) {
            item(key = "h-needed") { SectionTitle("ناقص (${state.normal.size})") }
            items(state.normal, key = { "n-${it.id}" }) { item ->
                ItemCard(item, now, zone, onBought, onOrdered, onBringNeeded, onEdit)
            }
        }

        if (state.ordered.isNotEmpty()) {
            item(key = "h-ordered") { SectionTitle("طلبتها (${state.ordered.size})") }
            items(state.ordered, key = { "o-${it.id}" }) { item ->
                ItemCard(item, now, zone, onBought, onOrdered, onBringNeeded, onEdit)
            }
        }

        if (state.available.isNotEmpty()) {
            item(key = "h-available") { SectionTitle("متوفرة (${state.available.size})") }
            items(state.available.take(30), key = { "a-${it.id}" }) { item ->
                ItemCard(item, now, zone, onBought, onOrdered, onBringNeeded, onEdit)
            }
            if (state.available.size > 30) {
                item(key = "a-more") {
                    Text(
                        "و${state.available.size - 30} سلعة أخرى متوفرة.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (state.notes.isNotEmpty()) {
            item(key = "h-notes") { SectionTitle("للمراجعة (${state.notes.size})") }
            item(key = "notes-help") {
                Text(
                    "جمل ما فهمتهاش ولا ما وصلتش للسيرفر. تقدر تعاود تكتبها في الدردشة بطريقة أخرى.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            items(state.notes, key = { "p-${it.id}" }) { note ->
                NoteCard(note, now, zone, onDeleteNote)
            }
        }

        item(key = "bottom-space") { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun SummaryHeader(state: MdxUiState, onShare: () -> Unit, onOpenBasket: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (state.needed.isEmpty()) "ما ناقص والو" else "ناقصنا: ${state.needed.size} سلعة",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = onOpenBasket) {
                    Icon(Icons.Filled.PhotoCamera, contentDescription = "صوّر سلعة")
                    Spacer(Modifier.width(4.dp))
                    Text("صوّر سلعة")
                }
            }
            if (state.urgent.isNotEmpty()) {
                Text(
                    "منهم ${state.urgent.size} مستعجلة",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (state.ordered.isNotEmpty()) {
                Text(
                    "و${state.ordered.size} طلبتهم من المورد",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(
                onClick = onShare,
                enabled = state.needed.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().height(56.dp)
            ) {
                Icon(Icons.Filled.Share, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("شارك القائمة مع المورد")
            }
        }
    }
}

@Composable
private fun EmptyCard() {
    Surface(
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("القائمة خاوية.", style = MaterialTheme.typography.titleMedium)
            Text(
                "قول ولا اكتب في الدردشة: \"خلاص السكر\" ولا \"زيد 10 كرطونات زيت، مستعجلة\" باش تبدا تسجل النواقص.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String, urgent: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = if (urgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(top = 6.dp, start = 4.dp)
    )
}

@Composable
private fun ItemCard(
    item: ItemEntity,
    now: Long,
    zone: ZoneId,
    onBought: (Long) -> Unit,
    onOrdered: (Long) -> Unit,
    onBringNeeded: (Long) -> Unit,
    onEdit: (Long) -> Unit
) {
    val qty = ReplyFormatter.qtyText(item.quantity, item.unit)
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (item.priority > 0 && item.status == ItemStatus.NEEDED) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.outlineVariant
        ),
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (item.priority > 0 && item.status != ItemStatus.AVAILABLE) {
                    BadgeChip(
                        text = "مستعجل",
                        background = MaterialTheme.colorScheme.error,
                        foreground = Color.White
                    )
                    Spacer(Modifier.width(6.dp))
                }
                BadgeChip(
                    text = when (item.status) {
                        ItemStatus.ORDERED -> "طلبتها"
                        ItemStatus.AVAILABLE -> "متوفر"
                        else -> "ناقص"
                    },
                    background = when (item.status) {
                        ItemStatus.ORDERED -> MaterialTheme.colorScheme.secondaryContainer
                        ItemStatus.AVAILABLE -> MaterialTheme.colorScheme.tertiaryContainer
                        else -> MaterialTheme.colorScheme.primaryContainer
                    },
                    foreground = when (item.status) {
                        ItemStatus.ORDERED -> MaterialTheme.colorScheme.onSecondaryContainer
                        ItemStatus.AVAILABLE -> MaterialTheme.colorScheme.onTertiaryContainer
                        else -> MaterialTheme.colorScheme.onPrimaryContainer
                    }
                )
            }

            if (qty.isNotEmpty()) {
                Text("الكمية: $qty", style = MaterialTheme.typography.bodyLarge)
            }
            item.supplier?.takeIf { it.isNotBlank() }?.let { supplier ->
                Text(
                    "المورد: $supplier",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            item.lastBoughtAt?.let { boughtAt ->
                Text(
                    "آخر مرة جبتها: ${ReplyFormatter.formatPast(boughtAt, now, zone)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            when (item.status) {
                ItemStatus.NEEDED -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onBought(item.id) },
                            modifier = Modifier.weight(1f).height(54.dp)
                        ) { Text("جبتها") }
                        OutlinedButton(
                            onClick = { onOrdered(item.id) },
                            modifier = Modifier.weight(1f).height(54.dp)
                        ) { Text("طلبتها") }
                    }
                }
                ItemStatus.ORDERED -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onBought(item.id) },
                            modifier = Modifier.weight(1f).height(54.dp)
                        ) { Text("جبتها") }
                        OutlinedButton(
                            onClick = { onBringNeeded(item.id) },
                            modifier = Modifier.weight(1f).height(54.dp)
                        ) { Text("رجّعها ناقصة") }
                    }
                }
                else -> {
                    OutlinedButton(
                        onClick = { onBringNeeded(item.id) },
                        modifier = Modifier.fillMaxWidth().height(54.dp)
                    ) { Text("رجّعها ناقصة") }
                }
            }
            TextButton(
                onClick = { onEdit(item.id) },
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) { Text("تعديل") }
        }
    }
}

@Composable
private fun BadgeChip(text: String, background: Color, foreground: Color) {
    Surface(shape = RoundedCornerShape(50), color = background, contentColor = foreground) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun NoteCard(note: PendingNoteEntity, now: Long, zone: ZoneId, onDelete: (Long) -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFFFFF8E1),
        border = BorderStroke(1.dp, Color(0xFFE0C46C)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(note.text, style = MaterialTheme.typography.bodyLarge, color = Color(0xFF1A1A1A))
                Text(
                    ReplyFormatter.formatPast(note.createdAt, now, zone),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF4A4A4A)
                )
            }
            IconButton(onClick = { onDelete(note.id) }) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = "امسح الملاحظة",
                    tint = Color(0xFF7A1F1F)
                )
            }
        }
    }
}
