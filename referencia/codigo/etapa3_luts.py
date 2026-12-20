"""Etapa 3 — análise objetiva de LUTs/transformações de referência em cartas sintéticas.
Somente ANÁLISE: nenhuma tabela de terceiros é copiada para o pack.
"""
import os, json
import numpy as np
import PyOpenColorIO as O
import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt
from PIL import Image, ImageDraw, ImageFont
import colorlib as C
import lookengine as LE
import analise as A

OUT = os.path.join(os.path.dirname(__file__), '..', 'analise'); os.makedirs(OUT, exist_ok=True)
HALD = '/home/claude/ext/cedeber_hald-clut/HaldCLUT'
AGX = O.Config.CreateFromFile('/home/claude/ext/EaryChow_AgX/config.ocio')


def ocio_fn(display, view, looks=None):
    vt = O.DisplayViewTransform(src='Linear Rec.709', display=display, view=view)
    if looks:
        lv = O.LookTransform(src='Linear Rec.709', dst='Linear Rec.709', looks=looks)
        g = O.GroupTransform([lv, vt])
        proc = AGX.getProcessor(g)
    else:
        proc = AGX.getProcessor(vt)
    cpu = proc.getDefaultCPUProcessor()

    def f(x):
        sh = np.shape(x)
        y = np.ascontiguousarray(np.asarray(x, dtype=np.float32).reshape(-1, 3)).copy()
        cpu.applyRGB(y)
        return np.asarray(y, dtype=np.float64).reshape(sh)
    return f


def wrap_shape(fn):
    def f(x):
        x = np.asarray(x, dtype=np.float64)
        return fn(x.reshape(-1, 3)).reshape(x.shape)
    return f


# --------------------- transformações de CENA (entrada = linear 709, convertida p/ o que cada uma espera)
def mine_base(lin709):
    return LE.render_base(A.scene_to_samsunglog(lin709))


def naive(lin709):
    """'LUT ingênuo': decodifica Samsung Log, 2020->709 com clip duro, OETF Rec.709 sem tone mapping."""
    log = A.scene_to_samsunglog(lin709)
    lin = C.mat(C.samsunglog_decode(log), C.M2020_TO_709)
    lin = np.clip(lin, 0, 1)
    return np.where(lin < 0.018, 4.5 * lin, 1.099 * lin ** 0.45 - 0.099)


def slog3_wrong(lin709):
    """Conselho de fórum: tratar Samsung Log como S-Log3 (entrada errada) + ACES 1.3 Rec.1886."""
    import colour
    log = A.scene_to_samsunglog(lin709)
    lin2020 = colour.models.log_decoding_SLog3(log)  # interpreta errado
    lin = C.mat(lin2020, C.M2020_TO_709)
    return ocio_fn('Rec.1886', 'ACES 1.3')(lin)


scene_refs = {
    'Pack 0 — Base neutra (este projeto)': wrap_shape(mine_base),
    'ACES 1.3 SDR Rec.1886 (OCIO)': ocio_fn('Rec.1886', 'ACES 1.3'),
    'ACES 2.0 SDR Rec.1886 (OCIO)': ocio_fn('Rec.1886', 'ACES 2.0'),
    'AgX Base Rec.1886 (EaryChow)': ocio_fn('Rec.1886', 'AgX'),
    'AgX Punchy Rec.1886': ocio_fn('Rec.1886', 'AgX', 'AgX - Punchy'),
    'Khronos PBR Neutral (sRGB)': ocio_fn('sRGB', 'Khronos PBR Neutral'),
    'Filmic Blender Base (sRGB)': ocio_fn('sRGB', 'Filmic'),
    'Conversão ingênua (clip, sem tone map)': wrap_shape(naive),
    'ERRO comum: Samsung Log lido como S-Log3': wrap_shape(slog3_wrong),
}

display_refs = {
    'Apple Fotos — Vívido': 'Apple/Apple Intense.png',
    'Apple Fotos — Vívido Quente': 'Apple/Apple Intense Warm.png',
    'Apple Fotos — Dramático Quente': 'Apple/Apple Spectacular Warm.png',
    'RT Film — Kodak Portra 400': 'Film Simulation/Color/Kodak/Kodak Portra 400 2.png',
    'RT Film — Fuji 400H': 'Film Simulation/Color/Fuji/Fuji 400H 2.png',
    'RT Film — Kodak Ektar 100': 'Film Simulation/Color/Kodak/Kodak Ektar 100.png',
    'RT Film — Kodak Kodachrome 64': 'Film Simulation/Color/Kodak/Kodak Kodachrome 64.png',
}

results = []
for name, fn in scene_refs.items():
    r = A.analyze(fn, 'scene', name); r['grade'] = 'analítico/OCIO'; results.append(r)
    print('ok', name)
display_luts = {}
for name, rel in display_refs.items():
    lut = C.read_hald(os.path.join(HALD, rel)); display_luts[name] = lut
    fn = A.fn_from_lut(lut, lambda x: x)
    r = A.analyze(fn, 'display', name); r['grade'] = f"{lut['n']}³ (HaldCLUT)"; results.append(r)
    print('ok', name)

with open(os.path.join(OUT, 'etapa3_metricas.json'), 'w') as f:
    json.dump(results, f, indent=1, ensure_ascii=False, default=float)


def fmt(v, d=2):
    return '—' if v is None or (isinstance(v, float) and np.isnan(v)) else f'{v:.{d}f}'


hdr = ('| LUT / transformação | Domínio | Grade | Cinza 18% → código | Contraste no meio (código/stop ou inclinação) | Preto | '
       'Stops até 95% | Sat. média | Pele: matiz entrada→saída (°) / sat | Croma máx. eixo neutro | Maior salto de matiz (°) | Salto 10-bit máx | Monótono |')
lines = [hdr, '|' + '---|' * 13]
for r in results:
    lines.append(f"| {r['nome']} | {r['dominio']} | {r['grade']} | {fmt(r['cinza18_saida'],3)} | {fmt(r['contraste_meio'],3)} | {fmt(r['preto_saida'],3)} | "
                 f"{fmt(r['stops_ate_95'],1)} | {fmt(r['sat_media'],2)} | {fmt(r['pele_matiz_entrada'],0)}→{fmt(r['pele_matiz_saida'],0)} / {fmt(r['pele_sat'],2)} | "
                 f"{fmt(r['croma_max_eixo_neutro'],4)} | {fmt(r['maior_salto_matiz_graus'],1)} | {r['saltos_10bit_max']} | {'sim' if r['monotono_cinza'] else 'NÃO'} |")
lines += ['', '| LUT | ' + ' | '.join(A.BINS) + ' |', '|---|' + '---:|' * len(A.BINS)]
for r in results:
    lines.append(f"| {r['nome']} | " + ' | '.join(f"{r['sat_por_faixa'][b]:.2f} ({r['matiz_por_faixa'][b]:+.0f}°)" for b in A.BINS) + ' |')
lines += ['', 'Realces (cena): croma Oklab de laranja e azul-céu a +1..+5 stops; nº de passos com algum canal ≥ 0.999', '',
          '| LUT | laranja croma +1→+5 | clip | céu croma +1→+5 | clip |', '|---|---|---:|---|---:|']
for r in results:
    if 'realces' in r:
        a, b = r['realces']['laranja'], r['realces']['céu']
        lines.append(f"| {r['nome']} | {a['croma']} | {a['canal_clip']} | {b['croma']} | {b['canal_clip']} |")
with open(os.path.join(OUT, 'etapa3_tabela.md'), 'w') as f:
    f.write('\n'.join(lines) + '\n')

# ----------------------------------------- carta sintética (cena) e folha de contato
from analise import scene_chart


chart = scene_chart()
base_disp = LE.render_base(A.scene_to_samsunglog(chart))
tiles = [('Samsung Log (sem LUT)', A.scene_to_samsunglog(chart))]
for name, fn in scene_refs.items():
    tiles.append((name, fn(chart)))
for name, lut in display_luts.items():
    tiles.append((name + ' (sobre a Base 0)', C.apply_lut3d(base_disp, lut)))

try:
    font = ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf', 12)
except Exception:
    font = ImageFont.load_default()
H = chart.shape[0]; Wd = chart.shape[1]
sheet = Image.new('RGB', (Wd, (H + 18) * len(tiles)), (20, 20, 20))
d = ImageDraw.Draw(sheet)
for i, (nm, img) in enumerate(tiles):
    im = Image.fromarray((np.clip(img, 0, 1) * 255 + 0.5).astype(np.uint8))
    sheet.paste(im, (0, i * (H + 18) + 18))
    d.text((4, i * (H + 18) + 3), nm, fill=(235, 235, 235), font=font)
sheet.save(os.path.join(OUT, 'etapa3_folha_contato.png'))

# gráfico das curvas de tom das transformações de cena
fig, ax = plt.subplots(figsize=(7.5, 4.3), dpi=130)
st = np.linspace(-8, 7, 300); g = 0.18 * 2 ** st
for name, fn in scene_refs.items():
    ax.plot(st, fn(np.stack([g] * 3, -1)).mean(-1), label=name, lw=1.4)
ax.axvline(0, color='#888', ls='--', lw=.8)
ax.set_xlabel('stops em relação ao cinza 18% (cena)'); ax.set_ylabel('sinal de saída (0-1)')
ax.set_title('Curvas de tom medidas'); ax.grid(alpha=.3); ax.legend(fontsize=6)
fig.tight_layout(); fig.savefig(os.path.join(OUT, 'etapa3_curvas_tom.png')); plt.close(fig)
print(open(os.path.join(OUT, 'etapa3_tabela.md')).read())
