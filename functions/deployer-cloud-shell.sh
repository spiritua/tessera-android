#!/usr/bin/env bash
# Déploiement des fonctions de Tessera depuis Google Cloud Shell (shell.cloud.google.com),
# connecté avec le compte propriétaire du projet. Aucun identifiant n'est stocké dans le dépôt.
#   bash functions/deployer-cloud-shell.sh            (depuis la racine du dépôt cloné)
set -euo pipefail
PROJET="${PROJET:-tessera-7188f}"
cd "$(dirname "$0")"
command -v firebase >/dev/null 2>&1 || npm install -g firebase-tools@14
(cd src && npm install --omit=dev --no-audit --no-fund)
# Cloud Shell : jeton de l'utilisateur connecté (pas de navigateur nécessaire).
firebase deploy --only functions:tessera --project "$PROJET" --non-interactive
# Images de build : ne garder que 1 jour (reste dans la franchise gratuite d'Artifact Registry).
firebase functions:artifacts:setpolicy --location europe-west1 --days 1 --force --project "$PROJET" || \
  echo "Politique de nettoyage non posée : à faire une fois dans la console Artifact Registry."
echo "Fonctions déployées. App Check : imposer « Cloud Functions » dans la console (App Check → API)."
