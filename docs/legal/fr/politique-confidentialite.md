# Politique de confidentialité de Luzelle

> **Projet de document à faire relire par un juriste avant publication.**
> Version 0.9 du 27 décembre 2026 (Anneaux et fleurs ; nom Luzelle, anciennement Luciole et Tessera ; position envoyée à la demande ; message modifié et version gardée pour un signalement ; « écrit » ; sauvegarde chiffrée facultative ; relais des appels Metered, éteint au lancement ; Cercles jusqu'à 13 personnes, avec pièces jointes et sondages ; preuves jointes aux signalements et messages signés ; fonctions serveur Cloud Functions et serveurs STUN des appels ; suppression automatique côté serveur).

## 1. En une minute

- **Nous ne pouvons pas lire vos messages.** Textes, images, vocaux, fichiers et appels sont chiffrés de bout en bout sur votre téléphone (protocole Signal). Seuls vous et vos destinataires avez les clés. Seule exception : les messages qu'un destinataire choisit de joindre à un signalement (§ 3.5).
- **Nous collectons le minimum** : votre adresse e-mail, votre @pseudo, vos clés publiques et des métadonnées techniques (qui écrit dans quelle boîte, quand, quelle taille approximative).
- **Pas de numéro de téléphone, pas de carnet d'adresses, pas de suivi de votre position, pas de publicité, pas d'outil de mesure d'audience.** Votre position n'est lue que si vous l'envoyez vous-même dans un message, une seule fois ; elle part scellée et nous ne la recevons jamais en clair (§ 3.10).
- **Tout message disparaît en 24 heures au plus.** Seuls les pétales d'un Anneau durent un peu plus : jusqu'à 48 heures, sur les téléphones seulement (§ 3).
- **Sauvegarde facultative de vos proches** : si vous l'activez, elle est chiffrée avec une clé que vous seul détenez ; nous ne pouvons pas la lire (§ 3.9).
- **Hébergement** : Google Firebase. La base de données est en Europe (région « eur3 ») ; le service de connexion de Google (Firebase Authentication) traite les données aux États-Unis.

## 2. Responsable du traitement

Boris Arnaud TABWE ESSOME, particulier, éditeur de l'application Luzelle.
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
- pour les Cercles (3 à 13 personnes) : l'identifiant du responsable, la liste des membres et des invités, les messages chiffrés séparément pour chaque membre, et pour un coffre, le seuil d'ouverture et l'enveloppe chiffrée. Le nom du Cercle, les photos, vocaux, fichiers, vidéos, sondages, votes et mentions sont chiffrés : le serveur ne les lit pas. **Les votes ne sont pas anonymes** : les membres du Cercle voient qui a voté quoi.

### 3.5 Lutte contre les abus

- un compteur d'utilisation par compte (nombre d'actions sur 10 minutes et sur 24 heures, volume de pièces jointes envoyé sur 24 heures, et une étiquette technique désignant le dernier objet créé, par exemple la boîte de destination du dernier message) ;
- si vous activez « Montrer quand vous écrivez », un compteur à part (nombre de signaux sur 10 minutes et sur 24 heures, et une étiquette technique désignant le dernier signal) ;
- les signalements : identifiant de l'auteur du signalement, identifiant du compte signalé, motif et date, et un compteur limitant chaque compte à 10 signalements par 24 heures ;
- **les preuves jointes à un signalement, si le signaleur le choisit** : 1 à 10 messages qu'il a reçus de la personne signalée, déchiffrés sur son téléphone puis **chiffrés à nouveau pour la seule clé de modération de l'Éditeur**, conservée hors ligne. Elles peuvent contenir le texte et les pièces jointes de ces messages (768 Kio au plus en tout), les @pseudos et identifiants des deux personnes, la clé d'identité publique de la personne signalée, un commentaire du signaleur et l'engagement d'expéditeur de chaque message. Ni Google ni aucun autre utilisateur ne peut les lire ; l'Éditeur ne les ouvre que pour traiter le signalement ;
- **les engagements d'expéditeur** : chaque message d'une conversation à deux (texte, photo, vocal, fichier) porte, à l'intérieur du chiffrement, une signature de son expéditeur sur une empreinte du contenu, de l'expéditeur, du destinataire, de l'identifiant du message et de sa date. Elle est recalculée à chaque modification du message. Elle permet à la modération de vérifier qu'un message joint à un signalement a bien été envoyé par la personne signalée. Conséquence : **un message ainsi signé n'est pas niable** vis-à-vis de son destinataire, qui peut prouver à un tiers (notamment à la modération) que son expéditeur l'a écrit ;
- **les messages modifiés** : un texte peut être modifié par son auteur pendant 5 minutes. Si vous l'aviez déjà lu, votre téléphone garde aussi l'ancienne version, chiffrée, avec sa signature, jusqu'à l'effacement normal du message (24 heures). Elle ne vous est pas réaffichée et ne sert qu'à être jointe, si vous le décidez, à un signalement. L'auteur en est informé au moment de modifier. Un message pas encore lu, ou de mode Éclair, ne laisse aucune ancienne version. **Dans un Cercle, l'ancienne version n'est jamais gardée**, même pour un signalement ;
- **les Anneaux et les fleurs** : une photo ou une vidéo posée sur un Anneau (un « pétale ») voyage chiffrée de bout en bout, comme une pièce jointe, et le serveur ne la garde pas plus de 24 heures. Les deux téléphones la conservent, chiffrée, pendant les 24 heures de l'Anneau puis les 24 heures de la fleur qui en naît. Une fleur reste entre les deux personnes. Elle n'est montrée à leurs contacts que si chaque personne dont on voit les images a donné son accord ; chacun l'envoie alors, chiffrée, à ses propres contacts, avec les @pseudos et images de profil des personnes qui y ont posé des images. Les lucioles et les commentaires d'une fleur montrée sont vus, avec le @pseudo de leur auteur, par tous ceux qui voient la fleur, et disparaissent avec elle. L'accord peut être retiré à tout moment ; une personne qui a déjà vu la fleur a pu en garder une copie.

### 3.6 Données techniques traitées par Google

- **Métadonnées de connexion** : à chaque requête, Google voit l'adresse IP de votre appareil, l'identifiant de votre compte, l'heure et le volume des échanges ;
- **Firebase App Check / Play Integrity** : un jeton attestant que l'application est authentique, valable 7 jours au plus (30 jours au plus en cas de protection contre le rejeu) ;
- **Firebase Cloud Messaging** : un jeton de notification par appareil, enregistré sur le serveur et lisible seulement par votre compte et par la fonction serveur qui envoie les réveils. Le réveil ne contient rien (ni contenu, ni nom, ni expéditeur, ni type de message) : votre téléphone va ensuite chercher lui-même ses messages chiffrés. Au plus un réveil toutes les 10 secondes par appareil.
- **« Écrit » (facultatif, désactivé au départ)** : si vous et votre contact activez « Montrer quand vous écrivez », votre téléphone dépose, pendant que vous écrivez, un court signal chiffré que seul ce contact peut ouvrir. Il voit alors que vous êtes devant la conversation. Google peut savoir quand vous écrivez, à quel compte, et que ce compte a la conversation à l'écran ; jamais ce que vous écrivez. Le signal suivant remplace le précédent. Le réglage éteint, rien n'est envoyé.
- **Appels** : pour établir un appel, votre téléphone interroge des serveurs STUN publics (Google et Cloudflare) afin de découvrir son adresse IP publique ; ces serveurs voient votre adresse IP et l'heure, jamais le son, l'image ni l'identité de votre correspondant. Quand c'est possible, l'appel passe ensuite directement d'un téléphone à l'autre (pair à pair), chiffré de bout en bout : votre correspondant voit donc votre adresse IP.
- **Relais des appels (Metered)** : ce relais est éteint au lancement du Service ; l'Éditeur peut l'allumer ou l'éteindre sans mise à jour de l'application. Tant qu'il est éteint, aucun appel n'y passe et Metered ne reçoit rien. **Quand il est allumé** et que la connexion directe est impossible (souvent en 4G), ou si vous activez « Appels : toujours relayer », l'appel passe par un serveur relais (TURN) de Metered, société canadienne. Votre téléphone demande pour cela des identifiants temporaires à une fonction serveur, puis contacte le relais au moment de l'appel, même si la connexion directe est finalement retenue. Metered ne voit que des **flux chiffrés**, les **adresses IP** et ports, l'identifiant temporaire (le même pour plusieurs utilisateurs), l'heure et le volume ; jamais le son ni l'image. L'identifiant de votre compte ne lui est pas transmis. Avec « toujours relayer », votre adresse IP n'est pas transmise à votre correspondant et les serveurs STUN ne sont pas utilisés. Si le relais est éteint ou indisponible, certains appels n'aboutissent pas, et « toujours relayer » les refuse.

### 3.7 Ce qui reste uniquement sur votre téléphone

Vos clés privées, le contenu déchiffré de vos messages, la liste de vos contacts (sauf copie chiffrée dans votre sauvegarde, si vous l'activez, § 3.9), votre code (jamais enregistré : seule une dérivation sert à protéger les clés) et les données biométriques (gérées par Android ; l'application n'y a jamais accès). L'application ne fait aucune autre sauvegarde dans le cloud.

Si vous activez le Guetteur, la caméra avant s'allume pendant qu'un message est ouvert, pour repérer un téléphone ou un deuxième visage. Les images sont analysées en mémoire sur votre téléphone, puis effacées aussitôt : elles ne sont ni enregistrées, ni envoyées, et aucun visage n'est reconnu ni comparé. Le Guetteur est désactivé au départ.

L'appareil photo sert à scanner des QR codes et à prendre des photos ou à filmer des vidéos que vous choisissez d'envoyer ; le micro sert aux vocaux, au son des vidéos et aux appels. Ces captures sont chiffrées sur votre téléphone avant tout envoi. Une vidéo est d'abord compressée (720p et 60 secondes au plus) dans un fichier temporaire de l'espace privé de l'application, effacé dès qu'elle est chiffrée ; ses métadonnées (position, date de prise de vue) sont retirées. À la lecture, la vidéo est déchiffrée en mémoire, morceau par morceau, sans jamais être enregistrée en clair.

### 3.8 Ce que nous ne collectons pas

Numéro de téléphone, carnet d'adresses, position en clair ou suivi de vos déplacements, identifiant publicitaire, statistiques d'usage, rapports de plantage, contenu de vos messages (sauf les preuves qu'un destinataire joint à un signalement, § 3.5).

### 3.9 Votre sauvegarde chiffrée (facultative)

Elle est désactivée au départ. Si vous la créez (Réglages → Sauvegarde), votre téléphone chiffre une copie de la liste de vos proches et l'enregistre dans notre base de données ; il la met ensuite à jour quand elle change.

- **Ce qu'elle contient** : vos contacts (@pseudo, identifiant de compte, clé publique, vérification, blocage, sourdine, date d'ajout, image de profil), votre @pseudo et votre image de profil, quelques réglages (écriture abrégée, statut « lu », révélation sous le doigt, relais des appels) et la liste de vos Cercles (nom, responsable, nombre de membres). **Jamais** : vos messages, vos clés privées, votre code, vos coffres de Cercle.
- **Nous ne pouvons pas la lire.** Elle s'ouvre seulement avec votre clé de secours de 30 caractères, créée sur votre téléphone, montrée une seule fois et jamais envoyée. Si vous la perdez, personne ne peut la retrouver ; vous pouvez en créer une autre depuis votre téléphone.
- **Ce que Google voit** : qu'une sauvegarde existe pour votre compte, sa date, son numéro de version et sa taille, arrondie à 16, 64 ou 256 Kio.
- **Sur un nouveau téléphone**, la restauration renvoie une demande à vos contacts : ils voient que votre clé a changé et doivent l'accepter.
- **La supprimer** : Réglages → Sauvegarde → « Supprimer la sauvegarde ».

### 3.10 Votre position (seulement si vous l'envoyez)

- **À votre demande, une fois.** Votre téléphone mesure votre position quand vous confirmez l'envoi dans une conversation à deux, jamais avant, jamais en arrière-plan et jamais de façon répétée. Android vous demande votre accord à ce moment ; vous pouvez n'accorder qu'une position approximative, ou refuser.
- **Scellée.** Elle voyage dans un message chiffré de bout en bout, comme un texte, et s'efface en 24 heures. L'Éditeur et Google ne la reçoivent jamais en clair, et rien n'indique au serveur que ce message contient une position. Exception : si votre destinataire joint ce message à un signalement (§ 3.5), l'Éditeur la lit pour traiter ce signalement.
- **Votre appli de cartes.** Luzelle n'affiche pas de carte. Si vous touchez « Ouvrir dans les cartes », la position est transmise à l'application de cartes de votre téléphone, qui la traite selon ses propres règles. Un avertissement s'affiche la première fois.

## 4. Pourquoi et sur quelle base légale

- **Fournir le Service** (compte, @pseudo, clés, acheminement des messages, pièces jointes, Cercles, appels et leur relais, sauvegarde chiffrée si vous l'activez, position si vous l'envoyez, signal « écrit » si vous l'activez, suppression en 24 h) : exécution du contrat que constituent les Conditions d'utilisation (article 6.1.b du RGPD).
- **Sécuriser le Service et lutter contre les abus** (vérification de l'e-mail, App Check, quotas, traitement des signalements et examen des preuves jointes, engagements d'expéditeur, suspension de comptes) : intérêt légitime de l'Éditeur et des utilisateurs à disposer d'un service sûr (article 6.1.f du RGPD).
- **Répondre aux obligations légales et aux demandes des autorités** : obligation légale (article 6.1.c du RGPD).

Nous ne faisons ni profilage, ni publicité, ni décision automatisée produisant des effets juridiques.

## 5. Qui reçoit vos données

- **Google**, sous-traitant de l'Éditeur pour l'hébergement (Firebase : Authentication, Cloud Firestore, Cloud Messaging, App Check) et pour les **fonctions serveur** (Google Cloud Functions, région europe-west1, Belgique) qui envoient les réveils de notification, délivrent les identifiants temporaires du relais des appels quand il est allumé, déconnectent toutes vos sessions à votre demande et font le nettoyage quotidien ; ces fonctions ne reçoivent aucun contenu en clair. Cadre : « Firebase Data Processing and Security Terms » et conditions de Google Cloud. Liste des sous-traitants ultérieurs de Google : firebase.google.com/terms/subprocessors.
- **Cloudflare** et **Google**, pour les serveurs STUN publics des appels (`stun.cloudflare.com`, `stun.l.google.com`) : ils reçoivent seulement l'adresse IP de votre téléphone au moment d'un appel (§ 3.6).
- **Metered** (Next Path Software Consulting Inc., Ontario, Canada), pour le relais des appels, seulement quand il est allumé : il transporte des flux chiffrés et voit les adresses IP, l'heure et le volume (§ 3.6). Cadre : son accord de traitement des données (metered.ca/gdpr), qui fait partie de ses conditions.
- **Les autres utilisateurs** : votre @pseudo et vos clés publiques ; vos contacts reçoivent bien sûr ce que vous leur envoyez ; votre statut « lu » si vous le laissez visible ; les membres d'un Cercle voient la liste des membres et le vote de chacun dans les sondages.
- **L'application de cartes de votre téléphone**, seulement quand vous y ouvrez une position (§ 3.10).
- **Les autorités** habilitées, sur réquisition légale. L'Éditeur ne peut communiquer que ce qu'il détient : il ne détient pas le contenu déchiffré de vos messages, en dehors des preuves jointes à un signalement.

Vos données ne sont ni vendues ni louées.

## 6. Où sont vos données

- La base de données Cloud Firestore est hébergée dans la région multi-régionale européenne « eur3 ».
- Firebase Authentication traite les données de compte **exclusivement aux États-Unis**. Firebase Cloud Messaging et App Check sont des services mondiaux. Les fonctions serveur (Cloud Functions) s'exécutent dans l'Union européenne (europe-west1, Belgique). Les serveurs STUN de Google et de Cloudflare sont mondiaux. Le relais de Metered, quand il est allumé, dépend d'installations principales au Canada et de serveurs situés dans plusieurs régions du monde.
- Les transferts hors de l'Union européenne opérés par Google sont encadrés par la certification de Google LLC au **cadre de protection des données UE–États-Unis** (Data Privacy Framework) et, à défaut, par les **clauses contractuelles types** de la Commission européenne intégrées aux conditions de Firebase. La validité de ce cadre fait l'objet d'un recours devant la Cour de justice de l'Union européenne ; cette section sera mise à jour si sa situation change. Pour Cloudflare, son accord de traitement des données (cloudflare.com/cloudflare-customer-dpa) prévoit ce même cadre pour les États-Unis et les clauses contractuelles types pour les autres transferts. Pour Metered, sa politique s'appuie, pour les données envoyées au Canada, sur la décision d'adéquation de la Commission européenne ; son accord de traitement prévoit que le relais peut aussi passer par des pays sans décision d'adéquation.

## 7. Combien de temps

- **Messages, demandes, pièces jointes** : illisibles 24 heures après leur envoi (la lecture est refusée par le serveur), puis supprimés physiquement par l'application de leur propriétaire et, côté serveur, par la **suppression automatique** de Cloud Firestore (TTL) à l'échéance de chaque contenu, doublée d'une tâche quotidienne de nettoyage. Cette suppression automatique intervient en général dans les 24 heures qui suivent l'échéance : un contenu expiré, toujours chiffré et illisible, peut donc rester stocké environ un jour de plus.
- **Ancienne version d'un message modifié après lecture** : sur le téléphone du destinataire seulement, jusqu'à l'effacement du message (24 heures) ; jamais dans un Cercle.
- **Signal « écrit »** : remplacé par le suivant, sans valeur après 30 secondes, puis supprimé par la suppression automatique du serveur.
- **Autorisations de partage** : 10 minutes de validité, puis suppression par l'application et par la suppression automatique du serveur.
- **Compte, profil, @pseudo, clés publiques, réglages** : tant que votre compte existe ; supprimés immédiatement lorsque vous supprimez votre compte depuis l'application (Réglages → « Supprimer mon compte »), ou sous 30 jours après une demande par e-mail. Google efface ensuite ses sauvegardes dans un délai de 180 jours au plus.
- **Sauvegarde chiffrée** (si vous l'avez créée) : tant que votre compte existe ou jusqu'à ce que vous la supprimiez. Chaque mise à jour remplace la précédente. Quand vous la supprimez, son contenu est effacé ; il reste un numéro de version et une date, qui empêchent de remettre en place une ancienne copie, et qui sont supprimés avec le compte.
- **Compteurs anti-abus** (actions, signalements, signal « écrit ») : supprimés avec le compte s'ils n'ont pas servi depuis 24 heures. Sinon, pour empêcher qu'un compte remette ses compteurs à zéro en les supprimant, ils sont conservés, après effacement de l'étiquette technique qui pouvait désigner un destinataire : il ne reste que des nombres et des dates (et, pour les signalements, le numéro aléatoire du dernier), sans lien avec un profil ni une adresse. Une tâche quotidienne les efface automatiquement dès que toutes leurs fenêtres sont échues, au plus tard 3 jours après la suppression du compte.
- **Jeton de notification** : tant que l'appareil est connecté ; supprimé à la déconnexion, à la suppression du compte, ou automatiquement s'il n'a pas été renouvelé depuis 60 jours (l'application le renouvelle au moins tous les 30 jours).
- **Journaux de connexion de Google (adresse IP)** : quelques semaines, selon Google.
- **Signalements et preuves jointes** : 12 mois au plus après leur traitement, pour la sécurité du Service et l'éventuelle défense de droits ; ils sont supprimés automatiquement 12 mois après leur dépôt.
- **Relais des appels, quand il est allumé** : Metered indique garder 30 jours les données de connexion, dont les adresses IP.
- **Sur votre téléphone** : les messages sont effacés au plus tard 24 heures après leur envoi ; les pétales et les fleurs, au plus tard 48 heures après le début de l'Anneau ; le reste jusqu'à ce que vous effaciez l'application ou utilisiez « Se déconnecter et tout effacer de ce téléphone ».

## 8. Sécurité

Chiffrement de bout en bout (protocole Signal : PQXDH puis Double Ratchet), enveloppes scellées sans expéditeur, tailles de messages normalisées, clés stockées dans le coffre matériel du téléphone (Android Keystore, StrongBox si disponible), base locale chiffrée, code et biométrie, blocage des captures d'écran, communications réseau chiffrées (TLS), règles d'accès strictes côté serveur testées contre plus d'une centaine d'attaques. Aucun système n'est invulnérable ; en cas de violation de données présentant un risque pour vous, l'Éditeur informera la CNIL et, si nécessaire, les personnes concernées.

## 9. Mineurs

Le Service est réservé aux personnes de 15 ans ou plus. En France, une personne de 15 ans ou plus peut consentir seule au traitement de ses données pour un service en ligne. Certaines fonctions sont réservées aux personnes majeures.

## 10. Vos droits

Vous disposez des droits d'accès, de rectification, d'effacement, de limitation, d'opposition (pour les traitements fondés sur l'intérêt légitime) et de portabilité, ainsi que du droit de définir des directives sur le sort de vos données après votre décès.

- Pour les exercer, écrivez à **borisessome16@gmail.com** depuis l'adresse e-mail de votre compte, en indiquant votre @pseudo. Une réponse vous est apportée dans un délai d'un mois (prolongeable de deux mois si la demande est complexe, avec information préalable).
- La rectification de votre adresse e-mail ou de votre @pseudo peut être demandée à la même adresse ; la suppression du compte est décrite sur la page « Suppression du compte et des données ».
- Le contenu de vos messages n'étant jamais détenu en clair par l'Éditeur (hors preuves jointes à un signalement), il ne peut pas vous être communiqué par lui. Il en va de même du contenu de votre sauvegarde chiffrée.

Si vous estimez que vos droits ne sont pas respectés, vous pouvez introduire une réclamation auprès de la **CNIL** : www.cnil.fr, 3 place de Fontenoy, TSA 80715, 75334 Paris Cedex 07.

## 11. Modifications

Toute modification importante de cette politique vous est annoncée dans l'application avant son entrée en vigueur. La date de version figure en tête du document.
