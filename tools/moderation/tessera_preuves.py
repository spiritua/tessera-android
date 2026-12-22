"""
Format des preuves de signalement Tessera (identique à moderation/EvidenceSealer.kt) :

  sortie = "TSV1" ‖ k (8) ‖ eph (32) ‖ nonce (12) ‖ AES-256-GCM(clé, nonce, clair, aad)
  k      = SHA-256(clé publique de modération)[:8]
  clé    = HKDF-SHA256(X25519(eph, modération), sel = eph ‖ modération, info = "tessera/moderation/v1", 32)
  aad    = "TSV1" ‖ k ‖ eph ;  clair = JSON ‖ 0x80 ‖ 0x00…
"""
import hashlib
import os

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric.x25519 import X25519PrivateKey, X25519PublicKey
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.hkdf import HKDF

MAGIC = b"TSV1"
INFO = b"tessera/moderation/v1"
SIZES = (16384, 65536, 262144, 786432)
OVERHEAD = 4 + 8 + 32 + 12 + 16


def raw_public(pub: X25519PublicKey) -> bytes:
    return pub.public_bytes(serialization.Encoding.Raw, serialization.PublicFormat.Raw)


def key_id(mod_pub: bytes) -> bytes:
    return hashlib.sha256(mod_pub).digest()[:8]


def _key(shared: bytes, eph: bytes, mod_pub: bytes) -> bytes:
    return HKDF(hashes.SHA256(), 32, eph + mod_pub, INFO).derive(shared)


def ouvrir(priv: X25519PrivateKey, sealed: bytes) -> bytes:
    mod_pub = raw_public(priv.public_key())
    if sealed[:4] != MAGIC:
        raise ValueError("format inconnu")
    if sealed[4:12] != key_id(mod_pub):
        raise ValueError("preuves scellées pour une AUTRE clé de modération (k différent)")
    eph, nonce = sealed[12:44], sealed[44:56]
    shared = priv.exchange(X25519PublicKey.from_public_bytes(eph))
    padded = AESGCM(_key(shared, eph, mod_pub)).decrypt(nonce, sealed[56:], sealed[:44])
    i = len(padded) - 1
    while i >= 0 and padded[i] == 0:
        i -= 1
    if i < 0 or padded[i] != 0x80:
        raise ValueError("remplissage invalide")
    return padded[:i]


def sceller(mod_pub: bytes, plain: bytes) -> bytes:
    """Sert aux tests (le téléphone fait la même chose en Kotlin)."""
    target = next((s for s in SIZES if s - OVERHEAD >= len(plain) + 1), None)
    if target is None:
        raise ValueError("trop volumineux")
    padded = plain + b"\x80" + bytes(target - OVERHEAD - len(plain) - 1)
    e = X25519PrivateKey.generate()
    eph = raw_public(e.public_key())
    shared = e.exchange(X25519PublicKey.from_public_bytes(mod_pub))
    header = MAGIC + key_id(mod_pub) + eph
    nonce = os.urandom(12)
    out = header + nonce + AESGCM(_key(shared, eph, mod_pub)).encrypt(nonce, padded, header)
    assert len(out) == target
    return out
