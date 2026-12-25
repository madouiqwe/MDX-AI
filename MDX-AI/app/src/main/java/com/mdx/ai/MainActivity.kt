package com.mdx.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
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
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.mdx.ai.reminders.Notifications
import com.mdx.ai.ui.MdxAppRoot
import com.mdx.ai.ui.MdxTheme
import com.mdx.ai.ui.PendingRestoreInfo
import com.mdx.ai.vision.BasketImages
import com.mdx.ai.voice.MdxSpeech
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val vm: MdxViewModel by viewModels()
    private var speech: MdxSpeech? = null
    private val openMissingTick = mutableIntStateOf(0)
    private var pendingRestore by mutableStateOf<PendingRestoreInfo?>(null)

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            speech?.listen()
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

    private val takePictureLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        // With an input Uri the contract returns whether the photo was taken; the file was written by the camera.
        if (taken) {
            pendingBasketPhotoPath?.let { path ->
                vm.onBasketPhoto(path)
                pendingBasketPhotoPath = null
            }
        }
    }

    private val pickImageLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) pickGalleryPhoto(uri)
    }

    private var pendingBasketPhotoPath: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val app = application as? MdxApp
            val startupError = app?.startupError
            if (startupError != null) {
                val text = startupError.stackTraceToString()
                val crashFile = java.io.File(filesDir, "last_crash.txt")
                runCatching { crashFile.writeText(text) }
                showCrashScreen(crashFile, text)
                return
            }
            val crashFile = java.io.File(filesDir, "last_crash.txt")
            if (crashFile.exists() && crashFile.length() > 0) {
                val crashText = runCatching { crashFile.readText() }.getOrDefault("(تعذر قراءة crash.txt)")
                showCrashScreen(crashFile, crashText)
                return
            }

            speech = runCatching {
                MdxSpeech(
                    context = this,
                    onText = { text -> vm.send(text, fromVoice = true) },
                    onError = { message ->
                        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                        vm.setListening(false)
                    },
                    onVoices = { },
                    onListeningChanged = { listening -> vm.setListening(listening) }
                )
            }.getOrNull()

            lifecycleScope.launch {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    vm.speech.collect { reply ->
                        if (vm.state.value.voiceEnabled) speech?.speak(reply)
                    }
                }
            }

            setContent {
                MdxTheme {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        val startTab = remember {
                            if (intent?.getStringExtra(Notifications.EXTRA_OPEN_TAB) == "missing") 2 else 0
                        }
                        MdxAppRoot(
                            vm = vm,
                            initialTab = startTab,
                            openMissingTick = openMissingTick.intValue,
                            pendingRestore = pendingRestore,
                            onConfirmRestore = { confirmRestore() },
                            onCancelRestore = { pendingRestore = null },
                            onMic = { onMicPressed() },
                            onStopMic = { speech?.stopListening() },
                            onShareList = { shareList() },
                            onRequestNotifications = { requestNotifications() },
                            onOpenNotificationSettings = { openNotificationSettings() },
                            onOpenExactAlarmSettings = { openExactAlarmSettings() },
                            onOpenBatterySettings = { openBatterySettings() },
                            onExportBackup = { exportLauncher.launch("mdx-backup-${backupStamp()}.json") },
                            onImportBackup = { importLauncher.launch(arrayOf("*/*")) },
                            onTakePhoto = ::takeBasketPhoto,
                            onPickPhoto = ::openGalleryPicker
                        )
                        LaunchedEffect(Unit) { maybeAskNotificationsOnce() }
                    }
                }
            }
        } catch (t: Throwable) {
            val text = runCatching { t.stackTraceToString() }.getOrDefault(t.toString())
            runCatching { java.io.File(filesDir, "last_crash.txt").writeText(text) }
            showCrashScreen(java.io.File(filesDir, "last_crash.txt"), text)
        }
    }

    private fun showCrashScreen(file: java.io.File, text: String) {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val copy = Button(this).apply {
            this.text = "انسخ/شارك الخطأ وجرّب تفتح"
            setOnClickListener {
                runCatching {
                    val cm = getSystemService(android.content.ClipboardManager::class.java)
                    cm?.setPrimaryClip(android.content.ClipData.newPlainText("mdx-crash", text))
                    Toast.makeText(this@MainActivity, "تنسخ.", Toast.LENGTH_SHORT).show()
                }
                runCatching { file.delete() }
                runCatching {
                    val i = Intent(this@MainActivity, MainActivity::class.java)
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    startActivity(i)
                }
            }
        }
        val tv = TextView(this).apply {
            this.text = "وقع خلل وقت فتح التطبيق. انسخ هذا النص وابعثه.\n\n$text\n\n(الملف: ${file.absolutePath})"
            textSize = 13f
            setTextIsSelectable(true)
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        val scroll = ScrollView(this).apply { addView(tv) }
        root.addView(copy)
        root.addView(scroll)
        setContentView(root)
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
        speech?.stopListening()
    }

    override fun onDestroy() {
        super.onDestroy()
        speech?.release()
    }

    // --------------------------------------------------------------- voice

    private fun onMicPressed() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            speech?.listen()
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

    // ------------------------------------------------------------- photo basket

    private fun takeBasketPhoto() {
        val name = "basket_capture_${System.currentTimeMillis()}.jpg"
        val file = File(cacheDir, "captures/$name")
        file.parentFile?.mkdirs()
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        pendingBasketPhotoPath = file.absolutePath
        takePictureLauncher.launch(uri)
    }

    private fun openGalleryPicker() {
        pickImageLauncher.launch("image/*")
    }

    private fun pickGalleryPhoto(uri: Uri) {
        val path = copyGalleryImage(uri) ?: return
        vm.onBasketPhoto(path)
    }

    private fun copyGalleryImage(uri: Uri): String? {
        return try {
            val bitmap = BasketImages.prepare(uri, contentResolver) ?: return null
            val bytes = BasketImages.compress(bitmap)
            val name = "basket_gallery_${System.currentTimeMillis()}.jpg"
            val file = File(cacheDir, "captures/$name")
            file.parentFile?.mkdirs()
            file.outputStream().use { it.write(bytes) }
            file.absolutePath
        } catch (_: Exception) {
            null
        }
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
