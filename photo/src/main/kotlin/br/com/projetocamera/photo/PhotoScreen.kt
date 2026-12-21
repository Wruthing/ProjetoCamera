package br.com.projetocamera.photo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import br.com.projetocamera.ui.Incoming
import br.com.projetocamera.ui.IncomingKind

/** "Fotos" tab: the image editor (import, make it Log, apply LUTs, export). The app does not capture. */
@Composable
fun PhotoScreen(onOpenGallery: () -> Unit) {
    val vm: DevelopViewModel = viewModel()
    val incoming by Incoming.state.collectAsStateWithLifecycle()
    val restore by Incoming.restore.collectAsStateWithLifecycle()
    LaunchedEffect(incoming[IncomingKind.PHOTO]) {
        val list = Incoming.take(IncomingKind.PHOTO)
        if (list.isNotEmpty()) vm.openMany(list)
    }
    LaunchedEffect(restore) { restore?.takeIf { it.first == IncomingKind.PHOTO }?.let { vm.restore(it.second); Incoming.restore.value = null } }
    DevelopScreen(vm, onOpenGallery = onOpenGallery)
}
