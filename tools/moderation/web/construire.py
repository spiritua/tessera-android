#!/usr/bin/env python3
"""
Recopie web/crypto.js dans generer-cle.html et lire-signalement.html (pages autonomes, hors ligne).

    python3 -I tools/moderation/web/construire.py            # met à jour les deux pages
    python3 -I tools/moderation/web/construire.py --verifier # échoue si une page n'est pas à jour (CI)
"""
import os
import re
import sys

ICI = os.path.dirname(os.path.abspath(__file__))
PAGES = [os.path.join(ICI, "..", p) for p in ("generer-cle.html", "lire-signalement.html")]
DEBUT = "// <<< crypto.js (copie générée par construire.py : ne pas modifier ici)\n"
FIN = "// >>> crypto.js\n"


def main() -> int:
    with open(os.path.join(ICI, "crypto.js"), encoding="utf-8") as f:
        crypto = f.read()
    if "</script" in crypto.lower():
        raise SystemExit("crypto.js ne doit pas contenir « </script »")
    verifier = "--verifier" in sys.argv
    motif = re.compile(re.escape(DEBUT) + r".*?" + re.escape(FIN), re.S)
    ko = 0
    for p in PAGES:
        with open(p, encoding="utf-8") as f:
            html = f.read()
        if not motif.search(html):
            raise SystemExit(f"repères introuvables dans {p}")
        neuf = motif.sub(lambda _: DEBUT + crypto + FIN, html, count=1)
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
