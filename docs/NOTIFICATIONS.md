# Luciole — notifications : ce qui est fait, et les options pour Boris

> Rédigé le 22/12/2026. Projet Firebase `tessera-7188f` sur le forfait **Spark (gratuit)**.
>
> **Mise à jour du 23/12/2026 : option A mise en œuvre** (branche `feat/fonctions`). Le projet est passé en
> Blaze (budget 1 €, coupure automatique). Fonctions `reveilBoite`, `reveilAppareil`, `reveilDemande`
> (functions/src) : à chaque création dans `mail/{uid}/items`, `dmail/{uid}/d{n}` ou `req/{uid}/items`,
> un message FCM « data-only » de haute priorité `{ t: "w" }`, sans contenu ni expéditeur, part vers le
> jeton de l'appareil visé (`push/{uid}/tok/{d}`, titulaire seul, payé en quota). Au plus 1 réveil / 10 s
> / appareil ; le téléphone refait une relève 12 s après chaque réveil. La vérification toutes les 15 min
> reste le filet de secours ; la livraison rapide reste disponible pour qui ne veut pas de Google comme
> relais. Détails, déploiement et coûts : `functions/README.md`. Les sections ci-dessous décrivent la
> situation avant ce changement.

## 1. Le problème

Une notification « tout de suite » sur Android passe normalement par **Firebase Cloud Messaging (FCM)** : un *serveur* dit à Google « réveille le téléphone X ». Sur Spark, **aucun code serveur n'est possible** (pas de Cloud Functions) et l'appli ne doit jamais contenir de clé de compte de service. Le téléphone du destinataire doit donc aller voir lui-même s'il a du courrier.

## 2. Ce qui est en place (gratuit, sans serveur)

| Mode | Quand | Délai | Batterie | Vie privée |
|---|---|---|---|---|
| **Écoute Firestore** | appli ouverte | immédiat | négligeable | rien de nouveau (même connexion que la boîte) |
| **Vérification toutes les 15 min** (`notify/InboxCheckWorker`, WorkManager) | appli fermée, **par défaut** | 15 min en moyenne, plus en mode Doze (Android regroupe les réveils) | très faible | rien de nouveau |
| **Livraison rapide** (`notify/FastDelivery.kt`), réglage *Réglages → Notifications*, **désactivée par défaut** | appli fermée, si l'utilisateur l'active | quelques secondes | **notable** : connexion réseau permanente, de l'ordre de quelques % de batterie par jour (dépend du réseau, du fabricant et du nombre de messages) | rien de nouveau |

**Livraison rapide** : un *service au premier plan* garde l'écoute Firestore de la boîte ouverte, appli fermée. Il ne déchiffre rien (le code et la biométrie restent exigés pour lire) ; il affiche seulement « Nouveau message scellé ».
- Notification permanente **minimale** : canal « Livraison rapide », importance minimale, silencieuse, invisible sur l'écran verrouillé (`VISIBILITY_SECRET`).
- Type **`specialUse`** (Android 14+), pas `dataSync` : à partir d'Android 15, un service `dataSync` est arrêté après **6 h par 24 h** ([délais des services au premier plan](https://developer.android.com/develop/background-work/services/fgs/timeout)), ce qui ne convient pas à une écoute permanente. Android 15 interdit aussi de lancer un service `dataSync` depuis `BOOT_COMPLETED` ([changements Android 15](https://developer.android.com/about/versions/15/changes/foreground-service-types)) ; `specialUse` n'est pas concerné. Redémarrage après le démarrage du téléphone ou une mise à jour : `FastDeliveryBootReceiver`, seulement si l'option est active.
- **Play Store** : `specialUse` impose une **déclaration dans la Play Console** (*Contenu de l'appli → Services au premier plan*) avec justification et, souvent, une courte vidéo. La justification est déjà dans le manifeste (`PROPERTY_SPECIAL_USE_FGS_SUBTYPE`). Google peut la refuser en recommandant FCM : dans ce cas, garder la vérification toutes les 15 min et passer à une option du § 3.
- Certains fabricants (Xiaomi, Huawei, Samsung en mode économie) tuent quand même les services : l'utilisateur peut exclure Luciole de l'optimisation de batterie dans les réglages du téléphone.

## 3. Options pour de vraies notifications « push »

Dans toutes les options, la notification ne contient **jamais** de contenu, de nom ni d'expéditeur : seulement « réveille-toi, tu as du courrier ». Le téléphone télécharge ensuite l'enveloppe chiffrée comme aujourd'hui.

### Option A — Passer en Blaze + Cloud Functions + FCM (recommandée si Boris accepte une carte bancaire)

- **Fonctionnement** : une fonction se déclenche à chaque création dans `mail/{uid}/items` (et `dmail/…`) et envoie un message FCM *data* vide aux jetons FCM du destinataire, stockés dans un document lisible seulement par la fonction.
- **Coût** : Blaze est payant à l'usage, **avec les mêmes quotas gratuits que Spark** plus un quota gratuit mensuel pour les fonctions (de l'ordre de 2 millions d'appels par mois). Pour quelques centaines d'utilisateurs : en pratique **0 €/mois**. FCM est gratuit. Exige une **carte bancaire** ; poser une **alerte de budget** (ex. 1 €) dans Google Cloud.
- **Vie privée** : Google voit déjà toutes les métadonnées Firestore ; le relais n'ajoute presque rien (le jeton FCM relie l'appareil au compte, comme pour toute appli Android). Aucun tiers de plus.
- **Bonus Blaze** : TTL Firestore (suppression automatique à 24 h, déjà préparée dans `firestore.indexes.json`), Cloud Storage pour les pièces jointes, App Check plus complet.
- **Risque** : facture si une attaque fait exploser les écritures → quotas des règles déjà en place (60 / 10 min, 600 / 24 h par compte) + alerte de budget + plafond d'instances des fonctions.
- **Travail** : une fonction (~60 lignes), publication des jetons FCM (`TesseraMessagingService.onNewToken` existe déjà), règles pour `push/{uid}`.

### Option B — Petit serveur gratuit externe qui appelle FCM avec un compte de service

- **Fonctionnement** : un mini-serveur (ex. Cloudflare Workers gratuit, une VM « toujours gratuite » chez Google Cloud ou Oracle, un Raspberry Pi chez Boris) détient une clé de **compte de service** Firebase et appelle l'API FCM. L'appli de l'expéditeur, après chaque envoi, lui dit « réveille le destinataire ».
- **Coût** : 0 € (offres gratuites) à ~4 €/mois (petit VPS).
- **Vie privée** : **moins bonne** — ce serveur apprend qui écrit à qui et quand (au minimum : l'adresse IP de l'expéditeur et un identifiant du destinataire), en plus de Google. Atténuation : chaque utilisateur s'inscrit avec un identifiant de réveil aléatoire, remis à ses contacts chiffré (comme la clé d'accès de boîte) ; le serveur ne voit alors que des identifiants opaques, mais toujours les adresses IP et l'heure.
- **Risques** :
  - la clé du compte de service est **très puissante** : si l'hébergeur ou le serveur est compromis, l'attaquant peut envoyer des notifications à tous les utilisateurs, et, si les rôles sont mal réglés, **lire ou effacer toute la base**. Il faut un compte de service dédié avec le **seul** rôle « Administrateur de l'API Firebase Cloud Messaging », jamais « Propriétaire » ni « Éditeur », rotation des clés, et ne JAMAIS mettre cette clé dans l'appli ;
  - abus : n'importe qui peut appeler le relais pour inonder quelqu'un de notifications → limiter par identifiant et par IP, et ne réveiller que si une enveloppe existe vraiment ;
  - un service de plus à maintenir (mises à jour, disponibilité) ; les offres gratuites peuvent changer.
- **Travail** : moyen (serveur + inscription des identifiants de réveil + limitation).

### Option C — UnifiedPush avec un serveur ntfy auto-hébergé

- **Fonctionnement** : [UnifiedPush](https://unifiedpush.org) est un standard libre de notifications sans Google. Un serveur **ntfy** (logiciel libre) tourne chez Boris ; chaque utilisateur installe une appli « distributeur » (ntfy) qui garde **une seule** connexion pour toutes ses applis UnifiedPush. L'appli de l'expéditeur publie un « ping » sur le sujet secret du destinataire (remis chiffré à ses contacts).
- **Coût** : 0 € sur un matériel existant (Raspberry Pi, vieux PC) ; ~4 €/mois sur un petit VPS ; nom de domaine et certificat HTTPS (Let's Encrypt gratuit).
- **Vie privée** : **la meilleure** si auto-hébergé — ni Google ni tiers ; le serveur de Boris voit l'heure, l'IP et un sujet opaque. Le serveur public `ntfy.sh` existe mais voit les mêmes métadonnées : déconseillé pour Luciole.
- **Limites** : l'utilisateur doit installer une 2e appli (ntfy) ; batterie comparable à FCM si le distributeur est déjà utilisé, sinon proche de la « Livraison rapide » ; disponibilité dépendante du serveur de Boris ; pas sur iPhone.
- **Travail** : moyen (bibliothèque UnifiedPush Android, serveur ntfy, sujets secrets, limitation).

## 4. Tableau de décision

| | Délai | Coût | Carte bancaire | Vie privée | Batterie | Maintenance |
|---|---|---|---|---|---|---|
| Actuel : 15 min | 15 min+ | 0 € | non | ★★★ | ★★★ | aucune |
| Actuel : Livraison rapide | secondes | 0 € | non | ★★★ | ★ | aucune (déclaration Play) |
| A. Blaze + Functions + FCM | secondes | ~0 € (usage) | **oui** | ★★☆ (Google seul) | ★★★ | faible |
| B. Serveur externe + FCM | secondes | 0–4 €/mois | non | ★☆☆ (Google + hébergeur) | ★★★ | moyenne, **clé sensible** |
| C. UnifiedPush / ntfy maison | secondes | 0–4 €/mois | non | ★★★ (si auto-hébergé) | ★★☆ | moyenne |

**Recommandation** : garder l'actuel (15 min + Livraison rapide en option) pour les tests ; au lancement public, **option A** (la plus simple et la plus sûre, coût nul à petite échelle, mais carte bancaire) ou **option C** si Boris refuse Google comme relais et accepte de maintenir un petit serveur. **Éviter l'option B** (clé de compte de service hors de Google).
