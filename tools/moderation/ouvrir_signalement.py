#!/usr/bin/env python3
"""
Tessera — ouverture HORS LIGNE des preuves d'un signalement.

    python3 ouvrir_signalement.py cle_moderation.json preuves.bin  [dossier_de_sortie]

preuves.bin = octets du champ « ev » du document reports/{rid} (exporté par purger_signalements.py
--exporter, ou copié depuis la console Firebase). Affiche le JSON (motif, commentaire, messages) et
écrit les pièces jointes dans le dossier de sortie. À faire sur la machine hors ligne où vit la clé.
Fichier de clé : format JSON (generer-cle.html, generer_cle.py) ou ancien PEM.
Sans Python (Windows) : ouvrir tools/moderation/lire-signalement.html dans le navigateur.
Chaque message reçoit « engagement » : valide / invalide / absent (voir docs/MODERATION.md § 6).
"""
import base64
import getpass
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from tessera_cle import charger  # noqa: E402
from tessera_franking import verifier_message
from tessera_preuves import ouvrir


def main() -> int:
    if len(sys.argv) not in (3, 4):
        print(__doc__)
        return 2
    with open(sys.argv[1], "rb") as f:
        priv = charger(f.read(), getpass.getpass("Phrase de passe : "))
    with open(sys.argv[2], "rb") as f:
        sealed = f.read()
    doc = json.loads(ouvrir(priv, sealed))
    out = sys.argv[3] if len(sys.argv) == 4 else None
    for i, m in enumerate(doc.get("messages", []), 1):
        media = m.pop("media", None)
        # Engagement d'expéditeur (AUD-10) : « valide » = la personne signalée a bien signé ce contenu.
        m["engagement"] = verifier_message(doc, m, base64.b64decode(media) if media else None)
        if media and out:
            os.makedirs(out, exist_ok=True)
            name = os.path.basename(m.get("name") or f"piece_{i}")
            path = os.path.join(out, f"{i:02d}_{name}")
            with open(path, "wb") as f:
                f.write(base64.b64decode(media))
            m["fichier"] = path
        elif media:
            m["media"] = f"({len(media)} caractères base64 : indiquer un dossier de sortie pour l'écrire)"
    print(json.dumps(doc, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
