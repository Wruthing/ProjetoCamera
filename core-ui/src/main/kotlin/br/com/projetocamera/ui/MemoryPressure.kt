package br.com.projetocamera.ui

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Memory pressure (P1.5): App.onTrimMemory calls [dispatch]; caches register a listener.
 * [Level.HIDDEN] = the UI went to the background (trim), [Level.BACKGROUND] = the system is
 * short of memory (drop everything that can be rebuilt).
 */
object MemoryPressure {
    enum class Level { HIDDEN, BACKGROUND }

    private val listeners = CopyOnWriteArrayList<(Level) -> Unit>()

    fun register(l: (Level) -> Unit) { listeners += l }
    fun unregister(l: (Level) -> Unit) { listeners -= l }

    fun dispatch(trimLevel: Int) {
        @Suppress("DEPRECATION")
        val level = when {
            trimLevel >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> Level.BACKGROUND
            trimLevel == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL || trimLevel == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> Level.BACKGROUND
            trimLevel >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> Level.HIDDEN
            else -> return
        }
        listeners.forEach { runCatching { it(level) } }
    }

    /** Cache budget as a fraction of this device's per-app heap class (never a fixed number). */
    fun budgetBytes(ctx: Context, fraction: Double, minMb: Int = 8): Int {
        val mb = ctx.getSystemService(ActivityManager::class.java)?.memoryClass ?: 256
        return (maxOf(minMb.toDouble(), mb * fraction) * 1024 * 1024).toInt()
    }
}
