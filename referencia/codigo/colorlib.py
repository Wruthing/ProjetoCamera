"""
colorlib.py — biblioteca de cor do projeto S25 Ultra / look iPhone.
Tudo em numpy float64. Sem dependência de LUTs de terceiros.

Fontes das fórmulas:
- Samsung Log: Samsung Log White Paper (2025), constantes reproduzidas no pacote npm
  `color-space` 3.6.0 (CC0), conferidas contra a tabela 1 do white paper e o
  "Samsung Log to Linear 1DLUT v1.0".
- Apple Log: colour-science (apple_log_profile), mesmas constantes.
- BT.2020 / BT.709 primárias: ITU-R.
- Oklab: Björn Ottosson (2020), domínio público.
- Compressão de gamut: inspirada no ACES Reference Gamut Compression (ACES 1.3).
"""
import numpy as np

# ---------------------------------------------------------------- Samsung Log
SL = dict(xt=0.01, x0=-0.05, yt=0.206561909,
          a1=0.258984868, b1=0.0003645, g1=0.720504856,
          a2=-0.20942, b2=0.016904, g2=-0.24597)


def samsunglog_encode(x):
    x = np.asarray(x, dtype=np.float64)
    p = SL
    hi = p['a1'] * np.log10(np.maximum(x + p['b1'], 1e-12)) + p['g1']
    lo = p['a2'] * np.log10(np.maximum(p['b2'] - x, 1e-12)) + p['g2']
    y = np.where(x >= p['xt'], hi, np.where(x >= p['x0'], lo, 0.0))
    return y


def samsunglog_decode(y):
    y = np.asarray(y, dtype=np.float64)
    p = SL
    hi = 10.0 ** ((y - p['g1']) / p['a1']) - p['b1']
    lo = p['b2'] - 10.0 ** ((y - p['g2']) / p['a2'])
    return np.where(y >= p['yt'], hi, np.where(y >= 0, lo, p['x0']))


# ---------------------------------------------------------------- Apple Log
AL = dict(R0=-0.05641088, Rt=0.01, c=47.28711236, be=0.00964052, ga=0.08550479, de=0.69336945)
AL['Pt'] = AL['c'] * (AL['Rt'] - AL['R0']) ** 2


def applelog_encode(R):
    R = np.asarray(R, dtype=np.float64)
    p = AL
    return np.where(R < p['R0'], 0.0,
                    np.where(R < p['Rt'], p['c'] * (R - p['R0']) ** 2,
                             p['ga'] * np.log2(np.maximum(R + p['be'], 1e-12)) + p['de']))


def applelog_decode(P):
    P = np.asarray(P, dtype=np.float64)
    p = AL
    return np.where(P < 0, p['R0'],
                    np.where(P < p['Pt'], np.sqrt(np.maximum(P, 0) / p['c']) + p['R0'],
                             2.0 ** ((P - p['de']) / p['ga']) - p['be']))


# ---------------------------------------------------------------- matrizes
def _npm(prim, white):
    """Matriz RGB->XYZ normalizada a partir de primárias xy e branco xy."""
    def xyz(xy):
        x, y = xy
        return np.array([x / y, 1.0, (1 - x - y) / y])
    P = np.stack([xyz(p) for p in prim], axis=1)
    S = np.linalg.solve(P, xyz(white))
    return P * S


D65 = (0.3127, 0.3290)
P709 = [(0.640, 0.330), (0.300, 0.600), (0.150, 0.060)]
P2020 = [(0.708, 0.292), (0.170, 0.797), (0.131, 0.046)]
M709_XYZ = _npm(P709, D65)
M2020_XYZ = _npm(P2020, D65)
M2020_TO_709 = np.linalg.inv(M709_XYZ) @ M2020_XYZ
M709_TO_2020 = np.linalg.inv(M2020_TO_709)
LUMA709 = M709_XYZ[1]          # coeficientes de luminância Rec.709
LUMA2020 = M2020_XYZ[1]


def mat(img, M):
    return np.einsum('...c,dc->...d', img, M)


# ---------------------------------------------------------------- gamut compression (estilo ACES RGC)
def gamut_compress(rgb, thr=(0.815, 0.803, 0.880), lim=(1.147, 1.264, 1.312), power=1.2):
    """Comprime suavemente valores fora do gamut (negativos) em direção ao acromático.
    Mantém intocado tudo que está dentro do limiar."""
    rgb = np.asarray(rgb, dtype=np.float64)
    ach = np.max(rgb, axis=-1, keepdims=True)
    safe = np.where(np.abs(ach) < 1e-10, 1e-10, np.abs(ach))
    dist = np.where(ach == 0, 0.0, (ach - rgb) / safe)
    thr = np.array(thr); lim = np.array(lim)
    scl = (lim - thr) / np.power(np.power((1 - thr) / (lim - thr), -power) - 1, 1 / power)
    nd = (dist - thr) / scl
    cd = thr + scl * nd / np.power(1 + np.power(np.maximum(nd, 0), power), 1 / power)
    cdist = np.where(dist < thr, dist, cd)
    return ach - cdist * safe


# ---------------------------------------------------------------- display encodings
def bt1886_inv(L, gamma=2.4):
    """Luz de display relativa (0..1) -> sinal (gamma 2.4 = Rec.709/BT.1886, 2.2 = celular/sRGB-ish)."""
    return np.power(np.clip(L, 0, 1), 1.0 / gamma)


def bt1886(V, gamma=2.4):
    return np.power(np.clip(V, 0, 1), gamma)


def srgb_oetf(L):
    L = np.clip(L, 0, 1)
    return np.where(L <= 0.0031308, 12.92 * L, 1.055 * np.power(L, 1 / 2.4) - 0.055)


def srgb_eotf(V):
    V = np.clip(V, 0, 1)
    return np.where(V <= 0.04045, V / 12.92, np.power((V + 0.055) / 1.055, 2.4))


# ---------------------------------------------------------------- Oklab
_M1 = np.array([[0.4122214708, 0.5363325363, 0.0514459929],
                [0.2119034982, 0.6806995451, 0.1073969566],
                [0.0883024619, 0.2817188376, 0.6299787005]])
_M2 = np.array([[0.2104542553, 0.7936177850, -0.0040720468],
                [1.9779984951, -2.4285922050, 0.4505937099],
                [0.0259040371, 0.7827717662, -0.8086757660]])
_M1i = np.linalg.inv(_M1)
_M2i = np.linalg.inv(_M2)


def lin709_to_oklab(rgb):
    lms = mat(rgb, _M1)
    lms_ = np.cbrt(lms)
    return mat(lms_, _M2)


def oklab_to_lin709(lab):
    lms_ = mat(lab, _M2i)
    return mat(lms_ ** 3, _M1i)


def oklab_to_lch(lab):
    L, a, b = lab[..., 0], lab[..., 1], lab[..., 2]
    C = np.hypot(a, b)
    h = np.degrees(np.arctan2(b, a)) % 360
    return np.stack([L, C, h], -1)


def lch_to_oklab(lch):
    L, C, h = lch[..., 0], lch[..., 1], np.radians(lch[..., 2])
    return np.stack([L, C * np.cos(h), C * np.sin(h)], -1)


# ---------------------------------------------------------------- chromatic adaptation (temperatura)
def cct_to_xy(T):
    """Locus de luz do dia CIE (4000-25000 K) — usado só para deslocamentos pequenos de temperatura."""
    T = float(T)
    if T <= 7000:
        x = -4.6070e9 / T**3 + 2.9678e6 / T**2 + 0.09911e3 / T + 0.244063
    else:
        x = -2.0064e9 / T**3 + 1.9018e6 / T**2 + 0.24748e3 / T + 0.237040
    y = -3.000 * x * x + 2.870 * x - 0.275
    return (x, y)


_CAT02 = np.array([[0.7328, 0.4296, -0.1624],
                   [-0.7036, 1.6975, 0.0061],
                   [0.0030, 0.0136, 0.9834]])


def wb_matrix_709(src_T, dst_T=6504.0, tint=0.0):
    """Matriz em RGB linear 709 que adapta de um branco de cena src_T para dst_T (CAT02 von Kries).
    src_T < dst_T  => imagem fica mais FRIA ; src_T > dst_T => mais QUENTE.
    tint: deslocamento em y (positivo = verde, negativo = magenta) aplicado ao branco de origem."""
    def XYZ(xy):
        x, y = xy
        return np.array([x / y, 1.0, (1 - x - y) / y])
    xs, ys = cct_to_xy(src_T); ys += tint
    xd, yd = cct_to_xy(dst_T)
    ws = _CAT02 @ XYZ((xs, ys)); wd = _CAT02 @ XYZ((xd, yd))
    A = np.linalg.inv(_CAT02) @ np.diag(wd / ws) @ _CAT02
    M = np.linalg.inv(M709_XYZ) @ A @ M709_XYZ
    # normaliza para não mudar a luminância do cinza
    g = M @ np.ones(3)
    return M / (LUMA709 @ g)


# ---------------------------------------------------------------- LUT IO
def lut_identity(n):
    t = np.linspace(0, 1, n)
    # ordem .cube: R varia mais rápido
    b, g, r = np.meshgrid(t, t, t, indexing='ij')
    return np.stack([r, g, b], -1)  # shape (n,n,n,3) indexado [b,g,r]


def write_cube(path, table, title, comments=(), decimals=6):
    n = table.shape[0]
    flat = table.reshape(-1, 3)
    fmt = f'%.{decimals}f %.{decimals}f %.{decimals}f'
    with open(path, 'w', newline='\n') as f:
        f.write(f'TITLE "{title}"\n')
        for c in comments:
            f.write(f'# {c}\n')
        f.write(f'LUT_3D_SIZE {n}\n')
        f.write('DOMAIN_MIN 0.0 0.0 0.0\nDOMAIN_MAX 1.0 1.0 1.0\n')
        np.savetxt(f, np.clip(flat, 0, 1), fmt=fmt)


def read_cube(path):
    n = None; rows = []; dmin = np.zeros(3); dmax = np.ones(3); is1d = False
    with open(path, 'r', errors='ignore') as f:
        for line in f:
            s = line.strip()
            if not s or s.startswith('#'):
                continue
            k = s.split()
            if k[0] == 'LUT_3D_SIZE':
                n = int(k[1])
            elif k[0] == 'LUT_1D_SIZE':
                n = int(k[1]); is1d = True
            elif k[0] == 'DOMAIN_MIN':
                dmin = np.array(list(map(float, k[1:4])))
            elif k[0] == 'DOMAIN_MAX':
                dmax = np.array(list(map(float, k[1:4])))
            elif k[0] in ('TITLE', 'LUT_3D_INPUT_RANGE', 'LUT_1D_INPUT_RANGE'):
                continue
            else:
                try:
                    rows.append([float(v) for v in k[:3]])
                except ValueError:
                    pass
    arr = np.array(rows)
    if is1d:
        return dict(kind='1d', n=n, table=arr, dmin=dmin, dmax=dmax)
    return dict(kind='3d', n=n, table=arr.reshape(n, n, n, 3), dmin=dmin, dmax=dmax)


def read_hald(path):
    from PIL import Image
    im = np.asarray(Image.open(path).convert('RGB'), dtype=np.float64) / 255.0
    side = im.shape[0]
    level = int(round(side ** (1 / 3)))
    n = level * level
    flat = im.reshape(-1, 3)
    return dict(kind='3d', n=n, table=flat.reshape(n, n, n, 3), dmin=np.zeros(3), dmax=np.ones(3))


def apply_lut3d(img, lut):
    """Interpolação tetraédrica (como Resolve). img em [domínio], shape (...,3)."""
    table = lut['table']; n = lut['n']
    x = (np.asarray(img, dtype=np.float64) - lut['dmin']) / (lut['dmax'] - lut['dmin'])
    x = np.clip(x, 0, 1) * (n - 1)
    i = np.minimum(np.floor(x).astype(int), n - 2)
    f = x - i
    r, g, b = f[..., 0], f[..., 1], f[..., 2]
    ir, ig, ib = i[..., 0], i[..., 1], i[..., 2]

    def T(dr, dg, db):
        return table[ib + db, ig + dg, ir + dr]
    c000 = T(0, 0, 0); c111 = T(1, 1, 1)
    out = np.zeros(x.shape)
    conds = [
        (r > g) & (g > b), (r > b) & (b >= g), (b >= r) & (r > g),
        (g >= r) & (r > b), (g > b) & (b >= r), (b >= g) & (g >= r)]
    # cada caso: ordem dos eixos decrescente
    cases = [
        ((1, 0, 0), (1, 1, 0), r, g, b),
        ((1, 0, 0), (1, 0, 1), r, b, g),
        ((0, 0, 1), (1, 0, 1), b, r, g),
        ((0, 1, 0), (1, 1, 0), g, r, b),
        ((0, 1, 0), (0, 1, 1), g, b, r),
        ((0, 0, 1), (0, 1, 1), b, g, r)]
    done = np.zeros(r.shape, bool)
    for cond, (p1, p2, a, bb, c) in zip(conds, cases):
        m = cond & ~done
        if not m.any():
            continue
        c1 = T(*p1); c2 = T(*p2)
        v = ((1 - a)[..., None] * c000 + (a - bb)[..., None] * c1 +
             (bb - c)[..., None] * c2 + c[..., None] * c111)
        out[m] = v[m]
        done |= m
    # casos restantes (empates exatos tipo r==g==b)
    m = ~done
    if m.any():
        c1 = T(1, 0, 0); c2 = T(1, 1, 0)
        v = ((1 - r)[..., None] * c000 + (r - g)[..., None] * c1 +
             (g - b)[..., None] * c2 + b[..., None] * c111)
        out[m] = v[m]
    return out


def apply_lut1d(img, lut):
    t = lut['table']; n = lut['n']
    x = np.clip((np.asarray(img) - lut['dmin']) / (lut['dmax'] - lut['dmin']), 0, 1)
    pos = np.linspace(0, 1, n)
    out = np.empty_like(x)
    for c in range(3):
        out[..., c] = np.interp(x[..., c], pos, t[:, c])
    return out


# ---------------------------------------------------------------- cartas sintéticas
def colorchecker_srgb():
    """24 patches ColorChecker (valores sRGB 8-bit, referência BabelColor/X-Rite pós-2009, D50->sRGB comum)."""
    v = [
        (115, 82, 68), (194, 150, 130), (98, 122, 157), (87, 108, 67), (133, 128, 177), (103, 189, 170),
        (214, 126, 44), (80, 91, 166), (193, 90, 99), (94, 60, 108), (157, 188, 64), (224, 163, 46),
        (56, 61, 150), (70, 148, 73), (175, 54, 60), (231, 199, 31), (187, 86, 149), (8, 133, 161),
        (243, 243, 242), (200, 200, 200), (160, 160, 160), (122, 122, 121), (85, 85, 85), (52, 52, 52)]
    names = ['pele escura', 'pele clara', 'céu azul', 'folhagem', 'flor azul', 'verde-azulado',
             'laranja', 'azul púrpura', 'vermelho moderado', 'roxo', 'verde-amarelo', 'laranja-amarelo',
             'azul', 'verde', 'vermelho', 'amarelo', 'magenta', 'ciano',
             'branco', 'cinza 8', 'cinza 6.5', 'cinza 5', 'cinza 3.5', 'preto']
    return np.array(v) / 255.0, names


def skin_patches_srgb():
    """Tons de pele variados (sRGB 8-bit) — escala aproximada de claro a escuro, usados só como teste."""
    v = [(255, 224, 196), (241, 194, 167), (224, 172, 138), (198, 145, 110), (168, 117, 85),
         (141, 85, 54), (110, 70, 48), (80, 51, 36)]
    return np.array(v) / 255.0
