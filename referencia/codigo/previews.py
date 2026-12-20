"""Previews antes/depois (aplicando os .cube 33³ reais) sobre Samsung Log SINTÉTICO + carta sintética."""
import os, glob
import numpy as np
from PIL import Image
import colorlib as C
import lookengine as LE
import analise as A
import preview_util as PU
from analise import scene_chart

ROOT = '/home/claude/proj/Pack_LUTs_S25U'
D_ALL = os.path.join(ROOT, '1_TudoEmUm_SamsungLog_para_Rec709')
D_PREV = os.path.join(ROOT, 'Previews')
S = PU.samples(0.6)
logs = {k: PU.to_synthetic_log(v) for k, v in S.items()}
chart_log = A.scene_to_samsunglog(scene_chart(900)[:, :, :])


def apply(path, x):
    return C.apply_lut3d(x, C.read_cube(path))


files = sorted(f for f in glob.glob(os.path.join(D_ALL, '*_33.cube')))
summary_rows = []
for f in files:
    nm = os.path.basename(f).replace('_33.cube', '')
    lut = C.read_cube(f)
    before = [PU.label(PU.u8(logs[k]), 'ANTES: Samsung Log (simulado)' if i == 0 else '') for i, k in enumerate(logs)]
    after = [PU.label(PU.u8(C.apply_lut3d(logs[k], lut)), 'DEPOIS: ' + nm if i == 0 else '') for i, k in enumerate(logs)]
    ch = PU.label(PU.u8(C.apply_lut3d(chart_log, lut)), 'Carta: rampa -7..+6 stops | matizes -1/0/+1 EV | peles | ColorChecker')
    img = PU.vstack([PU.hstack(before), PU.hstack(after), ch])
    Image.fromarray(img).save(os.path.join(D_PREV, f'Preview_{nm}.png'))
    summary_rows.append(PU.hstack([PU.label(PU.u8(C.apply_lut3d(logs[k], lut)), nm if i == 0 else '') for i, k in enumerate(logs)]))
    print(nm, flush=True)

# folha com todos
first = PU.hstack([PU.label(PU.u8(logs[k]), 'Samsung Log (simulado)' if i == 0 else '') for i, k in enumerate(logs)])
allimg = PU.vstack([first] + summary_rows)
im = Image.fromarray(allimg)
im = im.resize((im.width * 2 // 3, im.height * 2 // 3), Image.LANCZOS)
im.save(os.path.join(D_PREV, '00_Todos_os_looks.png'))

# teste de tolerância de exposição do CORINGA (-1, 0, +1 stop)
cor = C.read_cube(os.path.join(D_ALL, 'S25U_01_CORINGA_iPhone_Vivo_100pct_33.cube'))
base = C.read_cube(os.path.join(D_ALL, 'S25U_00_Base_Neutra_Log-Rec709_33.cube'))
rows = []
for k in ('cafe', 'foguete_ceu'):
    r = []
    for ev in (-1, 0, 1):
        lg = PU.to_synthetic_log(S[k], ev)
        r.append(PU.label(PU.u8(C.apply_lut3d(lg, cor)), f'CORINGA, exposição {ev:+d} stop'))
    rows.append(PU.hstack(r))
    r = []
    for ev in (-1, 0, 1):
        lg = PU.to_synthetic_log(S[k], ev)
        r.append(PU.label(PU.u8(C.apply_lut3d(lg, base)), f'Base 0, exposição {ev:+d} stop'))
    rows.append(PU.hstack(r))
Image.fromarray(PU.vstack(rows)).save(os.path.join(D_PREV, '01_CORINGA_teste_exposicao_-1_0_+1.png'))
print('ok')
