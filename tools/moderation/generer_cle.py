#!/usr/bin/env python3
"""
Tessera — génération HORS LIGNE de la paire de clés de modération (X25519).

À lancer par Boris sur un ordinateur DÉCONNECTÉ du réseau (idéalement un système démarré sur clé USB),
jamais dans le dépôt, jamais sur un serveur :

    python3 -m pip install cryptography          # avant de couper le réseau
    python3 generer_cle.py /chemin/vers/cle_moderation.json

- La clé PRIVÉE est écrite chiffrée (PBKDF2-SHA256 1 000 000 itérations + AES-256-GCM, phrase de passe
  demandée au clavier) dans le fichier indiqué, au même format que la page generer-cle.html. Garde-la sur 2 supports hors ligne (ex. 2 clés USB chiffrées rangées à part).
- La clé PUBLIQUE (32 octets, base64) s'affiche : la copier dans
  app/src/main/java/com/spiritua/tessera/moderation/ModerationKey.kt (PUBLIC_KEY_B64).
Sans Python (Windows) : ouvrir tools/moderation/generer-cle.html dans le navigateur. Voir docs/MODERATION.md.
"""
import base64
import getpass
import hashlib
import os
import sys

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric.x25519 import X25519PrivateKey

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import tessera_cle  # noqa: E402


def main() -> int:
    if len(sys.argv) != 2:
        print(__doc__)
        return 2
    out = sys.argv[1]
    if os.path.exists(out):
        print(f"Refus : {out} existe déjà (on n'écrase jamais une clé).")
        return 1
    phrase = getpass.getpass("Phrase de passe de la clé privée (16 caractères ou plus) : ")
    if len(phrase) < 16 or phrase != getpass.getpass("Confirmation : "):
        print("Phrase trop courte ou différente : abandon.")
        return 1
    priv = X25519PrivateKey.generate()
    contenu = tessera_cle.ecrire(priv, phrase)
    fd = os.open(out, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(fd, "wb") as f:
        f.write(contenu)
    pub = priv.public_key().public_bytes(serialization.Encoding.Raw, serialization.PublicFormat.Raw)
    print("Clé publique (à copier dans ModerationKey.PUBLIC_KEY_B64) :")
    print(base64.b64encode(pub).decode("ascii"))
    print("Empreinte k (8 octets, champ « k » des signalements) :", hashlib.sha256(pub).digest()[:8].hex())
    return 0


if __name__ == "__main__":
    sys.exit(main())
