package br.com.projetocamera.app

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import br.com.projetocamera.ui.ErrorLog
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local crash handler (N0 rule: no internet). Writes cache/relatorios/falha.txt and lets the
 * system kill the process as usual; the next start offers to share the file.
 */
object CrashReporter {
    fun file(ctx: Context) = File(File(ctx.cacheDir, "relatorios").apply { mkdirs() }, "falha.txt")

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val sw = StringWriter(); e.printStackTrace(PrintWriter(sw))
                file(app).writeText(buildString {
                    append("ProjetoCamera ").append(BuildConfig.VERSION_NAME).append(" (").append(BuildConfig.VERSION_CODE).append(")\n")
                    append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" · Android ").append(Build.VERSION.RELEASE)
                        .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
                    append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())).append(" · thread ").append(t.name).append("\n\n")
                    append(sw.toString()).append("\n--- erros recentes ---\n")
                    ErrorLog.recent(30).forEach { append(it).append('\n') }
                })
            }
            previous?.uncaughtException(t, e)
        }
    }

    fun pending(ctx: Context): File? = file(ctx).takeIf { it.exists() && it.length() > 0 }

    fun share(ctx: Context, f: File, chooserTitle: String) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, f.readText().take(90_000))
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(i, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
