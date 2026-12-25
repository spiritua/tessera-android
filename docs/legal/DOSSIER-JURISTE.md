# Dossier pour le juriste — Luzelle

> Préparé le 23 décembre 2026, mis à jour le 25 décembre 2026 (position, messages modifiés, « écrit », partage depuis une autre application ; auparavant sauvegarde chiffrée, relais des appels, Cercles jusqu'à 13 personnes), à partir du code du dépôt (`app/`, `firebase/firestore.rules`, `functions/`, `tools/`), de `docs/SECURITE.md`, `docs/MODERATION.md` et du rapport d'audit `docs/audit/RAPPORT-AUDIT-2026-12-22.md`.
> But : permettre une relecture **rapide et donc moins chère**. Le juriste trouve ici le service, les données réellement traitées, les sous-traitants, les durées, les choix déjà faits et **la liste des questions à trancher** (§ 9).
> Nom du service : **Luzelle** (anciennement Luciole et Tessera ; choix expliqué dans `docs/NOM.md`). Ce document n'est pas un avis juridique.

## 1. Le service en bref

- **Quoi** : messagerie Android chiffrée de bout en bout (protocole Signal : PQXDH + Double Ratchet), gratuite, sans publicité ni mesure d'audience. Messages, photos, vocaux, fichiers, vidéos, appels audio/vidéo, petits groupes (« Cercles », 3 à 13 personnes, avec pièces jointes et sondages), sauvegarde chiffrée facultative de la liste de contacts.
- **Particularités** : tout contenu devient illisible 24 h après l'envoi puis est effacé ; contenus affichés brouillés (« pièces de puzzle ») jusqu'à un déverrouillage temporaire ; captures d'écran bloquées ; aucun partage hors de l'appli ; partage interne seulement avec l'accord signé de l'auteur ; retrait d'un message non ouvert dans les 5 minutes.
- **Qui** : un **particulier** (Boris, non professionnel, aucune société), éditeur et responsable de traitement. Distribution prévue sur Google Play. Code source public sous licence **AGPL-3.0** (github.com/spiritua/tessera-android).
- **Public** : 15 ans et plus (déclaration à l'inscription ; certaines fonctions réservées aux majeurs).
- **Compte** : e-mail + mot de passe (vérification de l'e-mail) ou compte Google. **Pas de numéro de téléphone, pas de carnet d'adresses** : on ajoute un contact par QR code ou @pseudo exact (pas d'annuaire ni de recherche).
- **Serveur « aveugle »** : le serveur (Google Firebase) ne stocke que des enveloppes chiffrées de tailles fixes, sans le nom de l'expéditeur. L'éditeur **ne peut pas lire** les messages, ni les remettre en clair à une autorité.

## 2. Données réellement traitées

Vérifié dans le code et les règles de sécurité au 23/12/2026. Collections Firestore entre parenthèses.

| Catégorie | Données | Où | Durée |
|---|---|---|---|
| Compte | e-mail, statut de vérification, empreinte du mot de passe (Google), uid, dates de création et dernière connexion, IP et user-agent des connexions ; avec Google : e-mail, nom, photo | Firebase Authentication (**États-Unis**) | durée du compte ; suppression immédiate depuis l'appli (Réglages → « Supprimer mon compte ») ou sous 30 jours sur demande ; sauvegardes Google ≤ 180 jours |
| Profil | @pseudo, déclaration « 15 ans ou plus », date de création ; table @pseudo → uid (lisible par tout utilisateur connecté qui connaît le pseudo exact) | Firestore eur3 (`users`, `handles`) | durée du compte |
| Clés publiques | clé d'identité, prékeys signées et à usage unique, liste signée des appareils liés | Firestore (`keys`, `otpk`, `otpq`, `devs`, `devv`) | durée du compte (`devv` : plancher de version anti-retour arrière) |
| Messagerie | enveloppes chiffrées (256 o à 64 Kio), heure d'arrivée, échéance, état ; demandes de contact chiffrées ; pièces jointes chiffrées en morceaux ; empreinte de la clé d'accès de la boîte ; réglage du statut « lu » | Firestore (`mail`, `items`, `dmail`, `req`, `blobs`, `c`) | illisible à 24 h, effacement par l'appli + **TTL serveur** sur le champ `exp` (politiques créées par l'éditeur, `tools/ttl/`) |
| Partage consenti | autorisation (auteur, bénéficiaire, destinataire, empreinte SHA-256 de l'identifiant du message, signature), 10 min | `grants`, `links` | 10 min + TTL |
| Cercles (3 à 13 personnes) | responsable, membres et invités (uid) ; messages, pièces jointes, sondages et votes chiffrés (votes visibles des membres, non anonymes) ; seuil, coffre chiffré, parts chiffrées | `circles`, `msgs`, `blobs`, `vaults`, `parts`, `vtomb` | durée du Cercle ; messages 24 h |
| **Sauvegarde facultative** | enveloppe chiffrée (AES-256-GCM, clé de secours de 128 bits connue du seul utilisateur) : contacts (@pseudo, uid, clé publique, vérification, blocage, sourdine, date d'ajout, image de profil), pseudo et image de l'utilisateur, 4 réglages, liste des Cercles ; jamais de message ni de clé privée. Visible de Google : existence, date, version, taille (16, 64 ou 256 Kio) | Firestore eur3 (`sauvegardes`) | durée du compte ou suppression par l'utilisateur ; après suppression, version et date restent jusqu'à celle du compte |
| Anti-abus | compteurs par compte (actions sur 10 min / 24 h, volume envoyé, dernier objet créé) ; plafond de 10 signalements / 24 h ; signaux « écrit » | `rate`, `rcap`, `fcap` | supprimés avec le compte s'ils sont « neutres » ; sinon étiquette du dernier objet vidée (`rate`, `fcap`), puis nettoyage quotidien, 3 jours au plus |
| **Signalements** | auteur, personne signalée, motif, heure ; **preuves facultatives** : 1 à 10 messages **choisis par le signaleur**, déchiffrés sur son téléphone puis **rescellés pour la clé de modération** (lisible seulement par l'éditeur, hors ligne) : textes, photos, vocaux, fichiers (≤ 768 Kio en tout), pseudos, clé d'identité de la personne signalée, commentaire, **engagements d'expéditeur** | `reports` (aucun client ne peut le lire) | **12 mois** puis purge (script `purger_signalements.py`) |
| **Position** | une mesure à la demande (GPS ou réseau, selon l'accord donné à Android), envoyée une fois dans un message chiffré de bout en bout, conversations à deux seulement. Jamais en clair pour l'éditeur ni Google, sauf si le destinataire joint le message à un signalement ; rien ne signale au serveur qu'il s'agit d'une position. Transmise à l'appli de cartes du téléphone si l'utilisateur l'y ouvre (avertissement la première fois) | dans `mail`, comme un texte | 24 h |
| **Message modifié** | nouveau texte chiffré ; ancienne version **gardée chiffrée, avec sa signature, sur le téléphone du destinataire s'il l'avait lue** (conversations à deux ; jamais dans un Cercle), seulement pour un signalement ; auteur informé au moment de modifier | téléphone du destinataire | jusqu'à l'effacement du message (24 h) |
| **« Écrit » (facultatif, réciproque, éteint au départ)** | signal chiffré de 64 octets. Visible de Google : quel compte écrit, à quel compte, quand, et que ce compte a la conversation à l'écran | `frappe`, `fcap` | remplacé par le suivant, TTL |
| Technique | IP et volume à chaque requête (Google) ; jeton App Check / Play Integrity (≤ 7 j) ; identifiant d'installation FCM (généré par la bibliothèque, non utilisé par Luzelle) | Google | selon Google (journaux : quelques semaines) |
| Appels | adresses IP échangées entre pairs (pair-à-pair) ; requêtes STUN vers Google et **Cloudflare** (`stun.cloudflare.com`) ; relais **TURN Metered**, éteint au lancement ; une fois allumé, utilisé si la connexion directe est impossible ou si l'utilisateur le choisit : flux chiffrés, adresses IP et ports, heure, volume ; uid non transmis ; contacté à chaque appel dès qu'il est disponible | serveurs STUN/TURN | aucune conservation par l'éditeur |
| Uniquement sur le téléphone | clés privées, messages déchiffrés, contacts (hors sauvegarde chiffrée facultative), code (jamais stocké), biométrie (gérée par Android) | téléphone | ≤ 24 h pour les messages |

**Jamais collecté** : numéro de téléphone, carnet d'adresses, position en clair ou suivi des déplacements, identifiant publicitaire, statistiques, rapports de plantage, contenu des messages en clair (sauf preuves de signalement choisies par un utilisateur, ci-dessus).

## 3. Sous-traitants et transferts

| Prestataire | Rôle | Localisation | Cadre |
|---|---|---|---|
| Google Ireland / Google LLC — **Firebase** | Authentication, Cloud Firestore (région multi-régionale **eur3**), Cloud Messaging, App Check | eur3 (UE) ; Authentication **aux États-Unis** ; FCM et App Check mondiaux | Firebase Data Processing and Security Terms ; DPF + clauses contractuelles types |
| Google — **Cloud Functions** | `revoquerSessions` (déconnexion de toutes les sessions), `reveilBoite` / `reveilAppareil` / `reveilDemande` (réveils FCM sans contenu), `relaisAppel` (identifiants temporaires du relais, 4 h, communs aux comptes vérifiés), `renouvelerRelais` (les renouvelle ; toutes deux absentes tant que le relais est éteint), `nettoyageQuotidien` (compteurs, signalements de plus de 12 mois, jetons, filet du TTL), région **europe-west1** (Belgique) | UE | idem (forfait Blaze, budget 1 €/mois avec coupure automatique) |
| Google Play | distribution, Play Integrity | — | conditions Google Play |
| **Cloudflare** | serveur STUN public (découverte d'adresse IP pour les appels) ; plus de relais | mondial | DPA Cloudflare |
| **Metered** (Next Path Software Consulting Inc., Canada Business Corporations Act, Ontario) | **relais TURN** des appels, éteint au lancement (flux chiffrés, adresses IP) | installations principales au Canada ; serveurs relais dans plusieurs régions | DPA « article 28 » du 24/09/2026 (metered.ca/gdpr), partie intégrante de ses conditions ; adéquation du Canada invoquée par sa politique ; **aucune clause contractuelle type trouvée** pour les relais hors pays adéquats (cl. 1.16) ; données de connexion gardées 30 jours (§ 9.14) |
| GitHub (Microsoft) | hébergement du code public et compilation ; aucune donnée d'utilisateur | — | — |

## 4. Durées de conservation (récapitulatif)

Messages, demandes, pièces jointes : 24 h. Autorisations de partage : 10 min. Compte et profil : durée du compte (suppression immédiate dans l'appli). Sauvegarde chiffrée : durée du compte ou suppression par l'utilisateur. Compteurs anti-abus non neutres : 3 jours après suppression. **Signalements : 12 mois.** Journaux Google : quelques semaines. Sauvegardes Google : 180 jours.

## 5. Mineurs

- Âge minimum **15 ans**, par simple déclaration (case à cocher) ; base : art. 45 de la loi Informatique et Libertés (consentement seul à partir de 15 ans) et exécution du contrat.
- Contexte législatif : la loi n° 2023-566 (« majorité numérique ») n'est jamais entrée en application ; l'interdiction votée en 2026 a été censurée (décision n° 2026-911 DC du 14 août 2026). Un **nouveau projet de loi, déposé le 17 décembre 2026**, interdit aux moins de 15 ans les réseaux sociaux « présentant un risque » en raison de leurs fonctionnalités, avec un accès possible des 13-15 ans sur autorisation parentale expresse, une vérification d'âge renvoyant au cadre européen, une application au 1er avril 2027 pour les nouveaux comptes et au 1er août 2027 pour tous, jusqu'à l'« EU Kids Act » (au plus tard fin 2028) ([vie-publique.fr](https://www.vie-publique.fr/loi/305805-projet-de-loi-encadrant-lacces-des-mineurs-aux-reseaux-sociaux)). La page officielle ne dit pas si les **messageries privées** sont visées ; débat à l'Assemblée annoncé pour janvier 2027 ([Banque des territoires](https://www.banquedesterritoires.fr/reseaux-sociaux-une-nouvelle-interdiction-pour-les-moins-de-15-ans-debattue-en-janvier-2027)).
- Luzelle n'a ni fil public ni découverte de profils ; mais un utilisateur peut recevoir une **demande de contact** de quelqu'un qui connaît son @pseudo.

## 6. Modération et signalements

- Pas de modération a priori (impossible : contenus chiffrés). Signalement dans l'appli (motifs : spam, harcèlement, contenu illégal, usurpation, mineur, autre) et par e-mail, **ouvert aux personnes sans compte** (DSA art. 16).
- **Preuves vérifiables** (correctif d'audit AUD-10) : chaque message d'une conversation à deux (hors Cercles) porte un **engagement signé par son expéditeur** (XEdDSA sur une empreinte du contenu, l'expéditeur, le destinataire, l'identifiant et la date). Un signaleur ne peut donc pas fabriquer un faux message « reçu ». Conséquence juridique à noter : un message ainsi engagé **n'est plus niable** vis-à-vis de son destinataire (il peut prouver à un tiers que l'expéditeur l'a écrit).
- Les preuves sont lisibles **uniquement par l'éditeur**, avec une clé privée gardée hors ligne (pages `tools/moderation/generer-cle.html` et `lire-signalement.html`). Règle interne : aucune sanction sur la base d'un message sans engagement valide.
- Conservation **12 mois** ; contenu manifestement illicite : signalement **PHAROS**, pas de conservation au-delà du nécessaire.
- Sanctions prévues par les CGU : suspension, suppression, blocage ; exposé des motifs (DSA art. 17) à organiser.

## 7. Cadre juridique identifié (à confirmer)

- **LCEN** (loi n° 2004-575) : mentions légales (art. 1-1, ex-art. 6-III), statut d'hébergeur des enveloppes, conservation des données d'identification (art. 6 et décret n° 2021-1362).
- **DSA** (règlement (UE) 2022/2065) : service d'hébergement, a priori **pas une plateforme en ligne** (pas de diffusion au public) ; art. 11-12 (points de contact), 14 (CGU), 16 (notification), 17 (motivation), 18 (infractions menaçant la vie ou la sécurité).
- **RGPD / loi Informatique et Libertés** : responsable de traitement particulier ; information (art. 13) ; sous-traitance (art. 28) ; transferts (chap. V) ; AIPD éventuelle (art. 35) ; registre (art. 30).
- **Code des postes et communications électroniques** : service de communications interpersonnelles non fondé sur la numérotation ; secret des correspondances ; réquisitions.
- **CSAR (« Chat Control »)** : pas d'obligation actuelle de balayer les messages chiffrés (règlement intérimaire 2026/1881, volontaire, messages non chiffrés).

## 8. Écarts entre les documents et le code

Écarts soldés le 23 décembre 2026 (CGU v0.2, Confidentialité v0.4, FR et EN, copies identiques dans `app/src/main/assets/legal/`) :

1. ~~CGU art. 7 et Confidentialité § 3.5 : « le signalement ne transmet pas le contenu »~~ → **soldé** : les deux textes décrivent les preuves facultatives (1 à 10 messages choisis par le signaleur, rescellés pour la seule clé de modération, ≤ 768 Kio), le plafond de 10 signalements / 24 h, les engagements d'expéditeur et la **non-niabilité** des messages engagés (CGU art. 6 et 7 ; Confidentialité § 1, 3.5, 3.8, 4, 5, 7, 10).
2. ~~Confidentialité § 7 : pas de suppression automatique côté serveur (forfait gratuit)~~ → **soldé** : TTL Firestore sur le champ `exp` (Blaze ; `tools/ttl/activer-ttl.sh`) + filet de la tâche `nettoyageQuotidien` ; délai annoncé : environ un jour après l'échéance.
3. ~~Sous-traitants : Cloud Functions et Cloudflare absents~~ → **soldé** : Confidentialité § 3.6 (appels : STUN Google et Cloudflare, pair à pair, pas de TURN), § 5 (Cloud Functions europe-west1, Cloudflare) et § 6 (localisation).

Restent ouverts :

4. Connexion Google « si proposée » : à aligner sur l'état réel de l'appli à la publication.
5. Mentions légales : choix d'identification de l'éditeur à faire (encadré « À compléter par Boris » dans `fr/mentions-legales.md`).
6. ~~Relais **TURN** absent des textes~~ → **décrit** le 24 décembre 2026 (Confidentialité v0.7, § 3.6, 5 et 6 ; CGU v0.4, art. 2 et 9). Fournisseur remplacé par Metered le 25 décembre 2026 (relais éteint au lancement). Reste à valider : transferts (§ 9.14).
7. ~~« Aucune sauvegarde dans le cloud », « la liste de contacts reste sur le téléphone »~~ → **corrigé** (Confidentialité § 1, 3.7, 3.9, 4, 7 et 10 ; CGU art. 2, 4 et 10 ; page Suppression § 2 et 3).
8. CGU art. 9 : « offre gratuite de Google Firebase » alors que le projet est passé au forfait Blaze (§ 3) : à corriger.
9. La politique décrit la sauvegarde et le relais ; ne la publier qu'avec la version de l'appli, les règles et la fonction `relaisAppel` correspondantes.

## 9. Questions à trancher

1. **Mentions légales** : un particulier peut-il publier une application sous l'**anonymat** de l'éditeur non professionnel (LCEN art. 1-1, II, ex-art. 6-III-2) en confiant son identité à l'hébergeur ? Qui est « l'hébergeur » ici : Google (Firebase, qui connaît Boris par le compte de facturation Blaze) ? Compatible avec l'**identité du responsable de traitement** exigée par le RGPD (art. 13) et avec l'affichage du développeur par Google Play ?
2. **Statut DSA** : hébergeur simple, pas plateforme en ligne ? Quelles obligations minimales pour un particulier (micro-entité : exemptions des art. 15 et 19 et suivants) ? Faut-il un représentant ou un point de contact particulier ?
3. **Conservation des données d'identification** (LCEN art. 6, décret 2021-1362) : l'éditeur ne détient ni IP ni journaux (seul Google les a). Obligation applicable ? Comment répondre à une réquisition ?
4. **Communications électroniques** : déclaration ARCEP non requise ? Obligations d'interception / de réquisition pour un service chiffré de bout en bout opéré par un particulier ?
5. **Mineurs** : la déclaration « 15 ans ou plus » suffit-elle aujourd'hui ? Le **projet de loi du 17/12/2026** pourrait-il viser une messagerie privée (demandes de contact par @pseudo) ? Faut-il prévoir la vérification d'âge (1er avril 2027) ou l'autorisation parentale 13-15 ans ?
6. **Signalements et preuves** : base légale (intérêt légitime ?) du traitement des messages joints, qui concernent aussi la personne signalée ; information de la personne signalée ; durée de **12 mois** proportionnée ? Que faire d'un contenu pédocriminel reçu en preuve (conservation, transmission, infraction de détention) ?
7. **Non-niabilité** des messages engagés : à mentionner dans les CGU / la confidentialité ? Information suffisante des expéditeurs ?
8. **AIPD** (art. 35 RGPD) : nécessaire (mineurs de 15 ans, communications privées, technologies nouvelles) ? Registre des traitements simplifié pour un particulier ?
9. **Transferts hors UE** : Firebase Authentication aux États-Unis ; recours pendant devant la CJUE contre le DPF ; l'information actuelle suffit-elle ?
10. **Responsabilité de l'éditeur particulier** : limites raisonnables dans les CGU ; intérêt de créer une structure (micro-entreprise, association) avant la publication ? Assurance responsabilité civile ?
11. **Licence AGPL-3.0** : compatibilité avec les CGU et Google Play ; protection du nom et du logo (marque à déposer ?).
12. **Clauses DSA** : exposé des motifs des suspensions, voie de recours interne, délais de traitement des notifications.
13. **Marque « Luzelle »** : vérifier la disponibilité du nom à l'**INPI** (data.inpi.fr) et à l'**EUIPO** (TMview) en **classes 9** (logiciels), **38** (télécommunications) et **42** (services informatiques), avant tout dépôt et avant la publication sur Google Play. Une recherche simple (24 décembre 2026) n'a trouvé aucune marque identique ; la recherche de similitudes reste à faire. Point à examiner en premier : la marque de l'UE **Lusell** (n° 018354762, classe 9, supports pour tablettes), proche à l'oreille (`docs/NOM.md`). Faut-il aussi viser la classe 45 (services de sécurité) ?
14. **Relais Metered** (à trancher avant de l'allumer) : le DPA accepté avec les conditions suffit-il au titre de l'article 28 ? Son § 1.16 permet un relais hors EEE dans des pays sans décision d'adéquation, sauf confinement demandé et confirmé par écrit : demander ce confinement, ou quel encadrement ? L'adéquation du Canada couvre-t-elle ce traitement ? Adresses IP d'un correspondant qui n'a pas choisi le relais : information suffisante ?
15. **Sauvegarde chiffrée** : base légale retenue, l'exécution du contrat, pour une option activée par l'utilisateur ; faut-il plutôt le consentement ? Elle contient des données de tiers (pseudo, clé, image de profil et blocage des contacts), illisibles pour l'éditeur : information des contacts nécessaire ? Conservation sans limite tant que le compte existe, et d'un numéro de version daté après suppression : proportionnée ? Clause de responsabilité en cas de perte de la clé de secours (CGU art. 4 et 10) : valable envers un consommateur ?
16. **Cercles jusqu'à 13 personnes et sondages** : votes nominatifs entre membres (un sondage peut révéler une opinion ou une donnée sensible, art. 9 RGPD) : l'information donnée suffit-elle ? L'agrandissement change-t-il l'analyse « pas de plateforme en ligne » (DSA) ? Les messages de Cercle ne portent pas d'engagement d'expéditeur : conséquence sur la valeur d'un signalement.
17. **Position** : l'éditeur ne la reçoit jamais en clair (hors signalement) ; l'exécution du contrat suffit-elle comme base, avec l'accord Android demandé au moment de l'envoi ? Position d'un utilisateur de 15 à 17 ans : précaution particulière ? L'avertissement affiché avant l'appli de cartes suffit-il ?
18. **Version gardée d'un message modifié** : conservée 24 h au plus sur le téléphone du destinataire, pour la défense de ses droits et la lutte contre le harcèlement (intérêt légitime). L'information donnée à l'auteur dans l'écran de modification et dans les textes suffit-elle ?
19. **« Écrit »** : donnée de présence et de relation visible de Google ; le choix explicite (réglage éteint au départ, réciproque) suffit-il au regard du RGPD et de l'article 5(3) de la directive ePrivacy ?

### Fiche « Sécurité des données » de Google Play : ce qui change

À reporter par l'éditeur dans la Play Console (rien n'y a été modifié). Règles lues le 25 décembre 2026 dans l'[aide de Google Play](https://support.google.com/googleplay/android-developer/answer/10787469?hl=en).

| Sujet | Réponse proposée | Pourquoi |
|---|---|---|
| Position approximative et précise | **non collectée**, à confirmer | la fiche ne demande pas de déclarer comme collectées les données chiffrées de bout en bout, illisibles pour le développeur. **Réserve** : une position jointe à un signalement devient lisible par l'éditeur ; si cette voie compte comme une collecte, déclarer « collectée, facultative, prévention des abus » |
| Position transmise à l'appli de cartes | **non partagée**, à confirmer | un transfert vers une autre appli du même téléphone compte comme un partage, sauf s'il suit une action précise de l'utilisateur qui s'y attend (toucher « Ouvrir dans les cartes », avertissement affiché) |
| « Écrit » | **à déclarer** : activité dans l'application, collecte facultative, fonctionnement de l'application, non partagée | le contenu est chiffré, mais le serveur sait quel compte écrit à quel compte et quand |
| Messages dans l'application | inchangé | contenu chiffré de bout en bout ; preuves de signalement déjà décrites |
| Autorisations | justifier `ACCESS_FINE_LOCATION` et `ACCESS_COARSE_LOCATION` : envoi ponctuel, à la demande, appli au premier plan | `ACCESS_BACKGROUND_LOCATION` n'est pas demandée : pas de déclaration d'arrière-plan |

La fiche et la politique de confidentialité doivent être publiées **en même temps** que la version qui contient ces fonctions.

## 10. Pièces fournies (toutes dans le dépôt)

| Pièce | Fichier |
|---|---|
| Conditions d'utilisation (FR / EN) | `docs/legal/fr/conditions-utilisation.md`, `docs/legal/en/terms-of-use.md` |
| Politique de confidentialité | `docs/legal/fr/politique-confidentialite.md`, `docs/legal/en/privacy-policy.md` |
| Mentions légales | `docs/legal/fr/mentions-legales.md`, `docs/legal/en/legal-notice.md` |
| Suppression du compte (page Google Play) | `docs/legal/fr/suppression-compte.md`, `docs/legal/en/account-deletion.md` |
| Points déjà identifiés | `docs/legal/README.md` |
| Rapport d'audit de sécurité (23 constats, suivi des corrections) | `docs/audit/RAPPORT-AUDIT-2026-12-22.md` |
| Modération, preuves, conservation | `docs/MODERATION.md` |
| Sécurité technique détaillée | `docs/SECURITE.md` |
| Règles d'accès au serveur | `firebase/firestore.rules` |

Conseil pratique : envoyer au juriste **ce dossier en premier** (et seulement ensuite les pièces), en lui demandant un devis forfaitaire sur les § 8 et § 9.

## 11. Combien coûte une relecture, et comment payer moins

### Estimation

- Tarifs constatés en 2026 pour un avocat du numérique : **200 à 500 € HT de l'heure** en consultation ; **1 500 à 8 000 € HT** au forfait pour une mission « rédaction de CGU/CGV, audit RGPD » ([Swim Legal, guide 2026](https://www.swim.legal/blog/avocat-digital-guide-choix-cout-2026)).
- Pour Luzelle, les documents existent déjà et ce dossier prépare les questions : une **relecture ciblée** (4 documents + réponses aux 16 questions) devrait demander **3 à 8 heures**, soit **environ 600 à 4 000 € HT** selon le taux horaire. Estimation indicative, à confirmer par devis ; demander un **forfait** plutôt que du temps passé.
- Ce qui fait monter la facture : une AIPD complète, la création d'une structure, une question pénale (preuves illicites), des allers-retours nombreux.

### Pistes gratuites ou moins chères

1. **Consultations gratuites d'avocats du barreau de Paris** dans **toutes les mairies d'arrondissement**, toute l'année, sur rendez-vous ([barreau de Paris](https://www.avocatparis.org/une-question-juridique-7-jours-pour-consulter-gratuitement-un-avocat-paris)) ; un dispositif dédié aux TPE et à la création d'entreprise propose des consultations de **20 minutes** en mairie, réservées en ligne ([paris.fr](https://www.paris.fr/pages/petits-commerces-et-entreprises-les-avocats-vous-conseillent-gratuitement-15936)). Liste des points d'aide juridique : [paris.fr/aidejuridique](https://www.paris.fr/aidejuridique) et [service-public.gouv.fr](https://www.service-public.gouv.fr/particuliers/vosdroits/F1847). Idéal pour **2 ou 3 questions précises** (par ex. § 9.1, 9.5, 9.6) : venir avec ce dossier imprimé.
2. **Semaine « L'Avocat dans la Cité »** du barreau de Paris (édition 2026 : 12-18 octobre) : consultations gratuites pour particuliers et entrepreneurs, y compris sur l'entreprise ([barreau de Paris](https://www.avocatparis.org/une-question-juridique-7-jours-pour-consulter-gratuitement-un-avocat-paris)). Prochaine édition à guetter.
3. **Cliniques juridiques universitaires** : celle de la faculté de droit d'Université Paris Cité propose des consultations gratuites aux particuliers, entreprises et associations ([droit.u-paris.fr](https://droit.u-paris.fr/en/legal-clinic/)). Travail d'étudiants encadrés : bon pour défricher, pas pour valider.
4. **Programmes d'incubation** : par exemple, le programme startups de Numeum offre aux jeunes entreprises membres (moins de 3 ans) des consultations gratuites avec des avocats en droit du numérique et RGPD ([Numeum](https://numeum.fr/en/offers/startups-from-less-than-3-years-2h-of-legal-advice-offers/)). Suppose une structure ; à envisager si Luzelle devient une entreprise ou rejoint un incubateur.
5. **CNIL (gratuit)** : [Guide RGPD du développeur](https://www.cnil.fr/fr/technologies/guide-rgpd-du-developpeur), [questions-réponses TPE/PME](https://cnil.fr/fr/appliquer-le-rgpd-dans-une-tpe-ou-pme-les-questionsreponses-de-la-cnil) et [guide du CEPD pour les petites structures](https://cnil.fr/fr/tpe-pme-le-cepd-publie-un-guide-rgpd) ; service « Besoin d'aide » de la CNIL pour une question précise. La CNIL ne relit pas des documents mais oriente.
6. **Plateformes juridiques en ligne** (forfaits CGU, mises en relation à prix fixe) : moins chères qu'un cabinet, mais vérifier qu'un avocat spécialisé numérique relit vraiment, et que le cas « messagerie chiffrée + mineurs + modération » est compris.

**Parcours conseillé** : (1) consultation gratuite en mairie pour les questions 9.1 (anonymat) et 9.5 (mineurs) ; (2) devis forfaitaire auprès de 2 ou 3 avocats spécialisés numérique / données personnelles sur la base de ce dossier, en visant la relecture des § 8 et § 9 ; (3) mise à jour des documents par l'équipe, puis relecture finale courte.
