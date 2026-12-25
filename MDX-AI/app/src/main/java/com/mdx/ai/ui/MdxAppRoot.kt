package com.mdx.ai.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mdx.ai.MdxViewModel

/** A backup file read and validated, waiting for the user's confirmation before replacing data. */
data class PendingRestoreInfo(
    val json: String,
    val itemCount: Int,
    val eventCount: Int,
    val reminderCount: Int,
    val noteCount: Int
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MdxAppRoot(
    vm: MdxViewModel,
    initialTab: Int,
    openMissingTick: Int,
    pendingRestore: PendingRestoreInfo?,
    onConfirmRestore: () -> Unit,
    onCancelRestore: () -> Unit,
    onMic: () -> Unit,
    onStopMic: () -> Unit,
    onShareList: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onTakePhoto: () -> Unit,
    onPickPhoto: () -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showClearConfirm by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableLongStateOf(-1L) }
    val editingItem = state.items.firstOrNull { it.id == editingId }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(openMissingTick) {
        if (openMissingTick > 0) tab = 2
    }
    LaunchedEffect(state.notice) {
        val notice = state.notice
        if (notice != null) {
            snackbar.showSnackbar(notice)
            vm.clearNotice()
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = when (tab) {
                            0 -> "MDX — عامل معي"
                            1 -> "السلة"
                            else -> "الناقص"
                        },
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = Color.White
                ),
                actions = {
                    if (tab == 0) {
                        IconButton(
                            onClick = { showClearConfirm = true },
                            enabled = state.messages.isNotEmpty()
                        ) {
                            Icon(Icons.Filled.DeleteSweep, contentDescription = "امسح الدردشة", tint = Color.White)
                        }
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Filled.Settings, contentDescription = "الإعدادات", tint = Color.White)
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White, tonalElevation = 4.dp) {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null) },
                    label = { Text("الدردشة", style = MaterialTheme.typography.labelLarge) }
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (state.basketDrafts.isNotEmpty()) {
                                    Badge { Text(state.basketDrafts.size.toString()) }
                                }
                            }
                        ) {
                            Icon(Icons.Filled.PhotoCamera, contentDescription = null)
                        }
                    },
                    label = { Text("السلة", style = MaterialTheme.typography.labelLarge) }
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (state.needed.isNotEmpty()) {
                                    Badge { Text(state.needed.size.toString()) }
                                }
                            }
                        ) {
                            Icon(Icons.Filled.ShoppingCart, contentDescription = null)
                        }
                    },
                    label = { Text("الناقص", style = MaterialTheme.typography.labelLarge) }
                )
            }
        }
    ) { padding ->
        if (tab == 0) {
            ChatScreen(
                state = state,
                onSend = { vm.send(it) },
                onMic = onMic,
                onStopMic = onStopMic,
                onConfirmDelete = { vm.confirmDelete() },
                onCancelDelete = { vm.cancelDelete() },
                modifier = Modifier.padding(padding)
            )
        } else if (tab == 1) {
            BasketScreen(
                state = state,
                onTakePhoto = onTakePhoto,
                onPickPhoto = onPickPhoto,
                onRecognize = { vm.recognizeBasketPhoto() },
                onAddDraft = { draft -> vm.addBasketDraft(draft) },
                onUpdateDraft = { originalName, draft -> vm.updateBasketDraft(originalName, draft) },
                onRemoveDraft = { name -> vm.removeBasketDraft(name) },
                onCommit = { vm.commitBasket() },
                onClear = { vm.clearBasket() },
                onUpdateReminderText = { text -> vm.updateBasketReminderText(text) },
                onUpdateNote = { note -> vm.updateBasketNote(note) },
                onSaveReminder = { triggerAt -> vm.saveBasketReminder(triggerAt) },
                modifier = Modifier.padding(padding)
            )
        } else {
            MissingScreen(
                state = state,
                onBought = { vm.markBought(it) },
                onOrdered = { vm.markOrdered(it) },
                onBringNeeded = { vm.bringNeeded(it) },
                onEdit = { editingId = it },
                onDeleteNote = { vm.deleteNote(it) },
                onShare = onShareList,
                onOpenBasket = { tab = 1 },
                modifier = Modifier.padding(padding)
            )
        }
    }

    if (showSettings) {
        SettingsDialog(
            state = state,
            vm = vm,
            onDismiss = { showSettings = false },
            onRequestNotifications = onRequestNotifications,
            onOpenNotificationSettings = onOpenNotificationSettings,
            onOpenExactAlarmSettings = onOpenExactAlarmSettings,
            onOpenBatterySettings = onOpenBatterySettings,
            onExportBackup = {
                showSettings = false
                onExportBackup()
            },
            onImportBackup = {
                showSettings = false
                onImportBackup()
            }
        )
    }

    editingItem?.let { item ->
        EditItemDialog(
            item = item,
            onDismiss = { editingId = -1L },
            onSave = { name, aliases, qty, unit, usualQty, usualUnit, supplier, priority, status ->
                editingId = -1L
                vm.saveEdit(item.id, name, aliases, qty, unit, usualQty, usualUnit, supplier, priority, status)
            },
            onDelete = {
                editingId = -1L
                vm.requestDeleteItem(item.id)
            }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("امسح الدردشة؟") },
            text = {
                Text("غير الرسائل. السلع الناقصة، السجل، التذكيرات والذاكرة الشخصية ما يتمسّوش.")
            },
            confirmButton = {
                Button(onClick = {
                    showClearConfirm = false
                    vm.clearChat()
                }) { Text("امسح") }
            },
            dismissButton = {
                OutlinedButton(onClick = { showClearConfirm = false }) { Text("لا") }
            }
        )
    }

    pendingRestore?.let { info ->
        AlertDialog(
            onDismissRequest = onCancelRestore,
            title = { Text("رجّع النسخة الاحتياطية؟") },
            text = {
                Text(
                    "هذا الملف فيه ${info.itemCount} سلعة، ${info.eventCount} حدث في السجل، " +
                        "${info.reminderCount} تذكير و${info.noteCount} ملاحظة.\n" +
                        "البيانات الحالية تتبدّل كاملة."
                )
            },
            confirmButton = {
                Button(onClick = onConfirmRestore) { Text("رجّع") }
            },
            dismissButton = {
                OutlinedButton(onClick = onCancelRestore) { Text("لا") }
            }
        )
    }
}
