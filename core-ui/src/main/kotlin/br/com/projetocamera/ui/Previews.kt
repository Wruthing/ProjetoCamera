package br.com.projetocamera.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview

@Preview(name = "Componentes", showBackground = true, backgroundColor = 0xFF0F0D0A)
@Composable
private fun ComponentsPreview() {
    ProjetoCameraTheme {
        Surface {
            Column(Modifier.padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                MorphCard("Estúdio", "Vídeo Log com look em tempo real", AppIcons.Movie, {})
                LabeledSlider("Intensidade", 0.7f, {}, 0f..1f, "70%", default = 0.7f)
                SectionCard("Seção", subtitle = "Descrição") { Tag("RAW") }
                Dial(listOf("100", "200", "400", "800", "1600"), 2, {}, "ISO")
                EmptyState("Nada aqui", "Importe um arquivo para começar.", icon = AppIcons.Gallery, actionLabel = "Importar", onAction = {})
            }
        }
    }
}
