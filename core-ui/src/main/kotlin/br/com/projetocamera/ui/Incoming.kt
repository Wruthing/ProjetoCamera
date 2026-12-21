package br.com.projetocamera.ui

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Where a file received from another app (Share / Open with) must go. */
enum class IncomingKind { VIDEO, PHOTO, LUT, UNKNOWN }

/**
 * Hand-off of files received by MainActivity to the screen that handles them. Each destination
 * takes its list with [take] so a rotation or a second visit does not import twice.
 */
object Incoming {
    /** extra of a launch intent that opens a tab (notification "Ver na Galeria", P3.4) */
    const val EXTRA_TAB = "br.com.projetocamera.ABA"
    const val TAB_GALLERY = "galeria"
    /** tab requested by the last launch intent; AppRoot navigates and clears it */
    val openTab = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /**
     * Settings to restore when a file is reopened from the Gallery ("Abrir no Estúdio" / "Revelar
     * de novo"): look, intensity, adjustments, gamma and LUT stack. Taken once by the destination.
     */
    val restore = MutableStateFlow<Pair<IncomingKind, br.com.projetocamera.color.UserPreset>?>(null)

    private val pending = MutableStateFlow<Map<IncomingKind, List<Uri>>>(emptyMap())
    val state: StateFlow<Map<IncomingKind, List<Uri>>> = pending

    fun offer(kind: IncomingKind, uris: List<Uri>) {
        if (uris.isEmpty()) return
        pending.update { it + (kind to ((it[kind] ?: emptyList()) + uris).distinct()) }
    }

    fun take(kind: IncomingKind): List<Uri> {
        var out = emptyList<Uri>()
        pending.update { m -> out = m[kind] ?: emptyList(); m - kind }
        return out
    }

    /** Classifies by MIME first and by the file name extension (.cube/.zip/.dng have no reliable MIME). */
    fun classify(cr: ContentResolver, uri: Uri, mimeHint: String?): IncomingKind {
        val name = displayName(cr, uri)?.lowercase() ?: uri.lastPathSegment?.lowercase() ?: ""
        val mime = (cr.getType(uri) ?: mimeHint ?: "").lowercase()
        return when {
            name.endsWith(".cube") || name.endsWith(".zip") || name.endsWith(".projetocamera.json") -> IncomingKind.LUT
            name.endsWith(".dng") || name.endsWith(".tif") || name.endsWith(".tiff") -> IncomingKind.PHOTO
            mime.startsWith("video/") -> IncomingKind.VIDEO
            mime.startsWith("image/") -> IncomingKind.PHOTO
            mime == "application/zip" -> IncomingKind.LUT
            else -> IncomingKind.UNKNOWN
        }
    }

    fun displayName(cr: ContentResolver, uri: Uri): String? = runCatching {
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()
}
