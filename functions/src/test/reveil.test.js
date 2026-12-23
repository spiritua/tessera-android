'use strict';
const { describe, it } = require('node:test');
const assert = require('node:assert/strict');
const { message, appareilsCibles, Reveilleur } = require('../reveil');
const { FauxFirestore } = require('./faux-firestore');

const JETON = 'x'.repeat(152);
const mort = () => { const e = new Error('x'); e.code = 'messaging/registration-token-not-registered'; return e; };

describe('réveil FCM : aucun contenu, aucun expéditeur', () => {
  it('message data-only, haute priorité, données réduites à { t: "w" }', () => {
    const m = message(JETON);
    assert.deepEqual(Object.keys(m).sort(), ['android', 'data', 'token']);
    assert.deepEqual({ ...m.data }, { t: 'w' });
    assert.equal(m.notification, undefined);
    assert.equal(m.android.priority, 'high');
    assert.equal(m.android.notification, undefined);
  });

  it('cibles : boîte → appareil 1, dmail dN → appareil N, demande → tous ; le reste → personne', () => {
    assert.deepEqual(appareilsCibles('mail/alice000001/items/abc'), { uid: 'alice000001', appareils: ['1'] });
    assert.deepEqual(appareilsCibles('dmail/alice000001/d3/abc'), { uid: 'alice000001', appareils: ['3'] });
    assert.deepEqual(appareilsCibles('req/alice000001/items/abc').appareils, ['1', '2', '3', '4', '5']);
    for (const p of ['dmail/alice000001/d1/x', 'dmail/alice000001/d6/x', 'mail/alice000001/autre/x',
      'blobs/b/c/0', 'mail/a/items/x', 'mail/alice000001', 'mail/al!ce00001/items/x']) {
      assert.equal(appareilsCibles(p), null, p);
    }
  });

  it('envoie au jeton de l\'appareil visé, rien s\'il n\'y a pas de jeton', async () => {
    const db = new FauxFirestore();
    db.set('push/bob0000001/tok/1', { t: JETON, at: 1 });
    const envoyes = [];
    const r = new Reveilleur(db, { send: async (m) => { envoyes.push(m); } });
    assert.equal(await r.reveiller('bob0000001', '1'), true);
    assert.equal(await r.reveiller('bob0000001', '2'), false);
    assert.deepEqual(envoyes.map((m) => m.token), [JETON]);
  });

  it('cache : une conversation active ne relit pas le jeton à chaque message', async () => {
    const db = new FauxFirestore();
    db.set('push/bob0000001/tok/1', { t: JETON, at: 1 });
    const h = { t: 0 };
    const r = new Reveilleur(db, { send: async () => {} }, { maintenant: () => h.t });
    for (let i = 0; i < 20; i++) { await r.reveiller('bob0000001', '1'); h.t += 20_000; }
    assert.ok(db.lectures <= 4, `lectures : ${db.lectures}`);
  });

  it('jeton refusé par FCM (désinstallation) : supprimé ; autre erreur : conservé', async () => {
    const db = new FauxFirestore();
    db.set('push/bob0000001/tok/1', { t: JETON, at: 1 });
    db.set('push/bob0000001/tok/2', { t: JETON + 'b', at: 1 });
    const r = new Reveilleur(db, { send: async (m) => {
      if (m.token === JETON) throw mort();
      const e = new Error('x'); e.code = 'messaging/internal-error'; throw e;
    } });
    assert.equal(await r.reveiller('bob0000001', '1'), false);
    assert.equal(await r.reveiller('bob0000001', '2'), false);
    assert.equal(db.docs.has('push/bob0000001/tok/1'), false);
    assert.equal(db.docs.has('push/bob0000001/tok/2'), true);
  });

  it('jeton en cache remplacé par une rotation : nouvel essai avec le jeton à jour, rien n\'est supprimé', async () => {
    const db = new FauxFirestore();
    db.set('push/bob0000001/tok/1', { t: JETON, at: 1 });
    const recus = [];
    const r = new Reveilleur(db, { send: async (m) => { if (m.token === JETON) throw mort(); recus.push(m.token); } });
    await r._jeton('bob0000001', '1'); // ancien jeton en cache
    db.set('push/bob0000001/tok/1', { t: 'n'.repeat(152), at: 2 });
    assert.equal(await r.reveiller('bob0000001', '1'), true);
    assert.deepEqual(recus, ['n'.repeat(152)]);
    assert.equal(db.docs.get('push/bob0000001/tok/1').t, 'n'.repeat(152));
  });
});
