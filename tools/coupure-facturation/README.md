# Coupure automatique de la facturation

Fonction Cloud Run (2e génération) déclenchée par les notifications du budget du projet (sujet Pub/Sub `budget-coupure`).
Si le coût du mois atteint le budget, elle détache le compte de facturation du projet tessera-7188f.

- Variable `SIMULATION=1` (par défaut) : n'agit pas, écrit seulement dans les journaux. Passer à `0` pour activer réellement.
- Attention (documentation Google) : couper la facturation arrête tous les services du projet, y compris la partie gratuite ; des ressources peuvent être supprimées définitivement. Pour reprendre, réactiver la facturation à la main.
- Le compte de service de la fonction doit avoir le rôle `roles/billing.admin` sur le compte de facturation (méthode documentée par Google).
