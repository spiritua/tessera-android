# Coupure automatique de la facturation

Fonction Cloud Run (2e génération) déclenchée par les notifications du budget du projet (sujet Pub/Sub `budget-coupure`).
Si le coût du mois atteint le budget, elle détache le compte de facturation du projet tessera-7188f.

- Variable `SIMULATION=1` (par défaut) : n'agit pas, écrit seulement dans les journaux. Passer à `0` pour activer réellement.
- Attention (documentation Google) : couper la facturation arrête tous les services du projet, y compris la partie gratuite ; des ressources peuvent être supprimées définitivement. Pour reprendre, réactiver la facturation à la main.
- Le compte de service de la fonction doit avoir le rôle `roles/billing.admin` sur le compte de facturation (méthode documentée par Google).

## État (23/12/2026)
- Installée et testée : un faux dépassement (2 € sur 1 €) produit « SIMULATION : la facturation serait coupee ».
- Compte de service dédié `coupure-facturation@tessera-7188f.iam.gserviceaccount.com` : rôles projet `roles/billing.projectManager` et `roles/browser`, rôle `roles/billing.admin` sur le compte de facturation (le compte de service par défaut n'a plus ce rôle).
- Pour activer la coupure réelle : `gcloud functions deploy coupure-facturation --gen2 --region=europe-west1 --update-env-vars=SIMULATION=0` (ou Cloud Run → variables).

- 23/12/2026 00h50 : coupure RÉELLE activée (révision coupure-facturation-00004, SIMULATION=0). Attention : relancer installer.sh ou securiser-et-tester.sh remet SIMULATION=1.
