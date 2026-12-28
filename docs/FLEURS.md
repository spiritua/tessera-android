# Luzelle — Anneaux, pétales et fleurs

Code : `fleurs/` (règles pures, moteur, fichiers) et `ui/fleurs/` (écrans). Tests : `FleursMoteurTest`, captures `FleursCaptureTest`.

## Vocabulaire et règles

- **Anneau** : entre deux personnes exactement. 8 **pétales** au plus (photo, ou vidéo de 10 s au plus, avec une description), 24 h dès le premier. Poser un pétale sur plusieurs Anneaux l'envoie séparément à chacun ; personne ne voit les autres.
- **Appareil photo** : le pétale se prend aussi sur place (`CameraPetale`). La photo reste en mémoire ; la vidéo (10 s au plus) passe par un fichier du cache privé, effacé dès que le pétale est posé, remplacé ou abandonné. Rien ne va dans la galerie.
- **Fleur** : naît quand l'Anneau est plein, ou à la fin des 24 h s'il a au moins 4 pétales. Sinon il s'efface. Une seule personne peut le remplir. La fleur fane 24 h plus tard ; un nouvel Anneau, au numéro suivant, est ouvert aussitôt.
- **Montrer** : une fleur est privée. Elle devient visible par les contacts des deux quand chaque personne dont on voit les images a dit oui. Chacune peut la remettre en privé.
- **Champ de fleurs** : le fil. **Luciole** : une par personne et par fleur. Commentaires avec réponses : effaçables par leur auteur et par ceux qui ont des images dans la fleur.

## Échanges

Tout passe par le canal scellé à deux existant (`SealedContent.kind = "fleur"`, charge utile `FleurWire` dans `ext`) et par les pièces jointes chiffrées ordinaires. **Aucune règle serveur n'a changé** : pour le serveur, un pétale ressemble à un message avec pièce jointe.

- Le pétale part 4 s après avoir été posé (annulable jusque-là), daté au moment de l'envoi. Les deux téléphones rangent les pétales connus par (heure, identifiant) : même résultat quel que soit l'ordre d'arrivée. L'heure annoncée n'est crue que si elle est à moins de 10 min de celle du serveur.
- Le serveur efface une pièce jointe 24 h après l'envoi, une fleur vit plus longtemps : le chiffré est donc gardé sur le téléphone (`noBackupFilesDir/fleurs`), ses clés dans un magasin scellé par la clé du coffre. Fichiers effacés dès que la fleur fane.
- Fleur montrée : chaque propriétaire **rechiffre** les images avec des clés neuves et les envoie à ses contacts, 12 lecteurs par dépôt. Les destinataires ne reçoivent jamais d'identifiant de compte : chaque personne porte un nom de code propre à cette fleur (`ReglesFleurs.alias`).
- **Accord** : un oui porte l'empreinte des pétales approuvés et ne vaut que pour eux, un numéro croissant et le dernier numéro connu de l'autre. Un oui antérieur à un retrait, rejoué ou donné pour d'autres images ne publie rien. Un retrait annule les deux accords.
- Bloquer un contact remet d'abord nos fleurs communes en privé partout et retire de chez lui celles que je lui ai montrées (`rompre`).
- Un pétale dont l'heure a été corrigée par le destinataire lui est renvoyée (`HEURE`) : les deux téléphones gardent la même.
- Lucioles et commentaires vont au propriétaire qui a montré la fleur, qui les relaie à l'autre ; chacun raconte ensuite l'état complet à ses contacts. L'auteur est toujours déduit de l'expéditeur authentifié ; seul l'autre propriétaire peut en rapporter un, jamais en mon nom.
- Un commentaire écrit pendant que la fleur est privée le reste, même si elle est montrée ensuite.
- Quota : une fleur montrée et ses nouvelles n'utilisent jamais plus de la moitié des envois autorisés ; les nouvelles ont en plus un budget (60 envois, puis 1 toutes les 6 min).

## Limites

- Une fleur reçue n'est pas signée par chaque personne qui y figure : un contact qui triche peut fabriquer une fleur au nom d'une connaissance commune, comme il pourrait fabriquer une fausse capture.
- Une personne qui a vu une fleur a pu en garder une copie ; l'écran le dit avant de montrer.
- Les deux propriétaires se font confiance pour relayer honnêtement les commentaires de leurs contacts.
- Appareils liés : ni Anneau ni fleur, comme pour les Cercles.
- Un contact dont la version est antérieure à `Fonctions.FLEURS` ignore les pétales ; l'écran de l'Anneau l'indique sans bloquer.
- Un téléphone éteint plus de 24 h manque les pétales envoyés entre-temps, comme les messages.
- Le signalement d'un commentaire prévient les propriétaires de la fleur ; si l'auteur est un contact, le signalement complet du compte est proposé.
