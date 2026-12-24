#!/usr/bin/env bash
# Active l'effacement automatique (TTL) des données Luzelle sur le champ exp.
# Cloud Shell : curl -sL https://raw.githubusercontent.com/spiritua/tessera-android/main/tools/ttl/activer-ttl.sh | bash
set -uo pipefail
P=tessera-7188f
gcloud config set project $P >/dev/null
gcloud services enable firestore.googleapis.com >/dev/null
for G in items blobs c grants msgs d2 d3 d4 d5 opens parts links t frappe; do
  echo "TTL sur $G.exp…"
  gcloud firestore fields ttls update exp --collection-group=$G --enable-ttl --async --quiet >/dev/null 2>&1 \
    && echo "  demandé" || echo "  ERREUR pour $G"
done
sleep 20
gcloud firestore fields ttls list --format='table(name.basename(),ttlConfig.state)' 2>/dev/null | grep -i exp || true
echo
echo "TERMINÉ. Les politiques passent de CREATING à ACTIVE en quelques minutes à quelques heures."
