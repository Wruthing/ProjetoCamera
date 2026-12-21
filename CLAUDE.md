# CLAUDE.md: memória do projeto para sessões futuras

## O que é
App Android pessoal (Galaxy S25 Ultra, Android 15+, minSdk 34, arm64): ateliê de cor para o que a câmera da Samsung grava,
com o look "iPhone vivo". Abas: ESTÚDIO (vídeo Samsung Log/HLG/PQ → Rec.709 10 bits), FOTOS (editor: DNG/JPEG/HEIC → Log → LUT),
GALERIA, MAIS (biblioteca de LUTs, Diagnóstico com a Sondagem). **O app não captura** (câmera removida, D19). Sem Play Store, sem INTERNET, sem telemetria.

## Regras do dono (resumo; prompt original em docs/PROMPT_ORIGINAL.md)
- Documentação e UI em **pt-BR**; código, identificadores e commits em **inglês** (Conventional Commits).
- Não perguntar: decidir, registrar em `docs/DECISOES.md` e seguir.
- Marcar afirmações: oficial / consenso / isolada / hipótese / medido.
- Marcar recursos: **[testado no CI]**, **[precisa de teste no aparelho]**, **[não implementado]**. Nunca dizer "funciona" sobre o que só compilou.
- Licenças: só Apache/MIT/BSD. Sem engenharia reversa, sem decompilar apps de terceiros, sem APKs modificados.
- Sem segredos no repositório. Chave de assinatura gerada pelo CI e guardada no cache do Actions.
- Ao fim de cada marco: atualizar `STATUS.md`, `docs/DECISOES.md`; se o limite acabar, commit + "CONTINUAR DO MARCO X".

## Fonte da verdade da cor
`referencia/codigo/*.py` (do Pack_LUTs_S25U). O porte Kotlin está em `core-color` e é testado contra
valores dourados gerados por `referencia/tools/export_golden.py`. Ao mudar presets ou o motor Python:
```
python3 referencia/tools/export_golden.py core-color/src/main/resources/presets core-color/src/test/resources/golden <cube coringa 100 33>
gzip -9 -f core-color/src/test/resources/golden/golden.json
```
O GLSL (`core-gl/LookShader.kt`) espelha `Lut3D.apply` (tetraédrica) e as curvas de `ColorMath`.

## Build
- Local: Android SDK em `/opt/android-sdk` (precisa de `dl.google.com` liberado no ambiente "ProjetoCamera").
  `./gradlew :core-color:test lint assembleRelease`. Só o motor: `./gradlew -PcoreOnly=true :core-color:test`.
- CI: `.github/workflows/ci.yml`: job `build` (lint, testes JVM, paridade Python, APK assinado, lista de permissões, guarda sem câmera `.github/scripts/manifest_guard.py`, release em tags `v*`), job `emulador` (API 35, testes instrumentados em `app/src/androidTest`, capturas como artefato) e job `ultimo` (D21: com os dois verdes, refaz a pré-release `ultimo` na branch padrão).
- Versão: `VERSION` tem o número do marco (subir a cada marco). CI: `<VERSION>-build.N+hash`. Commits podem ter a linha `Resumo: <pt-BR>` para as notas da `ultimo`.
- Roteiro de teste no aparelho: `docs/TESTE_NO_APARELHO.md`. Relatório final: `docs/RELATORIO_FINAL_v4.md` (v2 e v3 ficam como histórico).
- Versões: AGP 9.5.3 (Kotlin embutido, KGP 2.2.21), Gradle 9.9.4, compileSdk 37 + compileSdkMinor 2, targetSdk 36, Compose BOM 2026.12.00 / Material 3 1.5.0 Expressive (ver D10). SDK local precisa de `platforms;android-37.2` e `build-tools;37.0.0`.

## Mapa
- `core-color/` Kotlin puro: ColorMath, Tone(+Brent), LookEngine, Lut3D, InputCurve, presets.json.
- `core-gl/` EGL/GLES3: LookShader (GLSL), LookPipeline, LutTexture (RGBA32F), GlPreviewThread, Scopes.
- `probe/` Sondagem: StaticProbe, AutoTest, ProbeRunner, Capabilities(JSON), ProbeScreen.
- `studio/` Estúdio: MediaInfo, Transcoder (export próprio, ver D9), ExportService/ExportQueue (FGS mediaProcessing), CubeExport, StudioScreen.
- `core-ui/` tema expressivo, componentes, AppIcons (ícones como path data), JsonStore, ErrorLog, UiText, Incoming, LutRepo + telas de LUT (D11, D14).
- `core-image/` (JVM) TIFF, LJ92, DNG, cor do DNG, demosaic, Foto Log, LookApplier, DngWriter (D16). Testes: `./gradlew :core-image:test`.
- `gallery/` índice + Galeria (D15). `photo/` aba Fotos: editor de imagens (D16, D20).
- Não existem mais `camera/` nem `core-capture/` (D19). Prompt atual: v3 (docs/PROMPT_ORIGINAL.md tem o original).
- `app/` rotas tipadas, Início, Mais, Diagnóstico, CrashReporter, roteamento de arquivos recebidos.
- `probe/ui/ScopesView` é compartilhado.
- Texto de UI só em `res/values/strings.xml` de cada módulo (plurais com `<plurals>`); ViewModels devolvem `UiText`. Sem travessão em texto de UI/docs.
- Sem PR: a branch padrão é a própria branch da sessão (D13, D21). Tags `v*`: só o dono (lista em STATUS.md); a `ultimo` é do CI.
- Permissões: lista fechada no CI (`ci.yml`). Biblioteca que injetar permissão nova quebra o build; remova com `tools:node="remove"`.
- `baselineprofile/` Baseline/Startup Profile e Macrobenchmark (D22); workflow `perfil.yml` (manual/semanal).
- Desempenho (D22): `compose-stability.conf` + `compose_guard.py` (CI), StrictMode em debug, `Io.writer` para disco, `MemoryPressure`, `QueueFile` (`fila.json`), TIFF lido por faixas, sem `largeHeap`.
- Editor de Fotos (D23): `OffscreenLook` (core-gl) para a prévia em GL, `EditHistory` (core-ui), `PhotoEdits`/`JpegFinish`/`DevelopChrome` (photo), `TiffEdit.stripGps` (core-image).
- Estúdio (D24): `StudioEdits` (TrimMath, NamePattern, ClipEdit, VideoPreset, StudioExport), `StudioP3` (UI), corte no `Transcoder`.
- Layout (D25): `EditPanel`/`ToolStrip` (core-ui Panels.kt), `Feel` (movimento reduzido, vibração), `HelpButton`, `primaryAction()`, `Illustrations`, `LastProject`; `ContrastTest` e `A11yTest`.
- Robustez (D26): fuzz (`FuzzTest`, `FuzzImageTest`), leitores com `guarded`/`MAX_SAMPLES`, lint `warningsAsErrors`, `VersionedJson` (índices com versão), `atualizacao_test.sh`, `licencas_check.py`, `ExportStats`/`Redact` no Diagnóstico.
- `docs/` DECISOES (até D26: robustez); relatório final `docs/RELATORIO_FINAL_v4.md`, ARQUITETURA; `STATUS.md` feito/pendente/próximo.
