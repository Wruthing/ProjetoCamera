"""Etapa 2 — medições em código.
(a) Curvas de codificação: Samsung Log x Apple Log (fórmulas oficiais).
(b) "Proxy" medido do gosto de cor da Apple: filtros Vívido/Vívido Quente do app Fotos (macOS Photos 4.0,
    HaldCLUTs do repositório cedeber/hald-clut). Só análise — nada é copiado para o pack.
Saídas: ../analise/etapa2_*.csv/.md/.png
"""
import os, sys, json
import numpy as np
import colorlib as C
import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt

OUT = os.path.join(os.path.dirname(__file__), '..', 'analise')
os.makedirs(OUT, exist_ok=True)
HALD = '/home/claude/ext/cedeber_hald-clut/HaldCLUT'

# ------------------------------------------------ (a) curvas
stops = np.arange(-8, 7.01, 1.0)
x = 0.18 * 2.0 ** stops
sl = C.samsunglog_encode(x); al = C.applelog_encode(x)
rows = ['| Stops vs cinza 18% | Linear | Samsung Log (0-1) | código 10-bit | Apple Log (0-1) | código 10-bit |',
        '|---:|---:|---:|---:|---:|---:|']
for s, xi, a, b in zip(stops, x, sl, al):
    rows.append(f'| {s:+.0f} | {xi:.4f} | {a:.3f} | {a*1023:.0f} | {b:.3f} | {b*1023:.0f} |')
sl_black = C.samsunglog_encode(0.0); al_black = C.applelog_encode(0.0)
# headroom: quantos stops acima do cinza até o sinal chegar a 1.0
sl_white = C.samsunglog_decode(1.0); al_white = C.applelog_decode(1.0)
slope_sl = (C.samsunglog_encode(0.36) - C.samsunglog_encode(0.09)) / 2 * 1023
slope_al = (C.applelog_encode(0.36) - C.applelog_encode(0.09)) / 2 * 1023
summ = dict(samsung=dict(mid=float(C.samsunglog_encode(0.18)), black=float(sl_black), white_scene=float(sl_white),
                         stops_above_grey=float(np.log2(sl_white / 0.18)), codes_per_stop_mid=float(slope_sl)),
            apple=dict(mid=float(C.applelog_encode(0.18)), black=float(al_black), white_scene=float(al_white),
                       stops_above_grey=float(np.log2(al_white / 0.18)), codes_per_stop_mid=float(slope_al)))
with open(os.path.join(OUT, 'etapa2_curvas_log.md'), 'w') as f:
    f.write('\n'.join(rows) + '\n\n```json\n' + json.dumps(summ, indent=2) + '\n```\n')

fig, ax = plt.subplots(figsize=(7, 4.2), dpi=130)
xs = 0.18 * 2.0 ** np.linspace(-9, 7, 400)
ax.plot(np.log2(xs / 0.18), C.samsunglog_encode(xs) * 1023, label='Samsung Log', color='#1f5fbf', lw=2)
ax.plot(np.log2(xs / 0.18), C.applelog_encode(xs) * 1023, label='Apple Log', color='#c0392b', lw=2)
ax.axvline(0, color='#888', lw=.8, ls='--'); ax.set_xlabel('stops em relação ao cinza 18%')
ax.set_ylabel('código 10-bit (0-1023)'); ax.set_title('Curvas de codificação (fórmulas oficiais)')
ax.grid(alpha=.3); ax.legend()
fig.tight_layout(); fig.savefig(os.path.join(OUT, 'etapa2_curvas_log.png')); plt.close(fig)

# ------------------------------------------------ (b) filtros Apple Fotos (proxy)
filters = {
    'Apple Vívido (Intense)': 'Apple/Apple Intense.png',
    'Apple Vívido Quente (Intense Warm)': 'Apple/Apple Intense Warm.png',
    'Apple Dramático Quente (Spectacular Warm)': 'Apple/Apple Spectacular Warm.png',
}
# patches de teste: anel de matizes em 3 níveis de croma + pele + rampa cinza
L0 = 0.65
hues = np.arange(0, 360, 10.0)
test = []
for Cc in (0.06, 0.10, 0.14):
    lch = np.stack([np.full_like(hues, L0), np.full_like(hues, Cc), hues], -1)
    lin = C.oklab_to_lin709(C.lch_to_oklab(lch))
    test.append(lin)
ring = np.stack(test)                        # (3, 36, 3) linear 709
ok_ring = np.all((ring >= 0) & (ring <= 1), -1)
ring_srgb = C.srgb_oetf(np.clip(ring, 0, 1))
skin = C.skin_patches_srgb()
grey = np.linspace(0, 1, 33)
greyrgb = np.stack([grey] * 3, -1)
cc, ccn = C.colorchecker_srgb()

bins = {'vermelho': (0, 40), 'laranja/pele': (40, 75), 'amarelo': (75, 115), 'verde': (115, 175),
        'ciano': (175, 225), 'azul/céu': (225, 290), 'roxo/magenta': (290, 360)}


def lch_of_srgb(v):
    return C.oklab_to_lch(C.lin709_to_oklab(C.srgb_eotf(v)))


res = {}
for name, rel in filters.items():
    lut = C.read_hald(os.path.join(HALD, rel))
    o = C.apply_lut3d(ring_srgb, lut)
    li, lo = lch_of_srgb(ring_srgb), lch_of_srgb(o)
    dC = lo[..., 1] / np.maximum(li[..., 1], 1e-6)
    dh = (lo[..., 2] - li[..., 2] + 180) % 360 - 180
    dL = lo[..., 0] - li[..., 0]
    perbin = {}
    for bn, (h0, h1) in bins.items():
        m = ok_ring & (li[..., 2] >= h0) & (li[..., 2] < h1)
        perbin[bn] = dict(sat_ratio=float(np.median(dC[m])), hue_shift=float(np.median(dh[m])),
                          dL=float(np.median(dL[m])), n=int(m.sum()))
    # pele
    so = C.apply_lut3d(skin, lut)
    ls, lso = lch_of_srgb(skin), lch_of_srgb(so)
    skin_r = dict(sat_ratio=float(np.median(lso[:, 1] / ls[:, 1])),
                  hue_shift=float(np.median((lso[:, 2] - ls[:, 2] + 180) % 360 - 180)),
                  dL=float(np.median(lso[:, 0] - ls[:, 0])),
                  hue_in=float(np.median(ls[:, 2])), hue_out=float(np.median(lso[:, 2])))
    # cinza: curva e tinta
    go = C.apply_lut3d(greyrgb, lut)
    glch = C.oklab_to_lch(C.lin709_to_oklab(C.srgb_eotf(go)))
    gab = C.lin709_to_oklab(C.srgb_eotf(go))
    tint = dict(a_mean=float(gab[4:30, 1].mean()), b_mean=float(gab[4:30, 2].mean()))
    # contraste: inclinação em torno do meio (sinal sRGB)
    mid = np.interp([0.4, 0.6], grey, go.mean(-1))
    slope = float((mid[1] - mid[0]) / 0.2)
    res[name] = dict(perbin=perbin, skin=skin_r, grey_tint=tint, mid_slope=slope,
                     black_out=float(go[0].mean()), white_out=float(go[-1].mean()),
                     grey_curve=go.mean(-1).round(4).tolist())

with open(os.path.join(OUT, 'etapa2_filtros_apple.json'), 'w') as f:
    json.dump(res, f, indent=1, ensure_ascii=False)

lines = ['| Filtro (proxy Apple) | Região | Saturação (x) | Desvio de matiz (°) | ΔL Oklab |', '|---|---|---:|---:|---:|']
for name, r in res.items():
    for bn, v in r['perbin'].items():
        lines.append(f"| {name} | {bn} | {v['sat_ratio']:.2f} | {v['hue_shift']:+.1f} | {v['dL']:+.3f} |")
    s = r['skin']
    lines.append(f"| {name} | **pele (8 tons)** | {s['sat_ratio']:.2f} | {s['hue_shift']:+.1f} | {s['dL']:+.3f} |")
    lines.append(f"| {name} | cinza: inclinação meio-tom / preto / branco | {r['mid_slope']:.2f} | tinta a={r['grey_tint']['a_mean']:+.4f} b={r['grey_tint']['b_mean']:+.4f} | {r['black_out']:.3f} / {r['white_out']:.3f} |")
with open(os.path.join(OUT, 'etapa2_filtros_apple.md'), 'w') as f:
    f.write('\n'.join(lines) + '\n')

# gráfico de saturação por matiz
fig, ax = plt.subplots(figsize=(7.5, 4), dpi=130)
cols = ['#2c7fb8', '#e6550d', '#756bb1']
for (name, rel), col in zip(filters.items(), cols):
    lut = C.read_hald(os.path.join(HALD, rel))
    o = C.apply_lut3d(ring_srgb[1], lut)
    li, lo = lch_of_srgb(ring_srgb[1]), lch_of_srgb(o)
    m = ok_ring[1]
    ax.plot(li[m, 2], lo[m, 1] / li[m, 1], 'o-', color=col, ms=3, label=name)
ax.axhline(1, color='#888', lw=.8)
ax.set_xlabel('matiz Oklab de entrada (°)'); ax.set_ylabel('saturação saída/entrada')
ax.set_title('Filtros do app Fotos da Apple: ganho de saturação por matiz (medido)')
ax.legend(fontsize=7); ax.grid(alpha=.3)
fig.tight_layout(); fig.savefig(os.path.join(OUT, 'etapa2_apple_sat_por_matiz.png')); plt.close(fig)
print(open(os.path.join(OUT, 'etapa2_filtros_apple.md')).read())
print(json.dumps(summ, indent=1))
