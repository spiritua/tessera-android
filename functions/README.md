# Fonctions serveur de Tessera

Le projet Firebase est en Blaze (budget 1 €/mois, coupure automatique de la facturation :
`tools/coupure-facturation`). Les fonctions restent dans la franchise gratuite (2 millions d'appels
par mois, 2 instances au plus, 128 Mio).

Le déploiement **n'est pas possible depuis le bac à sable des agents** (aucun identifiant GCP) :
il se fait depuis **Google Cloud Shell**, connecté avec le compte propriétaire du projet.

```bash
git clone https://github.com/spiritua/tessera-android && cd tessera-android
git checkout feat/fix-serveur   # ou main une fois fusionné
bash functions/deployer-cloud-shell.sh
```

## Fonctions

| Fonction | Rôle | Constat d'audit |
|---|---|---|
| `revoquerSessions` (appelable, europe-west1) | Révoque tous les jetons de rafraîchissement du compte appelant (« Déconnecter toutes les sessions ») : un appareil révoqué ou volé perd sa session au plus tard 1 h après. Exige App Check et une connexion de moins de 5 min. | AUD-02 |

## Après le déploiement (console Firebase)

1. **App Check → API → Cloud Functions : Imposer.** (Firestore aussi : voir docs/SECURITE.md.)
2. Côté appli : un bouton « Déconnecter toutes les sessions » qui appelle `revoquerSessions` puis
   reconnecte l'appareil courant. À brancher (dépendance `firebase-functions` Android à ajouter au
   catalogue) : non fait dans cette branche, qui ne touche au client que pour suivre les règles.

## Ce qui n'est PAS fait par une fonction (et pourquoi)

- **Plafonner les lectures** : les règles Firestore ne comptent pas les lectures et une fonction
  ne peut pas s'interposer devant le SDK client sans réécrire tout le transport (passerelle
  Cloud Run). La parade retenue : App Check imposé + budget 1 € + coupure automatique
  (voir « Suivi des corrections serveur » du rapport d'audit, résiduel R1).
