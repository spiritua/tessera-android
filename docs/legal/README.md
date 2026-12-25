# Documents légaux de Luzelle

> **Projets de documents à faire relire par un juriste avant publication.** Rédigés le 22 décembre 2026 à partir du code (`app/`, `firebase/firestore.rules`) et de `docs/SECURITE.md`.

| Document | Français | English | Copie embarquée (`app/src/main/assets/legal/`) |
|---|---|---|---|
| Conditions d'utilisation | `fr/conditions-utilisation.md` | `en/terms-of-use.md` | `fr/cgu.md`, `en/cgu.md` |
| Politique de confidentialité | `fr/politique-confidentialite.md` | `en/privacy-policy.md` | `fr/confidentialite.md`, `en/confidentialite.md` |
| Mentions légales | `fr/mentions-legales.md` | `en/legal-notice.md` | `fr/mentions.md`, `en/mentions.md` |
| Suppression du compte (Google Play) | `fr/suppression-compte.md` | `en/account-deletion.md` | `fr/suppression.md`, `en/suppression.md` |

Les copies embarquées sont lues par `ui/screens/LegalScreen.kt`. **Toute modification d'un document se fait dans `docs/legal/` puis est recopiée dans les assets** (mêmes contenus, noms courts identiques dans les deux langues).

**Dossier complet pour le juriste** (service, données, sous-traitants, questions, coût d'une relecture) : `DOSSIER-JURISTE.md`.

## Points à faire trancher par le juriste

1. **Mentions légales (LCEN art. 1-1)** : les deux options sont rédigées dans un encadré « À compléter par Boris » (`fr/mentions-legales.md`) : adresse et téléphone de l'éditeur, ou anonymat de l'éditeur non professionnel (art. 1-1, II) — mais l'identité du responsable de traitement reste due au titre du RGPD (art. 13) et Google Play affiche le nom du développeur. Pénalité en cas d'omission : art. 1-2 LCEN.
2. **Statut au regard du DSA** : service d'hébergement (stockage d'enveloppes chiffrées) mais probablement pas « plateforme en ligne » (pas de diffusion au public). Obligations retenues dans les CGU : point de contact (art. 11-12), conditions générales claires (art. 14), mécanisme de notification accessible sans compte (art. 16), exposé des motifs des suspensions (art. 17). À confirmer, ainsi que l'art. 18 (signalement aux autorités d'une infraction menaçant la vie ou la sécurité).
3. **Conservation des données d'identification (LCEN art. 6 et décret n° 2021-1362)** : un hébergeur doit conserver certaines données de création de compte et de connexion. Luzelle ne les détient pas lui-même (seul Google journalise les IP, quelques semaines). Mesurer l'obligation pour un particulier hébergé sur Firebase.
4. **Communications électroniques** : Luzelle est un service de communications interpersonnelles non fondé sur la numérotation ; vérifier les obligations éventuelles (déclaration ARCEP non requise a priori, secret des correspondances, réquisitions).
5. **Âge minimum 15 ans** : la loi n° 2023-566 du 7 juillet 2023 (« majorité numérique ») n'est jamais entrée en application ; l'interdiction générale des réseaux sociaux aux moins de 15 ans votée en juillet 2026 a été censurée par le Conseil constitutionnel (décision n° 2026-911 DC du 14 août 2026 ; loi n° 2026-813 du 24 août 2026 promulguée sans cette mesure) ; un nouveau projet de loi a été déposé le 17 décembre 2026 (accès des 13-15 ans avec autorisation parentale, vérification d'âge pour les nouveaux comptes à partir du 1er avril 2027). Les messageries privées semblaient hors champ du texte censuré ; vérifier si le nouveau texte vise les « interactions avec des comptes non acceptés » (Luzelle autorise des demandes de contact). Aujourd'hui la déclaration 15+ repose sur l'art. 45 de la loi Informatique et Libertés et la base contractuelle.
6. **Règlement « Chat Control » (CSAR)** : au 22 décembre 2026, pas d'accord en trilogue (fin des négociations le 8 décembre 2026 sans accord, reprise sous présidence lituanienne en 2027). Le règlement intérimaire (UE) 2026/1881 permet un balayage **volontaire** des messages non chiffrés jusqu'au 3 avril 2028 : aucune obligation actuelle de balayer les messages chiffrés de bout en bout. À surveiller.
7. **Transferts vers les États-Unis** : Firebase Authentication est opéré aux États-Unis. Le Data Privacy Framework a été validé par le Tribunal de l'UE (affaire Latombe, septembre 2025) ; un pourvoi est pendant devant la CJUE.
8. **Écarts entre les documents et l'appli à corriger côté code** :
   - **suppression de compte dans l'appli** : faite (Réglages → « Supprimer mon compte », branche `feat/video`). Restent : le retrait automatique des **Cercles** (aucune API de coffre côté transport pour l'instant) et le **compteur `rate/{uid}`** quand il a servi depuis moins de 24 h — les règles n'en permettent la suppression que s'il est « neutre » (sinon : remise à zéro du quota anti-spam). Depuis la branche `feat/fonctions`, la fonction planifiée `nettoyageQuotidien` (functions/) supprime chaque jour les `rate/{uid}` et `rcap/{uid}` neutres dont le `users/{uid}` n'existe plus : engagement « au plus tard 3 jours après la suppression du compte » (pages Suppression et Confidentialité), **à condition que les fonctions soient déployées** (functions/README.md) ;
   - **signalements** (`reports/`) : supprimés automatiquement 12 mois après leur dépôt par `nettoyageQuotidien` ;
   - **jetons de notification** (`push/{uid}/tok/{d}`, réveils FCM sans contenu) : supprimés à la déconnexion, à la suppression du compte, ou après 60 jours sans renouvellement (`nettoyageQuotidien`) ; mentionnés dans Confidentialité et Suppression ;
   - **lien depuis l'inscription** : la case « J'accepte les conditions » n'ouvre pas encore les documents (raccordement décrit dans le rapport de l'agent juridique) ;
   - connexion **Google** annoncée « si proposée » : non implémentée côté appli à ce jour.
9. **Sauvegarde chiffrée, relais des appels (Metered, éteint au lancement), Cercles jusqu'à 13 personnes** : textes mis à jour (Confidentialité v0.7, CGU et Suppression v0.4) ; questions 14 à 16 du `DOSSIER-JURISTE.md`.
   **Position, messages modifiés, « écrit »** : Confidentialité v0.8, CGU v0.5 ; questions 17 à 19 et fiche « Sécurité des données » de Google Play dans le même dossier.
10. **Médiation de la consommation** (C. consom. L612-1) : a priori non applicable à un particulier fournissant un service gratuit ; à confirmer si le Service devient payant ou professionnel.
