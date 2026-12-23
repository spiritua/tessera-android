"""Aperçus PNG du logo : sombre, clair, monochrome (1024 px) + planche de lisibilité 512/192/96/48/24 px."""
import subprocess, sys, pathlib
from PIL import Image, ImageDraw, ImageFont
OUT = pathlib.Path(__file__).parent / "out"; DEST = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "apercus"); DEST.mkdir(exist_ok=True)
def r(svg, px, bg=None):
    tmp = DEST / "_t.png"; cmd = ["rsvg-convert", "-w", str(px), "-h", str(px), str(OUT / svg), "-o", str(tmp)]
    if bg: cmd[1:1] = ["-b", bg]
    subprocess.run(cmd, check=True); im = Image.open(tmp).convert("RGBA"); tmp.unlink(); return im
r("logo-sombre.svg", 1024).save(DEST / "logo-sombre.png")
r("logo-clair.svg", 1024).save(DEST / "logo-clair.png")
r("logo-monochrome.svg", 1024).save(DEST / "logo-monochrome.png")
sizes = [512, 192, 96, 48, 24]
f = ImageFont.truetype("/usr/share/fonts/opentype/inter/Inter-Medium.otf", 20)
W = sum(sizes) + 40 * (len(sizes) + 1); H = 512 + 2 * 40 + 40
sheet = Image.new("RGB", (W, H * 2), "#0A0C0B"); d = ImageDraw.Draw(sheet)
d.rectangle((0, H, W, 2 * H), fill="#F4F6F5")
for row, (svg, ink) in enumerate((("logo-sombre.svg", "#A4ABA7"), ("logo-clair.svg", "#3C4541"))):
    x = 40
    for s in sizes:
        im = r(svg, s); y = row * H + 40 + (512 - s) // 2
        sheet.paste(im, (x, y), im); d.text((x, row * H + 512 + 50), f"{s} px", font=f, fill=ink); x += s + 40
sheet.save(DEST / "logo-tailles.png"); print("ok")
