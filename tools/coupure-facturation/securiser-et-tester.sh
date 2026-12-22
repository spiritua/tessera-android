#!/usr/bin/env bash
# Donne à la coupure son propre compte de service (au lieu du compte par défaut), répare le déclencheur, puis teste en SIMULATION.
set -euo pipefail
P=tessera-7188f; R=europe-west1; T=budget-coupure; F=coupure-facturation
RAW=https://raw.githubusercontent.com/spiritua/tessera-android/main/tools/coupure-facturation
gcloud config set project $P >/dev/null
BA=$(gcloud billing projects describe $P --format='value(billingAccountName)' | cut -d/ -f2)
NUM=$(gcloud projects describe $P --format='value(projectNumber)')
SA=coupure-facturation@$P.iam.gserviceaccount.com
echo "1/5 Compte de service dédié…"
gcloud iam service-accounts describe $SA >/dev/null 2>&1 || gcloud iam service-accounts create coupure-facturation --display-name="Coupure facturation Tessera"
echo "2/5 Déclencheur Pub/Sub…"
gcloud projects add-iam-policy-binding $P --member=serviceAccount:service-$NUM@gcp-sa-pubsub.iam.gserviceaccount.com \
  --role=roles/iam.serviceAccountTokenCreator --condition=None >/dev/null
echo "3/5 Redéploiement avec le compte dédié…"
D=$(mktemp -d); curl -sfL $RAW/main.py -o $D/main.py; curl -sfL $RAW/requirements.txt -o $D/requirements.txt
gcloud functions deploy $F --gen2 --runtime=python312 --region=$R --source=$D --entry-point=stop_billing \
  --trigger-topic=$T --trigger-service-account=$SA --service-account=$SA --set-env-vars=SIMULATION=1 \
  --max-instances=1 --memory=256Mi --quiet >/dev/null
gcloud run services add-iam-policy-binding $F --region=$R --member=serviceAccount:$SA --role=roles/run.invoker >/dev/null
for ROLE in roles/billing.projectManager roles/browser; do
  gcloud projects add-iam-policy-binding $P --member=serviceAccount:$SA --role=$ROLE --condition=None >/dev/null
done
echo "4/5 Droits : seul le compte dédié peut couper ; le compte par défaut perd ce droit…"
gcloud billing accounts add-iam-policy-binding $BA --member=serviceAccount:$SA --role=roles/billing.admin >/dev/null
gcloud billing accounts remove-iam-policy-binding $BA --member=serviceAccount:$NUM-compute@developer.gserviceaccount.com --role=roles/billing.admin >/dev/null 2>&1 || true
echo "5/5 Test : faux dépassement de budget (2 EUR sur 1 EUR)…"
gcloud pubsub topics publish $T --message='{"costAmount":2,"budgetAmount":1,"currencyCode":"EUR"}' >/dev/null
sleep 45
gcloud functions logs read $F --gen2 --region=$R --limit=20 2>/dev/null | grep -E "SIMULATION|Budget|COUPEE|deja|Error|Traceback" || echo "(journaux pas encore disponibles)"
echo
echo "TERMINÉ. Si une ligne « SIMULATION : la facturation serait coupee » apparaît ci-dessus, la coupure fonctionne (sans rien couper)."
