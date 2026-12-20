package br.com.projetocamera.probe

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun ProbeScreen(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var caps by remember { mutableStateOf(CapabilityStore.load(ctx)) }
    var running by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var report by remember { mutableStateOf<File?>(File(ctx.cacheDir, "relatorios/sondagem.txt").takeIf { it.exists() }) }

    fun start(mode: ProbeRunner.Mode) {
        running = true
        scope.launch {
            val r = runCatching { ProbeRunner.run(ctx, mode) { s -> status = s } }
            r.onSuccess { caps = it.first; report = it.second; status = "concluída" }
            r.onFailure { status = "erro: ${it.message}" }
            running = false
        }
    }

    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Sondagem", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Lê tudo o que o Android expõe a apps de terceiros e testa de verdade cada combinação. " +
                "A rápida leva ~30 s; a completa testa a câmera principal em todos os fps (1–3 min). " +
                "O resultado liga ou esconde os recursos do app.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { start(ProbeRunner.Mode.RAPIDA) }, enabled = !running) { Text("Rápida") }
            Button(onClick = { start(ProbeRunner.Mode.COMPLETA) }, enabled = !running) { Text("Completa") }
            OutlinedButton(onClick = { report?.let { share(ctx, it, caps) } }, enabled = !running && report != null) { Text("Compartilhar relatório") }
        }
        if (running) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(status, style = MaterialTheme.typography.bodySmall) }
        else if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall)
        val c = caps
        if (c == null) Text("Nenhuma sondagem ainda.")
        else SelectionContainer {
            Text(
                ReportText.summary(c),
                fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        }
    }
}

private fun share(ctx: Context, file: File, caps: Capabilities?) {
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
    // Text is the summary (fits in a chat); the attached file has every key, the JSON and the log.
    val text = caps?.let { ReportText.summary(it) } ?: "Relatório da Sondagem"
    val i = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text.take(90_000))
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    ctx.startActivity(Intent.createChooser(i, "Compartilhar relatório").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
