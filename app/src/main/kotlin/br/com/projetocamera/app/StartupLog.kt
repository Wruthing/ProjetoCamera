package br.com.projetocamera.app

import android.content.Context
import android.os.Process
import android.os.SystemClock
import br.com.projetocamera.ui.Io
import java.io.File

/**
 * Cold start measured on the device (P1.3): from the process start to the first drawn frame of
 * the activity. Only the first activity of a process is a cold start; the last 10 values go to
 * filesDir/partida.txt and appear in Diagnóstico (and in the shared report).
 */
object StartupLog {
    @Volatile private var recorded = false

    fun firstFrame(ctx: Context) {
        if (recorded) return
        recorded = true
        val ms = SystemClock.uptimeMillis() - Process.getStartUptimeMillis()
        Io.writer.execute {
            runCatching {
                val f = File(Io.filesDir(ctx), "partida.txt")
                val old = if (f.exists()) f.readLines() else emptyList()
                f.writeText((old + "${System.currentTimeMillis()} $ms").takeLast(10).joinToString("\n") + "\n")
            }
        }
    }

    /** Last measurements in ms, newest last (call off the main thread). */
    fun recent(ctx: Context): List<Long> = runCatching {
        File(ctx.filesDir, "partida.txt").takeIf { it.exists() }?.readLines()?.mapNotNull { it.split(' ').getOrNull(1)?.toLongOrNull() }
    }.getOrNull() ?: emptyList()
}
