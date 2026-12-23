# Politique de confidentialité de Tessera

> **Projet de document à faire relire par un juriste avant publication.**
> Version 0.3 du 23 décembre 2026 (réveils de notification sans contenu, nettoyage automatique quotidien). « Tessera » est un nom provisoire.

## 1. En une minute

- **Nous ne pouvons pas lire vos messages.** Textes, images, vocaux, fichiers et appels sont chiffrés de bout en bout sur votre téléphone (protocole Signal). Seuls vous et vos destinataires avez les clés.
- **Nous collectons le minimum** : votre adresse e-mail, votre @pseudo, vos clés publiques et des métadonnées techniques (qui écrit dans quelle boîte, quand, quelle taille approximative).
- **Pas de numéro de téléphone, pas de carnet d'adresses, pas de localisation, pas de publicité, pas d'outil de mesure d'audience.**
- **Tout contenu disparaît en 24 heures au plus.**
- **Hébergement** : Google Firebase. La base de données est en Europe (région « eur3 ») ; le service de connexion de Google (Firebase Authentication) traite les données aux États-Unis.

## 2. Responsable du traitement

Boris Arnaud TABWE ESSOME, particulier, éditeur de l'application Tessera.
Contact pour toute question relative à vos données : **borisessome16@gmail.com**.

## 3. Les données que nous traitons

### 3.1 Votre compte (service de connexion Firebase Authentication)

- adresse e-mail et statut de vérification de l'adresse ;
- mot de passe, conservé uniquement sous forme d'empreinte par Google (l'Éditeur ne le connaît jamais) ;
- identifiant technique de compte, dates de création et de dernière connexion ;
- adresse IP et informations sur le navigateur ou l'appareil (« user agent ») enregistrées par Google lors des connexions ;
- si la connexion avec Google vous est proposée et que vous la choisissez : l'adresse e-mail, et le cas échéant le nom et la photo de votre compte Google, transmis par Google.

### 3.2 Votre profil et votre annuaire (base de données Cloud Firestore)

- votre @pseudo, votre déclaration « j'ai 15 ans ou plus » et la date de création du profil ;
- l'association @pseudo → identifiant de compte. Tout utilisateur connecté qui connaît votre @pseudo exact peut la consulter ; il n'existe ni liste ni recherche approximative.

### 3.3 Vos clés publiques

Votre clé d'identité publique, vos « prékeys » publiques et leurs signatures, votre identifiant d'enregistrement et la date du dernier changement de clé. Elles sont consultables par tout utilisateur connecté, car elles servent à établir une conversation chiffrée avec vous. **Vos clés privées ne quittent jamais votre téléphone.**

### 3.4 Votre boîte aux lettres chiffrée

- les messages qui vous sont adressés, sous forme d'**enveloppes chiffrées** de tailles fixes (paliers de 256 octets à 64 Kio), avec l'heure d'arrivée, l'échéance de suppression et un état technique (scellé, ouvert, retrait demandé, retiré). **L'expéditeur n'est pas inscrit dans l'enveloppe stockée** ;
- les demandes de contact chiffrées ;
- les pièces jointes (photos, vocaux, fichiers, vidéos), chiffrées et découpées en morceaux de taille fixe ;
- l'empreinte de votre clé d'accès (qui empêche les inconnus de déposer des messages) et votre réglage d'affichage du statut « lu » avec sa date de modification ;
- les autorisations de partage (auteur, bénéficiaire, destinataire, empreinte et signature du contenu), valables 10 minutes ;
- pour les Cercles : la liste des membres, le seuil d'ouverture et l'enveloppe chiffrée du coffre.

### 3.5 Lutte contre les abus

- un compteur d'utilisation par compte (nombre d'actions sur 10 minutes et sur 24 heures, volume de pièces jointes envoyé sur 24 heures, et une étiquette technique désignant le dernier objet créé, par exemple la boîte de destination du dernier message) ;
- les signalements : identifiant de l'auteur du signalement, identifiant du compte signalé, motif et date. **Le contenu des messages n'est pas transmis.**

### 3.6 Données techniques traitées par Google

- **Métadonnées de connexion** : à chaque requête, Google voit l'adresse IP de votre appareil, l'identifiant de votre compte, l'heure et le volume des échanges ;
- **Firebase App Check / Play Integrity** : un jeton attestant que l'application est authentique, valable 7 jours au plus (30 jours au plus en cas de protection contre le rejeu) ;
- **Firebase Cloud Messaging** : un jeton de notification par appareil, enregistré sur le serveur et lisible seulement par votre compte et par la fonction serveur qui envoie les réveils. Le réveil ne contient rien (ni contenu, ni nom, ni expéditeur, ni type de message) : votre téléphone va ensuite chercher lui-même ses messages chiffrés. Au plus un réveil toutes les 10 secondes par appareil.

### 3.7 Ce qui reste uniquement sur votre téléphone

Vos clés privées, le contenu déchiffré de vos messages, la liste de vos contacts, votre code (jamais enregistré : seule une dérivation sert à protéger les clés) et les données biométriques (gérées par Android ; l'application n'y a jamais accès). L'application ne fait pas de sauvegarde dans le cloud.

L'appareil photo sert à scanner des QR codes et à prendre des photos ou à filmer des vidéos que vous choisissez d'envoyer ; le micro sert aux vocaux, au son des vidéos et aux appels. Ces captures sont chiffrées sur votre téléphone avant tout envoi. Une vidéo est d'abord compressée (720p et 60 secondes au plus) dans un fichier temporaire de l'espace privé de l'application, effacé dès qu'elle est chiffrée ; ses métadonnées (position, date de prise de vue) sont retirées. À la lecture, la vidéo est déchiffrée en mémoire, morceau par morceau, sans jamais être enregistrée en clair.

### 3.8 Ce que nous ne collectons pas

Numéro de téléphone, carnet d'adresses, localisation, identifiant publicitaire, statistiques d'usage, rapports de plantage, contenu de vos messages.

## 4. Pourquoi et sur quelle base légale

- **Fournir le Service** (compte, @pseudo, clés, acheminement des messages, pièces jointes, Cercles, suppression en 24 h) : exécution du contrat que constituent les Conditions d'utilisation (article 6.1.b du RGPD).
- **Sécuriser le Service et lutter contre les abus** (vérification de l'e-mail, App Check, quotas, traitement des signalements, suspension de comptes) : intérêt légitime de l'Éditeur et des utilisateurs à disposer d'un service sûr (article 6.1.f du RGPD).
- **Répondre aux obligations légales et aux demandes des autorités** : obligation légale (article 6.1.c du RGPD).

Nous ne faisons ni profilage, ni publicité, ni décision automatisée produisant des effets juridiques.

## 5. Qui reçoit vos données

- **Google**, sous-traitant de l'Éditeur pour l'hébergement (Firebase), dans le cadre des « Firebase Data Processing and Security Terms ». Liste des sous-traitants ultérieurs de Google : firebase.google.com/terms/subprocessors.
- **Les autres utilisateurs** : votre @pseudo et vos clés publiques ; vos contacts reçoivent bien sûr ce que vous leur envoyez ; votre statut « lu » si vous le laissez visible ; les membres d'un Cercle voient la liste des membres.
- **Les autorités** habilitées, sur réquisition légale. L'Éditeur ne peut communiquer que ce qu'il détient : il ne détient pas le contenu déchiffré de vos messages.

Vos données ne sont ni vendues ni louées.

## 6. Où sont vos données

- La base de données Cloud Firestore est hébergée dans la région multi-régionale européenne « eur3 ».
- Firebase Authentication traite les données de compte **exclusivement aux États-Unis**. Firebase Cloud Messaging et App Check sont des services mondiaux.
- Ces transferts hors de l'Union européenne sont encadrés par la certification de Google LLC au **cadre de protection des données UE–États-Unis** (Data Privacy Framework) et, à défaut, par les **clauses contractuelles types** de la Commission européenne intégrées aux conditions de Firebase. La validité de ce cadre fait l'objet d'un recours devant la Cour de justice de l'Union européenne ; cette section sera mise à jour si sa situation change.

## 7. Combien de temps

- **Messages, demandes, pièces jointes** : illisibles 24 heures après leur envoi (la lecture est refusée par le serveur), puis supprimés physiquement par l'application de leur propriétaire. Limite : le forfait gratuit de Firebase ne permet pas la suppression automatique côté serveur ; un contenu expiré, toujours chiffré et illisible, peut donc rester stocké jusqu'à ce que son destinataire ouvre à nouveau l'application.
- **Autorisations de partage** : 10 minutes de validité, puis suppression par l'application.
- **Compte, profil, @pseudo, clés publiques, réglages** : tant que votre compte existe ; supprimés immédiatement lorsque vous supprimez votre compte depuis l'application (Réglages → « Supprimer mon compte »), ou sous 30 jours après une demande par e-mail. Google efface ensuite ses sauvegardes dans un délai de 180 jours au plus.
- **Compteur anti-abus** : supprimé avec le compte s'il n'a pas servi depuis 24 heures. Sinon, pour empêcher qu'un compte remette son compteur à zéro en le supprimant, il est conservé (nombres et dates seulement, sans lien avec un profil ni une adresse) et effacé automatiquement par une tâche quotidienne dès que toutes ses fenêtres sont échues, au plus tard 3 jours après la suppression du compte.
- **Jeton de notification** : tant que l'appareil est connecté ; supprimé à la déconnexion, à la suppression du compte, ou automatiquement s'il n'a pas été renouvelé depuis 60 jours (l'application le renouvelle au moins tous les 30 jours).
- **Journaux de connexion de Google (adresse IP)** : quelques semaines, selon Google.
- **Signalements** : 12 mois au plus après leur traitement, pour la sécurité du Service et l'éventuelle défense de droits ; ils sont supprimés automatiquement 12 mois après leur dépôt.
- **Sur votre téléphone** : les messages sont effacés au plus tard 24 heures après leur envoi ; le reste jusqu'à ce que vous effaciez l'application ou utilisiez « Se déconnecter et tout effacer de ce téléphone ».

## 8. Sécurité

Chiffrement de bout en bout (protocole Signal : PQXDH puis Double Ratchet), enveloppes scellées sans expéditeur, tailles de messages normalisées, clés stockées dans le coffre matériel du téléphone (Android Keystore, StrongBox si disponible), base locale chiffrée, code et biométrie, blocage des captures d'écran, communications réseau chiffrées (TLS), règles d'accès strictes côté serveur testées contre plus d'une centaine d'attaques. Aucun système n'est invulnérable ; en cas de violation de données présentant un risque pour vous, l'Éditeur informera la CNIL et, si nécessaire, les personnes concernées.

## 9. Mineurs

Le Service est réservé aux personnes de 15 ans ou plus. En France, une personne de 15 ans ou plus peut consentir seule au traitement de ses données pour un service en ligne. Certaines fonctions sont réservées aux personnes majeures.

## 10. Vos droits

Vous disposez des droits d'accès, de rectification, d'effacement, de limitation, d'opposition (pour les traitements fondés sur l'intérêt légitime) et de portabilité, ainsi que du droit de définir des directives sur le sort de vos données après votre décès.

- Pour les exercer, écrivez à **borisessome16@gmail.com** depuis l'adresse e-mail de votre compte, en indiquant votre @pseudo. Une réponse vous est apportée dans un délai d'un mois (prolongeable de deux mois si la demande est complexe, avec information préalable).
- La rectification de votre adresse e-mail ou de votre @pseudo peut être demandée à la même adresse ; la suppression du compte est décrite sur la page « Suppression du compte et des données ».
- Le contenu de vos messages n'étant jamais détenu en clair par l'Éditeur, il ne peut pas vous être communiqué par lui.

Si vous estimez que vos droits ne sont pas respectés, vous pouvez introduire une réclamation auprès de la **CNIL** : www.cnil.fr, 3 place de Fontenoy, TSA 80715, 75334 Paris Cedex 07.

## 11. Modifications

Toute modification importante de cette politique vous est annoncée dans l'application avant son entrée en vigueur. La date de version figure en tête du document.
