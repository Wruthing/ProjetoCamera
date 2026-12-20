"""analise.py — métricas objetivas de LUTs/transformações em cartas sintéticas.
Dois domínios de entrada:
  'scene'   : a função recebe RGB linear de cena BT.709 (convertido internamente p/ o que ela espera)
  'display' : a função recebe sinal sRGB/Rec.709 já "bonito" (LUTs criativos/fotográficos)
Saída esperada de todas as funções: sinal de display Rec.709/sRGB 0-1 (decodificado aqui com gama 2.4 p/ medir).
"""
import numpy as np
import colorlib as C

BINS = {'vermelho': (0, 40), 'laranja/pele': (40, 75), 'amarelo': (75, 115), 'verde': (115, 175),
        'ciano': (175, 225), 'azul/céu': (225, 290), 'roxo/magenta': (290, 360)}


def _lch_disp(code, gamma=2.4):
    return C.oklab_to_lch(C.lin709_to_oklab(C.bt1886(code, gamma)))


def ring_lin709(L=0.565, Cc=0.08, step=10.0):
    h = np.arange(0, 360, step)
    lin = C.oklab_to_lin709(C.lch_to_oklab(np.stack([np.full_like(h, L), np.full_like(h, Cc), h], -1)))
    ok = np.all(lin >= 0, -1)
    return lin, ok


def skin_lin709():
    cc, _ = C.colorchecker_srgb()
    s = np.vstack([cc[0:2], C.skin_patches_srgb()])
    lin = C.srgb_eotf(s)
    # normaliza: pele clara do ColorChecker ~ 0.35 de reflectância -> mantém escala de reflectância
    return lin


def analyze(fn, domain, name, gamma=2.4):
    r = dict(nome=name, dominio=domain)
    if domain == 'scene':
        stops = np.linspace(-8, 7, 301)
        g = 0.18 * 2.0 ** stops
        out = fn(np.stack([g] * 3, -1))
        Y = out.mean(-1)
        r['cinza18_saida'] = float(np.interp(0, stops, Y))
        dY = np.gradient(Y, stops)
        r['contraste_meio'] = float(np.interp(0, stops, dY))      # código por stop no cinza
        r['preto_saida'] = float(fn(np.zeros((1, 3))).mean())
        # stops acima do cinza até 95% / 99.5% do branco de saída
        wmax = Y.max()
        r['stops_ate_95'] = float(np.interp(0.95 * wmax, Y, stops)) if Y[-1] > 0.95 * wmax else float('nan')
        r['branco_max'] = float(wmax)
        r['stops_sombra_ate_5pct'] = float(-np.interp(0.05, Y, stops)) if Y[0] < 0.05 else float('nan')
        # tolerância de exposição: variação do código de saída do cinza para -1/+1 stop
        r['cinza_-1st'] = float(np.interp(-1, stops, Y)); r['cinza_+1st'] = float(np.interp(1, stops, Y))
        neutral_in = np.stack([g] * 3, -1)
        ring, ok = ring_lin709()
        skin = skin_lin709()
        mono_in = neutral_in
    else:
        v = np.linspace(0, 1, 301)
        out = fn(np.stack([v] * 3, -1))
        Y = out.mean(-1)
        r['cinza18_saida'] = float(np.interp(C.srgb_oetf(0.18), v, Y))
        r['contraste_meio'] = float(np.interp(0.5, v, np.gradient(Y, v)))
        r['preto_saida'] = float(Y[0]); r['branco_max'] = float(Y.max())
        r['stops_ate_95'] = float('nan'); r['stops_sombra_ate_5pct'] = float('nan')
        r['cinza_-1st'] = float('nan'); r['cinza_+1st'] = float('nan')
        neutral_in = np.stack([v] * 3, -1)
        ring, ok = ring_lin709(L=0.62)
        ring = C.srgb_oetf(np.clip(ring, 0, 1))
        skin = C.srgb_oetf(np.clip(skin_lin709(), 0, 1))
        mono_in = neutral_in
    # monotonicidade e neutralidade no eixo cinza
    on = fn(mono_in)
    tol = 1e-4 if domain == 'scene' else 0.6 / 255
    r['monotono_cinza'] = bool(np.all(np.diff(on, axis=0) >= -tol))
    lchn = _lch_disp(on, gamma)
    sel = (lchn[:, 0] > 0.15) & (lchn[:, 0] < 0.95)
    r['croma_max_eixo_neutro'] = float(lchn[sel, 1].max()) if sel.any() else float('nan')
    r['croma_var_eixo_neutro'] = float(np.ptp(lchn[sel, 1])) if sel.any() else float('nan')
    # saturação/matiz por faixa
    o = fn(ring)
    if domain == 'scene':
        li = C.oklab_to_lch(C.lin709_to_oklab(ring))
        # referência: croma do cinza de mesma luminância passa pela mesma curva -> normaliza pelo ganho de L
    else:
        li = _lch_disp(ring, 2.2)  # sRGB ~ 2.2
    lo = _lch_disp(o, gamma)
    sat = lo[:, 1] / np.maximum(li[:, 1], 1e-6)
    dh = (lo[:, 2] - li[:, 2] + 180) % 360 - 180
    r['sat_por_faixa'] = {}; r['matiz_por_faixa'] = {}
    for bn, (h0, h1) in BINS.items():
        m = ok & (li[:, 2] >= h0) & (li[:, 2] < h1)
        r['sat_por_faixa'][bn] = float(np.median(sat[m])) if m.any() else float('nan')
        r['matiz_por_faixa'][bn] = float(np.median(dh[m])) if m.any() else float('nan')
    r['sat_media'] = float(np.nanmedian(list(r['sat_por_faixa'].values())))
    # pele
    so = fn(skin)
    ls = C.oklab_to_lch(C.lin709_to_oklab(skin if domain == 'scene' else C.srgb_eotf(skin)))
    lso = _lch_disp(so, gamma)
    r['pele_matiz_entrada'] = float(np.median(ls[:, 2])); r['pele_matiz_saida'] = float(np.median(lso[:, 2]))
    r['pele_sat'] = float(np.median(lso[:, 1] / ls[:, 1]))
    # rolloff de realces (só cena): laranja e azul-céu saturados de +1 a +5 stops
    if domain == 'scene':
        cols = {'laranja': np.array([0.9, 0.45, 0.15]), 'céu': np.array([0.25, 0.5, 0.95])}
        rr = {}
        for k, c in cols.items():
            base = c / (c @ C.LUMA709) * 0.18
            sts = np.array([1, 2, 3, 4, 5.0])
            ins = base[None] * (2 ** sts)[:, None]
            oo = fn(ins)
            l = _lch_disp(oo, gamma)
            rr[k] = dict(croma=l[:, 1].round(3).tolist(), canal_clip=int((oo >= 0.999).any(-1).sum()),
                         matiz=l[:, 2].round(1).tolist())
        r['realces'] = rr
    # banding: rampa 10-bit fina
    if domain == 'scene':
        sl = np.linspace(C.samsunglog_encode(0.0), 1.0, 1024)
        g2 = C.samsunglog_decode(sl)
        orr = fn(np.stack([g2] * 3, -1)).mean(-1)
    else:
        v = np.linspace(0, 1, 1024)
        orr = fn(np.stack([v] * 3, -1)).mean(-1)
    q = np.round(orr * 1023)
    mid = (q > 60) & (q < 960)
    d = np.diff(q[mid])
    r['saltos_10bit_max'] = int(d.max()) if d.size else 0
    s1 = np.diff(orr)
    s2 = np.abs(np.diff(s1))
    r['irregularidade_rampa'] = float(np.percentile(s2[mid[1:-1]], 99) / max(np.mean(np.abs(s1[mid[:-1]])), 1e-9)) if mid.sum() > 10 else float('nan')
    # quebras de matiz ao longo de rampas de croma (12 matizes)
    worst = 0.0
    for hh in np.arange(0, 360, 30.0):
        Cs = np.linspace(0.04, 0.30, 40)
        lab = C.lch_to_oklab(np.stack([np.full_like(Cs, 0.6), Cs, np.full_like(Cs, hh)], -1))
        lin = C.oklab_to_lin709(lab)
        okk = np.all(lin >= 0, -1) & np.all(lin <= 1, -1)
        if okk.sum() < 3:
            continue
        lin = lin[okk]
        inp = lin * (0.18 / 0.25) if domain == 'scene' else C.srgb_oetf(lin)
        lo2 = _lch_disp(fn(inp), gamma)
        hs = np.unwrap(np.radians(lo2[:, 2]))
        steps = np.degrees(np.abs(np.diff(hs)))
        if steps.size:
            worst = max(worst, float(steps.max()))
    r['maior_salto_matiz_graus'] = worst
    return r


def fn_from_lut(lut, domain_conv):
    """domain_conv: função que converte o input de teste para o domínio da LUT."""
    def f(x):
        x = np.asarray(x, dtype=np.float64)
        sh = x.shape
        y = domain_conv(x.reshape(-1, 3))
        if lut['kind'] == '3d':
            o = C.apply_lut3d(y, lut)
        else:
            o = C.apply_lut1d(y, lut)
        return o.reshape(sh)
    return f


def scene_to_samsunglog(lin709):
    lin2020 = C.mat(lin709, C.M709_TO_2020)
    return C.samsunglog_encode(lin2020)


def scene_chart(w=960):
    """Carta em linear de cena 709: rampa cinza (-7..+6 stops), anel de matizes em -1/0/+1 stop, pele e ColorChecker."""
    rows = []
    st = np.linspace(-7, 6, w)
    ramp = np.repeat((0.18 * 2 ** st)[None, :, None], 40, 0) * np.ones(3)
    rows.append(ramp)
    ring, ok = ring_lin709(L=0.565, Cc=0.11, step=360 / 24)
    ring = np.clip(ring, 0, None)
    pw = w // 24
    for ev in (-1, 0, 1):
        band = np.zeros((40, pw * 24, 3))
        for i in range(24):
            band[:, i * pw:(i + 1) * pw] = ring[i] * 2 ** ev
        rows.append(np.pad(band, ((0, 0), (0, w - pw * 24), (0, 0)), mode='edge'))
    skin = skin_lin709()
    cc, _ = C.colorchecker_srgb(); cc = C.srgb_eotf(cc)
    pw2 = w // 10
    band = np.zeros((40, pw2 * 10, 3))
    for i, s in enumerate(skin):
        band[:, i * pw2:(i + 1) * pw2] = s
    rows.append(np.pad(band, ((0, 0), (0, w - pw2 * 10), (0, 0)), mode='edge'))
    pw3 = w // 12
    for k in (0, 12):
        band = np.zeros((40, pw3 * 12, 3))
        for i in range(12):
            band[:, i * pw3:(i + 1) * pw3] = cc[k + i]
        rows.append(np.pad(band, ((0, 0), (0, w - pw3 * 12), (0, 0)), mode='edge'))
    return np.concatenate(rows, 0)


