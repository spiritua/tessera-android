#!/usr/bin/env bash
# Installe la coupure automatique de la facturation de Luzelle (mode SIMULATION).
# À lancer dans Cloud Shell : curl -sL https://raw.githubusercontent.com/spiritua/tessera-android/main/tools/coupure-facturation/installer.sh | bash
set -euo pipefail
P=tessera-7188f
R=europe-west1
T=budget-coupure
F=coupure-facturation
RAW=https://raw.githubusercontent.com/spiritua/tessera-android/main/tools/coupure-facturation
gcloud config set project $P >/dev/null
echo "1/6 Activation des API…"
gcloud services enable cloudbilling.googleapis.com billingbudgets.googleapis.com cloudfunctions.googleapis.com \
  cloudbuild.googleapis.com eventarc.googleapis.com run.googleapis.com pubsub.googleapis.com artifactregistry.googleapis.com
BA=$(gcloud billing projects describe $P --format='value(billingAccountName)' | cut -d/ -f2)
NUM=$(gcloud projects describe $P --format='value(projectNumber)')
echo "   Compte de facturation : $BA"
echo "2/6 Sujet Pub/Sub…"
gcloud pubsub topics describe $T >/dev/null 2>&1 || gcloud pubsub topics create $T
echo "3/6 Budget relié au sujet…"
BID=$(gcloud billing budgets list --billing-account=$BA --format='value(name)' | head -1)
if [ -z "$BID" ]; then
  gcloud billing budgets create --billing-account=$BA --display-name="Tessera 1 EUR" --budget-amount=1EUR \
    --filter-projects=projects/$P --threshold-rule=percent=0.5 --threshold-rule=percent=0.9 --threshold-rule=percent=1.0 \
    --notifications-rule-pubsub-topic=projects/$P/topics/$T
else
  gcloud billing budgets update $BID --billing-account=$BA --notifications-rule-pubsub-topic=projects/$P/topics/$T
fi
gcloud billing budgets list --billing-account=$BA --format='table(displayName,amount.specifiedAmount.units,amount.specifiedAmount.currencyCode)'
echo "4/6 Droits de construction…"
gcloud projects add-iam-policy-binding $P --member=serviceAccount:$NUM-compute@developer.gserviceaccount.com \
  --role=roles/cloudbuild.builds.builder --condition=None >/dev/null
echo "5/6 Déploiement de la fonction (SIMULATION=1)…"
D=$(mktemp -d); curl -sfL $RAW/main.py -o $D/main.py; curl -sfL $RAW/requirements.txt -o $D/requirements.txt
gcloud functions deploy $F --gen2 --runtime=python312 --region=$R --source=$D --entry-point=stop_billing \
  --trigger-topic=$T --set-env-vars=SIMULATION=1 --max-instances=1 --memory=256Mi --quiet
SA=$(gcloud functions describe $F --gen2 --region=$R --format='value(serviceConfig.serviceAccountEmail)')
echo "6/6 Droit de couper la facturation pour $SA…"
gcloud billing accounts add-iam-policy-binding $BA --member=serviceAccount:$SA --role=roles/billing.admin >/dev/null
echo
echo "TERMINÉ : coupure installée en mode SIMULATION (aucune coupure réelle)."
