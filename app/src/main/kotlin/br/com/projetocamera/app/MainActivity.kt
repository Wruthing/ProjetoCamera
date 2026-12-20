package br.com.projetocamera.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import br.com.projetocamera.camera.CameraScreen
import br.com.projetocamera.photo.PhotoScreen
import br.com.projetocamera.probe.CapabilityStore
import br.com.projetocamera.probe.ProbeRunner
import br.com.projetocamera.probe.ProbeScreen
import br.com.projetocamera.studio.StudioScreen

class MainActivity : ComponentActivity() {
    private var sharedUri by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        sharedUri = intent?.sharedStream()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFE8A33D), secondary = Color(0xFF4FC3F7))) {
                Surface(Modifier.fillMaxSize()) { Root(sharedUri) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.sharedStream()?.let { sharedUri = it }
    }

    @Suppress("DEPRECATION")
    private fun Intent.sharedStream(): Uri? = if (action == Intent.ACTION_SEND) getParcelableExtra(Intent.EXTRA_STREAM) else null
}

@Composable
private fun Root(sharedUri: Uri?) {
    val nav = rememberNavController()
    LaunchedEffect(sharedUri) {
        if (sharedUri != null) nav.navigate("estudio")
    }
    NavHost(nav, startDestination = "home", modifier = Modifier.safeDrawingPadding()) {
        composable("home") { Home(onOpen = { nav.navigate(it) }) }
        composable("estudio") { StudioScreen(initialUri = sharedUri, onBack = { nav.popBackStack() }) }
        composable("camera") { CameraScreen(onBack = { nav.popBackStack() }) }
        composable("foto") { PhotoScreen(initialUri = sharedUri, onBack = { nav.popBackStack() }) }
        composable("sondagem") { ProbeScreen() }
    }
}

@Composable
private fun Home(onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    var showLogHelp by remember { mutableStateOf(false) }
    var autoProbe by remember { mutableStateOf("") }
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    LaunchedEffect(Unit) {
        val needed = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_IMAGES)
            .filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isNotEmpty()) perms.launch(needed.toTypedArray())
    }
    // Without a report from the user the app detects everything by itself on first run.
    LaunchedEffect(Unit) {
        if (CapabilityStore.load(ctx) == null &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            runCatching { ProbeRunner.run(ctx, ProbeRunner.Mode.RAPIDA) { autoProbe = "Detectando o aparelho: $it" } }
            autoProbe = ""
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("ProjetoCamera", style = MaterialTheme.typography.headlineMedium)
        Text("Look iPhone vivo para o Galaxy S25 Ultra", style = MaterialTheme.typography.bodyMedium)
        if (autoProbe.isNotEmpty()) Text(autoProbe, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        Entry("Estúdio", "Importe vídeo Samsung Log (ou HLG/Rec.709), veja o look em tempo real e exporte HEVC 10-bit Rec.709.") { onOpen("estudio") }
        Entry("Gravar em Log", "Abre a Câmera da Samsung, o único caminho público para Samsung Log. Depois traga o arquivo para o Estúdio.") { showLogHelp = true }
        Entry("Câmera", "Captura manual em HLG 10-bit com zebra, false color, histograma e forma de onda.") { onOpen("camera") }
        Entry("Foto", "RAW/DNG, fusão de rajada e revelação de DNG/JPEG com o motor de cor.") { onOpen("foto") }
        Entry("Sondagem", "O que este aparelho libera para apps de terceiros, testado de verdade.") { onOpen("sondagem") }
    }
    if (showLogHelp) AlertDialog(
        onDismissRequest = { showLogHelp = false },
        title = { Text("Gravar em Samsung Log") },
        text = {
            Text(
                "1. Na Câmera da Samsung, vá em Mais > Pro Vídeo.\n" +
                    "2. Toque em \"Log\" nas opções rápidas (ou ative em Configurações > Formato de vídeo > Log para usar no modo Vídeo).\n" +
                    "3. Trave o WB em Kelvin, cinza no verde do false color, zebra em 95%.\n" +
                    "4. Grave e depois abra o arquivo no Estúdio (Compartilhar > ProjetoCamera).\n\n" +
                    "Por que não gravamos Log aqui: a Samsung não publica API para isso (ver docs/DECISOES.md, D3).",
            )
        },
        confirmButton = {
            TextButton(onClick = {
                showLogHelp = false
                val i = Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val samsung = Intent(i).setPackage("com.sec.android.app.camera")
                runCatching { ctx.startActivity(samsung) }.recoverCatching { ctx.startActivity(i) }
            }) { Text("Abrir a Câmera Samsung") }
        },
        dismissButton = { TextButton(onClick = { showLogHelp = false }) { Text("Fechar") } },
    )
}

@Composable
private fun Entry(title: String, desc: String, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(desc, style = MaterialTheme.typography.bodySmall)
        }
    }
}
