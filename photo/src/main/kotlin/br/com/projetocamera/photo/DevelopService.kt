package br.com.projetocamera.photo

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
import br.com.projetocamera.ui.QueueFile
import br.com.projetocamera.ui.ErrorLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

sealed interface DevState {
    data object Waiting : DevState
    data class Running(val progress: Float, val message: String) : DevState
    data class Done(val result: DevelopResult) : DevState
    data class Failed(val message: String) : DevState
}

data class DevJob(val id: Long, val job: DevelopJob, val name: String, val state: DevState = DevState.Waiting)

/** What fila.json keeps of a photo job (P1.7). */
@kotlinx.serialization.Serializable
data class PhotoRecord(
    val source: String, val name: String, val settings: DevelopSettings, val groupId: String,
    val sourceIsOurs: Boolean = false, val baseName: String? = null, val lens: String? = null,
    val captureExtra: br.com.projetocamera.gallery.ItemMeta? = null,
)

/** Photo development queue (N4): runs in a mediaProcessing foreground service. */
object PhotoQueue {
    private val ids = AtomicLong(1)
    private val _jobs = MutableStateFlow<List<DevJob>>(emptyList())
    val jobs: StateFlow<List<DevJob>> = _jobs
    @Volatile internal var current: PhotoCancel? = null

    const val SECTION = "fotos"

    fun enqueue(ctx: Context, job: DevelopJob, name: String) {
        QueueFile.init(ctx)
        _jobs.update { it + DevJob(ids.getAndIncrement(), job, name) }
        persist()
        if (Build.VERSION.SDK_INT >= 35) ctx.startForegroundService(Intent(ctx, DevelopService::class.java))
        else Thread { runAll(ctx.applicationContext) }.start()
    }

    fun clearFinished() { _jobs.update { l -> l.filter { it.state is DevState.Waiting || it.state is DevState.Running } }; persist() }

    /** Cancels the running export and every waiting one. */
    fun cancelAll(ctx: Context) {
        current?.cancelled = true
        _jobs.update { l -> l.map { if (it.state is DevState.Waiting) it.copy(state = DevState.Failed(ctx.getString(R.string.dev_cancelled))) else it } }
        persist()
    }

    private fun persist() {
        val recs = _jobs.value.filter { it.state is DevState.Waiting || it.state is DevState.Running }.map {
            val j = it.job
            AppJson.encodeToString(PhotoRecord.serializer(), PhotoRecord(j.source.toString(), it.name, j.settings, j.groupId, j.sourceIsOurs, j.baseName, j.lens, j.captureExtra))
        }
        QueueFile.save(SECTION, recs)
    }

    /** Jobs left in fila.json by a process that died; they come back as Waiting. */
    fun resume(ctx: Context): Int {
        QueueFile.init(ctx)
        val recs = QueueFile.pending(SECTION).mapNotNull { s ->
            runCatching { AppJson.decodeFromString(PhotoRecord.serializer(), s) }.onFailure { ErrorLog.record("fila.fotos", it) }.getOrNull()
        }
        QueueFile.save(SECTION, emptyList())
        for (r in recs) enqueue(ctx, DevelopJob(Uri.parse(r.source), r.settings, r.groupId, r.sourceIsOurs, r.baseName, r.lens, r.captureExtra), r.name)
        return recs.size
    }

    internal fun next() = _jobs.value.firstOrNull { it.state is DevState.Waiting }
    internal fun set(id: Long, s: DevState) {
        _jobs.update { l -> l.map { if (it.id == id) it.copy(state = s) else it } }
        persist()
    }

    /** Runs every waiting job on the calling thread. */
    internal fun runAll(ctx: Context, notify: (String, Float) -> Unit = { _, _ -> }): Pair<Int, Int> {
        var ok = 0; var failed = 0
        while (true) {
            val j = next() ?: break
            val token = PhotoCancel(); current = token
            val ex = PhotoExporter(ctx, token)
            set(j.id, DevState.Running(0f, ""))
            try {
                val r = ex.run(j.job) { p, m -> set(j.id, DevState.Running(p, m)); notify("${j.name}: $m", p) }
                set(j.id, DevState.Done(r)); ok++
            } catch (_: DevelopCancelled) {
                set(j.id, DevState.Failed(ctx.getString(R.string.dev_cancelled)))
            } catch (e: Throwable) {
                ErrorLog.record("photo.queue ${j.name}", e)
                val msg = e.message ?: e.javaClass.simpleName
                set(j.id, DevState.Failed(if ("ENOSPC" in msg || "No space" in msg) ctx.getString(R.string.dev_no_space) else msg)); failed++
            } finally { current = null }
        }
        return ok to failed
    }
}

class DevelopService : Service() {
    private var worker: Thread? = null
    override fun onBind(intent: Intent?): IBinder? = null

    @androidx.annotation.RequiresApi(35)
    private fun startFg() = startForeground(NOTIF, notif(getString(R.string.dev_notif_working), 0f), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT < 35) { stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.dev_channel), NotificationManager.IMPORTANCE_LOW))
        startFg()
        if (worker?.isAlive != true) worker = Thread({
            val wl = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ProjetoCamera:revelar")
            wl.acquire(60 * 60 * 1000L)
            var last = 0L
            try {
                val (ok, failed) = PhotoQueue.runAll(applicationContext) { msg, p ->
                    val now = System.currentTimeMillis()
                    if (now - last > 800) { last = now; nm.notify(NOTIF, notif(msg, p)) }
                }
                stopForeground(STOP_FOREGROUND_REMOVE)
                if (ok + failed > 0) nm.notify(NOTIF + 1, Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle(getString(R.string.dev_notif_done)).setContentText(resources.getQuantityString(R.plurals.dev_notif_done_body, ok, ok))
                    .setContentIntent(open()).setAutoCancel(true).build())
            } finally {
                if (wl.isHeld) wl.release()
                stopSelf()
            }
        }, "Revelar").apply { start() }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) { PhotoQueue.current?.cancelled = true; stopSelf() }

    private fun open(): PendingIntent? = packageManager.getLaunchIntentForPackage(packageName)?.let { PendingIntent.getActivity(this, 1, it, PendingIntent.FLAG_IMMUTABLE) }

    private fun notif(text: String, p: Float): Notification = Notification.Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.stat_sys_upload).setContentTitle(getString(R.string.dev_notif_working)).setContentText(text)
        .setProgress(1000, (p * 1000).toInt(), p <= 0f).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open()).build()

    companion object {
        const val CHANNEL = "trabalho"
        const val NOTIF = 51
    }
}
