# STATUS

*Atualizado: 20/12/2026, marco M2.*

Legenda: **[testado no CI]** passou em teste automatizado · **[precisa de teste no aparelho]** compila, lógica pronta, nunca rodou num S25U · **[não implementado]**.

## Feito
- M0: pesquisa, matriz de viabilidade e decisões em `docs/DECISOES.md`.
- **M1 (v0.1.0)**
  - Motor de cor em Kotlin (`core-color`):
    - paridade com o Python: ΔE médio ≈ 4e-11 (meta < 0,3) **[testado no CI]**;
    - `.cube` 33³/65³ iguais aos do pack **[testado no CI]**;
    - validadores do relatório (eixo cinza monótono, exposição monótona no ColorChecker, cinza 18% → 0,414/0,439) **[testado no CI]**.
  - Pipeline GL (`core-gl`): LUT RGBA32F + tetraédrica em GLSL, intensidade por mistura com a Base 0, entradas Samsung Log/HLG/Apple Log/Rec.709/linear, false color, zebra no sinal gravado, peaking, escopos **[precisa de teste no aparelho]**.
  - Sondagem (`probe`) **[precisa de teste no aparelho]**:
    - inventário: todas as câmeras (inclusive físicas), todas as chaves, mapas de stream (inclusive resolução máxima), DynamicRangeProfiles, alta velocidade, codificadores, GPU e térmica;
    - auto-teste real com fps medido;
    - varredura de ruído por ISO;
    - JSON + relatório para compartilhar.
  - App: tela inicial, permissões, "Gravar em Log" (abre a Câmera Samsung) **[precisa de teste no aparelho]**.
  - CI: lint, testes, verificação Python→golden, APK assinado, tamanho, **lista fechada de permissões** **[testado no CI]**.
- **M2 (v0.2.0): Estúdio**
  - Importar um ou vários vídeos pelo seletor do sistema ou por "Compartilhar" de outro app. Leitura de cor, 10-bit, rotação, fps medido e VFR (`MediaInfo`) **[precisa de teste no aparelho]**.
  - Preview com o look em tempo real **[precisa de teste no aparelho]**:
    - controles: look, intensidade, exposição, curva de entrada (auto/forçada), gama 2,4/2,2;
    - ajustes finos no motor: temperatura, tint, saturação, contraste, realces, pele, céu;
    - monitoramento: Look/Base/Original, falsa cor, zebra, foco, histograma em stops e forma de onda.
  - Catálogo de looks + ajustes (`LookCatalog`) **[testado no CI]**.
  - Exportação HEVC Main10 Rec.709 (LUT 65³) com áudio copiado, fps constante opcional, taxa, all-intra e fallbacks com aviso. Fila em serviço `mediaProcessing` com notificação, cancelamento e pausa térmica **[precisa de teste no aparelho]**.
  - Exportar `.cube` 65³ do look atual (com ajustes e intensidade) **[precisa de teste no aparelho]**. O gerador é **[testado no CI]**.

## Pendente
- **Testar no S25U**: preview 4K ≥ 30 fps, exportação 4K24 ≥ 1× tempo real, rotação em retrato, 10-bit real na saída (conferir com MediaInfo no PC), etiqueta de cor do Samsung Log.
- Estúdio:
  - entrada PQ/HDR10 **[não implementado]**;
  - lembrar o último look e ajustes entre aberturas **[não implementado]**;
  - teste instrumentado do transcodificador num emulador do CI **[não implementado]**.
- M3 Câmera, M4 Foto, M5, M6 (roadmap em `docs/DECISOES.md`).
- **Tags/Releases**: o proxy das sessões do Claude recusa criar tags (push e API). O dono cria em GitHub > Releases > "Draft a new release": tag `v0.1.0` com alvo no commit `00462e2` (M1) e tag `v0.2.0` com alvo na branch `claude/peaceful-wozniak-rt6v55` (M2). O CI roda na tag e anexa o APK assinado à Release (se ela já existir, só faz o upload). Se o CI não disparar, use Actions > CI > "Run workflow" escolhendo a tag.
- Proteção da branch `main`: o dono precisa fazer em Settings > Branches (a integração desta sessão não altera regras do repositório).

## Próximo passo
M3 — Câmera: controles manuais Camera2 (ISO/obturador/foco/WB), gravação HLG10 HEVC 10-bit, monitoramento com o mesmo pipeline GL, Auto-ETTR usando o ISO recomendado pela Sondagem.
