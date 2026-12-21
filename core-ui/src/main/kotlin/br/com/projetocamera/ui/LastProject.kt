package br.com.projetocamera.ui

import android.content.Context
import kotlinx.serialization.Serializable
import java.io.File

/** What was being edited last (P4.4): Home offers "Continuar de onde parou". */
@Serializable
data class LastProjectData(val kind: String = "", val uri: String = "", val name: String = "", val lookId: String = "", val intensity: Double = 0.0, val at: Long = 0)

object LastProject {
    const val VIDEO = "video"
    const val PHOTO = "foto"
    @Volatile private var store: JsonStore<LastProjectData>? = null

    /** Call off the main thread (App init); the file is in Io's preload list. */
    @Synchronized
    fun init(ctx: Context) { if (store == null) store = JsonStore(File(Io.filesDir(ctx), "ultimo_projeto.json"), LastProjectData.serializer(), LastProjectData()) }

    val state get() = store?.state

    fun set(kind: String, uri: String, name: String, lookId: String, intensity: Double) {
        store?.update { LastProjectData(kind, uri, name, lookId, intensity, System.currentTimeMillis()) }
    }

    fun clear() { store?.update { LastProjectData() } }
}
