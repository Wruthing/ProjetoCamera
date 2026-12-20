package br.com.projetocamera.studio

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import br.com.projetocamera.color.InputCurve
import br.com.projetocamera.color.LookAdjust
import br.com.projetocamera.color.LookCatalog
import br.com.projetocamera.color.Lut3D

object CubeExport {
    /**
     * Writes the current look (with adjustments and intensity) as a .cube for Samsung Log input,
     * to Downloads/ProjetoCamera. Intensity is mixed node by node in output-code space, which is
     * exactly how the engine defines intensity (mix with Base).
     */
    fun save(ctx: Context, lookId: String, intensity: Double, adjust: LookAdjust, gamma: Double, n: Int): Uri {
        val choice = LookCatalog.byId(lookId)
        val (look, base) = LookCatalog.luts(choice, n, gamma, adjust)
        val k = intensity.toFloat()
        val mixed = FloatArray(look.data.size) { base.data[it] + k * (look.data[it] - base.data[it]) }
        val pct = (intensity * 100).toInt()
        val title = "${choice.nome} ${pct}% · entrada ${InputCurve.SAMSUNG_LOG.label} · gama $gamma"
        val lut = Lut3D(n, mixed, title)
        val name = "${choice.id}_${pct}pct_g${(gamma * 10).toInt()}_${n}.cube"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/ProjetoCamera")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("não foi possível criar $name")
        ctx.contentResolver.openOutputStream(uri)!!.bufferedWriter().use { lut.writeCube(it) }
        return uri
    }
}
