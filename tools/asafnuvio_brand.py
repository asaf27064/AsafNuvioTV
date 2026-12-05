# -*- coding: utf-8 -*-
"""
AsafNuvio TV branding (Asaf, 2026-12-05: "לעשות את זה יותר אפליקציה שלנו"). Draws our mark and name over every image
Arc ships with its own ("nuvio Arc" wordmark, intro lettering, launcher icons in 16 colours, 80 TV banners), with the
same names and sizes, into app/src/full/res: the flavour's resources override main's, so Arc's own files stay as they
are and its updates merge without touching these.

    python tools/asafnuvio_brand.py <path to the site's public/assets/nuvio-mark.webp>
"""
import os, re, sys, glob
from PIL import Image, ImageDraw, ImageFont, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MAIN = os.path.join(ROOT, 'app', 'src', 'main', 'res')
OUT = os.path.join(ROOT, 'app', 'src', 'full', 'res')
MARK = Image.open(sys.argv[1]).convert('RGBA')
FONT = r'C:\Windows\Fonts\Rubik-Black.ttf'
FONT_MED = r'C:\Windows\Fonts\Rubik-Bold.ttf'
BLUE_A, BLUE_B = (56, 168, 255), (123, 108, 255)

COLORS = {
    'amber': (255, 176, 46), 'arctic_blue': (120, 200, 255), 'copper': (214, 128, 82), 'crimson': (220, 40, 70),
    'emerald': (40, 200, 130), 'emerald_green': (30, 170, 100), 'glass': (180, 200, 230), 'gold': (240, 200, 80),
    'graphite': (120, 125, 135), 'jade': (60, 180, 150), 'ocean': (30, 120, 220), 'original': BLUE_B,
    'rose': (240, 110, 150), 'rose_gold': (230, 160, 140), 'violet': (150, 90, 240), 'white': (235, 235, 240),
}


def colour_of(name):
    for k in sorted(COLORS, key=len, reverse=True):
        if name.endswith('_' + k):
            return COLORS[k]
    return BLUE_B


def gradient_text(size, text, font_path, colors):
    f = ImageFont.truetype(font_path, size)
    w = int(ImageDraw.Draw(Image.new('L', (1, 1))).textlength(text, font=f)) + 4
    h = int(size * 1.25)
    mask = Image.new('L', (w, h), 0)
    ImageDraw.Draw(mask).text((0, 0), text, font=f, fill=255)
    if isinstance(colors, tuple) and len(colors) == 3:
        fill = Image.new('RGBA', (w, h), colors + (255,))
    else:
        a, b = colors
        fill = Image.new('RGBA', (w, h))
        px = fill.load()
        for x in range(w):
            t = x / max(1, w - 1)
            c = tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3)) + (255,)
            for y in range(h):
                px[x, y] = c
    out = Image.new('RGBA', (w, h), (0, 0, 0, 0))
    out.paste(fill, (0, 0), mask)
    return out.crop(out.getbbox() or (0, 0, w, h))


def wordmark(height, tv=True):
    """'Asaf' white, 'Nuvio' blue gradient, an optional light 'TV'."""
    asaf = gradient_text(height, 'Asaf', FONT, (255, 255, 255))
    nuvio = gradient_text(height, 'Nuvio', FONT, (BLUE_A, BLUE_B))
    parts = [asaf, nuvio]
    gaps = [int(height * 0.04)]
    if tv:
        parts.append(gradient_text(int(height * 0.62), 'TV', FONT_MED, (200, 210, 230)))
        gaps.append(int(height * 0.22))
    w = sum(p.width for p in parts) + sum(gaps)
    h = max(p.height for p in parts)
    out = Image.new('RGBA', (w, h), (0, 0, 0, 0))
    x = 0
    for i, p in enumerate(parts):
        out.alpha_composite(p, (x, h - p.height))
        x += p.width + (gaps[i] if i < len(gaps) else 0)
    return out


def fit(im, w, h):
    im = im.copy()
    im.thumbnail((w, h), Image.LANCZOS)
    return im


def logo_with_name(W, H, pad=0.08):
    """The mark at the left of the name, as Arc's app_logo_wordmark."""
    mark = fit(MARK, int(H * 0.92), int(H * 0.92))
    name = wordmark(int(H * 0.5))
    name = fit(name, int(W - mark.width - W * pad), int(H * 0.6))
    out = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    gap = int(H * 0.12)
    total = mark.width + gap + name.width
    x0 = (W - total) // 2
    out.alpha_composite(mark, (x0, (H - mark.height) // 2))
    out.alpha_composite(name, (x0 + mark.width + gap, (H - name.height) // 2))
    return out


def glow_bg(W, H, colour, clear=False):
    if clear:
        return Image.new('RGBA', (W, H), (0, 0, 0, 0))
    bg = Image.new('RGBA', (W, H), (7, 9, 15, 255))
    g = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(g)
    r = int(H * 0.9)
    d.ellipse((W * 0.5 - r, H * 0.35 - r, W * 0.5 + r, H * 0.35 + r), fill=colour + (70,))
    g = g.filter(ImageFilter.GaussianBlur(H // 4))
    bg.alpha_composite(g)
    return bg


def banner(W, H, colour, clear=False):
    out = glow_bg(W, H, colour, clear)
    mark = fit(MARK, int(H * 0.46), int(H * 0.46))
    out.alpha_composite(mark, ((W - mark.width) // 2, int(H * 0.1)))
    name = fit(wordmark(int(H * 0.2)), int(W * 0.8), int(H * 0.2))
    out.alpha_composite(name, ((W - name.width) // 2, int(H * 0.66)))
    return out


def save(im, rel, like):
    path = os.path.join(OUT, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    ext = os.path.splitext(like)[1].lower()
    if ext == '.webp':
        im.save(path, 'WEBP', quality=92, method=6)
    else:
        im.save(path, 'PNG', optimize=True)


n = 0
# Wordmarks and the intro's lettering.
for name in ('app_logo_wordmark', 'app_logo_wordmark_glass', 'app_logo_wordmark_glass_small'):
    for f in glob.glob(os.path.join(MAIN, 'drawable*', name + '.*')):
        w, h = Image.open(f).size
        save(logo_with_name(w, h), os.path.relpath(f, MAIN), f); n += 1
for f in glob.glob(os.path.join(MAIN, 'drawable*', 'arc_intro_lettering.*')):
    w, h = Image.open(f).size
    save(fit(wordmark(h, tv=False), w, h).crop((0, 0, w, h)) if False else (lambda im: (lambda c: (c.alpha_composite(im, ((w - im.width) // 2, (h - im.height) // 2)), c)[1])(Image.new('RGBA', (w, h), (0, 0, 0, 0))))(fit(wordmark(h, tv=False), w, h)), os.path.relpath(f, MAIN), f); n += 1
# Launcher icon foregrounds (adaptive icons: the safe zone is the middle 66%).
for f in glob.glob(os.path.join(MAIN, 'drawable*', 'arc_launcher_foreground*')):
    w, h = Image.open(f).size
    im = Image.new('RGBA', (w, h), (0, 0, 0, 0))
    m = fit(MARK, int(w * 0.52), int(h * 0.52))
    im.alpha_composite(m, ((w - m.width) // 2 + int(w * 0.02), (h - m.height) // 2))
    save(im, os.path.relpath(f, MAIN), f); n += 1
# Legacy square launcher icons.
for f in glob.glob(os.path.join(MAIN, 'mipmap-*', 'ic_launcher*.png')) + glob.glob(os.path.join(MAIN, 'mipmap-*', 'ic_launcher*.webp')):
    w, h = Image.open(f).size
    name = os.path.splitext(os.path.basename(f))[0]
    bg = glow_bg(w, h, colour_of(name.replace('_round', '')))
    mask = Image.new('L', (w, h), 0)
    if 'round' in name:
        ImageDraw.Draw(mask).ellipse((0, 0, w - 1, h - 1), fill=255)
    else:
        ImageDraw.Draw(mask).rounded_rectangle((0, 0, w - 1, h - 1), radius=int(w * 0.22), fill=255)
    m = fit(MARK, int(w * 0.62), int(h * 0.62))
    bg.alpha_composite(m, ((w - m.width) // 2 + int(w * 0.02), (h - m.height) // 2))
    out = Image.new('RGBA', (w, h), (0, 0, 0, 0))
    out.paste(bg, (0, 0), mask)
    save(out, os.path.relpath(f, MAIN), f); n += 1
# TV banners (the launcher row), every colour and card style.
for f in glob.glob(os.path.join(MAIN, 'mipmap-*', 'banner*')):
    w, h = Image.open(f).size
    name = os.path.splitext(os.path.basename(f))[0]
    save(banner(w, h, colour_of(name), clear='_clear' in name), os.path.relpath(f, MAIN), f); n += 1
print('images written:', n)
