"""Auto-test de la vérification XEdDSA des engagements (python3 -I test_franking.py depuis ce dossier)."""
import base64
import json
import os
import sys
sys.path.insert(0, os.path.dirname(__file__))
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey
from tessera_franking import P, digest, statement, verifier_message, xeddsa_verify

# Clé Ed25519 → clé « libsignal » Montgomery (0x05 ‖ u) et bit de signe porté par la signature.
priv = Ed25519PrivateKey.generate()
a = priv.public_key().public_bytes(serialization.Encoding.Raw, serialization.PublicFormat.Raw)
sign_bit = a[31] & 0x80
y = int.from_bytes(bytes(a[:31]) + bytes([a[31] & 0x7F]), "little")
u = (1 + y) * pow(1 - y, P - 2, P) % P
ik = b"\x05" + u.to_bytes(32, "little")

def xsign(msg: bytes) -> bytes:
    s = bytearray(priv.sign(msg)); s[63] |= sign_bit; return bytes(s)

fk = os.urandom(32)
st = statement("bob", "alice", "c1", 42, fk, digest("text", text="bonjour"))
sig = xsign(st)
assert xeddsa_verify(ik, st, sig)
assert not xeddsa_verify(ik, st + b"x", sig)
assert not xeddsa_verify(b"\x05" + os.urandom(32), st, sig)
doc = {"target": "bob", "reporter": "alice", "targetIdentity": base64.b64encode(ik).decode()}
tag = json.dumps({"cid": "c1", "at": 42, "fk": base64.b64encode(fk).decode(), "sig": base64.b64encode(sig).decode()})
assert verifier_message(doc, {"kind": "TEXT", "text": "bonjour", "franking": tag}) == "valide"
assert verifier_message(doc, {"kind": "TEXT", "text": "insulte", "franking": tag}) == "invalide"
assert verifier_message(doc, {"kind": "TEXT", "text": "bonjour"}) == "absent"
photo = os.urandom(500)
st2 = statement("bob", "alice", "m1", 7, fk, digest("image", media=photo))
tag2 = json.dumps({"cid": "m1", "at": 7, "fk": base64.b64encode(fk).decode(), "sig": base64.b64encode(xsign(st2)).decode()})
assert verifier_message(doc, {"kind": "IMAGE", "franking": tag2}, photo) == "valide"
assert verifier_message(doc, {"kind": "IMAGE", "franking": tag2}, photo[:-1]) == "invalide"
print("OK : engagements d'expéditeur (XEdDSA, texte, pièce jointe, altérations)")
