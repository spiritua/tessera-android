#!/usr/bin/env python3
"""
Planches de référence de la DÉMO HTML (Playwright), à comparer aux captures Roborazzi de l'appli
(EmojiCaptureTest : mêmes emojis, même ordre, même cadrage) :
  - emoji_grille_demo.png       : sans animation ;
  - emoji_grille_demo_t700.png  : toutes les animations figées à 700 ms.
Sélection : les 135 emojis sans variante (« ~ ») : 12 spéciaux, 74 visages, 11 gestes, 38 objets.
  python3 tools/emoji/reference.py [dossier_sortie] [demo/index.html]
"""
import os
import sys

from playwright.sync_api import sync_playwright

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
OUT = sys.argv[1] if len(sys.argv) > 1 else os.path.join(HERE, 'reference')
DEMO = sys.argv[2] if len(sys.argv) > 2 else '/home/claude/pe/demo/index.html'
sys.argv = sys.argv[:1]
from convert import legacy_combos  # noqa: E402
os.makedirs(OUT, exist_ok=True)

with sync_playwright() as pw:
    b = pw.chromium.launch()
    pg = b.new_page(viewport={'width': 800, 'height': 1200}, device_scale_factor=1)
    pg.goto('file://' + DEMO)
    pg.wait_for_timeout(1500)
    d = pg.evaluate(open(os.path.join(HERE, 'extract.js')).read(), legacy_combos()[:1])
    sel = [d['svgs'][i] for i, it in enumerate(d['items'])
           if (it['kind'] in ('s', 'o')) or (it['kind'] == 'f' and it['orig']) or (it['kind'] == 'g' and it['tone'] == 0)]
    assert len(sel) == 135, len(sel)
    for name, t in (('emoji_grille_demo.png', None), ('emoji_grille_demo_t700.png', 700)):
        pg.goto('file://' + DEMO)
        pg.wait_for_timeout(1500)
        pg.evaluate("""([svgs, frozen]) => {
            const g = document.createElement('div');
            g.id = 'refgrid';
            g.style.cssText = 'position:fixed;left:0;top:0;z-index:99999;width:640px;background:#0A0C0B;display:grid;grid-template-columns:repeat(10,64px);line-height:0';
            g.innerHTML = svgs.map(s => '<div style="width:64px;height:64px;padding:6px;box-sizing:border-box">' + s.replace('<svg ', '<svg width="52" height="52" ') + '</div>').join('');
            document.body.appendChild(g);
            if (!frozen) { const st = document.createElement('style'); st.textContent = '#refgrid *{animation:none!important}'; document.head.appendChild(st); }
        }""", [sel, t is not None])
        if t is not None:
            pg.evaluate("t => document.getAnimations().forEach(a => { if (a.effect && a.effect.target && a.effect.target.closest && a.effect.target.closest('#refgrid')) { a.pause(); a.currentTime = t } })", t)
        pg.locator('#refgrid').screenshot(path=os.path.join(OUT, name))
    b.close()
print('ok', OUT)
