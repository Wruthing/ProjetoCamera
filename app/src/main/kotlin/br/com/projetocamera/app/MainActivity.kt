package br.com.projetocamera.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import br.com.projetocamera.ui.ErrorLog
import br.com.projetocamera.ui.Incoming
import br.com.projetocamera.ui.IncomingKind
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    /** Files of an unknown type that arrived (shown as a message). */
    val unknownIncoming = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        setContent { AppRoot(this) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** Share / Open with: routes video to Studio, photos/DNG to Photo, .cube/.zip to the LUT library. */
    private fun handle(intent: Intent?) {
        intent ?: return
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java) ?: emptyList()
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            else -> emptyList()
        }
        if (uris.isEmpty()) return
        val byKind = uris.groupBy { runCatching { Incoming.classify(contentResolver, it, intent.type) }.getOrDefault(IncomingKind.UNKNOWN) }
        for ((k, list) in byKind) {
            if (k == IncomingKind.UNKNOWN) {
                unknownIncoming.value = list.joinToString { Incoming.displayName(contentResolver, it) ?: it.toString() }
                ErrorLog.record("incoming", "tipo desconhecido: ${intent.type}")
            } else {
                Incoming.offer(k, list)
            }
        }
    }
}
