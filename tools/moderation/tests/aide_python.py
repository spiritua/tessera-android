"""
Côté « appli » et « scripts Python » du test de bout en bout (lancé par test_pages.mjs) :

  python3 -I aide_python.py preparer DOSSIER   lit DOSSIER/cle.json (créée par la page), fabrique des
        preuves comme l'appli (engagements XEdDSA, scellement TSV1) et les fichiers attendus.
  python3 -I aide_python.py ouvrir DOSSIER     ouvre DOSSIER/js.bin (scellé par la logique des pages).
"""
import base64
import json
import os
import sys

ICI = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(ICI))
from cryptography.hazmat.primitives import serialization  # noqa: E402
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey  # noqa: E402
from cryptography.hazmat.primitives.asymmetric.x25519 import X25519PrivateKey  # noqa: E402
from tessera_cle import charger, ecrire  # noqa: E402
from tessera_franking import P, digest, statement, verifier_message  # noqa: E402
from tessera_preuves import ouvrir, raw_public, sceller  # noqa: E402

PHRASE = "cheval agrafe nuage boussole tilleul 42"


def identite():
    """Clé d'identité « libsignal » (0x05 ‖ u) et signature XEdDSA, comme test_franking.py."""
    priv = Ed25519PrivateKey.generate()
    a = priv.public_key().public_bytes(serialization.Encoding.Raw, serialization.PublicFormat.Raw)
    bit = a[31] & 0x80
    y = int.from_bytes(bytes(a[:31]) + bytes([a[31] & 0x7F]), "little")
    u = (1 + y) * pow(1 - y, P - 2, P) % P

    def signer(msg: bytes) -> bytes:
        s = bytearray(priv.sign(msg))
        s[63] |= bit
        return bytes(s)
    return b"\x05" + u.to_bytes(32, "little"), signer


def tag(signer, cid, at, dig, sender="uidCible", recipient="uidSignaleur"):
    fk = os.urandom(32)
    sig = signer(statement(sender, recipient, cid, at, fk, dig))
    return json.dumps({"cid": cid, "at": at, "fk": base64.b64encode(fk).decode(), "sig": base64.b64encode(sig).decode()},
                      separators=(",", ":"))


def preuves(ik, signer):
    photo = bytes(range(256)) * 40
    vocal = os.urandom(3000)
    t1 = "Tu vas le regretter. Réponds. 😡 « guillemets » \u2028 fin"
    at = 1766400000123
    messages = [
        # Texte engagé valide (caractères non ASCII, emoji, séparateur de ligne Unicode).
        {"id": "m1", "sentAt": at, "kind": "TEXT", "mode": "MURMURE", "text": t1,
         "franking": tag(signer, "m1", at, digest("text", text=t1)), "frankingChecked": True},
        # Texte modifié par le signaleur après coup → invalide.
        {"id": "m2", "sentAt": at + 1, "kind": "TEXT", "mode": "SOUFFLE", "text": "texte inventé",
         "franking": tag(signer, "m2", at + 1, digest("text", text="texte d'origine")), "frankingChecked": False},
        # Photo engagée valide.
        {"id": "m3", "sentAt": at + 2, "kind": "IMAGE", "mode": "ECLAIR", "name": "photo.jpg", "mime": "image/jpeg",
         "size": len(photo), "media": base64.b64encode(photo).decode(),
         "franking": tag(signer, "m3", at + 2, digest("image", media=photo)), "frankingChecked": True},
        # Vocal engagé mais signé pour un AUTRE destinataire → invalide.
        {"id": "m4", "sentAt": at + 3, "kind": "VOICE", "mode": "MURMURE", "mime": "audio/ogg", "size": len(vocal),
         "media": base64.b64encode(vocal).decode(),
         "franking": tag(signer, "m4", at + 3, digest("voice", media=vocal), recipient="quelquUnDAutre"), "frankingChecked": False},
        # Fichier trop volumineux : non joint mais engagé → invalide (contenu absent).
        {"id": "m5", "sentAt": at + 4, "kind": "FILE", "mode": "MURMURE", "name": "gros.pdf", "mime": "application/pdf",
         "size": 9_000_000, "note": "pièce jointe trop volumineuse pour le signalement : non jointe",
         "franking": tag(signer, "m5", at + 4, digest("file", media=b"x")), "frankingChecked": False},
        # Vidéo : jamais d'engagement → absent.
        {"id": "m6", "sentAt": at + 5, "kind": "VIDEO", "mode": "MURMURE", "mime": "video/mp4", "size": 4_000_000,
         "note": "vidéo : non jointe au signalement (trop volumineuse)"},
    ]
    doc = {"v": 1, "reporter": "uidSignaleur", "reporterHandle": "alice_93", "target": "uidCible", "targetHandle": "bob",
           "targetIdentity": base64.b64encode(ik).decode(), "reason": "harcelement",
           "comment": "Il m'écrit tous les soirs.\nMerci de regarder.", "createdAt": at + 99, "messages": messages,
           "franking": "tessera/franking/v1"}
    attendu = ["valide", "invalide", "valide", "invalide", "invalide (contenu absent)", "absent"]
    medias = {"m3": base64.b64encode(photo).decode(), "m4": base64.b64encode(vocal).decode()}
    return doc, attendu, medias


def preparer(d: str) -> None:
    with open(os.path.join(d, "cle.json"), "rb") as f:
        priv = charger(f.read(), PHRASE)          # le script Python lit la clé créée par la page
    pub = raw_public(priv.public_key())
    with open(os.path.join(d, "pub.txt")) as f:
        assert base64.b64decode(f.read().strip()) == pub, "clé publique différente entre la page et Python"
    try:
        charger(open(os.path.join(d, "cle.json"), "rb").read(), PHRASE + "x")
        raise SystemExit("ÉCHEC : mauvaise phrase acceptée par Python")
    except ValueError:
        pass
    ik, signer = identite()
    doc, attendu, medias = preuves(ik, signer)
    # Sérialisation comme kotlinx.serialization (compacte, UTF-8, non ASCII tel quel).
    plain = json.dumps(doc, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    sealed = sceller(pub, plain)
    assert len(sealed) == 65536
    # Contre-vérification avec les scripts Python existants (ouvrir_signalement.py fait la même chose).
    relu = json.loads(ouvrir(priv, sealed))
    py = [verifier_message(relu, m, base64.b64decode(m["media"]) if m.get("media") else None) for m in relu["messages"]]
    assert py == attendu, py
    with open(os.path.join(d, "rapport.bin"), "wb") as f:
        f.write(sealed)
    with open(os.path.join(d, "attendu.json"), "w", encoding="utf-8") as f:
        json.dump({"doc": doc, "engagements": attendu, "medias": medias}, f, ensure_ascii=False)
    # Ancien format : PEM PKCS#8 chiffré (generer_cle.py d'avant), avec son propre signalement.
    old = X25519PrivateKey.generate()
    with open(os.path.join(d, "ancienne.pem"), "wb") as f:
        f.write(old.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                                  serialization.BestAvailableEncryption(PHRASE.encode())))
    with open(os.path.join(d, "ancienne.bin"), "wb") as f:
        f.write(sceller(raw_public(old.public_key()), b'{"v":1,"reason":"spam","messages":[]}'))
    # Fichier de clé écrit par Python (generer_cle.py) : doit s'ouvrir dans la page.
    third = X25519PrivateKey.generate()
    with open(os.path.join(d, "py_cle.json"), "wb") as f:
        f.write(ecrire(third, PHRASE, iterations=200_000))
    with open(os.path.join(d, "py.bin"), "wb") as f:
        f.write(sceller(raw_public(third.public_key()), b'{"v":1,"reason":"autre","messages":[]}'))
    print("python : préparation OK")


def ouvrir_js(d: str) -> None:
    with open(os.path.join(d, "cle.json"), "rb") as f:
        priv = charger(f.read(), PHRASE)
    with open(os.path.join(d, "js.bin"), "rb") as f:
        sealed = f.read()
    with open(os.path.join(d, "js.txt"), encoding="utf-8") as f:
        assert ouvrir(priv, sealed).decode("utf-8") == f.read()
    print("python : preuves scellées par la page ouvertes OK")


if __name__ == "__main__":
    {"preparer": preparer, "ouvrir": ouvrir_js}[sys.argv[1]](sys.argv[2])
