"""Logo officiel (PNG 1024, rendu par le moteur luciole.js = image finale de l'animation) : sombre, clair,
monochrome, version avec le nom (Cormorant Garamond), planche de lisibilité 512/192/96/48/24 px.
Usage : python3 logos.py DOSSIER"""
import asyncio, base64, pathlib, sys
from playwright.async_api import async_playwright
from PIL import Image, ImageDraw, ImageFont
HERE = pathlib.Path(__file__).parent
DEST = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "apercus"); DEST.mkdir(parents=True, exist_ok=True)
JS = r'''() => {
  const g = L.build(window.G), out = {};
  // cadrage : le logo occupe le carré central (viewport 108 recadré sur la trace)
  const crop = (theme, px, word) => {
    const H = word ? px * 1.32 : px, c = document.createElement('canvas'); c.width = px; c.height = H; const x = c.getContext('2d');
    if (theme === 'dark') { const gr = x.createLinearGradient(0, 0, 0, H); gr.addColorStop(0, L.C.NIGHT0); gr.addColorStop(1, L.C.NIGHT1); x.fillStyle = gr; x.fillRect(0, 0, px, H); }
    if (theme === 'light') { x.fillStyle = `rgb(${L.C.PAPER})`; x.fillRect(0, 0, px, H); }
    const s = px / 66; x.save(); x.scale(s, s); x.translate(-21, -21);
    L.logo(x, g, { light: theme === 'light', mono: theme === 'mono' ? [243, 240, 232] : null }); x.restore();
    if (word) {
      const fs = px * 0.13; x.font = `400 ${fs}px "Luzelle Garamond"`; x.textAlign = 'center'; x.textBaseline = 'alphabetic'; x.letterSpacing = `${0.07 * fs}px`;
      if (theme === 'dark') { x.shadowColor = 'rgba(224,242,150,0.32)'; x.shadowBlur = fs * 0.22; x.fillStyle = 'rgb(246,238,200)'; }
      else x.fillStyle = theme === 'light' ? `rgb(${L.C.INK_LIGHT})` : 'rgb(243,240,232)';
      x.fillText('Luzelle', px / 2 + 0.035 * fs, px * 1.17);
    }
    return c.toDataURL();
  };
  for (const th of ['dark', 'light', 'mono']) { out[`logo-${th}.png`] = crop(th, 1024, false); out[`logo-nom-${th}.png`] = crop(th, 1024, true); }
  for (const s of [512, 192, 96, 48, 24]) { out[`t-dark-${s}.png`] = crop('dark', s, false); out[`t-light-${s}.png`] = crop('light', s, false); }
  return out; }'''
NAMES = {"dark": "sombre", "light": "clair", "mono": "monochrome"}
async def main():
    async with async_playwright() as p:
        b = await p.chromium.launch(executable_path="/usr/bin/google-chrome", args=["--no-sandbox"])
        pg = await b.new_page(); await pg.goto((HERE / "page.html").as_uri())
        await pg.evaluate("document.fonts.load('400 64px \"Luzelle Garamond\"')"); await pg.wait_for_timeout(300)
        res = await pg.evaluate(JS); await b.close()
    tmp = {}
    for k, u in res.items():
        data = base64.b64decode(u.split(",")[1])
        if k.startswith("t-"): tmp[k] = data; continue
        for en, fr in NAMES.items(): k = k.replace(en, fr)
        (DEST / k).write_bytes(data)
    import io
    sizes = [512, 192, 96, 48, 24]; W = sum(sizes) + 40 * (len(sizes) + 1); H = 512 + 120
    sheet = Image.new("RGB", (W, H * 2), "#05070B"); d = ImageDraw.Draw(sheet); d.rectangle((0, H, W, 2 * H), fill="#F6F3EC")
    f = ImageFont.truetype(str(HERE / "fonts/CormorantGaramond-Regular.ttf"), 26)
    for row, th in enumerate(("dark", "light")):
        x = 40
        for s in sizes:
            im = Image.open(io.BytesIO(tmp[f"t-{th}-{s}.png"])).convert("RGBA"); y = row * H + 40 + (512 - s) // 2
            sheet.paste(im, (x, y), im); d.text((x, row * H + 512 + 56), f"{s} px", font=f, fill="#9AA39E" if th == "dark" else "#3C4541"); x += s + 40
    sheet.save(DEST / "logo-tailles.png"); print("ok")
asyncio.run(main())
