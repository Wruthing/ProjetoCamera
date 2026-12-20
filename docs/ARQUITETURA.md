# Arquitetura

## Módulos Gradle
```
app ─► studio ─┬─► gallery ─► core-ui ─► core-color (Kotlin/JVM puro)
    ├─► photo ─┤               ▲   ▲
    ├─► camera ┴─► core-capture┘   └── core-image (Kotlin/JVM puro: TIFF, DNG, LJ92, demosaic, Foto Log, fusão)
    ├─► gallery
    └─► probe ─► core-gl ─► core-color
```
- **core-color** (JVM): motor de cor (paridade com o Python), `Lut3D`, `CubeParser` (1D/3D/1D+3D), `LutStack` (pilha de LUTs),
  `LutLibrary` (biblioteca em disco, `.zip`, lixeira), `PresetStore`, `LookCatalog`/`LookAdjust`, miniaturas (`SyntheticChart`, `LookThumbs`, `LutThumbs`).
- **core-image** (JVM): `TiffWriter`/`TiffReader`, `Lj92`, `DngReader`, `CameraColor` (cor do DNG), `RawDeveloper` (demosaic, NR, nitidez, por faixas),
  `PhotoLog`, `LookApplier` (sRGB/P3/2020), `DisplayInput`, `BurstFusion`, `DngWriter`.
- **core-gl**: EGL/GLES 3, `LookShader` (tetraédrica, falsa cor, zebra, foco, antes/depois), `LookPipeline`, `GlPreviewThread`, `Scopes`.
- **core-ui** (Compose): tema Material 3 Expressive, componentes, `AppIcons`, `JsonStore`, `ErrorLog`, `UiText`, `Incoming`, `LutRepo` + telas da biblioteca de LUTs.
- **core-capture**: Camera2 com corrotinas (`CameraController`), lentes, controles manuais, WB em Kelvin, RAW_SENSOR → `RawImage`.
- **gallery**: `MediaRegistry` (índice `galeria.json` + MediaStore), `GalleryLogic` (puro), grade e detalhe.
- **probe**: Sondagem → `capabilities.json`.
- **studio**: Estúdio (`StudioViewModel`, painéis, `Transcoder`, `ExportService`, `CubeExport`).
- **photo**: Foto (captura Camera2, `DevelopViewModel`/`DevelopScreen`, `PhotoExporter`, `DevelopService`).
- **camera**: Câmera de vídeo (`CameraViewModel`, `VideoRecorder`, `RecordingService`, `Ettr`, diálogo Samsung Log).
- **app**: rotas tipadas, barra/trilho, Início, Mais (Sondagem, Diagnóstico, Biblioteca de LUTs, Armazenamento, Sobre), tutorial, `CrashReporter`.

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

## Pilha de LUTs (N2)
```
código Samsung Log x ──► look 100% (motor, com ajustes) ──► y
   para cada LUT do usuário (até 3):  z = LUT(y) se Rec.709, ou LUT(x convertido para Samsung/Apple Log/HLG) se técnico
                                       y = y + k·(z − y), limitado a [0,1]
LutStack gera UMA LUT 3D (33³ prévia, 65³ exportação); o shader mistura com a Base 0 pela intensidade global.
```

## Foto (N4)
```
Camera2 RAW_SENSOR ──DngCreator──► DNG (Fotos/ProjetoCamera) ──► fila de revelação (DevelopService)
rajada RAW ──RawFromCamera──► BurstFusion ──DngWriter──► DNG fundido ──► fila de revelação
Revelar: DNG (DngReader → RawDeveloper) | JPEG/HEIC (BitmapRegionDecoder por faixas) | TIFF Log
   └─► cena linear BT.2020 por faixas ─┬─► Foto Log TIFF 16 / JPEG 8
                                        ├─► LookApplier (pilha 65³) ─► JPEG Display P3 · Ultra HDR · TIFF 16 (sRGB/P3/2020)
                                        └─► MediaRegistry (grupo do disparo)
```

## Câmera de vídeo (N5)
```
Camera2 (TEMPLATE_RECORD, HLG10) ─┬─► SurfaceTexture ─► LookPipeline (monitor, escopos, Auto-ETTR)
                                  └─► superfície persistente ─► HEVC Main10 ─┐
AudioRecord 48 kHz ─► AAC 256 kb/s ─────────────────────────────────────────┴─► MediaMuxer ─► Filmes/ProjetoCamera + Galeria
```

## Dados em tempo de execução
- `files/capabilities.json`: matriz da Sondagem.
- `files/estudio.json`, `revelar.json`, `foto_captura.json`, `camera_video.json`, `galeria_prefs.json`, `app.json`: preferências (JsonStore).
- `files/luts/` (+ `index.json`): biblioteca de LUTs; `files/presets/index.json`: Meus looks; `files/galeria.json`: índice da Galeria; `files/erros.log`: erros recentes.
- `cache/relatorios/falha.txt`: relatório de falha local.
- `cache/relatorios/sondagem.txt`: relatório completo (compartilhável via FileProvider).
