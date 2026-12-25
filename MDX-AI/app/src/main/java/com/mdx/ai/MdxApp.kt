package com.mdx.ai

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.mdx.ai.data.ChatApi
import com.mdx.ai.data.ChatDatabase
import com.mdx.ai.data.ChatRepository
import com.mdx.ai.data.GoodsRepository
import com.mdx.ai.data.PersonaPreferences
import com.mdx.ai.data.VisionRepository
import com.mdx.ai.reminders.Notifications
import com.mdx.ai.reminders.ReminderScheduler
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

class MdxApp : Application() {
    lateinit var container: AppContainer
        private set
    var startupError: Throwable? = null
        private set

    override fun onCreate() {
        super.onCreate()
        installCrashHandler()
        try {
            container = AppContainer(this)
            Notifications.createChannels(this)
            runCatching { container.reminderScheduler.scheduleAllSummaries() }
        } catch (t: Throwable) {
            startupError = t
            runCatching {
                val text = t.stackTraceToString()
                java.io.File(filesDir, "last_crash.txt").writeText(text)
                java.io.File(cacheDir, "last_crash.txt").writeText(text)
            }
        }
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val text = buildString {
                    append("time=").append(System.currentTimeMillis()).append('\n')
                    append("thread=").append(thread.name).append('\n')
                    append(throwable.stackTraceToString())
                }
                java.io.File(filesDir, "last_crash.txt").writeText(text)
                java.io.File(cacheDir, "last_crash.txt").writeText(text)
            }
            previous?.uncaughtException(thread, throwable)
        }
    }
}

/** Simple manual dependency container shared by the UI and the alarm receivers. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val db: ChatDatabase = Room.databaseBuilder(appContext, ChatDatabase::class.java, ChatDatabase.NAME)
        .addMigrations(*ChatDatabase.ALL_MIGRATIONS)
        .build()

    val prefs = PersonaPreferences(appContext)

    private val baseUrl: String = run {
        val raw = prefs.serverUrl().ifBlank { BuildConfig.BASE_URL }.trim()
        val withSlash = if (raw.endsWith("/")) raw else "$raw/"
        if (withSlash.toHttpUrlOrNull() != null) withSlash else BuildConfig.BASE_URL
    }

    private val authInterceptor = Interceptor { chain ->
        val token = BuildConfig.API_TOKEN.trim()
        val request = if (token.isEmpty()) {
            chain.request()
        } else {
            chain.request().newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
        }
        chain.proceed(request)
    }

    // Short timeouts: the worker is standing in a market with unstable internet.
    private val okHttp = OkHttpClient.Builder()
        .addInterceptor(authInterceptor)
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()

    private val retrofit = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(okHttp)
        .addConverterFactory(GsonConverterFactory.create())
        .build()

    val chatApi: ChatApi = ChatApi.create(retrofit)
    val chatRepository = ChatRepository(chatApi, db.messages(), db.memory())
    val goodsRepository = GoodsRepository(db)
    val reminderScheduler = ReminderScheduler(appContext, prefs, goodsRepository)

    // Vision calls carry photos (base64) and need longer timeouts.
    private val visionOkHttp = OkHttpClient.Builder()
        .addInterceptor(authInterceptor)
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    private val visionRetrofit = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(visionOkHttp)
        .addConverterFactory(GsonConverterFactory.create())
        .build()

    val visionApi: ChatApi = ChatApi.create(visionRetrofit)
    val visionRepository = VisionRepository(visionApi)
}
