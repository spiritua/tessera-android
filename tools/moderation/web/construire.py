#!/usr/bin/env python3
"""
Recopie web/crypto.js et web/qr.js dans generer-cle.html et lire-signalement.html (pages autonomes, hors ligne).

    python3 -I tools/moderation/web/construire.py            # met à jour les deux pages
    python3 -I tools/moderation/web/construire.py --verifier # échoue si une page n'est pas à jour (CI)
"""
import os
import re
import sys

ICI = os.path.dirname(os.path.abspath(__file__))
PAGES = [os.path.join(ICI, "..", p) for p in ("generer-cle.html", "lire-signalement.html")]
SOURCES = ("crypto.js", "qr.js")


def reperes(src: str):
    return f"// <<< {src} (copie générée par construire.py : ne pas modifier ici)\n", f"// >>> {src}\n"


def main() -> int:
    codes = {}
    for src in SOURCES:
        with open(os.path.join(ICI, src), encoding="utf-8") as f:
            codes[src] = f.read()
        if "</script" in codes[src].lower():
            raise SystemExit(f"{src} ne doit pas contenir « </script »")
    verifier = "--verifier" in sys.argv
    ko = 0
    for p in PAGES:
        with open(p, encoding="utf-8") as f:
            html = f.read()
        neuf = html
        for src, code in codes.items():
            debut, fin = reperes(src)
            motif = re.compile(re.escape(debut) + r".*?" + re.escape(fin), re.S)
            if not motif.search(neuf):
                raise SystemExit(f"repères de {src} introuvables dans {p}")
            neuf = motif.sub(lambda _: debut + code + fin, neuf, count=1)
        if neuf != html:
            if verifier:
                print(f"PAS À JOUR : {os.path.basename(p)} (lancer construire.py)")
                ko += 1
            else:
                with open(p, "w", encoding="utf-8", newline="\n") as f:
                    f.write(neuf)
                print(f"mis à jour : {os.path.basename(p)}")
    return 1 if ko else 0


if __name__ == "__main__":
    sys.exit(main())
