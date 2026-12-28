# Luzelle — journal des attaques

Objectif fixé par Boris : écrire un protocole de sécurité, **tenter soi-même de le pirater, corriger, recommencer** jusqu'à ne plus y arriver.

## Méthode

- **Cible** : `firebase/firestore.rules` et `firebase/storage.rules` (tout ce que le serveur fait respecter, faute de Cloud Functions sur Spark).
- **Batterie** : `firebase/tests/attaques.test.js`. 79 tests d'attaque (`A01` à `A79`, **145 tentatives** au total), qui doivent tous être refusés, et 25 tests d'usage légitime (`L01` à `L25`), qui doivent tous passer. Une règle qui bloque tout ne réussit donc pas le test.
- **Moteur** : l'émulateur officiel n'a pas pu être téléchargé dans le bac à sable (`storage.googleapis.com` bloqué par le proxy, erreur 403). J'ai écrit un interpréteur du langage des règles (`firebase/tests/lib/regles.js` : `match` imbriqués, fonctions, `let`, `get`/`getAfter`, sémantique d'erreur de `&&`/`||`, `hashing.sha256`, durées, horodatages, `diff`...). La même batterie tourne sans modification contre les **émulateurs officiels** avec `npm run test:emulateur` (workflow fourni : `firebase/ci/regles-firebase.yml`). **En CI, c'est l'émulateur qui fait foi.**
- **Contrôle de la batterie (test de mutation)** : `firebase/tests/mutations.js` affaiblit les règles une faille à la fois (30 affaiblissements) et vérifie que la batterie le détecte. Ce contrôle a révélé deux angles morts, comblés depuis (tour 4).
- **Tours** : v1 (premier jet complet) → v1.1 (correction F1) → v2 (corrections F2 à F11) → tour 3 (9 nouvelles attaques contre v2) → tour 4 (mutations) → tour 5 (purge par les clients, sans TTL).

## Déroulé

| Tour | Règles | Résultat |
|---|---|---|
| 1 | v1 | 76/78 : 2 usages légitimes cassés (bogue F1) ; toutes les attaques de la 1re liste refusées |
| 2 | v1 + 10 attaques issues de ma revue des règles | 79/88 : **6 failles réelles** (A60, A61, A62, A64, A65, A67) + 3 usages légitimes cassés |
| 2 bis | v1.1 (F1 seul) | 80/88 : **A63 réussit** (elle n'était refusée qu'à cause du bogue F1) ; A66 réussit avec le schéma de compteur v1 |
| 3 | v2 | 91/91, puis 9 nouvelles attaques (A69 à A77) : 100/100 |
| 4 | v2, test de mutation | 24/26 mutations détectées → 2 attaques renforcées (A45, A46) → **26/26** |
| 5 | v2 inchangée, purge par les propriétaires (Spark refuse le TTL) | L24, L25, A78, A79 ajoutés ; 4 mutations « suppression ouverte à tous » : **104/104 tests, 30/30 mutations** |
| Appareils | section « appareils » (devs, keys/{uid}/dev, dmail, links, reports + rcap) | 8 usages (L-D01 à L-D08) et 10 groupes d'attaques (AD01 à AD10, ~90 tentatives) dans `attaques-appareils.test.js` ; 29 mutations ajoutées : **129/129 tests, 64/64 mutations** (22/12/2026) |
| Intégration | main (appels, vidéo) + appareils + cercles, un seul modèle de compteur | `attaques-integration.test.js` (LI01-LI05, AI01-AI04) ; rcap supprimable seulement neutre (+2 mutations) : **189/189 tests, 101/101 mutations** (22/12/2026) |
| Audit indépendant | règles de main au 22/12 | `attaques-audit.test.js` : **21 attaques X01-X21 réussies** (failles) |
| Corrections serveur | `feat/fix-serveur` (23/12/2026) | 18 attaques X refusées, 3 résiduelles documentées (X16, X17, X21 : le test vérifie les bornes) ; `attaques-fixserveur.test.js` (CS01-CS15) ; moteur local étendu aux listes contraintes (`where`) : **225/225 tests, 158/158 mutations** |

## Tableau des attaques sur les règles

« Refusée » = l'attaque échoue (bon résultat). « **RÉUSSIE** » = faille.

| ID | Attaque | Avant correction (v1) | Correction | Final (v2) |
|---|---|---|---|---|
| A01 | Visiteur non connecté lit des clés | Refusée | — | Refusée |
| A02 | Compte à e-mail non vérifié publie des clés | Refusée | — | Refusée |
| A03 | Compte anonyme ou par téléphone | Refusée | — | Refusée |
| A04 | Énumérer tous les pseudos | Refusée | — | Refusée |
| A05 | Énumérer clés, boîtes, profils | Refusée | — | Refusée |
| A06 | Lire le profil privé d'autrui | Refusée | — | Refusée |
| A07 | Voler un pseudo déjà pris | Refusée | — | Refusée |
| A08 | Supprimer le pseudo d'autrui | Refusée | — | Refusée |
| A09 | Garder l'ancien pseudo en en prenant un nouveau | Refusée | — | Refusée |
| A10 | Pseudo invalide / injection de chemin (6 variantes) | Refusée | — | Refusée |
| A11 | Inscription sans déclaration 15+ | Refusée | — | Refusée |
| A12 | **Substitution de clé** : écraser / modifier / supprimer le paquet d'autrui | Refusée | — | Refusée |
| A13 | Changer sa clé d'identité en silence ou antidatée | Refusée | — | Refusée |
| A14 | Clés mal formées (taille, type, champ en trop, flottant) | Refusée | — | Refusée |
| A15 | Vider les prékeys d'autrui (sans unité, 2 pour 1) | Refusée | — | Refusée |
| A16 | Injecter une prékey piégée chez autrui | Refusée | — | Refusée |
| A17 | Aspirer toutes les prékeys | Refusée | — | Refusée |
| A18 | Lire la boîte d'un autre | Refusée | — | Refusée |
| A19 | Requête de boîte non bornée | Refusée | — | Refusée |
| A20 | Écrire sans la clé d'accès (inconnu, bloqué) | Refusée | — | Refusée |
| A21 | Usurper un expéditeur (champ `from`) / dépenser le quota d'un autre | Refusée | — | Refusée |
| A22 | Horodatage truqué (passé, futur) | Refusée | — | Refusée |
| A23 | Expiration d'un an / sans TTL / hors protocole | Refusée | — | Refusée |
| A24 | Taille non remplie ou géante | Refusée | — | Refusée |
| A25 | Types incorrects (texte en clair, état forcé) | Refusée | — | Refusée |
| A26 | Modifier / écraser le message d'autrui | Refusée | — | Refusée |
| A27 | Effacer le message d'autrui | Refusée | — | Refusée |
| A28 | Retirer après 5 min | Refusée | — | Refusée |
| A29 | Retirer un message ouvert | Refusée | — | Refusée |
| A30 | Retirer sans le secret de retrait | Refusée | — | Refusée |
| A31 | Retirer alors que le « lu » est masqué (des deux côtés) | Refusée | — | Refusée |
| A32 | Rallumer le « lu » juste avant de retirer / antidater rvAt | Refusée | — | Refusée |
| A33 | Lire un message expiré avant la purge TTL | Refusée | — | Refusée |
| A34 | Restaurer un message retiré / refus sans signature / accusé par un tiers | Refusée | — | Refusée |
| A35 | 61e envoi en 10 min | Refusée | — | Refusée |
| A36 | Amplification : 2 messages pour 1 unité dans un lot | Refusée | — | Refusée |
| A37 | Remettre son compteur à zéro (5 variantes) | Refusée | — | Refusée |
| A38 | Demandes de contact abusives | Refusée | — | Refusée |
| A39 | Identifiant devinable ou injection (5 variantes) | Refusée | — | Refusée |
| A40 | Lire un morceau de pièce jointe expiré | Refusée | — | Refusée |
| A41 | Morceau géant / non standard / 5000 morceaux | Refusée | — | Refusée |
| A42 | Écrire dans la pièce jointe d'autrui | Refusée | — | Refusée |
| A43 | Morceau hors limites | Refusée | — | Refusée |
| A44 | Réécrire un morceau (substitution) | Refusée | — | Refusée |
| A45 | **Rejouer** une autorisation de partage ; la reconsommer | Refusée (rejeu) ; reconsommation non testée en v1 | Test renforcé au tour 4 (mutation survivante) | Refusée |
| A46 | **Élargir** une autorisation (destinataire, empreinte, durée), y compris en la consommant | Refusée ; « élargir en consommant » non testé en v1 | Test renforcé au tour 4 (mutation survivante) | Refusée |
| A47 | Utiliser l'autorisation destinée à un autre | Refusée | — | Refusée |
| A48 | Autorisation expirée | Refusée | — | Refusée |
| A49 | Transfert marqué sans consommer l'autorisation | Refusée | — | Refusée |
| A50 | Forger une autorisation au nom de l'auteur | Refusée | — | Refusée |
| A51 | Lire l'autorisation d'autrui | Refusée | — | Refusée |
| A52 | Lire le coffre d'un Cercle étranger | Refusée | — | Refusée |
| A53 | S'ajouter à un Cercle | Refusée | — | Refusée |
| A54 | Retour arrière de version / seuil à 1 | Refusée | — | Refusée |
| A55 | Lire les signalements | Refusée | — | Refusée |
| A56 | Signaler au nom d'un autre | Refusée | — | Refusée |
| A57 | Storage : lire un objet expiré | Refusée | — | Refusée (moteur local ; non simulable dans l'émulateur, test ignoré là-bas) |
| A58 | Storage : géant, mauvais type, non vérifié, propriétaire usurpé, écrasement | Refusée | — | Refusée |
| A59 | Requête de groupe de collections (toutes les boîtes, toutes les prékeys) | Refusée | — | Refusée |
| A60 | **Thésauriser des pseudos** en supprimant puis recréant son profil | **RÉUSSIE** | F3 : supprimer son profil oblige à libérer le pseudo dans le même lot | Refusée |
| A61 | **Ajouter un morceau après l'expiration** d'une pièce jointe | **RÉUSSIE** | F4 : création de morceau seulement si l'en-tête a moins de 24 h | Refusée |
| A62 | **Lire les réglages de boîte d'autrui** (statut « lu », date de bascule) | **RÉUSSIE** | F5 : `mail/{uid}` lisible par son titulaire seulement (les règles le lisent via `get()`) | Refusée |
| A63 | **Marquer « ouvert » alors que le « lu » est masqué** (l'expéditeur relit le document et voit la lecture) | Refusée en v1 par accident (bogue F1), **RÉUSSIE** en v1.1 | F6 : état `o` permis seulement si le « lu » est visible | Refusée |
| A64 | **Membre malveillant** : exclure les autres, coopter des complices, changer le seuil | **RÉUSSIE** | F7 : composition et seuil immuables, départ volontaire seulement | Refusée |
| A65 | **Épuiser le quota journalier** du projet Spark avec un seul compte (8 640 unités par jour possibles) | **RÉUSSIE** | F8 : 2e fenêtre de 24 h, 600 unités au plus | Refusée |
| A66 | **Étiquette géante** (500 Ko) dans le compteur | **RÉUSSIE** (schéma v1) | F9 : `m` limité à 120 caractères | Refusée |
| A67 | Libérer son pseudo en le gardant dans son profil (pseudo fantôme) | **RÉUSSIE** | F11 : libération seulement si le profil ne pointe plus dessus | Refusée |
| A68 | Marquer « ouvert » le message d'autrui | Refusée | — | Refusée |
| A69 | Rejouer le secret de retrait d'un message sur un autre | (tour 3) | — | Refusée |
| A70 | Retrait qui laisse le contenu sur le serveur | (tour 3) | — | Refusée |
| A71 | Activer le « lu » sans horodatage serveur | (tour 3) | — | Refusée |
| A72 | « Brûler » l'autorisation d'autrui | (tour 3) | — | Refusée |
| A73 | L'expéditeur restaure un message retiré | (tour 3) | — | Refusée |
| A74 | Compte non vérifié qui connaît l'identifiant d'un message | (tour 3) | — | Refusée |
| A75 | Changer de pseudo sans libérer l'ancien | (tour 3) | — | Refusée |
| A76 | Second compteur pour doubler son quota | (tour 3) | — | Refusée |
| A77 | Changer le seuil d'un Cercle en le quittant / exclure en partant | (tour 3) | — | Refusée |
| A78 | Purger (supprimer) les pièces jointes d'autrui : en-tête, morceau, ou destinataire du blob | (tour 5) | — | Refusée |
| A79 | Purger l'autorisation d'autrui (tiers, destinataire final), la boîte ou les demandes d'autrui | (tour 5) | — | Refusée |

### Usages légitimes cassés par v1 (bogues de disponibilité)

| ID | Usage | v1 | Correction | Final |
|---|---|---|---|---|
| L09 / L11 | Ouvrir un message ; retirer puis accuser réception | **Refusé** | F1 : la règle de mise à jour exigeait la présence de tous les champs possibles (`rr`, `ack`...) ; chaque transition décrit désormais elle-même les champs qu'elle peut toucher | Autorisé |
| L15 | Créer une autorisation de partage | **Refusé** (égalité exacte `exp == request.time + 10 min`, impossible pour un client qui ne connaît pas l'heure du serveur à la milliseconde) | F2 : `exp` entre +9 et +10 min ; consommation bornée aussi par `at + 10 min` (heure serveur) | Autorisé |
| — | Données minimales | Le profil serveur contenait `adult` | F10 : supprimé du serveur (le défi 18+ est une fonction locale ; moins de données = moins de fuite) | — |

### Test de mutation (final)

```
30/30 mutations détectées
(vérification e-mail, liste des pseudos, clés d'autrui, ikAt libre, prékey sans unité, boîte lisible,
 clé d'accès ignorée, horodatage client, padding, délai de retrait, secret de retrait, « lu » masqué ×2,
 lecture après expiration, plafond de quota, amplification par lot, remise à zéro, autorisation rejouable,
 autorisation élargissable, transfert sans consommation, composition de coffre, morceau d'autrui,
 thésaurisation, réglages publics, signalements lisibles, « ouvert » malgré « lu » masqué,
 suppression ouverte à tous : en-tête de blob, morceau, autorisation, demande)
```

### Sortie finale de la batterie

```
$ npm test
# moteur de règles : local
# tests 100
# suites 8
# pass 100
# fail 0
```

---

## Attaques sur le protocole lui-même

Ces attaques ne se jouent pas dans les règles Firebase ; la parade est cryptographique ou côté appli (`app/`).

| Attaque | Parade | Statut |
|---|---|---|
| **Rejeu** d'une enveloppe (le serveur ou un contact recopie un ancien `env` dans un nouveau message) | Double Ratchet : chaque clé de message ne sert qu'une fois et est détruite ; un message rejoué ne déchiffre plus (`DuplicateMessageException`) → ignoré en silence | Couvert par libsignal (l'appli doit traiter l'exception comme un « rien ») |
| **Réordonnancement / retard** | Compteurs de chaîne du ratchet : les messages hors ordre sont acceptés une seule fois (clés sautées bornées à 2000), l'ordre d'affichage suit l'horodatage de l'auteur (chiffré) | Couvert par libsignal |
| **Suppression / rétention** de messages par le serveur | Impossible à empêcher ; détectable : trous dans les compteurs → mention « un message n'a pas pu être livré » | Risque résiduel (détectable) |
| **Substitution de clé** (serveur compromis ou compte volé publie une fausse `ik`) | Épinglage TOFU, `ikAt` daté par le serveur, alerte bloquante, numéros de sécurité et QR en face à face, sceau « vérifié » | Couvert si l'utilisateur vérifie en face à face ; sinon alerte visible |
| **Prékey signée forgée** | `spkSig` / `pqSig` vérifiées avec `ik` avant usage (libsignal le fait dans `SessionBuilder.process`) | Couvert par libsignal |
| **Rabaissement post-quantique** (le serveur retire `pq`) | Refuser tout paquet sans prékey Kyber (PQXDH obligatoire, pas de repli X3DH) | À imposer dans `app/` (refus du paquet incomplet) |
| **Vidage des prékeys** puis attaque sur le premier message | Quota d'unités, repli sur la prékey Kyber de dernier recours, rotation hebdomadaire de `spk` | Couvert (sécurité du 1er message un peu moindre) |
| **Métadonnées de taille** | 5 paliers de remplissage vérifiés par le serveur ; pièces jointes au multiple de 256 Kio | Couvert à la granularité des paliers |
| **Métadonnées d'expéditeur** | Enveloppe scellée ; une seule clé d'accès par boîte (pas de signature par contact) ; `rate.m` effacé après envoi | Partiel : Firebase voit le compte authentifié qui écrit (§ 9 de SECURITE.md) |
| **Corrélation temporelle** (A écrit, B lit 2 s plus tard) | Aucune parade forte sans réseau de mélange ; atténuation : relève groupée par WorkManager | Risque résiduel |
| **Horloge du client truquée** (prolonger un message, rouvrir la fenêtre de retrait) | Toutes les décisions horaires du serveur utilisent `request.time` ; `at` est imposé à l'heure serveur ; l'appli efface sur la base de `at` serveur | Couvert (A22, A23, A28, A33) |
| **Horloge du téléphone reculée** pour prolonger la lecture locale | L'effacement local utilise `at` serveur et l'horloge monotone (`SystemClock.elapsedRealtime`) depuis la réception | À implémenter dans `app/` |
| **Usurpation dans l'enveloppe scellée** (fausse identité d'expéditeur à l'intérieur) | L'identité est prouvée par le déchiffrement Signal dans la session liée à cette `ik` ; sinon message rejeté | Couvert par conception (à implémenter tel quel dans `app/`) |
| **Retrait abusif** (un tiers retire le message d'un autre) | Secret de retrait r (SHA-256 vérifié par les règles) | Couvert (A30, A69) |
| **Fuite de lecture par l'échec d'un retrait** | « Lu masqué = pas de retrait » dans les deux sens, réglages privés, état `o` interdit si masqué | Couvert (A31, A32, A62, A63) |
| **Faux accusé de retrait** (le destinataire prétend avoir détruit) | `ack` signé par l'`ik` du destinataire, vérifié par l'expéditeur ; mais un destinataire malveillant peut mentir sur sa propre destruction | Inhérent (le destinataire contrôle son téléphone) |
| **Transfert sans consentement** | Autorisation signée par l'auteur, usage unique, 10 min, empreinte, vérifiée par le serveur (consommation) et par le téléphone final (signature) | Couvert pour l'affichage « partagé avec accord » ; la recopie manuelle reste possible |
| **Part Shamir interceptée** | Parts envoyées uniquement par messages Signal ; il en faut 3 sur 5 ; approbation sur chaque téléphone | Couvert |
| **APK repackagé qui ignore les délais** | Tout délai et toute règle sont vérifiés par le serveur ; App Check en mode « appliquer » | Couvert côté serveur ; App Check à activer dans la console |
| **Bruit du puzzle qui fuit le clair** | Bruit dérivé du chiffré uniquement (HKDF du hachage de `env`) ; aucun pixel clair avant déverrouillage | Couvert par conception (à vérifier en revue de `app/`) |
| **Notification qui fuit** | Texte générique, `VISIBILITY_SECRET` | À vérifier dans `app/` |

---

## Vidéo et suppression du compte (branche feat/video, 22/12/2026)

Batterie dédiée : `firebase/tests/attaques-video.test.js` (8 usages légitimes LV01-LV08, 11 attaques AV01-AV11) ; 13 mutations ajoutées en fin de `tests/mutations.js`, toutes tuées (48/48 au total, moteur local).

| Attaque | Parade |
|---|---|
| En-tête de pièce jointe sans réservation de volume, ou réservation inexacte (moins ou plus que `n`) — AV01, AV02 | `reserveMorceaux(n)` : `cn` après le lot = `cn` avant + `n` exactement (ou nouvelle fenêtre ouverte à `n`) |
| Dépasser 192 Mio par 24 h — AV03 | `cn <= 768` |
| Remettre le volume à zéro : effacer `cs`/`cn`, rouvrir la fenêtre avant l'échéance, décrémenter, antidater, modifier sans unité — AV04 | `volumeAvance()` : champs indélébiles, fenêtre neuve seulement si échue, croissance de +1 à +64 seulement |
| Effacer puis réécrire un morceau sans payer ; morceau créé dans le lot qui supprime l'en-tête — AV05, AV06 | morceau supprimable seulement avec son en-tête (`!existsAfter`) ; création contrôlée sur l'état APRÈS le lot (`getAfter`) |
| Deux en-têtes pour une seule unité — AV07 | une étiquette par lot (`unite`) |
| Réservation géante glissée dans un message, compteur créé gonflé ou antidaté, `cs` sans `cn` — AV08 | +64 au plus par lot ; création : `cs == request.time`, `cn <= 64` ; `cs` et `cn` vont ensemble |
| Supprimer un compteur actif (même sous couvert de suppression de compte) pour le remettre à zéro — AV09 | suppression seulement si le compteur est neutre (toutes fenêtres échues) |
| Supprimer le compteur d'autrui, ou un morceau orphelin d'autrui — AV10, AV11 | titulaire seulement ; la règle lit l'en-tête (absent ⇒ refus) |

---

## Tour « appareils et modération » (22/12/2026)

Batterie : `firebase/tests/attaques-appareils.test.js` (règles) + tests JVM `DeviceListTest`, `LinkProtocolTest`, `EvidenceSealerTest` (protocole). Détails : `docs/SECURITE.md` § 13-14, `docs/MODERATION.md`.

| ID | Attaque | Résultat |
|---|---|---|
| AD01 | Appareil fantôme par écriture de la liste d'autrui (création, écrasement, suppression) | Refusée |
| AD02 | Liste : saut de version, retour arrière, rejeu, horodatage client, nom d'appareil en clair, signature tronquée, liste géante ou en texte, création à une version arbitraire | Refusée |
| AD03 | Paquet de clés d'appareil chez autrui (dépôt, remplacement, révocation), appareil 1 / 6 / 0 / x / 22, champ en trop, tailles | Refusée |
| AD04 | Copie pour un appareil : sans clé d'accès, clé tronquée, boîte d1 / d6 / items / D2, champ expéditeur, taille non remplie, antidatée, état forcé, expiration lointaine, sans quota, identifiant devinable | Refusée |
| AD05 | Lire la boîte d'appareil d'autrui, liste non bornée, lecture après 24 h, groupe de collections, suppression par un tiers | Refusée |
| AD06 | Copie : ouverture par un tiers, retrait sans secret / sans effacer / après 5 min / « lu » masqué (des deux côtés), ouverture publiée malgré « lu » masqué, accusé par un tiers, restauration | Refusée |
| AD07 | Liaison : lecture ou réponse par un tiers, réponse principale avant celle du nouvel appareil, 2e réponse (substitution), clé éphémère remplacée, après 10 min, secret du QR envoyé au serveur, réponse géante | Refusée |
| AD08 | 11e signalement en 24 h, sans compteur de plafond, compteur supprimé / anticipé / décrémenté / antidaté / d'autrui / avec champ en trop | Refusée |
| AD09 | Preuves de taille libre ou géante, sans repère de clé, repère de 32 octets, repère sans preuve, contenu en clair, preuve en texte | Refusée |
| AD10 | Signaler au nom d'autrui, se signaler soi-même, motif inventé, horodatage client, identifiant devinable ; lire, effacer ou modifier un signalement | Refusée |
| — | **Appareil fantôme côté protocole** : liste non signée, signée par une autre clé, altérée, signée sans séparation de domaine, d'un autre compte, version maquillée, ancienne version rejouée | Refusée par les clients (`DeviceListTest`) |
| — | QR de liaison photographié à distance (réponse plus rapide qu'un vrai appareil) | Code de 6 chiffres lié à la clé du nouvel appareil, tapé sur le principal (`LinkProtocolTest`) |
| — | Preuves de signalement altérées ou ouvertes avec une autre clé | Refusée (GCM, repère `k`) (`EvidenceSealerTest`, `tools/moderation/test_preuves.py`) |

Risque résiduel nouveau : un voleur du mot de passe peut **supprimer** la liste d'appareils ou les paquets (déni de service, les messages ne vont plus qu'au téléphone principal), jamais ajouter un appareil qui lise.

---

## Tour « cercles » (vague 2)

Section `// ===== cercles =====` des règles (Cercles, messages de groupe, ouverture de coffre) et partage entre contacts réels : 8 usages légitimes (LC01-LC08) et 12 attaques (AC01-AC12, 80 tentatives) dans `firebase/tests/attaques-cercles.test.js`, 23 mutations supplémentaires, toutes détectées. Détail : `docs/CERCLES.md` § 5.

---

## Intégration (branche feat/integration, 22/12/2026)

Fusion de main (appels, vidéo, suppression du compte), feat/appareils et feat/cercles. **Un seul modèle de compteur** : `rate/{uid}` (unités 60 / 10 min et 600 / 24 h, étiquette exacte, volume `cs`/`cn`) pour tout ce qui coûte — messages, copies d'appareils, Cercles, coffres, ouvertures, signalements, pièces jointes —, écrit par un seul code client (`FirebaseTransport.withQuota`, réutilisé par `FirebaseCircleBackend`) ; `rcap/{uid}` s'y ajoute pour les signalements. Les deux ne sont supprimables (suppression du compte) qu'une fois neutres.

| ID | Attaque | Parade |
|---|---|---|
| AI01 | Remettre le volume des pièces jointes à zéro en passant par une autre fonctionnalité (création de Cercle, copie d'appareil, signalement qui réécrit le compteur sans `cs`/`cn`) | `volumeAvance()` s'applique à toute mise à jour du compteur |
| AI02 | Payer un seul objet pour deux fonctionnalités (Cercle + copie d'appareil dans le même lot) | une étiquette par lot (`unite`) |
| AI03 | Remettre à zéro un plafond de signalements actif sous couvert de suppression du compte | `rcap` supprimable seulement fenêtre échue |
| AI04 | Supprimer la boîte d'appareil ou la liste d'appareils d'autrui sous couvert de suppression du compte | titulaire seulement |

Bogue évité : avant l'intégration, `FirebaseCircleBackend` réécrivait le compteur sans `cs`/`cn` ; avec le modèle de la vidéo, toute action de Cercle aurait été refusée dès la première pièce jointe envoyée (LI01-LI04).

---

## Corrections serveur de l'audit (branche feat/fix-serveur, 23/12/2026)

Batterie de l'auditeur : `firebase/tests/attaques-audit.test.js`. Garde-fous ajoutés : `firebase/tests/attaques-fixserveur.test.js`. Détail des corrections : `docs/SECURITE.md` § 15 et « Suivi des corrections serveur » du rapport d'audit.

| ID | Attaque | Avant | Correction | Après |
|---|---|---|---|---|
| X01 | Morceau « 00 » en plus de « 0 » (2 pour 1 réservé) | **RÉUSSIE** | Indice canonique `0`…`63` | Refusée |
| X02 | 200 écritures gratuites (liste d'appareils, clé d'accès) | **RÉUSSIE** | Unité exigée sur toute écriture répétable ; étiquette effacée une seule fois ; nouvelle fenêtre seulement si le compteur est réécrit dans le lot | Refusée (0 écriture gratuite sur 260) |
| X03 | Un tiers relit 500 fois un morceau de 256 Kio | **RÉUSSIE** | Lecteurs déclarés `r` (empreintes salées par bid) | Refusée pour un tiers ; relectures par un lecteur légitime : **résiduel R1** |
| X04 | Invitations de Cercle modifiées en boucle | **RÉUSSIE** | Unité `i:` par transition | Refusée |
| X05 | Changements de pseudo en boucle | **RÉUSSIE** | Unité `h:` | Refusée |
| X06 | Prékeys lues une à une | **RÉUSSIE** | `get` au titulaire seul | Refusée |
| X07 | L'auteur lit `mid` dans l'autorisation puis `ak` chez le destinataire | **RÉUSSIE** | `mh` = SHA-256(mid) | Refusée |
| X08 | … puis écrit chez lui | **RÉUSSIE** | Conséquence de X07 ; `mid` en clair interdit | Refusée |
| X09 | Un membre supprime le coffre | **RÉUSSIE** | Créateur seul + pierre tombale | Refusée |
| X10 | Un membre écrase le contenu | **RÉUSSIE** | Contenu immuable | Refusée |
| X11 | Suppression puis recréation au même `vid` | **RÉUSSIE** | Pierre tombale `vtomb/{vid}` | Refusée |
| X12 | Ouverture reprise : parts d'autrui relisibles | **RÉUSSIE** | Part lisible/listable si `at` ≥ ouverture courante | Refusée |
| X13 | Liste d'appareils v1 rejouée après v5 | **RÉUSSIE** | Plancher `devv/{uid}` | Refusée |
| X14 | Retrait avec `env = ""` | **RÉUSSIE** | `env` octets vides | Refusée |
| X15 | Coffre `[eve, eve, eve, alice]` | **RÉUSSIE** | `sansDoublon` | Refusée |
| X16 | Liste d'appareils d'autrui lisible | **RÉUSSIE** | — (les contacts doivent la lire) | **Résiduel** : bornes testées (plancher illisible, aucune écriture, pas d'énumération) |
| X17 | Paquets d'appareils d'autrui lisibles | **RÉUSSIE** | — (idem) | **Résiduel** : bornes testées |
| X18 | En-tête de pièce jointe : `o` = expéditeur | **RÉUSSIE** | En-tête au propriétaire seul | Refusée |
| X19 | Liste des messages de Cercle de plus de 24 h | **RÉUSSIE** | La requête doit prouver `at > maintenant - 24 h` | Refusée |
| X20 | Pas de TTL pour `d2`-`d5`, `opens`, `parts`, `links` | **RÉUSSIE** | TTL déclaré ; `exp` obligatoire sur `parts` et `links` | Refusée |
| X21 | L'invité lit la composition | **RÉUSSIE** | — (consentement éclairé) | **Résiduel** : bornes testées (ni message, ni liste, ni complice, accès perdu après refus) |

Mutations ajoutées : 61 (dont 4 équivalentes écartées, justifiées dans `mutations.js`) ; 158/158 détectées.

## Risques résiduels (honnêtes)

Ce que ni les règles ni le protocole ne peuvent fermer avec Firebase Spark :

1. **Armée de faux comptes** : chaque compte a ses quotas, mais les limites Spark sont **par projet** (≈ 50 000 lectures et 20 000 écritures par jour). Les **lectures ne sont pas limitables** par des règles. Parades : e-mail vérifié, App Check, surveillance, désactivation des comptes depuis la console. La vraie solution demande un serveur (Blaze + Cloud Functions ou petit serveur).
2. **App Check non testable automatiquement** (ni dans les règles, ni dans l'émulateur) : à activer et contrôler à la main dans la console.
3. **Métadonnées** : Google voit le compte qui écrit, l'heure, la boîte de destination, l'adresse IP. L'enveloppe scellée protège la base stockée, pas le trafic en direct.
4. **Âge déclaratif** (15+ et 18+).
5. **Capture analogique** de l'écran par un autre appareil ; **recopie** d'un contenu partagé.
6. **Destinataire malveillant** : peut refuser un retrait ou mentir sur la destruction.
7. **Compte volé** : nouvelle `ik` possible, mais datée et signalée à tous les contacts.
8. **Liste de sa propre boîte** : le titulaire peut voir ses propres documents expirés tant qu'il ne les a pas purgés (les règles ne filtrent pas une liste sur l'heure). Sans conséquence pour les tiers ; l'appli les ignore et les supprime.
9. **Purge physique** : le forfait Spark refuse les politiques TTL (« billing disabled »). La suppression physique est donc faite **par les propriétaires** (seuls autorisés par les règles) : le destinataire purge sa boîte et ses demandes, l'expéditeur ses pièces jointes (en-tête + morceaux dans un même lot), l'auteur et le bénéficiaire leurs autorisations — à chaque déverrouillage (au plus 1×/h) et par la tâche de fond (au plus 1×/6 h). Un document expiré **peut donc rester stocké** (chiffré, et illisible : lecture refusée par les règles après 24 h) tant qu'aucun propriétaire n'ouvre l'appli ; un compte abandonné laisse ses documents indéfiniment. Les messages envoyés chez autrui ne peuvent être purgés que par leur destinataire. Le projet est en Blaze depuis le 23/12/2026 : TTL déclaré pour tous les groupes qui expirent (voir « Corrections serveur »), politiques à créer dans la console.
10. ~~**Vandalisme d'un coffre** par un membre~~ : corrigé (contenu immuable, X10).
11. **Fidélité du moteur local** : les résultats ci-dessus viennent de mon interpréteur de règles. Ils doivent être confirmés par `npm run test:emulateur` en CI (workflow fourni) avant tout déploiement. Points connus : listes contraintes évaluées sur le document « pire cas » permis par les `where` de la requête ; comptage des accès documents approximatif ; A57 (Storage, objet expiré) non simulable dans l'émulateur.

## Intrusion du 28 décembre 2026 (0.3.2)

Trois attaquants simulés : serveur (règles et fonctions), contact ou serveur malveillant (vrai code, faux serveur), téléphone (APK 0.3.1 ouvert).
Tests permanents : `app/src/test/.../intrusion/`, `firebase/tests/attaques-intrusion-serveur.test.js`, `functions/src/test/intrusion.test.js`.

| Gravité | Attaque qui réussissait | Correction |
|---|---|---|
| Critique | Mot de passe volé : faux téléphone principal, contacts de la tablette remplacés sans alerte | Clé du compte **épinglée** exigée (`DeviceHooks.cleDuCompte`) |
| Élevée | Boîte aveuglée par 200 messages d'identifiants bas | Lecture du plus récent au plus ancien, puis page par page |
| Élevée | Demandes de contact bouchées par un inconnu | Expéditeur sans clés publiées (confirmé par le serveur) : effacé |
| Élevée | Coffre d'un Cercle détruit par un seul membre | Une part ne se remplace jamais ; seul le créateur en distribue |
| Élevée | Contact scanné, clé remplacée sans alerte | Alerte et envoi bloqué, comme pour un contact actif |
| Élevée | APK debug signé avec la clé de l'appli, téléchargeable : lecture des données avec un câble | Plus d'APK debug ; version supérieure, donc les anciens ne s'installent plus par-dessus |
| Élevée | Clé de signature dans un cache public à la CI | Empreinte vérifiée ; chiffrement par `TS_CLE_PHRASE` (à créer) |
| Moyenne | Pseudo mensonger dans un QR | Pseudo vérifié auprès du serveur |
| Moyenne | Fausse mention « partagé avec l'accord de… » ; texte transféré modifiable après coup | Mention hors de la bulle ; transfert non modifiable |
| Moyenne | Quota d'envoi vidé par les réponses automatiques | Une réponse par contact et par sorte toutes les 10 min |
| Moyenne | Pétales : même vidéo téléchargée 96 fois | Pièce jointe déjà citée refusée ; 192 Mio par personne |
| Moyenne | Stockage gonflé, documents de 1 Mo pour une unité | Champs bornés à la réception et dans les règles |
| Moyenne | Clavier qui apprend les messages ; copie locale de Firestore gardée après suppression | `ClavierDiscret`, `viderCacheFirestore` |
| Moyenne | Storage ouvert à tout compte vérifié, sans quota | Fermé |
| Faible | Message recopié d'un Cercle à l'autre, Cercle dissous repris, parts gratuites, purge affamée, superpositions, restes de PDF | Corrigés |
| Précaution | Image reçue d'un autre format ou démesurée | JPEG de 8 192 px au plus |

Restent possibles : un contact peut faire perdre un message en recopiant son exemplaire dans un autre Cercle ; lectures répétées par un compte vérifié (App Check non imposé : l'appli n'est pas sur le Play Store) ; `PdfRenderer` dans le processus de l'appli ; version d'une sauvegarde ramenée à 1 par un voleur du mot de passe qui supprime et recrée le compte (la date affichée avant la restauration le montre).
