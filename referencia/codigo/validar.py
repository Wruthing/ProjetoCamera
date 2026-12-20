"""Validação dos .cube gerados (lidos de volta do disco e aplicados com interpolação tetraédrica)."""
import os, json, glob, re
import numpy as np
import colorlib as C
import lookengine as LE
import analise as A
from presets import LOOKS

ROOT = '/home/claude/proj/Pack_LUTs_S25U'
D_ALL = os.path.join(ROOT, '1_TudoEmUm_SamsungLog_para_Rec709')
D_LOOK = os.path.join(ROOT, '3_So_Look_entrada_Rec709_da_Base0')
VAL = os.path.join(ROOT, 'Validacao')
rng = np.random.default_rng(7)


def exact_fn(fname):
    m = re.match(r'S25U_(\d\d)_(.+?)_(?:(\d+)pct_)?(33|65)\.cube', os.path.basename(fname))
    num, nome, pct = m.group(1), m.group(2), m.group(3)
    if num == '00':
        return lambda x: LE.render_base(x)
    key = f'{num}_{nome}'
    p = LOOKS[key]['p']
    if pct:
        k = int(pct) / 100
        return lambda x: LE.render_base(x) + (LE.render(x, p) - LE.render_base(x)) * k
    return lambda x: LE.render(x, p)


def okde(a, b):
    la = C.lin709_to_oklab(C.bt1886(a)); lb = C.lin709_to_oklab(C.bt1886(b))
    return np.linalg.norm(la - lb, axis=-1) * 100  # ΔE Oklab x100 (~ ΔE2000 em escala)


cc, ccn = C.colorchecker_srgb()
cc_lin = C.srgb_eotf(cc)
rows = []; metrics = []
for f in sorted(glob.glob(os.path.join(D_ALL, '*.cube'))):
    lut = C.read_cube(f); n = lut['n']
    tab = lut['table']
    fn_lut = A.fn_from_lut(lut, A.scene_to_samsunglog)       # entrada: linear de cena 709
    fn_raw = lambda x: C.apply_lut3d(x, lut)                 # entrada: código Samsung Log
    # 1) monotonicidade: eixo cinza e luma ao longo dos 3 eixos da grade
    diag = np.array([tab[i, i, i] for i in range(n)])
    mono_grey = bool(np.all(np.diff(diag, axis=0) >= -1e-6))
    # monotonicidade com a exposição: 1500 cores (dentro do gamut 709) + 500 só-BT.2020, de -6 a +6 stops
    lab = np.stack([rng.uniform(0.3, 0.8, 2000), rng.normal(0, 0.09, 2000), rng.normal(0, 0.09, 2000)], -1)
    l709 = C.oklab_to_lin709(lab); in709 = np.all(l709 >= 0, -1)
    cols709 = l709[in709][:1500]
    cols2020 = C.mat(np.abs(rng.normal(0, 1, (500, 3))) ** 2, C.M2020_TO_709)
    cols = np.vstack([cols709, cols2020]); cols = cols / np.maximum(cols @ C.LUMA709, 1e-6)[:, None] * 0.18
    evs = np.linspace(-6, 6, 49)
    sweep = cols[:, None, :] * (2 ** evs)[None, :, None]
    Ys = fn_lut(sweep) @ C.LUMA709
    drops = -np.diff(Ys, axis=1)
    viol = float(((drops > 0.002).any(1)[:len(cols709)]).mean())
    viol2020 = float(((drops > 0.002).any(1)[len(cols709):]).mean())
    maxdrop = float(drops.max())
    # 2) eixo neutro (cinza de cena de -6 a +5 stops)
    st = np.linspace(-6, 5, 45)
    g = np.stack([0.18 * 2 ** st] * 3, -1)
    lch = C.oklab_to_lch(C.lin709_to_oklab(C.bt1886(fn_lut(g))))
    sel = (lch[:, 0] > 0.12) & (lch[:, 0] < 0.97)
    cmax = float(lch[sel, 1].max()); cvar = float(np.ptp(lch[sel, 1]))
    hue_mean = float(np.degrees(np.arctan2(np.mean(np.sin(np.radians(lch[sel, 2]))), np.mean(np.cos(np.radians(lch[sel, 2]))))) % 360)
    # 3) clipping em cores naturais: ColorChecker (sem o preto) de -2 a +2 stops
    clips = []
    for ev in (-2, -1, 0, 1, 2):
        o = fn_lut(cc_lin[:23] * 2 ** ev)
        clips.append((o >= 0.999).any(-1).mean() + (o <= 0.002).all(-1).mean())
    clip_by_ev = [round(float(c) * 100, 1) for c in clips]
    # 4) erro de interpolação vs transformação exata (amostras aleatórias no domínio útil)
    xs = rng.uniform(0.12, 1.0, (20000, 3))
    ex = exact_fn(f)(xs); lx = fn_raw(xs)
    de = okde(lx, ex)
    # 5) banding / saltos / quebras de matiz (métricas da Etapa 3)
    r = A.analyze(fn_lut, 'scene', os.path.basename(f))
    r.update(dict(grade=f'{n}³', mono_exp_709=viol, mono_exp_2020=viol2020, mono_queda_max=maxdrop,
                  neutro_croma_max=cmax, neutro_croma_var=cvar, neutro_matiz=hue_mean,
                  clip_cc_por_ev=clip_by_ev, interp_dE_med=float(np.mean(de)), interp_dE_p99=float(np.percentile(de, 99)),
                  interp_dE_max=float(de.max())))
    metrics.append(r)
    print(os.path.basename(f), f'mono {viol:.3f} {viol2020:.3f} {maxdrop:.4f}', f'dE99 {r["interp_dE_p99"]:.2f}', flush=True)

# 6) "só look" x "tudo-em-um" (mesmo resultado esperado dentro do gamut 709)
lookcheck = []
base33 = C.read_cube(os.path.join(D_ALL, 'S25U_00_Base_Neutra_Log-Rec709_33.cube'))
for f in sorted(glob.glob(os.path.join(D_LOOK, '*.cube'))):
    m = re.match(r'Look_(\d\d)_(.+?)_(?:(\d+)pct_)?entrada709_33\.cube', os.path.basename(f))
    num, nome, pct = m.groups()
    allin = os.path.join(D_ALL, f'S25U_{num}_{nome}_' + (f'{pct}pct_' if pct else '') + '33.cube')
    la = C.read_cube(f); lb = C.read_cube(allin)
    xs = []
    for ev in (-1, 0, 1):
        xs.append(A.scene_to_samsunglog(cc_lin[:23] * 2 ** ev))
    xs = np.vstack(xs)
    two = C.apply_lut3d(C.apply_lut3d(xs, base33), la)
    one = C.apply_lut3d(xs, lb)
    d = okde(two, one)
    lookcheck.append(dict(arquivo=os.path.basename(f), dE_medio=float(d.mean()), dE_max=float(d.max())))

with open(os.path.join(VAL, 'validacao.json'), 'w') as fh:
    json.dump(dict(tudo_em_um=metrics, so_look=lookcheck), fh, indent=1, ensure_ascii=False, default=float)


def ok(b):
    return 'OK' if b else 'ATENÇÃO'


L = ['# Validação do Pack_LUTs_S25U', '',
     'Cada .cube foi lido de volta do disco e aplicado com interpolação tetraédrica (como o DaVinci Resolve).',
     'Entradas de teste: Samsung Log gerado pela fórmula oficial a partir de cores de cena conhecidas.', '',
     '## Tudo-em-um (Samsung Log → Rec.709)', '',
     '| Arquivo | Grade | Eixo cinza monótono | Exposição↑ escurece? (cores 709 / só-2020, queda máx) | Croma máx. no eixo neutro (Oklab) | Variação de croma do neutro | Clip ColorChecker −2/−1/0/+1/+2 EV (%) | Salto 10-bit máx | Maior salto de matiz (°) | Erro interp. ΔE méd / p99 | Cinza 18% → código | −1 / +1 stop → código |',
     '|---|---|---|---:|---:|---:|---|---:|---:|---|---:|---|']
for r in metrics:
    L.append(f"| {r['nome']} | {r['grade']} | {ok(r['monotono_cinza'])} | {r['mono_exp_709']*100:.1f}% / {r['mono_exp_2020']*100:.1f}% ({r['mono_queda_max']:.4f}) | {r['neutro_croma_max']:.4f} | {r['neutro_croma_var']:.4f} | "
             f"{' / '.join(str(c) for c in r['clip_cc_por_ev'])} | {r['saltos_10bit_max']} | {r['maior_salto_matiz_graus']:.1f} | "
             f"{r['interp_dE_med']:.2f} / {r['interp_dE_p99']:.2f} | {r['cinza18_saida']:.3f} | {r['cinza_-1st']:.3f} / {r['cinza_+1st']:.3f} |")
L += ['', 'Leitura: croma do eixo neutro ≈ 0 = cinza continua cinza; looks com temperatura/split-toning têm tinta INTENCIONAL '
      '(ex.: Golden Hour); "variação" pequena = a tinta não muda de cor entre sombra e realce sem querer. '
      'Clip = algum canal ≥ 0.999 (estouro) ou os três ≤ 0.002 (preto esmagado). Clip a +2 EV incluiria o patch branco, que deve mesmo chegar perto do branco. ΔE Oklab×100 < 1 é invisível.', '',
     '## Só look (Base 0 → Look) vs tudo-em-um', '', '| Arquivo | ΔE médio | ΔE máx |', '|---|---:|---:|']
for r in lookcheck:
    L.append(f"| {r['arquivo']} | {r['dE_medio']:.2f} | {r['dE_max']:.2f} |")
with open(os.path.join(VAL, 'VALIDACAO.md'), 'w') as fh:
    fh.write('\n'.join(L) + '\n')
print('\n'.join(L))
