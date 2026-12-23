# Tessera (Android) : rapport d'audit de sécurité indépendant

| | |
|---|---|
| Cible | dépôt `tessera-android`, branche `main` |
| Commit audité | `e75a6c6` (« Docs : livraison rapide × appels »). Deux commits sont arrivés pendant l'audit (`a68aed6`, `fed342b`, traduction anglaise). Ils ne touchent pas `firebase/`. Dans le code, je n'ai contrôlé que des extraits : ils ne changent que des libellés. Les numéros de ligne Kotlin ci-dessous suivent `fed342b`. |
| Date | 22 décembre 2026 |
| Nature | revue de code et de configuration (statique) et attaques des règles Firestore sur le moteur local |
| Auditeur | auditeur indépendant (IA), sans lien avec le développement |

---

## 1. Résumé

Tessera repose sur de bonnes bases cryptographiques :
- libsignal avec PQXDH obligatoire et Double Ratchet ;
- une enveloppe externe HPKE scellée vers la clé épinglée ;
- un remplissage à tailles fixes ;
- une liste d'appareils signée ;
- une liaison d'appareil par QR avec code de confirmation ;
- des règles Firestore très défensives sur les créations « coûteuses » (unités étiquetées, sans amplification).

Les 189 tests d'origine passent. Les points faibles sont ailleurs :

1. **Disponibilité (critique).** Avec le forfait Spark et sans backend, rien ne plafonne les lectures, la sortie réseau ni la plupart des écritures. Un seul compte vérifié peut épuiser les quotas gratuits de tout le projet (50 000 lectures et 20 000 écritures par jour, 10 Gio de sortie par mois, 1 Gio stocké) et couper le service pour tout le monde. 6 attaques passent.
2. **Hypothèse « serveur aveugle mais malveillant ».**
   - La composition des Cercles n'est authentifiée par aucune signature.
   - Les clés des membres d'un Cercle qui ne sont pas des contacts sont prises au serveur.
   - Un serveur compromis peut donc ajouter un membre fantôme et lire les messages du Cercle.
3. **Appareils liés.** Tous les appareils partagent le même uid Firebase. Un appareil révoqué ou volé garde donc un accès complet en écriture au compte côté serveur. Il peut aussi recréer `devs/{uid}` en version 1 (retour arrière vérifié, X13).
4. **Voleur de téléphone déverrouillé.** Le code secret de l'appli se contourne en changeant l'heure du téléphone. Les clés locales ne sont liées ni au code secret ni à l'authentification de l'utilisateur.
5. **Escalade par les autorisations de partage.** L'auteur d'un message partagé peut lire la clé d'accès de la boîte du destinataire final, puis y écrire (X07, X08 vérifiés).

### Constats par gravité

| Critique | Élevée | Moyenne | Faible | Info | Total |
|:-:|:-:|:-:|:-:|:-:|:-:|
| 1 | 3 | 6 | 7 | 6 | **23** |

Nouvelle batterie : `firebase/tests/attaques-audit.test.js`, 21 attaques. **Les 21 passent**, ce sont des failles. Plusieurs sont regroupées dans un même constat ci-dessous.

---

## 2. Périmètre

- **Inclus :**
  - `firebase/firestore.rules` (588 lignes), `firestore.indexes.json` (TTL), `storage.rules` (option Blaze) ;
  - tout le code Kotlin `app/src/main/java` (~19 000 lignes), en priorité : `crypto/`, `crypto/signal/`, `messaging/`, `devices/`, `circles/`, `calls/`, `security/`, `moderation/`, `transport/firebase/` ;
  - `AndroidManifest.xml`, règles de sauvegarde, `network_security_config`, R8/ProGuard, `build.gradle.kts`, `libs.versions.toml`.
- **Exclus :**
  - interface Compose (hors FLAG_SECURE) ;
  - `puzzle/`, `lex/` ;
  - scripts de modération Python (seulement survolés) ;
  - code source de libsignal et de libwebrtc ;
  - console Firebase (App Check, paramètres Auth, TTL réellement déployés).
- `docs/SECURITE.md` et `docs/ATTAQUES.md` n'ont **pas** servi de preuve. Chaque affirmation a été vérifiée dans le code ou dans les règles.

## 3. Méthode

1. **Règles :**
   - lecture ligne à ligne ;
   - modélisation des attaquants (inconnu vérifié, contact, membre de Cercle, appareil révoqué, voleur de compte, serveur) ;
   - recherche de combinaisons de lots, de cycles suppression/recréation, de bords temporels, de confusions de type et de chemins de lecture non plafonnés.
2. **Exécution :**
   - copie dans `/home/claude/audit/firebase/` ;
   - nouvelles attaques dans `tests/attaques-audit.test.js` ;
   - `npm test` (moteur local `tests/lib/regles.js`) : 210 tests, **189 réussis (origine), 21 en échec (toutes les nouvelles attaques passent)** ;
   - l'émulateur officiel n'a pas pu être téléchargé (hôte `storage.googleapis.com` bloqué par le réseau d'audit).
3. **Revue du client :**
   - usage de libsignal (confiance, épinglage, rejeu, multi-appareils) ;
   - cryptographie maison (AES-GCM, chiffrement par segments, Shamir, HPKE, preuves de modération) ;
   - stockage local ;
   - WebRTC ;
   - manifeste.
4. **Recherche web :** quotas Firestore, délai des TTL, version de libwebrtc, CVE, cabinets d'audit.

---

## 4. Tableau des constats

| ID | Gravité | Composant | Constat (résumé) |
|---|---|---|---|
| AUD-01 | **Critique** | Règles, architecture Spark | Déni de service de tout le projet par un seul compte : lectures, sortie réseau et écritures non plafonnées |
| AUD-02 | **Élevée** | Appareils liés et règles `devs` | Révocation sans effet côté serveur (uid partagé) et retour arrière de la liste signée par suppression puis recréation |
| AUD-03 | **Élevée** | Cercles | Composition non authentifiée et clés des membres non-contacts prises au serveur : membre fantôme, lecture des messages par un serveur compromis |
| AUD-04 | **Élevée** | Stockage local, code secret | Code secret contournable en changeant l'heure ; clés locales non liées au code ni au déverrouillage |
| AUD-05 | Moyenne | Règles `grants` et `items` | L'auteur d'un message partagé lit la clé d'accès de la boîte du destinataire final et y écrit |
| AUD-06 | Moyenne | Règles `vaults` | Un seul membre supprime, écrase ou substitue un coffre k sur n ; doublons acceptés |
| AUD-07 | Moyenne | TTL et règles de liste | Données conservées au-delà de 24 h (pas de TTL `d2..d5`, `opens`, `parts`, `links` ; liste sans délai ; parts orphelines) |
| AUD-08 | Moyenne | Messenger, confiance | Clé d'identité changée : messages quand même affichés ; « signature vérifiée » parfois avec une clé fournie par le serveur |
| AUD-09 | Moyenne | Dépendances | libwebrtc GetStream basé sur m125 : CVE WebRTC corrigées depuis dans Chrome, potentiellement non corrigées ici |
| AUD-10 | Moyenne | Modération | Preuves de signalement non authentifiées, donc fabricables par un signaleur malveillant |
| AUD-11 | Faible | Règles `blobs/c` | « 0 » et « 00 » : 2 morceaux pour 1 réservé (volume doublé pour n ≤ 10) |
| AUD-12 | Faible | Build | Identifiants TURN statiques dans l'APK |
| AUD-13 | Faible | Build | Release signée avec la clé debug si le keystore est absent |
| AUD-14 | Faible | Contacts, QR | Clé d'accès unique par boîte, en clair dans le QR ; blocage coûteux |
| AUD-15 | Faible | Règles, métadonnées | Liste d'appareils, appareils liés, prékeys, `ikAt` et en-tête de pièce jointe (`o` = expéditeur) lisibles par tout compte vérifié |
| AUD-16 | Faible | Biométrie | `BiometricPrompt` sans `CryptoObject` |
| AUD-17 | Faible | Appels | Pas de mode « toujours relayer » : l'adresse IP de l'appelant est révélée à l'appelé |
| AUD-18 | Info | Règles retrait | `env` peut devenir une chaîne vide (confusion de type) |
| AUD-19 | Info | Règles Cercles | Un invité non encore accepté lit la composition |
| AUD-20 | Info | Expéditeur scellé (HPKE) | Pas de confidentialité persistante pour l'identité de l'expéditeur |
| AUD-21 | Info | Prékeys | Identifiants 0..999 recyclés |
| AUD-22 | Info | Contacts @pseudo | Premier contact par pseudo : confiance à la clé du serveur (comme Signal) |
| AUD-23 | Info | Partage avec consentement | Contrôle social, pas technique : le bénéficiaire peut toujours recopier |

---

## 5. Détail des constats

### AUD-01 (Critique) : déni de service du projet par un seul compte (quotas Spark)

**Constat.** Le limiteur (`rate/{uid}`, `unite()`, 60 unités par 10 min et 600 par 24 h) ne couvre que les *créations*. Il ne couvre pas :
- les **lectures** : `get` sur `blobs/{bid}/c/{i}`, `handles/{h}`, `keys/{uid}`, `otpk/{k}`, `devs/{uid}` ;
- les **écritures de mise à jour** : `devs`, `keys`, `mail/{uid}`, `links`, `circles` (invitations), `vaults` (contenu), changements de pseudo, effacement d'étiquette du compteur, `users`.

Or les quotas gratuits sont **communs à tout le projet** : 1 Gio stocké, 50 000 lectures, 20 000 écritures et 20 000 suppressions par jour, 10 Gio de sortie par mois ([Firebase, quotas](https://firebase.google.com/docs/firestore/quotas)). Ce qui aggrave la situation :
- le TTL supprime les documents « généralement dans les 24 h » *après* l'expiration ([Firebase, TTL](https://firebase.google.com/docs/firestore/ttl)) : un blob peut donc rester stocké jusqu'à environ 48 h ;
- un compte peut réserver 768 morceaux de 256 Kio par jour, soit 192 Mio. Environ 5 comptes saturent 1 Gio ;
- un message de Cercle pèse jusqu'à 8 × 64 Kio = 512 Kio.

**Preuve (moteur local, `tests/attaques-audit.test.js`) :**
- **X02** : 200 écritures d'affilée acceptées sans dépenser une seule unité (150 versions de `devs/{eve}` de 2 Kio, 50 rotations de `akh`).
- **X03** : 500 lectures d'un morceau de 256 Kio par un tiers (environ 125 Mio). Pour épuiser les 10 Gio mensuels, il suffit de relire environ 640 fois un blob de 16 Mio, en quelques minutes.
- **X04** : 80 changements d'invitations gratuits.
- **X05** : 70 changements de pseudo gratuits.
- **X06** : prékeys lues une à une par `get` sans limite (la limite de `list` à 1 ne sert à rien).

**Scénario.** Eve crée un compte Google, publie un blob de 16 Mio puis le relit en boucle. La sortie mensuelle du projet est épuisée et Tessera est hors service pour tous jusqu'au mois suivant. Variante en une heure : boucle de mises à jour sur `devs/{eve}` jusqu'à 20 000 écritures, plus aucun message ne part ce jour-là. Les comptes multiples (Google ou e-mail jetable) multiplient l'effet.

**Recommandations :**
1. **Activer et imposer App Check** (Play Integrity) sur Firestore. C'est un préalable, mais insuffisant contre un vrai téléphone instrumenté. Son activation n'est pas vérifiable depuis le dépôt.
2. Plafonner **toutes** les écritures, pas seulement les créations, en exigeant `unite()` dans le même lot (ou un compteur dédié moins cher) :
   - `firestore.rules` l.379 `devs` update ;
   - l.166-173 `keys` update ;
   - l.200-206 `mail` update ;
   - l.441 `links` ;
   - l.507-533 `circles` update (`inviter`, `exclure`) ;
   - l.348 `vaults` update ;
   - l.120-136 `users` et `handles` (changement de pseudo).
3. Les **lectures ne peuvent pas être plafonnées par les règles.** Il faut :
   - soit passer en **Blaze avec alertes et plafonds budgétaires**, plus un service intermédiaire (Cloud Run ou Functions) qui délivre les morceaux avec un compteur par utilisateur ;
   - soit, à défaut, un « ticket de téléchargement » : un document `dl/{uid}_{bid}` créé contre une unité, que `get` sur `c/{i}` exige par `exists()`. Cela rend chaque téléchargement payant, sans empêcher les relectures dans la fenêtre du ticket.
4. Réduire les plafonds de volume (768 morceaux par jour, c'est beaucoup pour un projet à 1 Gio) et la taille maximale des messages de Cercle.
5. Surveiller les quotas (alertes Cloud Monitoring) et documenter un mode dégradé.

---

### AUD-02 (Élevée) : appareil révoqué ou volé, révocation inopérante côté serveur et retour arrière de la liste

**Constat.**
- Tous les appareils d'un compte partagent le même uid Firebase (choix documenté). Toutes les règles `estMoi(uid)` s'appliquent donc à un appareil **révoqué** qui garde sa session Firebase (jeton de rafraîchissement).
- `DeviceManager.revoke()` (`devices/DeviceManager.kt:347-357`) ne fait que publier une nouvelle liste signée et vider la boîte `dN`.
- Sur Spark, sans Admin SDK, on ne peut pas révoquer les jetons. Pour un compte **Google**, l'utilisateur n'a même pas de mot de passe à changer.
- Les règles `devs/{uid}` (`firestore.rules` l.375-381) autorisent `delete` puis `create` en `v == 1`. **X13** le vérifie : une liste v1 est rejouée après la v5.
- `DeviceList.verify` ne refuse un retour arrière que si le contact a *déjà vu* une version plus récente (`DeviceList.kt:94`, `minVersion = known?.v ?: 0`).

**Scénario.**
1. Une tablette (n° 2) est liée : liste v1 = {2}.
2. Elle est volée, l'utilisateur la révoque : liste v2 = {}.
3. Le voleur, toujours connecté au même uid, supprime `devs/{uid}` et republie la v1 signée (valide).
4. Tout **nouveau** contact, ou tout contact qui n'avait jamais lu la liste, chiffre désormais aussi pour la tablette volée.

Le voleur peut aussi :
- vider la boîte principale (`mail/{uid}/items` delete) ;
- changer `akh` (les contacts ne peuvent plus écrire) ;
- remplacer `keys/{uid}` par une nouvelle identité. Les contacts voient « clé changée » ; si l'un d'eux accepte, l'usurpation est complète.

**Recommandations :**
- Interdire la recréation à `v == 1` quand un compteur de version existe déjà : garder la dernière version dans un document non supprimable par le client (par exemple `devv/{uid}.max`, mis à jour dans le même lot) et exiger `v == max + 1`.
- Dans le client, refuser toute liste dont `t` (signé) est plus ancien que `keys/{uid}.ikAt`, ou plus vieille que N jours, pour un premier contact.
- Donner à chaque appareil **son propre compte Firebase** (uid distinct), relié au compte principal par la liste signée. La révocation devient alors une vraie coupure d'accès côté règles. Prévoir aussi un bouton « déconnecter toutes les sessions », ce qui demande un backend (`revokeRefreshTokens`).
- Informer l'utilisateur, à la révocation, que les comptes Google ne peuvent pas couper la session de l'appareil volé.

---

### AUD-03 (Élevée) : Cercles, membre fantôme et clés fournies par le serveur

**Constat.**
- `fanOut()` (`circles/CircleEngine.kt:253-283`) chiffre pour `sc.members` **lus sur le serveur**, sans signature du responsable et sans comparer avec la composition connue localement.
- La synchronisation (`CircleEngine.kt:102`) remplace silencieusement `members`.
- Pour un membre qui n'est pas un contact, `ikFor()` (`CircleEngine.kt:235-247`) **épingle la clé publiée par le serveur** (`fetchIdentityKey`) au premier envoi.
- Un serveur compromis (le modèle de menace de « serveur aveugle ») peut donc :
  1. insérer un uid fantôme dans `circles/{cid}.m` ;
  2. publier une clé pour un membre non-contact.

  Tous les clients chiffrent alors une copie pour lui, sans aucune alerte (le fantôme n'envoie pas de `C_JOIN`).
- Le responsable légitime peut faire de même avec un compte complice (invitation puis acceptation silencieuse).

**Recommandations :**
- **Liste de membres signée** par le responsable (comme `devs`), avec version et anti-retour, vérifiée avant chaque `fanOut`.
- **Alerte visible** et blocage de l'envoi à tout changement de composition non annoncé par un message signé.
- Clés des membres non-contacts : afficher « non vérifié » et proposer la comparaison des numéros de sécurité. Ne pas faire confiance au serveur en silence.

---

### AUD-04 (Élevée) : voleur de téléphone déverrouillé, code secret contournable, clés non liées

**Constat.**
- `PinManager.verify()` (`security/PinManager.kt:35-56`) calcule l'attente à partir de `System.currentTimeMillis()` (horloge murale réglable). Avancer l'heure dans les Réglages annule l'attente.
- Il n'y a ni effacement après N échecs ni plafond absolu. Un code à 6 chiffres (10⁶ possibilités) se trouve par saisie automatisée sur un téléphone déverrouillé.
- La clé maîtresse Keystore (`security/KeystoreVault.kt:37-47`) n'a ni `setUserAuthenticationRequired` ni `setUnlockedDeviceRequired(true)`. Le code secret n'entre pas dans le chiffrement. Un outil d'extraction ou une exécution de code sous l'uid de l'appli (téléphone verrouillé mais déjà déverrouillé une fois depuis le démarrage, rooté, exploit) déchiffre donc tout sans le code.
- `BiometricGate` (l.39-42) n'utilise pas de `CryptoObject` : contournable par instrumentation (voir AUD-16).

**Recommandations :**
- Compter les tentatives avec `SystemClock.elapsedRealtime()` plus un compteur persistant monotone. Effacer optionnellement après 10 à 15 échecs.
- Dériver une **clé de couche 2** du code secret (PBKDF2 ou Argon2), combinée à une clé Keystore `setUserAuthenticationRequired(true, …)` et `setUnlockedDeviceRequired(true)`. Chiffrer le magasin Signal avec cette clé (« enveloppe » à deux clés).
- Biométrie : `BiometricPrompt.CryptoObject` lié à la clé Keystore.

---

### AUD-05 (Moyenne) : fuite de la clé d'accès de boîte via le partage avec consentement

**Constat.**
- Chaque document `mail/{c}/items/{mid}` contient le champ `ak`, c'est-à-dire **la clé d'accès de la boîte de c**.
- `get` y est permis à tout compte vérifié qui connaît `mid` (`firestore.rules:214`).
- Après un transfert, l'autorisation `grants/{gid}` contient `mid`, et son **auteur `a`** a le droit de la lire (`firestore.rules:318`).

**Preuve :**
- **X07** : Alice (auteur) lit `grants/{gid}`, puis `mail/{carol}/items/{mid}`, et obtient `ak` de Carol.
- **X08** : Alice dépose ensuite un message chez Carol alors qu'elle n'est pas son contact (ou que Carol l'a bloquée).
- Alice peut aussi suivre le statut d'ouverture `st`.

**Recommandations :**
- Stocker dans l'autorisation `mh = hashing.sha256(mid)` au lieu de `mid`. Règle l.215-221 : `getAfter(g).data.mh == hashing.sha256(mid)`. Côté client, `ShareService.onForward` compare `sha256(item.id)`.
- Plus largement, ne plus stocker `ak` dans les documents lisibles par un tiers. Par exemple :
  - réserver `get` de `items` au destinataire ;
  - exposer à l'expéditeur un document d'état séparé `st/{mid}` (st, ack), sans `ak`.

---

### AUD-06 (Moyenne) : coffres k sur n détruits ou substitués par un seul membre

**Preuve :**
- **X09** : suppression unilatérale (`firestore.rules:354`).
- **X10** : écrasement de `env` (v+1), sans unité (l.348-353).
- **X11** : suppression puis recréation au même `vid` avec une autre composition et k=2, `v=1`.
- **X15** : `m = [eve, eve, eve, alice]` accepté (pas de `sansDoublon`).

La confidentialité reste assurée (AES-GCM avec une clé reconstituée par Shamir, AAD = vid et version). Mais la propriété « il faut k personnes » ne s'applique pas à la destruction, et la recréation permet un déni de service ciblé, voire une confusion (contenu d'Eve présenté sous le même identifiant).

**Recommandations :**
- `delete` réservé au créateur, ou exigeant k approbations (documents `del/{uid}`).
- `update` du contenu contre une unité, avec `v` monotone conservé hors du document (voir AUD-02).
- `sansDoublon(nouv().m)` à la création.
- Côté client, refuser un coffre dont `at` ou la composition a changé depuis la réception des parts.

---

### AUD-07 (Moyenne) : conservation au-delà des 24 h annoncées

**Constat :**
- Pas de TTL pour les groupes de collections `d2`, `d3`, `d4`, `d5` (boîtes des appareils liés), `opens`, `parts` et `links` (**X20**, lecture de `firestore.indexes.json`). Une politique TTL s'applique par groupe de collections.
- `list` sur `circles/{cid}/msgs` (l.543) et `dmail` ne vérifie pas `vivant()` : messages de plus de 24 h listables (**X19**).
- Après suppression de `opens/{oid}`, les `parts` deviennent orphelines et ne sont plus effaçables que par leur auteur. Si l'identifiant est repris (**X12**), elles redeviennent lisibles par un autre membre (contenu scellé pour l'ancien demandeur, mais présence et horodatage exposés).

**Recommandations :**
- Ajouter `exp` et une TTL sur `d2..d5`, `opens`, `parts` et `links`.
- Ajouter `resource.data.at > request.time - duration.value(24,'h')` aux règles `list` (avec la contrainte `where('at', '>', …)` côté client).
- Interdire la recréation d'un `oid` (marqueur non supprimable) ; supprimer les parts dans le même lot que l'ouverture.

---

### AUD-08 (Moyenne) : clé d'identité changée, des messages encore acceptés et des clés du serveur

**Constat :**
- `TesseraProtocolStore.isTrustedIdentity` (l.97-106) accepte toujours en réception.
- `Messenger.receive` (l.215-262) marque `keyChanged`, mais `storeReceived` (l.252-257) **affiche quand même** le message comme venant du contact.
- Les types « extension » (Cercles, partage, défis, l.261) sont traités sans vérifier `keyChanged`.
- Un serveur malveillant qui publie une nouvelle clé pour Bob peut ainsi faire afficher ses messages chez Alice, avec seulement un indicateur.
- `ShareService.onForward` (l.199) vérifie la signature de l'auteur avec la clé **du serveur** quand l'auteur n'est pas un contact, puis affiche « signature vérifiée ».

**Recommandations :**
- Tant que `keyChanged`, mettre les messages reçus en quarantaine (bandeau bloquant, contenu masqué jusqu'à acceptation) et ignorer les types extension.
- Afficher « auteur non vérifié » quand la clé vient du serveur.

---

### AUD-09 (Moyenne) : libwebrtc tierce et ancienne

**Constat :**
- `stream-webrtc-android 1.3.10` (`libs.versions.toml`). Les seules notes de version GetStream qui citent un jalon mentionnent **m125** ([releases GetStream](https://www.github.com/GetStream/webrtc-android/releases)).
- Chrome a corrigé depuis des failles WebRTC, par exemple **CVE-2025-10501**, utilisation après libération (*use-after-free*) de gravité haute, corrigée dans Chrome 140 ([Red Hat](https://bugzilla.redhat.com/show_bug.cgi?id=2397867)), et **CVE-2026-17951**, dépassement de tas (*heap overflow*) corrigé dans Chrome 151 ([Red Hat](https://bugzilla.redhat.com/show_bug.cgi?id=2508715)).
- Je n'ai pas vérifié l'applicabilité au code natif embarqué.
- Surface d'attaque : tout **contact** (non bloqué, clé inchangée) qui appelle. Le traitement SDP et RTP ne commence qu'après l'acceptation (`WebRtcCallEngine.kt:231+`), ce qui limite l'exposition.

**Recommandation :** compiler libwebrtc depuis une branche stable récente (comme Signal avec `ringrtc`), ou suivre une distribution maintenue. Ajouter une veille CVE (Dependabot, OSV) sur toutes les dépendances natives (libsignal 0.109.2 compris).

---

### AUD-10 (Moyenne) : preuves de signalement fabricables

`ReportService` rescelle des messages déchiffrés localement (`moderation/ReportService.kt`). Rien ne prouve que la personne signalée les a envoyés : Signal est répudiable et il n'existe pas de « *message franking* ». Un signaleur qui modifie l'appli peut fabriquer des preuves. En plus, la clé de modération est vide (`ModerationKey.kt`), donc les signalements partent sans preuve.

**Recommandation :** documenter cette limite pour la modération, ou ajouter un engagement de type franking (HMAC du clair par une clé transmise dans le message, engagement publié). Ne jamais sanctionner sur la seule base d'une preuve rescellée.

---

### AUD-11 à AUD-17 (Faible)

| ID | Preuve ou emplacement | Recommandation |
|---|---|---|
| AUD-11 | **X01** : `c/0` puis `c/00` acceptés pour `n = 1` (`firestore.rules:304`, `i.matches('^[0-9]{1,2}$')` et `int(i)`) | `i.matches('^(0\|[1-9][0-9]?)$')` |
| AUD-12 | `app/build.gradle.kts:40-42`, `CallConfig.kt` : identifiants TURN extractibles (relais utilisable par n'importe qui) | Identifiants TURN éphémères (REST TURN, HMAC limité dans le temps) délivrés par un backend, ou quotas stricts sur le serveur TURN |
| AUD-13 | `app/build.gradle.kts:76-77` : release signée avec la clé debug si `TS_KEYSTORE` est absent | Faire échouer `assembleRelease` sans keystore |
| AUD-14 | `ContactQr.kt` : `ak` en clair dans le QR, une seule clé pour tous les contacts. Une photo de l'écran donne le droit d'écrire ; bloquer impose de redistribuer à tous | Une clé d'accès par contact (`akh` multiples ou dérivées), clé jetable dans le QR |
| AUD-15 | **X16, X17, X06, X18** : `devs`, `keys/*/dev/*`, `otpk`, `ikAt` et l'en-tête de blob (`o` = uid de l'expéditeur) lisibles par tout compte vérifié. Ils révèlent le nombre d'appareils, les dates de réinstallation et l'expéditeur d'une pièce jointe, ce qui annule l'expéditeur scellé pour les médias | Retirer `o` (remplacer par `oh = sha256(uid ‖ sel)` vérifiable dans les règles) ; arrondir `at` et `ikAt` ; garder `devs` mais sans dates en clair |
| AUD-16 | `security/BiometricGate.kt:39-42` : authentification par événement, contournable par instrumentation | `CryptoObject` lié à une clé `setUserAuthenticationRequired` |
| AUD-17 | `WebRtcCallEngine.kt:452-460` : pas de politique `RELAY`, l'offre contient les candidats `host` et `srflx` de l'appelant | Réglage « toujours relayer » (`iceTransportsType = RELAY`) dès qu'un TURN existe |

### AUD-18 à AUD-23 (Info)

- **AUD-18** : **X14**. Au retrait, `env` peut être remplacé par `""` (texte). Sans impact, mais exiger `nouv().env is bytes` (l.237-247 et l.411-420).
- **AUD-19** : **X21**. Un invité lit `m` avant d'accepter. Acceptable, à documenter.
- **AUD-20** : l'expéditeur scellé HPKE vise la clé d'identité long terme. Si cette clé fuit plus tard, l'uid de l'expéditeur des enveloppes capturées est révélé (le contenu reste protégé par le Double Ratchet).
- **AUD-21** : `generateOneTimePreKeys` recycle les identifiants 0..999 (`SignalCryptoEngine.kt`). Un paquet ancien peut viser une prékey remplacée, ce qui provoque un échec de déchiffrement.
- **AUD-22** : `requestByHandle` épingle la clé publiée par le serveur (confiance à la première utilisation). C'est standard, mais il faut inviter à comparer les numéros de sécurité.
- **AUD-23** : l'autorisation de partage ne peut pas empêcher la recopie manuelle. La présenter comme une convention, pas comme une protection.

---

## 6. Points forts constatés (vérifiés dans le code)

- **PQXDH obligatoire.** `PublicBundle.isAcceptable()` exige Kyber et des signatures de 64 octets. libsignal vérifie les signatures de la prékey signée et de la prékey Kyber. Anti-rejeu des prékeys Kyber de dernier recours (`markKyberPreKeyUsed`, triplet Kyber / prékey signée / clé de base).
- **Ouverture de session.** La clé portée par un message PreKey doit égaler la clé publiée, ou celle de la liste signée pour un appareil lié (`MessageService.open`). Envoi bloqué si la clé publiée diffère de la clé épinglée (`checkIdentity`).
- **Défense en profondeur.** L'enveloppe externe HPKE est scellée vers la clé **épinglée** : même si une session Signal est détournée, le serveur ne peut pas ouvrir l'enveloppe.
- **Tailles fixes** des enveloppes (256 o à 64 Kio) et remplissage interne.
- **AES-GCM.** Clé neuve par média, nonce aléatoire, AAD = identifiant du contenu. Chiffrement par segments avec nonce XOR index et AAD (index, drapeau « dernier ») : troncature, réordonnancement et extension sont détectés.
- **Shamir GF(256)** correct (générateur 3, polynôme 0x11B), avec engagements par part. Comparaisons en temps constant (`MessageDigest.isEqual`) partout où ça compte. `SecureRandom` partout.
- **Liste d'appareils.** Signée avec séparation de domaine, uid et version signés, anti-retour pour les contacts qui l'ont déjà vue.
- **Liaison d'appareil.** Le secret du QR n'est jamais sur le serveur ; code de confirmation HMAC à 6 chiffres ; réponses scellées.
- **Règles.** Unités étiquetées (pas d'amplification entre fonctionnalités), heure serveur imposée, `exp` borné, compteurs non remis à zéro par suppression, retrait par secret `r`, accusés signés, `limit` sur toutes les listes, aucun accès par groupe de collections.
- **Android.** `allowBackup=false` et exclusions de sauvegarde complètes, `FLAG_SECURE` et `setRecentsScreenshotEnabled(false)`, trafic en clair interdit, autorités de certification système uniquement, aucun composant exporté hormis le lanceur, pas de WebView, notifications génériques `VISIBILITY_SECRET`, pas de journaux ni de presse-papiers, Analytics désactivé, R8 activé.

## 7. Limites de l'audit

- **Pas d'appareil réel, pas d'analyse dynamique.** Ni Frida, ni MobSF, ni interception réseau, ni APK compilé (Gradle non exécuté).
- **Moteur de règles local seulement.** `tests/lib/regles.js` est un interpréteur maison. Les attaques doivent être rejouées sur l'**émulateur officiel** (`npm run test:emulateur`). Point à confirmer en priorité : que `int("00")` donne bien 0 en production (X01) et que les cycles suppression/recréation se comportent pareil (X11, X12, X13).
- **Console Firebase invisible.** Imposition d'App Check, fournisseurs Auth, TTL réellement déployés, alertes budgétaires.
- **Bibliothèques non auditées.** Code de libsignal et libwebrtc, et applicabilité réelle des CVE citées.
- **Interface et modules non revus.** Interface (fuites visuelles), modules `puzzle` et `lex`, scripts de modération Python.
- **Durée limitée** ; un audit humain reste nécessaire (section 8).

## 8. Suite recommandée : audits humains et programmes

| Option | Pour quoi | Ordre de coût (indicatif, à confirmer par devis) |
|---|---|---|
| **Cure53** (DE) ([cure53.de](https://cure53.de/)) | Audit applicatif et cryptographique de messageries et d'outils de chiffrement, rapports publics | Revue de quelques semaines : de l'ordre de 20 000 à 60 000 € |
| **Trail of Bits** (US) ([cryptographie](https://trailofbits.com/services/cryptography/)) | Revue de protocole et de cryptographie appliquée | Haut de gamme, souvent plus de 50 000 € |
| **NCC Group** (cryptographie appliquée) | Protocole et implémentation | Comparable |
| **Kudelski Security** (CH), **X41 D-Sec** (DE) | Ont déjà audité des messageries (par exemple Wire) | Comparable |
| **Quarkslab**, **Synacktiv** (FR) | Android (rétro-ingénierie, stockage, Keystore), francophones, habitués aux évaluations ANSSI (CSPN) | Pentest mobile et cloud : 15 000 à 50 000 € et plus |
| **Symbolic Software** ([symbolic.software](https://www.symbolic.software/chat)) | Revue cryptographique ciblée (Shamir, HPKE, chiffrement par segments) | Sur devis, périmètre court |
| **7ASecurity**, **Radically Open Security** | Mobile et cloud ; ROS est à but non lucratif | Le guide 7ASecurity 2026 indique 15 000 à 30 000 € pour un pentest manuel standard, plus de 50 000 € pour une appli mobile complexe avec cloud ([7ASecurity](https://7asecurity.com/blog/2026/04/the-2026-guide-to-penetration-testing-pricing-and-scoping/)) |
| **OTF Security Lab** (ex Red Team Lab) ([Open Technology Fund](https://docs.opentech.fund/otf-application-guidebook/our-labs/security-lab)), **NLnet / NGI**, **OSTIF** | Audits **financés** (Cure53, ROS, Trail of Bits…) pour les logiciels libres de protection de la vie privée. Tessera est sous AGPL, donc potentiellement éligible | Gratuit pour le projet, sur candidature |
| **YesWeHack** (FR), **Intigriti** (BE), **HackerOne** | Programme de *bug bounty*, à lancer **après** correction des constats Critique et Élevée, d'abord en privé | Abonnement à la plateforme plus primes (budget initial de quelques milliers d'euros) |
| **CSPN (ANSSI)** | Certification française (comme Olvid) | Plusieurs dizaines de milliers d'euros plus délai ; à envisager plus tard |

Ordre conseillé :
1. Corriger AUD-01 à AUD-05.
2. Rejouer la batterie sur l'émulateur officiel.
3. Candidater auprès de l'OTF ou de NLnet pour un audit financé, ou commander un audit Android plus Firebase (environ 2 à 3 semaines-personne), puis un audit cryptographique du protocole maison (Cercles, appareils, expéditeur scellé).
4. Lancer un bug bounty privé.

---

### Annexe : fichiers de l'audit

- `/home/claude/audit/firebase/` : copie des règles et de la batterie.
- `/home/claude/audit/firebase/tests/attaques-audit.test.js` : 21 nouvelles attaques (X01 à X21). Les 21 réussissent contre les règles actuelles, donc les 21 tests sont en échec.
- Lancer : `cd /home/claude/audit/firebase && npm test` (résultat : 210 tests, 189 réussis, 21 en échec).

---

## Suivi des corrections serveur (branche `feat/fix-serveur`, 23/12/2026)

Contexte nouveau depuis l'audit : le projet est passé en **Blaze** (budget 1 €/mois, coupure automatique de la facturation par `tools/coupure-facturation`). TTL et Cloud Functions deviennent possibles ; les fonctions ne peuvent pas être déployées depuis le bac à sable (pas d'identifiants GCP) : elles sont écrites dans `functions/` avec un script pour Cloud Shell. Les corrections côté appli (AUD-03, AUD-04, AUD-08…) sont traitées en parallèle sur `feat/fix-client` ; ici, le client n'est modifié que pour suivre les nouvelles règles.

**Résultat mesurable** : `cd firebase && npm test` → 225/225 (moteur local) ; `npm run mutations` → 158/158 ; CI « Règles Firebase — attaques » (moteur local + émulateur officiel) et « Build APK » sur la branche. Des 21 attaques X01-X21 : **18 refusées**, **3 résiduelles** (X16, X17, X21) dont les tests vérifient désormais les bornes garanties. 15 tests de garde-fous ajoutés (`tests/attaques-fixserveur.test.js`, CS01-CS15) et 61 mutations (4 mutants équivalents écartés et justifiés).

### Statut par constat

| Constat | Statut | Ce qui a été fait |
|---|---|---|
| AUD-01 (critique) | **Corrigé pour les écritures et les lectures par des tiers ; résiduel R1 pour les relectures légitimes** | Unité de quota exigée sur toute écriture répétable : `users` (création et pseudo, `h:`), `keys` (`y:`), `keys/*/dev/*` (`y:<uid>/<d>`), `mail` (`a:`), `devs` (`l:`), `links` (`L:`), `circles` (toutes transitions, `i:`), départ de coffre (`e:`), ajout de lecteur (`R:`). L'étiquette `rate.m` ne s'efface qu'une fois ; `unite()` n'accepte plus une « nouvelle fenêtre » qui n'a pas été réécrite dans le lot (une écriture au même instant que la création du compteur passait gratuitement). Pièces jointes : lecteurs déclarés `r` = SHA-256(uid + "/" + bid) (1 à 12), en-tête lisible par le propriétaire seul, morceaux par lui et ses lecteurs (X03, X18). Prékeys : `get` au titulaire seul (X06). Toutes les listes ont déjà une `limit`. |
| AUD-02 (élevée) | **Corrigé côté serveur (retour arrière) ; parade documentée pour la session** | Plancher `devv/{uid}.v` : jamais supprimé, ne recule jamais, toujours égal à la liste ; `devs` recréé en v = plancher + 1 seulement ; supprimer `devs` exige que le plancher retienne sa version (X13). Le client part de max(liste, plancher) ; son plancher épinglé par contact (`DeviceList.verify`, `known.v`) est inchangé et suffit désormais aussi pour un nouveau contact, puisque le serveur ne sert plus de liste rejouée. Session d'un appareil révoqué : fonction appelable `revoquerSessions` (`functions/src/index.js`, App Check imposé, connexion de moins de 5 min, `revokeRefreshTokens`), à déployer avec `functions/deployer-cloud-shell.sh` ; bouton à brancher dans l'appli (non fait ici). Pour un compte e-mail, changer le mot de passe a le même effet. |
| AUD-05 (moyenne) | **Corrigé** | L'autorisation consommée contient `mh` = SHA-256(mid), jamais `mid` (X07) ; le bénéficiaire ne peut plus y inscrire `mid` (X08). Client : `consumeGrant`, `sendForwarded`, `fetchGrant` (`ServerGrant.mh`), `ShareService.onForward`. |
| AUD-06 (moyenne) | **Corrigé** | Coffre : créateur `o` obligatoire, `sansDoublon(m)` (X15), contenu immuable (X10), suppression par le créateur seul (X09) avec pierre tombale `vtomb/{vid}` posée dans le même lot ; création refusée si la pierre tombale existe (X11). Départ volontaire payant, interdit au créateur. |
| AUD-07 (moyenne) | **Corrigé** | Liste des messages de Cercle : la requête doit prouver `at > maintenant - 24 h` (X19 ; le client borne à 23 h 45, marge d'horloge). Parts : lisibles et listables seulement si `at` ≥ création de l'ouverture courante (X12), `exp` = celui de l'ouverture. `links` : `exp` obligatoire (9-10 min). TTL déclaré dans `firestore.indexes.json` (X20). La purge client des messages de Cercle est remplacée par le TTL. |
| AUD-11 (faible) | **Corrigé** | Indice de morceau `^(0\|[1-9][0-9]?)$` (X01). |
| AUD-15 (faible) | **Partiel** | En-tête de pièce jointe au propriétaire seul (X18), prékeys non lisibles une à une (X06), plancher de version illisible par autrui. Liste et paquets d'appareils toujours lisibles (X16, X17) : **résiduel**. |
| AUD-18 (info) | **Corrigé** | Retrait : `env` doit être des octets vides (X14), boîte principale et copies d'appareil. |
| AUD-19 (info) | **Résiduel accepté** | Voir X21 ci-dessous. |

### Politiques TTL à créer (console Firebase → Firestore → TTL)

Toutes sur le champ **`exp`** (groupe de collections) : `items`, `blobs`, `c`, `grants`, `msgs`, `d2`, `d3`, `d4`, `d5`, `opens`, `parts`, `links`. Les sept dernières sont nouvelles ou rendues effectives par cette branche (`parts` et `links` reçoivent leur champ `exp`).

### Résiduels (honnêtes)

- **R1 (AUD-01, lectures légitimes répétées)** : un lecteur déclaré, ou le propriétaire, peut relire ses morceaux en boucle ; les règles ne comptent pas les lectures et une passerelle de téléchargement (Cloud Run) réécrirait tout le transport. Atténuation : **App Check à imposer** (Firestore, Authentication, Cloud Functions), budget 1 € avec coupure automatique. Attention : la coupure arrête tout le projet ; une rafale de lectures devient donc une panne jusqu'à réactivation manuelle de la facturation, au lieu d'une panne jusqu'au mois suivant. Comptes multiples (Sybil) : même parade.
- **R2 (AUD-01, prékeys du titulaire)** : le titulaire peut supprimer et recréer ses prékeys (au plus 2 000 documents) sans unité ; une unité par document casserait la publication de 200 prékeys à l'inscription, et une unité par lot ne borne rien. Boucle d'écritures bornée seulement par App Check et le budget.
- **R3 (AUD-02, session)** : jusqu'au déploiement de `revoquerSessions` et au branchement du bouton, un appareil révoqué d'un compte Google garde sa session. Les jetons d'identité déjà émis restent valides au plus 1 h après la révocation.
- **X16, X17 (AUD-15)** : chaque contact doit lire la liste signée et les paquets des appareils liés pour chiffrer vers eux ; les règles ne connaissent pas les contacts (le graphe social n'est pas stocké en clair) et un chemin-capacité dérivé de la clé d'accès casserait à chaque rotation. Ce qui est exposé : nombre d'appareils et dates d'ajout (dans la liste signée), clés publiques.
- **X21 (AUD-19)** : l'invité doit voir qui est dans le Cercle pour consentir. Il ne lit ni ne liste aucun message, ne peut faire entrer personne, et perd l'accès s'il décline.
- **Moteur local** : les listes contraintes (`where`) sont simulées sur le document « pire cas » ; l'émulateur officiel de la CI fait foi.

### Changements du client (adaptation aux règles, ajouts localisés)

`transport/Transport.kt` (`uploadBlob(…, readers)`, `addBlobReader`), `transport/Schema.kt` (étiquettes, empreintes), `transport/LocalDemoTransport.kt`, `transport/firebase/FirebaseTransport.kt`, `FirebaseDeviceTransport.kt`, `FirebaseCircleBackend.kt`, `messaging/MessageService.kt` et `Messenger.kt` (destinataire passé comme lecteur), `circles/ChallengeService.kt`, `circles/ShareService.kt` (`mh`, ajout du destinataire final comme lecteur), `circles/CircleBackend.kt` (`ServerGrant.mh`), `devices/DeviceTransport.kt` et `DeviceManager.kt` (plancher de version). Conséquence visible : seul le créateur d'un coffre peut le supprimer.

**À faire par le coordinateur** : republier `firebase/firestore.rules` dans la console (avec l'APK correspondant : l'ancien client est refusé sur les écritures désormais payantes), créer les 12 politiques TTL, imposer App Check, déployer `functions/` depuis Cloud Shell.

## Suivi des corrections côté appli (branche `feat/fix-client`, 23/12/2026)

Les règles Firestore sont corrigées à part (branche `feat/fix-serveur`). Ici : code Kotlin, outils de modération, documentation (`docs/SECURITE.md` § 2.3, 2.4, 11, 14, 15 ; `docs/MODERATION.md` § 6). Tests JVM ajoutés : `CircleRosterTest`, `PinLockoutTest`, `QuarantineTest`, `FrankingTest` ; Python : `tools/moderation/test_franking.py`.

| ID | Statut côté appli | Correction |
|---|---|---|
| AUD-03 | **Corrigé** | Composition signée par le responsable (`circles/CircleRoster.kt`) : liste versionnée membres + invités avec la clé d'identité de chacun, signature XEdDSA vérifiée avec la clé épinglée du responsable, plancher de version anti-rejeu, même version = même contenu. Obligatoire dans l'invitation, jointe à chaque message. Fantôme du serveur : emplacement aléatoire, alerte, ses messages refusés. Clés des non-contacts prises dans la liste signée (plus jamais au serveur), « non vérifié » + « Vérifier ce membre ». Coffres refusés si un membre n'est pas signé. Aucune règle à changer. |
| AUD-04 | **Corrigé** | Attente sur `SystemClock.elapsedRealtime()` + compteur persistant chiffré, essai et attente enregistrés avant la vérification, redémarrage = attente complète ; effacement facultatif après 15 échecs. Coffre local à deux couches : clé de données enveloppée par le code (PBKDF2 + HMAC Keystore non exportable, `setUnlockedDeviceRequired`) et par une clé biométrique `setUserAuthenticationRequired` invalidée à l'ajout d'empreinte. Magasins sensibles illisibles sans le code. Migration des installations existantes. |
| AUD-08 | **Corrigé** | Quarantaine chiffrée (`messaging/Quarantine.kt`) : rien de ce qu'une clé non acceptée a signé n'est affiché ni traité (types extension compris) ; rejeu à l'acceptation pour la seule clé acceptée ; bandeau avec le nombre retenu. Partage : « auteur non vérifié » quand la clé vient du serveur. |
| AUD-09 | **Corrigé (risque résiduel)** | `io.getstream:stream-webrtc-android` 1.3.10 (base m125, pas de version plus récente) remplacé par `ch.threema:webrtc-android` 149.0.0 (m149, compilation maintenue par Threema). Encore en retard sur Chrome 150-151 : surface limitée aux contacts après acceptation, réglage « toujours relayer », suivre les versions Threema. |
| AUD-10 | **Corrigé (limites documentées)** | Engagement d'expéditeur (`moderation/Franking.kt`) : fk + signature XEdDSA de l'expéditeur sur HMAC(fk, empreinte du contenu), expéditeur, destinataire, id, date ; vérifié à la réception, joint aux preuves, vérifié hors ligne par `ouvrir_signalement.py`. Restent déclaratifs : vidéos, transferts, appareils liés du contact, anciens messages. Contrepartie : non-répudiation envers le destinataire. |
| AUD-13 | **Corrigé** | Toute tâche release échoue sans keystore. |
| AUD-16 | **Corrigé** | `BiometricPrompt.CryptoObject` : la biométrie déchiffre réellement la clé du coffre local. |
| AUD-17 | **Corrigé** | Réglage « Appels : toujours relayer » (`IceTransportsType.RELAY`) quand un TURN existe. |
| AUD-21 | **Atténué** | Une prékey encore en attente n'est jamais remplacée (identifiant sauté). |
| AUD-22 | Déjà conforme | Contact par @pseudo « non vérifié » jusqu'à la comparaison des numéros (action sur la fiche). |
| AUD-02 | Non traité ici | Correction côté règles (compteur de version non supprimable). Contrôle client « liste plus ancienne que `ikAt` » non fait : `ikAt` n'est pas exposé par le transport. |
| AUD-05 | Dépend des règles | Si `grants` passe de `mid` à `mh = sha256(mid)` : adapter `FirebaseCircleBackend.sendForwarded` / `fetchGrant` et `ShareService.onForward` (comparer `sha256(item.id)`). |
| AUD-12 | Non traité | Identifiants TURN éphémères : exige une fonction serveur (REST TURN HMAC) ; à défaut, quotas sur le serveur TURN. |
| AUD-14 | Non traité | Une clé d'accès par contact exige un changement du modèle `mail/{uid}.akh` dans les règles. |
| AUD-15 | Non traité | Retirer `o` de l'en-tête de blob (`oh = sha256(uid ‖ sel)`) et arrondir `at`/`ikAt` exigent des règles nouvelles ; le client suivra. |
| AUD-20, AUD-23 | Documenté | Limites inchangées, décrites dans `docs/SECURITE.md`. |
| AUD-01, 06, 07, 11, 18, 19 | Règles | Branche `feat/fix-serveur`. Attention : si les mises à jour exigent `unite()` (AUD-01) ou si les `list` exigent `at` récent (AUD-07), les écritures et requêtes de `FirebaseTransport` / `FirebaseCircleBackend` / `FirebaseDeviceTransport` devront être adaptées dans la même livraison. |

## Intégration des deux suivis (branche `feat/integration-audit`, 23/12/2026)

`feat/fix-serveur` + `feat/fix-client` + `main` fusionnées. Les lignes « Dépend des règles » / « Règles » du suivi côté appli sont **soldées** par le suivi serveur :

- **AUD-05** : `ShareService.onForward` compare `mh` = SHA-256(mid) (`Schema.grantMessageHash`) ; `consumeGrant` et `sendForwarded` écrivent `mh`, jamais `mid`.
- **AUD-01** : toutes les écritures répétables de `FirebaseTransport`, `FirebaseDeviceTransport` et `FirebaseCircleBackend` paient leur unité dans le même lot (`withQuota`) ; `feat/fix-client` n'ajoute aucune écriture serveur (composition signée, engagement d'expéditeur et quarantaine voyagent dans les enveloppes chiffrées).
- **AUD-03 × règles des Cercles** : la composition signée ne change aucune transition serveur ; invitations, acceptations, départs, exclusions et passations passent par les transitions payantes existantes ; un membre fantôme reçoit un emplacement aléatoire, ce qui garde `r == membres` et `env.size() == s × r.size()`. La composition jointe (< 2 Kio pour 8 personnes) tient dans les paliers d'emplacement (256 o à 64 Kio, choisis à l'envoi).
- **AUD-07** : écoute des messages de Cercle bornée (`at > maintenant - 23 h 45`), parts bornées à l'ouverture courante ; boîtes `items` et `dmail` limitées à 200 comme l'exigent les règles.
- **AUD-01 lectures** : chaque pièce jointe (photo, vocal, fichier, vidéo, défi) déclare le destinataire comme lecteur ; les appareils liés partagent l'uid de leur compte, donc sont couverts ; aucun média n'est envoyé dans un Cercle ; un partage consenti ajoute le destinataire final (`addBlobReader`, payant).

Numérotation : `docs/SECURITE.md` § 15 = corrections serveur, § 16 = corrections côté appli.
