"""
Côté « téléphone » du test QR (lancé par test_qr.mjs) : décode des QR codes comme le ferait l'appareil photo.
Sert UNIQUEMENT aux tests (pyzbar + libzbar, Pillow) ; les pages n'en dépendent pas.

  python3 -I decoder_qr.py matrices FICHIER.json   matrices de modules (0/1) → JSON des textes décodés
  python3 -I decoder_qr.py image FICHIER.png       capture d'écran → JSON des textes décodés (haut → bas)
  python3 -I decoder_qr.py cle FICHIER PHRASE      ouvre le texte de clé avec tessera_cle.charger → clé publique base64
"""
import base64
import json
import os
import sys

ICI = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(ICI))


def decoder(img):
    from pyzbar import pyzbar
    res = [r for r in pyzbar.decode(img) if r.type == "QRCODE"]
    res.sort(key=lambda r: (r.rect.top, r.rect.left))
    return [r.data.decode("utf-8") for r in res]


def matrices(chemin: str) -> None:
    from PIL import Image
    out = []
    for m in json.load(open(chemin)):
        t, px, marge = len(m), 4, 4
        img = Image.new("L", (t + 2 * marge, t + 2 * marge), 255)
        img.putdata([0 if (marge <= y < t + marge and marge <= x < t + marge and m[y - marge][x - marge]) else 255
                     for y in range(t + 2 * marge) for x in range(t + 2 * marge)])
        img = img.resize(((t + 2 * marge) * px,) * 2, Image.NEAREST)
        d = decoder(img)
        out.append(d[0] if len(d) == 1 else None)
    print(json.dumps(out))


def image(chemin: str) -> None:
    from PIL import Image
    print(json.dumps(decoder(Image.open(chemin).convert("L"))))


def cle(chemin: str, phrase: str) -> None:
    from cryptography.hazmat.primitives import serialization
    from tessera_cle import charger
    with open(chemin, "rb") as f:
        priv = charger(f.read(), phrase)
    print(base64.b64encode(priv.public_key().public_bytes(serialization.Encoding.Raw, serialization.PublicFormat.Raw)).decode())


if __name__ == "__main__":
    {"matrices": matrices, "image": image, "cle": cle}[sys.argv[1]](*sys.argv[2:])
