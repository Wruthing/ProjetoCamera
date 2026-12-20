"""Gera o Pack_LUTs_S25U: .cube (33/65), validação, previews e tabela de métricas."""
import os, json, time
import numpy as np
from PIL import Image, ImageDraw, ImageFont
import skimage.data as SD
import colorlib as C
import lookengine as LE
import analise as A
from presets import LOOKS, INTENSIDADES_CORINGA

ROOT = '/home/claude/proj/Pack_LUTs_S25U'
D_ALL = os.path.join(ROOT, '1_TudoEmUm_SamsungLog_para_Rec709')
D_PHONE = os.path.join(ROOT, '2_Variante_Celular_Gama22')
D_LOOK = os.path.join(ROOT, '3_So_Look_entrada_Rec709_da_Base0')
D_PREV = os.path.join(ROOT, 'Previews')
D_VAL = os.path.join(ROOT, 'Validacao')
for d in (D_ALL, D_PHONE, D_LOOK, D_PREV, D_VAL):
    os.makedirs(d, exist_ok=True)

HDR_LOG = ['Entrada: Samsung Log (Galaxy S25 Ultra), gamut BT.2020 D65, sinal 0-1 em niveis "data/full" (como o Resolve entrega ao LUT)',
           'Curva de entrada: Samsung Log White Paper 2025 (cinza 18% = 0.5279 = codigo 540)']
CREDIT = ['Gerado em codigo (Python/numpy) para o projeto S25U look iPhone - 2026-12-20', 'Nao contem dados de LUTs de terceiros']


def grid(n):
    return C.lut_identity(n)


def fname(*parts):
    return '_'.join(parts) + '.cube'


manifest = []
t0 = time.time()
looks_fn = {}

# --------------------------------------------- 0 Base neutra
for n in (33, 65):
    g = grid(n)
    out = LE.render_base(g, 2.4)
    p = os.path.join(D_ALL, fname('S25U_00_Base_Neutra_Log-Rec709', f'{n}'))
    C.write_cube(p, out, 'S25U 00 Base Neutra Log-Rec709 g2.4', HDR_LOG + ['Saida: Rec.709 / BT.1886 gama 2.4', 'Referencia tecnica, sem look'] + CREDIT, 6 if n == 33 else 5)
    manifest.append(dict(arquivo=os.path.relpath(p, ROOT), tipo='tudo-em-um', look='00 Base neutra', n=n, gama=2.4))
g = grid(33)
p = os.path.join(D_PHONE, fname('S25U_00_Base_Neutra_Log-Rec709_gama22', '33'))
C.write_cube(p, LE.render_base(g, 2.2), 'S25U 00 Base Neutra gama 2.2 celular', HDR_LOG + ['Saida: Rec.709 primarias, gama 2.2 (telas de celular/sRGB)'] + CREDIT)
manifest.append(dict(arquivo=os.path.relpath(p, ROOT), tipo='variante celular', look='00 Base neutra', n=33, gama=2.2))
looks_fn['00_Base_Neutra'] = lambda x: LE.render_base(x, 2.4)

# --------------------------------------------- looks
for key, L in LOOKS.items():
    p_ = L['p']
    num, nome = key.split('_', 1)
    for n in (33, 65):
        g = grid(n)
        out = LE.render(g, p_)
        if key.startswith('01_CORINGA'):
            base = LE.render_base(g, 2.4)
            for k in INTENSIDADES_CORINGA:
                o = base + (out - base) * k
                pth = os.path.join(D_ALL, fname(f'S25U_{num}_{nome}', f'{int(k*100)}pct', f'{n}'))
                C.write_cube(pth, o, f'S25U {num} {nome} {int(k*100)}pct', HDR_LOG + ['Saida: Rec.709 / BT.1886 gama 2.4', L['desc'], f'Intensidade {int(k*100)}% (mistura com a Base 0)'] + CREDIT, 6 if n == 33 else 5)
                manifest.append(dict(arquivo=os.path.relpath(pth, ROOT), tipo='tudo-em-um', look=f'{num} {nome} {int(k*100)}%', n=n, gama=2.4))
        else:
            pth = os.path.join(D_ALL, fname(f'S25U_{num}_{nome}', f'{n}'))
            C.write_cube(pth, out, f'S25U {num} {nome}', HDR_LOG + ['Saida: Rec.709 / BT.1886 gama 2.4', L['desc']] + CREDIT, 6 if n == 33 else 5)
            manifest.append(dict(arquivo=os.path.relpath(pth, ROOT), tipo='tudo-em-um', look=f'{num} {nome}', n=n, gama=2.4))
    # variante celular (gama 2.2) — 33
    g = grid(33)
    p22 = dict(p_); p22['out_gamma'] = 2.2
    o22 = LE.render(g, p22)
    if key.startswith('01_CORINGA'):
        b22 = LE.render_base(g, 2.2)
        for k in INTENSIDADES_CORINGA:
            pth = os.path.join(D_PHONE, fname(f'S25U_{num}_{nome}', f'{int(k*100)}pct', 'gama22', '33'))
            C.write_cube(pth, b22 + (o22 - b22) * k, f'S25U {num} {nome} {int(k*100)}pct gama 2.2', HDR_LOG + ['Saida: Rec.709 primarias, gama 2.2 (celular)', L['desc']] + CREDIT)
            manifest.append(dict(arquivo=os.path.relpath(pth, ROOT), tipo='variante celular', look=f'{num} {nome} {int(k*100)}%', n=33, gama=2.2))
    else:
        pth = os.path.join(D_PHONE, fname(f'S25U_{num}_{nome}', 'gama22', '33'))
        C.write_cube(pth, o22, f'S25U {num} {nome} gama 2.2', HDR_LOG + ['Saida: Rec.709 primarias, gama 2.2 (celular)', L['desc']] + CREDIT)
        manifest.append(dict(arquivo=os.path.relpath(pth, ROOT), tipo='variante celular', look=f'{num} {nome}', n=33, gama=2.2))
    # só look (entrada = saída da Base 0, Rec.709 gama 2.4)
    g = grid(33)
    ol = LE.render_look_from_base709(g, p_)
    if key.startswith('01_CORINGA'):
        for k in INTENSIDADES_CORINGA:
            pth = os.path.join(D_LOOK, fname(f'Look_{num}_{nome}', f'{int(k*100)}pct', 'entrada709', '33'))
            C.write_cube(pth, g + (ol - g) * k, f'Look {num} {nome} {int(k*100)}pct (entrada Rec709 da Base 0)',
                         ['Entrada: Rec.709 gama 2.4 gerado pela LUT S25U_00_Base_Neutra (ou video Rec.709 comum, com resultado aproximado)', L['desc']] + CREDIT)
            manifest.append(dict(arquivo=os.path.relpath(pth, ROOT), tipo='so-look', look=f'{num} {nome} {int(k*100)}%', n=33, gama=2.4))
    else:
        pth = os.path.join(D_LOOK, fname(f'Look_{num}_{nome}', 'entrada709', '33'))
        C.write_cube(pth, ol, f'Look {num} {nome} (entrada Rec709 da Base 0)',
                     ['Entrada: Rec.709 gama 2.4 gerado pela LUT S25U_00_Base_Neutra (ou video Rec.709 comum, com resultado aproximado)', L['desc']] + CREDIT)
        manifest.append(dict(arquivo=os.path.relpath(pth, ROOT), tipo='so-look', look=f'{num} {nome}', n=33, gama=2.4))
    looks_fn[key] = (lambda pp: (lambda x: LE.render(x, pp)))(p_)
    print(f'{key} ok  {time.time()-t0:.0f}s', flush=True)

with open(os.path.join(D_VAL, 'manifesto.json'), 'w') as f:
    json.dump(manifest, f, indent=1, ensure_ascii=False)
print('cubes:', len(manifest))
