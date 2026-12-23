"""
Vérification des engagements d'expéditeur (AUD-10, identique à moderation/Franking.kt).

  empreinte = SHA-256(type ‖ 0x00 ‖ texte UTF-8 | SHA-256(pièce jointe))     type = text|image|voice|file
  c         = HMAC-SHA256(fk, empreinte)
  énoncé    = "tessera/franking/v1\\n" ‖ expéditeur ‖ "\\n" ‖ destinataire ‖ "\\n" ‖ id ‖ "\\n" ‖ date ‖ "\\n" ‖ c
  signature = XEdDSA (libsignal) par la clé d'identité de l'expéditeur (0x05 ‖ u, Curve25519)

XEdDSA se vérifie comme Ed25519 après conversion de la clé Montgomery u en Edwards y = (u−1)/(u+1),
le bit de signe de y étant porté par le bit de poids fort de la signature (octet 63).
"""
import base64
import hashlib
import hmac
import json

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PublicKey

P = 2**255 - 19
DOMAIN = b"tessera/franking/v1\n"


def digest(kind: str, text=None, media: bytes = None) -> bytes:
    h = hashlib.sha256(kind.encode() + b"\x00")
    if text is not None:
        h.update(text.encode("utf-8"))
    if media is not None:
        h.update(hashlib.sha256(media).digest())
    return h.digest()


def statement(sender: str, recipient: str, cid: str, at: int, fk: bytes, dig: bytes) -> bytes:
    c = hmac.new(fk, dig, hashlib.sha256).digest()
    return DOMAIN + f"{sender}\n{recipient}\n{cid}\n{at}\n".encode() + c


def xeddsa_verify(identity_key: bytes, message: bytes, signature: bytes) -> bool:
    if len(identity_key) != 33 or identity_key[0] != 0x05 or len(signature) != 64:
        return False
    u = int.from_bytes(identity_key[1:], "little") % P
    if (u + 1) % P == 0:
        return False
    y = (u - 1) * pow(u + 1, P - 2, P) % P
    a = bytearray(y.to_bytes(32, "little"))
    a[31] = (a[31] & 0x7F) | (signature[63] & 0x80)
    sig = bytearray(signature)
    sig[63] &= 0x7F
    try:
        Ed25519PublicKey.from_public_bytes(bytes(a)).verify(bytes(sig), message)
        return True
    except (InvalidSignature, ValueError):
        return False


def verifier_message(doc: dict, m: dict, media: bytes = None) -> str:
    """« valide », « invalide » ou « absent » pour un message des preuves (avant retrait de « media »)."""
    raw = m.get("franking")
    if not raw:
        return "absent"
    try:
        tag = json.loads(raw)
        kind = m.get("kind", "").lower()
        if kind == "text":
            dig = digest("text", text=m.get("text") or "")
        elif kind in ("image", "voice", "file") and media is not None:
            dig = digest(kind, media=media)
        else:
            return "invalide (contenu absent)"
        ik = base64.b64decode(doc.get("targetIdentity", ""))
        st = statement(doc["target"], doc["reporter"], tag["cid"], int(tag["at"]), base64.b64decode(tag["fk"]), dig)
        return "valide" if xeddsa_verify(ik, st, base64.b64decode(tag["sig"])) else "invalide"
    except Exception:
        return "invalide"
