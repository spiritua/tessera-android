#!/usr/bin/env bash
# Clé de signature de l'APK : la même à vie, sinon plus personne ne peut mettre l'appli à jour.
#
#  - TS_CLE_PHRASE absente (secret GitHub pas encore créé) : la clé vient du cache de GitHub Actions, comme avant.
#  - TS_CLE_PHRASE présente : la clé vit CHIFFRÉE (AES-256, phrase de 40 caractères au moins) dans la branche
#    « cle-chiffree ». Au premier passage elle est chiffrée depuis le cache, qui est ensuite vidé.
#
# Dans tous les cas l'empreinte est vérifiée : jamais d'APK signé par une autre clé.
# Usage : cle.sh <dossier du cache> <adresse de cle.enc> <dossier de sortie>
set -euo pipefail
CACHE="$1"; ADRESSE="$2"; SORTIE="$3"
ATTENDUE="${TS_CLE_EMPREINTE:-987c24c549ba784da625b30c12203c649e2fd1555434acbbb60546b0809834b0}"
ALIAS=tstest; PASSE=tessera-test   # protège mal, et ce n'est pas son rôle : le secret est la phrase
mkdir -p "$SORTIE"; KS="$SORTIE/test.jks"
export PHRASE="${TS_CLE_PHRASE:-}"
aes() { openssl enc -aes-256-cbc -pbkdf2 -iter 600000 -md sha256 -pass env:PHRASE "$@"; }

if [ -n "$PHRASE" ]; then
  [ "${#PHRASE}" -ge 40 ] || { echo "::error::TS_CLE_PHRASE trop courte (40 caractères au moins)."; exit 1; }
  CODE=$(curl -sSL -o "$SORTIE/cle.enc" -w '%{http_code}' "$ADRESSE" || true)
  if [ "$CODE" = 200 ]; then
    aes -d -in "$SORTIE/cle.enc" -out "$KS" || { echo "::error::cle.enc illisible : la phrase a changé ?"; exit 1; }
    echo "Clé : déchiffrée."; echo "etat=chiffree" >> "${GITHUB_OUTPUT:-/dev/null}"
  elif [ "$CODE" = 404 ] && [ -f "$CACHE/test.jks" ]; then
    cp "$CACHE/test.jks" "$KS"; aes -salt -in "$KS" -out "$SORTIE/cle.enc"
    aes -d -in "$SORTIE/cle.enc" | cmp - "$KS"
    echo "Clé : chiffrée pour la première fois."; echo "etat=a-publier" >> "${GITHUB_OUTPUT:-/dev/null}"
  else
    echo "::error::Clé introuvable (réponse $CODE, cache vide). Rien n'est compilé : ne jamais créer une autre clé."; exit 1
  fi
else
  [ -f "$CACHE/test.jks" ] || { echo "::error::Clé absente du cache. Rien n'est compilé : ne jamais créer une autre clé."; exit 1; }
  cp "$CACHE/test.jks" "$KS"; echo "etat=cache" >> "${GITHUB_OUTPUT:-/dev/null}"
  echo "::warning::Clé de signature seulement dans le cache : créer le secret TS_CLE_PHRASE (voir docs/SECURITE.md)."
fi
LUE=$(keytool -exportcert -keystore "$KS" -alias "$ALIAS" -storepass "$PASSE" 2>/dev/null | sha256sum | cut -d' ' -f1)
[ "$LUE" = "$ATTENDUE" ] || { rm -f "$KS"; echo "::error::Mauvaise clé de signature ($LUE)."; exit 1; }
echo "Clé : empreinte conforme."
