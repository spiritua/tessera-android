'use strict';
/*
 * Luzelle — fonctions serveur (Cloud Functions 2e génération, Node 22, europe-west1, proche de la base
 * Firestore eur3). Tout reste dans la franchise gratuite : voir ../README.md (« Coût estimé »).
 *
 *  revoquerSessions   appelable  « Couper toutes les sessions » (audit AUD-02), Bouclier → appareils.
 *  relaisAppel        appelable  identifiants temporaires du relais TURN des appels (4G) ; déclarée
 *                                seulement si relais.actif existe (posé par ../deployer-cloud-shell.sh).
 *  renouvelerRelais   planifiée  toutes les 2 h : identifiants suivants du relais ; mêmes conditions que relaisAppel.
 *  reveilBoite        Firestore  création dans mail/{uid}/items        → réveil FCM de l'appareil 1.
 *  reveilAppareil     Firestore  création dans dmail/{uid}/d{n}/{mid}  → réveil FCM de l'appareil n.
 *  reveilDemande      Firestore  création dans req/{uid}/items         → réveil FCM de tous les appareils.
 *  nettoyageQuotidien planifiée  1 fois par jour : compteurs orphelins, signalements > 12 mois, jetons
 *                                FCM périmés, documents expirés que le TTL n'a pas encore supprimés.
 *
 * App Check : imposé seulement si le paramètre IMPOSER_APP_CHECK vaut true (false par défaut : les APK
 * de test, signés hors Play, ne passent pas Play Integrity). Passage à true : README, « App Check ».
 */
const fs = require('node:fs');
const path = require('node:path');
const { onCall, HttpsError } = require('firebase-functions/v2/https');
const { onDocumentCreated } = require('firebase-functions/v2/firestore');
const { onSchedule } = require('firebase-functions/v2/scheduler');
const { defineBoolean, defineSecret } = require('firebase-functions/params');
const { initializeApp } = require('firebase-admin/app');
const { getAuth } = require('firebase-admin/auth');
const { getFirestore, Timestamp } = require('firebase-admin/firestore');
const { getMessaging } = require('firebase-admin/messaging');

const { Limiteur } = require('./limiteur');
const { appareilsCibles, Reveilleur } = require('./reveil');
const { nettoyer } = require('./nettoyage');
const { Metered, Reserve, Quota, ErreurRelais } = require('./relais');

initializeApp();

const IMPOSER_APP_CHECK = defineBoolean('IMPOSER_APP_CHECK', {
  default: false,
  description: 'Refuser les appels sans jeton App Check valide (Play Integrity). false tant que des APK de test circulent.',
});

const REGION = 'europe-west1';
// Réglages communs : une seule instance, jamais d'instance gardée au chaud (0 € au repos).
const COMMUN = { region: REGION, maxInstances: 1, minInstances: 0 };

/** App Check (si imposé), connexion et compte vérifié : contrôles communs des fonctions appelables. */
function exigerCompte(request) {
  if (IMPOSER_APP_CHECK.value() && !request.app) {
    throw new HttpsError('unauthenticated', 'Application non reconnue (App Check).');
  }
  const auth = request.auth;
  if (!auth) throw new HttpsError('unauthenticated', 'Connexion requise.');
  const t = auth.token || {};
  if (t.email_verified !== true || !['password', 'google.com'].includes(t.firebase && t.firebase.sign_in_provider)) {
    throw new HttpsError('permission-denied', 'Compte vérifié requis.');
  }
  return auth;
}

// ---------------------------------------------------------------- revoquerSessions (AUD-02)
/*
 * Tous les appareils d'un compte partagent le même uid Firebase ; un appareil révoqué ou volé garde sa
 * session (jeton de rafraîchissement) et donc l'accès aux règles estMoi(uid). Cette fonction révoque TOUS
 * les jetons de rafraîchissement du compte ; l'appli réauthentifie aussitôt le téléphone appelant (il
 * reste connecté). Les jetons d'identité déjà émis restent valides au plus 1 h (limite de Firebase Auth).
 * Protections : connexion récente exigée (moins de 5 min), compte vérifié, App Check si imposé.
 */
const CONNEXION_RECENTE_S = 5 * 60;

exports.revoquerSessions = onCall(
  // enforceAppCheck ne prend qu'une constante : l'imposition est faite dans le corps selon le paramètre.
  { ...COMMUN, maxInstances: 2, memory: '256MiB', cpu: 'gcf_gen1', timeoutSeconds: 30, enforceAppCheck: false },
  async (request) => {
    const auth = exigerCompte(request);
    const t = auth.token;
    const maintenant = Math.floor(Date.now() / 1000);
    if (typeof t.auth_time !== 'number' || maintenant - t.auth_time > CONNEXION_RECENTE_S) {
      throw new HttpsError('failed-precondition', 'Reconnecte-toi (connexion de moins de 5 minutes) puis recommence.');
    }
    await getAuth().revokeRefreshTokens(auth.uid);
    return { ok: true, revoqueA: maintenant };
  },
);

// ---------------------------------------------------------------- relaisAppel (relais TURN des appels)
/*
 * Identifiants TURN temporaires (relais.js). firebase deploy refuse TOUT le déploiement si un secret déclaré
 * n'existe pas : ces fonctions et leurs secrets ne sont donc déclarés que si relais.actif est présent. Le script
 * de déploiement pose ce fichier quand les deux secrets existent ; il part avec le code, l'instance le voit aussi.
 * Quota en mémoire de l'instance : au pire 2 fois QUOTA_MAX par heure (2 instances).
 */
if (fs.existsSync(path.join(__dirname, 'relais.actif'))) {
  const METERED_APP = defineSecret('METERED_APP');
  const METERED_CLE_SECRETE = defineSecret('METERED_CLE_SECRETE');
  const secrets = [METERED_APP, METERED_CLE_SECRETE];
  const quota = new Quota();
  const reserve = () => new Reserve(getFirestore(), () => new Metered({ app: METERED_APP.value(), cle: METERED_CLE_SECRETE.value() }));
  // Code seul (http-401, delai…) : ni compte, ni clé, ni adresse dans les journaux.
  const noter = (e) => console.error('relais', (e instanceof ErreurRelais && e.code) || 'interne');

  exports.relaisAppel = onCall(
    { ...COMMUN, maxInstances: 2, memory: '256MiB', cpu: 'gcf_gen1', timeoutSeconds: 30, enforceAppCheck: false, secrets },
    async (request) => {
      const auth = exigerCompte(request);
      if (!quota.autoriser(auth.uid)) throw new HttpsError('resource-exhausted', 'Trop de demandes, réessaie plus tard.');
      try {
        return await reserve().servir();
      } catch (e) {
        noter(e);
        throw new HttpsError('unavailable', 'Relais indisponible.');
      }
    },
  );

  // Toutes les 2 h : l'identifiant suivant est prêt avant que le précédent ne soit trop court.
  exports.renouvelerRelais = onSchedule(
    { ...COMMUN, schedule: '7 */2 * * *', timeZone: 'Etc/UTC', memory: '256MiB', cpu: 'gcf_gen1', timeoutSeconds: 60, retryCount: 0, secrets },
    async () => { try { await reserve().renouveler(); } catch (e) { noter(e); } },
  );
}

// ---------------------------------------------------------------- Réveils FCM
/*
 * Coût d'abord : CPU « gcf_gen1 » (1/6 de vCPU pour 256 Mio), une invocation à la fois par instance,
 * aucune attente côté serveur (le regroupement est fait par le limiteur, la relève de rattrapage par le
 * téléphone). retry: false : un réveil perdu est rattrapé par le filet de 15 min de l'appli ; un réveil
 * rejoué ferait sonner deux fois. Limiteur et cache des jetons vivent dans l'instance : au plus
 * 1 réveil / 10 s / appareil et par instance, donc au pire maxInstances réveils (3 pour la boîte).
 */
const OPTIONS_REVEIL = { ...COMMUN, memory: '256MiB', cpu: 'gcf_gen1', timeoutSeconds: 20, retry: false };
const limiteur = new Limiteur();
let reveilleur = null;

function reveil(document, maxInstances) {
  return onDocumentCreated({ ...OPTIONS_REVEIL, maxInstances, document }, async (event) => {
    const cible = appareilsCibles(event.document);
    if (!cible) return;
    reveilleur = reveilleur || new Reveilleur(getFirestore(), getMessaging());
    const a = cible.appareils.filter((d) => limiteur.autoriser(`${cible.uid}/${d}`));
    await Promise.all(a.map((d) => reveilleur.reveiller(cible.uid, d)));
  });
}

exports.reveilBoite = reveil('mail/{uid}/items/{mid}', 3);
exports.reveilAppareil = reveil('dmail/{uid}/{boite}/{mid}', 2);
exports.reveilDemande = reveil('req/{uid}/items/{rid}', 1);

// ---------------------------------------------------------------- Nettoyage quotidien
// 1 tâche Cloud Scheduler (3 gratuites par compte de facturation). 4 h 17, heure de Paris.
exports.nettoyageQuotidien = onSchedule(
  { ...COMMUN, schedule: '17 4 * * *', timeZone: 'Europe/Paris', memory: '256MiB', cpu: 'gcf_gen1', timeoutSeconds: 540, retryCount: 0 },
  async () => {
    const bilan = await nettoyer(getFirestore(), Timestamp);
    console.log('nettoyage', JSON.stringify(bilan));
    if (bilan.erreurs.length) console.error('nettoyage : erreurs', bilan.erreurs);
  },
);
