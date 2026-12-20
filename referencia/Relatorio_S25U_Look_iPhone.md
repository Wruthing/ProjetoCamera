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
- cores naturais praticamente nunca escurecem quando a exposição sobe (no máximo 0,2% das cores testadas, com quedas menores que 1 código de 8 bits);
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

| Stops vs cinza 18% | Linear | Samsung Log (0-1) | código 10-bit | Apple Log (0-1) | código 10-bit |
|---:|---:|---:|---:|---:|---:|
| -8 | 0.0007 | 0.129 | 132 | 0.154 | 158 |
| -7 | 0.0014 | 0.133 | 136 | 0.158 | 162 |
| -6 | 0.0028 | 0.142 | 145 | 0.166 | 170 |
| -5 | 0.0056 | 0.162 | 166 | 0.182 | 186 |
| -4 | 0.0112 | 0.219 | 224 | 0.216 | 221 |
| -3 | 0.0225 | 0.296 | 302 | 0.269 | 276 |
| -2 | 0.0450 | 0.373 | 381 | 0.335 | 342 |
| -1 | 0.0900 | 0.450 | 460 | 0.409 | 418 |
| +0 | 0.1800 | 0.528 | 540 | 0.488 | 500 |
| +1 | 0.3600 | 0.606 | 620 | 0.571 | 584 |
| +2 | 0.7200 | 0.684 | 699 | 0.654 | 670 |
| +3 | 1.4400 | 0.762 | 779 | 0.739 | 756 |
| +4 | 2.8800 | 0.839 | 859 | 0.824 | 843 |
| +5 | 5.7600 | 0.917 | 939 | 0.910 | 930 |
| +6 | 11.5200 | 0.995 | 1018 | 0.995 | 1018 |
| +7 | 23.0400 | 1.073 | 1098 | 1.080 | 1105 |

Resumo: Samsung Log guarda o cinza ~40 códigos acima do Apple Log (540 × 500), tem preto em 128 (Apple 154) e ~80 códigos/stop no meio (Apple ~83). Ambos atingem 1,0 em 12,0 linear (≈ 6,06 stops acima do cinza). **Mesma folga nominal de realce** — a diferença prática está no sensor e no processamento, não na curva. Gráfico: `analise/etapa2_curvas_log.png`.

### 4.2 Medido: proxy do gosto de cor Apple (filtros do app Fotos)

| Filtro (proxy Apple) | Região | Saturação (x) | Desvio de matiz (°) | ΔL Oklab |
|---|---|---:|---:|---:|
| Apple Vívido (Intense) | vermelho | 1.15 | +1.1 | +0.081 |
| Apple Vívido (Intense) | laranja/pele | 1.15 | +6.2 | +0.088 |
| Apple Vívido (Intense) | amarelo | 1.33 | +3.5 | +0.102 |
| Apple Vívido (Intense) | verde | 1.22 | +2.3 | +0.106 |
| Apple Vívido (Intense) | ciano | 1.14 | +6.7 | +0.075 |
| Apple Vívido (Intense) | azul/céu | 1.12 | -11.2 | +0.042 |
| Apple Vívido (Intense) | roxo/magenta | 1.30 | -5.7 | +0.029 |
| Apple Vívido (Intense) | **pele (8 tons)** | 1.14 | +5.9 | +0.060 |
| Apple Vívido (Intense) | cinza: inclinação meio-tom / preto / branco | 1.03 | tinta a=-0.0025 b=-0.0022 | 0.014 / 0.956 |
| Apple Vívido Quente (Intense Warm) | vermelho | 1.11 | +8.7 | +0.057 |
| Apple Vívido Quente (Intense Warm) | laranja/pele | 1.26 | -3.6 | +0.075 |
| Apple Vívido Quente (Intense Warm) | amarelo | 1.32 | -19.3 | +0.088 |
| Apple Vívido Quente (Intense Warm) | verde | 0.84 | -21.6 | +0.059 |
| Apple Vívido Quente (Intense Warm) | ciano | 0.69 | -4.8 | +0.035 |
| Apple Vívido Quente (Intense Warm) | azul/céu | 1.00 | -15.1 | +0.016 |
| Apple Vívido Quente (Intense Warm) | roxo/magenta | 1.04 | +12.0 | +0.011 |
| Apple Vívido Quente (Intense Warm) | **pele (8 tons)** | 1.31 | -1.0 | +0.053 |
| Apple Vívido Quente (Intense Warm) | cinza: inclinação meio-tom / preto / branco | 1.06 | tinta a=+0.0196 b=+0.0218 | 0.034 / 0.962 |
| Apple Dramático Quente (Spectacular Warm) | vermelho | 1.05 | +11.5 | -0.029 |
| Apple Dramático Quente (Spectacular Warm) | laranja/pele | 1.02 | -4.4 | -0.053 |
| Apple Dramático Quente (Spectacular Warm) | amarelo | 0.67 | -18.4 | -0.065 |
| Apple Dramático Quente (Spectacular Warm) | verde | 0.77 | -2.2 | -0.073 |
| Apple Dramático Quente (Spectacular Warm) | ciano | 1.11 | -18.3 | -0.016 |
| Apple Dramático Quente (Spectacular Warm) | azul/céu | 0.55 | -39.4 | +0.020 |
| Apple Dramático Quente (Spectacular Warm) | roxo/magenta | 0.82 | +18.8 | -0.030 |
| Apple Dramático Quente (Spectacular Warm) | **pele (8 tons)** | 1.12 | -1.2 | -0.054 |
| Apple Dramático Quente (Spectacular Warm) | cinza: inclinação meio-tom / preto / branco | 1.24 | tinta a=+0.0093 b=+0.0212 | 0.030 / 0.956 |

Gráfico: `analise/etapa2_apple_sat_por_matiz.png`. Saturação = croma Oklab saída/entrada; matiz em graus Oklab (positivo = rumo ao amarelo/verde; negativo = rumo ao magenta/vermelho para pele e rumo ao ciano para azuis).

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

| LUT / transformação | Domínio | Grade | Cinza 18% → código | Contraste no meio (código/stop ou inclinação) | Preto | Stops até 95% | Sat. média | Pele: matiz entrada→saída (°) / sat | Croma máx. eixo neutro | Maior salto de matiz (°) | Salto 10-bit máx | Monótono |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| Pack 0 — Base neutra (este projeto) | scene | analítico/OCIO | 0.413 | 0.121 | 0.000 | 4.8 | 0.89 | 50→54 / 0.80 | 0.0000 | 1.5 | 2 | sim |
| ACES 1.3 SDR Rec.1886 (OCIO) | scene | analítico/OCIO | 0.390 | 0.171 | 0.000 | 4.4 | 1.04 | 50→52 / 0.92 | 0.0000 | 1.5 | 3 | sim |
| ACES 2.0 SDR Rec.1886 (OCIO) | scene | analítico/OCIO | 0.383 | 0.131 | 0.000 | 5.1 | 0.92 | 50→50 / 0.82 | 0.0000 | 0.3 | 2 | sim |
| AgX Base Rec.1886 (EaryChow) | scene | analítico/OCIO | 0.489 | 0.144 | 0.000 | 5.1 | 0.93 | 50→51 / 0.82 | 0.0000 | 2.1 | 2 | sim |
| AgX Punchy Rec.1886 | scene | analítico/OCIO | 0.380 | 0.124 | 0.022 | 5.7 | 0.86 | 50→53 / 0.86 | 0.0000 | 2.0 | 2 | sim |
| Khronos PBR Neutral (sRGB) | scene | analítico/OCIO | 0.411 | 0.184 | 0.000 | 2.6 | 1.24 | 50→52 / 1.19 | 0.0000 | 1.1 | 4 | sim |
| Filmic Blender Base (sRGB) | scene | analítico/OCIO | 0.500 | 0.135 | 0.000 | 4.5 | 0.97 | 50→57 / 0.82 | 0.0000 | 1.4 | 2 | sim |
| Conversão ingênua (clip, sem tone map) | scene | analítico/OCIO | 0.409 | 0.158 | 0.000 | 2.3 | 1.14 | 50→49 / 1.16 | 0.0000 | 1.7 | 4 | sim |
| ERRO comum: Samsung Log lido como S-Log3 | scene | analítico/OCIO | 0.685 | 0.195 | 0.032 | 3.1 | 1.18 | 50→61 / 0.84 | 0.0000 | 0.7 | 3 | sim |
| Apple Fotos — Vívido | display | 144³ (HaldCLUT) | 0.574 | 0.935 | 0.014 | — | 1.26 | 50→54 / 1.20 | 0.0140 | 2.5 | 2 | sim |
| Apple Fotos — Vívido Quente | display | 144³ (HaldCLUT) | 0.532 | 1.122 | 0.034 | — | 1.11 | 50→50 / 1.41 | 0.0483 | 11.3 | 2 | sim |
| Apple Fotos — Dramático Quente | display | 144³ (HaldCLUT) | 0.383 | 1.122 | 0.030 | — | 0.84 | 50→50 / 1.21 | 0.0467 | 4.6 | 2 | sim |
| RT Film — Kodak Portra 400 | display | 144³ (HaldCLUT) | 0.579 | 1.122 | 0.016 | — | 1.10 | 50→52 / 1.28 | 0.0072 | 2.0 | 3 | sim |
| RT Film — Fuji 400H | display | 144³ (HaldCLUT) | 0.561 | 1.122 | 0.017 | — | 0.96 | 50→50 / 1.25 | 0.0145 | 2.8 | 3 | sim |
| RT Film — Kodak Ektar 100 | display | 256³ (HaldCLUT) | 0.455 | 1.000 | 0.000 | — | 0.95 | 50→46 / 1.01 | 0.0025 | 2.6 | 2 | sim |
| RT Film — Kodak Kodachrome 64 | display | 144³ (HaldCLUT) | 0.509 | 1.122 | 0.000 | — | 0.86 | 50→39 / 0.96 | 0.0219 | 4.6 | 3 | sim |

| LUT | vermelho | laranja/pele | amarelo | verde | ciano | azul/céu | roxo/magenta |
|---|---:|---:|---:|---:|---:|---:|---:|
| Pack 0 — Base neutra (este projeto) | 0.85 (-1°) | 0.89 (+3°) | 0.94 (+1°) | 0.91 (-0°) | 0.91 (-1°) | 0.83 (-3°) | 0.87 (+0°) |
| ACES 1.3 SDR Rec.1886 (OCIO) | 0.98 (+1°) | 1.01 (-2°) | 0.98 (-2°) | 1.10 (+1°) | 1.04 (+0°) | 1.11 (-1°) | 1.12 (-0°) |
| ACES 2.0 SDR Rec.1886 (OCIO) | 0.92 (+0°) | 0.92 (+0°) | 0.91 (+0°) | 0.93 (+0°) | 0.86 (-0°) | 0.91 (-0°) | 0.92 (+0°) |
| AgX Base Rec.1886 (EaryChow) | 0.89 (+2°) | 1.00 (+1°) | 1.03 (-3°) | 0.93 (-2°) | 0.97 (+1°) | 0.84 (-6°) | 0.80 (-2°) |
| AgX Punchy Rec.1886 | 0.86 (+2°) | 0.94 (+3°) | 0.97 (-2°) | 0.85 (-2°) | 0.91 (+0°) | 0.85 (-7°) | 0.77 (-2°) |
| Khronos PBR Neutral (sRGB) | 1.24 (+1°) | 1.25 (+2°) | 1.22 (+1°) | 1.27 (-1°) | 1.10 (-0°) | 1.21 (-1°) | 1.24 (+0°) |
| Filmic Blender Base (sRGB) | 0.89 (-1°) | 0.97 (+7°) | 1.09 (+3°) | 1.02 (+0°) | 1.05 (-1°) | 0.85 (-5°) | 0.92 (+0°) |
| Conversão ingênua (clip, sem tone map) | 1.17 (+1°) | 1.14 (-2°) | 1.07 (-1°) | 1.11 (-0°) | 1.01 (+1°) | 1.16 (+0°) | 1.15 (+0°) |
| ERRO comum: Samsung Log lido como S-Log3 | 0.99 (+0°) | 1.18 (+9°) | 1.34 (+2°) | 1.21 (-1°) | 1.21 (-2°) | 0.92 (-8°) | 1.11 (+2°) |
| Apple Fotos — Vívido | 1.26 (+1°) | 1.26 (+5°) | 1.47 (+4°) | 1.31 (+3°) | 1.16 (+7°) | 1.17 (-10°) | 1.42 (-4°) |
| Apple Fotos — Vívido Quente | 1.30 (+10°) | 1.45 (-4°) | 1.42 (-21°) | 0.86 (-27°) | 0.73 (-3°) | 1.11 (-16°) | 1.10 (+17°) |
| Apple Fotos — Dramático Quente | 1.14 (+11°) | 1.08 (-4°) | 0.67 (-22°) | 0.80 (-2°) | 1.11 (-16°) | 0.70 (-41°) | 0.84 (+18°) |
| RT Film — Kodak Portra 400 | 1.10 (+2°) | 1.32 (+7°) | 1.18 (+3°) | 0.91 (+8°) | 1.16 (-2°) | 0.95 (-9°) | 0.94 (+5°) |
| RT Film — Fuji 400H | 1.06 (+5°) | 1.30 (+5°) | 1.23 (-1°) | 0.96 (-2°) | 0.92 (-2°) | 0.82 (+12°) | 0.88 (+11°) |
| RT Film — Kodak Ektar 100 | 1.14 (+4°) | 1.06 (+1°) | 0.95 (+2°) | 0.85 (+12°) | 1.08 (+7°) | 0.89 (-7°) | 0.81 (+13°) |
| RT Film — Kodak Kodachrome 64 | 1.01 (-2°) | 0.96 (-11°) | 0.74 (-18°) | 0.53 (+13°) | 0.88 (+18°) | 0.86 (+2°) | 0.86 (+4°) |

Realces (cena): croma Oklab de laranja e azul-céu a +1..+5 stops; nº de passos com algum canal ≥ 0.999

| LUT | laranja croma +1→+5 | clip | céu croma +1→+5 | clip |
|---|---|---:|---|---:|
| Pack 0 — Base neutra (este projeto) | [0.082, 0.085, 0.079, 0.065, 0.046] | 0 | [0.065, 0.06, 0.049, 0.034, 0.022] | 0 |
| ACES 1.3 SDR Rec.1886 (OCIO) | [0.098, 0.094, 0.064, 0.036, 0.02] | 0 | [0.082, 0.054, 0.029, 0.016, 0.009] | 0 |
| ACES 2.0 SDR Rec.1886 (OCIO) | [0.08, 0.076, 0.064, 0.047, 0.029] | 0 | [0.065, 0.055, 0.041, 0.026, 0.015] | 0 |
| AgX Base Rec.1886 (EaryChow) | [0.076, 0.06, 0.045, 0.034, 0.025] | 0 | [0.052, 0.04, 0.03, 0.023, 0.017] | 0 |
| AgX Punchy Rec.1886 | [0.084, 0.074, 0.057, 0.043, 0.032] | 0 | [0.064, 0.051, 0.038, 0.029, 0.022] | 0 |
| Khronos PBR Neutral (sRGB) | [0.118, 0.12, 0.094, 0.065, 0.041] | 0 | [0.106, 0.103, 0.08, 0.056, 0.035] | 0 |
| Filmic Blender Base (sRGB) | [0.085, 0.079, 0.066, 0.049, 0.033] | 0 | [0.06, 0.05, 0.037, 0.024, 0.014] | 0 |
| Conversão ingênua (clip, sem tone map) | [0.115, 0.128, 0.119, 0.032, 0.0] | 4 | [0.11, 0.086, 0.037, 0.0, 0.0] | 4 |
| ERRO comum: Samsung Log lido como S-Log3 | [0.081, 0.046, 0.025, 0.014, 0.007] | 2 | [0.038, 0.02, 0.011, 0.006, 0.001] | 2 |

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

| Look | warm (K) | tint | g | t | cinza→luz | xw | pc_mix | hl_desat | sat | sombra | pele (força/alvo/sat) | ganhos por faixa | giros de matiz (°) | split | fade |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 01_CORINGA_iPhone_Vivo | +250 | +0.000 | 1.12 | 0.012 | 0.14 | 16.0 | 0.3 | 0.5 | 1.06 | 0.92 | 0.55/58°/1.06 | red×1.10, orange×1.08, yellow×1.20, green×1.13, cyan×1.08, blue×1.10, magenta×1.12 | red +1, orange +3, yellow +2, green +1, cyan +3, blue -6, magenta -3 | — | 0.0 |
| 02_Dia_Externa_Vivo | +150 | +0.000 | 1.2 | 0.012 | 0.135 | 18.0 | 0.3 | 0.55 | 1.08 | 0.95 | 0.55/58°/1.06 | red×1.10, orange×1.08, yellow×1.22, green×1.16, cyan×1.12, blue×1.16, magenta×1.12 | red +1, orange +3, yellow +2, green -2, cyan +3, blue -7, magenta -3 | — | 0.0 |
| 03_Interior_Luz_Artificial | -150 | -0.002 | 1.06 | 0.008 | 0.145 | 14.0 | 0.25 | 0.45 | 1.03 | 0.85 | 0.75/58°/1.02 | red×1.10, orange×1.00, yellow×1.05, green×1.00, cyan×1.08, blue×1.10, magenta×1.12 | red +1, orange +3, yellow -2, green +1, cyan +3, blue -6, magenta -3 | — | 0.0 |
| 04_Golden_Hour | +450 | +0.000 | 1.12 | 0.012 | 0.135 | 16.0 | 0.35 | 0.4 | 1.08 | 1.0 | 0.6/58°/1.08 | red×1.10, orange×1.14, yellow×1.18, green×1.13, cyan×0.95, blue×0.95, magenta×1.12 | red +1, orange +3, yellow -3, green +1, cyan +3, blue -6, magenta -3 | S(-0.004, -0.006) H(0.006, 0.014) | 0.0 |
| 05_Noite_Cidade | -100 | +0.000 | 1.16 | 0.02 | 0.11 | 22.0 | 0.25 | 0.6 | 1.05 | 0.7 | 0.7/58°/1.06 | red×1.10, orange×1.04, yellow×1.20, green×1.13, cyan×1.08, blue×1.10, magenta×1.12 | red +1, orange +3, yellow +2, green +1, cyan +3, blue -6, magenta -3 | S(-0.006, -0.01) H(0.003, 0.006) | 0.0 |
| 06_Retrato_Pele | +200 | +0.000 | 1.06 | 0.01 | 0.145 | 16.0 | 0.25 | 0.55 | 1.03 | 0.95 | 0.85/58°/1.04 | red×1.04, orange×1.08, yellow×1.20, green×1.13, cyan×1.08, blue×1.10, magenta×1.00 | red +1, orange +3, yellow +2, green +1, cyan +3, blue -6, magenta -3 | — | 0.0 |
| 07_Cinematografico_Suave | +100 | +0.000 | 1.12 | 0.012 | 0.12 | 16.0 | 0.35 | 0.55 | 0.96 | 1.0 | 0.7/58°/1.02 | green×0.90, yellow×1.00, blue×1.00, cyan×1.02, orange×1.05 | green -8, blue -6, cyan -4 | S(-0.01, -0.01) H(0.006, 0.01) | 0.015 |
| 08_Cinematografico_Dramatico | +50 | +0.000 | 1.32 | 0.022 | 0.11 | 18.0 | 0.35 | 0.6 | 1.0 | 0.9 | 0.7/58°/1.05 | green×0.80, yellow×0.95, orange×1.10, cyan×1.08, blue×1.00, magenta×0.85 | green -10, blue -14, cyan -6, yellow -6 | S(-0.016, -0.014) H(0.008, 0.014) | 0.0 |
| 09_Filme_Analogico | +200 | +0.000 | 1.14 | 0.01 | 0.125 | 18.0 | 0.6 | 0.45 | 0.92 | 1.0 | 0.6/58°/1.05 | green×0.85, blue×0.90, cyan×0.95, orange×1.08, red×1.04, yellow×1.00 | green -12, blue -10, yellow -5, red +3 | S(-0.004, 0.002) H(0.004, 0.012) | 0.035 |
| 10_Documentario_Baixo_Contraste | +0 | +0.000 | 0.96 | 0.006 | 0.13 | 22.0 | 0.3 | 0.4 | 0.95 | 1.0 | 0.4/58°/1.0 | red×1.10, orange×1.08, yellow×1.20, green×1.13, cyan×1.08, blue×1.10, magenta×1.12 | blue -3, orange +2 | — | 0.01 |
| 00 Base neutra | 0 | 0 | 1.10 | 0.010 | 0.12 | 12 | 1.0 (por canal) | 0 | 1 | 1 | — | — | — | — | 0 |

### 6.3 Métricas medidas dos LUTs finais (33³, tudo-em-um)

| LUT (33³) | Cinza 18% → código | −1 / +1 stop | Contraste (código/stop) | Stops até 95% | Sat. média | Pele: matiz saída / sat | vermelho | laranja/pele | amarelo | verde | ciano | azul/céu | roxo/mag. |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 00_Base_Neutra_Log-Rec709 | 0.414 | 0.303 / 0.542 | 0.118 | 4.8 | 0.89 | 54° / 0.80 | 0.85 | 0.89 | 0.94 | 0.92 | 0.91 | 0.83 | 0.87 |
| 01_CORINGA_iPhone_Vivo_100pct | 0.439 | 0.323 / 0.571 | 0.123 | 4.6 | 1.07 | 55° / 1.03 | 1.06 | 1.08 | 1.18 | 1.15 | 1.07 | 0.99 | 1.05 |
| 01_CORINGA_iPhone_Vivo_40pct | 0.424 | 0.311 / 0.554 | 0.120 | 4.7 | 0.96 | 54° / 0.89 | 0.93 | 0.96 | 1.04 | 1.01 | 0.99 | 0.89 | 0.94 |
| 01_CORINGA_iPhone_Vivo_70pct | 0.432 | 0.317 / 0.562 | 0.122 | 4.7 | 1.02 | 55° / 0.96 | 1.00 | 1.02 | 1.11 | 1.08 | 1.03 | 0.94 | 1.00 |
| 02_Dia_Externa_Vivo | 0.433 | 0.313 / 0.569 | 0.128 | 4.6 | 1.09 | 54° / 1.05 | 1.08 | 1.10 | 1.21 | 1.20 | 1.08 | 1.08 | 1.09 |
| 03_Interior_Luz_Artificial | 0.447 | 0.335 / 0.574 | 0.119 | 4.7 | 0.99 | 54° / 0.89 | 0.97 | 0.94 | 0.99 | 0.99 | 1.08 | 1.02 | 1.02 |
| 04_Golden_Hour | 0.432 | 0.317 / 0.561 | 0.122 | 4.7 | 1.09 | 55° / 1.12 | 1.09 | 1.13 | 1.21 | 1.16 | 0.94 | 0.84 | 1.05 |
| 05_Noite_Cidade | 0.400 | 0.283 / 0.534 | 0.124 | 4.7 | 1.02 | 53° / 0.89 | 0.98 | 0.96 | 1.04 | 1.06 | 1.02 | 1.02 | 1.03 |
| 06_Retrato_Pele | 0.446 | 0.334 / 0.573 | 0.119 | 4.7 | 1.01 | 55° / 0.97 | 0.96 | 1.01 | 1.12 | 1.11 | 1.04 | 0.96 | 0.92 |
| 07_Cinematografico_Suave | 0.432 | 0.330 / 0.554 | 0.111 | 4.8 | 0.77 | 52° / 0.76 | 0.77 | 0.79 | 0.77 | 0.73 | 0.77 | 0.76 | 0.77 |
| 08_Cinematografico_Dramatico | 0.399 | 0.270 / 0.544 | 0.136 | 4.7 | 0.89 | 53° / 0.89 | 0.89 | 0.94 | 0.88 | 0.80 | 0.94 | 0.90 | 0.79 |
| 09_Filme_Analogico | 0.456 | 0.366 / 0.569 | 0.101 | 4.7 | 0.66 | 53° / 0.69 | 0.70 | 0.71 | 0.69 | 0.61 | 0.61 | 0.58 | 0.66 |
| 10_Documentario_Baixo_Contraste | 0.439 | 0.345 / 0.551 | 0.101 | 4.8 | 0.85 | 52° / 0.78 | 0.82 | 0.81 | 0.90 | 0.89 | 0.85 | 0.83 | 0.85 |

Comparar com a tabela da seção 5.1 (mesmas métricas). Entrada de pele: 50° Oklab.

### 6.4 Validação (resumo; o completo está em `Validacao/VALIDACAO.md`)

| Arquivo | Grade | Eixo cinza monótono | Exposição↑ escurece? (cores 709 / só-2020, queda máx) | Croma máx. no eixo neutro (Oklab) | Variação de croma do neutro | Clip ColorChecker −2/−1/0/+1/+2 EV (%) | Salto 10-bit máx | Maior salto de matiz (°) | Erro interp. ΔE méd / p99 | Cinza 18% → código | −1 / +1 stop → código |
|---|---|---|---:|---:|---:|---|---:|---:|---|---:|---|
| S25U_00_Base_Neutra_Log-Rec709_33.cube | 33³ | OK | 0.0% / 4.4% (0.0157) | 0.0000 | 0.0000 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.6 | 0.05 / 0.30 | 0.414 | 0.303 / 0.542 |
| S25U_00_Base_Neutra_Log-Rec709_65.cube | 65³ | OK | 0.0% / 6.4% (0.0270) | 0.0000 | 0.0000 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.5 | 0.01 / 0.10 | 0.413 | 0.303 / 0.542 |
| S25U_01_CORINGA_iPhone_Vivo_100pct_33.cube | 33³ | OK | 0.0% / 3.4% (0.0045) | 0.0051 | 0.0041 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.9 | 0.09 / 0.73 | 0.439 | 0.323 / 0.571 |
| S25U_01_CORINGA_iPhone_Vivo_100pct_65.cube | 65³ | OK | 0.0% / 2.6% (0.0067) | 0.0051 | 0.0041 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.3 | 0.03 / 0.27 | 0.439 | 0.323 / 0.571 |
| S25U_01_CORINGA_iPhone_Vivo_40pct_33.cube | 33³ | OK | 0.0% / 0.8% (0.0059) | 0.0021 | 0.0016 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.6 | 0.06 / 0.42 | 0.424 | 0.311 / 0.554 |
| S25U_01_CORINGA_iPhone_Vivo_40pct_65.cube | 65³ | OK | 0.0% / 2.0% (0.0104) | 0.0021 | 0.0016 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.5 | 0.02 / 0.18 | 0.424 | 0.311 / 0.554 |
| S25U_01_CORINGA_iPhone_Vivo_70pct_33.cube | 33³ | OK | 0.0% / 0.0% (0.0002) | 0.0036 | 0.0028 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.5 | 0.07 / 0.60 | 0.432 | 0.317 / 0.562 |
| S25U_01_CORINGA_iPhone_Vivo_70pct_65.cube | 65³ | OK | 0.0% / 0.0% (0.0018) | 0.0036 | 0.0029 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.3 | 0.02 / 0.22 | 0.432 | 0.317 / 0.562 |
| S25U_02_Dia_Externa_Vivo_33.cube | 33³ | OK | 0.2% / 2.6% (0.0057) | 0.0032 | 0.0025 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.9 | 0.10 / 0.72 | 0.433 | 0.313 / 0.569 |
| S25U_02_Dia_Externa_Vivo_65.cube | 65³ | OK | 0.0% / 1.4% (0.0181) | 0.0032 | 0.0025 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.3 | 0.03 / 0.28 | 0.433 | 0.312 / 0.569 |
| S25U_03_Interior_Luz_Artificial_33.cube | 33³ | OK | 0.0% / 0.8% (0.0063) | 0.0032 | 0.0026 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 2.1 | 0.08 / 0.56 | 0.447 | 0.335 / 0.574 |
| S25U_03_Interior_Luz_Artificial_65.cube | 65³ | OK | 0.0% / 0.4% (0.0068) | 0.0032 | 0.0026 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.6 | 0.02 / 0.21 | 0.447 | 0.335 / 0.574 |
| S25U_04_Golden_Hour_33.cube | 33³ | OK | 0.1% / 2.2% (0.0048) | 0.0233 | 0.0214 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.9 | 0.09 / 0.75 | 0.432 | 0.317 / 0.561 |
| S25U_04_Golden_Hour_65.cube | 65³ | OK | 0.1% / 1.2% (0.0052) | 0.0233 | 0.0214 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.5 | 0.02 / 0.21 | 0.431 | 0.317 / 0.561 |
| S25U_05_Noite_Cidade_33.cube | 33³ | OK | 0.0% / 4.2% (0.0192) | 0.0120 | 0.0114 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 2.3 | 0.09 / 0.62 | 0.400 | 0.283 / 0.534 |
| S25U_05_Noite_Cidade_65.cube | 65³ | OK | 0.0% / 4.6% (0.0267) | 0.0120 | 0.0114 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.4 | 0.03 / 0.29 | 0.400 | 0.283 / 0.534 |
| S25U_06_Retrato_Pele_33.cube | 33³ | OK | 0.0% / 0.0% (0.0001) | 0.0042 | 0.0034 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 2.9 | 0.10 / 0.75 | 0.446 | 0.334 / 0.573 |
| S25U_06_Retrato_Pele_65.cube | 65³ | OK | 0.0% / 0.0% (0.0001) | 0.0042 | 0.0034 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.7 | 0.03 / 0.26 | 0.446 | 0.333 / 0.573 |
| S25U_07_Cinematografico_Suave_33.cube | 33³ | OK | 0.0% / 0.0% (0.0001) | 0.0127 | 0.0121 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.7 | 0.08 / 0.54 | 0.432 | 0.330 / 0.554 |
| S25U_07_Cinematografico_Suave_65.cube | 65³ | OK | 0.0% / 0.0% (0.0001) | 0.0128 | 0.0123 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.2 | 0.02 / 0.20 | 0.431 | 0.330 / 0.554 |
| S25U_08_Cinematografico_Dramatico_33.cube | 33³ | OK | 0.0% / 0.0% (0.0001) | 0.0214 | 0.0209 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.6 | 0.09 / 0.65 | 0.399 | 0.270 / 0.544 |
| S25U_08_Cinematografico_Dramatico_65.cube | 65³ | OK | 0.0% / 0.0% (0.0001) | 0.0212 | 0.0207 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.1 | 0.03 / 0.27 | 0.399 | 0.270 / 0.544 |
| S25U_09_Filme_Analogico_33.cube | 33³ | OK | 0.0% / 0.0% (0.0001) | 0.0139 | 0.0138 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.3 | 0.06 / 0.41 | 0.456 | 0.366 / 0.569 |
| S25U_09_Filme_Analogico_65.cube | 65³ | OK | 0.0% / 0.0% (0.0001) | 0.0140 | 0.0138 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.2 | 0.02 / 0.14 | 0.456 | 0.366 / 0.569 |
| S25U_10_Documentario_Baixo_Contraste_33.cube | 33³ | OK | 0.0% / 0.0% (0.0002) | 0.0000 | 0.0000 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.7 | 0.06 / 0.46 | 0.439 | 0.345 / 0.551 |
| S25U_10_Documentario_Baixo_Contraste_65.cube | 65³ | OK | 0.0% / 0.0% (0.0002) | 0.0000 | 0.0000 | 0.0 / 0.0 / 0.0 / 0.0 / 0.0 | 2 | 1.2 | 0.02 / 0.16 | 0.439 | 0.345 / 0.551 |

Leitura: croma do eixo neutro ≈ 0 = cinza continua cinza; looks com temperatura/split-toning têm tinta INTENCIONAL (ex.: Golden Hour); "variação" pequena = a tinta não muda de cor entre sombra e realce sem querer. Clip = algum canal ≥ 0.999 (estouro) ou os três ≤ 0.002 (preto esmagado). Clip a +2 EV incluiria o patch branco, que deve mesmo chegar perto do branco. ΔE Oklab×100 < 1 é invisível.

**Só look (Base 0 → Look) vs tudo-em-um**

| Arquivo | ΔE médio | ΔE máx |
|---|---:|---:|
| Look_01_CORINGA_iPhone_Vivo_100pct_entrada709_33.cube | 0.06 | 0.57 |
| Look_01_CORINGA_iPhone_Vivo_40pct_entrada709_33.cube | 0.04 | 0.35 |
| Look_01_CORINGA_iPhone_Vivo_70pct_entrada709_33.cube | 0.05 | 0.47 |
| Look_02_Dia_Externa_Vivo_entrada709_33.cube | 0.07 | 0.48 |
| Look_03_Interior_Luz_Artificial_entrada709_33.cube | 0.04 | 0.27 |
| Look_04_Golden_Hour_entrada709_33.cube | 0.05 | 0.39 |
| Look_05_Noite_Cidade_entrada709_33.cube | 0.07 | 0.66 |
| Look_06_Retrato_Pele_entrada709_33.cube | 0.07 | 0.52 |
| Look_07_Cinematografico_Suave_entrada709_33.cube | 0.03 | 0.19 |
| Look_08_Cinematografico_Dramatico_entrada709_33.cube | 0.05 | 0.24 |
| Look_09_Filme_Analogico_entrada709_33.cube | 0.03 | 0.14 |
| Look_10_Documentario_Baixo_Contraste_entrada709_33.cube | 0.03 | 0.19 |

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
