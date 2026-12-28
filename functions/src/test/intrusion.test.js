'use strict';
/* Test d'intrusion du 28/12/2026 : fonctions serveur. Aucun réseau, Firestore simulé. */
const { describe, it } = require('node:test');
const assert = require('node:assert/strict');
const { nettoyer } = require('../nettoyage');
const { FauxFirestore, Ts } = require('./faux-firestore');
const H = 3600e3, J = 24 * H, T0 = Date.UTC(2027, 0, 15, 3, 17);
const ago = (m) => Ts.fromMillis(T0 - m);

describe('intrusion : fonctions', () => {
  it('PX10 des comptes inactifs épuisent le budget du nettoyage : signalements et jetons jamais purgés', async () => {
    const db = new FauxFirestore();
    for (let i = 0; i < 8000; i++) {
      const u = `dormeur${String(i).padStart(5, '0')}`;
      db.set(`users/${u}`, { handle: u }); db.set(`rate/${u}`, { ws: ago(9 * J), n: 1, ds: ago(9 * J), dn: 1, m: '' });
    }
    db.set('reports/vieuxAAAAAAAAAAAAAAAAAAA', { at: ago(400 * J) });
    db.set('push/bob0000001/tok/1', { t: 'x'.repeat(100), at: ago(90 * J) });
    db.set('circles/c1/msgs/m1', { exp: ago(3 * J) });
    const bilans = [await nettoyer(db, Ts, T0), await nettoyer(db, Ts, T0 + J)];
    const restes = ['reports/vieuxAAAAAAAAAAAAAAAAAAA', 'push/bob0000001/tok/1', 'circles/c1/msgs/m1'].filter((p) => db.docs.has(p));
    assert.deepEqual(restes, [], `FAILLE PX10 après 2 nuits ; lectures ${bilans.map((b) => b.lectures)}, signalements ${bilans.map((b) => b.signalements)}`);
  });

  it('PR11 revoquerSessions : anonyme, non vérifié, connexion ancienne, auth_time en texte', async () => {
    process.env.GCLOUD_PROJECT = 'tessera-test';
    const { revoquerSessions } = require('../index.js');
    const s = Math.floor(Date.now() / 1000);
    const tok = (o) => ({ uid: 'eve0000001', token: Object.assign({ email_verified: true, auth_time: s, firebase: { sign_in_provider: 'password' } }, o) });
    for (const [auth, code] of [[undefined, 'unauthenticated'], [tok({ email_verified: 'true' }), 'permission-denied'],
      [tok({ firebase: { sign_in_provider: 'custom' } }), 'permission-denied'], [tok({ auth_time: s - 301 }), 'failed-precondition'], [tok({ auth_time: String(s) }), 'failed-precondition']]) {
      await assert.rejects(async () => revoquerSessions.run({ auth, data: {} }), (e) => e.code === code, code);
    }
  });
});
