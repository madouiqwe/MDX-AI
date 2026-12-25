package com.mdx.ai.ui

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mdx.ai.MdxUiState
import com.mdx.ai.MdxViewModel
import com.mdx.ai.data.ItemEntity
import com.mdx.ai.data.ItemStatus
import com.mdx.ai.domain.Numbers
import com.mdx.ai.parseQuantityInput

// ---------------------------------------------------------------- edit item

@Composable
fun EditItemDialog(
    item: ItemEntity,
    onDismiss: () -> Unit,
    onSave: (
        name: String, aliases: String, quantity: Double?, unit: String,
        usualQuantity: Double?, usualUnit: String, supplier: String?, priority: Int, status: String
    ) -> Unit,
    onDelete: () -> Unit
) {
    var name by remember(item.id) { mutableStateOf(item.name) }
    var qtyText by remember(item.id) { mutableStateOf(Numbers.format(item.quantity)) }
    var unit by remember(item.id) { mutableStateOf(item.unit) }
    var usualQtyText by remember(item.id) { mutableStateOf(Numbers.format(item.usualQuantity)) }
    var usualUnit by remember(item.id) { mutableStateOf(item.usualUnit) }
    var supplier by remember(item.id) { mutableStateOf(item.supplier.orEmpty()) }
    var aliases by remember(item.id) { mutableStateOf(item.aliases) }
    var priority by remember(item.id) { mutableStateOf(item.priority > 0) }
    var status by remember(item.id) { mutableStateOf(item.status) }
    var error by remember(item.id) { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("تعديل السلعة", style = MaterialTheme.typography.titleLarge)

                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(200) },
                    label = { Text("الاسم") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodyLarge
                )

                Text("الحالة", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(ItemStatus.NEEDED to "ناقص", ItemStatus.ORDERED to "طلبتها", ItemStatus.AVAILABLE to "متوفر")
                        .forEach { (value, label) ->
                            ChoiceToggle(
                                text = label,
                                selected = status == value,
                                onClick = { status = value },
                                modifier = Modifier.weight(1f)
                            )
                        }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = it.take(12) },
                        label = { Text("الكمية") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                        textStyle = MaterialTheme.typography.bodyLarge
                    )
                    OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it.take(30) },
                        label = { Text("الوحدة") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        textStyle = MaterialTheme.typography.bodyLarge
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = usualQtyText,
                        onValueChange = { usualQtyText = it.take(12) },
                        label = { Text("الكمية المعتادة") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                        textStyle = MaterialTheme.typography.bodyLarge
                    )
                    OutlinedTextField(
                        value = usualUnit,
                        onValueChange = { usualUnit = it.take(30) },
                        label = { Text("وحدة المعتادة") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        textStyle = MaterialTheme.typography.bodyLarge
                    )
                }

                OutlinedTextField(
                    value = supplier,
                    onValueChange = { supplier = it.take(120) },
                    label = { Text("المورد (اختياري)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodyLarge
                )

                OutlinedTextField(
                    value = aliases,
                    onValueChange = { aliases = it.take(600) },
                    label = { Text("أسماء أخرى (سطر لكل اسم)") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    textStyle = MaterialTheme.typography.bodyLarge
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("مستعجلة", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "تظهر في أول القائمة وفي الإشعارات",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = priority, onCheckedChange = { priority = it })
                }

                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val cleanName = name.trim()
                            if (cleanName.isEmpty()) {
                                error = "الاسم خاصو يكون."
                                return@Button
                            }
                            val qty = parseQuantityInput(qtyText)
                            if (qtyText.isNotBlank() && (qty == null || qty < 0.0)) {
                                error = "الكمية ماشي صحيحة."
                                return@Button
                            }
                            val usualQty = parseQuantityInput(usualQtyText)
                            if (usualQtyText.isNotBlank() && (usualQty == null || usualQty < 0.0)) {
                                error = "الكمية المعتادة ماشي صحيحة."
                                return@Button
                            }
                            onSave(
                                cleanName, aliases, qty, unit, usualQty, usualUnit,
                                supplier, if (priority) 1 else 0, status
                            )
                        },
                        modifier = Modifier.weight(1f).height(54.dp)
                    ) { Text("حفظ") }
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f).height(54.dp)
                    ) { Text("إلغاء") }
                }

                HorizontalDivider()

                TextButton(
                    onClick = onDelete,
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Text("نحّي السلعة من القائمة", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

// ----------------------------------------------------------------- settings

@Composable
fun SettingsDialog(
    state: MdxUiState,
    vm: MdxViewModel,
    onDismiss: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit
) {
    val context = LocalContext.current
    var permTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) permTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val notificationsEnabled = remember(permTick) { NotificationManagerCompat.from(context).areNotificationsEnabled() }
    val exactAllowed = remember(permTick) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
        } else true
    }
    var factInput by rememberSaveable { mutableStateOf("") }
    var serverUrl by rememberSaveable { mutableStateOf(vm.serverUrl()) }
    var serverToken by rememberSaveable { mutableStateOf(vm.serverToken()) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .heightIn(max = 680.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("الإعدادات", style = MaterialTheme.typography.titleLarge)

                // ---- daily reminders
                Text("التذكيرات اليومية", style = MaterialTheme.typography.titleMedium)
                Text(
                    "ملخص تلقائي بالسلع الناقصة، يخدم حتى بلا إنترنت.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                state.summarySlots.forEach { slot ->
                    var timeText by remember(slot.slot, slot.time) { mutableStateOf(slot.time) }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(slot.label, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "فكّرك بالنواقص على ${slot.time}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = slot.enabled,
                                    onCheckedChange = { vm.setSummaryEnabled(slot.slot, it) }
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = timeText,
                                    onValueChange = { timeText = it.take(5) },
                                    enabled = slot.enabled,
                                    label = { Text("الوقت (HH:mm)") },
                                    singleLine = true,
                                    modifier = Modifier.width(170.dp),
                                    textStyle = MaterialTheme.typography.bodyLarge
                                )
                                OutlinedButton(
                                    onClick = { vm.setSummaryTime(slot.slot, timeText) },
                                    enabled = slot.enabled
                                ) { Text("طبّق") }
                            }
                        }
                    }
                }

                HorizontalDivider()

                // ---- permissions / alarms
                Text("الإشعارات والمنبهات", style = MaterialTheme.typography.titleMedium)
                if (!notificationsEnabled) {
                    Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) onRequestNotifications()
                            else onOpenNotificationSettings()
                        },
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) { Text("اسمح بالإشعارات") }
                } else {
                    Text(
                        "الإشعارات مفعّلة ✓",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
                if (!exactAllowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    OutlinedButton(
                        onClick = onOpenExactAlarmSettings,
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) { Text("اسمح بالمنبهات الدقيقة") }
                    Text(
                        "بلا هذا الإذن التذكيرات تجي متأخرة شوية.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = onOpenBatterySettings,
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) { Text("خلّي التطبيق ما يتقتلش في الخلفية") }
                OutlinedButton(
                    onClick = onOpenNotificationSettings,
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) { Text("إعدادات الإشعارات في النظام") }

                HorizontalDivider()

                // ---- voice
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("جاوب بالصوت", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "يقرا الجواب بعد ما تهدر في الميكرو",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = state.voiceEnabled, onCheckedChange = { vm.setVoiceEnabled(it) })
                }

                HorizontalDivider()

                // ---- personal memory
                Text("الذاكرة الشخصية (اختيارية)", style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (state.memoryConsent) "مفعّلة" else "مطفيّة",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            if (state.memoryConsent) "الجمل اللي تزيدها تحت يتصيفطو مع الأسئلة العامة برك."
                            else "ما يتصيفطش حتى شي معلومة شخصية للسيرفر. ذاكرة السلع خدامة ديما.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.memoryConsent,
                        onCheckedChange = { vm.setMemoryConsent(it) }
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = factInput,
                        onValueChange = { factInput = it.take(300) },
                        placeholder = { Text("مثلا: نخدم في سوبريمارشي") },
                        modifier = Modifier.weight(1f),
                        textStyle = MaterialTheme.typography.bodyLarge,
                        maxLines = 3
                    )
                    Button(
                        onClick = {
                            vm.addFact(factInput)
                            factInput = ""
                        },
                        enabled = factInput.trim().length >= 2,
                        modifier = Modifier.height(56.dp)
                    ) { Text("زيد") }
                }
                state.facts.forEach { fact ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            fact.fact,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { vm.deleteFact(fact.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "امسح الجملة")
                        }
                    }
                }
                if (state.facts.isNotEmpty()) {
                    TextButton(onClick = { vm.clearFacts() }) {
                        Text("امسح الذاكرة الشخصية كاملة", color = MaterialTheme.colorScheme.error)
                    }
                }

                HorizontalDivider()

                // ---- server
                Text("السيرفر (اختياري)", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it.take(200) },
                    label = { Text("العنوان") },
                    placeholder = { Text("192.168.1.20:8080") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = serverToken,
                    onValueChange = { serverToken = it.take(200) },
                    label = { Text("الرمز السري (MDX_TOKEN)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = { vm.setServer(serverUrl, serverToken) },
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) { Text("سجّل") }

                HorizontalDivider()

                // ---- backup / restore
                Text("النسخ الاحتياطي", style = MaterialTheme.typography.titleMedium)
                Text(
                    "ملف على تليفونك فيه السلع، السجل، التذكيرات والملاحظات. الاسترجاع يبدّل البيانات الحالية.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onExportBackup,
                        modifier = Modifier.weight(1f).height(54.dp)
                    ) { Text("صدّر نسخة") }
                    OutlinedButton(
                        onClick = onImportBackup,
                        modifier = Modifier.weight(1f).height(54.dp)
                    ) { Text("رجّع من نسخة") }
                }

                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().height(56.dp)
                ) { Text("وانا") }
            }
        }
    }
}

@Composable
fun ChoiceToggle(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        contentColor = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.5.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
        modifier = modifier.height(50.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}
