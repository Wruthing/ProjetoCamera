package br.com.projetocamera.studio

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import br.com.projetocamera.color.LookAdjust
import br.com.projetocamera.color.LookCatalog
import br.com.projetocamera.color.LutStack
import br.com.projetocamera.color.StackStep
import br.com.projetocamera.color.StackEntry
import br.com.projetocamera.gallery.ItemMeta
import br.com.projetocamera.gallery.ItemType
import br.com.projetocamera.gallery.MediaRegistry

object CubeExport {
    /**
     * Writes the current combination (look + adjustments + LUT stack + intensity) as a .cube for
     * Samsung Log input, to Downloads/ProjetoCamera. Intensity is mixed node by node with Base 0
     * in output-code space, exactly like the shader (D9, D14).
     */
    fun save(ctx: Context, lookId: String, intensity: Double, adjust: LookAdjust, gamma: Double, n: Int, steps: List<StackStep> = emptyList(), stack: List<StackEntry> = emptyList()): Uri {
        val choice = LookCatalog.byId(lookId)
        val (look, base) = LutStack.build(choice, n, gamma, adjust, steps)
        val pct = (intensity * 100).toInt()
        val extra = if (steps.isEmpty()) "" else " + ${steps.size} LUT"
        val title = "${choice.nome} $pct%$extra, Samsung Log, gama $gamma"
        val lut = LutStack.bake(look, base, intensity, title)
        val name = "${choice.id}_${pct}pct${if (steps.isEmpty()) "" else "_pilha${steps.size}"}_g${(gamma * 10).toInt()}_$n.cube"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/ProjetoCamera")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error(name)
        ctx.contentResolver.openOutputStream(uri)!!.bufferedWriter().use { lut.writeCube(it) }
        runCatching {
            MediaRegistry.init(ctx)
            MediaRegistry.register(uri, ItemMeta(uri = "", tipo = ItemType.CUBE, lookId = lookId, intensidade = intensity, ajustes = adjust, gama = gamma, pilha = stack))
        }
        return uri
    }
}
