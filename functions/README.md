# Fonctions serveur de Luzelle

Le projet Firebase `tessera-7188f` est en Blaze (budget 1 €/mois, coupure automatique **réelle** de la
facturation : `tools/coupure-facturation`). Tout ce qui suit est réglé pour rester dans la **franchise
gratuite** au début (voir « Coût estimé »). Cloud Functions 2e génération, Node 22, région
`europe-west1` (la plus proche de la base Firestore `eur3`), aucune instance gardée au chaud.

Le déploiement **n'est pas possible depuis le bac à sable des agents** (aucun identifiant GCP) : il se
fait depuis **Google Cloud Shell** (shell.cloud.google.com), connecté avec le compte propriétaire.

## Déployer (à coller dans Cloud Shell)

```bash
git clone https://github.com/spiritua/tessera-android 2>/dev/null || (cd tessera-android && git fetch)
cd tessera-android && git checkout main && git pull
bash functions/deployer-cloud-shell.sh
```

Le script est **idempotent** (on peut le relancer) : il active les API (Cloud Functions, Cloud Run,
Cloud Build, Artifact Registry, Eventarc, Pub/Sub, Cloud Scheduler, Secret Manager, Firestore, FCM…), accorde au compte
de service d'exécution les seuls rôles utiles, ajoute les index Firestore du nettoyage, déploie les
5 fonctions avec leurs limites (6 avec `relaisAppel`, si ses secrets existent), pose la politique « images de build gardées 1 jour », puis affiche l'état
et **TERMINÉ**. Il ne relance **jamais** `tools/coupure-facturation` (cela remettrait la simulation) et
ne publie pas les règles Firestore (à publier dans la console, voir plus bas).

Premier déploiement : si le script dit que Firebase n'est pas connecté, lancer
`firebase login --no-localhost`, puis relancer le script. Un premier échec des déclencheurs Firestore
(droits Eventarc pas encore propagés) est réessayé automatiquement après 90 s.

## Fonctions

| Fonction | Déclencheur | Rôle | Limites |
|---|---|---|---|
| `revoquerSessions` | appelable | « Couper toutes les sessions » (audit AUD-02) : révoque les jetons de rafraîchissement du compte ; l'appli reconnecte aussitôt le téléphone appelant. Exige un compte vérifié et une connexion de moins de 5 min. Branchée dans Bouclier → Appareils → Révoquer (`ui/screens/RevokeSessions.kt`). | 2 instances, 256 Mio, 1/6 vCPU, 30 s |
| `relaisAppel` | appelable | Identifiants **temporaires** (2 h) du relais TURN Cloudflare, pour que les appels passent en 4G. Exige un compte vérifié. Déployée seulement si ses secrets existent (voir « Relais des appels »). | 2 instances, 256 Mio, 1/6 vCPU, 30 s ; 10 demandes / h / compte et par instance |
| `reveilBoite` | création `mail/{uid}/items/{mid}` | Réveil FCM de l'appareil 1 (messages et signaux d'appel, tous scellés) | 3 instances, 256 Mio, 1/6 vCPU, 20 s, sans rejeu |
| `reveilAppareil` | création `dmail/{uid}/d{n}/{mid}` | Réveil FCM de l'appareil lié n | 2 instances, idem |
| `reveilDemande` | création `req/{uid}/items/{rid}` | Réveil FCM de tous les appareils du compte (demande de contact) | 1 instance, idem |
| `nettoyageQuotidien` | Cloud Scheduler, 4 h 17 (Paris) | Compteurs `rate`/`rcap`/`fcap` orphelins et neutres ; signalements de plus de 12 mois ; jetons FCM non renouvelés depuis 60 jours ; documents expirés depuis plus d'1 h que le TTL n'a pas encore supprimés. Au plus 5 000 suppressions et 15 000 lectures par jour. | 1 instance, 256 Mio, 9 min, 1 tâche planifiée sur les 3 gratuites |

### Réveils : ce qui part, et ce qui ne part pas

- Message FCM **« data-only »**, priorité haute, contenu réduit à `{ t: "w" }` : ni contenu, ni nom, ni
  expéditeur, ni type (le serveur ne distingue pas un message d'un appel). `collapseKey` unique et TTL
  1 h : un téléphone hors ligne ne reçoit qu'un réveil, pas une pile.
- Jetons dans `push/{uid}/tok/{d}` (titulaire seul, payés en quota, voir règles). Jeton refusé par FCM
  (appli désinstallée) → supprimé. Cache des jetons dans l'instance (10 min) : une conversation active ne
  coûte pas une lecture par message.
- **Anti-abus** : au plus **1 réveil / 10 s / appareil** (et par instance : 3 au pire pour la boîte).
  Les créations suivantes sont regroupées sans attente serveur ; le téléphone refait une relève 12 s après
  chaque réveil (`notify/PushWake.kt`) et récupère ce qui est arrivé entre-temps. Personne ne peut donc
  faire sonner un téléphone plus de 6 fois par minute (18 au pire), même en écrivant au maximum permis
  par les règles (60 messages / 10 min).
- Le **filet de 15 min** (`notify/InboxCheckWorker.kt`) reste actif : un réveil perdu est rattrapé.
- Le déclencheur reçoit le document créé (enveloppe chiffrée) : il ne le lit pas, ne le journalise pas.

### Côté appli

- `notify/PushSetup.kt` : publie le jeton de CE téléphone (au passage au premier plan et à chaque
  `onNewToken`), seulement s'il a changé ou tous les 30 jours ; jamais pendant une liaison d'appareil ;
  le retire à l'effacement de l'appareil (`wipeThisDevice`) ; la suppression du compte retire tous les
  jetons (`FirebaseTransport.deleteAccountData`) et invalide le jeton chez Google.
- `transport/firebase/TesseraMessagingService.kt` → `notify/PushWake.kt` : appli au premier plan, rien ;
  coffre local ouvert, traitement de la boîte comme à l'écran (une offre d'appel fait sonner et affiche
  « Appel entrant » en plein écran, `USE_FULL_SCREEN_INTENT`) ; coffre verrouillé (code pas encore saisi
  depuis le redémarrage de l'appli), « Nouveau message scellé » seulement : rien n'est déchiffrable, un
  appel ne peut donc pas sonner avant le déverrouillage.

## Relais des appels (`relaisAppel`)

Sans relais, deux téléphones en 4G n'arrivent souvent pas à se joindre directement. Le relais TURN de
Cloudflare transporte alors l'appel, toujours chiffré de bout en bout : il voit les adresses IP, l'heure et
le volume, jamais le son ni l'image. La fonction demande à Cloudflare des identifiants valables 2 h et les
rend au téléphone ; l'uid n'est pas transmis et rien n'est écrit en base. Journal : un code d'erreur seul.

**Durée** : le téléphone ne réutilise ces identifiants que 30 min ; un appel commence donc avec au moins 1 h 30
devant lui. À l'expiration, Cloudflare ferme aussi les connexions établies, après un court délai
([FAQ TURN](https://developers.cloudflare.com/realtime/turn/faq/)) : voir `docs/SECURITE.md` § 12.4. Changer
`TTL_S` (`src/relais.js`) impose de revoir `RelaisAppel.MARGE_MS` dans l'appli.

### À faire une fois par le propriétaire

1. Tableau de bord Cloudflare → Realtime → TURN : créer une clé TURN. Noter son identifiant et son jeton
   (le jeton n'est affiché qu'une fois). Ne les mettre ni dans le dépôt, ni dans une conversation.
2. Dans Cloud Shell, enregistrer les deux secrets (la valeur est demandée, puis masquée) :

   ```bash
   firebase functions:secrets:set TURN_CLE_ID --project tessera-7188f
   firebase functions:secrets:set TURN_CLE_JETON --project tessera-7188f
   ```

   Si la commande dit que l'API Secret Manager n'est pas active, lancer d'abord le script de déploiement
   (il l'active), puis recommencer.
3. `bash functions/deployer-cloud-shell.sh` : il doit afficher « Relais des appels (relaisAppel) : oui ».

**Sans ces secrets, rien ne casse** : `firebase deploy` refuse tout le déploiement quand un secret déclaré
manque, donc la fonction et ses secrets ne sont déclarés que si le script a posé `src/relais.actif` (non
versionné). L'appli continue alors avec STUN. Après un changement de secret, relancer le script : une
fonction garde la version connue à son déploiement.

**Couper le relais** : supprimer la clé dans Cloudflare. Pour retirer aussi la fonction,
`firebase functions:secrets:destroy TURN_CLE_JETON`, puis relancer le script.

**Coût** : Cloudflare facture 0,05 $ par Go envoyé vers les téléphones ; la franchise éventuelle est à lire
dans son tableau de bord. La coupure automatique de Google **ne protège pas** cette dépense : surveiller
l'usage TURN chez Cloudflare. Un compte vérifié peut utiliser ses identifiants temporaires pour un autre
trafic que Luzelle ; le quota borne les demandes, pas le volume.

## App Check

Paramètre **`IMPOSER_APP_CHECK`** (faux par défaut) : les APK de test, signés hors Play Store, ne passent
pas Play Integrity. `enforceAppCheck` n'acceptant qu'une constante, `revoquerSessions` et `relaisAppel`
vérifient le paramètre dans leur corps (`request.app` absent → refus). Les réveils et le nettoyage ne sont pas
appelables par les clients : App Check ne les concerne pas.

Pour l'imposer (appli publiée sur le Play Store, empreinte SHA-256 de la clé Play enregistrée dans
App Check) :

```bash
IMPOSER_APP_CHECK=true bash functions/deployer-cloud-shell.sh
```

puis, dans la console : App Check → API → Cloud Firestore → Imposer (voir docs/SECURITE.md § 7.2).

## Règles et index à publier (console)

- `firebase/firestore.rules` : nouvelle section « fonctions » (collection `push/{uid}/tok/{d}`). À
  publier **avant** de distribuer un APK qui publie son jeton (sinon la publication est refusée, sans
  autre effet que l'absence de réveil).
- `firebase/firestore.indexes.json` : index « groupe de collections » ascendants sur `exp` (12 groupes
  purgés par le TTL) et sur `tok.at`. Déployés par le script (`firebase deploy --only firestore:indexes`,
  sans suppression). Sans eux, le nettoyage saute les étapes concernées et le note dans son journal.

## Coût estimé

Hypothèses (prudentes) : 30 créations qui réveillent par utilisateur actif et par jour (messages reçus,
signaux d'appel, copies d'appareils liés, demandes), soit 900 invocations par mois et par utilisateur ;
0,3 s facturée par invocation à 1/6 vCPU et 0,25 Gio (0,05 vCPU-s et 0,075 Gio-s) ; ≈ 1,2 lecture
Firestore de plus par invocation (jeton hors cache + relève de rattrapage du téléphone).

Franchise gratuite mensuelle (compte de facturation) : 2 millions d'invocations, 180 000 vCPU-s,
360 000 Gio-s ; Firestore 50 000 lectures et 20 000 écritures **par jour** ; Cloud Scheduler 3 tâches ;
FCM gratuit ; événements Firestore → Eventarc gratuits ; Artifact Registry 0,5 Go (images gardées 1 jour).
Au-delà : 0,40 $ / million d'invocations, 0,000024 $ / vCPU-s, 0,0000025 $ / Gio-s, environ 0,06 $ par
100 000 lectures Firestore (multi-région ; à vérifier dans la console).

| Utilisateurs actifs | Invocations / mois | vCPU-s | Gio-s | Lectures en plus / jour | Coût des fonctions | Lectures en plus |
|---|---|---|---|---|---|---|
| 10 | 9 000 | 450 | 675 | ≈ 360 | **0 €** | **0 €** |
| 1 000 | 900 000 (45 % de la franchise) | 45 000 (25 %) | 67 500 (19 %) | ≈ 36 000 | **0 €** | 0 € tant que l'appli elle-même reste sous 50 000 lectures/jour ; sinon ≈ 0,65 $/mois |
| 10 000 | 9 000 000 | 450 000 | 675 000 | ≈ 360 000 | ≈ 2,80 $ + 6,50 $ + 0,80 $ ≈ **10 $/mois** | ≈ 6,50 $/mois |

Nettoyage quotidien : quelques dizaines de lectures par jour (seuls les documents à supprimer sont lus),
0 € à toutes les échelles. `revoquerSessions` : quelques appels par mois, 0 €.

À retenir :
- **Au début (≤ quelques centaines d'utilisateurs), tout reste à 0 €** ; le budget de 1 € n'est pas
  approché par les fonctions.
- Vers **1 000 utilisateurs**, les fonctions restent gratuites ; c'est l'usage Firestore de l'appli
  elle-même (écritures des messages et du quota, lectures des boîtes) qui approche la franchise
  quotidienne : surveiller la page Utilisation de Firestore.
- À **10 000 utilisateurs**, le projet ne tient plus dans la franchise, fonctions ou pas (environ 16 $ par
  mois pour les réveils, et davantage pour Firestore lui-même) : il faudra relever le budget,
  sinon la coupure automatique arrêtera tout le projet.

## Ce qui n'est PAS fait par une fonction (et pourquoi)

- **Plafonner les lectures** : les règles Firestore ne comptent pas les lectures et une fonction ne peut
  pas s'interposer devant le SDK client sans réécrire tout le transport (passerelle Cloud Run). Parade
  retenue : App Check imposé + budget 1 € + coupure automatique (rapport d'audit, résiduel R1).
- **Distinguer un appel d'un message** côté serveur : impossible par construction (tout est scellé).
