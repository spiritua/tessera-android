# Luzelle — Cercles, coffres de Cercle, défis puzzle, partage avec consentement

> Agent « jeux et groupes » (branche `feat/cercles`). Code : `app/.../circles/` (logique), `transport/firebase/FirebaseCircleBackend.kt` (serveur), `ui/screens/CircleScreens.kt`, `ChallengeScreens.kt`, `ShareScreens.kt`, `ui/components/ChallengeBoard.kt`. Règles : section `// ===== cercles =====` de `firebase/firestore.rules`. Attaques : `firebase/tests/attaques-cercles.test.js` (serveur) et `app/src/test/.../circles/CirclesAttackTest.kt` (téléphone).

## 1. Cercles (groupes de 3 à 13)

| Document | Champs | Qui |
|---|---|---|
| `circles/{cid}` | `o` responsable, `m` membres, `inv` invités, `at` | lu par membres et invités ; créé par `o` (seul membre, 2 à 12 invités) |
| `circles/{cid}/msgs/{mid}` | `env`, `r`, `s`, `at`, `exp` | écrit et lu par les membres actuels seulement |

- **Invitation** : le responsable invite des liens actifs ; chacun reçoit une invitation scellée dans sa boîte (nom du Cercle, pseudos), vérifiée sur le serveur (je suis bien dans `inv`, l'expéditeur est bien `o`) et pseudo par pseudo (`handles/{h}.uid`). Rejoindre = passer soi-même de `inv` à `m` (personne ne peut être mis dans un Cercle sans son accord).
- **Messages** : *fan-out* Signal. Le texte est chiffré séparément pour chaque membre (session Double Ratchet existante, ou PQXDH avec les prékeys publiées pour un membre qui n'est pas un lien), chaque exemplaire rempli au même palier `s` (256 o à 64 Kio), et le tout déposé en **un seul document** : `env = exemplaire(r[0]) ‖ … ‖ exemplaire(r[n-1])`, mon propre emplacement rempli d'aléa. Les règles imposent `r == m` (composition actuelle, dans l'ordre du serveur) et `|env| == s × |r|` : impossible d'écarter un membre en silence ou d'écrire à un exclu. Une seule unité de quota par message. Pas de champ expéditeur ; le destinataire authentifie l'expéditeur par la session Signal (clé épinglée à la première rencontre, alerte si elle change).
- Les *Sender Keys* de libsignal n'ont pas été utilisées : sans compilation locale possible, le fan-out (même code que les messages 1-à-1, déjà éprouvé) est plus sûr ; coût : n − 1 chiffrements par message.
- **Départ** volontaire (le responsable passe d'abord la main), **exclusion** par le responsable seul, **dissolution** par le responsable (messages effacés du serveur). Un exclu ne peut plus ni lister, ni lire, ni écrire (règles), et ne reçoit plus d'exemplaire.
- **Composition visible** : infos du Cercle, ouvertes en touchant l'en-tête de la conversation (membres, responsable, invités, vérification, coffres, départ). Les alertes de sécurité (membre non signé, clé changée, composition non signée) restent aussi affichées dans la conversation.
- **24 h** : lecture refusée après 24 h ; purge des messages expirés par n'importe quel membre (1×/h, appli ouverte) ; effacement local.

### Pourquoi 13 personnes au plus

| Contrainte | Calcul | Personnes |
|---|---|---|
| Lecteurs déclarés d'une pièce jointe (`lecteurs()` : 12) | 12 + l'expéditeur, propriétaire du blob | **13** |
| Document Firestore de 1 Mio, exemplaires de 64 Kio | 15 × 65 536 = 983 040 o passent, 16 × 65 536 = 1 048 576 o ne laissent rien pour `r`, `at`, `exp` | 15 |
| Accès documents des règles (10 par requête, 20 par lot) | l'envoi lit le Cercle et le compteur, la lecture d'un morceau lit l'en-tête : nombre constant, quelle que soit la taille | sans effet |
| Quota de 60 unités par 10 min | un nouveau venu qui ouvre 12 sessions Signal : 24 prékeys + 1 message = 25 | sans effet |

La plus petite l'emporte : 13. À 13, un message au plus grand palier fait 832 Kio (marge de 192 Kio). Monter à 15 demanderait d'élargir `lecteurs()` à 14, pour 2 personnes de plus et une marge de 64 Kio seulement. Constantes : `Schema.MAX_BLOB_READERS`, `CircleRules.MAX` ; `CircleContentsTest` vérifie qu'elles sont égales à celles des règles. **Coffres** : 12 membres au plus (`VaultRules.MAX_MEMBERS`, règle `vaults`) ; un Cercle de 13 ne peut pas en créer.

Coût : chaque membre télécharge le document entier (n exemplaires), soit 13 × 4 Kio pour un texte court.

## 1 bis. Pièces jointes, sondages, mentions (`circles/CircleContents.kt`)

Tout voyage dans l'exemplaire scellé de chaque membre (`SealedContent.kind` + `Ext`). Le document `msgs/{mid}` ne change pas : ni type, ni expéditeur, ni vote en clair.

- **Photo, vocal, fichier, vidéo** (`c_media`) : la pièce jointe est chiffrée **une fois** (clé neuve), déposée avec pour lecteurs déclarés les membres signés sans moi ; la clé est dans l'exemplaire de chacun. Une clé de membre changée bloque l'envoi avant le dépôt. Si la composition change pendant le dépôt, le message n'est pas envoyé (« recommencez ») ; le blob, sans clé diffusée, expire en 24 h. La description reçue est contrôlée et bornée (`CircleMedia.descriptor`), puis rescellée localement ; le contenu n'est téléchargé qu'à l'ouverture.
- **Sondage** (`c_poll`) : une question, 2 à 6 choix différents. **Vote** (`c_vote`) : le dernier vote d'un membre compte ; `choice = -2` retire son vote. **Clôture** (`c_close`) : retenue seulement si elle vient de l'auteur ; les votes postérieurs (heure du serveur) ne comptent pas. Le résultat est recalculé à partir des événements, donc identique quel que soit leur ordre d'arrivée. Le sondage est désigné par auteur + identifiant scellé, pas par l'identifiant du document, que le serveur pourrait échanger.
- **Mentions** : `c_text` avec la liste des uid cités. L'expéditeur et le destinataire ne retiennent que des membres signés dont le pseudo vérifié figure dans le texte.
- **24 h** : messages, votes et clôtures effacés localement ; blobs par TTL.

Limites : le vote n'est **pas anonyme** pour les membres (chacun voit qui a voté quoi). Le serveur, qui horodate, pourrait retarder ou retenir un vote, pas le lire ni le falsifier. Il voit, comme en conversation à deux, qu'un compte dépose un blob, sa taille par tranches de 256 Kio et son nombre de lecteurs. Un auteur malveillant pourrait envoyer un sondage différent à chaque membre. Pas d'engagement d'expéditeur (AUD-10) sur les contenus de Cercle.

**Anciennes versions** : l'écran nomme les membres dont l'appli est peut-être trop ancienne (docs/SECURITE.md § 22.7), sans bloquer l'envoi. Un type inconnu est ignoré sans erreur, une mention s'affiche comme du texte. En revanche une ancienne version refuse toute composition signée de plus de 8 personnes : elle garde l'ancienne liste, n'écrit pas aux nouveaux et ignore leurs messages ; une invitation à un tel Cercle est refusée. Tous les membres doivent donc être à jour avant de dépasser 8. Ordre de mise en ligne : **règles d'abord** (elles acceptent tout ce qu'acceptaient les anciennes), appli ensuite.

### Écran (`ui/screens/CircleRoomScreen.kt`, `CircleRoomViews.kt`, `CircleOpenings.kt`, `CircleInfoScreen.kt`)

- **Ouverture** : mêmes règles qu'à deux (biométrie, durée du mode, Guetteur). Éclair : `CircleStore.consumeSingleView` détruit la clé, en mémoire et sur le disque, après l'unique vue ou en quittant l'écran. Vidéo, fichier, photo Éclair et photo en plein écran passent par `OpenMessageScreen` (`SourceOuverture`).
- **Texte** : le mode de lecture voyage dans `SealedContent.mode`. Une ancienne version l'ignore : elle rouvre un texte Éclair autant de fois qu'elle veut, 30 s à chaque fois, pendant 24 h.
- **Fenêtre allumée** : un message de ce membre n'a pas encore été ouvert sur ce téléphone. Rien n'est envoyé : pas de « lu » ni d'« en ligne » dans un Cercle.
- **Image de profil** : chaque message de Cercle porte, scellé, le code du portrait de l'expéditeur (`Ext.animal`), pour les membres qui ne sont pas ses contacts. L'image du Cercle est tirée de son identifiant, rien n'est envoyé.
- **Sondage** : question, choix et votes sont lisibles dès l'arrivée, sans brouillage ; le Guetteur ne les masque pas.
- **Modifier** : appui long sur un de mes textes, 5 minutes et 5 fois, comme à deux. Un texte ouvert pendant la modification est remplacé aussitôt, sans prolonger la lecture ; « modifié après lecture » n'est su que du téléphone qui l'avait ouvert. L'ancienne version n'est gardée nulle part (docs/SECURITE.md § 22.1).
- **Autocollants** : montrés sans bulle et sans ouverture, texte de repli pour un code inconnu. **Position** : pas dans un Cercle.
- **Emplacement prêt** : `CircleRoomScreen(onAppel)` ; null = rien d'affiché.

## 1 ter. Appels de groupe

Code : `calls/GroupeSignal.kt` (format, compression, réglages, limite), `calls/LogiqueAppelGroupe.kt` (décisions, pur), `calls/MoteurAppelGroupe.kt` (WebRTC), `calls/AppelsGroupe.kt` (API de l'écran et lien avec les Cercles), `ui/screens/AppelGroupeScreen.kt` (autorisations, vidéo) et `AppelGroupeViews.kt` (vues). `AppContainer.ECRANS_APPEL_GROUPE` à faux éteint tout : signaux ignorés, le téléphone ne sonne pas.

- **Maillage** : une connexion DTLS-SRTP par paire de personnes. Aucun serveur ne mélange ni ne voit le son ou l'image ; un relais TURN ne transporte que des paquets chiffrés.
- **Signaux** (`c_appel`) : `ring` (je sonne), `in` (je suis là, avec éventuellement une offre ou une réponse), `out` (je pars). Ils voyagent comme un message de Cercle : un seul document, un exemplaire scellé par membre signé. Chaque exemplaire porte l'offre ou la réponse destinée à ce membre seul. Le serveur ne distingue pas un signal d'un message, mais voit des dépôts rapprochés de plusieurs membres.
- **Qui** : membres actuels du serveur ET présents dans la composition signée, clé inchangée (`CircleEngine.autorisesAppel`). Le Cercle est répété dans le contenu scellé, ce qui empêche de recopier un signal d'un Cercle à l'autre. Un membre exclu, ou dont la clé change, est coupé dès que le téléphone l'apprend.
- **Empreintes DTLS** : chaque SDP, empreinte comprise, est scellé par la session Signal de la paire ; WebRTC refuse tout autre certificat. Une réponse cite en plus l'empreinte de l'offre. « Connecté » n'est affiché qu'après la poignée de main DTLS. Quatre emojis par paire.
- **Adresse IP** : avec un contact, même règle que l'appel à deux. Avec un membre qui n'est pas un contact, relais d'office ; si le relais manque, la connexion attend un accord explicite (`ACCORD_REQUIS`), demandé et valable personne par personne, pour cet appel seulement. « Toujours relayer » l'emporte sur tout : sans relais, l'appel est refusé.
- **Arrivée** : le nouveau venu propose une connexion à tous les présents, en un dépôt ; chacun répond en un dépôt. Offres croisées : l'uid le plus petit l'emporte.
- **Deux appels lancés ensemble** (moins de 90 s d'écart, heure du serveur) : tous passent sur le premier. Au-delà, un nouvel appel n'emporte personne.
- **Coupure** : nouvelle connexion automatique, 3 essais, puis échec affiché. **Fin** quand il ne reste qu'une personne. L'appelant laisse sonner 45 s.
- **Occupé** : un appel à deux en cours empêche la sonnerie de groupe (appel manqué, encore rejoignable) ; un appel de groupe fait répondre « occupé » à un appel à deux.
- **Appel long** : un seul participant dépose un rappel toutes les 4 min ; après 9 min sans nouvelles, l'appel n'est plus proposé.

- **Faux présents** : chaque signal cite les personnes connues, et un membre peut mentir. Seule une personne qui s'est signalée elle-même compte dans la limite de 8 ; les autres sont essayées en dernier et cèdent leur place. Contrepartie : une appli relancée plus de 9 min après l'entrée des 8 participants ne sait pas que l'appel est complet, et l'essai de rejoindre échoue.

### Écran

- Contour vert et mention « parle » pour qui parle. Les fenêtres restent éteintes : allumée signifie « un message vous attend ».
- Dès qu'une caméra tourne, les images de profil se figent (chauffe). Le décor est immobile pendant tout l'appel.
- L'écran reste allumé : éteint, il verrouillerait l'appli. Pas d'image dans l'image, comme pour l'appel à deux.
- Toucher un participant montre ses 4 emojis et dit si la connexion est directe ou relayée.

### Pourquoi 8 personnes au plus

| Contrainte | Calcul | Personnes |
|---|---|---|
| Débit montant visé : 1,4 Mbit/s | à 7 autres : 7 × (140 image + 24 son + 24 en-têtes) = 1 316 kbit/s ; à 8 autres : 1 504 | **8** |
| Processeur | VP8 logiciel, 7 copies de 320×180 à 12 images/s : 4,8 Mpixels/s encodés, contre 27,6 pour un appel à deux en 720p | sans effet |
| Quota de 60 unités par 10 min | au pire 1 sonnerie + 7 réponses + 3 rappels + 1 départ = 12 ; le moteur s'arrête à 38 | sans effet |
| Document de 1 Mio | 13 exemplaires de 16 Kio = 208 Kio (64 Kio par exemplaire : 832 Kio) | sans effet |

1,4 Mbit/s est une hypothèse, pas une mesure : sur un réseau plus faible, WebRTC baisse l'image d'abord. Constante : `GroupeSignal.MAX` ; `GroupeSignalTest` vérifie le calcul. Au-delà, les derniers arrivés (heure du serveur) se retirent.

### Limites

- Sonnerie seulement appli ouverte et déverrouillée, comme l'appel à deux.
- Les signaux restent chiffrés sur le serveur jusqu'à l'expiration des messages (24 h) : un membre ne peut pas effacer le document commun. Un appel à 8 dépose une quarantaine de documents, téléchargés par chaque membre.
- `messages()` lit 200 documents à la fois, des plus anciens aux plus récents, et continue jusqu'au dernier (`circles/LectureMessages.kt`) ; la place atteinte est gardée sur le téléphone, donc une réouverture ne relit que la suite (plus 30 s de recul). Pendant un appel, une seconde écoute ne porte que sur les 10 dernières minutes.
- Chaque participant relié en direct apprend l'adresse IP des autres (contacts seulement, sauf accord).

## 2. Coffre de Cercle (Shamir k sur n)

- Création : clé AES-256 aléatoire ; contenu chiffré (`nonce ‖ AES-GCM`, AAD = `vid` + version, taille = un palier) dans `vaults/{vid}` (règles existantes : composition et seuil immuables) ; clé découpée en n parts (n = membres, seuil k choisi, 3 par défaut). **Chaque membre reçoit SA part** dans un exemplaire scellé, avec les engagements SHA-256 de **toutes** les parts. Aucune part sur le serveur.
- Ouverture : `vaults/{vid}/opens/{oid}` (demandeur `by`, délai `exp` de 10 min fixé par l'heure serveur) ; les membres sont prévenus (message de Cercle) et **accordent** leur part après biométrie : `opens/{oid}/parts/{uid}` = part scellée (Signal) pour le seul demandeur. Règles : une part par membre (identifiant = son uid, pas de mise à jour), seulement pendant le délai, lisible par le seul demandeur et seulement pendant le délai.
- Le demandeur vérifie chaque part (`VaultRules.checkPart`) : bonne ouverture (pas de rejeu d'une ouverture précédente), abscisse x attribuée à CE membre, pas de doublon, engagement correct (part falsifiée détectée). Clé reconstituée en mémoire, contenu affiché 60 s, clé et parts effacées, documents d'ouverture supprimés.
- Limite : exclure quelqu'un du Cercle ne lui retire pas sa part (Shamir ne se révoque pas) ; l'appli signale « composition changée : recrée ce coffre ».

## 3. Défi puzzle

- Photo choisie dans la galerie, réduite en JPEG sans métadonnées, chiffrée (blob AES-256-GCM, clé dans le message Signal), envoyée comme un message (`kind = chal`, 12, 20 ou 30 pièces, rotation à 30). Mêmes expirations 24 h.
- Le destinataire ne déchiffre qu'en appuyant sur « Relever le défi » (biométrie) ; pièces à tenons (même géométrie que le brouillage), glissées au doigt, aimantées, pivot d'un toucher en difficile. **L'image n'est dessinée en entier qu'une fois toutes les pièces posées**, 60 s, puis effacée de la mémoire.
- Temps renvoyé scellé (`chal_res`). L'expéditeur n'accepte la réponse que si : défi envoyé par lui, à CE contact, première réponse, moins de 24 h, temps plausible (≥ 0,4 s par pièce, ≤ temps écoulé) — `ChallengeRules.checkResult`.
- **18 ans et plus** : déclaration exigée pour envoyer ET pour relever un défi (photo).
- Limite : le temps est mesuré par le téléphone du joueur ; un client modifié peut annoncer un temps flatteur (plausible).

## 4. Partage avec consentement entre contacts réels

1. Bob, sur un message reçu d'Alice : « Demander à partager » → choisit Carol (un de ses liens) → demande scellée à Alice (`share_ask` : identifiant serveur du message, Carol).
2. Alice (onglet Demandes) n'accepte que pour un message qu'**elle** a envoyé à Bob. « Autoriser » (biométrie) : `ShareGrant` signé XEdDSA (gid, Alice, Bob, Carol, empreinte, émission, expiration 10 min) publié dans `grants/{gid}` et remis scellé à Bob.
3. Bob vérifie signature et empreinte, puis transfère aussitôt : **dans le même lot**, dépôt chez Carol avec `g = gid` et consommation `u = true, mid` (règles existantes).
4. Carol n'affiche le message (« Partagé avec l'accord de @alice · signature vérifiée ») que si : `b` = l'expéditeur, `c` = elle, signature d'Alice valide (clé publiée), empreinte recalculée identique, et `grants/{gid}` consommé **pour ce message précis** (`mid`).
- Empreinte (`ShareFingerprint`) : identifiant serveur du message d'origine + type + texte, ou référence complète de la pièce jointe (blob, clé, nonce) ; la pièce jointe n'est pas recopiée.
- Journal des autorisations réel (24 h).

## 5. Attaques ajoutées

| ID | Attaque | Résultat |
|---|---|---|
| AC01 | Membre exclu qui continue de lire (liste, lecture, composition) | Refusée |
| AC02 | Membre exclu qui continue d'écrire (ancienne ou nouvelle composition, se réinscrire) | Refusée |
| AC03 | Non-membre ou invité non accepté qui écrit ou lit | Refusée |
| AC04 | Message de Cercle mal formé : membre écarté, inconnu ajouté, ordre, palier, taille, champ expéditeur, horodatage, réécriture, effacement | Refusée |
| AC05 | Se coopter, inviter/exclure sans être responsable, prise de pouvoir, > 13 personnes, départ qui exclut | Refusée |
| AC06 | Création invalide (2 ou 14 personnes, doublons, membres imposés, responsable usurpé, sans quota) | Refusée |
| AC07 | Rejeu de part Shamir : réécrire, déposer au nom d'un autre, part du demandeur, non-membre, part en clair | Refusée |
| AC08 | Part hors délai, lue par un autre membre, lue après le délai | Refusée |
| AC09 | Ouverture abusive (non-membre, au nom d'un autre, délai allongé, prolongation, annulation d'autrui) | Refusée |
| AC10 | Autorisation volée (destinataire final ou tiers qui la consomme) | Refusée |
| AC11 | Autorisation réutilisée (2 messages dans un lot, consommée pour un autre message, 2e transfert, autre destinataire) | Refusée |
| AC12 | Autorisation détournée (autre destinataire, autre bénéficiaire, lecture par un tiers) | Refusée |
| Téléphone | Réponse de défi falsifiée (inconnue, autre contact, rejeu, temps impossible, expirée) ; part rejouée d'une autre ouverture, part en double, part volée, part falsifiée (engagement), 2 parts = clé fausse ; exemplaire de groupe d'un exclu ; contenu partagé modifié | Rejeté (`CirclesAttackTest`) |

Mutations ajoutées : 23 (composition, messages, invitations, exclusion, parts, délais) ; `npm run mutations` lance désormais toutes les batteries `tests/attaques*.test.js`.

## Appareils liés

Cercles, coffres, défis et partages restent sur le **téléphone principal** : un appareil lié les refuse avec un message explicite (`Direct.guard`, appelé par `Direct.ready` et `CircleEngine.be`). Détail et raisons : `docs/SECURITE.md` § 13.5. Le quota des Cercles est le compteur commun `rate/{uid}` écrit par `FirebaseTransport.withQuota` (volume des pièces jointes recopié).
