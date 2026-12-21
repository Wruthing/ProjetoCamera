package br.com.projetocamera.studio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.net.Uri
import br.com.projetocamera.ui.AppJson
import br.com.projetocamera.ui.ErrorLog
import br.com.projetocamera.ui.QueueFile
import br.com.projetocamera.ui.luts.LutRepo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

sealed interface JobState {
    data object Waiting : JobState
    data class Running(val progress: Float, val message: String) : JobState
    data class Done(val result: ExportResult) : JobState
    data class Failed(val message: String) : JobState
    data object Cancelled : JobState
}

data class ExportJob(val id: Long, val info: MediaInfo, val settings: ExportSettings, val state: JobState = JobState.Waiting)

/** What fila.json keeps of a video job (P1.7): the source and the settings; MediaInfo is read again. */
@kotlinx.serialization.Serializable
data class VideoRecord(val uri: String, val name: String, val settings: ExportSettings)

/** Process-wide export queue observed by the UI; executed serially by [ExportService]. */
object ExportQueue {
    private val ids = AtomicLong(1)
    private val _jobs = MutableStateFlow<List<ExportJob>>(emptyList())
    val jobs: StateFlow<List<ExportJob>> = _jobs
    @Volatile internal var current: CancelToken? = null
    @Volatile internal var currentId: Long = -1

    /** The foreground service type mediaProcessing exists only on Android 15+ (API 35). */
    @get:androidx.annotation.ChecksSdkIntAtLeast(api = 35)
    val supported get() = Build.VERSION.SDK_INT >= 35

    fun enqueue(ctx: Context, items: List<Pair<MediaInfo, ExportSettings>>) {
        QueueFile.init(ctx)
        val st: JobState = if (supported) JobState.Waiting else JobState.Failed(ctx.getString(R.string.exp_needs_android15))
        _jobs.update { it + items.map { (i, s) -> ExportJob(ids.getAndIncrement(), i, s, st) } }
        persist()
        if (supported) ctx.startForegroundService(Intent(ctx, ExportService::class.java))
    }

    /** Saves the Waiting/Running jobs to fila.json (only when that set changes). */
    private fun persist() {
        val recs = _jobs.value.filter { it.state is JobState.Waiting || it.state is JobState.Running }
            .map { AppJson.encodeToString(VideoRecord.serializer(), VideoRecord(it.info.uri.toString(), it.info.name, it.settings)) }
        QueueFile.save(SECTION, recs)
    }

    /** Jobs left in fila.json by a process that died; they come back as Waiting (call off the main thread). */
    fun resume(ctx: Context): Int {
        QueueFile.init(ctx)
        val items = QueueFile.pending(SECTION).mapNotNull { s ->
            runCatching {
                val r = AppJson.decodeFromString(VideoRecord.serializer(), s)
                MediaInfo.read(ctx, Uri.parse(r.uri)) to r.settings.copy(stack = LutRepo.steps(r.settings.stackEntries))
            }.onFailure { ErrorLog.record("fila.videos", it) }.getOrNull()
        }
        QueueFile.save(SECTION, emptyList())
        if (items.isNotEmpty()) enqueue(ctx, items)
        return items.size
    }

    const val SECTION = "videos"

    fun cancel(id: Long) {
        if (id == currentId) current?.cancelled = true
        set(id) { if (it is JobState.Waiting) JobState.Cancelled else it }
    }

    fun cancelAll() { _jobs.value.forEach { cancel(it.id) } }

    fun clearFinished() { _jobs.update { l -> l.filter { it.state is JobState.Waiting || it.state is JobState.Running } }; persist() }

    internal fun next(): ExportJob? = _jobs.value.firstOrNull { it.state is JobState.Waiting }

    internal fun set(id: Long, f: (JobState) -> JobState) {
        _jobs.update { l -> l.map { if (it.id == id) it.copy(state = f(it.state)) else it } }
        persist()
    }
}

/**
 * Foreground service (type mediaProcessing, Android 15+) that runs the export queue on its own
 * thread. Thermal: warns at MODERATE, the Transcoder pauses at SEVERE. Android limits
 * mediaProcessing to 6 h per 24 h: [onTimeout] cancels the running job cleanly.
 */
class ExportService : Service() {
    private var worker: Thread? = null
    private lateinit var nm: NotificationManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.svc_channel), NotificationManager.IMPORTANCE_LOW))
        }
    }

    @androidx.annotation.RequiresApi(35)
    private fun startFg() {
        startForeground(NOTIF_ID, notification(getString(R.string.svc_preparing), 0f), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT < 35) { stopSelf(); return START_NOT_STICKY }
        startFg()
        if (worker?.isAlive != true) {
            worker = Thread({ loop() }, "Export").apply { priority = Thread.NORM_PRIORITY + 1; start() }
        }
        return START_NOT_STICKY
    }

    private fun loop() {
        val pm = getSystemService(PowerManager::class.java)
        val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ProjetoCamera:export")
        wl.acquire(6 * 60 * 60 * 1000L)
        var done = 0; var failed = 0
        val finished = ArrayList<Pair<String, ExportResult>>()
        try {
            while (true) {
                val job = ExportQueue.next() ?: break
                val token = CancelToken()
                val t = Transcoder(applicationContext, token)
                ExportQueue.current = token; ExportQueue.currentId = job.id
                ExportQueue.set(job.id) { JobState.Running(0f, getString(R.string.tc_starting)) }
                var lastNotif = 0L
                try {
                    val r = t.run(job.info, job.settings) { p, msg ->
                        ExportQueue.set(job.id) { JobState.Running(p, msg) }
                        val now = System.currentTimeMillis()
                        if (now - lastNotif > 1000) {
                            lastNotif = now
                            val hot = pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE
                            nm.notify(NOTIF_ID, notification("${job.info.name}: $msg" + if (hot) " · " + getString(R.string.svc_hot) else "", p))
                        }
                    }
                    ExportQueue.set(job.id) { JobState.Done(r) }
                    finished += "${job.info.name} · ${br.com.projetocamera.color.LookCatalog.byId(job.settings.lookId).nome}" to r
                    done++
                } catch (_: ExportCancelled) {
                    ExportQueue.set(job.id) { JobState.Cancelled }
                } catch (e: Throwable) {
                    val msg = e.message ?: e.javaClass.simpleName
                    val nice = if ("ENOSPC" in msg || "No space left" in msg) getString(R.string.tc_no_space) else msg
                    ErrorLog.record("export ${job.info.name}", e)
                    ExportQueue.set(job.id) { JobState.Failed(nice) }
                    failed++
                } finally {
                    ExportQueue.current = null; ExportQueue.currentId = -1
                }
            }
        } finally {
            if (wl.isHeld) wl.release()
            stopForeground(STOP_FOREGROUND_REMOVE)
            if (done + failed > 0) {
                val body = resources.getQuantityString(R.plurals.svc_done_body, done, done) + if (failed > 0) " · " + resources.getQuantityString(R.plurals.svc_done_failed, failed, failed) else ""
                val b = Notification.Builder(this, CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle(getString(R.string.svc_done_title))
                    .setContentText(body)
                    .setContentIntent(openApp(gallery = true))
                    .setAutoCancel(true)
                // one video: open / share it; a batch: a summary with each name and look (P3.4)
                if (finished.size == 1) {
                    val uri = finished[0].second.uri
                    val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    val send = Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    b.addAction(Notification.Action.Builder(null, getString(R.string.svc_open), PendingIntent.getActivity(this, 1, view, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build())
                    b.addAction(Notification.Action.Builder(null, getString(R.string.svc_share), PendingIntent.getActivity(this, 2, send, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build())
                } else if (finished.size > 1) {
                    b.setStyle(Notification.InboxStyle().also { st -> finished.take(6).forEach { st.addLine(it.first) } }.setSummaryText(body))
                }
                openApp(gallery = true)?.let { b.addAction(Notification.Action.Builder(null, getString(R.string.svc_gallery), it).build()) }
                nm.notify(NOTIF_DONE_ID, b.build())
            }
            stopSelf()
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        ExportQueue.cancelAll()
        stopSelf()
    }

    private fun openApp(gallery: Boolean = false): PendingIntent? = packageManager.getLaunchIntentForPackage(packageName)?.let {
        if (gallery) it.putExtra(br.com.projetocamera.ui.Incoming.EXTRA_TAB, br.com.projetocamera.ui.Incoming.TAB_GALLERY)
        PendingIntent.getActivity(this, if (gallery) 3 else 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun notification(text: String, progress: Float): Notification =
        Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(getString(R.string.svc_exporting))
            .setContentText(text)
            .setProgress(1000, (progress * 1000).toInt(), progress <= 0f)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp())
            .build()

    companion object {
        const val CHANNEL = "trabalho"
        const val NOTIF_ID = 41
        const val NOTIF_DONE_ID = 42
    }
}
