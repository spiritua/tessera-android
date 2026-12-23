# Tessera — signalements et modération

> Code : `app/…/moderation/` (EvidenceSealer, ModerationKey, ReportService), écran `ReportScreen`
> (`ui/screens/DeviceScreens.kt`), règles `reports` et `rcap` (section « appareils » de
> `firebase/firestore.rules`), outils hors ligne `tools/moderation/`.

## 1. Principe

Tessera ne peut lire aucun message. Pour qu'un signalement serve à quelque chose, **c'est la personne qui signale qui choisit** 1 à 10 messages reçus de la personne signalée (depuis un message ouvert : « Signaler ce message », ou depuis la fiche du contact : « Signaler »).

1. Les messages choisis sont déchiffrés **sur son téléphone** (pièces jointes téléchargées et déchiffrées si elles tiennent dans 768 Kio au total ; sinon nom, type et taille seulement).
2. Ils sont **rescellés** pour la **clé publique de modération** embarquée dans l'appli (X25519 → HKDF-SHA256 → AES-256-GCM, format « TSV1 » détaillé dans `EvidenceSealer.kt`), remplis à une taille fixe (16, 64, 256 ou 768 Kio).
3. Le document `reports/{rid}` contient : auteur (`by`), personne signalée (`t`), motif (`r`), heure serveur (`at`), preuves scellées (`ev`) et repère de clé (`k`, 8 octets). Aucun client ne peut le lire, le modifier ou l'effacer (règles) ; seule la modération y accède avec un compte de service.
4. Option **« Bloquer aussi »** (activée par défaut) : nouvelle clé d'accès de boîte, remise aux autres contacts (sur un appareil lié : à faire depuis le téléphone principal).

Contenu des preuves (JSON) : version, uid et pseudo du signaleur, uid, pseudo et **clé d'identité épinglée** de la personne signalée, motif, commentaire (1000 caractères), date, et pour chaque message : identifiant, date d'envoi, type, mode de lecture, texte (8000 caractères) ou pièce jointe.

## 2. Anti-abus

- **Plafond** : 10 signalements par 24 h et par compte (`rcap/{uid}`, vérifié par les règles dans le même lot que le signalement, impossible à remettre à zéro : supprimable seulement une fois sa fenêtre de 24 h échue, lors de la suppression du compte) **en plus** de l'unité de quota générale.
- Signaler au nom d'autrui, se signaler soi-même, inventer un motif, joindre des preuves de taille libre ou un champ en clair : refusé (attaques AD08 à AD10, `firebase/tests/attaques-appareils.test.js`).
- **Limite honnête** : les preuves sont *déclaratives*. Le serveur ne peut pas prouver qu'un message a vraiment été envoyé par la personne signalée (pas de « franking » à la Facebook : il faudrait un serveur qui contresigne chaque message). Un signaleur pourrait fabriquer de faux messages. La modération doit donc croiser : plusieurs signalements indépendants, cohérence des dates, clé d'identité de la personne signalée.

## 3. Clé de modération : génération HORS LIGNE par Boris

La clé privée **n'existe nulle part** dans ce dépôt, sur GitHub, sur Firebase ou chez Claude. Tant que `ModerationKey.PUBLIC_KEY_B64` est vide, l'appli envoie les signalements **sans preuves** et le dit à l'écran.

### Méthode simple (Windows, sans Python) : `tools/moderation/generer-cle.html`

Page autonome : aucune ressource externe, aucun réseau (politique de sécurité du contenu `connect-src 'none'`), fonctionne en double-cliquant le fichier (Edge, Chrome ou Firefox à jour).

1. Copier `generer-cle.html` et `lire-signalement.html` sur une clé USB (depuis GitHub : bouton « Download raw file » de chaque fichier).
2. **Couper internet** (mode Avion), double-cliquer `generer-cle.html`. La page affiche un bandeau rouge tant que le navigateur se croit en ligne.
3. Cocher les 4 cases, choisir une **phrase de passe** de 16 caractères ou plus (idéal : 5 ou 6 mots sans rapport), l'écrire sur papier.
4. « Créer la clé de modération » : la page génère la paire X25519, chiffre la clé privée, **rouvre le fichier pour le vérifier**, télécharge `cle-moderation-luciole-<k>.json` et affiche la **clé publique** (base64, 32 octets) avec un bouton « Copier ».
5. Faire **deux copies** à deux endroits différents : clés USB, ou (sans clé USB ni câble) le **QR code** affiché par la page, scanné avec l'appareil photo du téléphone et collé dans un fichier du stockage interne (jamais de capture d'écran, ni Google Keep, ni message). Le QR contient le fichier chiffré compacté (JSON minifié, ASCII) ; trop long, il est découpé en « LUCIOLE-CLE 1/2… ». `lire-signalement.html` et « J'ai déjà un fichier de clé » acceptent ce texte collé. Supprimer le fichier de Téléchargements, vider la Corbeille (et OneDrive si Téléchargements y est synchronisé). Ne jamais l'envoyer ni le mettre dans un cloud.
6. Envoyer la **clé publique** (pas secrète) à Claude, ou la coller dans `app/src/main/java/com/spiritua/tessera/moderation/ModerationKey.kt` (`PUBLIC_KEY_B64`), committer, publier une version de l'appli.

Format du fichier de clé (`tools/moderation/tessera_cle.py`, `web/crypto.js`) : JSON `tessera-cle-moderation` v1, clé de chiffrement = PBKDF2-HMAC-SHA256 (phrase normalisée NFC, sel 16 octets, **1 000 000 itérations**), clé privée brute chiffrée en **AES-256-GCM** avec, en données associées, la clé publique (une substitution est détectée).

### Méthode Python (Linux / Tails)

```
python3 tools/moderation/generer_cle.py /media/usb1/cle_moderation.json
```

Même format que la page. L'ancien format PEM (PKCS#8 de `cryptography`, seulement 2 048 itérations PBKDF2) reste lisible par les deux outils, mais ne doit plus être produit.

### Perte, vol, rotation

Perdre la clé privée (ou la phrase) = ne plus pouvoir lire les preuves déjà reçues. **Rotation** (clé compromise, ou tous les 2 ans) : générer une nouvelle paire, remplacer la clé publique, garder l'ancienne clé privée tant que des signalements portant son `k` existent (12 mois).

## 4. Lire un signalement (client de modération)

Le « client modérateur » est un ensemble de scripts sur l'ordinateur de modération de Boris (jamais dans l'appli) :

1. Créer un **compte de service** dédié dans Google Cloud (*IAM → Comptes de service*), avec le seul rôle **« Utilisateur Cloud Datastore »** (lecture/écriture Firestore) ; télécharger sa clé JSON sur l'ordinateur de modération, chiffrée au repos. Elle donne accès à toute la base : ne jamais la publier, la révoquer en cas de doute.
2. Exporter : `python3 tools/moderation/purger_signalements.py --exporter signalements/` → `<rid>.json` (méta-données) et `<rid>.bin` (preuves scellées).
3. Sur la machine hors ligne, au choix :
   - **sans Python** : double-cliquer `tools/moderation/lire-signalement.html`, choisir le fichier de clé, taper la phrase de passe, puis choisir un ou plusieurs `<rid>.bin` (ou coller le champ `ev` en base64). La page affiche motif, commentaire, signaleur, personne signalée et sa clé d'identité, chaque message avec son **engagement** (valide / invalide / absent, § 6), les photos et vocaux, et propose d'enregistrer les pièces jointes. Tout le contenu du signalement est traité comme non fiable (affiché en texte, jamais interprété) ;
   - **avec Python** : `python3 tools/moderation/ouvrir_signalement.py cle_moderation.json signalements/<rid>.bin sortie/`.
4. Contenu illégal (pédocriminalité, terrorisme) : ne pas le conserver ni le transmettre soi-même au-delà du nécessaire ; signaler sur **PHAROS** (internet-signalement.gouv.fr) et suivre la procédure légale (`docs/legal/`).

## 5. Purge après 12 mois

Les signalements sont gardés **12 mois** au plus (preuve en cas de récidive ou de demande judiciaire), puis effacés par le client de modération :

```
python3 tools/moderation/purger_signalements.py --purger --essai   # compte, sans rien effacer
python3 tools/moderation/purger_signalements.py --purger           # efface reports/* dont at < maintenant − 365 j
```

À lancer **au moins une fois par mois** (rappel d'agenda). Le script efface aussi les compteurs `rcap` périmés. Les exports locaux (`signalements/`) doivent suivre la même règle : les supprimer après traitement et au plus tard à 12 mois. Sur Blaze, une politique TTL sur un champ d'expiration pourrait automatiser cette purge.

Formats testés : `python3 -I tools/moderation/test_preuves.py` et `python3 -I tools/moderation/test_franking.py` (Python), `EvidenceSealerTest`, `FrankingTest` et `PageInteropTest` (JVM, CI), et **de bout en bout** `node tools/moderation/tests/test_pages.mjs` : clé créée par la logique embarquée dans les pages → lue par Python → preuves scellées comme l'appli avec engagements XEdDSA → ouvertes et vérifiées par la page (et l'inverse), refus des altérations, de la mauvaise phrase et d'une autre clé (workflow « Outils de modération »). Les deux pages embarquent `tools/moderation/web/crypto.js` : après toute modification, `python3 -I tools/moderation/web/construire.py`.

**Limite restante** : l'export des signalements depuis Firestore (`purger_signalements.py --exporter`) exige encore Python et un compte de service, sur un ordinateur connecté. Les pages ne s'occupent que de la partie hors ligne.

## 6. Engagements d'expéditeur : preuves vérifiables (audit AUD-10)

Avant l'audit, un signaleur qui modifiait l'appli pouvait fabriquer des « messages reçus ». Désormais chaque texte, photo, vocal et fichier porte un **engagement signé par son expéditeur** (`moderation/Franking.kt`) ; `ouvrir_signalement.py` le vérifie et affiche, pour chaque message, `"engagement"` :

- **valide** : la personne signalée (clé `targetIdentity`) a signé ce contenu exact, pour ce destinataire (le signaleur), avec cet identifiant et cette date. Vérifier en plus que `targetIdentity` est bien la clé publiée `keys/{target}.ik` (console Firebase ; si elle a changé depuis, regarder `ikAt`).
- **invalide** : contenu ou signature modifiés, ou pièce jointe non fournie : **preuve fabriquée ou incomplète**, ne pas en tenir compte.
- **absent** : message sans engagement (vidéo, message transféré, appareil lié du contact, ancienne version de l'appli) : simple déclaration du signaleur.

Règle : **ne jamais sanctionner sur la base de messages sans engagement valide** ; l'heure signée est celle du téléphone de l'expéditeur (indicative), le serveur ne peut pas l'attester.

