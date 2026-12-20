package br.com.projetocamera.camera

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder

/**
 * Foreground service (camera|microphone) held while recording, so the system keeps the app
 * at foreground priority (N5). The recording itself runs in the camera ViewModel.
 */
class RecordingService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.vid_channel), NotificationManager.IMPORTANCE_LOW))
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let { PendingIntent.getActivity(this, 2, it, PendingIntent.FLAG_IMMUTABLE) }
        val n = Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.presence_video_online).setContentTitle(getString(R.string.vid_notif))
            .setOngoing(true).setUsesChronometer(true).setWhen(System.currentTimeMillis()).setContentIntent(open).build()
        val types = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or (if (intent?.getBooleanExtra(EXTRA_MIC, true) != false) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
        runCatching { startForeground(NOTIF, n, types) }.onFailure { stopSelf() }
        return START_NOT_STICKY
    }

    companion object {
        const val CHANNEL = "gravacao"
        const val NOTIF = 61
        const val EXTRA_MIC = "mic"
        fun start(ctx: Context, mic: Boolean) { runCatching { ctx.startForegroundService(Intent(ctx, RecordingService::class.java).putExtra(EXTRA_MIC, mic)) } }
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, RecordingService::class.java)) }
    }
}
