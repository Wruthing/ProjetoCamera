package br.com.projetocamera.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import br.com.projetocamera.ui.ErrorLog
import br.com.projetocamera.ui.JsonStore
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class AppPrefs(val dynamicColor: Boolean = false, val probeOffered: Boolean = false, val tutorialDone: Boolean = false)

class App : Application() {
    lateinit var prefs: JsonStore<AppPrefs>
        private set

    override fun onCreate() {
        super.onCreate()
        ErrorLog.init(this)
        CrashReporter.install(this)
        br.com.projetocamera.ui.luts.LutRepo.init(this)
        br.com.projetocamera.gallery.MediaRegistry.init(this)
        prefs = JsonStore(File(filesDir, "app.json"), AppPrefs.serializer(), AppPrefs())
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_WORK, getString(br.com.projetocamera.studio.R.string.svc_channel), NotificationManager.IMPORTANCE_LOW))
    }

    companion object { const val CHANNEL_WORK = "trabalho" }
}
