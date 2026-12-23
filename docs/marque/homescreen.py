"""Aperçu : l'icône adaptative sur un faux écran d'accueil, à 3 tailles et 3 masques (+ icône thématique)."""
import subprocess, pathlib
from PIL import Image, ImageDraw, ImageFont, ImageFilter
import sys
OUT = pathlib.Path(__file__).parent / "out"; DEST = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "apercus"); DEST.mkdir(exist_ok=True)
SS = 3
def render(svg, px):
    png = OUT / f"_tmp_{px}.png"
    subprocess.run(["rsvg-convert", "-w", str(px), "-h", str(px), str(OUT / svg), "-o", str(png)], check=True)
    return Image.open(png).convert("RGBA")
def mask(shape, n):
    m = Image.new("L", (n, n), 0); d = ImageDraw.Draw(m)
    if shape == "cercle": d.ellipse((0, 0, n - 1, n - 1), fill=255)
    elif shape == "carré arrondi": d.rounded_rectangle((0, 0, n - 1, n - 1), radius=int(n * 0.22), fill=255)
    else:  # squircle (superellipse n=4)
        import math
        pts = []
        for i in range(720):
            t = 2 * math.pi * i / 720; c, s = math.cos(t), math.sin(t)
            pts.append((n / 2 + (n / 2 - 0.5) * (abs(c) ** 0.5) * (1 if c >= 0 else -1), n / 2 + (n / 2 - 0.5) * (abs(s) ** 0.5) * (1 if s >= 0 else -1)))
        d.polygon(pts, fill=255)
    return m
def icon(px, shape, mono=False):
    full = int(px * 108 / 72) * SS
    im = render("icone-monochrome-108.svg" if mono else "icone-108.svg", full)
    a = int(full * 18 / 108); crop = im.crop((a, a, full - a, full - a)).resize((px * SS, px * SS), Image.LANCZOS)
    if mono:  # Android 13 : fond teinté clair + glyphe teinté sombre (palette Material You)
        bg = Image.new("RGBA", crop.size, (204, 232, 220, 255)); ink = Image.new("RGBA", crop.size, (18, 64, 50, 255))
        bg.paste(ink, (0, 0), crop.split()[3]); crop = bg
    out = Image.new("RGBA", crop.size, (0, 0, 0, 0)); out.paste(crop, (0, 0), mask(shape, crop.size[0]))
    return out
def dummy(px, shape, col, glyph):
    n = px * SS; im = Image.new("RGBA", (n, n), col + (255,)); d = ImageDraw.Draw(im)
    g = n * 0.30
    if glyph == 0: d.ellipse((n/2-g, n/2-g, n/2+g, n/2+g), outline=(255,255,255,220), width=int(n*0.06))
    elif glyph == 1: d.rounded_rectangle((n/2-g, n/2-g*0.8, n/2+g, n/2+g*0.8), radius=int(g*0.3), outline=(255,255,255,220), width=int(n*0.06))
    else: d.polygon([(n/2, n/2-g), (n/2+g, n/2+g*0.8), (n/2-g, n/2+g*0.8)], outline=(255,255,255,220), width=int(n*0.06))
    out = Image.new("RGBA", (n, n), (0, 0, 0, 0)); out.paste(im, (0, 0), mask(shape, n)); return out

W, H = 1080, 1080
img = Image.new("RGB", (W * SS, H * SS)); d = ImageDraw.Draw(img)
for y in range(H * SS):  # fond d'écran : nuit bleu-vert
    t = y / (H * SS); d.line([(0, y), (W * SS, y)], fill=(int(14 + 20 * t), int(26 + 18 * t), int(38 + 10 * t)))
glow = Image.new("RGB", img.size, (0, 0, 0)); gd = ImageDraw.Draw(glow)
gd.ellipse((W*SS*0.55, -H*SS*0.1, W*SS*1.3, H*SS*0.35), fill=(40, 90, 80)); glow = glow.filter(ImageFilter.GaussianBlur(160 * SS))
img = Image.blend(img, Image.composite(glow, img, Image.new("L", img.size, 255)), 0.35); d = ImageDraw.Draw(img)
fT = ImageFont.truetype(str(pathlib.Path(__file__).parent / "fonts/CormorantGaramond-Regular.ttf"), 68 * SS)
fL = lambda s: ImageFont.truetype("/usr/share/fonts/opentype/inter/Inter-Medium.otf", s * SS)
fS = ImageFont.truetype("/usr/share/fonts/opentype/inter/Inter-SemiBold.otf", 26 * SS)
d.text((60 * SS, 70 * SS), "Luciole — icône", font=fT, fill=(243, 245, 244))
d.text((62 * SS, 150 * SS), "Icône adaptative Android : 3 tailles, 3 masques, et l'icône thématique (Android 13+)", font=fL(24), fill=(164, 171, 167))
rows = [("Grande · 168 px · cercle", 168, "cercle"), ("Moyenne · 120 px · squircle", 120, "squircle"), ("Petite · 72 px · carré arrondi", 72, "carré arrondi")]
y = 240
cols = [(66, 99, 160), (160, 82, 70), (84, 66, 130), (70, 120, 90)]
for label, px, shape in rows:
    d.text((60 * SS, y * SS), label, font=fS, fill=(216, 190, 122))
    y += 50
    items = [("Luciole", icon(px, shape)), ("Photos", dummy(px, shape, cols[0], 0)), ("Agenda", dummy(px, shape, cols[1], 1)), ("Luciole", icon(px, shape, mono=True)), ("Cartes", dummy(px, shape, cols[3], 2))]
    gap = (W - 120 - 5 * px) / 4
    for i, (name, im) in enumerate(items):
        x = int(60 + i * (px + gap))
        sh = Image.new("RGBA", im.size, (0, 0, 0, 0)); sh.paste((0, 0, 0, 110), (0, 0), im.split()[3]); sh = sh.filter(ImageFilter.GaussianBlur(6 * SS))
        img.paste(sh, (x * SS, (y + 6) * SS), sh); img.paste(im, (x * SS, y * SS), im)
        f = fL(max(18, int(px * 0.2))); tw = d.textlength(name, font=f)
        d.text(((x + px / 2) * SS - tw / 2, (y + px + 12) * SS), name, font=f, fill=(240, 244, 242))
    y += px + 90
d.text((60 * SS, (H - 70) * SS), "4ᵉ icône de chaque rangée : icône thématique (calque monochrome teinté par le système).", font=fL(22), fill=(136, 145, 140))
img = img.resize((W, H), Image.LANCZOS); img.save(DEST / "icone-ecran-accueil.png")
for f in OUT.glob("_tmp_*.png"): f.unlink()
print("ok")
