# Relatório final do prompt v2 (20/12/2026)

Os 6 marcos estão concluídos e o CI está verde: job `build` (lint, testes JVM, paridade Python, APK assinado de 5 MB, lista fechada de permissões) e job `emulador` (Android 15 emulado, 4 testes instrumentados). Nada disso rodou ainda num S25 Ultra. O que depende do aparelho está marcado abaixo e no `STATUS.md`.

## Pronto por marco

| Marco | Versão | Commit | Provado em CI | Depende do aparelho |
|---|---|---|---|---|
| N1 UI e arquitetura | v0.3.0 | a4cda31 | navegação nas 5 abas e Estúdio mantendo o estado ao recriar a Activity (emulador); preferências (JVM) | aparência, fonte a 200%, tela de abertura, arquivos recebidos |
| N2 LUTs | v0.4.0 | 428eef0 | parser, biblioteca, zip-slip, pilha, presets (JVM); importar e compor no Android (emulador) | prévia ≤ 300 ms, arrastar para reordenar |
| N3 Galeria | v0.5.0 | 1783b5b | índice, filtros, agrupamento (JVM); listar saídas e prévia de TIFF (emulador) | grade, detalhe, excluir, Abrir no Estúdio |
| N4 Foto | v0.6.0 | 17f72d6 | TIFF, LJ92, DNG, cor, demosaic 47 dB, Foto Log 540/1023, fusão ×1,82 (JVM); revelar DNG/JPEG em P3, Ultra HDR e TIFF Log (emulador) | captura Camera2, `DngCreator`, fusão real, Ultra HDR na tela |
| N5 Câmera | v0.7.0 | 54242f3 | Auto-ETTR e formatos (JVM) | HLG10 HEVC 10 bits, sincronia de áudio, térmica |
| N6 Acabamento | v1.0.0 | último da branch | Transcoder com vídeo sintético (emulador, caminho H.264/8 bits) | HEVC 10 bits no aparelho, partida a frio |

## Medido e diferente da meta
- **33³ × 65³:** o próprio look difere por ΔE médio 0,09 em cores naturais. A meta do prompt era < 0,05, e nenhuma LUT 33³ deste motor alcança isso, nem as do pack. A pilha de LUTs acrescenta só 0,003. A exportação usa 65³ (D14).
- **Fusão:** 8 × 12,5 MP em 1,2 s na JVM do contêiner (4 núcleos). Meta original: < 5 s no S25U, a confirmar.
- **Emulador** (CPU x86 emulada, não representa o aparelho): exportação a 0,1× tempo real em H.264 por software; prévia 33³ com LUT importado em 0,3 s.

## O que a Sondagem pode esconder no S25 Ultra, e por quê
A Samsung decide o que apps de terceiros recebem pelo Camera2 (D4). Por consenso de relatos (fonte isolada em alguns casos), e sem nada assumido no código:
- **Samsung Log em vídeo:** não existe API pública (D3, oficial). Fica pela câmera da Samsung com "Importar o último vídeo gravado".
- **50 e 200 MP, Expert RAW de 24 MP:** costumam ser exclusivos do app da Samsung. Quando não vêm, Máxima resolução não aparece, e o Revelar abre esses arquivos (JPEG de 200 MP em faixas, DNG do Expert RAW).
- **RAW em algumas lentes (3× e 5×):** pode não vir. Os modos RAW somem nessas lentes, com o motivo no Diagnóstico.
- **HLG10 e 120 fps:** só aparecem se o auto-teste provar. Sem HLG10 o vídeo sai em SDR 8 bits com aviso.
- **`GL_EXT_YUV_target` (leitura 10 bits direta):** se a GPU não oferecer, a conversão fica com o driver.

## Tags para o dono
Os comandos exatos estão em `STATUS.md`, seção "Tags a criar pelo dono" (v0.2.0 a v1.0.0). Cada tag gera a Release com o APK.

## Próximo passo
Rodar `docs/TESTE_NO_APARELHO.md` no S25 Ultra e mandar o Diagnóstico. As correções viram a v1.0.x.
