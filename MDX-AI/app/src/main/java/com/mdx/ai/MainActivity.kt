package com.mdx.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.mdx.ai.reminders.Notifications
import com.mdx.ai.ui.MdxAppRoot
import com.mdx.ai.ui.MdxTheme
import com.mdx.ai.ui.PendingRestoreInfo
import com.mdx.ai.voice.MdxSpeech
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val vm: MdxViewModel by viewModels()
    private lateinit var speech: MdxSpeech
    private val openMissingTick = mutableIntStateOf(0)
    private var pendingRestore by mutableStateOf<PendingRestoreInfo?>(null)

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            speech.listen()
        } else {
            vm.setListening(false)
            toast("لازم إذن الميكرو باش تهدر.")
        }
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) toast("الإشعارات مفعّلة.") else toast("ما عندكش إشعارات. تقدر تفتحهم من الإعدادات.")
    }

    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) exportTo(uri)
    }

    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importFrom(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        speech = MdxSpeech(
            context = this,
            onText = { text -> vm.send(text, fromVoice = true) },
            onError = { message ->
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                vm.setListening(false)
            },
            onVoices = { },
            onListeningChanged = { listening -> vm.setListening(listening) }
        )

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.speech.collect { reply ->
                    if (vm.state.value.voiceEnabled) speech.speak(reply)
                }
            }
        }

        setContent {
            MdxTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    val startTab = remember {
                        if (intent?.getStringExtra(Notifications.EXTRA_OPEN_TAB) == "missing") 1 else 0
                    }
                    MdxAppRoot(
                        vm = vm,
                        initialTab = startTab,
                        openMissingTick = openMissingTick.intValue,
                        pendingRestore = pendingRestore,
                        onConfirmRestore = { confirmRestore() },
                        onCancelRestore = { pendingRestore = null },
                        onMic = { onMicPressed() },
                        onStopMic = { speech.stopListening() },
                        onShareList = { shareList() },
                        onRequestNotifications = { requestNotifications() },
                        onOpenNotificationSettings = { openNotificationSettings() },
                        onOpenExactAlarmSettings = { openExactAlarmSettings() },
                        onOpenBatterySettings = { openBatterySettings() },
                        onExportBackup = { exportLauncher.launch("mdx-backup-${backupStamp()}.json") },
                        onImportBackup = { importLauncher.launch(arrayOf("*/*")) }
                    )
                    LaunchedEffect(Unit) { maybeAskNotificationsOnce() }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Re-arms daily summaries: picks up exact-alarm permission granted while the app was in settings.
        lifecycleScope.launch {
            runCatching { (application as MdxApp).container.reminderScheduler.scheduleAllSummaries() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getStringExtra(Notifications.EXTRA_OPEN_TAB) == "missing") {
            openMissingTick.intValue = openMissingTick.intValue + 1
        }
    }

    override fun onStop() {
        super.onStop()
        speech.stopListening()
    }

    override fun onDestroy() {
        super.onDestroy()
        speech.release()
    }

    // --------------------------------------------------------------- voice

    private fun onMicPressed() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            speech.listen()
        } else {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // -------------------------------------------------------------- sharing

    private fun shareList() {
        val text = vm.shareText()
        if (text.isBlank()) return
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching { startActivity(Intent.createChooser(send, "شارك القائمة مع المورد")) }
            .onFailure { toast("ما لقيتش تطبيق باش يشارك.") }
    }

    // ----------------------------------------------------------- permissions

    private fun maybeAskNotificationsOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (vm.notificationAsked()) return
        vm.markNotificationAsked()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openNotificationSettings()
        }
    }

    private fun openNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        runCatching { startActivity(intent) }.onFailure {
            openAppDetails()
        }
    }

    private fun openExactAlarmSettings() {
        val intent = (application as MdxApp).container.reminderScheduler.exactAlarmSettingsIntent()
        if (intent == null) {
            toast("المنبهات الدقيقة ماشي محتاجة إذن في نسخة الأندرويد تاعك.")
            return
        }
        runCatching { startActivity(intent) }.onFailure { toast("ما قدرتش نفتح الإعدادات.") }
    }

    private fun openBatterySettings() {
        toast("اختار MDX من القائمة وخلّيه بلا قيود.")
        runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            .onFailure { openAppDetails() }
    }

    private fun openAppDetails() {
        runCatching {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            )
        }.onFailure { toast("ما قدرتش نفتح الإعدادات.") }
    }

    // ------------------------------------------------------ backup / restore

    private fun backupStamp(): String = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())

    private fun exportTo(uri: Uri) {
        lifecycleScope.launch {
            try {
                val json = vm.buildBackup()
                withContext(Dispatchers.IO) {
                    val stream = contentResolver.openOutputStream(uri, "wt")
                        ?: throw IllegalStateException("ما قدرتش نفتح الملف.")
                    stream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                }
                toast("تصايفت النسخة الاحتياطية.")
            } catch (_: Exception) {
                toast("ما قدرتش نصدّر النسخة.")
            }
        }
    }

    private fun importFrom(uri: Uri) {
        lifecycleScope.launch {
            try {
                val json = withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                }
                if (json.isNullOrBlank()) {
                    toast("الملف خاوي ولا ما قدرتش نقراه.")
                    return@launch
                }
                if (json.length > 20_000_000) {
                    toast("الملف كبير بزاف.")
                    return@launch
                }
                val decoded = withContext(Dispatchers.Default) { vm.decodeBackup(json) }
                decoded.onSuccess { backup ->
                    pendingRestore = PendingRestoreInfo(
                        json = json,
                        itemCount = backup.items.size,
                        eventCount = backup.events.size,
                        reminderCount = backup.reminders.size,
                        noteCount = backup.notes.size
                    )
                }.onFailure { error ->
                    toast(error.message ?: "الملف ماشي نسخة احتياطية صالحة.")
                }
            } catch (_: Exception) {
                toast("ما قدرتش نقرا الملف.")
            }
        }
    }

    private fun confirmRestore() {
        val info = pendingRestore ?: return
        pendingRestore = null
        lifecycleScope.launch {
            val result = vm.restoreBackup(info.json)
            result.onSuccess { r ->
                toast("رجّعت: ${r.items} سلعة، ${r.events} حدث، ${r.reminders} تذكير، ${r.notes} ملاحظة.")
            }.onFailure { error ->
                toast(error.message ?: "ما قدرتش نرجّع النسخة.")
            }
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}
