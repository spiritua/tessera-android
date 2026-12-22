#!/usr/bin/env python3
"""
Tessera — client de modération : export et PURGE des signalements de plus de 12 mois.

Les signalements (reports/{rid}) ne sont lisibles par AUCUN client de l'appli (règles Firestore) :
seul un compte de service peut les lire. Ce script tourne sur l'ordinateur de modération de Boris :

    python3 -m pip install firebase-admin
    export GOOGLE_APPLICATION_CREDENTIALS=/chemin/compte_de_service_moderation.json
    python3 purger_signalements.py --exporter dossier/      # copie chaque preuve en dossier/<rid>.bin + .json
    python3 purger_signalements.py --purger                  # supprime ceux de plus de 365 jours
    python3 purger_signalements.py --purger --essai          # montre sans supprimer

Le compte de service donne un accès TOTAL au projet : ne jamais le mettre dans l'appli, le dépôt ou
un serveur public ; le garder chiffré, le révoquer (console Google Cloud → IAM → Comptes de service)
s'il fuit. À lancer au moins une fois par mois (docs/MODERATION.md).
"""
import argparse
import datetime as dt
import json
import os
import sys

RETENTION_DAYS = 365


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--exporter", metavar="DOSSIER")
    ap.add_argument("--purger", action="store_true")
    ap.add_argument("--essai", action="store_true", help="ne supprime rien")
    a = ap.parse_args()
    if not a.exporter and not a.purger:
        ap.print_help()
        return 2
    import firebase_admin
    from firebase_admin import firestore

    firebase_admin.initialize_app()
    db = firestore.client()
    if a.exporter:
        os.makedirs(a.exporter, exist_ok=True)
        for doc in db.collection("reports").stream():
            d = doc.to_dict()
            meta = {"rid": doc.id, "by": d.get("by"), "t": d.get("t"), "r": d.get("r"), "at": str(d.get("at")),
                    "k": d.get("k").hex() if d.get("k") else None, "preuves": "ev" in d}
            with open(os.path.join(a.exporter, doc.id + ".json"), "w", encoding="utf-8") as f:
                json.dump(meta, f, ensure_ascii=False, indent=2)
            if d.get("ev"):
                with open(os.path.join(a.exporter, doc.id + ".bin"), "wb") as f:
                    f.write(bytes(d["ev"]))
        print("Export terminé :", a.exporter)
    if a.purger:
        limite = dt.datetime.now(dt.timezone.utc) - dt.timedelta(days=RETENTION_DAYS)
        n = 0
        while True:
            docs = list(db.collection("reports").where("at", "<", limite).limit(400).stream())
            if not docs:
                break
            if a.essai:
                n += len(docs)
                break
            batch = db.batch()
            for d in docs:
                batch.delete(d.reference)
            batch.commit()
            n += len(docs)
        # Les compteurs de plafond (rcap) de plus de 24 h ne servent plus : on les efface aussi.
        hier = dt.datetime.now(dt.timezone.utc) - dt.timedelta(days=2)
        vieux = list(db.collection("rcap").where("ds", "<", hier).limit(400).stream())
        if not a.essai:
            batch = db.batch()
            for d in vieux:
                batch.delete(d.reference)
            if vieux:
                batch.commit()
        print(("[essai] " if a.essai else "") + f"{n} signalement(s) de plus de {RETENTION_DAYS} jours supprimé(s) ; {len(vieux)} compteur(s) rcap.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
