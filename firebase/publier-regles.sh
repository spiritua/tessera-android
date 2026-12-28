#!/usr/bin/env bash
# Publie les règles et les fonctions serveur depuis Google Cloud Shell. Ne touche ni aux données, ni à la facturation.
set -euo pipefail
cd "$(dirname "$0")"
PROJET="${PROJET:-tessera-7188f}"
command -v firebase >/dev/null 2>&1 || npm install -g firebase-tools@14 --no-audit --no-fund
echo "==> Règles de la base ($PROJET)"
firebase deploy --only firestore:rules --project "$PROJET" --non-interactive
echo "==> Règles du stockage de fichiers (refusées si le projet n'en a pas : sans importance)"
firebase deploy --only storage --project "$PROJET" --non-interactive || echo "  aucun stockage à protéger"
bash ../functions/deployer-cloud-shell.sh
echo; echo "FIN : règles et fonctions publiées."
