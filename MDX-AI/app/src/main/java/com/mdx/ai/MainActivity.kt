package com.mdx.ai

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.runtime.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.mdx.ai.data.*
import com.mdx.ai.ui.ChatScreen
import com.mdx.ai.ui.ChatViewModel
import com.mdx.ai.voice.MdxSpeech
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

class MainActivity : ComponentActivity() {
    private var speech: MdxSpeech? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val retrofit = Retrofit.Builder().baseUrl(BuildConfig.BASE_URL)
            .addConverterFactory(GsonConverterFactory.create()).build()
        val migration1to2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS memory_facts (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, fact TEXT NOT NULL, createdAt INTEGER NOT NULL)")
            }
        }
        val db = Room.databaseBuilder(applicationContext, ChatDatabase::class.java, "mdx-chat.db")
            .addMigrations(migration1to2).build()
        val preferences = PersonaPreferences(applicationContext)
        val repository = ChatRepository(ChatApi.create(retrofit), db.messages(), db.memory())

        setContent {
            val vm: ChatViewModel = viewModel { ChatViewModel(repository, preferences) }
            val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                if (granted) speech?.listen()
            }
            DisposableEffect(Unit) {
                speech = MdxSpeech(this@MainActivity, vm::updateInput, vm::setExternalError) { available ->
                    vm.setVoices(available.map { it.id to it.label })
                    val chosen = preferences.voiceId()
                    if (chosen.isNotBlank()) speech?.setVoice(chosen)
                }
                onDispose { speech?.release(); speech = null }
            }
            val state by vm.state.collectAsState()
            LaunchedEffect(state.selectedVoiceId) {
                if (state.selectedVoiceId.isNotBlank()) speech?.setVoice(state.selectedVoiceId)
            }
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFFFF4545), background = Color(0xFF090909), surface = Color(0xFF171717)
            )) {
                ChatScreen(vm,
                    onListen = {
                        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                            speech?.listen() else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    onSpeak = { text -> speech?.speak(text) }
                )
            }
        }
    }
    override fun onStop() { speech?.stop(); super.onStop() }
}
