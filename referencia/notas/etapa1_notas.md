# Etapa 1 — notas (2026-12-20)

## Samsung Log (fórmula)
Fonte: pacote npm `color-space` 3.6.0 (CC0), arquivo spaces/samsunglog.js, que cita o White Paper Samsung Log (2025)
e confere com o "Samsung Log to Linear 1DLUT v1.0" (4096 entradas, erro 5.5e-13). Não consegui baixar o PDF/LUT
oficiais (developer.samsung.com bloqueado no shell; download exige conta Samsung segundo derek-rein/exr-converter PR #59).
Confiança: alta (fonte secundária que reproduz tabela 1 e 1D LUT oficiais; pontos conferidos).
enc: y = a1*log10(x+b1)+g1 (x>=0.01); y = a2*log10(b2-x)+g2 (-0.05<=x<0.01); 0 abaixo
dec: x = 10^((y-g1)/a1)-b1 (y>=yt); x = b2-10^((y-g2)/a2) (0<=y<yt)
xt 0.01, x0 -0.05, yt 0.206561909, a1 0.258984868, b1 0.0003645, g1 0.720504856, a2 -0.20942, b2 0.016904, g2 -0.24597
Tabela 1: 0->0.125124 (128), 0.01->0.206562 (211), 0.18->0.527859 (540), 0.90->0.708700 (725), 12.0->1.0 (1023)
Gamut: ITU-R BT.2020-2, D65 (também citado por usuário do fórum Samsung EU que leu o white paper p.7).
~78-80 códigos 10-bit por stop; branco de cena 12.0 = ~6.06 stops acima do cinza 18%.
Dica errada circulando: "usar S-Log3 como input gamma" (S-Log3 cinza=420, Samsung=540 -> erro grosso).

## Samsung Log oficial
- Dispositivos: S24/S25/S26, Z Fold/Flip 6/7. Codec 10-bit HEVC (até 140 Mbps em 4K, fórum Samsung CamCyclopedia). APV só S26U.
- Modos: Pro Video; Vídeo (ativar em Configurações). Resoluções: todas traseiras: 8K30/24, UHD120/60/30/24, FHD120/60/30/24, HD30.
- LUTs oficiais: Log->Linear 1D, Log->Rec709 3D v1.0, CineLUT Rec709 pack (12 LUTs: Blockbuster, Coming-of-age, Romance, Thriller x3 intensidades).
- Monitor: zebra 70-100, false color (vermelho sobre, verde-claro cinza médio, roxo sub).
- One UI 8.5: preview de LUT, aplicar LUT na Galeria, pacote Cinematic LUT.

## Blackmagic Camera Android
- Suporte S25/S25+/S25U desde 2.0 (jan/2025, release oficial). 3.1 (15/out/2025): open gate, aspect ratio, "Samsung Log calibrated LUTs on compatible devices" (oficial). 3.1.2: Samsung Log p/ Fold7/Flip7; "fixed 8K support for S25".
- Usuários (Samsung Community EU): Samsung Log aparece como espaço de cor no S25U (3rd-party restrito a aparelhos novos; S24U não). Consenso médio.
- Codecs: H.264/H.265 (APV só S26U), bitrate Low..Max, proxy HD, shutter angle 1.1-360, zebra, false color, histograma, focus assist; Record LUT to clip indisponível com Samsung Log (samsungphotographyacademy).
- Relato (S26U, fórum BM): Log/HLG só até 30 fps; acima vira 709. Opinião isolada; verificar no S25U.
- Bug relatado: WB manual estranho no S25U (fórum BM 2025); tint +40 padrão (fórum Samsung). Opinião isolada.
- Versão atual: 3.5.x (out/2026, apkmirror).

## Apple
- Apple Log (iPhone 15 Pro+): curva quadrática no pé + log2; BT.2020; 18% -> 0.4883 (colour-science / npm color-space applelog.js).
  R0=-0.05641088, Rt=0.01, c=47.28711236, beta=0.00964052, gamma=0.08550479, delta=0.69336945.
- Apple Log 2 (iPhone 17 Pro): mesma curva em gamut Apple Wide Gamut (color-space applelog2.js).
- LUT oficial Apple Log->Rec709: download só com login de desenvolvedor Apple (fóruns Apple/Adobe/Blackmagic); não obtido.
  Prolost: LUT da Apple é "muito rico em contraste e saturação"; Apple Log não é RAW: já vem com denoise, tone-map e ajuste de cor.
- DXOMARK: iPhone 17 Pro "warm white balance, pleasant color rendering" (comparação com S25 Edge "neutral WB, slight skin inaccuracies");
  selfie: cast quente ocasional na pele. GSMArena 17 Pro: tom de pele às vezes quente e saturado demais (realce "restaurado").
- DXOMARK S25U: "slightly cold cast" (comparativo S26U), pele vai p/ rosa/roxo em luz mista/difícil, highlights às vezes estourados; vídeo: cor natural, WB neutro.
- Tom's Guide (S25U x 16 Pro Max retrato): iPhone bem mais quente na pele, cores mais vivas; S25U mais "opaco" e mais nítido.
- Opiniões divergentes: Yahoo/Tom's Guide (17 Pro x S25U foto) às vezes acham Samsung mais quente/vibrante em paisagens -> diferença depende de cena; consenso maior só em pele (iPhone mais quente) e realces (iPhone melhor).

## Blackmagic LUT import
- Blackmagic Camera: importa LUT 3D .cube de 17 e 33 pontos (iOS e Android; consenso várias fontes: bouncecolor, lumadune, luttie, bransfordmedia; tech specs oficial lista Import/Export LUT).
- Filmic Pro Android aceita até 65 pt. LumaFusion importa .cube/.3dl (iOS/Android/ChromeOS, doc oficial). CapCut: import .cube no desktop/web; no celular nem sempre (getly, videowizardtools).
