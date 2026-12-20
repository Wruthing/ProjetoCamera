"""Exporta presets (JSON) e valores dourados para os testes de paridade do core-color (Kotlin).

Uso:  python3 referencia/tools/export_golden.py <dir_presets> <dir_golden> [cube_coringa_100_33]
Fonte da verdade: referencia/codigo/{colorlib,lookengine,presets}.py (copiados sem alteração do Pack_LUTs_S25U).
"""
import json, os, sys
import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, '..', 'codigo'))
import colorlib as C          # noqa: E402
import lookengine as LE       # noqa: E402
from presets import LOOKS, INTENSIDADES_CORINGA  # noqa: E402

out_presets, out_golden = sys.argv[1], sys.argv[2]
os.makedirs(out_presets, exist_ok=True)
os.makedirs(out_golden, exist_ok=True)


def jsonable(p):
    q = {}
    for k, v in p.items():
        if isinstance(v, dict):
            q[k] = {kk: (list(vv) if isinstance(vv, tuple) else vv) for kk, vv in v.items()}
        elif isinstance(v, tuple):
            q[k] = list(v)
        else:
            q[k] = v
    return q


NOMES = {
    '01_CORINGA_iPhone_Vivo': 'Coringa iPhone Vivo', '02_Dia_Externa_Vivo': 'Dia Externa Vivo',
    '03_Interior_Luz_Artificial': 'Interior Luz Artificial', '04_Golden_Hour': 'Golden Hour',
    '05_Noite_Cidade': 'Noite Cidade', '06_Retrato_Pele': 'Retrato Pele',
    '07_Cinematografico_Suave': 'Cinematográfico Suave', '08_Cinematografico_Dramatico': 'Cinematográfico Dramático',
    '09_Filme_Analogico': 'Filme Analógico', '10_Documentario_Baixo_Contraste': 'Documentário Baixo Contraste'}

presets = dict(
    versao=1,
    fonte='referencia/codigo/presets.py (Pack_LUTs_S25U, 2026-12-20)',
    default=jsonable(LE.DEFAULT),
    base=dict(LE.BASE),
    intensidades_coringa=list(INTENSIDADES_CORINGA),
    hue_centers=LE.HUE_CENTERS,
    looks=[dict(id=k, nome=NOMES[k], desc=v['desc'], params=jsonable(v['p'])) for k, v in LOOKS.items()],
)
with open(os.path.join(out_presets, 'presets.json'), 'w', encoding='utf-8') as f:
    json.dump(presets, f, indent=1, ensure_ascii=False)

# ---------------------------------------------------------------- pontos de teste
rng = np.random.default_rng(20261220)
pts = [rng.uniform(0, 1, (1500, 3)),                 # aleatórios em todo o cubo de código
       rng.uniform(0.12, 0.95, (1000, 3))]           # domínio útil do Samsung Log
# rampa de cinza de cena -8..+7 stops e ColorChecker/pele (linear 709 -> 2020 -> Samsung Log)
def scene709_to_log(lin):
    return C.samsunglog_encode(C.mat(lin, C.M709_TO_2020))
st = np.linspace(-8, 7, 61)
pts.append(scene709_to_log(np.stack([0.18 * 2 ** st] * 3, -1)))
cc, _ = C.colorchecker_srgb()
sk = C.skin_patches_srgb()
for ev in (-2, -1, 0, 1, 2):
    pts.append(scene709_to_log(C.srgb_eotf(cc) * 2 ** ev))
    pts.append(scene709_to_log(C.srgb_eotf(sk) * 2 ** ev))
# vértices e arestas do cubo
t = np.linspace(0, 1, 5)
pts.append(np.stack(np.meshgrid(t, t, t, indexing='ij'), -1).reshape(-1, 3))
X = np.clip(np.vstack(pts), 0, 1)

cases = {}
cases['00_Base_Neutra_g24'] = LE.render_base(X, 2.4)
cases['00_Base_Neutra_g22'] = LE.render_base(X, 2.2)
for k, v in LOOKS.items():
    o = LE.render(X, v['p'])
    cases[k + '_g24'] = o
    p22 = dict(v['p']); p22['out_gamma'] = 2.2
    cases[k + '_g22'] = LE.render(X, p22)
    if k.startswith('01_CORINGA'):
        b = cases['00_Base_Neutra_g24']
        for a in INTENSIDADES_CORINGA:
            cases[f'{k}_{int(a*100)}pct_g24'] = b + (o - b) * a

# curvas isoladas (para depurar o porte função a função)
xs = np.linspace(-0.06, 16, 400)
ys = np.linspace(0, 1, 400)
tone = LE.Tone()
unit = dict(
    samsunglog_encode=dict(x=xs.tolist(), y=C.samsunglog_encode(xs).tolist()),
    samsunglog_decode=dict(x=ys.tolist(), y=C.samsunglog_decode(ys).tolist()),
    applelog_decode=dict(x=ys.tolist(), y=C.applelog_decode(ys).tolist()),
    tone_default=dict(s=tone.s, n=tone.n, x=xs.clip(0).tolist(), y=tone(xs).tolist()),
    base_tone=dict(s=LE.base_tone().s, n=LE.base_tone().n),
    M2020_TO_709=C.M2020_TO_709.tolist(),
    wb_6754=C.wb_matrix_709(6754.0, 6504.0, 0.0).tolist(),
    wb_6354_t=C.wb_matrix_709(6354.0, 6504.0, -0.002).tolist(),
    gamut_compress=dict(x=(rng.normal(0.3, 0.6, (200, 3))).tolist()),
)
unit['gamut_compress']['y'] = C.gamut_compress(np.array(unit['gamut_compress']['x'])).tolist()

with open(os.path.join(out_golden, 'golden.json'), 'w') as f:
    r = lambda a: np.round(np.asarray(a, dtype=np.float64), 12).tolist()
    json.dump(dict(inputs=r(X), cases={k: r(v) for k, v in cases.items()}, unit=unit,
                   cube_apply=dict(arquivo='S25U_01_CORINGA_iPhone_Vivo_100pct_33.cube',
                                   y=r(C.apply_lut3d(X, C.read_cube(sys.argv[3])))) if len(sys.argv) > 3 else None), f)
print('pontos:', len(X), 'casos:', len(cases))
