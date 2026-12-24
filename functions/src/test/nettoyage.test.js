'use strict';
const { describe, it } = require('node:test');
const assert = require('node:assert/strict');
const { nettoyer, compteurNeutre, GROUPES_TTL } = require('../nettoyage');
const { FauxFirestore, Ts } = require('./faux-firestore');

const H = 3600e3, J = 24 * H;
const T0 = Date.UTC(2027, 0, 15, 3, 17);
const ago = (ms) => Ts.fromMillis(T0 - ms);

describe('nettoyage quotidien', () => {
  it('compteur neutre seulement si toutes ses fenêtres sont échues', () => {
    assert.equal(compteurNeutre({ ws: ago(2 * J), ds: ago(2 * J) }, T0), true);
    assert.equal(compteurNeutre({ ws: ago(2 * J), ds: ago(23 * H) }, T0), false);
    assert.equal(compteurNeutre({ ws: ago(2 * J), ds: ago(2 * J), cs: ago(20 * H), cn: 3 }, T0), false);
    assert.equal(compteurNeutre({ ds: ago(2 * J) }, T0), true); // rcap : pas de ws
  });

  it('supprime les compteurs orphelins neutres, garde les autres', async () => {
    const db = new FauxFirestore();
    db.set('users/vivant0001', { handle: 'v' });
    db.set('rate/vivant0001', { ws: ago(3 * J), n: 1, ds: ago(3 * J), dn: 1, m: '' });   // profil présent
    db.set('rate/orphel0001', { ws: ago(3 * J), n: 1, ds: ago(3 * J), dn: 1, m: '' });   // orphelin neutre
    db.set('rate/orphel0002', { ws: ago(2 * H), n: 1, ds: ago(2 * H), dn: 1, m: 'x' });  // orphelin encore actif
    db.set('rate/orphel0003', { ws: ago(3 * J), n: 1, ds: ago(3 * J), dn: 1, m: '', cs: ago(2 * H), cn: 4 }); // volume actif
    db.set('rcap/orphel0001', { ds: ago(3 * J), dn: 2, m: '' });
    db.set('rcap/vivant0001', { ds: ago(3 * J), dn: 2, m: '' });
    db.set('fcap/orphel0001', { ws: ago(3 * J), n: 1, ds: ago(3 * J), dn: 2, m: '' });
    db.set('fcap/orphel0002', { ws: ago(2 * H), n: 1, ds: ago(2 * H), dn: 2, m: '' });
    const b = await nettoyer(db, Ts, T0);
    assert.equal(b.compteurs, 3);
    assert.deepEqual([...db.docs.keys()].filter((p) => /^(rate|rcap|fcap)\//.test(p)).sort(),
      ['fcap/orphel0002', 'rate/orphel0002', 'rate/orphel0003', 'rate/vivant0001', 'rcap/vivant0001']);
  });

  it('supprime les signalements de plus de 12 mois et les jetons non renouvelés depuis 60 jours', async () => {
    const db = new FauxFirestore();
    db.set('reports/ancienAAAAAAAAAAAAAAAAAA', { at: ago(366 * J) });
    db.set('reports/recentAAAAAAAAAAAAAAAAAA', { at: ago(300 * J) });
    db.set('push/bob0000001/tok/1', { t: 'x'.repeat(100), at: ago(61 * J) });
    db.set('push/bob0000001/tok/2', { t: 'x'.repeat(100), at: ago(10 * J) });
    const b = await nettoyer(db, Ts, T0);
    assert.equal(b.signalements, 1);
    assert.equal(b.jetons, 1);
    assert.ok(db.docs.has('reports/recentAAAAAAAAAAAAAAAAAA'));
    assert.ok(db.docs.has('push/bob0000001/tok/2'));
  });

  it('filet TTL : documents expirés depuis plus d\'1 h dans chaque groupe, rien de vivant', async () => {
    const db = new FauxFirestore();
    db.set('mail/bob0000001/items/vieux', { exp: ago(2 * H) });
    db.set('mail/bob0000001/items/vivant', { exp: Ts.fromMillis(T0 + 20 * H) });
    db.set('mail/bob0000001/items/limite', { exp: ago(30 * 60e3) }); // < 1 h : laissé au TTL
    db.set('req/bob0000001/items/vieux', { exp: ago(3 * H) });
    db.set('dmail/bob0000001/d2/vieux', { exp: ago(3 * H) });
    db.set('blobs/b1/c/0', { exp: ago(3 * H) });
    db.set('circles/c1/msgs/m1', { exp: ago(3 * H) });
    db.set('qrt/bob0000001/t/0', { exp: ago(3 * H) });              // jeton de QR à usage unique expiré
    db.set('frappe/f1', { exp: ago(3 * H) });                       // « en train d'écrire »
    const b = await nettoyer(db, Ts, T0);
    assert.deepEqual(b.expires, { items: 2, c: 1, msgs: 1, d2: 1, t: 1, frappe: 1 });
    assert.deepEqual([...db.docs.keys()].sort(), ['mail/bob0000001/items/limite', 'mail/bob0000001/items/vivant']);
    assert.ok(GROUPES_TTL.includes('links'));
    assert.ok(GROUPES_TTL.includes('t'));
  });

  it('pagination et plafond : 5 000 suppressions au plus par exécution', async () => {
    const db = new FauxFirestore();
    for (let i = 0; i < 5200; i++) db.set(`mail/bob0000001/items/m${String(i).padStart(5, '0')}`, { exp: ago(2 * H + i) });
    const b = await nettoyer(db, Ts, T0);
    assert.equal(b.suppressions, 5000);
    assert.equal(b.plafondAtteint, true);
    assert.equal(db.docs.size, 200);
  });

  it('un index manquant n\'arrête pas les autres étapes', async () => {
    const db = new FauxFirestore();
    db.sansIndex = (q) => q.o === 'exp';
    db.set('reports/ancienAAAAAAAAAAAAAAAAAA', { at: ago(400 * J) });
    const b = await nettoyer(db, Ts, T0);
    assert.equal(b.signalements, 1);
    assert.equal(b.erreurs.length, GROUPES_TTL.length);
  });
});
