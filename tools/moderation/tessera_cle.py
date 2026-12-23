"""
Fichier de clé PRIVÉE de modération Tessera (format « tessera-cle-moderation » v1), identique à
tools/moderation/web/crypto.js (pages generer-cle.html et lire-signalement.html) :

  JSON { format, v: 1, pub (base64), k (hex), kdf: "PBKDF2-HMAC-SHA256", iterations, salt, nonce, ct, … }
  clé = PBKDF2-HMAC-SHA256(phrase de passe normalisée NFC, sel 16 o, itérations ≥ 100 000, 32 o)
  ct  = AES-256-GCM(clé, nonce 12 o, clé privée X25519 brute 32 o, aad = "tessera/cle-moderation/v1\\n" ‖ pub base64)

L'ancien format PEM (PKCS#8 chiffré par « cryptography », seulement 2 048 itérations PBKDF2) reste lisible.
"""
import base64
import datetime as dt
import hashlib
import json
import os
import unicodedata

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric.x25519 import X25519PrivateKey
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

FORMAT = "tessera-cle-moderation"
AAD = "tessera/cle-moderation/v1\n"
ITERATIONS = 1_000_000


def _phrase(p: str) -> bytes:
    return unicodedata.normalize("NFC", p).encode("utf-8")


def _raw_pub(priv: X25519PrivateKey) -> bytes:
    return priv.public_key().public_bytes(serialization.Encoding.Raw, serialization.PublicFormat.Raw)


def ecrire(priv: X25519PrivateKey, phrase: str, iterations: int = ITERATIONS) -> bytes:
    raw = priv.private_bytes(serialization.Encoding.Raw, serialization.PrivateFormat.Raw, serialization.NoEncryption())
    pub = _raw_pub(priv)
    salt, nonce = os.urandom(16), os.urandom(12)
    key = hashlib.pbkdf2_hmac("sha256", _phrase(phrase), salt, iterations, 32)
    ct = AESGCM(key).encrypt(nonce, raw, (AAD + base64.b64encode(pub).decode()).encode())
    doc = {
        "format": FORMAT, "v": 1,
        "avertissement": "CLÉ PRIVÉE de modération Tessera (chiffrée par phrase de passe). Ne jamais la partager, l'envoyer ni la mettre dans un cloud.",
        "pub": base64.b64encode(pub).decode(), "k": hashlib.sha256(pub).digest()[:8].hex(),
        "kdf": "PBKDF2-HMAC-SHA256", "iterations": iterations, "salt": base64.b64encode(salt).decode(),
        "chiffrement": "AES-256-GCM", "nonce": base64.b64encode(nonce).decode(), "ct": base64.b64encode(ct).decode(),
        "creee": dt.datetime.now(dt.timezone.utc).isoformat(),
    }
    return (json.dumps(doc, ensure_ascii=False, indent=2) + "\n").encode("utf-8")


def charger(contenu: bytes, phrase: str) -> X25519PrivateKey:
    """Fichier JSON v1 (pages HTML, generer_cle.py récent) ou PEM (ancien generer_cle.py)."""
    texte = contenu.decode("utf-8").strip()
    if texte.startswith("{"):
        j = json.loads(texte)
        if j.get("format") != FORMAT or j.get("v") != 1:
            raise ValueError("ce fichier n'est pas une clé de modération Tessera")
        if j.get("kdf") != "PBKDF2-HMAC-SHA256" or int(j.get("iterations", 0)) < 100_000:
            raise ValueError("paramètres de clé non pris en charge")
        key = hashlib.pbkdf2_hmac("sha256", _phrase(phrase), base64.b64decode(j["salt"]), int(j["iterations"]), 32)
        try:
            raw = AESGCM(key).decrypt(base64.b64decode(j["nonce"]), base64.b64decode(j["ct"]), (AAD + j["pub"]).encode())
        except Exception:
            raise ValueError("phrase de passe incorrecte (ou fichier modifié)")
        priv = X25519PrivateKey.from_private_bytes(raw)
        if _raw_pub(priv) != base64.b64decode(j["pub"]):
            raise ValueError("fichier de clé incohérent")
        return priv
    return serialization.load_pem_private_key(contenu, _phrase(phrase))
