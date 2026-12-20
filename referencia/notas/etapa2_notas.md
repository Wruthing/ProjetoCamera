# Etapa 2 — notas (2026-12-20)
MEDIDO em código:
(a) Curvas: Samsung Log cinza=540 (0.528), preto=128, ~80 códigos/stop; Apple Log cinza=500 (0.488), preto=154, ~83 códigos/stop;
    ambos chegam a 1.0 em 12.0 linear (~6.06 stops acima do cinza). -> mesma folga nominal de realce; Samsung guarda ~40 códigos a mais para o meio-tom.
(b) Proxy Apple = filtros do app Fotos (macOS Photos 4, HaldCLUT repo cedeber/hald-clut, só análise):
    Vívido: saturação +12..33% em todas as faixas (amarelo +33, magenta +30, verde +22, vermelho/laranja +15, azul +12),
    pele +14% e matiz +6° rumo ao amarelo/dourado; azuis -11° (rumo ao ciano); clareia meios-tons (ΔL +0.04..0.10); cinza neutro.
    Vívido Quente: igual + tinta quente forte no cinza (Oklab a+0.020 b+0.022), verdes/cianos dessaturados, pele +31%.
NÃO medido (sem amostras baixáveis; shell bloqueado fora do GitHub/npm/pip; comparativos em iframes/slider):
    fotos/clipes reais iPhone x S25U. Estimativas qualitativas: DXOMARK (S25U cast frio, pele rosa/roxa em luz mista, realces estouram às vezes;
    iPhone 17 Pro WB quente, cor agradável), Tom's Guide (iPhone pele bem mais quente/viva; S25U mais opaco, mais nítido),
    GSMArena (17 Pro pele às vezes quente/saturada demais), Prolost (LUT Apple: muito contraste e saturação), Yahoo/TechRadar (cena-dependente).
Tabela de diferenças -> ver relatório (alvos aplicados ao Coringa = ~60-70% do Vívido + aquecimento ~+250-300 K + proteção de pele).
