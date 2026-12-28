# Luzelle — protocole de sécurité

> Version 2 des règles (après 3 tours d'attaques). Fichiers : `firebase/firestore.rules`, `firebase/storage.rules`, `firebase/firestore.indexes.json`, batterie d'attaques `firebase/tests/attaques.test.js`. Le compte rendu des attaques est dans `docs/ATTAQUES.md`.

## 0. En une page

- **Le serveur est aveugle.** Firebase ne reçoit que des enveloppes chiffrées de bout en bout, de tailles fixes, sans champ « expéditeur ». Aucun texte, aucune image, aucun son en clair ne quitte le téléphone.
- **Chiffrement** : protocole Signal via `libsignal` (PQXDH avec Kyber, puis Double Ratchet). Clés privées uniquement dans le téléphone (Android Keystore, StrongBox si présent).
- **Tout disparaît en 24 h** : règles qui refusent la lecture après 24 h, suppression physique par les téléphones propriétaires (le forfait Spark n'autorise pas le TTL), effacement local programmé.
- **Le serveur fait respecter les règles métier sans Cloud Functions** : délais (horloge serveur `request.time`), retrait en 5 min, autorisations de partage à usage unique, quotas anti-spam, pseudos uniques. Tout est écrit dans les règles de sécurité et a été attaqué (111 tests ; 35 affaiblissements volontaires des règles, tous détectés).
- **Forfait Spark (gratuit)** : pas de Cloud Functions, pas de Cloud Storage (fermé aux projets Spark depuis le 3 février 2026), pas d'envoi de notifications depuis un serveur. Les pièces jointes passent donc par Firestore, découpées en morceaux chiffrés de 256 Kio.
- **Limites dites franchement** (§ 11) : Google voit qui se connecte et quand ; les quotas Spark du projet peuvent être épuisés par une armée de faux comptes ; un destinataire malveillant peut toujours photographier son écran avec un autre appareil.

---

## 1. Modèle de menace

| Adversaire | Ce qu'il peut faire | Ce qu'on protège | Parade principale | Limite honnête |
|---|---|---|---|---|
| **Serveur curieux** (employé, fuite de base, injonction) | Lire toute la base, les journaux | Contenu, graphe social | Chiffrement de bout en bout, enveloppe scellée sans expéditeur, padding, lecture refusée après 24 h et purge, réglages de boîte privés | Il voit les uid qui écrivent, l'heure, les tailles par palier, la boîte de destination (§ 9) |
| **Serveur compromis** (écrit dans la base, contourne les règles) | Remplacer des clés publiques, rejouer, supprimer, retarder | Authenticité, confidentialité | Numéros de sécurité / QR en face à face, alerte de changement de clé, Double Ratchet (rejeu et réordonnancement détectés par le client), signatures | Déni de service (supprimer ou retenir des messages) impossible à empêcher |
| **Voleur de téléphone** (déverrouillé ou non) | Accès physique, extraction | Messages, clés | Code 6+ chiffres + biométrie, Keystore/StrongBox, base SQLCipher, verrouillage automatique, effacement après 10 échecs, rien ne dure plus de 24 h | Téléphone rooté avec exploit matériel : protection au mieux |
| **Réseau espion** (Wi-Fi public, opérateur, État) | Écouter, modifier, bloquer | Contenu, métadonnées | TLS 1.2+ uniquement (pas de trafic en clair), autorités du système seulement, tout est déjà chiffré de bout en bout | Il voit qu'on parle à Firebase, et le volume |
| **Contact malveillant** | Recevoir légitimement, harceler, inonder, garder des preuves | Ses autres contacts, le respect du « 24 h » | FLAG_SECURE, blocage capture audio, partage interne seulement avec autorisation signée, blocage = rotation de la clé d'accès, quotas, signalement | Photo de l'écran avec un 2e appareil ; il peut refuser le retrait d'un message qu'il a ouvert hors ligne |
| **APK repackagé** (appli modifiée) | Ignorer les règles côté client, appeler l'API directement | Intégrité du service | App Check (Play Integrity) obligatoire côté console ; TOUTE règle importante est vérifiée par le serveur, jamais seulement par l'appli | Un client modifié sur un appareil certifié peut passer Play Integrity ; il reste limité par les règles serveur |
| **Ancien appareil** (perdu, revendu) | Clés encore présentes | Sessions | Liaison multi-appareils par QR (§ 13), révocation depuis le Bouclier (liste signée sans lui : plus aucune copie chiffrée pour lui, il s'efface), nouvelle clé d'identité visible des contacts, 24 h max de contenu | Un appareil non révoqué et non verrouillé reste un risque ; sa session Firebase reste valide jusqu'au changement de mot de passe |
| **Appareil fantôme** (serveur, voleur du mot de passe) | Ajouter un « appareil » au compte pour recevoir une copie des messages | Confidentialité | Liste d'appareils **signée par l'appareil principal**, vérifiée par chaque expéditeur avec la clé épinglée ; version anti-retour ; alerte sur tous les appareils (§ 13) | Le voleur peut **effacer** ou casser la liste (déni de service : les messages ne vont plus qu'au téléphone principal) |
| **Mineur** | Âge déclaratif | Mineurs de moins de 15 ans ; photos de soi pour les 15-17 ans | Déclaration 15+ exigée par les règles (`age15`), défi « photo de soi » réservé aux 18+ côté client, signalement « mineur », pas d'annuaire ni de recherche | Aucune vérification d'identité (pas de pièce d'identité) : c'est déclaratif |
| **Harceleur** (inconnu ou ex-contact) | Recréer des comptes, deviner des pseudos | Tranquillité, localisation | Pas de numéro de téléphone, pas de carnet d'adresses, pseudo exact seulement (pas de liste), demandes de contact bornées (quota), blocage = rotation de la clé d'accès, signalement | Créer beaucoup de comptes avec des e-mails jetables reste possible (§ 11) |

---

## 2. Identité et clés

### 2.1 Paquet public (Firestore `keys/{uid}`)

Généré sur le téléphone à la première connexion, avec `libsignal` :

| Champ | Contenu | Taille vérifiée par les règles |
|---|---|---|
| `ik` | Clé d'identité publique Curve25519 (préfixe de type inclus) | 33 octets |
| `ikAt` | Date serveur de la dernière **mise en place** de la clé d'identité | `== request.time` à chaque changement |
| `spk`, `spkId`, `spkSig` | Prékey signée X25519 et sa signature XEdDSA par `ik` | 33 / entier / 64 octets |
| `pq`, `pqId`, `pqSig` | Prékey Kyber-1024 « de dernier recours », signée par `ik` | 1568 ou 1569 / entier / 64 |
| `reg` | Identifiant d'enregistrement libsignal | 1 à 16380 |

Prékeys à usage unique : `keys/{uid}/otpk/{kid}` (X25519, 33 octets) et `keys/{uid}/otpq/{kid}` (Kyber, signées). `kid` va de 0 à 999 : un utilisateur ne peut jamais en stocker plus de 1000 de chaque sorte. Le téléphone en dépose 100 et recomplète sous 20.

**Consommer une prékey = la supprimer**, et cela coûte une unité de quota au demandeur (§ 7.3) : impossible de vider le stock de quelqu'un en masse. Si le stock est vide, PQXDH utilise la prékey signée et la prékey Kyber de dernier recours (sécurité un peu moindre pour le premier message seulement).

### 2.2 Établissement de session

1. Alice cherche `@bob` (lecture unitaire `handles/bob` → uid) ou scanne son QR (uid + empreinte de `ik`).
2. Elle lit `keys/{uid}`, prend une `otpk` et une `otpq` (liste limitée à 1 document, puis suppression contre une unité).
3. **PQXDH** (X25519 + Kyber-1024) → secret partagé → **Double Ratchet** (nouvelle clé par message, confidentialité persistante et auto-réparation). Si la version de `libsignal` embarquée fournit le ratchet post-quantique (SPQR, « triple ratchet »), on l'active.
4. La clé d'accès à la boîte de Bob (§ 3.4) lui est remise par Bob dans le premier message chiffré, après acceptation de la demande.

### 2.3 Vérification et alerte

- **Numéro de sécurité** : 60 chiffres (format Signal, dérivé des deux `ik` et des uid) et **QR à scanner en face à face**. Un contact vérifié porte un sceau or.
- **Épinglage** (TOFU) : le téléphone mémorise l'`ik` de chaque contact. Si `keys/{uid}.ik` change, les règles imposent que `ikAt` soit l'heure du serveur : le changement est **daté et visible**. L'appli affiche « La clé de sécurité de @bob a changé » (triangle d'alerte), bloque l'envoi jusqu'à confirmation, et retire le sceau « vérifié ».
- Personne d'autre que le titulaire du compte ne peut écrire `keys/{uid}` (attaques A12, A13, A16).
- **Quarantaine (AUD-08, `messaging/Quarantine.kt`)** : un message (texte, média, contrôle, Cercle, défi, partage) signé par une clé différente de la clé épinglée n'est **ni affiché ni traité**. Il est retiré du serveur et mis de côté, chiffré dans le coffre local (couche 2), au plus 200 par contact, 24 h au plus. Le bandeau « clé changée » indique le nombre de messages retenus. À l'acceptation de la nouvelle clé, seuls les éléments signés par **cette** clé sont rejoués, dans l'ordre ; les autres sont détruits, comme tout le lot en cas de blocage. Les signaux d'appel ne sont jamais retenus.
- Partage avec consentement : si l'auteur n'est pas un contact à la clé épinglée, sa clé vient du serveur et l'appli affiche « auteur non vérifié » au lieu de « signature vérifiée ».

### 2.4 Stockage sur le téléphone (mis à jour après l'audit, AUD-04 et AUD-16)

Deux couches de chiffrement (`security/EncryptedFileStore.kt`, `security/VaultKeys.kt`, `security/KeystoreVault.kt`) :

| Secret | Où | Protection |
|---|---|---|
| Clé maîtresse de couche 1 (AES-256-GCM) | Android Keystore, StrongBox si disponible (repli TEE) | Non exportable, **sans** authentification : elle sert aussi aux tâches de fond (notifications, purge serveur), qui tournent téléphone verrouillé |
| Clé du coffre local DK (AES-256, couche 2) | Jamais en clair sur le disque | Enveloppée (1) par le **code** : KEK = HMAC-SHA256 par une clé Keystore non exportable (« poivre », `setUnlockedDeviceRequired(true)` si un verrouillage d'écran existe) de PBKDF2-HMAC-SHA256(code, sel, 120 000 itérations) ; (2) par une clé **biométrique** Keystore `setUserAuthenticationRequired(true)` à chaque usage (biométrie classe 3), `setInvalidatedByBiometricEnrollment(true)` |
| Clés libsignal, contacts et messages, Cercles, clé d'accès de boîte, quarantaine | Fichiers `noBackupFilesDir/secure/*.bin` | Couche 2 (DK) **à l'intérieur** de la couche 1 : illisibles sans le code, même avec une copie des fichiers ou une exécution de code sous l'uid de l'appli tant que le code n'a pas été saisi depuis le lancement |
| Réglages, compte, registre de purge, état des notifications, compteur d'échecs du code | Fichiers chiffrés | Couche 1 seulement (rien de secret ; nécessaires en arrière-plan) |
| Code Luzelle (6 chiffres minimum) | Jamais stocké | Il **ouvre** DK : un code faux échoue au déchiffrement (étiquette GCM). Pas d'empreinte à attaquer hors ligne ; chaque essai passe par le Keystore **de ce téléphone** |

- **Biométrie liée à une clé** (`BiometricGate`, `BiometricPrompt.CryptoObject`) : la réussite n'est acceptée que si la clé matérielle a réellement déchiffré l'enveloppe biométrique de DK (ou, au premier usage, l'a chiffrée). Un « succès » injecté par instrumentation ne déchiffre rien. Ajout d'une empreinte ou d'un visage : la clé est invalidée par Android, l'enveloppe est effacée et la biométrie est réinscrite après le code. Le déverrouillage reste **double** (biométrie ET code) ; la biométrie passée avant le code doit avoir ouvert la même DK.
- **Attente après des codes faux** (`PinLockout`) : 5 essais libres puis 30 s, doublée à chaque échec, plafond 32 min. Mesurée avec `SystemClock.elapsedRealtime()` (changer l'heure ne sert à rien) ; compteur persistant chiffré ; l'essai et son attente sont enregistrés **avant** la vérification (tuer l'appli ne fait rien gagner) ; un redémarrage (`Settings.Global.BOOT_COUNT` différent) fait recommencer l'attente en entier. **Effacement facultatif** après 15 codes faux d'affilée (réglage « Effacement après 15 codes faux », désactivé par défaut).
- **Migration** des installations antérieures : l'ancienne empreinte PBKDF2 est vérifiée une dernière fois au premier déverrouillage, DK est créée et chaque magasin sensible est réécrit en couche 2 ; un marqueur interdit ensuite de relire l'ancien format (pas de retour arrière). Une migration interrompue est terminée au déverrouillage suivant.
- **DK en mémoire** tant que le processus vit (envois, appel et synchronisation en arrière-plan en ont besoin) ; l'arrêt du processus ou un redémarrage l'efface. Conséquence : après un redémarrage de l'appli, les tâches de fond ne lisent plus les messages locaux ; la purge locale des 24 h est faite au déverrouillage suivant (contenus illisibles entre-temps).

Pourquoi le poivre Keystore : 6 chiffres = 1 million de possibilités, cassable hors ligne si l'on n'a que le code. Avec le HMAC Keystore, l'enveloppe ne peut être testée **que sur ce téléphone**, au rythme de l'appli et du matériel.

Pas de sauvegarde **Android** (la sauvegarde chiffrée des contacts, facultative, est décrite au § 21) : `android:allowBackup="false"`, `android:fullBackupContent="false"`, `dataExtractionRules` excluant tout ; changer de téléphone = nouvelle clé d'identité (et alerte chez les contacts) ou liaison par QR depuis l'ancien appareil.

---

## 3. Format d'un message scellé

### 3.1 Les couches, de l'intérieur vers l'extérieur

```
Contenu clair (CBOR)            : type, corps (texte | image | vocal | fichier | défi puzzle),
                                  mode de lecture (Murmure|Souffle|Éclair), identifiant interne,
                                  horodatage de l'auteur, rh (empreinte du secret de retrait),
                                  références de pièce jointe (bid + clé AES + empreinte SHA-256)
  ↓ remplissage ISO 7816-4 (0x80 puis zéros) jusqu'au palier visé
Chiffrement Double Ratchet      : libsignal SessionCipher (AES-256-CBC + HMAC-SHA256 interne,
                                  compteur et chaîne de messages → rejeu et ordre contrôlés)
  ↓
Enveloppe scellée (« sealed sender » sans certificat serveur) :
  eph = X25519 éphémère ; k = HKDF-SHA256(ECDH(eph, ik_destinataire), "tessera-sceau-v1")
  env = version(1) ‖ eph_pub(32) ‖ AES-256-GCM_k( uid_expéditeur ‖ ik_expéditeur ‖ message Signal )
  ↓ ajustement : le remplissage intérieur est calculé pour que |env| tombe EXACTEMENT sur un palier
env ∈ {256, 1024, 4096, 16 384, 65 536} octets      ← vérifié par les règles (A24)
```

Le destinataire ouvre l'enveloppe, lit l'identité de l'expéditeur, puis **prouve** cette identité en déchiffrant le message Signal dans la session liée à cette `ik` (une fausse identité ne déchiffre rien). Le serveur Signal signe d'habitude un « certificat d'expéditeur » ; sans serveur à nous, la confiance vient des numéros de sécurité.

### 3.2 Document Firestore `mail/{destinataire}/items/{mid}`

| Champ | Rôle | Règle |
|---|---|---|
| `mid` (identifiant) | Aléatoire, 128 bits en base64url : **capacité** de lecture pour l'expéditeur | 22 à 40 caractères `[A-Za-z0-9_-]` (A39) |
| `env` | Enveloppe scellée | octets, palier exact (A24, A25) |
| `ak` | Clé d'accès à la boîte (§ 3.4) | 32 octets, `SHA-256(ak) == akh` de la boîte (A20) |
| `rh` | `SHA-256(r)`, r = secret de retrait connu du seul expéditeur | 32 octets |
| `at` | Heure d'envoi | **`== request.time`** (horloge serveur, A22) |
| `exp` | Date d'expiration (TTL si Blaze ; sinon repère de purge client) | entre +23 h et +24 h de l'heure serveur (A23) |
| `st` | État : `s` scellé, `o` ouvert, `r` retrait demandé, `x` retiré, `n` retrait refusé | création en `s` uniquement |
| `g` (optionnel) | Autorisation de partage consommée (transfert) | § 4.2 |
| `rr`, `ack` | Secret de retrait révélé ; accusé signé du destinataire | § 4.1 |

**Aucun champ expéditeur.** Ajouter `from` ou tout autre champ est refusé (A21).

### 3.3 Expiration et durée de lecture

- 24 h après `at` : lecture refusée par les règles (A33), suppression par le destinataire (requête sur `at`, § 5), effacement local par une tâche WorkManager et à chaque ouverture de l'appli.
- La durée de lecture (Murmure 30 s, Souffle 60 s, Éclair 1 vue) est **dans** le contenu chiffré : le serveur ne la connaît pas.

### 3.4 Clé d'accès (anti-spam, anti-inconnus, blocage)

Chaque utilisateur tire une clé d'accès `ak` (32 octets) et publie seulement `akh = SHA-256(ak)` dans `mail/{uid}`. Il remet `ak` à ses contacts **dans un message chiffré**. Sans `ak`, impossible de déposer un message (A20). **Bloquer** quelqu'un = tirer une nouvelle `ak` et la remettre aux autres contacts : le bloqué ne peut plus rien déposer. Une seule `ak` pour tous les contacts : le serveur ne peut pas distinguer les expéditeurs entre eux.

Les **inconnus** passent par `req/{uid}/items/{rid}` (demande de contact : enveloppe de 1 ou 4 Kio, quota, lecture par le seul destinataire).

### 3.5 bis Ajout d'un contact (mis en œuvre dans `messaging/Messenger.kt`)

- **QR en face à face, à usage unique** (§ 19) : `TESSERA2|uid|pseudo|ik|emplacement|jeton` (`messaging/ContactQr.kt`). Le téléphone qui scanne compare `ik` à `keys/{uid}.ik` (refus si différent), épingle la clé, marque le contact **vérifié** (« Vu en vrai ») et dépose une demande scellée qui prouve le jeton et le consomme dans le même lot. Le QR ne porte plus la clé d'accès `ak` : elle n'est remise qu'à l'acceptation, scellée. Les anciens QR `TESSERA1` sont refusés (« QR périmé, demandez-en un nouveau »).
- **Par @pseudo** : lecture unitaire `handles/{h}`, puis demande scellée (message d'ouverture Signal, palier 4 Kio) dans `req/{uid}/items` contenant le pseudo et l'`ak` du demandeur. Les règles exigent que le destinataire ait publié ses clés et que le demandeur ait publié les siennes et ouvert sa boîte (attaques A80, A81) ; aucun champ en clair (A82). Le destinataire **authentifie** la demande : clé du message d'ouverture = `keys/{uid}.ik` publiée, pseudo annoncé = `handles/{pseudo}.uid` ; sinon elle est détruite (usurpation). Accepter = déposer son `ak` scellée dans la boîte du demandeur. Contact « non vérifié » : vérification ultérieure par **numéro de sécurité** (60 chiffres, `NumericFingerprintGenerator` de libsignal, 5200 itérations) ou par QR.
- **Clé changée** : à chaque ouverture de conversation et avant chaque envoi, `keys/{uid}.ik` est comparée à la clé épinglée ; un message d'ouverture portant une autre clé n'est accepté que si c'est la clé publiée. Dans les deux cas : alerte (triangle), sceau retiré, **envoi bloqué** jusqu'à confirmation explicite.
- **Spam de demandes** : borné par le quota (60 / 10 min, 600 / 24 h par compte, A85) ; les demandes d'un contact bloqué sont ignorées. Un adversaire disposant de nombreux comptes reste possible (§ 11.1).

### 3.5 Pièces de puzzle et bruit

- Le message reste **chiffré** jusqu'au déverrouillage (code + biométrie si demandé) : aucune image en clair n'existe avant.
- Les pièces verrouillées sont remplies de **bruit dérivé du chiffré** : `graine = HKDF(SHA-256(env), "tessera-bruit")` → générateur pseudo-aléatoire → texture. Le bruit ne contient aucune information sur le clair.
- Au déverrouillage : déchiffrement en mémoire, reconstruction animée (2 à 2,5 s), révélation sous le doigt ; à la fin de la fenêtre, tampons bitmap et texte remis à zéro.
- Vocaux : bruit brouillé par défaut ; le clair n'est joué qu'après déverrouillage, avec `ALLOW_CAPTURE_BY_NONE`.

### 3.6 Pièces jointes (Spark : Firestore)

> **Depuis les corrections de l'audit (§ 15)** : l'en-tête porte aussi `r`, les **lecteurs déclarés** (SHA-256(uid + "/" + bid), 1 à 12). L'en-tête n'est lisible que par son propriétaire ; les morceaux, par lui et par les lecteurs déclarés ; le destinataire déduit `n` du préfixe de longueur du morceau 0. Indice de morceau canonique (`0`…`63`, jamais `00`).

`blobs/{bid}` (propriétaire `o`, nombre de morceaux `n` ≤ 64, `at`, `exp`) et `blobs/{bid}/c/{i}` (morceau `d` d'exactement 262 144 octets). Le fichier est chiffré en AES-256-GCM avec une clé aléatoire, remplie au multiple de 256 Kio, découpée ; la clé, `bid` et l'empreinte voyagent dans le message chiffré. Morceaux immuables (A44), propriétaire seul (A42), bornés (A41, A43), illisibles après 24 h (A40), impossibles à ajouter après expiration (A61). Taille maximale : 16 Mio par pièce jointe.

**Coût d'une pièce jointe (depuis la vidéo)** : l'en-tête coûte 1 unité ET réserve, dans le même lot, ses `n` morceaux dans la fenêtre de volume (`rate.cs`/`rate.cn`, § 7.3) ; les morceaux sont ensuite gratuits. Un morceau ne peut être créé que si l'en-tête existe **après** le lot (`getAfter`), et ne peut être supprimé **qu'avec** son en-tête (`!existsAfter`) : impossible d'effacer puis réécrire un morceau à l'infini sans payer (AV05, AV06, AV11).

### 3.7 Vidéos scellées (`media/VideoPrep.kt`, `media/SealedVideo.kt`, `crypto/SegmentedCipher.kt`)

- **Source** : galerie (sélecteur système) ou caméra de l'appli (CameraX `VideoCapture`, 60 s au plus). L'enregistrement brut et la sortie du transcodage sont des fichiers temporaires du **cache privé** (`cacheDir/vscelle`), effacés de façon sûre (réécriture par des zéros, `fsync`, suppression) dès le chiffrement terminé, en cas d'échec, en quittant l'écran, et au démarrage suivant si l'appli a été tuée. Media3 Transformer n'écrit que dans un fichier : c'est la seule fenêtre où du clair touche le stockage (stockage chiffré par Android, privé à l'appli, quelques secondes).
- **Transcodage** (Media3 Transformer 1.11.2) : H.264 + AAC, petit côté 720 px au plus, coupé à 60 s, débit vidéo 1,8 Mbit/s (repli à 0,9 Mbit/s), 16 Mio au plus. **Aucune métadonnée** recopiée (muxeur `InAppMp4Muxer` avec liste de métadonnées vidée : position GPS, dates, XMP).
- **Chiffrement par segments** : AES-256-GCM, clé neuve par message, segments de 64 Kio authentifiés séparément ; nonce = nonce de base XOR numéro de segment ; AAD = identifiant du contenu ‖ numéro ‖ drapeau « dernier ». La taille du clair est dans le contenu scellé (Signal) : segment altéré, déplacé, ajouté ou tronqué ⇒ refus (tests `SegmentedCipherTest`). Le chiffré passe ensuite par les morceaux de 256 Kio comme les autres pièces jointes.
- **Lecture** : le chiffré est téléchargé en mémoire ; ExoPlayer lit une `DataSource` qui déchiffre **un segment à la fois** (jamais de fichier, jamais de cache disque, jamais le clair entier). L'image-clé (première image) est extraite par `MediaMetadataRetriever` sur une `MediaDataSource` déchiffrant à la volée, puis reconstruite en pièces de puzzle ; la lecture commence quand le puzzle est posé. Révélation sous le doigt : le bruit dérivé du chiffré recouvre la vidéo sauf sous le doigt, filigrane au nom du lecteur. Son : `ALLOW_CAPTURE_BY_NONE`. Fenêtres : Murmure 30 s, Souffle 60 s, Éclair = une lecture complète. Fin de fenêtre, mise en arrière-plan ou sortie de l'écran : lecteur libéré, clé, segment et chiffré remis à zéro.
- **Limite** : les images décodées passent par le décodeur matériel et la surface d'affichage (comme toute vidéo) ; `FLAG_SECURE` empêche leur capture.

---

## 4. Retrait, partage, coffre

### 4.1 Retrait d'un message (5 min, non ouvert)

```
   expéditeur                          serveur (règles)                      destinataire
   envoie st=s, rh=SHA256(r) ───────►  at = heure serveur
                                                                    (s'il ouvre : st=o, seulement
                                                                     si son « lu » est visible)
   « Retirer » (≤ 5 min) : st=r, rr=r, env vidé ──►
                       vérifie : SHA256(rr)==rh · st==s · now < at+5 min
                               · « lu » visible chez le destinataire depuis avant l'envoi
                               · « lu » visible chez l'expéditeur depuis avant l'envoi
                               · contenu effacé sur le serveur dans la même écriture
                                                         ◄────────── le téléphone décide et signe :
                                                                     st=x (détruit partout) ou
                                                                     st=n (déjà ouvert hors ligne)
   vérifie la signature (ik du destinataire) → « Message retiré » ou « Retrait refusé »
```

- **Règle « lu masqué = pas de retrait », appliquée dans les deux sens par le serveur.** Si l'expéditeur masque son « lu », il ne peut pas retirer (réciprocité). Si le destinataire masque son « lu », personne ne peut lui retirer de message : sinon l'échec du retrait trahirait la lecture. Le serveur vérifie `rv == true` et `rvAt <= at` pour les deux boîtes. Rallumer le « lu » juste avant de retirer ne sert à rien (A32), car `rvAt` est daté par le serveur.
- Les réglages de boîte (`rv`, `rvAt`) ne sont lisibles que par leur titulaire (A62) : un refus de retrait ne dit pas pourquoi.
- Quand le « lu » est masqué, l'état `o` est interdit (A63), donc l'expéditeur ne peut rien déduire en relisant le document.
- **Le serveur ne vérifie pas les signatures** (les règles ne savent pas faire de cryptographie à clé publique). La signature `ack` est vérifiée par le téléphone de l'expéditeur.

### 4.2 Partage avec consentement (autorisation signée)

1. Bob veut transmettre un message d'Alice à Carol. Il le demande à Alice (message chiffré).
2. Alice crée `grants/{gid}` : `a` = Alice (forcément l'auteur connecté, A50), `b` = Bob, `c` = Carol, `fp` = SHA-256 du contenu, `sig` = signature XEdDSA d'Alice sur (gid, b, c, fp, exp), `exp` à 10 min au plus, `u = false`.
3. Bob transfère : dans **un même lot**, il marque l'autorisation consommée (`u = true`, `mh` = SHA-256 du `mid` — jamais `mid` lui-même, que l'auteur pourrait sinon lire, audit X07 ; Alice ajoute Carol aux lecteurs déclarés de la pièce jointe en autorisant) et dépose le message chez Carol avec `g = gid`. Les règles exigent : Bob est bien `b` (A47), autorisation pas encore utilisée (A45), non expirée (A48), destinataire = `c` (A46), aucune autre modification (A46). Un transfert marqué sans consommation est refusé (A49).
4. Le téléphone de Carol vérifie la signature d'Alice et l'empreinte avant d'afficher « Partagé avec l'accord de @alice ».

Limite : Bob peut toujours recopier le texte dans un message ordinaire. L'autorisation garantit qu'un contenu présenté comme « d'Alice » l'est vraiment, avec son accord ; elle ne peut pas empêcher la recopie (§ 11).

### 4.3 Coffre de Cercle (Shamir 3 sur 5)

- Clé de coffre aléatoire de 256 bits, partagée en 5 parts (Shamir sur GF(256), seuil 3). Chaque membre reçoit **sa** part dans un message chiffré ; aucune part n'est stockée sur le serveur.
- `vaults/{vid}` contient seulement l'enveloppe chiffrée du coffre, la liste des membres `m` (nécessaire au contrôle d'accès), le seuil `k` et une version `v`.
- Ouvrir le coffre : le demandeur sollicite les autres membres ; chacun **approuve sur son téléphone** et renvoie sa part chiffrée ; le coffre est reconstitué en mémoire puis effacé.
- Règles : lecture par les membres seulement (A52) ; **composition et seuil immuables**. Un membre ne peut ni exclure, ni coopter, ni baisser le seuil (A53, A64, A77). Le départ volontaire est permis (L21). Les versions sont strictement croissantes (A54).
- ~~Limite : un membre peut remplacer l'enveloppe par du contenu illisible.~~ **Corrigé (audit X09-X11, X15, § 15)** : contenu immuable, créateur `o` déclaré, composition sans doublon, suppression par le créateur seul avec pierre tombale `vtomb/{vid}` (pas de recréation au même identifiant), départ volontaire payant.
- **Mise en œuvre réelle (Cercles, ouverture en 10 min, parts scellées, défis, partage entre contacts)** : voir `docs/CERCLES.md`.

---

## 5. Suppression en 24 h (quatre couches)

1. **Règles** : toute lecture d'un message, d'une pièce jointe ou d'un morceau est refusée 24 h après `at` (heure serveur), même si la purge n'a pas encore eu lieu (A33, A40). En option Storage : `resource.timeCreated + 24 h` (A57).
2. **Purge par les clients (pas de TTL)** : le projet est sur le forfait gratuit Spark, qui refuse les politiques TTL (« billing disabled »). Ce sont donc les téléphones qui suppriment physiquement les documents expirés, **seulement ceux dont ils sont propriétaires selon les règles** (`allow delete`), par lots `WriteBatch` de 500 au plus (`FirebaseTransport.purgeServer`, `PurgeLedger`) :
   - `mail/{moi}/items` et `req/{moi}/items` : le propriétaire peut les lister (limites 200 et 50) → requête `at < maintenant − 24 h − 10 min` (champ `at` indexé par défaut ; l'index de `exp` est désactivé pour le TTL), puis suppression ;
   - `blobs/{bid}` et `c/{i}` dont je suis `o` : pas de règle `list` → l'identifiant et le nombre de morceaux sont notés à l'envoi (magasin chiffré local) ; morceaux et en-tête sont supprimés **dans le même lot** (la règle des morceaux lit l'en-tête avant le lot) ;
   - `grants/{gid}` dont je suis `a` ou `b` : identifiants notés à la création / consommation, suppression par identifiant.
   Déclenchement : à chaque déverrouillage (au plus une fois par heure) et par la tâche WorkManager de 15 min (au plus une fois toutes les 6 h). Marge de 10 min après l'échéance contre une horloge de téléphone en avance. Un refus des règles sur une suppression par identifiant signifie que le document n'existe plus : l'entrée est oubliée ; après 5 échecs réseau, idem. Testé : L24, L25 (propriétaire) et A78, A79 (tiers refusés).
   **Limite** : un document expiré reste stocké (chiffré, illisible car la lecture est refusée) tant qu'aucun de ses propriétaires n'ouvre l'appli ; les messages envoyés chez autrui ne peuvent être purgés que par leur destinataire. **Le projet est passé en Blaze (23/12/2026)** : `firestore.indexes.json` déclare le TTL sur `exp` pour **tous** les groupes qui expirent (`items`, `blobs`, `c`, `grants`, `msgs`, `d2`-`d5`, `opens`, `parts`, `links` ; § 15) ; les politiques sont à créer dans la console ; la purge client reste utile en complément (le TTL agit « en général sous 24 h » après l'échéance).
3. **Suppression active** : le destinataire peut supprimer chaque message après lecture ; le compteur `rate.m` est effacé après usage.
4. **Local** : WorkManager (toutes les 15 min) et chaque ouverture de l'appli effacent les messages de plus de 24 h dans SQLCipher (`DELETE` puis `VACUUM` périodique ; les clés de message du Double Ratchet sont déjà détruites après déchiffrement).

Limite : la liste de sa propre boîte par le destinataire peut encore montrer ses documents expirés tant qu'il ne les a pas purgés (les règles ne peuvent pas filtrer une requête de liste sur l'heure). L'appli les ignore et les supprime.

---

## 6. Protections de l'appareil (côté appli, `app/`)

| Mesure | Détail |
|---|---|
| Anti-capture d'écran | `WindowManager.LayoutParams.FLAG_SECURE` sur **toutes** les fenêtres, y compris les dialogues et la vue « Récents » (`setRecentsScreenshotEnabled(false)` sur Android 13+) |
| Anti-capture audio | `AudioAttributes.Builder().setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE)` sur tous les lecteurs ; `android:allowAudioPlaybackCapture="false"` dans le manifeste |
| Verrouillage | Verrouillage immédiat au passage en arrière-plan (`ProcessLifecycleOwner`) et à l'extinction de l'écran |
| Intégrité | **App Check + Play Integrity** (jeton attaché à chaque requête Firebase) ; « Appliquer » activé dans la console pour Firestore (et Storage, Auth) |
| Root / hook | Détection au mieux (su, Magisk, Frida, Xposed, débogueur, émulateur) : **avertissement et retrait des fonctions sensibles** (Éclair, coffre), jamais de blocage sec (trop de faux positifs) |
| Sauvegarde | `allowBackup="false"`, règles d'extraction vides, pas d'export, pas de partage vers l'extérieur. Copie locale de Firestore détruite avec le compte (`AppContainer.viderCacheFirestore`) |
| Journaux | Aucun journal contenant du contenu, des clés, des uid ou des jetons ; `Log.*` retiré en release par R8 (`-assumenosideeffects`) |
| Réseau | `network_security_config` : `cleartextTrafficPermitted="false"`, autorités de confiance limitées au système (celles ajoutées par l'utilisateur sont refusées). Pas d'épinglage : une rotation de Google couperait l'appli chez tout le monde, et le contenu est déjà chiffré de bout en bout |
| Code | R8 / minification et obfuscation en release, `debuggable=false`, signature v2/v3, `android:exported="false"` partout sauf l'activité principale |
| Claviers | `IME_FLAG_NO_PERSONALIZED_LEARNING` sur tous les champs (`security/ClavierDiscret.kt`) ; le code se tape sur le pavé de l'appli, jamais sur le clavier du téléphone |
| Superpositions | `setHideOverlayWindows` (Android 12+) : aucune autre appli ne dessine par-dessus Luzelle |
| Notifications | Contenu générique uniquement (« Nouveau message scellé »), visible sur l'écran verrouillé (ni nom, ni texte) |

---

## 7. Comptes et Firebase Spark

### 7.1 Authentification

- E-mail + mot de passe (**e-mail vérifié obligatoire**) ou Google. Les règles exigent `email_verified == true` et `sign_in_provider ∈ {password, google.com}` : anonyme, téléphone et jeton personnalisé sont refusés (A02, A03, A74).
- Console : activer la **protection contre l'énumération des e-mails**, une politique de mot de passe (12 caractères minimum), désactiver tous les autres fournisseurs.
- Inscription : déclaration « j'ai 15 ans ou plus » (`age15 == true` exigé, A11), pseudo unique `@pseudo` (3 à 20 caractères `a-z 0-9 _`, A10), créé dans le même lot que le profil. Changement de pseudo : l'ancien est libéré dans le même lot (A09, A60, A67, A75).
- **Connexion Google** (Credential Manager → jeton d'identité Google → `GoogleAuthProvider`) : aucun mot de passe ne transite par l'appli. À la première connexion Google, l'appli impose le même parcours que l'inscription (choix du `@pseudo`, « 15 ans ou plus », conditions) avant toute mise en service. L'identifiant client « Web » vient de `google-services.json` (`default_web_client_id`) : sans client OAuth dans le projet, le bouton affiche « bientôt disponible ». Prérequis console : fournisseur **Google** activé dans Authentication, et empreintes **SHA-1 et SHA-256** de chaque clé de signature (test CI, clé d'importation, clé de signature Play) enregistrées dans les paramètres de l'appli Android, puis `google-services.json` retéléchargé et recopié dans le secret `GOOGLE_SERVICES_JSON`.

### 7.2 App Check

> **Depuis le passage en Blaze (budget 1 €, coupure automatique de la facturation)**, App Check imposé est la principale parade contre le déni de service par les lectures (audit AUD-01, résiduel R1 du § 15) : une rafale de lectures ne vide plus un quota gratuit, elle consomme le budget puis **coupe la facturation, donc tout le projet**. Imposer App Check sur Firestore, Authentication et Cloud Functions est une **priorité de mise en production**.

App Check **n'est pas vérifiable dans les règles** : on l'active dans la console (Firestore, Storage, Authentication → « Appliquer »). Les émulateurs ne l'appliquent pas, donc l'attaque « sans App Check » ne peut pas être testée automatiquement : elle figure dans la liste de contrôle de mise en production (§ 10).

Côté appli (déjà en place) : `TesseraApp` installe le fournisseur au démarrage si Firebase est configuré ; `src/release/…/AppCheckInstaller.kt` = **Play Integrity**, `src/debug/…/AppCheckInstaller.kt` = **fournisseur de débogage** (jamais dans l'APK release).

**Procédure d'activation (console Firebase, dans cet ordre) :**

1. **Empreintes** : *Paramètres du projet → Vos applications → com.spiritua.tessera → Ajouter une empreinte* : SHA-256 (et SHA-1) de la **clé de signature d'application Play** (*Play Console → Tester et publier → Intégrité de l'application → Signature d'application*), de la clé d'importation, et de la clé de test de la CI (affichées par l'étape « Empreintes de la clé de signature » de `build.yml`, aussi dans le résumé du run).
2. **Play Integrity** : *App Check → Applications → com.spiritua.tessera → Play Integrity → Enregistrer* (accepter les conditions ; l'API Play Integrity est associée au projet Google Cloud dans la Play Console : *Intégrité de l'application → Associer un projet Cloud*).
3. **Jetons de débogage** : lancer l'APK debug, relever dans Logcat la ligne `DebugAppCheckProvider … debug secret` et l'ajouter dans *App Check → ⋮ → Gérer les jetons de débogage*. Un jeton = un appareil de développement ; le révoquer quand il ne sert plus.
4. **Observer** quelques jours : *App Check → API → Cloud Firestore / Authentication* montre la part des requêtes « vérifiées ». Tant qu'elle n'est pas proche de 100 %, rester en mode surveillance (sinon les vrais utilisateurs seraient bloqués).
5. **Appliquer** : bouton *Appliquer* pour Cloud Firestore, puis Authentication (et Storage si Blaze). Effet en ~15 min. Retour arrière possible à tout moment (*Ne plus appliquer*).

Limite : un APK installé hors Play Store (ex. l'APK de la branche `apk` signé par la clé de test) **ne passe normalement pas** Play Integrity (« appli non reconnue », selon les exigences réglées dans App Check → Play Integrity) ; une fois « Appliquer » activé, seules les versions installées depuis Google Play (ou les appareils déclarés avec un jeton de débogage) pourront parler au serveur.

### 7.3 Quotas anti-spam dans les règles (sans Cloud Functions)

Document `rate/{uid}` : `ws`/`n` (fenêtre de 10 min, 60 unités au plus), `ds`/`dn` (fenêtre de 24 h, 600 unités au plus), `m` (étiquette de l'objet payé, 120 caractères au plus). **Depuis les corrections de l'audit (§ 15), toute écriture répétable paie aussi une unité** : profil et pseudo (`h:`), paquet de clés (`y:`), paquet d'appareil (`y:<uid>/<d>`), réglages de boîte (`a:`), liste d'appareils (`l:`), liaison QR (`L:`), transitions de Cercle (`i:`), départ de coffre (`e:`), ajout de lecteur de pièce jointe (`R:`). Toute création coûteuse (message, demande, en-tête ou morceau de pièce jointe, autorisation, consommation de prékey, coffre, signalement) doit, **dans le même lot**, incrémenter le compteur de 1 et y inscrire son étiquette exacte (`m:<dest>/<mid>`, `q:…`, `b:…`, `c:…/i`, `g:…`, `k:<uid>/<kid>`, `j:<uid>/<kid>`, `v:…`, `r:…`).

- Une seule étiquette par lot ⇒ **un seul objet par unité** (A36, A15).
- Pas de suppression du compteur, pas de décrément, pas de fenêtre anticipée ou antidatée (A37) ; personne ne peut dépenser le compteur d'un autre (A21, A76).
- Le plafond journalier protège le quota Spark du projet (20 000 écritures par jour, tous utilisateurs confondus) contre un compte unique (A65).
- **Volume des pièces jointes** (`cs`/`cn`, fenêtre de 24 h, 768 morceaux de 256 Kio = 192 Mio au plus) : avant, chaque morceau coûtait 1 unité, si bien qu'une vidéo de 16 Mio (64 morceaux) dépassait la fenêtre de 10 min. Désormais l'en-tête paie 1 unité et réserve exactement ses `n` morceaux (+1 à +64 par lot) ; les morceaux sont gratuits mais ne peuvent ni être réécrits, ni renaître d'un en-tête supprimé. `cs`/`cn` ne peuvent ni disparaître, ni reculer, ni être rouverts avant l'échéance, ni être créés gonflés ou antidatés (AV01 à AV11 dans `firebase/tests/attaques-video.test.js`, 13 mutations dédiées).
- **Suppression du compteur** : permise au seul titulaire et **seulement si le compteur est neutre** (fenêtres de 10 min, de 24 h et de volume toutes échues) : le supprimer ne rapporte alors rien (AV09, AV10). Un compteur encore actif reste après la suppression du compte, étiquette `m` vidée d'abord par l'appli (`Compteurs.retirer`) car elle peut nommer un destinataire : nombres et dates seulement. Le nettoyage quotidien l'efface en 3 jours au plus.

### 7.3 bis Suppression du compte (`ui/screens/AccountDeletionScreen.kt`, `FirebaseTransport.deleteAccountData`)

Réglages → « Supprimer mon compte » : explication, « SUPPRIMER » à écrire, code secret, puis **réauthentification** (mot de passe ou Google) AVANT de toucher au serveur (Firebase exige une connexion récente pour `FirebaseUser.delete()`). Ordre : boîte et demandes reçues (listes), prékeys (une à la fois, la règle limitant la liste à 1), pièces jointes et autorisations notées dans le `PurgeLedger`, profil + pseudo (même lot), clés, réglages de boîte, étiquettes des compteurs `rate` et `fcap` vidées, compteurs s'ils sont neutres ; puis `FirebaseUser.delete()` ; puis effacement local total (`AppContainer.wipeEverything`). Relançable sans dommage. Non couvert : retrait automatique des coffres de Cercle (pas encore d'API de coffre côté transport).

### 7.4 Ce que Spark impose

| Besoin | Sans Spark | Choix Luzelle |
|---|---|---|
| Logique serveur | Cloud Functions | Règles de sécurité + purge par les clients (TTL refusé sur Spark) |
| Pièces jointes | Cloud Storage (Blaze obligatoire depuis 2024, accès coupé aux projets Spark le 03/02/2026) | Morceaux chiffrés dans Firestore ; `storage.rules` prêtes si passage en Blaze |
| Notifications push | Envoi FCM depuis un serveur (compte de service) | **Pas de push serveur** : écouteur Firestore quand l'appli est ouverte, vérification périodique WorkManager (15 min minimum imposé par Android) quand elle est fermée, et option **« Livraison rapide »** (service au premier plan `specialUse`, désactivée par défaut). Notification locale générique. Options payantes ou auto-hébergées comparées dans `docs/NOTIFICATIONS.md` |
| Appels audio/vidéo | Serveur de signalisation + TURN | Signalisation par messages scellés ; WebRTC en pair-à-pair ; serveurs STUN publics ; **sans TURN, certains réseaux (4G avec NAT symétrique) ne connecteront pas** ; TURN facultatif par secrets de compilation (§ 12) |

---

## 8. Modèle de données (ce qui est sur le serveur)

| Chemin | Champs | Lecture | Écriture |
|---|---|---|---|
| `users/{uid}` | handle, age15, createdAt | titulaire | titulaire |
| `handles/{h}` | uid | tout compte vérifié, **un par un** (pas de liste) | création unique liée au profil ; libération par le titulaire |
| `keys/{uid}` | paquet libsignal (§ 2.1) | tout compte vérifié, un par un | titulaire |
| `keys/{uid}/otpk/{kid}`, `/otpq/{kid}` | prékey (+ signature Kyber) | 1 à la fois | dépôt : titulaire ; consommation : tout compte, contre 1 unité |
| `mail/{uid}` | akh, rv, rvAt | titulaire | titulaire (rvAt daté par le serveur) |
| `mail/{uid}/items/{mid}` | env, ak, rh, at, exp, st [g, rr, ack] | titulaire (liste ≤ 200) ; expéditeur par l'identifiant secret ; < 24 h | dépôt avec clé d'accès + 1 unité ; transitions s→o, s→r, r→x/n |
| `req/{uid}/items/{rid}` | env, at, exp | titulaire | inconnu, 1 unité |
| `blobs/{bid}`, `blobs/{bid}/c/{i}` | o, n, at, exp / d, at, exp | qui connaît `bid`, < 24 h | propriétaire ; en-tête = 1 unité + réservation de `n` morceaux ; morceaux gratuits, immuables, supprimés avec l'en-tête |
| `grants/{gid}` | a, b, c, fp, sig, at, exp, u [mid] | a, b, c | création par a ; consommation unique par b |
| `vaults/{vid}` | m, k, env, v, at | membres | membres (version +1) ; départ volontaire |
| `reports/{rid}` | by, t, r, at [ev, k] | **personne** (modération : compte de service hors ligne, § 14) | tout compte, 1 unité + plafond `rcap` (10 / 24 h) |
| `rcap/{uid}` | ds, dn, m | titulaire | titulaire, +1 par signalement, suppression seulement si neutre (fenêtre de 24 h échue) |
| `devs/{uid}` | l, sig, v, at | tout compte vérifié | titulaire, version +1 (signature vérifiée par les clients, § 13) |
| `keys/{uid}/dev/{d}` | paquet libsignal d'un appareil lié (d = 2 à 5) | tout compte vérifié | titulaire |
| `dmail/{uid}/d{n}/{mid}` | comme `mail/{uid}/items` (sans `g`) | titulaire (liste ≤ 200) ; expéditeur par l'identifiant secret ; < 24 h | dépôt avec clé d'accès + 1 unité ; transitions s→o, s→r, r→x/n |
| `links/{uid}` | e, at [r, a] | titulaire, < 10 min | titulaire : e puis r une fois, puis a une fois |
| `sauvegardes/{uid}` | env, v, at | titulaire | titulaire : version + 1, paliers fixes, 1 unité ; suppression seulement avec le profil (§ 21) |
| `rate/{uid}` | ws, n, ds, dn, m [cs, cn] | titulaire | titulaire, selon § 7.3 ; suppression seulement si neutre |

Tout le reste est refusé, y compris les requêtes de groupe de collections (A59) et l'énumération (A04, A05, A17).

---

## 9. Ce que le serveur apprend malgré tout (métadonnées)

| Information | Visible ? | Commentaire |
|---|---|---|
| Contenu, pièces jointes, vocaux, durée de lecture, mode | Non | Chiffré de bout en bout |
| Expéditeur d'un message (dans les données stockées) | Non | Enveloppe scellée ; mais **à l'instant de l'écriture**, Firebase sait quel compte écrit (jeton d'authentification) et `rate.m` garde brièvement la dernière destination (effacée après envoi) |
| Destinataire | Oui | Chemin `mail/{uid}` |
| Heure et taille par palier | Oui | 5 paliers seulement |
| Graphe social | Partiellement | Pas de liste de contacts côté serveur ; corrélation possible par l'heure des écritures et des lectures ; les autorisations de partage nomment a, b, c pendant 10 min (puis purge) ; les coffres listent leurs membres |
| Statut « lu » | Seulement si l'utilisateur le laisse visible | `o` interdit si masqué |
| Adresse IP, appareil | Oui, pour Google | Inhérent à tout service en ligne ; un VPN ou Tor (Orbot) réduit cela |

---

## 10. Liste de contrôle de mise en production

1. `firebase deploy --only firestore:rules` (Spark). Les politiques TTL de `firestore.indexes.json` ne sont déployables qu'en Blaze (`firestore:indexes`) ; sur Spark, la purge est faite par les clients (§ 5).
2. App Check : fournisseur Play Integrity, **Appliquer** pour Firestore et Authentication (et Storage si Blaze).
3. Authentication : seulement E-mail/Mot de passe et Google ; protection contre l'énumération des e-mails ; politique de mot de passe ; domaines autorisés réduits.
4. CI : `firebase/ci/regles-firebase.yml` copié dans `.github/workflows/` ; la batterie doit passer **contre l'émulateur officiel** avant chaque déploiement de règles.
5. Alertes de quota Spark (Firestore : lectures, écritures, stockage) surveillées ; procédure : désactiver les comptes abusifs depuis la console.
6. Appli : FLAG_SECURE, `ALLOW_CAPTURE_BY_NONE`, `allowBackup=false`, `network_security_config`, R8, aucun journal sensible (revue de code).
7. Aucune clé de compte de service dans l'APK ni dans le dépôt GitHub.
8. Clé publique de modération installée (`ModerationKey.kt`), clé privée générée et gardée hors ligne (`docs/MODERATION.md`) ; purge mensuelle des signalements de plus de 12 mois planifiée.
9. Si « Livraison rapide » est publiée : déclaration du service au premier plan `specialUse` dans la Play Console (`docs/NOTIFICATIONS.md`).

---

## 11. Risques résiduels (honnêtes)

1. **Épuisement des quotas Spark par une armée de faux comptes.** Les quotas sont par compte ; les limites Spark sont par projet (50 000 lectures, 20 000 écritures par jour). Les lectures ne peuvent pas être limitées par des règles. Parades : e-mail vérifié, App Check, surveillance, désactivation des comptes. Fermer complètement ce risque demande un serveur (Blaze).
2. **Métadonnées visibles par Google** (§ 9) : qui écrit, quand, vers quelle boîte, adresse IP.
3. **Âge déclaratif** : un enfant de moins de 15 ans peut mentir.
4. **Capture analogique** : photo de l'écran avec un autre appareil ; FLAG_SECURE ne protège que contre les captures logicielles.
5. **Destinataire malveillant** : il peut refuser un retrait, recopier un contenu partagé ; l'autorisation prouve l'origine, elle n'empêche pas la recopie.
6. **Compte Firebase volé** (mot de passe) : l'attaquant peut publier une nouvelle clé d'identité. Elle est datée par le serveur et déclenche l'alerte chez tous les contacts ; un contact vérifié en face à face voit l'alerte rouge.
7. **Téléphone rooté avec outillage avancé** : la détection est au mieux ; StrongBox limite les dégâts.
8. **Pas de push serveur, pas de TURN** sur Spark : notifications retardées (jusqu'à 15 min appli fermée), appels parfois impossibles derrière certains NAT.
9. **Pseudo réutilisable** après libération : un nouveau titulaire de `@alice` n'a pas la clé d'Alice. Les contacts sont épinglés par uid et `ik`, jamais par pseudo.
10. **Purge physique** : depuis Blaze, TTL déclaré pour toutes les collections qui expirent (§ 5, § 15) ; tant que les politiques ne sont pas créées dans la console, un document expiré (chiffré, illisible) reste stocké jusqu'à la purge par son propriétaire.
11. **Fidélité des tests** : dans le bac à sable de développement, l'émulateur officiel n'a pas pu être téléchargé (hôte bloqué) ; la batterie a tourné sur un interpréteur de règles écrit pour l'occasion (`firebase/tests/lib/regles.js`). Elle est prête à tourner contre l'émulateur officiel en CI (`npm run test:emulateur`), qui fait foi. Les deux points où l'interpréteur simplifie : les règles de liste qui portent sur `resource` (messages de Cercle, parts) sont évaluées sur le document « pire cas » permis par les contraintes `where` de la requête (comme la preuve de Firestore, en plus simple) ; le comptage des accès documents est approximatif.
12. **Appareils liés** : un voleur du mot de passe ne peut pas ajouter d'appareil qui lise les messages (signature), mais il peut supprimer la liste ou les paquets d'appareils (déni de service) ; il ne peut plus **rejouer une ancienne liste** (plancher `devv`, § 15). La révocation ne déconnecte pas la session Firebase de l'appareil révoqué : changer le mot de passe, ou (compte Google) appeler la fonction `revoquerSessions` (`functions/`, à déployer depuis Cloud Shell). Pas d'historique sur un nouvel appareil (choix).
13. **Preuves de signalement** : depuis l'audit, chaque texte, photo, vocal et fichier porte un engagement signé par son expéditeur (§ 14, AUD-10) ; un signaleur ne peut plus fabriquer de preuve vérifiable. Restent déclaratifs : les vidéos, les messages transférés, ceux d'un appareil lié du contact, ceux d'une ancienne version de l'appli. Contrepartie : ces messages ne sont plus niables vis-à-vis de leur destinataire.
14. **Coffre local et code** (§ 2.4) : un voleur qui obtient le code (épaule, caméra) a tout ; un téléphone déverrouillé et instrumenté pendant que l'appli est ouverte expose la clé du coffre en mémoire. La clé de couche 1 reste sans authentification (tâches de fond). Les codes faibles (suites, répétitions) sont refusés, pas les dates de naissance.
15. **libwebrtc** : compilation tierce (Threema, m149) ; les correctifs de Chrome arrivent avec un ou deux jalons de retard (§ 16.4).

---

## 12. Appels audio et vidéo (agent « appels »)

Code : `app/…/calls/` (`WebRtcCallEngine`, `CallSignal`, `CallService`, `CallAudio`, `CallConfig`), écran `ui/screens/CallScreens.kt`. Bibliothèque : `ch.threema:webrtc-android:149.0.0` (libwebrtc m149 précompilée, API `org.webrtc` ; remplace `io.getstream:stream-webrtc-android` 1.3.10 depuis l'audit, § 16.4).

### 12.1 Chiffrement et signalisation

```
Alice                                    boîte de Bob (Firestore)                      Bob
createOffer → collecte ICE terminée (≤ 5 s)
SDP complet (candidats ICE + a=fingerprint DTLS)
  → message Signal scellé kind="call", op="offer" ─►  enveloppe opaque 16/64 Kio  ─► authentifiée par la session
                                                                                    Signal, sonnerie si < 50 s
                                    ◄─  enveloppe opaque  ◄─ op="answer" (SDP + empreinte DTLS de Bob)
◄══════════ ICE (STUN) puis DTLS-SRTP pair-à-pair : WebRTC exige le certificat annoncé dans le SDP ══════════►
                         canal de données SCTP/DTLS : « bye », état de la caméra (hors serveur)
```

- **Aucune collection nouvelle, aucune règle modifiée** : offre, réponse et fin sont des messages scellés ordinaires (`mail/{uid}/items`, palier de taille, clé d'accès, 1 unité de quota). Le serveur ne distingue pas un appel d'un message, ne voit ni SDP, ni adresse IP, ni empreinte. ICE « non ruisselant » : 2 messages par appel (+1 pour une fin hors canal de données). Le destinataire efface le signal dès sa lecture.
- **Authenticité** : l'empreinte DTLS voyage dans un message que seule la session Signal du contact (clé épinglée, alerte en cas de changement) peut produire ; WebRTC refuse toute poignée de main DTLS dont le certificat ne correspond pas. Contrôles locaux : empreinte `sha-256` unique, profil `UDP/TLS/RTP/SAVPF` sur chaque ligne média (pas de RTP en clair), SDP ≤ 48 000 caractères, identifiant d'appel aléatoire. Seuls les contacts **actifs, non bloqués, à clé inchangée** peuvent faire sonner.
- **4 emojis de vérification** : `SHA-256("tessera/appel/sas/v1" | appel | empreinte offre | empreinte réponse)`, 6 bits × 4 parmi 64 emojis nommés en français. Identiques des deux côtés = pas d'intermédiaire (protège même un contact non vérifié en face à face).
- **Appels croisés** : l'uid le plus petit garde son offre ; occupé → fin « busy ».

### 12.2 Attaques (batterie `firebase/tests/attaques-appels.test.js`, 11 tests, 8 affaiblissements des règles tous détectés)

| Attaque | Parade |
|---|---|
| APP01/02 inconnu ou contact bloqué qui fait sonner | clé d'accès de la boîte (rotation au blocage) |
| APP03 écouter les appels d'autrui | boîte listable par son seul titulaire ; groupes de collections refusés |
| APP04 SDP / ICE / expéditeur en clair | champs du document fixés |
| APP05 injecter un SDP (remplacer l'enveloppe) | enveloppe immuable ; et un SDP forgé ne passerait pas la session Signal |
| APP06 effacer l'offre ou la fin d'autrui | suppression par le titulaire seul |
| APP07 vieille offre « rajeunie » | `at == request.time` ; une offre de plus de 50 s devient « appel manqué » |
| APP08/10 spam de sonneries | 60 unités / 10 min, une unité par signal |
| APP09 taille révélatrice | paliers 256 o … 64 Kio |

### 12.3 Appareil

- **Anti-capture** : FLAG_SECURE global + `SurfaceView.setSecure(true)` sur les rendus vidéo ; lecture `USAGE_VOICE_COMMUNICATION` avec `ALLOW_CAPTURE_BY_NONE` (module audio WebRTC) + `setAllowedCapturePolicy` global + `allowAudioPlaybackCapture="false"` ; aucun enregistrement (aucun rappel d'échantillons, rien n'est écrit) ; filigrane `@pseudo · date` comme sur le canevas.
- **Permissions au moment de l'appel** : RECORD_AUDIO (et CAMERA pour la vidéo ou en allumant la caméra) ; sans caméra, l'appel vidéo part caméra éteinte.
- **Service au premier plan** `CallService`, `foregroundServiceType="microphone|camera"` (+ `FOREGROUND_SERVICE_MICROPHONE/CAMERA`), démarré appli au premier plan, type caméra ajouté seulement si la caméra tourne ; notification générique sans nom, masquée sur l'écran verrouillé, bouton « Raccrocher ». L'appel survit au verrouillage automatique ; revenir à l'écran d'appel demande le déverrouillage.

### 12.4 Limites (honnêtes)

1. **Relais TURN** : **éteint au lancement**, allumé en déployant ses secrets, sans nouvelle version de l'appli. Fournisseur : Metered, connu du serveur seul. Identifiants temporaires (4 h) délivrés par la fonction `relaisAppel` (`functions/README.md`, `calls/RelaisAppel.kt`), gardés en mémoire seulement sur le téléphone. Ils sont **communs aux comptes vérifiés** : un identifiant neuf met jusqu'à 2 min à fonctionner et leur nombre est plafonné, donc `renouvelerRelais` en prépare un toutes les 2 h dans `relais/actuel`, fermé à tous les clients. Conséquence : un compte vérifié peut s'en servir pour un autre trafic pendant 4 h au plus, et on ne peut pas couper un seul compte. Metered ne reçoit ni uid ni pseudo. Le relais voit les adresses IP, l'heure et le volume, jamais le contenu (SRTP chiffré de bout en bout). Fonction non déployée ou injoignable : STUN seul, l'appel **échoue** derrière un NAT symétrique (beaucoup de 4G) ou un réseau qui bloque l'UDP. Relais fixe facultatif à défaut : secrets GitHub `TS_TURN_*`, extractibles de l'APK.
   **Appel relayé long** : à l'expiration, le relais coupe aussi les appels en cours ([Metered](https://www.metered.ca/docs/turnserver-guides/expiring-turn-credentials)) ; libwebrtc ne prend de nouveaux identifiants qu'à un redémarrage ICE. Un appel commence avec au moins 1 h 30 devant lui. Au-delà, un appel de **groupe** relayé rouvre seul la connexion avec des identifiants neufs (coupure de quelques secondes) ; un appel **à deux** relayé s'arrête, il faut rappeler. Un appel direct n'est pas concerné.
   **Quota épuisé ou panne** : l'appel continue en direct ; avec « toujours relayer », il est refusé avec un message.
2. **Adresse IP** : en pair-à-pair, chaque correspondant apprend l'adresse IP publique de l'autre (et le serveur STUN la sienne). Seul un relais TURN « relais uniquement » la masquerait.
3. **Sonnerie** : seulement appli **ouverte et déverrouillée** (écoute Firestore). Appli fermée ou verrouillée : aucun push serveur sur Spark ; la tâche de fond (≤ 15 min) affiche « Nouveau message scellé » (elle ne peut pas savoir que c'est un appel), puis à l'ouverture l'offre trop ancienne devient un bandeau « Appel manqué · @contact · Rappeler ».
4. **Métadonnées** : Google voit deux dépôts rapprochés entre deux boîtes (comme pour des messages).

### 12.5 Appels de groupe

`docs/CERCLES.md` § 1 ter (protocole, écran, limite de 8 personnes, adresse IP, limites).

---

## 13. Appareils liés (tablette, 2e téléphone)

Code : `app/…/devices/` (DeviceList, LinkProtocol, DeviceManager, DeviceStore), `transport/firebase/FirebaseDeviceTransport.kt`, écrans `ui/screens/DeviceScreens.kt` ; règles : section « ===== appareils ===== » ; attaques : `firebase/tests/attaques-appareils.test.js` (AD01 à AD07) et tests JVM `DeviceListTest`, `LinkProtocolTest`.

### 13.1 Modèle

- **Une identité libsignal par appareil.** Le téléphone principal garde l'identifiant 1 et sa clé est celle du compte (`keys/{uid}`, numéros de sécurité inchangés). Chaque appareil lié (identifiant 2 à 5, 4 au plus) génère **sa propre** clé d'identité, ses prékeys signées et Kyber (`keys/{uid}/dev/{d}`). Aucune clé privée ne quitte jamais un appareil (pas de copie de la clé du compte, contrairement à Signal).
- **Liste signée** `devs/{uid}` : `l` = JSON canonique {uid, version, date, [(identifiant, clé d'identité, date d'ajout)]} (aucun nom d'appareil), `sig` = XEdDSA de la clé d'identité du **téléphone principal** sur « tessera/appareils/v1\n ‖ l », `v` = version.
- **Vérification par chaque client** avant de chiffrer pour un appareil lié : signature valide pour la clé **épinglée** du compte (celle du contact, ou celle de mon compte) ; uid et version signés égaux à ceux du document ; version ≥ la plus haute déjà acceptée (pas de retour d'un appareil révoqué) ; 4 appareils au plus, identifiants 2 à 5 distincts. Liste refusée → alerte, et on garde la dernière liste valide connue.
- **Chiffrement par appareil** : un message est chiffré séparément (session Signal distincte, PQXDH puis Double Ratchet) pour l'appareil principal du destinataire (`mail/{uid}/items`, inchangé) et pour chacun de ses appareils liés (`dmail/{uid}/d{n}`, mêmes règles : clé d'accès, tailles fixes, heure serveur, quota, retrait 5 min, lecture < 24 h), **avec le même secret de retrait** : retirer un message retire aussi ses copies. Une copie part aussi vers **mes** autres appareils (champ chiffré `to`), pour que la conversation y soit complète.
- **Réception** : l'enveloppe porte l'identifiant d'appareil de l'expéditeur (dans la partie scellée). Pour un appareil 2 à 5, la clé du message d'ouverture doit être celle de la liste signée, et une session existante doit toujours correspondre à la clé listée : un appareil révoqué (ou un identifiant réattribué) ne peut plus rien faire déchiffrer.
- **Contacts** : gérés par le téléphone principal, synchronisés (chiffrés, message « sync » accepté seulement de l'appareil 1 du compte) vers les appareils liés : pseudo, clé d'accès de la boîte, contacts (uid, pseudo, clé épinglée, clé d'accès, vérifié, bloqué, sourdine), noms d'appareils. Un appareil lié lit et envoie des messages, mais n'ajoute, n'accepte ni ne bloque personne ; il ne traite pas les demandes de contact.

### 13.2 Liaison par QR (face à face)

1. Principal : paire X25519 éphémère E + secret s (32 octets) ; `links/{uid}` = {E, heure serveur} ; QR « TESSERA-LIEN1|uid|E|s » (affiché sous FLAG_SECURE). **s ne passe jamais par le serveur.**
2. Nouvel appareil (connecté au **même compte**, e-mail vérifié, code créé) : refuse un QR d'un autre compte ; vérifie que E du serveur = E du QR ; génère son identité ; répond une seule fois `r` = HPKE(E, {s, sa clé, son nom}), lié à l'uid.
3. Il affiche un **code de 6 chiffres** = HMAC-SHA256(s, sa clé d'identité). L'utilisateur le tape sur le principal (3 essais), qui ouvre `r`, vérifie s et recalcule le code : la clé reçue est bien celle de l'appareil qu'il a en main, pas celle d'un tiers qui aurait photographié le QR et répondu plus vite (il ne peut pas afficher le bon code sur l'appareil de l'utilisateur).
4. Principal : nouvelle liste signée (version + 1), puis réponse unique `a` = HPKE(clé du nouvel appareil, {s, identifiant attribué, uid, clé du compte, synchronisation}).
5. Nouvel appareil : vérifie s, que la clé du compte = `keys/{uid}.ik` publiée, que la liste signée le contient avec SA clé ; publie son paquet ; efface `links/{uid}`.
6. **Aucun historique n'est transféré** : choix de sécurité. Un appareil lié ne voit que ce qui arrive après sa liaison ; une liaison abusive (téléphone déverrouillé emprunté quelques minutes) n'expose pas les conversations passées, et rien de plus de 24 h n'existe de toute façon.

Les règles de `links` (même uid pour tous les appareils) ne protègent que la forme : réponses uniques, dans l'ordre, 10 minutes, tailles. La sécurité vient de s, du code et des scellements.

### 13.3 Alertes et révocation

- Tout appareil du compte suit `devs/{uid}` : **nouvel appareil** → alerte dans le Bouclier et notification « Alerte de sécurité » (texte masqué sur l'écran verrouillé) ; **liste non signée, falsifiée ou rejouée** → alerte rouge, liste ignorée, et le principal republie sa liste (version + 1).
- Les contacts voient aussi « @x a lié un nouvel appareil » (Bouclier) et, sur la fiche du contact, le nombre d'appareils vérifiés.
- **Révocation** (Bouclier, principal) : liste signée sans l'appareil, suppression de son paquet de clés et de sa boîte. Plus personne ne chiffre pour lui ; ses anciennes sessions sont refusées. L'appareil révoqué, à sa prochaine ouverture, constate qu'il n'est plus dans la liste signée et **s'efface entièrement**. Comme tous les appareils partagent la session Firebase du compte, **changer le mot de passe** si l'appareil a été perdu ou volé (l'écran le rappelle).
- **Changer de téléphone principal** : sur le nouveau téléphone, « Faire de ce téléphone le principal » → nouvelle clé de compte (alerte chez les contacts, comme avant), l'ancienne liste (signée par l'ancienne clé) est remplacée par une liste vide.

### 13.4 Attaques

| ID | Attaque | Parade | Test |
|---|---|---|---|
| AD01 | Écrire, écraser, supprimer la liste d'autrui | règles : titulaire seul | `attaques-appareils.test.js` |
| AD02 | Saut ou retour de version, horodatage client, nom en clair, signature tronquée, liste géante | règles | idem |
| — | **Appareil fantôme** : liste non signée / signée par une autre clé / altérée | signature vérifiée par chaque client | `DeviceListTest` |
| — | Ancienne liste rejouée (appareil révoqué) | version ≥ plus haute vue | `DeviceListTest` |
| — | Liste d'un autre compte, version maquillée | uid et version signés | `DeviceListTest` |
| AD03 | Paquet d'appareil chez autrui, identifiant 1 ou 6+, champs ou tailles invalides | règles | `attaques-appareils.test.js` |
| AD04-AD06 | Copie sans clé d'accès, boîte arbitraire, champ expéditeur, taille, heure, sans quota ; lecture par un tiers, après 24 h ; retrait tardif, sans secret, « lu » masqué | règles (mêmes garanties que `mail`) | idem |
| AD07 | Liaison : lecture/écriture par un tiers, réponses multiples ou dans le désordre, après 10 min, secret envoyé au serveur | règles | idem |
| — | QR photographié à distance, réponse plus rapide | code de 6 chiffres lié à la clé, tapé sur le principal | `LinkProtocolTest` |
| — | Serveur qui remplace E | E du serveur comparé à E du QR | revue de code |
| — | Serveur qui remplace la clé du compte dans la réponse | comparée à `keys/{uid}.ik` et à la liste signée | revue de code |

---

### 13.5 Appareils liés × appels, vidéo, Cercles, partage (intégration)

Ce qui marche sur tous les appareils du compte :
- **Messages texte, photo, vocal, fichier et vidéo scellée** : copie chiffrée par appareil (même secret de retrait), et copie vers mes autres appareils (champ `to`), vidéo comprise (stockée en vidéo, lecture déchiffrée en flux). Le quota de volume est payé une fois par l'en-tête de la pièce jointe ; chaque copie ne coûte qu'une unité (le blob est partagé).
- **Signalement** depuis n'importe quel appareil (unité + plafond `rcap` du compte).
- **Suppression du compte** depuis n'importe quel appareil : boîtes `dmail` d2 à d5, paquets `keys/{uid}/dev`, liste `devs`, liaison `links`, puis compteurs `rate`, `fcap` et `rcap` s'ils sont neutres (étiquette de `rate` et `fcap` vidée dans tous les cas) ; localement, la livraison rapide est arrêtée, les Cercles et le rôle d'appareil effacés. Les autres appareils liés constatent la disparition de la liste et du compte (déconnexion) ; leurs données locales s'effacent à la révocation ou via « Effacer ce téléphone ».

Ce qui reste **mono-appareil** (téléphone principal seulement), par conception de la signalisation :
- **Appels** : l'offre, la réponse et la fin ne sont pas copiées (signaux éphémères) et la réponse revient toujours à l'appareil principal de l'appelant ; un appareil lié ne sonne pas et refuse de lancer un appel (« Appareil lié : les appels passent par ton téléphone principal »).
- **Cercles, coffres de Cercle, défis puzzle, partage avec consentement** : invitations, défis, demandes et transferts ne visent que l'appareil principal (types hors `MESSAGE_KINDS`, pas de copie), les exemplaires de Cercle sont scellés pour la clé du compte et l'état (Cercles, parts de coffre, défis, journal des autorisations) n'est pas synchronisé. Un appareil lié refuse ces actions avec un message explicite (`Direct.guard`).
- **Partage d'un message envoyé depuis un appareil lié** : la demande d'accord arrive à l'appareil principal, qui ne connaît ce message que par sa copie (autre identifiant serveur) : la demande est ignorée (« message inconnu »).
- **Demandes de contact**, blocage, ajout : déjà réservés au principal (§ 13.1).
- **Livraison rapide × appels** : le service ne déchiffre rien en arrière-plan (notification générique seulement) ; un appel reçu appli fermée reste un « Nouveau message scellé » puis un « Appel manqué » à l'ouverture (§ 12.4).

## 14. Signalements avec preuves

Détails et procédures : `docs/MODERATION.md`.

- 1 à 10 messages **reçus**, choisis par la personne qui signale, déchiffrés sur son téléphone puis **rescellés** pour la clé publique de modération embarquée (X25519 + HKDF-SHA256 + AES-256-GCM, tailles fixes 16 / 64 / 256 / 768 Kio). La clé privée est générée et gardée **hors ligne** par Boris ; tant qu'elle n'est pas installée, aucun contenu n'est envoyé.
- `reports/{rid}` : illisible et immuable pour tous les clients ; **plafond 10 / 24 h** par compte (`rcap/{uid}`) en plus du quota ; option « bloquer aussi ».
- **Conservation 12 mois**, purge par le client de modération (`tools/moderation/purger_signalements.py`, compte de service hors de l'appli).
- **Engagement d'expéditeur (AUD-10, `moderation/Franking.kt`)** : l'expéditeur joint à chaque texte, photo, vocal et fichier une clé d'engagement `fk` (32 octets aléatoires) et une signature XEdDSA de sa clé d'identité sur `DOMAINE ‖ expéditeur ‖ destinataire ‖ id ‖ date ‖ HMAC-SHA256(fk, SHA-256(type ‖ 0 ‖ texte | SHA-256(pièce jointe)))`. Le destinataire vérifie (textes) et garde l'étiquette ; un signalement la joint (`EvidenceMessage.franking`), avec `frankingChecked` calculé sur le téléphone. Les modérateurs revérifient avec la clé d'identité publiée de la personne signalée (`targetIdentity`, à comparer à `keys/{uid}`). Procédure : `docs/MODERATION.md` § 6.
- Limites : vidéos (non jointes), messages transférés, messages d'un appareil lié du contact (autre clé) et messages d'avant cette version restent déclaratifs ; le serveur aveugle ne peut pas attester la date ni l'envoi réel (pas de franking « serveur » à la Facebook, incompatible avec l'expéditeur scellé). Ne jamais sanctionner sur un message sans engagement valide.

---

## 15. Corrections serveur de l'audit du 22/12/2026 (branche `feat/fix-serveur`)

Rapport : `docs/audit/RAPPORT-AUDIT-2026-12-22.md` (section « Suivi des corrections serveur »). Batteries : `firebase/tests/attaques-audit.test.js` (X01-X21) et `firebase/tests/attaques-fixserveur.test.js` (CS01-CS15).

| Constat | Correction dans `firestore.rules` | Client |
|---|---|---|
| AUD-01 écritures gratuites (X02, X04, X05) | Unité de quota exigée pour profil/pseudo, clés, paquet d'appareil, boîte, liste d'appareils, liaison, transitions de Cercle, départ de coffre, ajout de lecteur ; l'étiquette du compteur ne s'efface qu'une fois ; une « nouvelle fenêtre » (n = 1) n'est acceptée que si le compteur est réécrit dans le lot | `withQuota` partout (`FirebaseTransport`, `FirebaseDeviceTransport`, `FirebaseCircleBackend`) |
| AUD-01 lectures (X03), AUD-15 (X18) | Pièces jointes : lecteurs déclarés `r` (SHA-256(uid + "/" + bid)) ; en-tête lisible par le propriétaire seul | `uploadBlob(…, readers)` ; `downloadBlob` lit `n` dans le morceau 0 ; l'auteur ajoute le destinataire final d'un partage (`addBlobReader`) |
| AUD-01 (X06) | Prékeys : `get` réservé au titulaire (liste à 1 pour les autres) | inchangé (déjà par liste) |
| AUD-02 (X13) | `devv/{uid}.v` : plancher non supprimable, ne recule jamais, égal à la liste ; recréer `devs` exige v = plancher + 1 ; supprimer `devs` exige que le plancher retienne sa version | `putList` écrit `devv` ; `DeviceManager` part de max(liste, plancher) ; suppression du compte conforme |
| AUD-05 (X07, X08) | Autorisation consommée avec `mh` = SHA-256(mid), jamais `mid` | `consumeGrant`, `sendForwarded`, `ShareService.onForward` comparent `mh` |
| AUD-06 (X09-X11, X15) | Coffre : créateur `o`, sans doublon, contenu immuable, suppression par le créateur avec pierre tombale `vtomb/{vid}` | `createVault` (o), `deleteVault` (pierre tombale) |
| AUD-07 (X12, X19, X20) | Liste des messages de Cercle bornée (`at > maintenant - 24 h` prouvé par la requête) ; parts lisibles et listables seulement si déposées après l'ouverture courante, `exp` = celui de l'ouverture ; `exp` obligatoire sur `links` ; TTL déclaré pour `d2`-`d5`, `opens`, `parts`, `links` | requêtes `whereGreaterThan("at", …)` (marge 15 min), `parts` bornées à l'ouverture, `exp` écrit ; purge des messages de Cercle confiée au TTL |
| AUD-11 (X01) | Indice de morceau canonique `^(0\|[1-9][0-9]?)$` | — |
| AUD-18 (X14) | Retrait : `env` doit être des octets vides | — |

**Politiques TTL à créer dans la console** (Firestore → TTL, champ `exp` partout) : `items`, `blobs`, `c`, `grants`, `msgs`, `d2`, `d3`, `d4`, `d5`, `opens`, `parts`, `links`.

**Résiduels** (détail et justification dans le rapport d'audit) : lectures répétées par un lecteur légitime ou par le propriétaire (R1 : App Check + budget + coupure) ; liste d'appareils et paquets d'appareils lisibles par tout compte vérifié (X16, X17) ; composition visible par l'invité (X21) ; prékeys du titulaire supprimables puis recréables (boucle d'écritures bornée par App Check) ; session d'un appareil révoqué valable jusqu'à la révocation des jetons (`functions/` : `revoquerSessions`) ; comptes multiples (Sybil).

---

## 16. Corrections de l'audit du 22/12/2026, côté appli (branche `feat/fix-client`)

Suivi détaillé : `docs/audit/RAPPORT-AUDIT-2026-12-22.md`, section « Suivi des corrections côté appli ».

### 16.1 Composition des Cercles signée (AUD-03, `circles/CircleRoster.kt`)

- Le responsable signe (XEdDSA, clé d'identité) la **liste versionnée** des membres et des invités, chacun avec sa **clé d'identité** : `DOMAINE "tessera/cercle/composition/v1" ‖ JSON canonique {c, o, v, t, p:[{u, k, s}]}` trié par uid.
- Chaque membre la vérifie avec la clé **épinglée** du responsable (contact qui a envoyé l'invitation, ou responsable de la dernière liste acceptée : une passation est signée par l'ancien responsable). **Plancher de version** : version inférieure refusée ; même version avec un autre contenu refusée.
- La liste est **obligatoire dans l'invitation** (invitation refusée sinon, ou si ma clé y est fausse) et **jointe à chaque message de Cercle** : les nouveaux venus et les membres hors ligne la reçoivent sans canal supplémentaire.
- Le responsable ne signe jamais un uid ajouté par le serveur : une nouvelle version ne contient que des personnes déjà signées (ou, pour une première liste, ses contacts) et celles qu'il vient d'inviter lui-même.
- Envoi : un uid présent sur le serveur mais absent de la liste signée (**membre fantôme**) reçoit un emplacement **aléatoire** (la règle `r == membres` reste satisfaite) ; alerte visible « non signé par le responsable ». Réception : message d'un uid non signé refusé ; clé de session ≠ clé épinglée/signée ⇒ « clé changée », message refusé.
- Clé d'un membre qui n'est pas un contact : **celle de la liste signée**, plus jamais `keys/{uid}` du serveur. Libellé « non vérifié » et action « Vérifier ce membre » (numéro de sécurité à comparer).
- Coffres : création et réception d'une part refusées si un membre n'est pas signé.
- Cercles créés avant cette version : le responsable signe la version 1 à son prochain passage ; en attendant, les autres membres ne peuvent pas envoyer (bandeau).
- Limite : le responsable lui-même peut toujours inviter un complice (c'est son rôle) ; l'invité apparaît dans la composition visible de tous.

### 16.2 Coffre local, code et biométrie (AUD-04, AUD-16)

Voir § 2.4. Tests JVM : `PinLockoutTest`.

### 16.3 Quarantaine (AUD-08)

Voir § 2.3. Tests JVM : `QuarantineTest`.

### 16.4 libwebrtc (AUD-09)

- Avant : `io.getstream:stream-webrtc-android` 1.3.10 (11 sept. 2025), dernière base annoncée **m125** (correctifs « m125.4 » en 1.3.5) ; pas de version plus récente publiée par GetStream.
- Après : `ch.threema:webrtc-android` **149.0.0** (Maven Central, « WebRTC m149 builds for Android, with some custom patches », Apache-2.0/MIT), maintenue par l'équipe d'une messagerie chiffrée, publiée à chaque jalon suivi (114, 120, 123, 134, 144, 149). API `org.webrtc` inchangée ; règles R8 `-keep class org.webrtc.**`.
- Risque résiduel : m149 précède encore des correctifs de Chrome 150-151 (par ex. CVE-2026-17951, corrigée dans Chrome 151). Parade : surface limitée aux **contacts** à clé inchangée et après acceptation de l'appel ; réglage « toujours relayer » ; suivre chaque version Threema (veille des dépendances), et à terme compiler libwebrtc soi-même depuis une branche stable (comme `ringrtc` de Signal).

### 16.5 Autres corrections côté appli

- **AUD-17** : réglage « Appels : toujours relayer » (`iceTransportsType = RELAY`, aucun STUN), visible si un relais répond ou si l'option est déjà active. Relais absent : l'appel est refusé avec un message, jamais passé en direct ; le SDP est revérifié avant envoi (candidats `relay` seulement).
- **AUD-21** : une prékey à usage unique encore en attente n'est jamais remplacée (identifiant sauté).
- **AUD-13** : toute tâche release échoue sans keystore (`TS_KEYSTORE_FILE`) : plus jamais de release signée avec la clé debug.
- **AUD-22** : un contact ajouté par @pseudo reste « non vérifié » (pas de sceau) tant que les numéros de sécurité n'ont pas été comparés ; l'invitation à vérifier est affichée sur sa fiche.
- Divers : après un effacement total, l'écran de création du code réapparaît à la connexion suivante (état recalculé).

## 17. Fonctions serveur (branche `feat/fonctions`, projet en Blaze)

Code : `functions/src` (Node 22, europe-west1), déploiement par `functions/deployer-cloud-shell.sh` depuis
Cloud Shell, détails et coûts dans `functions/README.md`.

- **Réveils FCM** (`reveil*`) : déclencheurs sur création dans `mail/{uid}/items`, `dmail/{uid}/d{n}`,
  `req/{uid}/items`. Le message ne contient que `{ t: "w" }` (data-only, priorité haute) : ni contenu,
  ni expéditeur, ni type. Ce que Google apprend en plus : l'heure à laquelle un appareil reçoit quelque
  chose (il le voyait déjà par Firestore). Anti-abus : 1 réveil / 10 s / appareil et par instance, en
  plus du quota des règles (60 / 10 min).
- **Jetons** `push/{uid}/tok/{d}` (d = 1 à 5) : lecture et écriture par le seul titulaire, 32 à
  4096 caractères, heure serveur, une unité de quota par publication, suppression d'un jeton existant
  seulement (pas d'écriture gratuite répétable). Batterie `firebase/tests/attaques-fonctions.test.js`
  (FN01-FN10), 15 mutations dans `mutations.js`. Supprimés à l'effacement de l'appareil, à la
  suppression du compte, et après 60 jours sans renouvellement.
- **Révocation à distance** (`revoquerSessions`, AUD-02) : Bouclier → Appareils → Révoquer, puis
  « Couper toutes les autres sessions » après confirmation d'identité ; le téléphone appelant est
  reconnecté avec la même preuve, les autres perdent l'accès au plus tard 1 h après.
- **Nettoyage quotidien** : compteurs `rate`/`rcap`/`fcap` orphelins **et neutres** (jamais une remise à zéro
  de quota), signalements de plus de 12 mois, jetons périmés, documents expirés que le TTL n'a pas encore
  supprimés (index « groupe de collections » sur `exp`). Coût borné (5 000 suppressions, 15 000 lectures).
- **App Check** : paramètre `IMPOSER_APP_CHECK` (faux tant que des APK de test circulent).
- **Limite honnête** : coffre local verrouillé (appli redémarrée, code pas encore saisi), le téléphone
  ne peut rien déchiffrer : un appel entrant s'affiche comme « Nouveau message scellé » et ne sonne
  qu'après déverrouillage (dans les 50 s de l'offre).


## 18. Validation des entrées (branche `feat/formulaires`)

Tout est dans `app/.../security/InputRules.kt` (Kotlin pur, testé par `InputRulesTest`) ; les écrans traduisent les problèmes en messages fr/en non techniques (`ui/components/InputErrors.kt`).

| Champ | Appli | Serveur |
|---|---|---|
| E-mail (inscription, connexion, mot de passe oublié) | exactement un « @ », pas d'espace ni d'invisible, partie locale `A-Za-z0-9._%+'-` ≤ 64 sans point en bordure ni « .. », domaine en minuscules et en punycode, labels `a-z0-9-` ≤ 63 sans tiret en bordure, extension ≥ 2 lettres, total ≤ 254 ; refus des IP littérales, guillemets et commentaires ; adresses jetables refusées à l'inscription seulement ; suggestion des fautes de frappe (« gmial.com ») | Firebase Auth |
| Mot de passe | 10 à 128 caractères, pas de contrôle ni d'invisible, refus des ~2 000 plus courants (même entourés de chiffres/symboles), du pseudo, de l'e-mail ou de sa partie locale, score ≥ 2 | Firebase Auth (longueur minimale à régler dans la console) |
| Pseudo | NFKC + minuscules, charte `^[a-z0-9][a-z0-9_]{1,18}[a-z0-9]$`, refus des invisibles, homoglyphes (cyrillique, grec, marques combinantes), mélanges d'alphabets, pseudos réservés (liste exacte + motif avec variantes 4/a, 3/e, 1/i/l, 0/o, 5/s, 7/t) | `handles/{h}` : même charte, même liste, même motif ; `users.handle` texte au format d'un identifiant |
| Textes libres (messages, Cercles, coffres, signalements, recherche) | longueur bornée dans chaque `TField`, retrait des contrôles, des caractères bidirectionnels Trojan Source (U+202A-202E, U+2066-2069), lignes vides limitées à 2 et 200 lignes ; textes et noms REÇUS nettoyés à l'affichage | chiffrés de bout en bout, tailles fixes (le serveur ne les voit pas) |
| Noms de fichiers joints | dernier segment seulement, sans contrôle ni bidi, caractères réservés de Windows remplacés par « _ », 120 caractères (extension gardée) ; à l'envoi et à la réception | chiffrés |
| Jeton FCM | — | `^[A-Za-z0-9_:.-]+$`, 32 à 4 096 caractères |

Erreurs : jamais le texte brut d'une exception Firebase ou système (`FirebaseErrors.safe`) ; connexion et mot de passe oublié répondent pareil que le compte existe ou non. Délai progressif après 3 échecs de mot de passe (2 s, 4 s, 8 s… 5 min), en plus des limites de Firebase Auth. Tests serveur : `firebase/tests/attaques-entrees.test.js` (+ mutations « formulaires : »).

## 19. QR de contact à usage unique (branche `feat/qr-usage-unique`)

**Objectif** : un QR de contact n'est valable qu'**une fois** et **5 minutes**. Une photo ou une capture du QR ne sert plus à rien dès qu'il a servi ou expiré. Auparavant (`TESSERA1`), le QR portait la clé d'accès **permanente** de la boîte (`ak`) : quiconque le photographiait pouvait, sans limite de temps, déposer des messages et des demandes « a scanné votre QR ».

### 19.1 Conception

| Étape | Qui | Écriture (un seul lot) | Règle |
|---|---|---|---|
| Affichage | titulaire | `rate/{moi}` (unité `Q:<uid>/<s>`) + `qrt/{moi}/t/{s}` = {`h`, `at`, `exp`} | `s` ∈ {0, 1, 2} ; `h` = 64 hex minuscules ; `at` = heure serveur ; `exp` ∈ ]at + 4 min, at + 6 min] ; remplacement seulement par une **autre** empreinte |
| Scan | demandeur | `rate/{moi}` (unité `q:<uid>/<h>`) + `req/{uid}/items/{h}` = {`env`, `at`, `exp`, `q`, `s`} + **suppression** de `qrt/{uid}/t/{s}` | `h == hashing.sha256(q).toHexString().lower()`, emplacement existant avant le lot avec la même empreinte, `request.time < at + 5 min` et `< exp`, emplacement absent **après** le lot |
| Consommation | demandeur | (même lot) | suppression par un tiers seulement si `req/{uid}/items/{h}` n'existait pas avant le lot et existe après |
| Renouvellement | titulaire | réécriture de l'emplacement | l'ancien jeton est révoqué |
| Écran quitté | titulaire | suppression de l'emplacement | titulaire, jeton existant |

- **Jeton** : 128 bits aléatoires (`SecureRandom`), base64url sans remplissage (22 caractères, écriture canonique exigée par le client). Seule son empreinte SHA-256 est sur le serveur ; le jeton n'existe que dans le QR et, après usage, dans la demande (lisible par le seul destinataire, qui le connaît déjà).
- **Hachage vérifié par les règles** : `hashing.sha256` est disponible ; `toHexString()` rend des majuscules dans le moteur officiel, d'où `.lower()` (le client calcule en minuscules). La variante de repli (document nommé par le jeton lui-même) n'est donc pas nécessaire.
- **Raffinement de la conception demandée** (document nommé `qrt/{uid}/t/{hash}`) : les jetons occupent des **emplacements** `0`, `1`, `2` et l'empreinte est un champ. Les règles ne savent pas compter des documents ; avec des emplacements, « 3 jetons actifs au plus » tient **par construction**, sans index à tenir à jour, et republier un emplacement révoque le jeton précédent. Principal : emplacement 0 ; appareil lié n° 2 : 1 ; n° 3 à 5 : 2 (deux téléphones du compte ne se révoquent pas l'un l'autre). La demande porte `s` pour que la règle retrouve l'emplacement ; son identifiant reste l'empreinte du jeton.
- **Une seule demande par jeton, même en parallèle** : les écritures d'un lot sont atomiques et Firestore sérialise les lots concurrents sur un même document. Le second lot voit l'emplacement déjà supprimé (`exists` faux) et `req/{uid}/items/{h}` déjà créé : refus. Après traitement (demande supprimée par le destinataire), l'emplacement n'existe plus : refus aussi.
- **Validité réelle de 5 minutes** : `at + 5 min` en heure serveur. `exp` sert au TTL et au nettoyage quotidien ; il est borné à 5 min ± 1 min (tolérance d'horloge du téléphone) et ne peut pas prolonger la validité.
- **Quota** : chaque publication coûte une unité (renouvellement automatique toutes les 5 min = 12 unités par heure d'affichage) ; la demande par QR coûte une unité au demandeur, comme par pseudo.
- **Demande par @pseudo** : inchangée (identifiant aléatoire de 22 à 40 caractères, champs `env`, `at`, `exp`) ; les deux formes ne peuvent pas se confondre (64 hex > 40 caractères).
- **Sceau « Vu en vrai »** : chez le demandeur, uniquement après un QR valide (clé du QR = clé publiée, demande acceptée par les règles). Chez le titulaire, uniquement si la demande porte un jeton **prouvé** : `q` du document = jeton **scellé** dans l'enveloppe (`SealedContent.qrToken`, un serveur ne peut pas recoller un jeton valide sur une autre enveloppe), `SHA-256(q)` = identifiant, et empreinte émise par ce téléphone (liste des 16 dernières dans le coffre chiffré, oubliée à l'usage). L'ancien message « hello » (clients `TESSERA1`) ne donne plus le sceau.
- **Clé d'accès des anciens QR** : au premier affichage d'un QR v2 sur le téléphone principal, la clé d'accès de la boîte est changée une fois et remise, scellée, aux contacts actifs (comme après un blocage). Pas au démarrage de tous les comptes : deux contacts qui changeraient de clé au même instant pourraient chacun perdre la nouvelle clé de l'autre. Une demande envoyée et pas encore acceptée se répare seule (acceptation refusée → demande neuve).
- **Écran** : compte à rebours réel jusqu'à l'expiration (« valable une fois · renouvelé dans 4:21 ») ; à l'expiration, ou dès que l'écoute de l'emplacement montre qu'il a servi (supprimé ou remplacé), un nouveau QR est publié, avec un fondu sur la carte. En quittant l'écran, le QR affiché est révoqué.

### 19.2 Attaques (`firebase/tests/attaques-qr.test.js`, 16 tests ; 24 affaiblissements des règles ajoutés à `mutations.js`, tous détectés)

| N° | Attaque | Parade |
|---|---|---|
| AQ01 | Réutiliser un jeton (même personne, tiers avec une photo, sans consommer, après traitement) | emplacement absent avant le lot ; `req/{uid}/items/{h}` déjà là |
| AQ02 | Deux demandes simultanées avec le même jeton | lots atomiques sérialisés : une seule passe |
| AQ03 | Jeton expiré (`at` + 5 min dépassé, `exp` dépassé) | `request.time < at + 5 min` et `< exp` |
| AQ04 | Jeton d'un autre compte ; consommer le jeton de Bob pour une demande chez Ève ; écrire chez autrui ; scanner son propre QR | emplacement et empreinte du destinataire ; `estMoi` ; `uid != moi()` |
| AQ05 | `exp` falsifié (30 min, 6 min 30, 2 min, passé, non horodatage), `at` client, prolongation par republication, champs en trop | bornes de `exp`, `at == request.time`, empreinte différente exigée |
| AQ06 | Lister les jetons (tiers, titulaire, groupe) | aucune règle `list` |
| AQ07 | Lire le jeton ou la demande d'autrui ; effacer le jeton de Bob sans demande ou adossé à une demande ancienne | `get` titulaire seul ; suppression liée à la création de la demande dans le lot |
| AQ08 | Plus de 3 jetons actifs (emplacements `3`, `00`, `x`…, document parent) ; révoquer un emplacement vide | `s` ∈ {0, 1, 2} ; jeton existant |
| AQ09 | Publication ou demande sans unité ; unité d'un autre emplacement ; quota épuisé | `unite('Q:<uid>/<s>')`, `unite('q:<uid>/<h>')` |
| AQ10 | Ancien format (identifiant d'empreinte sans jeton, champ `ak`), jeton avec identifiant aléatoire, empreinte en majuscules, autre jeton, jeton de 23 caractères, emplacement numérique, enveloppe hors tailles | forme exacte de la demande par QR |
| AQ11 | Demande et consommation dans deux lots ; expéditeur sans boîte ; e-mail non vérifié | tout dans le même lot ; mêmes protections que par pseudo |

Client : `ContactQrTest` (format v2 sans `ak`, `TESSERA1` reconnu comme périmé, altérations, jetons de 128 bits, empreinte identique aux règles, compte à rebours).

### 19.3 Déploiement

- **Règles à republier** (console Firebase) : section `req` modifiée et nouvelle section « qr usage unique ».
- **TTL** : nouveau groupe `t` (champ `exp`) dans `tools/ttl/activer-ttl.sh` et `firebase/firestore.indexes.json` ; relancer le script dans Cloud Shell (les groupes déjà actifs sont simplement redemandés). Nettoyage quotidien (`functions/src/nettoyage.js`) : groupe `t` ajouté, fonctions à redéployer (`deployer-cloud-shell.sh`).
- **Compatibilité** : une appli antérieure ne lit pas les QR v2 (« ce n'est pas un QR Luzelle ») ; une appli v2 refuse les QR v1 avec « QR périmé, demandez-en un nouveau ».

## 20. Mode simple et Guetteur (24/12/2026)

- **Mode simple** : affichage seulement (`ui/screens/ModeSimple.kt`). Entrée par empreinte ou code (même compteur d'essais que l'ouverture) ; retour immédiat par le geste du cercle. Chiffrement, effacement à 24 h, blocage des captures, verrouillage de l'appli et Éclair inchangés.
- **Guetteur** (`guetteur/`, désactivé au départ) : caméra avant allumée seulement pendant qu'un contenu est ouvert. Un téléphone ou un deuxième visage vu deux images de suite rebrouille ; un point infrarouge clignotant (essai) ne fait qu'augmenter la sensibilité. Un Éclair rebrouillé par le Guetteur est consommé : une seule vue.
- **Aucune image ne sort** : analyse en mémoire puis effacement. Le moteur est LiteRT 1.4.2 (aucune dépendance, aucune permission). MediaPipe Tasks 1.5.0 a été écarté car il embarque `datatransport` et `TasksStatsLogger` (statistiques envoyées à Google). Décodage maison comparé à MediaPipe sur les mêmes images : écarts de score de quelques centièmes.
- **Limites, à ne jamais masquer** : angle mort sur les côtés, pénombre, téléphone caché, contact qui filme son propre écran. Le Guetteur réduit le risque, il ne le supprime pas. S'il ne peut pas surveiller (permission, appel, caméra occupée), l'appli le dit.

## 21. Sauvegarde chiffrée des contacts

Code : `sauvegarde/` (`SauvegardeService` = interface des écrans, `CleRecuperation`, `EnveloppeSauvegarde`, `ContenuSauvegarde`, `SourceLuzelle`), `transport/firebase/FirebaseSauvegarde.kt`. Écrans : `ui/screens/SauvegardeScreen.kt` et `SauvegardeViews.kt`. **Facultative** : rien n'est envoyé avant que l'utilisateur ait retapé sa clé.

### 21.1 Contenu

- **Dedans** : contacts (pseudo, uid, clé épinglée, sceau, alerte « clé changée », blocage, sourdine, image de profil), ma propre image, réglages sans lien avec l'appareil (abrégé, « lu », cercle, relais), liste des Cercles actifs (identifiant, nom, responsable, nombre de membres).
- **Jamais** : messages, clés privées, sessions Signal, code, clé d'accès d'une boîte (la mienne ou celle d'un contact), parts de coffre, demandes reçues non acceptées. Réglages laissés de côté : biométrie, effacement sur codes faux, mode simple, Guetteur (propres au téléphone, ou qui affaibliraient l'affichage sans vérification).

### 21.2 Clé et chiffrement

- **Clé de récupération** : 128 bits aléatoires, 30 symboles base32 de Crockford en 6 groupes de 5, dont 22 bits de somme de contrôle. Montrée une fois, retapée pour confirmer, ni enregistrée ni envoyée. À l'écran : capture bloquée (FLAG_SECURE de toute l'appli), texte non sélectionnable, aucun bouton de copie, clavier sans suggestion ; gardée en mémoire le temps de l'écran seulement (le verrouillage de l'appli l'oublie, il faut alors en créer une autre). Le téléphone garde les clés **dérivées** dans le coffre local (couche 2) pour les mises à jour ; perdue, la clé ne se retrouve pas : on en crée une autre.
- **Dérivation** : HKDF-SHA256, un « info » par usage (`contenu`, `temoin`), uid compris.
- **Enveloppe** : `LZB1 ‖ compte(8) ‖ version(8) ‖ témoin(16) ‖ nonce(12) ‖ AES-256-GCM`, en-tête et uid en données associées, remplissage ISO 7816-4 jusqu'à 16, 64 ou 256 Kio.
- **Refus nets** : clé fausse, octet modifié, autre compte, version inférieure à la dernière connue, ancien contenu présenté sous un numéro neuf, format inconnu.

### 21.3 Stockage : fichier exporté ou document privé ?

| | Fichier exporté | Document Firestore privé (retenu) |
|---|---|---|
| Téléphone perdu | perdu avec lui s'il n'a pas été copié ailleurs | retrouvé après connexion au compte |
| Fraîcheur | figé au jour de l'export | peut être mis à jour sans geste |
| Retour arrière | indétectable | numéro de version imposé par les règles |
| Ce que Google apprend | rien si le fichier reste local | qu'une sauvegarde existe, sa date, son palier de taille |
| Qui peut l'obtenir | quiconque trouve le fichier | le compte connecté (et Google) : inutilisable sans la clé |

Le document privé est retenu : c'est le seul qui résout le cas de départ (téléphone perdu) sans discipline particulière.

### 21.4 Règles `sauvegardes/{uid}` (`firebase/tests/attaques-sauvegarde.test.js`, 17 affaiblissements dans `mutations.js`)

Titulaire seul, jamais de liste ; paliers exacts ; heure du serveur ; une unité `sv:<uid>` par écriture ; version 1 à la création puis + 1. « Supprimer » vide `env` et garde le numéro. L'effacement réel n'est accepté qu'avec celui du profil, dans le même lot (suppression du compte) : sinon un voleur du mot de passe effacerait le document pour rejouer d'anciennes copies depuis la version 1. Suppression manuelle d'un compte par l'Éditeur : effacer aussi `sauvegardes/{uid}`.

### 21.5 Restauration

Sur un nouveau téléphone devenu principal, l'**identité Signal est neuve**. Donc :
1. les contacts reviennent en « demande envoyée », clé épinglée et sceau conservés ; `renouer()` leur envoie une demande (3 unités chacun, une dizaine par tranche de 10 min). Le compteur du serveur est relu avant chaque demande : au moins la moitié du quota, des 10 min comme du jour, reste aux messages ;
2. **chaque contact voit l'alerte « clé changée »**, normale ici ; quand il l'accepte, le lien et les images de profil repartent. Mieux vaut comparer à nouveau le numéro de sécurité ;
3. si la clé publiée d'un contact n'est plus celle épinglée, rien ne part avant accord ; une demande croisée signée d'une autre clé n'est jamais acceptée en silence (`ContactPlan.incoming(restaure = true)`) ;
4. **Cercles** : la composition signée porte l'ancienne clé, le Cercle est donc inutilisable tel quel. Il est seulement listé « à rejoindre » : le responsable exclut l'ancienne entrée puis réinvite. Un Cercle dont on était responsable est à recréer. Les parts de coffre sont perdues.

**Réglages** : le plus protecteur l'emporte (`ReglagesSauves.sansAffaiblir`). Restaurer peut allumer « toujours relayer » ou la révélation sous le doigt, et cacher « lu », jamais l'inverse. « Lu » visible est donc à rallumer soi-même sur un nouveau téléphone.

`SuiviSauvegarde.renouerTout()` enchaîne les tranches (une toutes les 10 min, appli ouverte) et reprend après une fermeture : l'avancement est porté par `Contact.restauration`. La restauration est proposée **une fois** sur un nouveau téléphone, puis reste dans Réglages → Sauvegarde ; la date scellée et le nombre de contacts sont montrés avant de restaurer.

### 21.6 Mise à jour automatique (`SuiviSauvegarde`)

- Appli ouverte et déverrouillée : contacts, réglages, image et Cercles sont observés ; envoi après 30 s de calme, au plus un toutes les 10 min, hors du fil d'affichage. Sans différence avec le dernier envoi : aucun accès réseau. Un changement non envoyé à la fermeture repart à l'ouverture suivante.
- Réseau ou quota : nouvel essai, sans alerte. Conflit, version ancienne ou sauvegarde disparue : arrêt, une notification, puis « À vérifier » dans les Réglages et le Bouclier.
- **Téléphone vidé** (« Se déconnecter et tout effacer », appareil révoqué) : l'état local de la sauvegarde est effacé **avant** les contacts. Sinon, après reconnexion au même compte, une liste vide aurait remplacé la sauvegarde.

### 21.7 Limites

- **Téléphone neuf** : il ne connaît aucune version. Un **serveur compromis** peut lui présenter un ancien document entier et cohérent. Un **voleur du mot de passe** aussi, en supprimant le compte puis en le recréant sous le même pseudo : la version repart alors à 1. D'où la date et le nombre de contacts affichés avant de restaurer : c'est à l'utilisateur de les reconnaître.
- Un voleur du mot de passe peut vider ou écraser la sauvegarde (perte, pas de fuite).
- Clé de récupération **et** accès au compte : la liste des contacts est lisible. Clé de contenu extraite d'un téléphone déverrouillé et instrumenté : idem (§ 11, point 14).
- Appareils liés : seul le téléphone principal, dont la clé est celle publiée, crée, met à jour ou restaure.

### 21.8 Avant la mise en service

Publier les règles **avant** l'appli ; faire relire les textes légaux (mis à jour, `docs/legal/DOSSIER-JURISTE.md`, questions 14 à 16).
Publier les règles ; corriger la politique de confidentialité, les conditions et la page de suppression (elles disent que la liste de contacts reste sur le téléphone et qu'aucune sauvegarde n'existe) ; brancher `mettreAJour()` (sans changement : aucun accès réseau).

## 22. Messages : modification, position, autocollants, partage, « en train d'écrire » (moteur : `feat/messages-moteur` ; écrans : `feat/nuit-paris-messages2`)

### 22.1 Modifier un message texte (`messaging/Modifications.kt`, `circles/CircleEdits.kt`)

- Contenu scellé `edit` (à deux) ou `c_edit` (Cercle) : message visé, nouveau texte, numéro de version. Une unité de quota ; pour le serveur, un message comme un autre.
- **5 minutes, 5 fois** : même durée que le retrait. Celui qui reçoit fait foi : il compare les deux heures du **serveur** (60 s de tolérance d'envoi).
- L'ancien texte est effacé chez l'auteur, et chez le destinataire **s'il ne l'avait pas lu** (magasin réécrit, clé détruite). Mention « modifié », et « modifié après lecture » si le message avait été ouvert.

| Cas | Effet |
|---|---|
| Éclair déjà vu | ignorée : jamais de seconde vue |
| Message retiré ou effacé | ignorée ; un retrait efface aussi une modification en attente |
| Ouvert pendant la modification | `openPayload` et `lire` rendent la version actuelle |
| Arrivée avant l'original | gardée chiffrée, 24 h et 50 au plus ; l'original n'est jamais enregistré |
| Rejeu, désordre, autre auteur, hors délai | refusée |
| Ancienne version de l'appli | type ignoré, l'original reste (une notification générique peut s'afficher) |

- **Version lue gardée pour un signalement** (`ChatMessage.versionsLues`). Sans elle, modifier effacerait une preuve : une insulte lue puis corrigée ne pourrait plus être signalée. Chaque version réellement ouverte (`revisionLue`) reste scellée dans le magasin avec son propre engagement d'expéditeur, jusqu'à l'effacement du message (24 h). Aucun écran ne l'affiche ; l'écran de signalement propose seulement de la joindre (`ReportService.preuves`), et la modération la vérifie comme un autre message. L'auteur en est informé au-dessus du champ pendant qu'il modifie.
- **Limites** : un Éclair ne laisse aucune ancienne version (une seule vue). Dans un Cercle, rien n'est gardé : ses messages ne portent pas d'engagement d'expéditeur et ne se joignent pas à un signalement.

### 22.2 Position (`position/`)

Une mesure à la demande, toutes les sources interrogées en même temps, la plus précise gardée (`Mesures`, 25 s au plus), appli au premier plan, sans service Google Play ni permission d'arrière-plan. Elle voyage dans un message texte scellé (« geo:lat,lon ») ; forme et bornes sont vérifiées à la réception, sinon c'est un simple texte. Aucune carte n'est chargée. Au toucher seulement, une appli de cartes est ouverte : **elle apprend alors la position**. Conversations à deux seulement.

Écran : confirmation avant l'envoi, permission demandée à ce moment. La carte de message ne montre jamais les coordonnées. En mode sécurité, l'ouvrir demande l'empreinte ; avertissement la première fois ; un Éclair ne s'ouvre qu'une fois.

### 22.3 Autocollants (`messaging/TexteForme.kt`)

Seul le code « animal-tenue » part, scellé, en dernière ligne d'un texte lisible : une ancienne version affiche ce texte. Code absent du catalogue : texte de repli. L'engagement d'expéditeur couvre le code. Un autocollant s'affiche directement, même en mode sécurité, comme les messages faits d'emojis : il est noté « lu » dès qu'il est à l'écran. Appli verrouillée, rien n'est affiché.

### 22.4 Partager vers Luzelle (`partage/PartageEntrant.kt`)

- Entrée `activity-alias` active, écran `ui/screens/PartageScreen.kt`. Aucun raccourci de partage : Android ne connaît le nom d'aucun proche. À l'arrivée, rien n'est lu ; le contenu n'est accessible qu'appli déverrouillée, 10 minutes, puis oublié (aussi au verrouillage).
- Refusés : tout ce qui n'est pas `content://` d'une autre appli, les fournisseurs de Luzelle, les descripteurs de fichiers qui lui appartiennent.
- 10 destinataires au plus ; chaque élément est préparé une fois, puis scellé à part pour chacun. Les échecs sont comptés par élément et par destinataire. Verrouiller le téléphone arrête l'envoi en cours.
- 10 pièces ; 16 Mio par fichier (40 Mio pour une photo avant réduction) ; texte de 4 000 caractères ; la taille annoncée n'est pas crue.
- Nature reconnue d'après les premiers octets : une photo « déguisée » en document est réencodée comme les autres (EXIF et position retirés). Photo illisible : refusée. Vidéo : transcodée, fichier temporaire écrasé puis effacé.
- **Limite** : les métadonnées propres aux documents (auteur d'un PDF, d'un fichier Word) et aux fichiers audio ne sont pas retirées.

### 22.5 « En train d'écrire » (`messaging/Frappe.kt`, règles `frappe/{f}` et `fcap/{uid}`)

Réglage réciproque, **éteint au départ**, conversations à deux, téléphone principal seulement.

- Réglage allumé, chaque vrai message porte, scellée, une clé propre au contact ; un message sans clé retire l'autorisation. Aucun message de service.
- Le signal (64 octets chiffrés) est réécrit dans `frappe/{f}`, f étant dérivé de cette clé. Aucune fonction n'écoute cette collection : ni réveil, ni notification. Il n'est écouté que conversation à l'écran.
- Un signal par 15 s au plus ; compteur séparé (30 par 10 min, 150 par jour) : les 60 unités des messages ne sont jamais touchées. Le signe disparaît après 18 s ou à l'arrivée du message.

**Ce que le serveur peut déduire** : le contenu est chiffré et le document ne nomme personne, mais Firestore connaît le compte qui écrit et celui qui écoute. Google (ou qui lirait ses journaux) peut donc savoir que le compte A est en train d'écrire à B, à quel moment, et que B a cette conversation à l'écran. Aucun chiffrement ne cache cela ; seul un trafic factice permanent le ferait. **Ce que le contact apprend** : qu'on est devant la conversation à cet instant, donc une forme de présence. D'où le réglage éteint au départ.

Le réglage ne s'allume que si le serveur répond (lecture de `fcap/{moi}`) : règles pas encore publiées ou réseau coupé, il reste éteint et l'appli le dit.

Attaques : `firebase/tests/attaques-frappe.test.js`, 28 affaiblissements dans `mutations.js`.

### 22.6 Avant toute mise en service

Publier les règles, relancer `tools/ttl/activer-ttl.sh` (groupe `frappe`) et redéployer le nettoyage (`frappe`, `fcap`). Publier la politique de confidentialité v0.8 et mettre à jour la fiche « Sécurité des données » de Google Play (`docs/legal/DOSSIER-JURISTE.md`, § 9).

### 22.7 Versions mélangées (`messaging/Fonctions.kt`)

Une ancienne version ignore sans le dire une modification et, dans un Cercle, les photos, vidéos, vocaux, fichiers et sondages. Chaque contenu scellé porte donc `ver`, la version des fonctions du téléphone qui écrit : dans le chiffrement, donc invisible du serveur (la taille reste celle du palier), et ignorée par les anciennes versions. Le destinataire la note par contact et par membre, après authentification ; elle ne baisse pas, et repart de zéro si la clé change.

Avant l'envoi, un avertissement court nomme ceux qui n'ont encore rien annoncé. Il ne bloque jamais, et disparaît au premier message reçu de leur téléphone à jour : un proche à jour qui n'a pas encore écrit est donc signalé à tort. Tout nouveau contenu qu'une version publiée ignorerait doit augmenter `Fonctions.VERSION`.
