"""
lookengine.py — pipeline paramétrico Samsung Log -> look -> Rec.709.

Ordem (documentada no relatório):
 1. Samsung Log (código 0-1, níveis "data/full" como no Resolve) -> linear de cena BT.2020 (fórmula oficial)
 2. exposição (stops)
 3. BT.2020 -> BT.709 linear + compressão suave de gamut (estilo ACES RGC)
 4. balanço/temperatura (CAT02, normalizado em luminância)
 5. curva de tom (escala tipo Michaelis-Menten/"Daniele" com pé), aplicada sobre a norma max(RGB)
    misturada com a versão por canal (pc_mix) -> rolloff natural de realces
 6. dessaturação de realces + controle de saturação em sombras
 7. Oklab LCh: saturação global, "vibrance" (protege cores já saturadas), ganho e giro de matiz por faixa,
    proteção/atração de pele, split-toning
 8. mapeamento de gamut para o display (reduz croma a L constante até caber em [0,1])
 9. fade (preto levantado) opcional
10. codificação de saída: gama 2.4 (Rec.709/BT.1886, padrão) ou 2.2 (variante para celular)
"""
import numpy as np
from scipy.optimize import brentq
import colorlib as C

HUE_CENTERS = {'red': 25.0, 'orange': 55.0, 'yellow': 100.0, 'green': 145.0,
               'cyan': 200.0, 'blue': 262.0, 'magenta': 330.0}


def smoothstep(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0, 1)
    return t * t * (3 - 2 * t)


class Tone:
    """y = f^2/(f+t), f = n*(x/(x+s))^g ; resolvido para (x=mid_in -> mid_out) e (x=xw -> 1.0)."""
    def __init__(self, g=1.12, t=0.012, mid_out=0.14, xw=16.0, mid_in=0.18):
        self.g, self.t, self.xw = g, t, xw
        fw = (1 + np.sqrt(1 + 4 * t)) / 2

        def y_of(x, s):
            n = fw / (xw / (xw + s)) ** g
            f = n * (x / (x + s)) ** g
            return f * f / (f + t)
        self._y = y_of
        self.s = brentq(lambda s: y_of(mid_in, s) - mid_out, 1e-4, 1e3)
        self.n = fw / (xw / (xw + self.s)) ** g

    def __call__(self, x):
        x = np.maximum(np.asarray(x, dtype=np.float64), 0)
        f = self.n * (x / (x + self.s)) ** self.g
        return np.minimum(f * f / (f + self.t), 1.0)

    def inverse(self, y):
        y = np.clip(np.asarray(y, dtype=np.float64), 0, 0.999999)
        # f^2 - y f - y t = 0
        f = (y + np.sqrt(y * y + 4 * y * self.t)) / 2
        r = (f / self.n) ** (1 / self.g)
        r = np.minimum(r, 0.999999)
        return self.s * r / (1 - r)


def hue_weights(h, centers, sigma=24.0):
    keys = list(centers)
    cs = np.array([centers[k] for k in keys])
    d = (h[..., None] - cs + 180) % 360 - 180
    w = np.exp(-0.5 * (d / sigma) ** 2)
    return keys, w / np.maximum(w.sum(-1, keepdims=True), 1e-9)


DEFAULT = dict(
    exposure=0.0, warm=0.0, tint=0.0,
    g=1.12, t=0.012, mid_out=0.14, xw=16.0, pc_mix=0.3,
    hl_desat=0.5, hl_start=0.75, shadow_sat=1.0,
    sat=1.0, vib_knee=(0.10, 0.28),
    hue_gain={}, hue_shift={}, hue_light={},
    skin=dict(strength=0.0, target=58.0, width=14.0, sat=1.0),
    split=dict(shadow_ab=(0.0, 0.0), high_ab=(0.0, 0.0), amount=0.0),
    fade=0.0, white_cap=1.0, out_gamma=2.4,
)


def P(**kw):
    p = {k: (v.copy() if isinstance(v, dict) else v) for k, v in DEFAULT.items()}
    for k, v in kw.items():
        if isinstance(v, dict) and isinstance(p.get(k), dict):
            p[k].update(v)
        else:
            p[k] = v
    return p


def _gamut_map_oklab(lab):
    """Reduz croma a L constante até RGB linear 709 caber em [0,1]."""
    lab = lab.copy()
    lab[..., 0] = np.clip(lab[..., 0], 0, 1)
    rgb = C.oklab_to_lin709(lab)
    bad = np.any((rgb < -1e-7) | (rgb > 1 + 1e-7), -1)
    if bad.any():
        sub = lab[bad]
        lo = np.zeros(len(sub)); hi = np.ones(len(sub))
        for _ in range(16):
            mid = (lo + hi) / 2
            t = sub.copy(); t[:, 1:] *= mid[:, None]
            r = C.oklab_to_lin709(t)
            ok = np.all((r >= -1e-7) & (r <= 1 + 1e-7), -1)
            lo = np.where(ok, mid, lo); hi = np.where(ok, hi, mid)
        sub[:, 1:] *= lo[:, None]
        lab[bad] = sub
        rgb = C.oklab_to_lin709(lab)
    return np.clip(rgb, 0, 1)


def render_from_lin709(lin, p):
    """lin: RGB linear de cena BT.709 (já com exposição/WB). Retorna sinal de display codificado."""
    tone = Tone(p['g'], p['t'], p['mid_out'], p['xw'])
    lin = np.maximum(lin, 0)
    # --- 5. curva de tom híbrida
    n = np.max(lin, -1, keepdims=True)
    ratio = tone(n) / np.maximum(n, 1e-10)
    out_norm = lin * ratio
    out_pc = tone(lin)
    disp = (1 - p['pc_mix']) * out_norm + p['pc_mix'] * out_pc
    # --- 6. dessaturação de realces (rumo à luminância de saída)
    Yd = disp @ C.LUMA709
    w = smoothstep(p['hl_start'], 1.0, tone(n)[..., 0]) * p['hl_desat']
    disp = disp + (Yd[..., None] - disp) * w[..., None]
    disp = np.maximum(disp, 0)
    # --- 7. Oklab
    lab = C.lin709_to_oklab(disp)
    L, a, b = lab[..., 0], lab[..., 1], lab[..., 2]
    Cc = np.hypot(a, b); h = np.degrees(np.arctan2(b, a)) % 360
    keys, W = hue_weights(h, HUE_CENTERS)
    g_h = np.ones_like(h); dh = np.zeros_like(h); dL = np.zeros_like(h)
    for i, k in enumerate(keys):
        g_h += W[..., i] * (p['hue_gain'].get(k, 1.0) - 1.0)
        dh += W[..., i] * p['hue_shift'].get(k, 0.0)
        dL += W[..., i] * p['hue_light'].get(k, 0.0)
    # proteção de neutros: cores quase cinzas não recebem giro de matiz nem ganho por faixa
    neutral_guard = smoothstep(0.004, 0.03, Cc)
    # vibrance: menos ganho para croma já alta
    k0, k1 = p['vib_knee']
    vib = 1.0 - smoothstep(k0, k1, Cc)
    gain = p['sat'] * (1 + (g_h - 1) * (0.35 + 0.65 * vib))
    # pele
    sk = p['skin']
    if sk['strength'] > 0:
        dsk = (h - sk['target'] + 180) % 360 - 180
        wsk = np.exp(-0.5 * (dsk / sk['width']) ** 2) * smoothstep(0.015, 0.04, Cc) * (1 - smoothstep(0.16, 0.24, Cc))
        wsk *= smoothstep(0.25, 0.4, L) * (1 - smoothstep(0.93, 0.99, L))
        wsk *= sk['strength']
        # ganho da pele substitui o ganho geral, giro de matiz puxa para o alvo
        gain = gain * (1 - wsk) + (p['sat'] * sk['sat']) * wsk
        dh = dh * (1 - wsk) + (-dsk * 0.45) * wsk
    # saturação em sombras
    if p['shadow_sat'] != 1.0:
        sh = 1 - smoothstep(0.12, 0.45, L)
        gain = gain * (1 + (p['shadow_sat'] - 1) * sh)
    h2 = h + dh * neutral_guard
    C2 = Cc * gain
    L2 = L + dL * neutral_guard * smoothstep(0.02, 0.08, Cc)
    a2 = C2 * np.cos(np.radians(h2)); b2 = C2 * np.sin(np.radians(h2))
    # split toning
    sp = p['split']
    if sp['amount'] > 0:
        ws = (1 - smoothstep(0.15, 0.55, L2)) * sp['amount']
        wh = smoothstep(0.55, 0.95, L2) * sp['amount']
        a2 = a2 + ws * sp['shadow_ab'][0] + wh * sp['high_ab'][0]
        b2 = b2 + ws * sp['shadow_ab'][1] + wh * sp['high_ab'][1]
    lab2 = np.stack([L2, a2, b2], -1)
    disp = _gamut_map_oklab(lab2)
    # --- 9. fade / teto de branco
    if p['fade'] > 0 or p['white_cap'] < 1:
        disp = p['fade'] + disp * (p['white_cap'] - p['fade'])
    # --- 10. codificação
    return C.bt1886_inv(disp, p['out_gamma'])


def scene_lin709_from_log(logrgb, p):
    lin = C.samsunglog_decode(logrgb) * (2.0 ** p['exposure'])
    lin = C.mat(lin, C.M2020_TO_709)
    lin = C.gamut_compress(lin)
    if p['warm'] or p['tint']:
        M = C.wb_matrix_709(6504.0 + p['warm'], 6504.0, p['tint'])
        lin = C.mat(lin, M)
    return lin


def render(logrgb, p):
    return render_from_lin709(scene_lin709_from_log(logrgb, p), p)


# ------------------------------------------------ base neutra (LUT 0): por canal, sem edições de cor
BASE = dict(g=1.10, t=0.010, mid_out=0.12, xw=12.0)
_base_tone = None


def base_tone():
    global _base_tone
    if _base_tone is None:
        _base_tone = Tone(BASE['g'], BASE['t'], BASE['mid_out'], BASE['xw'])
    return _base_tone


def render_base(logrgb, out_gamma=2.4):
    lin = C.samsunglog_decode(logrgb)
    lin = C.gamut_compress(C.mat(lin, C.M2020_TO_709))
    return C.bt1886_inv(base_tone()(np.maximum(lin, 0)), out_gamma)


def base_inverse_to_lin709(code709):
    """Inverte a LUT 0 (por canal) -> linear de cena 709. Usado nos LUTs 'só look' (entrada Rec.709)."""
    disp = C.bt1886(code709, 2.4)
    return base_tone().inverse(disp)


def render_look_from_base709(code709, p):
    lin = base_inverse_to_lin709(code709) * (2.0 ** p['exposure'])
    if p['warm'] or p['tint']:
        lin = C.mat(lin, C.wb_matrix_709(6504.0 + p['warm'], 6504.0, p['tint']))
    return render_from_lin709(lin, p)
