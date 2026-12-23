'use strict';
/*
 * Tessera — fonctions serveur (Blaze, franchise gratuite : 2 millions d'appels par mois).
 *
 * revoquerSessions (audit AUD-02) : « Déconnecter toutes les sessions ».
 *   Tous les appareils d'un compte partagent le même uid Firebase ; un appareil révoqué ou volé garde
 *   sa session (jeton de rafraîchissement) et donc l'accès aux règles estMoi(uid). Pour un compte
 *   Google, il n'y a même pas de mot de passe à changer. Cette fonction révoque TOUS les jetons de
 *   rafraîchissement du compte : chaque appareil (y compris les légitimes) devra se reconnecter ; les
 *   jetons d'identité déjà émis restent valides au plus 1 h (limite de Firebase Auth).
 *
 * Protections : App Check imposé (Play Integrity), connexion récente exigée (moins de 5 min : on ne
 * déconnecte pas tout le monde avec un téléphone laissé déverrouillé depuis des jours), 2 instances
 * au plus et 128 Mio (aucune dérive de coût possible même en cas d'appels en rafale).
 */
const { onCall, HttpsError } = require('firebase-functions/v2/https');
const { initializeApp } = require('firebase-admin/app');
const { getAuth } = require('firebase-admin/auth');

initializeApp();

const CONNEXION_RECENTE_S = 5 * 60;

exports.revoquerSessions = onCall(
  { region: 'europe-west1', enforceAppCheck: true, maxInstances: 2, memory: '128MiB', timeoutSeconds: 30 },
  async (request) => {
    const auth = request.auth;
    if (!auth) throw new HttpsError('unauthenticated', 'Connexion requise.');
    const t = auth.token || {};
    if (t.email_verified !== true || !['password', 'google.com'].includes(t.firebase && t.firebase.sign_in_provider)) {
      throw new HttpsError('permission-denied', 'Compte vérifié requis.');
    }
    const maintenant = Math.floor(Date.now() / 1000);
    if (typeof t.auth_time !== 'number' || maintenant - t.auth_time > CONNEXION_RECENTE_S) {
      throw new HttpsError('failed-precondition', 'Reconnecte-toi (connexion de moins de 5 minutes) puis recommence.');
    }
    await getAuth().revokeRefreshTokens(auth.uid);
    return { ok: true, revoqueA: maintenant };
  },
);
