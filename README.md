# ProjetoCamera

App Android **pessoal** para o Galaxy S25 Ultra: extrai o máximo da câmera dentro do que a Samsung libera
para apps de terceiros e aplica o look **"iPhone vivo"** (motor de cor do Pack_LUTs_S25U, portado para Kotlin).

- **Estúdio**: importa vídeo Samsung Log (feito no app da Samsung), mostra o look em tempo real e exporta HEVC 10-bit Rec.709.
- **Câmera**: captura manual com HLG 10-bit e monitoramento profissional (zebra, false color, histograma em stops, forma de onda).
- **Foto**: RAW/DNG, fusão de rajada e revelação de DNG/JPEG com o mesmo motor de cor.
- **Sondagem**: descobre e testa o que o aparelho libera; o app liga ou desliga recursos com base nela.

100% offline: o app **não** declara a permissão INTERNET.

## Instalar no S25 Ultra
1. Abra a página de **Releases** do repositório no celular e baixe o `ProjetoCamera-x.y.z.apk` mais recente.
2. Toque no arquivo baixado. Se pedir, permita "Instalar apps desconhecidos" para o navegador ou o app Arquivos.
3. Se aparecer o Play Protect, toque em "Mais detalhes > Instalar mesmo assim" (o app não é da Play Store).
4. Abra o **ProjetoCamera** e aceite câmera, microfone, mídia e notificações. Na primeira vez ele roda a Sondagem rápida sozinho.
5. Se uma atualização disser "conflito de assinatura", desinstale a versão anterior e instale de novo (a chave do CI foi renovada).

## Documentos
- `STATUS.md`: o que está feito, pendente e o próximo passo.
- `docs/DECISOES.md`: pesquisa, matriz de viabilidade e decisões com fontes.
- `docs/ARQUITETURA.md`: módulos e fluxo de cor.
- `referencia/`: relatório e código Python do pack (fonte da verdade do motor de cor).

Licença: Apache-2.0.
