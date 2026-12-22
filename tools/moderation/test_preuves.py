"""Auto-test du format (python3 -I test_preuves.py depuis ce dossier)."""
import json
import sys
sys.path.insert(0, __import__("os").path.dirname(__file__))
from cryptography.hazmat.primitives.asymmetric.x25519 import X25519PrivateKey
from tessera_preuves import ouvrir, raw_public, sceller

priv = X25519PrivateKey.generate()
pub = raw_public(priv.public_key())
doc = json.dumps({"reason": "harcelement", "messages": [{"text": "é" * 100}]}).encode()
s = sceller(pub, doc)
assert len(s) == 16384 and ouvrir(priv, s) == doc
assert len(sceller(pub, b"x" * 700_000)) == 786432
try:
    ouvrir(X25519PrivateKey.generate(), s)
    raise SystemExit("ÉCHEC : autre clé acceptée")
except ValueError:
    pass
t = bytearray(s); t[100] ^= 1
try:
    ouvrir(priv, bytes(t)); raise SystemExit("ÉCHEC : altération non détectée")
except Exception:
    pass
print("OK : format des preuves (scellement, tailles fixes, mauvaise clé, altération)")
