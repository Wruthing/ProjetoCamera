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
