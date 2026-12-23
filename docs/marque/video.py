"""Rendu fidèle de l'animation d'ouverture (même moteur, même minutage) : images clés PNG + MP4."""
import asyncio, base64, pathlib, subprocess, sys
from playwright.async_api import async_playwright
HERE = pathlib.Path(__file__).parent; DEST = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 and not sys.argv[1].startswith("--") else "apercus"); DEST.mkdir(exist_ok=True)
W, H, FPS, HOLD = 1080, 1920, 60, 750
JS = r'''(args) => {
  const [times, fmt, W, H, splash] = args; window.__g = window.__g || L.build(window.G); const g = window.__g;
  const dp = W / 411, cs = 288 * dp, out = [];
  const c = document.createElement('canvas'); c.width = W; c.height = H; const x = c.getContext('2d');
  for (const t of times) {
    x.setTransform(1, 0, 0, 1, 0, 0); L.backdrop(x, W, H);
    x.save(); x.translate(W / 2 - cs / 2, H / 2 - cs / 2); x.scale(cs / 108, cs / 108);
    const st = L.frame(x, g, t, splash); x.restore();
    if (st.word > 0) { x.globalAlpha = st.word; x.fillStyle = '#F3F5F4'; x.font = `${44 * dp}px "Instrument Serif"`; x.textAlign = 'center'; x.textBaseline = 'top';
      x.fillText('Luciole', W / 2, H / 2 + 86 * dp + (1 - st.word) * 10 * dp); x.globalAlpha = 1; }
    out.push(c.toDataURL(fmt, 0.93));
  }
  return out; }'''
async def main():
    async with async_playwright() as p:
        b = await p.chromium.launch(executable_path="/usr/bin/google-chrome", args=["--no-sandbox"])
        pg = await b.new_page(); await pg.goto((HERE / "page.html").as_uri())
        await pg.evaluate("document.fonts.load('64px \"Instrument Serif\"')"); await pg.wait_for_timeout(300)
        keys = [(150, "1-fantome-et-entree"), (520, "2-debut-du-trace"), (880, "3-la-bulle"), (1260, "4-le-combine"), (1525, "5-signal-lumineux"), (2150, "6-final")]
        kdir = DEST / "animation-images-cles"; kdir.mkdir(exist_ok=True)
        urls = await pg.evaluate(JS, [[t for t, _ in keys], "image/png", W, H, True])
        for (t, name), u in zip(keys, urls): (kdir / f"{name}-{t}ms.png").write_bytes(base64.b64decode(u.split(",")[1]))
        if "--keys" in sys.argv: await b.close(); return
        total = 2150 + HOLD; n = total * FPS // 1000 + 1
        times = [i * 1000 / FPS for i in range(n)]
        ff = subprocess.Popen(["ffmpeg", "-y", "-loglevel", "error", "-f", "image2pipe", "-framerate", str(FPS), "-c:v", "mjpeg", "-i", "-",
                               "-vf", "zscale=min=170m:rin=full:m=709:r=limited,format=yuv420p", "-c:v", "libx264", "-crf", "17", "-preset", "slow",
                               "-movflags", "+faststart", str(DEST / "animation-ouverture.mp4")], stdin=subprocess.PIPE)
        for i in range(0, n, 24):
            for u in await pg.evaluate(JS, [times[i:i + 24], "image/jpeg", W, H, True]): ff.stdin.write(base64.b64decode(u.split(",")[1]))
        ff.stdin.close(); ff.wait(); await b.close()
asyncio.run(main())
