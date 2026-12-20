# Relatório S25 Ultra → look iPhone

*Data: 20/12/2026. Escrito para servir de base a um futuro app de foto e vídeo.*

**Legenda de confiança** usada em todo o documento:

- **[oficial]** documento do fabricante, ou fórmula conferida contra arquivo oficial;
- **[consenso]** várias fontes independentes concordam;
- **[isolada]** uma fonte ou relato de usuário;
- **[hipótese]** dedução minha, não verificada;
- **[medido]** calculado em código nesta execução.

---

## 1. Resumo executivo

**O pack.** São 51 LUTs `.cube` gerados em código a partir da fórmula oficial do Samsung Log. Cobrem 10 looks mais uma base neutra, e o look **CORINGA** vem em três intensidades (100/70/40%).

Cada look existe em três formas:

- **tudo-em-um** (Samsung Log → Rec.709), em 33³ e 65³;
- **variante celular**, gama 2.2;
- **só-look**, para editores que pedem dois passos.

**A validação.** Todos os arquivos foram relidos do disco e validados:

- o eixo cinza é monótono em todos;
- cores naturais nunca escurecem quando a exposição sobe;
- o erro de interpolação é invisível (ΔE Oklab×100 p99 < 0,8 em 33³ e < 0,3 em 65³);
- não há clip duro em cores naturais entre −2 e +2 EV.

**Base técnica confirmada.**

- Samsung Log é uma curva log10 com "S" no pé, em gamut **BT.2020 D65**. O cinza 18% fica no **código 540**, o preto no 128, e o sinal chega a 1,0 em 12,0 linear (≈ 6 stops acima do cinza). **[oficial]**
- O Blackmagic Camera para Android oferece Samsung Log como espaço de cor no S25 Ultra **[consenso de usuários; changelog oficial cita "Samsung Log calibrated LUTs"]**.
- O Blackmagic Camera só aceita LUT de 17/33 pontos **[consenso]**. Por isso o 33³ é o formato de monitoramento.

**O que é estimativa.** Não consegui baixar fotos nem clipes reais de iPhone e de S25 Ultra para medir lado a lado:

- o shell só alcança GitHub, npm e pip;
- os comparativos usam sliders ou iframes;
- o YouTube pede login.

Por isso a "tabela de diferenças" combina três coisas:

- a **medição** do gosto de cor da Apple através dos filtros do app Fotos (proxy) **[medido]**;
- **avaliações qualitativas** de DXOMARK, GSMArena, Tom's Guide e Prolost **[consenso/isolada]**;
- a minha **calibragem** **[hipótese]**.

**Limite principal.** Um LUT não reproduz o Smart HDR nem o tone mapping local do iPhone. O pack aproxima o *gosto de cor*, não o *processamento* (detalhes na seção 11).

---

## 2. Fatos confirmados do S25 Ultra

### 2.1 Samsung Log

| Item | Valor | Confiança / fonte |
|---|---|---|
| Curva | log10 em dois segmentos. Acima de 1% de reflectância: `y = 0.258984868·log10(x+0.0003645)+0.720504856`. Entre −0,05 e 0,01: segmento espelhado `y = −0.20942·log10(0.016904−x)−0.24597` (o "S" do pé). | [oficial]: White Paper 2025 via pacote `color-space` (CC0), conferido contra o "Samsung Log to Linear 1DLUT v1.0" (4096 entradas, erro 5,5e-13) |
| Pontos da tabela 1 | 0 → 0,125 (cód. 128) · 0,01 → 0,207 (211) · **0,18 → 0,528 (540)** · 0,90 → 0,709 (725) · 12,0 → 1,0 (1023) | [oficial] + [medido] (recalculado aqui) |
| Gamut | ITU-R BT.2020, branco D65 | [oficial] (página Samsung, CamCyclopedia, white paper p.7 citado por usuário) |
| Codec | HEVC 10-bit, até ~140 Mbps em 4K; APV só no S26 Ultra | [oficial] |
| Resoluções/fps em Log | Todas as traseiras: 8K30/24, UHD120/60/30/24, FHD120/60/30/24, HD30 | [oficial] (CamCyclopedia Samsung) |
| Modos | Pro Vídeo; também no modo Vídeo, ativando Log nas configurações da câmera | [oficial] |
| Monitoramento | Zebra (70–100) e false color (vermelho = sobre-exposição, verde-claro = cinza médio, roxo = sub-exposição) | [oficial] |
| LUTs oficiais | Log→Linear 1D v1.0, **Log→Rec709 3D v1.0**, pacote CineLUT Rec709 (12 LUTs: Blockbuster, Coming-of-age, Romance, Thriller × 3 intensidades) | [oficial] (nomes). **Não consegui baixá-los**: o domínio da Samsung é bloqueado no shell e o download exige conta Samsung. |
| One UI 8.5 | Preview de LUT na câmera, aplicar LUT na Galeria, pacote Cinematic LUT | [oficial] |
| Problemas relatados | 24p sai 23,88 fps com taxa variável; travamento ao aplicar correção em Log 8K na Galeria; aquecimento | [isolada] (Samsung Community) |

**Erro comum na internet.** Alguns tutoriais mandam configurar o Resolve com *input gamma* "Sony S-Log3" para o Samsung Log. **Isso está errado.**

- O cinza do S-Log3 fica no código 420; o do Samsung Log, no 540.
- Medi o efeito: o cinza sai em 0,685 em vez de ~0,41 (≈ +1,9 stop) e a pele gira +11°.

**[medido]**

### 2.2 Blackmagic Camera no S25 Ultra

- **Suporte.** O app suporta o S25, o S25+ e o S25 Ultra desde a versão 2.0 (jan/2025). **[oficial]**
- **Versão 3.1** (15/out/2025): Open Gate, proporção de tela selecionável e "Samsung Log calibrated LUTs on compatible devices". **[oficial]**
- **Versão 3.1.2:** levou Samsung Log ao Fold7/Flip7 e corrigiu o 8K no S25. **[oficial, changelog]**
- **Samsung Log no S25U.** Aparece como espaço de cor selecionável no S25U. No S24U não aparece, porque o uso por apps de terceiros está restrito aos aparelhos novos. **[consenso de usuários]**
- **Saída real com Samsung Log:**
  - HEVC (ou H.264) 10-bit;
  - mesma curva e mesmo gamut do app da Samsung **[hipótese forte: o app usa o modo do sistema]**;
  - bitrate em 4 níveis (Low → Max), sem valores em Mbps publicados **[consenso]**.
- **Limite de fps em Log.** No S26 Ultra, um usuário relata que Log e HLG só funcionam até 30 fps; acima disso o app grava em 709. **[isolada; não confirmado para o S25U, teste no seu aparelho]**
- **Estratégia recomendada.** Use o Blackmagic para 24/25/30 fps em Samsung Log, quando você quer shutter em ângulo, travar o WB, false color e LUT de monitoramento. Use o Pro Vídeo da Samsung para 60/120 fps em Log (até que você confirme se o Blackmagic faz isso no seu S25U) e quando quiser Super Steady.

### 2.3 Como o iPhone constrói o visual

**Apple Log**

- Pé quadrático e depois log2, em BT.2020. O cinza 18% fica em 0,488 (código ~500) e o sinal chega a 1,0 em 12,0, a mesma folga nominal do Samsung Log. **[oficial via colour-science] + [medido]**
- O **Apple Log 2** (iPhone 17 Pro) usa a mesma curva num gamut maior (Apple Wide Gamut). **[consenso]**

**Apple Log não é RAW.** A imagem já vem com denoise, tone mapping e ajuste de cor. O LUT oficial Apple Log→Rec.709 é "muito rico em contraste e saturação". **[Prolost]**

O LUT oficial só sai com login de desenvolvedor Apple, e não o obtive. **[consenso]**

**Vídeo padrão do iPhone**

- HDR Dolby Vision/HLG com tone mapping local.
- O WB tende ao **quente**: a DXOMARK descreve o iPhone 17 Pro como "warm white balance, pleasant color rendering".
- A pele às vezes sai quente e saturada demais (GSMArena).
- Os realces são mais bem controlados que no S25U (JK Mobiles, SammyFans, Notebookcheck).

**[consenso]**

**Gosto de cor da Apple medido (proxy).** Medi os filtros do app Fotos (macOS Photos 4). O **Vívido**:

- sobe a saturação em todas as faixas: amarelo +33%, magenta +30%, verde +22%, vermelho e laranja +15%, azul +12%;
- leva a pele para o dourado (+6° em Oklab);
- gira os azuis para o ciano (−11°);
- clareia o meio-tom.

**[medido]** É um filtro de foto, não o pipeline da câmera, então vale como *direção*, não como valor exato.

---

## 3. Anatomia do look iPhone

O que se tenta reproduzir, em ordem de importância:

1. **Pele quente e "dourada", nunca rosada.**
   - O iPhone empurra a pele para o laranja-amarelo.
   - O S25U às vezes a leva ao rosa/roxo em luz mista (DXOMARK).
   - No pack: um "ímã" de matiz em ~58° Oklab, com saturação de pele controlada.
2. **Cor viva com "vibrance".** Ganha mais o que é pouco saturado; o que já é saturado ganha pouco. Evita o neon.
3. **Contraste firme com sombras abertas.**
   - Meio-tom um pouco mais claro que uma conversão técnica: 0,439 contra 0,414 da Base 0.
   - Pé suave.
4. **Céu azul-ciano rico, sem roxo.**
   - Azuis girados ~6° para o ciano e escurecidos levemente.
   - Realces dessaturam aos poucos rumo ao branco.
5. **Rolloff de realce longo.**
   - Curva com "ombro" até 16× o cinza no Coringa.
   - Nada de clip duro (a conversão ingênua clipa entre +3 e +4 stops).
6. **WB levemente quente:** cerca de +250 K no Coringa.

**O que um LUT não alcança:** tone mapping local (céu e rosto equalizados separadamente), multi-quadro, HDR na tela (Dolby Vision) e a nitidez e o denoise da Apple.

---

## 4. Tabela de diferenças iPhone × Samsung (o que alimenta os LUTs)

### 4.1 Medido: curvas de codificação

{{CURVAS}}

### 4.2 Medido: proxy do gosto de cor Apple (filtros do app Fotos)

{{APPLE}}

### 4.3 Tabela de diferenças usada no CORINGA

Os valores aplicados são relativos à Base 0 neutra.

| Região | Saturação | Matiz (° Oklab) | Luz | Origem |
|---|---:|---:|---:|---|
| Vermelho | ×1,10 | +1 | — | ~65% do Vívido [medido] |
| Laranja / pele | ×1,08 geral; pele ×1,06 com "ímã" em 58° (força 0,55) | +3 | — | Vívido [medido] + DXOMARK/Tom's Guide (pele iPhone quente, S25U rosada) [consenso] |
| Amarelo | ×1,20 | +2 | +0,010 | Vívido [medido] |
| Verde / vegetação | ×1,13 | +1 | +0,006 | Vívido [medido] |
| Ciano | ×1,08 | +3 | −0,004 | Vívido [medido] |
| Azul / céu | ×1,10 | −6 | −0,012 | Vívido (−11°) moderado [medido] + "céu bonito" [hipótese] |
| Roxo / magenta | ×1,12 | −3 | — | Vívido [medido] |
| Global | ×1,06, com vibrance (joelho de croma 0,10–0,28) | — | — | [hipótese] |
| Sombras | saturação ×0,92 nas sombras (menos ruído de cor) | — | — | [hipótese] |
| Temperatura | +250 K (CAT02, luminância preservada) | — | — | DXOMARK: S25U "slightly cold cast" contra iPhone "warm" [consenso, com ressalva*] |
| Curva | cinza → 0,439; contraste 0,123 código/stop; ombro até 16× | — | — | Estimativa entre ACES 2.0 e AgX [medido nas referências] |
| Rolloff | 30% por canal + 70% norma max(RGB); dessaturação de realce 50% a partir de 0,75 | — | — | [hipótese, validada na carta] |

\* A DXOMARK também cita "slight warm color cast" do S25U numa cena. O cast do S25U varia por cena, então trate o +250 K como média. Para cenas que já saíram quentes, use o Coringa 70/40% ou o look 03.

**Lado Samsung (qualitativo).**

- Cast levemente frio em várias cenas.
- Pele rosada/roxa em luz difícil.
- Realces que às vezes estouram.
- Imagem mais nítida, porém "mais opaca" em retrato.
- Em paisagem, vários testes acham o S25U **mais** quente e vibrante que o iPhone. A diferença depende da cena, e o consenso é forte só em **pele** e **realces**.

---

## 5. Análise dos LUTs de referência e dos 4 vídeos

### 5.1 LUTs analisados em código (cartas sintéticas)

Fiz rampa de cinza de −8 a +7 stops, anel de 36 matizes, 10 tons de pele, ColorChecker, realces de +1 a +5 stops, rampa 10-bit e rampas de croma. As figuras estão em `analise/`: `etapa3_folha_contato.png` (todas as transformações na mesma carta) e `etapa3_curvas_tom.png`.

{{ETAPA3}}

*Notas sobre a tabela.*

- "Contraste no meio" é em código/stop para transformações de cena e em inclinação (adimensional) para LUTs de display.
- Sat. < 1 nas de cena é esperado, porque o croma Oklab cai junto com a luminância de saída. Compare as linhas entre si.
- Os HaldCLUT são 8-bit e têm micro-degraus.

**Não analisados, por falta de acesso ou licença:**

- Samsung Log→Rec709 3D v1.0 e CineLUT oficiais (download bloqueado);
- Apple Log→Rec709 oficial (exige login Apple);
- LUTs pagos dos vídeos (Umar Naqshbandi; Kirk Mihelakos).

**Conclusões que guiaram o pack:**

- **Conversão ingênua (clip):** o realce some entre +3 e +4 stops. Evite LUTs "grátis" sem tone mapping.
- **"S-Log3" no lugar de Samsung Log:** imagem ~1,9 stop clara e pele girada. É o erro mais comum.
- **ACES 2.0:** o mais estável em matiz (salto máx. 0,3°).
- **ACES 1.3:** mais contraste, e dessatura o realce rápido.
- **AgX:** meio-tom claro, rolloff suave, azuis girados para o ciano.
- **Khronos PBR Neutral:** saturado, mas com pouca folga de realce (2,6 stops até 95%).
- **Filme (Portra 400):** pele +32% e dourada.
- **Decisão do pack:** curva entre ACES 2.0 e AgX, norma max(RGB) para preservar o matiz, e vibrance.

### 5.2 Os 4 vídeos

Usei o navegador em nuvem para ler título, descrição, capítulos e transcrição automática. **Não assisti aos vídeos**, e a reprodução estava bloqueada.

| Vídeo | Status | O que foi extraído |
|---|---|---|
| [84sVo2O7lvc](https://youtu.be/84sVo2O7lvc): *Master Galaxy S26 Ultra APV LOG Color Grading – Better Than iPhone ProRes?* (Umar Naqshbandi, 06/03/2026) | **Lido** (descrição + transcrição) | **S26 Ultra**, não S25U. APV 422 HQ + Samsung Log, opção que o S25U não tem. No Resolve: CST de entrada Rec.2020/**Samsung Log** → DaVinci Wide Gamut/Intermediate; correção entre os CSTs (HDR global gain leve, gamma um pouco para baixo, color boost 1); nó HSV de "saturação subtrativa" (gamma do canal 2 +0,02); Film Look Creator preset 35mm com blend ~0,2 e bleach bypass leve; CST de saída para Rec.709; LUT criativo "Joker" com key output 0,25; segundo FLC só para halation, bloom e grão. Comparou com o iPhone 17 Pro Max em Apple Log 2: "faixa dinâmica praticamente igual", iPhone mais consistente entre lentes. LUT pago, não analisado. |
| [Whq4a2kTeD0](https://youtu.be/Whq4a2kTeD0): *S25 Ultra Cinematic Video using Log Profile* (JobilleTuts, 14/02/2025) | **Lido parcialmente** (só descrição; sem legendas) | Teste de Log no S25 Ultra em viagem a Mammoth, gradeado no Premiere Pro. **Não informa LUT nem configurações.** O resto da descrição são links de afiliado. |
| [kb_vrcIaDqM](https://youtu.be/kb_vrcIaDqM): *Samsung LOG – Samsung S25 Ultra \| DaVinci Resolve* (Tlong.Colour) | **Lido parcialmente** (descrição + miniatura; sem legendas) | S25 Ultra em 4K 30p, footage de Giuse Hoàng, gradeado no Resolve. A miniatura compara "Samsung LOG video × Apple LOG video". **Sem LUT, configurações ou método no texto.** |
| [iKp91FMj1Go](https://youtu.be/iKp91FMj1Go): *Shot on iPhone 18 Pro: Hong Kong \| 4K Apple ProRes Raw \| Opengate* (Kirktwo, 19/09/2026) | **Lido** (descrição; sem legendas) | Referência do **look-alvo**: iPhone 18 Pro Max, Open Gate, **app Blackmagic Camera**, Apple Log 2 em ProRes RAW, filtro ND, SSD, grip. Grade com LUT e PowerGrade pagos do autor (não analisados). fps, shutter e ISO não informados. |

**Lição dos vídeos para o S25U:**

- os autores sérios usam **CST com Samsung Log de verdade** e gradeiam *antes* do LUT criativo, aplicando o LUT com intensidade baixa (~25%);
- o pack segue isso: correção no nó anterior e Coringa em 70/40%;
- o vídeo de iPhone mostra que o "look iPhone cinematográfico" que circula hoje é feito com Blackmagic Camera, Log/RAW, ND e um LUT de grade. Não é o vídeo HDR automático.

---

## 6. Como o pack foi construído

### 6.1 Pipeline (código em `codigo/lookengine.py`)

1. **Decodificação.** Samsung Log (0–1, níveis "data") → linear de cena BT.2020, pela fórmula oficial.
2. **Exposição.** Em stops (0 em todos os looks; corrija no editor).
3. **Gamut.** BT.2020 → BT.709 por matriz exata, seguida de compressão suave de gamut no estilo ACES RGC, com limiares 0,815/0,803/0,880, limites 1,147/1,264/1,312 e potência 1,2.
4. **Balanço.** Temperatura e tint por CAT02 (von Kries), com a luminância do cinza preservada.
5. **Curva de tom.** `f = n·(x/(x+s))^g`, com pé `y = f²/(f+t)`. É resolvida para levar o cinza 0,18 ao alvo (`mid_out`) e `xw` ao branco. Aplicada sobre max(RGB), misturada com `pc_mix` da versão por canal.
6. **Realces.** Dessaturação rumo à luminância a partir de `hl_start`, controlada por `hl_desat`.
7. **Cor em Oklab LCh.** Saturação global; vibrance; ganho, giro de matiz e luz por faixa (7 centros: 25/55/100/145/200/262/330°, gaussianas de σ = 24°); ímã de pele; saturação de sombra; split-toning. Os neutros ficam protegidos (croma < 0,004 não gira).
8. **Mapeamento de gamut.** Reduz o croma a L constante (bisseção) até caber em [0,1]. Sem clip por canal.
9. **Fade e teto de branco.**
10. **Saída.** Gama 2.4 (BT.1886) por padrão. Na variante celular, gama 2.2: mesma luz de tela-alvo, só a codificação muda.

**Base 0.** Usa a mesma decodificação e o mesmo gamut. A curva é aplicada por canal (g 1,10, t 0,010, cinza → 0,12 de luz, branco em 12,0), sem edições de cor. Assim ela é invertível, e os LUTs "só-look" dependem disso.

**Intensidades do Coringa.** `saída = Base0 + k·(Coringa − Base0)`, com k = 1,0 / 0,7 / 0,4.

### 6.2 Parâmetros de cada look

{{PARAMS}}

### 6.3 Métricas medidas dos LUTs finais (33³, tudo-em-um)

{{PACKMETRICS}}

### 6.4 Validação (resumo; o completo está em `Validacao/VALIDACAO.md`)

{{VALID}}

---

## 7. Guia do Blackmagic Camera no S25 Ultra

### 7.1 Recursos e limitações

| Recurso | Blackmagic Camera (Android) | Pro Vídeo Samsung |
|---|---|---|
| Samsung Log | Sim no S25U, como espaço de cor [consenso] | Sim [oficial] |
| Log acima de 30 fps | Relato de que não (no S26U) [isolada]; teste | Sim: UHD60/120 em Log [oficial] |
| Shutter | Velocidade **ou ângulo** (1,1–360°), anti-flicker 50/60 Hz | Só velocidade |
| WB | Kelvin + tint, trava. Bug relatado no S25U: WB manual estranho/sépia [isolada] | Kelvin |
| Exposição | Zebra, **false color**, histograma, focus assist | Zebra e false color (One UI 7+) |
| LUT | Display LUT; importa 17/33 pt; Record LUT to Clip indisponível com Samsung Log [consenso] | LUTs embutidos (One UI 8.5) |
| Codec/bitrate | H.264/H.265, 4 níveis; proxy HD; APV só S26U | HEVC 10-bit até ~140 Mbps (4K) |
| Estabilização | Off / Standard (crop) / Optical. Sem Super Steady | Inclui Super Steady e Horizon Lock |
| Áudio | AAC 44,1/48 kHz, medidores VU/PPM, mic externo | USB/Bluetooth, zoom-in mic, 360 |
| Outros | Open Gate (4:3), proporção de tela, multicâmera remota, Blackmagic Cloud/sync com Resolve | Câmera lenta 120/240, Super Steady |

### 7.2 Configuração base recomendada

- **Espaço de cor:** Samsung Log. **Codec:** H.265, bitrate **High** (Max se o cartão ou SSD aguentar).
- **Resolução:** 4K. Open Gate se for recortar para vertical e horizontal.
- **Shutter:** 180°. **Anti-flicker:** 60 Hz no Brasil.
- **ISO:** o mais baixo possível; controle a luz com ND.
- **WB:** fixo em Kelvin (5600 sol, 3200–4000 interior). Confira o tint. Se o WB manual se comportar mal, use AWB e trave.
- **Foco:** manual com focus assist, ou toque e trave.
- **Lente:** 1× na maior parte do tempo; 5× para retrato. Evite zoom digital.
- **Estabilização:** Optical (Off no tripé ou gimbal).
- **Monitoramento:** Display LUT = `S25U_01_CORINGA_iPhone_Vivo_70pct_33.cube`. False color ligado: cinza no verde, pele 1 passo acima. Zebra 95%.
- **Áudio:** mic externo USB-C a 48 kHz. Picos em −12 dB.
- **Armazenamento:** interno, ou SSD USB-C (Camera Assistant da Samsung permite SSD no app nativo [oficial]).
- **Calor:** evite sol direto e capa grossa; desligue o proxy se esquentar.

### 7.3 Presets por situação

| Preset | Resolução / fps | Shutter | App | Notas |
|---|---|---|---|---|
| **4K24 cinematográfico** | UHD 24 (ou 25 em projeto PAL) | 180° (1/48–1/50) | Blackmagic, Samsung Log, H.265 High | ND variável de dia. Look 07/08 ou Coringa 70%. Confira se o arquivo sai com fps exato; se vier 23,88, converta no editor. |
| **4K60** | UHD 60 | 1/120 | **Pro Vídeo Samsung em Log** (o Blackmagic pode cair para 709 acima de 30 fps) | Esporte e movimento. Coringa ou look 02. |
| **Noite** | UHD 24/30 | 1/50–1/60 | Blackmagic Log, ISO até ~800 | Exponha a pele pelo false color sem medo de clarear o fundo. Look 05. Sem ND. Prefira lentes 1× (maior abertura). |
| **Câmera lenta** | UHD 120 (Log) ou modo Câmera Lenta 240 (sem Log) | 1/240 | Pro Vídeo Samsung | Precisa de muita luz. No 240 fps não há Log; use o look "só-look" ou nenhum. |
| **Retrato / entrevista** | UHD 24/30 | 180° | Blackmagic Log, 5× ou 3× | WB travado, look 06. Luz principal em 45°. |
| **Interior com LED** | UHD 30 | 1/60 (anti-flicker) | Blackmagic Log | Look 03. Confira o flicker antes de gravar. |

---

## 8. Guia de gravação por situação (resumo prático)

1. **Sempre:** Log, WB fixo, cinza no código ~540 (false color verde), pele 0,5–1 stop acima, zebra 95% como teto.
2. **Sol forte:** ND (o shutter de 180° exige isso). Proteja o céu. Look 02 ou Coringa.
3. **Contraluz:** exponha para a pele e deixe o céu ir até a zebra. O ombro longo do Coringa segura cerca de 5 stops acima do cinza.
4. **Interior:** escolha uma temperatura só (não misture luz de janela com LED quente). Look 03.
5. **Golden hour:** WB fixo em ~5000–5600 K para *manter* o dourado (o AWB o remove). Look 04.
6. **Noite:** não sub-exponha; prefira subir ISO a ficar 1 stop abaixo. Look 05.
7. **Na edição:** corrija exposição e WB **antes** do LUT. Use o 70% do Coringa como padrão e suba ou desça por cena.

---

## 9. Fotografia no S25 Ultra (rumo ao look iPhone)

- **12 MP (binado) é o melhor modo do dia a dia.** O 200 MP do S25U recebe menos HDR multi-quadro e menos redução de ruído, e em testes rendeu *menos* detalhe útil que o 12 MP. **[consenso: TechRadar, Tom's Guide]**
  - O S26 Ultra passou a ter HDR multi-quadro em 200 MP; o S25U não. **[SamMobile]**
- **50 MP** (grande-angular e tele 5×) dá mais detalhe em boa luz, com gradação de sombra diferente da do 12 MP. **[TechRadar]**
- **Expert RAW** grava DNG (até 200 MP) com HDR multi-quadro e, no S25, abertura virtual.
  - É o caminho para controlar cor e chegar perto do iPhone: revele o DNG no Lightroom, ou no próprio editor do Expert RAW, com WB +200–300 K, vibrance (não saturação), matiz da pele para o laranja e realces baixados.
  - **[oficial + hipótese de ajuste]**
- **Os `.cube` deste pack são para vídeo em Samsung Log.** Não servem direto em JPEG ou DNG. Como base para um preset de foto, use os valores da tabela 4.3. **[hipótese]**
- **Retrato:** o iPhone ganha em cor de pele e bokeh; o S25U em nitidez (tele 5×). Para pele mais quente no S25U, ajuste o tom no editor da Galeria ou no Lightroom. **[Tom's Guide]**

---

## 10. Suposições

Decidi sem perguntar e registro aqui o que assumi:

1. O vídeo é editado em Rec.709 SDR (não HDR). A saída padrão é gama 2.4, com variante 2.2 para celular.
2. O editor entrega ao LUT o sinal em níveis "data/full" normalizados (comportamento padrão do Resolve). Em apps que não convertem níveis de vídeo, o preto pode subir um pouco.
3. O Samsung Log do Blackmagic Camera é idêntico ao do app Samsung (mesma API do sistema). **[hipótese]**
4. A tabela de diferenças usa ~60–70% do filtro Vívido da Apple como alvo do Coringa. Mais que isso fica "filtro", menos fica "Samsung".
5. A pele-alvo fica em ~58° Oklab (laranja-dourado), definida pela média dos patches de pele e pela tendência do iPhone.
6. Os previews usam imagens de teste convertidas para um Samsung Log *sintético*.
7. Brasil = rede de 60 Hz: anti-flicker 60 Hz, shutter 1/60 ou 1/120 em interiores.
8. O look "Filme analógico" é intencionalmente bem dessaturado (sat. medida 0,66 contra 0,89 da Base).

---

## 11. Limitações

- **LUT ≠ processamento do iPhone.** Um LUT é global, sem contexto espacial. Não faz:
  - tone mapping local;
  - Smart HDR ou Deep Fusion;
  - segmentação de pele, céu ou fundo;
  - denoise nem nitidez;
  - HDR de tela (Dolby Vision).
- **Até onde dá para chegar perto:**
  - em cenas de contraste moderado e WB correto, o gosto de cor (pele, céu, verdes, contraste) fica próximo;
  - em contraluz forte, o iPhone vence pelo tone mapping local; no S25U será preciso máscara ou janela no editor;
  - em noite, o iPhone vence pelo multi-quadro.
- **Sem medição de footage real** iPhone × S25U (motivos na seção 1). A tabela 4.3 tem partes estimadas.
- **LUTs oficiais Samsung e Apple não analisados.**
- **Blackmagic:** limite de fps em Log e bug de WB não verificados no seu aparelho.
- **Os 4 vídeos não foram assistidos.** Só usei texto, metadados e transcrição. Dois deles não tinham informação técnica.
- **Cores só-BT.2020 extremas** (lasers, LEDs muito saturados) podem escurecer levemente com mais exposição (queda máxima de 0,027 de luma). Cores naturais, não.

---

## 12. Fontes

**Samsung**

- Samsung Developer, Samsung Log Video: https://developer.samsung.com/mobile/samsung-log-video.html
- Samsung CamCyclopedia, Log Video: https://r2.community.samsung.com/t5/CamCyclopedia/Log-Video/ba-p/19980205
- Fórmula do Samsung Log (constantes do white paper, CC0): pacote npm `color-space` 3.6.0, `spaces/samsunglog.js` (https://color-space.io/samsunglog)
- Samsung Community EU: gamut BT.2020 e "S-Log3": https://eu.community.samsung.com/t5/galaxy-s25-series/1-log-video-test-harder-than-it-looks-lumafusion/td-p/11746272/page/2
- Samsung Community EU: Blackmagic 3.1 e Samsung Log no S25U: https://eu.community.samsung.com/t5/galaxy-s25-series/opengate-amp-samsung-log-lut-support-added-to-blackmagic-camera/td-p/13434906
- Samsung Community US: 24p VFR: https://us.community.samsung.com/t5/Galaxy-S25/S25-Ultra-Unable-to-Achieve-Correct-Frame-Rate-of-24fps/m-p/3137502

**Blackmagic Camera**

- Business Wire, Blackmagic Camera for Android 2.0: https://www.businesswire.com/news/home/20250130649190/en/
- Newsshooter, versão 3.1: https://www.newsshooter.com/2025/10/15/blackmagic-camera-for-android-3-1-update/
- APKMirror, changelog 3.1.2: https://www.apkmirror.com/apk/blackmagic-design-inc/blackmagic-camera/blackmagic-camera-3-1-2-0010-release/
- Blackmagic, especificações técnicas: https://www.blackmagicdesign.com/se/products/blackmagiccamera/techspecs/W-APP-01
- Fórum Blackmagic, S26 Ultra (limites de fps): https://forum.blackmagicdesign.com/viewtopic.php?f=2&t=233901
- Fórum Blackmagic, S25 Ultra (WB): https://forum.blackmagicdesign.com/viewtopic.php?t=218017
- Samsung Photography Academy, Blackmagic no Galaxy: https://www.samsungphotographyacademy.com/blog/blackmagic-camera-samsung
- Bounce Color, LUTs no Blackmagic Camera: https://www.bouncecolor.com/blogs/blogs/blackmagic-camera-app-luts
- Luma Dune, LUT no Blackmagic Camera: https://lumadune.com/guides/how-to-use-apple-log-lut-blackmagic-camera

**Apple**

- Prolost, Apple Log: https://prolost.com/blog/applelog
- colour-science, Apple Log: https://github.com/colour-science/colour
- Apple Discussions, download do LUT Apple Log: https://discussions.apple.com/thread/256044678

**Testes e comparativos**

- DXOMARK, S25 Ultra: https://www.dxomark.com/samsung-galaxy-s25-ultra-camera-test/ e reteste https://www.dxomark.com/samsung-galaxy-s25-ultra-camera-test-retested/
- DXOMARK, iPhone 17 Pro: https://www.dxomark.com/apple-iphone-17-pro-camera-test/ ; selfie https://www.dxomark.com/apple-iphone-17-pro-selfie-test/ ; iPhone Air (comparação de WB) https://www.dxomark.com/apple-iphone-air-camera-test/
- GSMArena, iPhone 17 Pro: https://m.gsmarena.com/apple_iphone_17_pro-review-2887p5.php ; S25 Ultra https://www.gsmarena.com/samsung_galaxy_s25_ultra-review-2793p5.php
- Tom's Guide, retratos S25U × 16 Pro Max: https://www.tomsguide.com/phones/i-shot-professional-headshots-with-the-galaxy-s25-ultra-heres-how-it-compares-to-the-iphone-16-pro-max
- Tom's Guide, resolução máxima: https://www.tomsguide.com/phones/i-shot-full-resolution-photos-with-the-latest-iphone-pixel-galaxy-and-oneplus-to-see-if-it-really-makes-a-difference
- TechRadar, 200 MP: https://www.techradar.com/phones/i-tested-the-best-iphone-and-galaxy-cameras-and-more-heres-why-200mp-is-overkill-and-which-setting-id-recommend-instead
- TechRadar, 50 MP ultra-angular: https://www.techradar.com/phones/samsung-galaxy-phones/samsungs-galaxy-s25-ultra-brings-in-the-camera-upgrade-ive-been-waiting-for-apple-should-be-taking-notes
- Yahoo Tech, 17 Pro × S25U: https://tech.yahoo.com/phones/articles/iphone-17-pro-vs-galaxy-120005914.html
- SammyFans, comparação: https://www.sammyfans.com/2025/10/25/galaxy-s25-ultra-vs-iphone-17-pro-camera-comparison/
- JK Mobiles, comparação: https://jkmobiles.com/iphone-17-pro-vs-samsung-galaxy-s25-ultra-camera-comparison/
- SamMobile, 200 MP no S26U: https://www.sammobile.com/news/four-hidden-galaxy-s26-ultra-camera-improvements/

**LUTs e apps**

- LumaFusion, importação de LUT: https://luma-touch.helpscoutdocs.com/article/44-how-do-i-imports-luts-cube-and-3dl-files-into-lumafusion
- CapCut e LUTs: https://www.getly.store/blog/how-to-add-luts-in-capcut
- Referências analisadas: repositórios GitHub `EaryChow/AgX` (ACES 1.3/2.0, AgX, Filmic, PBR Neutral via OCIO) e `cedeber/hald-clut` (filtros Apple Fotos; RawTherapee Film Simulation, CC BY-SA 4.0). Usados só para análise.

**Vídeos:** os quatro links fornecidos (seção 5.2).

---

## 13. Insumos para o futuro app

### 13.1 Pipeline de cor (implementável em GPU)

```
captura (Samsung Log, HEVC/APV 10-bit, BT.2020)
 └─ decodificar: x = 10^((y−0.720504856)/0.258984868) − 0.0003645   (y ≥ 0.206561909)
                 x = 0.016904 − 10^((y+0.24597)/−0.20942)          (0 ≤ y < 0.206561909)
 └─ exposição (×2^EV) → matriz BT.2020→709 → compressão de gamut (RGC)
 └─ WB (CAT02) → curva de tom paramétrica (g, t, mid_out, xw) em max(RGB) + pc_mix por canal
 └─ Oklab LCh: sat, vibrance, 7 faixas (ganho/matiz/luz), ímã de pele, split-tone, saturação de sombra
 └─ gamut map (croma a L constante) → fade → OETF (2.4 / 2.2 / sRGB / HLG-PQ no futuro)
```

- **No preview em tempo real:** gere o `.cube` 33³ no próprio aparelho a partir dos parâmetros e aplique como textura 3D com interpolação tetraédrica (ou trilinear) no shader.
- **Na exportação:** rode a matemática exata (sem LUT), ou use o 65³.
- **Constantes da Apple Log** (para importar footage de iPhone): R0 = −0,05641088, Rt = 0,01, c = 47,28711236, β = 0,00964052, γ = 0,08550479, δ = 0,69336945.

### 13.2 O que o app precisa controlar

- **Captura:**
  - escolher Samsung Log (via API usada pelo Blackmagic; **[hipótese]** Camera2 com extensão ou SDK da Samsung, a investigar);
  - fps exato (evitar VFR 23,88), shutter em ângulo, ISO, WB em K + tint com trava;
  - foco e exposição travados, lente física, estabilização, bitrate, áudio externo, armazenamento em SSD.
- **Exposição:**
  - false color calibrado para **Samsung Log**: cinza = 540, pele = 580–620, zebra 95% ≈ 5,4 stops acima do cinza;
  - histograma em stops; aviso de clip por canal.
- **Look:**
  - os 11 presets como dados (JSON com os parâmetros da seção 6.2) e sliders de intensidade (mistura com a Base);
  - controles de "pele quente", "céu", "contraste" e "realce" mapeados aos parâmetros;
  - monitoramento LUT on/off; gravar Log limpo sempre, com o look como metadado.
- **Foto:**
  - DNG multi-quadro (o Expert RAW faz isso); 12 MP por padrão; 50/200 MP só em luz forte;
  - o mesmo motor de cor aplicado ao DNG revelado (em linear de cena 709).
- **Qualidade:**
  - os validadores deste projeto (monotonicidade por exposição, eixo neutro, clip em ColorChecker, ΔE de interpolação) como testes automáticos de cada preset.

### 13.3 Arquivos úteis no pacote

- `codigo/colorlib.py`: Samsung Log, Apple Log, matrizes, Oklab, CAT02, leitura/escrita de `.cube` e HaldCLUT, interpolação tetraédrica.
- `codigo/lookengine.py`: o motor de look. `codigo/presets.py`: parâmetros.
- `codigo/analise.py` e `codigo/validar.py`: métricas e validação. `codigo/build_pack.py`: gera o pack.
- `analise/`: tabelas, gráficos e folha de contato das Etapas 2 e 3.
- `notas/`: notas salvas ao fim de cada etapa.
