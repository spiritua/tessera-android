"""Rendu fidèle de l'animation d'ouverture v2 (même moteur luciole.js, même minutage) : images clés PNG + MP4.
Usage : python3 video.py DOSSIER [--keys] [--t 100,500,...]"""
import asyncio, base64, pathlib, subprocess, sys
from playwright.async_api import async_playwright
HERE = pathlib.Path(__file__).parent
args = [a for a in sys.argv[1:] if not a.startswith("--")]
DEST = pathlib.Path(args[0] if args else "apercus"); DEST.mkdir(parents=True, exist_ok=True)
W, H, FPS, HOLD = 1080, 1920, 60, 700
JS = r'''(a) => {
  const [times, fmt, W, H, splash] = a; window.__g = window.__g || L.build(window.G); const g = window.__g;
  const dp = W / 411, out = [];
  const c = document.createElement('canvas'); c.width = W; c.height = H; const x = c.getContext('2d');
  for (const t of times) { L.scene(x, g, W, H, dp, t, splash); out.push(c.toDataURL(fmt, 0.94)); }
  return out; }'''
KEYS = [(140, "1-fantome"), (420, "2-entree"), (760, "3-debut-du-trace"), (1080, "4-la-bulle"), (1420, "5-le-combine"),
        (1700, "6-pose"), (1980, "7-signal"), (2200, "8-mot"), (2540, "9-final")]
async def main():
    async with async_playwright() as p:
        b = await p.chromium.launch(executable_path="/usr/bin/google-chrome", args=["--no-sandbox"])
        pg = await b.new_page(); await pg.goto((HERE / "page.html").as_uri())
        await pg.evaluate("document.fonts.load('400 64px \"Luciole Garamond\"')"); await pg.wait_for_timeout(300)
        keys = KEYS
        for a in sys.argv:
            if a.startswith("--t="): keys = [(int(v), "t") for v in a[4:].split(",")]
        kdir = DEST / "animation-images-cles"; kdir.mkdir(exist_ok=True)
        urls = await pg.evaluate(JS, [[t for t, _ in keys], "image/png", W, H, True])
        for (t, name), u in zip(keys, urls): (kdir / f"{name}-{t}ms.png").write_bytes(base64.b64decode(u.split(",")[1]))
        if "--keys" in sys.argv: await b.close(); return
        total = int(await pg.evaluate("L.T.end")) + HOLD; n = total * FPS // 1000 + 1
        times = [i * 1000 / FPS for i in range(n)]
        ff = subprocess.Popen(["ffmpeg", "-y", "-loglevel", "error", "-f", "image2pipe", "-framerate", str(FPS), "-c:v", "mjpeg", "-i", "-",
                               "-vf", "zscale=min=170m:rin=full:m=709:r=limited,format=yuv420p", "-c:v", "libx264", "-crf", "17", "-preset", "medium",
                               "-movflags", "+faststart", str(DEST / "animation-ouverture.mp4")], stdin=subprocess.PIPE)
        for i in range(0, n, 20):
            for u in await pg.evaluate(JS, [times[i:i + 20], "image/jpeg", W, H, True]): ff.stdin.write(base64.b64decode(u.split(",")[1]))
        ff.stdin.close(); ff.wait(); await b.close()
asyncio.run(main())
