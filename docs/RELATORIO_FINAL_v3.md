# Relatório final do prompt v3 (editor), 21/12/2026

O app virou um ateliê de cor. A câmera da Samsung grava; o ProjetoCamera trata o vídeo (Estúdio) e as fotos (Fotos), guarda tudo na Galeria e cuida dos seus LUTs. O relatório v2 (`RELATORIO_FINAL_v2.md`) fica como histórico.

Legenda: **[testado no CI]** (JVM), **[testado no emulador do CI]** (Android 15 emulado), **[precisa de teste no aparelho]**.

## Por marco

| Marco | Versão | Commit | O que ficou pronto |
|---|---|---|---|
| N1 | v1.1.0 | 7c19e53 | Câmera e fusão removidas. 4 abas. Sondagem só em Diagnóstico, pedindo a câmera nessa hora. Permissões reduzidas e conferidas pelo CI. |
| N2 | v1.2.0 | 85b90c5 | LUTs nas Fotos (mesma biblioteca e pilha). Entrada PQ (HDR10) no Estúdio. Emulador importa 1D, 33³ e 65³. |
| N3 | v1.3.0 | 808a08b | Editor de Fotos: "Deixar em Log" (real ou pseudo), Recuperar realces, Ultra HDR pelo mapa de ganho, TIFF RGB, modo Direto, espelho, zoom, lote, importar a última foto da Samsung. |
| N4 | v1.4.0 | 63992d0 | Galeria com os chips do prompt, "Editar de novo", `.cube` no chip LUTs (teste no emulador). |
| N5 | v2.0.0 | ponta da branch | Tutorial, README, roteiro de teste v3, este relatório, STATUS. |

## O que foi medido
- **Pseudo-Log de JPEG:** o cinza sRGB 118 cai no código 540,7 de 1023 (meta 540±1) **[testado no CI]**.
- **Faixas e imagem inteira em 4096²:**
  - com nitidez e redução de ruído: |Δ| máx 9,8e-7;
  - sem filtros: resultados idênticos.
  
  **[testado no CI]**
- **Recuperar realces:** monotônico e sem mudar a matiz (a razão entre canais se mantém) **[testado no CI]**.
- **Ultra HDR:**
  - a fórmula do `Gainmap` confere;
  - um mapa sintético leva o branco SDR de 1,0 a 4,0 só onde o mapa manda **[testado no CI]**;
  - no emulador, um JPEG com mapa de ganho gravado pelo próprio Android foi lido como Ultra HDR, com pico de cena 2,21 **[testado no emulador do CI]**.
- **PQ:**
  - ida e volta pela ST 2084;
  - 100 nits ≈ 0,508;
  - 1000 nits ≈ 0,752;
  - 26 nits viram o código Samsung Log 540.
  
  **[testado no CI]**
- **Pilha no emulador:** 3 LUTs importados (1D, 33³, 65³) compostos na prévia em 0,48 s, em software **[testado no emulador do CI]**.
- **LUTs:** 33³ contra 65³ dá ΔE 0,09 no próprio look (a meta de 0,05 do prompt não é atingível, D14); a pilha acrescenta 0,003 **[testado no CI]**.
- **APK:** cerca de 5 MB, bem abaixo do limite de 60 MB **[testado no CI]**.

## O que depende do aparelho
Tudo que envolve a tela, o toque, o HEVC 10 bits real, arquivos reais da câmera da Samsung (Samsung Log, DNG do Expert RAW, Ultra HDR, 200 MP) e tempo de exportação. O roteiro está em `docs/TESTE_NO_APARELHO.md` (8 seções, cerca de 20 minutos).

## Decisões novas
- **D19:** câmera removida; CAMERA mantida só para o teste do aparelho; numeração v1.1.0 a v2.0.0.
- **D20:**
  - Log real × pseudo-Log;
  - "Recuperar realces" (só para SDR, automático em JPEG/HEIC);
  - modo Direto só para SDR;
  - processamento só na CPU, sem GL;
  - PQ ancorado no cinza BT.2408 de 26 nits (hipótese de produto; outros usam 203 nits como branco).

## Busca final por marcadores
Comando: `grep -rn "Em construção\|TODO\|em breve\|camera\|Câmera"` em `.kt`, `.xml` e `.kts` (fora de `build/`). Não há "Em construção", "TODO" nem "em breve". Os resultados com "camera" ou "Câmera" que restam são legítimos:
- **o nome do pacote `br.com.projetocamera`.**
- **"Gravar em Samsung Log"** (`core-ui/SamsungLog.kt`): abre a câmera da Samsung (`com.sec.android.app.camera`) e o seletor em DCIM/Camera, como o prompt pede. O manifesto declara esse pacote em `<queries>`.
- **`probe/`** (Sondagem): o teste do aparelho, em Mais > Diagnóstico, que o prompt manda manter e que pede CAMERA. `uses-feature camera.any` fica com `required=false`.
- **"camera" no sentido do sensor do DNG**:
  - `CameraColor`;
  - matriz da câmera e neutro da câmera em `core-image`;
  - balanço de branco "como fotografado".
- **LUTs "de outra câmera"** (S-Log3, V-Log) na biblioteca.
- **`ItemType.VIDEO_CAMERA`**: vídeo gravado pela câmera da Samsung e importado ("Vídeo gravado" na Galeria).
- **Histórico de decisões** (D0 a D19) e relatórios antigos.

Os textos de UI que ainda citavam "Câmera" foram corrigidos (cores dinâmicas, biblioteca de LUTs, tutorial).

## Termos de encerramento do prompt
- 5 marcos feitos.
- O CI cobre `build` e `emulador`. O resultado de cada commit fica no Actions.
- Nenhum placeholder.
- Nenhum código de captura.
- Roteiro escrito.
- O STATUS não tem item "[não implementado]" deste prompt. O que ficou fora (GL no editor, saída PQ de vídeo, Baseline Profile) é decisão registrada.
