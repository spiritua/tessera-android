#!/usr/bin/env bash
# =====================================================================================================
#  Luzelle — déploiement des fonctions serveur depuis Google Cloud Shell (shell.cloud.google.com),
#  connecté avec le compte propriétaire du projet. Aucun identifiant n'est stocké dans le dépôt.
#
#    git clone https://github.com/spiritua/tessera-android && cd tessera-android
#    git checkout feat/fonctions          # ou main une fois fusionné
#    bash functions/deployer-cloud-shell.sh
#
#  Idempotent : on peut le relancer autant de fois qu'on veut (mêmes API, mêmes droits, même code).
#  Il ne touche JAMAIS à la coupure automatique de la facturation (tools/coupure-facturation) : la
#  relancer remettrait la simulation en place. Il ne publie pas non plus les règles Firestore.
#
#  Relais des appels (relaisAppel) : déployé seulement si les secrets METERED_APP et METERED_CLE_SECRETE existent
#  dans Secret Manager (README, « Relais des appels »). Absents : les autres fonctions sont déployées quand même.
#
#  Options (variables d'environnement) :
#    PROJET=tessera-7188f            projet Firebase
#    IMPOSER_APP_CHECK=false         true = refuser les appels sans jeton App Check (voir README)
# =====================================================================================================
set -euo pipefail

PROJET="${PROJET:-tessera-7188f}"
REGION="europe-west1"
IMPOSER_APP_CHECK="${IMPOSER_APP_CHECK:-false}"
ICI="$(cd "$(dirname "$0")" && pwd)"
RACINE="$(dirname "$ICI")"

etape() { echo; echo "==> $*"; }
avert() { echo "  ATTENTION : $*"; }

case "$IMPOSER_APP_CHECK" in true|false) ;; *) echo "IMPOSER_APP_CHECK doit valoir true ou false"; exit 1 ;; esac

etape "Projet $PROJET (région $REGION)"
gcloud config set project "$PROJET" >/dev/null
NUMERO="$(gcloud projects describe "$PROJET" --format='value(projectNumber)')"
echo "  numéro de projet : $NUMERO"

etape "Activation des API (sans effet si déjà actives)"
gcloud services enable \
  cloudfunctions.googleapis.com run.googleapis.com cloudbuild.googleapis.com \
  artifactregistry.googleapis.com eventarc.googleapis.com pubsub.googleapis.com \
  cloudscheduler.googleapis.com firestore.googleapis.com fcm.googleapis.com \
  firebase.googleapis.com identitytoolkit.googleapis.com storage.googleapis.com \
  logging.googleapis.com secretmanager.googleapis.com --project "$PROJET"
echo "  API actives."

etape "Droits minimaux du compte de service d'exécution (sans effet si déjà présents)"
# Compte de service par défaut des fonctions 2e génération. Les projets récents ne lui donnent plus le
# rôle Éditeur : on lui accorde seulement ce dont les fonctions ont besoin.
SA="${NUMERO}-compute@developer.gserviceaccount.com"
for ROLE in roles/datastore.user roles/firebasecloudmessaging.admin roles/firebaseauth.admin \
            roles/eventarc.eventReceiver roles/run.invoker; do
  gcloud projects add-iam-policy-binding "$PROJET" --member="serviceAccount:$SA" --role="$ROLE" \
    --condition=None --quiet >/dev/null && echo "  $ROLE" || avert "rôle $ROLE non accordé"
done

etape "Outil Firebase"
command -v firebase >/dev/null 2>&1 || npm install -g firebase-tools@14 --no-audit --no-fund
firebase --version
if ! firebase projects:list --non-interactive >/dev/null 2>&1; then
  echo "  Firebase n'est pas connecté : lance « firebase login --no-localhost », puis relance ce script."
  exit 1
fi

etape "Index Firestore (requêtes de groupe du nettoyage quotidien sur exp et at)"
# Ajoute les index déclarés dans firebase/firestore.indexes.json ; ne supprime rien (pas de --force).
if (cd "$RACINE/firebase" && firebase deploy --only firestore:indexes --project "$PROJET" --non-interactive); then
  echo "  index demandés (construction : quelques minutes)."
else
  avert "index non déployés (opération TTL en cours ?) : relance le script plus tard. Le nettoyage saute les étapes sans index."
fi

etape "Dépendances des fonctions"
(cd "$ICI/src" && npm ci --omit=dev --no-audit --no-fund)
# Paramètre App Check lu par les fonctions (fichier propre au projet, non versionné).
printf 'IMPOSER_APP_CHECK=%s\n' "$IMPOSER_APP_CHECK" > "$ICI/src/.env.$PROJET"
echo "  IMPOSER_APP_CHECK=$IMPOSER_APP_CHECK"

etape "Relais des appels (secrets METERED_APP et METERED_CLE_SECRETE)"
# Un secret déclaré mais absent ferait échouer le déploiement de TOUTES les fonctions : relaisAppel n'est déclarée
# (fichier relais.actif, lu par index.js) que si les deux secrets ont une version active. Aucune valeur n'est lue ici.
secret_actif() {
  local r
  if r="$(gcloud secrets versions describe latest --secret="$1" --project "$PROJET" --format='value(state)' 2>&1)"; then
    [[ "${r,,}" == *enabled* ]]
  elif [[ "$r" == *NOT_FOUND* ]]; then
    return 1
  else
    # Dans le doute on s'arrête : continuer sans le relais supprimerait relaisAppel si elle est déjà en ligne.
    echo "  Secret Manager ne répond pas pour $1. Rien n'a été déployé : relance ce script dans quelques minutes."
    echo "  $r"
    exit 1
  fi
}
rm -f "$ICI/src/relais.actif"
RELAIS="non"
if secret_actif METERED_APP && secret_actif METERED_CLE_SECRETE; then
  : > "$ICI/src/relais.actif"
  RELAIS="oui"
  echo "  secrets présents : relaisAppel et renouvelerRelais seront déployées."
else
  avert "secrets absents ou désactivés : relaisAppel n'est pas déployée, les appels restent en direct (STUN). Voir functions/README.md."
fi

etape "Déploiement des fonctions (codebase tessera : revoquerSessions, relaisAppel et renouvelerRelais si leurs secrets existent, reveilBoite, reveilAppareil, reveilDemande, nettoyageQuotidien)"
deployer() { (cd "$ICI" && firebase deploy --only functions:tessera --project "$PROJET" --non-interactive --force); }
if ! deployer; then
  # Premier déploiement de déclencheurs Firestore : les droits d'Eventarc mettent parfois quelques
  # minutes à se propager. Une seconde tentative suffit en général.
  avert "échec du déploiement, nouvel essai dans 90 s (propagation des droits Eventarc)…"
  sleep 90
  deployer
fi

etape "Nettoyage des images de build (garde 1 jour : franchise gratuite d'Artifact Registry)"
firebase functions:artifacts:setpolicy --location "$REGION" --days 1 --force --project "$PROJET" --non-interactive \
  || avert "politique de nettoyage non posée : à faire une fois dans la console Artifact Registry."

etape "État"
gcloud functions list --regions="$REGION" --project "$PROJET" \
  --format='table(name.basename():label=FONCTION,state:label=ÉTAT,updateTime.date("%Y-%m-%d %H:%M"):label=MISE_À_JOUR)' \
  || avert "liste des fonctions indisponible"
gcloud scheduler jobs list --location="$REGION" --project "$PROJET" \
  --format='table(name.basename():label=TÂCHE,schedule:label=PLANNING,state:label=ÉTAT)' \
  || avert "liste des tâches planifiées indisponible"
echo
echo "Relais des appels (relaisAppel) : $RELAIS"
echo "App Check imposé aux fonctions : $IMPOSER_APP_CHECK"
echo "TERMINÉ"
