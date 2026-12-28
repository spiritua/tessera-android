# Luzelle — messagerie chiffrée en pièces de puzzle (Android)

Luzelle est une messagerie Android ultra-sécurisée : chaque photo, vidéo, texte ou vocal est chiffré de bout en
bout (protocole Signal : PQXDH avec Kyber-1024 puis Double Ratchet) et affiché brouillé en pièces de puzzle.
Seul le destinataire, avec sa biométrie et son code, rassemble les pièces ; tout se rebrouille seul, rien ne sort
de l'appli, et tout s'efface après 24 h.

> **Luzelle** (anciennement Luciole et Tessera) : même nom en français et en anglais ; choix et raisons dans `docs/NOM.md`, logo dans `docs/MARQUE.md`.
> Les identifiants techniques gardent l'ancien nom (package `com.spiritua.tessera`, projet Firebase, dépôt `tessera-android`). Interface en français (anglais en second).

## Pile technique

Identique à WorldGreen (qui compile déjà sur GitHub Actions) : Kotlin + Jetpack Compose, Gradle KTS + catalogue
`gradle/libs.versions.toml`, AGP 9.5 (Kotlin intégré), Kotlin 2.4.10, Compose BOM 2026.12.00, compileSdk/targetSdk 37,
minSdk 26, R8.

| Brique | Choix |
|---|---|
| Chiffrement de bout en bout | `org.signal:libsignal-android` 0.109.2 (dépôt Maven de Signal) |
| Médias | AES-256-GCM, clé neuve par message, liée à l'identifiant du message |
| Clés locales | Android Keystore (StrongBox si présent), fichiers chiffrés |
| Coffre de Cercle | Partage de Shamir GF(256), 3 clés sur 5 |
| Serveur | Firebase gratuit (Spark) : Auth, Firestore, FCM (réception), App Check Play Integrity |
| Pièces jointes | Firestore `blobs/{bid}/c/{i}` (morceaux de 256 Kio, 16 Mio max) — pas de Cloud Storage en Spark |
| Notifications | Écouteur Firestore (appli ouverte) + WorkManager toutes les 15 min (appli fermée) |

Les règles de sécurité serveur sont dans `firebase/` et la conception dans `docs/SECURITE.md` (agent sécurité).

## Compiler

### Sur GitHub (recommandé)

Chaque push sur `main` (ou « Run workflow » dans l'onglet Actions) lance `.github/workflows/build.yml` :
JDK 21, cache Gradle, `assembleDebug` + `assembleRelease`, envoi des APK en artefact **Luzelle-apk** (30 jours),
tests unitaires JVM, puis publication sur la branche `apk` : `Luzelle.apk` ; `Luciole.apk` et `Tessera.apk`, copies du même APK, restent publiés pendant la transition pour que les anciens liens marchent.

`regles-firebase.yml` attaque les règles Firestore sur les émulateurs officiels à chaque modification de `firebase/`.

### En local

Android Studio récent (AGP 9.5 → Gradle 9.6), JDK 21 : ouvrir le dossier, puis `./gradlew assembleDebug`.

## Secrets GitHub (Settings → Secrets and variables → Actions)

Tous facultatifs : sans eux, l'appli compile quand même.

| Secret | Rôle | Absent |
|---|---|---|
| `GOOGLE_SERVICES_JSON` | Contenu du fichier `google-services.json` du projet Firebase | **Mode démo hors ligne** : faux transport local, données de démonstration, rien ne quitte le téléphone |
| `TS_CLE_PHRASE` | Phrase aléatoire (`openssl rand -base64 48`) qui chiffre la clé de signature dans la branche `cle-chiffree` (`tools/ci/cle.sh`) | La clé reste dans le cache de GitHub Actions : elle peut être perdue (7 jours sans compilation) |
| `TS_KEYSTORE_PASSWORD` | Mot de passe du keystore | — |
| `TS_KEY_ALIAS` | Alias de la clé | — |
| `TS_KEY_PASSWORD` | Mot de passe de la clé | — |

Le plugin `com.google.gms.google-services` n'est appliqué **que si** `app/google-services.json` existe.
Ce fichier, les keystores et `local.properties` ne sont jamais versionnés (`.gitignore`).

### Brancher Firebase

1. Créer un projet Firebase (forfait Spark), une appli Android `com.spiritua.tessera`.
2. Activer Authentication (e-mail/mot de passe et Google), Firestore, App Check (Play Integrity). Pour Google : ajouter les empreintes SHA-1/SHA-256 affichées par la CI (étape « Empreintes de la clé de signature »), voir docs/SECURITE.md § 7.1-7.2.
3. Déployer `firebase/firestore.rules`. Le TTL (`firestore.indexes.json`) exige le forfait Blaze ; sur Spark, l'appli purge elle-même les documents expirés (voir docs/SECURITE.md § 5).
4. Copier `google-services.json` dans le secret `GOOGLE_SERVICES_JSON`.
5. Build debug : déclarer le jeton App Check de débogage (affiché dans Logcat) dans la console.

## Architecture (`app/src/main/java/com/spiritua/tessera/`)

- `crypto/` : `CryptoEngine`, `signal/SignalCryptoEngine` (libsignal), `TesseraProtocolStore` (magasin persistant
  chiffré), `MediaCipher` (AES-256-GCM), `Shamir`, `Padding`, `ProtocolSelfTest` (auto-test dans le Bouclier).
- `domain/` : règles pures et testées (24 h, fenêtres Murmure/Souffle/Éclair, retrait 5 min, autorisations signées,
  effacement local sur horloge monotone).
- `transport/` : `Transport`, `FirebaseTransport`, `LocalDemoTransport`, `Schema` (aligné sur `firestore.rules`),
  `EnvelopeCodec` (expéditeur scellé HPKE + remplissage aux 5 tailles autorisées).
- `messaging/MessageService` : chaîne complète d'envoi/réception.
- `puzzle/` : moteur de pièces à tenons (Bézier), atlas, animation, bruit dérivé du chiffré, décodage économe.
- `security/` : Keystore, code secret (PBKDF2), biométrie, verrouillage, compte.
- `lex/` : écriture abrégée (dictionnaire embarqué `assets/lex/dict.dat`, ~20 000 raccourcis).
- `ui/` : thème (verre plat, Instrument Serif / Manrope / Inter via Google Fonts), composants, emojis maison,
  écrans Compose.

## Licence

AGPL-3.0 (imposée par libsignal). Voir `LICENSE`.
