import asyncio, sys, json, base64, pathlib
from playwright.async_api import async_playwright
HERE = pathlib.Path(__file__).parent
async def run(js, out=None):
    async with async_playwright() as p:
        b = await p.chromium.launch(executable_path="/usr/bin/google-chrome", args=["--no-sandbox"])
        pg = await b.new_page()
        await pg.goto((HERE / "page.html").as_uri())
        await pg.evaluate("document.fonts.load('400 64px \"Luciole Garamond\"')")
        res = await pg.evaluate(js)
        await b.close()
        return res
def save_dataurls(res, outdir):
    for name, url in res.items():
        pathlib.Path(outdir, name).write_bytes(base64.b64decode(url.split(',')[1]))
if __name__ == "__main__":
    js = open(sys.argv[1]).read()
    res = asyncio.run(run(js))
    save_dataurls(res, sys.argv[2])
