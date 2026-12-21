package br.com.projetocamera.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import br.com.projetocamera.ui.ErrorLog
import br.com.projetocamera.ui.Io
import br.com.projetocamera.ui.JsonStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class AppPrefs(val dynamicColor: Boolean = false, val probeOffered: Boolean = false, val tutorialDone: Boolean = false)

class App : Application() {
    lateinit var prefs: JsonStore<AppPrefs>
        private set

    /** Completes when the files below were read on a background thread (P1.6). MainActivity waits behind the splash. */
    val ready = CompletableDeferred<Unit>()

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) StrictModeLog.install()
        CrashReporter.install(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_WORK, getString(br.com.projetocamera.studio.R.string.svc_channel), NotificationManager.IMPORTANCE_LOW))
        // no disk on the main thread: the index files and the preferences are read here, off it
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching {
                ErrorLog.init(this@App)
                val dir = Io.filesDir(this@App)
                Io.preload(this@App, "estudio.json", "revelar.json", "galeria_prefs.json", "predefinicoes_fotos.json", "predefinicoes_video.json")
                br.com.projetocamera.ui.luts.LutRepo.init(this@App)
                br.com.projetocamera.gallery.MediaRegistry.init(this@App)
                br.com.projetocamera.ui.QueueFile.init(this@App)
                prefs = JsonStore(File(dir, "app.json"), AppPrefs.serializer(), AppPrefs())
            }.onFailure { e ->
                if (!::prefs.isInitialized) prefs = JsonStore(File(filesDir, "app.json"), AppPrefs.serializer(), AppPrefs())
                ErrorLog.record("app.init", e)
            }
            ready.complete(Unit)
        }
    }

    /** For tests and services that start without the activity. */
    fun awaitReady() = runBlocking { ready.await() }

    /** Frees caches that can be rebuilt (gallery thumbnails, LUT thumbnails and parsed cubes, photo extras), P1.5. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        br.com.projetocamera.ui.MemoryPressure.dispatch(level)
    }

    companion object { const val CHANNEL_WORK = "trabalho" }
}
