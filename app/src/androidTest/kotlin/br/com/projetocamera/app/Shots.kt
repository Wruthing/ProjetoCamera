package br.com.projetocamera.app

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/** Screenshots for the README/Release, saved under the app's external files (pulled by the CI). */
object Shots {
    fun take(name: String) {
        runCatching {
            val inst = InstrumentationRegistry.getInstrumentation()
            inst.waitForIdleSync()
            val bmp = inst.uiAutomation.takeScreenshot() ?: return
            val dir = File(inst.targetContext.getExternalFilesDir(null), "capturas").apply { mkdirs() }
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    /** Skips first run probe and tutorial so the tests start on Home. */
    fun prepareApp() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        (ctx.applicationContext as App).awaitReady()
        File(ctx.filesDir, "app.json").writeText("""{"dynamicColor":false,"probeOffered":true,"tutorialDone":true}""")
        // the Application already loaded its preferences when the test process started
        (ctx.applicationContext as App).prefs.update { it.copy(probeOffered = true, tutorialDone = true) }
    }
}
