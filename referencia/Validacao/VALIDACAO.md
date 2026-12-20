# Validação do Pack_LUTs_S25U

Cada .cube foi lido de volta do disco e aplicado com interpolação tetraédrica (como o DaVinci Resolve).
Entradas de teste: Samsung Log gerado pela fórmula oficial a partir de cores de cena conhecidas.

## Tudo-em-um (Samsung Log → Rec.709)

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

## Só look (Base 0 → Look) vs tudo-em-um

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
