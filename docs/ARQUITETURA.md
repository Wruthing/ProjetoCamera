# Arquitetura

## Módulos Gradle
```
app ──► studio ─┐
    ├─► camera ─┼─► probe ─► core-gl ─► core-color (Kotlin/JVM puro)
    ├─► photo ──┘
    ├─► probe
    └─► core-ui ◄── studio, camera, photo (tema, componentes, JsonStore, ErrorLog, Incoming)
```
- **core-color** (JVM, sem Android): `ColorMath` (Samsung Log, Apple Log, HLG, matrizes BT.2020/709/P3, Oklab, CAT02, RGC),
  `Tone` (curva paramétrica + Brent), `LookEngine`/`BaseEngine`/`LookRenderer` (pipeline do `lookengine.py`),
  `Lut3D` (geração multi-thread, .cube, tetraédrica), `InputCurve`, `Presets` (JSON), `LookCatalog`/`LookAdjust`,
  `SyntheticChart` e `LookThumbs` (miniaturas na CPU com a mesma conta do shader).
- **core-gl**: `EglCore` (EGL 1.4, configuração RGBA1010102 + recordable), `LookShader` (GLSL ES 3.0), `LookPipeline`,
  `LutTexture` (3D RGBA32F, `texelFetch`), `GlPreviewThread` (SurfaceTexture → look → tela + escopos + captura da fonte), `Scopes`.
- **core-ui** (Compose): tema Material 3 Expressive, componentes, ícones como dados, persistência JSON, registro de erros, `UiText`, `Incoming`.
- **probe**: Sondagem → `capabilities.json` (lido em tempo de execução por todos os módulos).
- **studio**: `StudioViewModel` (ExoPlayer + GL + preferências), painéis, `Transcoder`, `ExportService`.
- **app**: rotas tipadas, barra inferior/trilho, Início, Mais, Diagnóstico, `CrashReporter`, roteamento de arquivos recebidos.

## Fluxo de cor (igual em preview, exportação e foto)
```
fonte (código) ──► [InputCurve] luz de cena BT.2020 × 2^EV ──► código Samsung Log
   ──► LUT 3D do look (tetraédrica) ─┐
   ──► LUT 3D da Base 0 ─────────────┴─ mistura (intensidade) ──► Rec.709 gama 2.4 (ou 2.2)
monitoramento (false color/zebra/peaking/escopos) é calculado sobre o SINAL DA FONTE.
```
- Preview: LUT 33³. Exportação: LUT 65³. A gama (2.4 Rec.709, padrão, ou 2.2 celular) é a mesma nos dois (D9).
- Mudar a intensidade não regera a LUT; mudar de look regera (33³ ≈ 0,1 s; 65³ ≈ 1 s na CPU).
- Entrada 10-bit: com `GL_EXT_YUV_target` o shader lê Y'CbCr cru e converte (BT.2020 NCL, faixa limitada→completa);
  sem a extensão, a conversão fica com o driver.

## Estúdio (M2)
```
Importar (SAF, lote) ─► MediaInfo (MediaExtractor: cor, 10-bit, rotação, fps medido, VFR)
Preview: ExoPlayer ─► SurfaceTexture ─► GlPreviewThread (LUT 33³) ─► SurfaceView + escopos
Exportar: ExportQueue ─► ExportService (FGS mediaProcessing, WAKE_LOCK) ─► Transcoder:
  MediaExtractor ─► MediaCodec (decod.) ─► SurfaceTexture ─► LookPipeline (LUT 65³)
  ─► EGL RGBA1010102 ─► MediaCodec HEVC Main10 (BT.709/SDR/limitada) ─► MediaMuxer ◄─ áudio copiado
  fps constante: slot = round(t·fps) (duplica/descarta) · pausa térmica em SEVERE
Saída: Filmes/ProjetoCamera/*.mp4 · Downloads/ProjetoCamera/*.cube
```

## Dados em tempo de execução
- `files/capabilities.json`: matriz da Sondagem.
- `cache/relatorios/sondagem.txt`: relatório completo (compartilhável via FileProvider).
