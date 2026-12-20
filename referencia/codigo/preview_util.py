import numpy as np
from PIL import Image, ImageDraw, ImageFont
import skimage.data as SD
import colorlib as C
import lookengine as LE
import analise as A

try:
    FONT = ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf', 13)
    FONTB = ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf', 15)
except Exception:
    FONT = FONTB = ImageFont.load_default()


def to_synthetic_log(img_u8, ev=0.0):
    """Imagem sRGB 8-bit -> 'Samsung Log sintético': trata a imagem como saída da Base 0, inverte a curva
    para linear de cena (realces voltam a ter folga até ~12.0), aplica ev e codifica em Samsung Log BT.2020.
    É uma SIMULAÇÃO — não é footage real do S25 Ultra."""
    v = img_u8.astype(np.float64) / 255.0
    lin = LE.base_inverse_to_lin709(np.clip(v, 0, 0.995)) * (2.0 ** ev)
    return A.scene_to_samsunglog(lin)


def samples(scale=1.0):
    out = {}
    for nm, fn in (('cafe', SD.coffee), ('gato', SD.chelsea), ('foguete_ceu', SD.rocket)):
        im = fn()
        if scale != 1.0:
            im = np.asarray(Image.fromarray(im).resize((int(im.shape[1] * scale), int(im.shape[0] * scale)), Image.LANCZOS))
        out[nm] = im
    return out


def u8(x):
    return (np.clip(x, 0, 1) * 255 + 0.5).astype(np.uint8)


def label(img, text, bold=False):
    im = Image.fromarray(img)
    d = ImageDraw.Draw(im)
    f = FONTB if bold else FONT
    tw = d.textlength(text, font=f)
    d.rectangle([0, 0, tw + 10, 20], fill=(0, 0, 0))
    d.text((5, 2), text, fill=(255, 255, 255), font=f)
    return np.asarray(im)


def hstack(imgs, pad=6, bg=18):
    h = max(i.shape[0] for i in imgs)
    out = []
    for i, im in enumerate(imgs):
        if im.shape[0] < h:
            im = np.pad(im, ((0, h - im.shape[0]), (0, 0), (0, 0)), constant_values=bg)
        out.append(im)
        if i < len(imgs) - 1:
            out.append(np.full((h, pad, 3), bg, np.uint8))
    return np.concatenate(out, 1)


def vstack(imgs, pad=6, bg=18):
    w = max(i.shape[1] for i in imgs)
    out = []
    for i, im in enumerate(imgs):
        if im.shape[1] < w:
            im = np.pad(im, ((0, 0), (0, w - im.shape[1]), (0, 0)), constant_values=bg)
        out.append(im)
        if i < len(imgs) - 1:
            out.append(np.full((pad, w, 3), bg, np.uint8))
    return np.concatenate(out, 0)
