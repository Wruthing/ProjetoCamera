"""Parâmetros de cada look (ver lookengine.P/DEFAULT). Valores derivados da tabela de diferenças (Etapa 2)
e das conclusões da Etapa 3. Matizes em graus Oklab; ganhos de saturação multiplicativos; warm em kelvin
(positivo = mais quente); tint positivo = verde, negativo = magenta."""
from lookengine import P

# Tabela de diferenças "iPhone vivo" aplicada ao CORINGA (≈ 60-70% do filtro Apple Vívido medido + correções S25U)
IPHONE_HUE_GAIN = dict(red=1.10, orange=1.08, yellow=1.20, green=1.13, cyan=1.08, blue=1.10, magenta=1.12)
IPHONE_HUE_SHIFT = dict(red=1.0, orange=3.0, yellow=2.0, green=1.0, cyan=3.0, blue=-6.0, magenta=-3.0)
IPHONE_HUE_LIGHT = dict(yellow=0.010, green=0.006, blue=-0.012, cyan=-0.004)
SKIN = dict(strength=0.55, target=58.0, width=14.0, sat=1.06)

LOOKS = {
    '01_CORINGA_iPhone_Vivo': dict(
        desc='Look iPhone vivo para qualquer cena; curva longa que perdoa ±1 stop, pele quente protegida, céu ciano-azul rico.',
        p=P(warm=250, g=1.12, t=0.012, mid_out=0.140, xw=16.0, pc_mix=0.30, hl_desat=0.50,
            sat=1.06, hue_gain=IPHONE_HUE_GAIN, hue_shift=IPHONE_HUE_SHIFT, hue_light=IPHONE_HUE_LIGHT,
            skin=SKIN, shadow_sat=0.92)),
    '02_Dia_Externa_Vivo': dict(
        desc='Sol/dia aberto: mais contraste e cor em céu, verde e amarelo; realces com rolloff longo.',
        p=P(warm=150, g=1.20, t=0.012, mid_out=0.135, xw=18.0, pc_mix=0.30, hl_desat=0.55,
            sat=1.08, hue_gain=dict(IPHONE_HUE_GAIN, blue=1.16, cyan=1.12, green=1.16, yellow=1.22),
            hue_shift=dict(IPHONE_HUE_SHIFT, blue=-7.0, green=-2.0), hue_light=dict(IPHONE_HUE_LIGHT, blue=-0.02),
            skin=SKIN, shadow_sat=0.95)),
    '03_Interior_Luz_Artificial': dict(
        desc='Interiores com LED/tungstênio/fluorescente: segura o laranja, tira o verde da luz, abre sombras, pele protegida.',
        p=P(warm=-150, tint=-0.002, g=1.06, t=0.008, mid_out=0.145, xw=14.0, pc_mix=0.25, hl_desat=0.45,
            sat=1.03, hue_gain=dict(IPHONE_HUE_GAIN, orange=1.0, yellow=1.05, green=1.0),
            hue_shift=dict(IPHONE_HUE_SHIFT, yellow=-2.0), skin=dict(SKIN, strength=0.75, sat=1.02), shadow_sat=0.85)),
    '04_Golden_Hour': dict(
        desc='Fim de tarde: dourado nos realces, laranja e amarelo ricos, azuis contidos.',
        p=P(warm=450, g=1.12, t=0.012, mid_out=0.135, xw=16.0, pc_mix=0.35, hl_desat=0.40,
            sat=1.08, hue_gain=dict(IPHONE_HUE_GAIN, orange=1.14, yellow=1.18, blue=0.95, cyan=0.95),
            hue_shift=dict(IPHONE_HUE_SHIFT, yellow=-3.0), skin=dict(SKIN, strength=0.6, sat=1.08),
            split=dict(shadow_ab=(-0.004, -0.006), high_ab=(0.006, 0.014), amount=1.0))),
    '05_Noite_Cidade': dict(
        desc='Noite urbana: pretos limpos, ruído de cor contido nas sombras, luzes com rolloff suave, leve frio nas sombras.',
        p=P(warm=-100, g=1.16, t=0.020, mid_out=0.110, xw=22.0, pc_mix=0.25, hl_desat=0.60, hl_start=0.65,
            sat=1.05, hue_gain=dict(IPHONE_HUE_GAIN, orange=1.04), hue_shift=IPHONE_HUE_SHIFT,
            skin=dict(SKIN, strength=0.7), shadow_sat=0.70,
            split=dict(shadow_ab=(-0.006, -0.010), high_ab=(0.003, 0.006), amount=1.0))),
    '06_Retrato_Pele': dict(
        desc='Pessoas em primeiro plano: contraste suave, pele quente e uniforme (puxa rosado para dourado), resto moderado.',
        p=P(warm=200, g=1.06, t=0.010, mid_out=0.145, xw=16.0, pc_mix=0.25, hl_desat=0.55,
            sat=1.03, hue_gain=dict(IPHONE_HUE_GAIN, red=1.04, magenta=1.0), hue_shift=IPHONE_HUE_SHIFT,
            skin=dict(strength=0.85, target=58.0, width=16.0, sat=1.04), shadow_sat=0.95)),
    '07_Cinematografico_Suave': dict(
        desc='Cinema leve: meio-tom mais baixo, preto levemente levantado, sombras azul-petróleo e realces quentes discretos.',
        p=P(warm=100, g=1.12, t=0.012, mid_out=0.120, xw=16.0, pc_mix=0.35, hl_desat=0.55,
            sat=0.96, hue_gain=dict(green=0.90, yellow=1.0, blue=1.0, cyan=1.02, orange=1.05),
            hue_shift=dict(green=-8.0, blue=-6.0, cyan=-4.0), skin=dict(SKIN, strength=0.7, sat=1.02),
            split=dict(shadow_ab=(-0.010, -0.010), high_ab=(0.006, 0.010), amount=1.0), fade=0.015)),
    '08_Cinematografico_Dramatico': dict(
        desc='Cinema forte: contraste alto, teal & orange controlado, verdes contidos, pretos densos.',
        p=P(warm=50, g=1.32, t=0.022, mid_out=0.110, xw=18.0, pc_mix=0.35, hl_desat=0.60,
            sat=1.0, hue_gain=dict(green=0.80, yellow=0.95, orange=1.10, cyan=1.08, blue=1.0, magenta=0.85),
            hue_shift=dict(green=-10.0, blue=-14.0, cyan=-6.0, yellow=-6.0), skin=dict(SKIN, strength=0.7, sat=1.05),
            split=dict(shadow_ab=(-0.016, -0.014), high_ab=(0.008, 0.014), amount=1.0), shadow_sat=0.9)),
    '09_Filme_Analogico': dict(
        desc='Negativo de cinema/foto: preto lavado, realce creme, verdes oliva, azuis ciano, pele dourada.',
        p=P(warm=200, g=1.14, t=0.010, mid_out=0.125, xw=18.0, pc_mix=0.60, hl_desat=0.45,
            sat=0.92, hue_gain=dict(green=0.85, blue=0.90, cyan=0.95, orange=1.08, red=1.04, yellow=1.0),
            hue_shift=dict(green=-12.0, blue=-10.0, yellow=-5.0, red=3.0), skin=dict(SKIN, strength=0.6, sat=1.05),
            split=dict(shadow_ab=(-0.004, 0.002), high_ab=(0.004, 0.012), amount=1.0),
            fade=0.035, white_cap=0.975)),
    '10_Documentario_Baixo_Contraste': dict(
        desc='Fiel e plano: contraste baixo, cor natural, muita folga em realce e sombra; ponto de partida para grade.',
        p=P(warm=0, g=0.96, t=0.006, mid_out=0.130, xw=22.0, pc_mix=0.30, hl_desat=0.40,
            sat=0.95, hue_gain=dict(IPHONE_HUE_GAIN), hue_shift=dict(blue=-3.0, orange=2.0),
            skin=dict(SKIN, strength=0.4, sat=1.0), fade=0.010)),
}

INTENSIDADES_CORINGA = (1.0, 0.7, 0.4)
