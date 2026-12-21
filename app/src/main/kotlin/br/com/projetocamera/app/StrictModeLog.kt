package br.com.projetocamera.app

import android.os.StrictMode
import android.os.strictmode.Violation
import android.util.Log
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * StrictMode in debug builds (P1.6): detectAll + penaltyLog. The violations are also kept here so
 * the emulator tests can fail on disk or network access from OUR code on the main thread
 * (the test plays the role of penaltyDeath with a readable message, D22).
 */
object StrictModeLog {
    val violations = CopyOnWriteArrayList<Violation>()
    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "strictmode").apply { isDaemon = true } }

    fun install() {
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().penaltyListener(exec) { v -> violations += v }.build(),
        )
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder().detectAll().penaltyLog().penaltyListener(exec) { v -> violations += v; Log.w("StrictMode", v.toString()) }.build(),
        )
    }

    /** Disk/network violations on the main thread whose stack passes through the app's own code. */
    fun ours(): List<String> = violations.filter { v ->
        val n = v.javaClass.simpleName
        (n.startsWith("Disk") || n.startsWith("Network")) && v.stackTrace.any { it.className.startsWith("br.com.projetocamera") && !it.className.contains(".test") }
    }.map { v -> v.javaClass.simpleName + " em " + v.stackTrace.first { it.className.startsWith("br.com.projetocamera") }.let { "${it.className}.${it.methodName}:${it.lineNumber}" } }
}
