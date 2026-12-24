'use strict';
/*
 * Luzelle — attaques contre la SAUVEGARDE CHIFFRÉE (docs/SECURITE.md § 21).
 *   sauvegardes/{uid} = { env, v, at } : titulaire seul, paliers fixes, version + 1, une unité par écriture,
 *   suppression réelle avec le profil seulement.
 *   « SVxx » : attaques, elles DOIVENT être refusées ; « LSVxx » : usage légitime.
 */
const { describe, it, before, beforeEach, after } = require('node:test');
const assert = require('node:assert/strict');
const { creerHarnais, T, B, MIN, H, NOW } = require('./lib/harnais');

let h;
const A = { uid: 'alice000001' }, E = { uid: 'eve0000001' };
const ms = (v) => (v && v.ms !== undefined ? v.ms : v.toMillis());
const K = 1024;
const doc = (u) => `sauvegardes/${u.uid}`;
const sauv = (v, o = {}) => Object.assign({ env: B(16 * K), v, at: NOW }, o);
const ok = async (p, msg) => { const r = await p; assert.ok(r.ok, `${msg} — attendu AUTORISÉ, refusé : ${r.why}`); };
const ko = async (p, msg) => { const r = await p; assert.ok(!r.ok, `FAILLE ${msg} — attendu REFUSÉ, mais AUTORISÉ`); };

async function rateOp(uid, tag) {
  const cur = await h.raw(`rate/${uid}`);
  if (!cur) return { op: 'set', path: `rate/${uid}`, data: { ws: NOW, n: 1, ds: NOW, dn: 1, m: tag } };
  const now = Date.now();
  const w = now >= ms(cur.ws) + 10 * MIN ? { ws: NOW, n: 1 } : { ws: T.at(ms(cur.ws)), n: cur.n + 1 };
  const d = now >= ms(cur.ds) + 24 * H ? { ds: NOW, dn: 1 } : { ds: T.at(ms(cur.ds)), dn: cur.dn + 1 };
  return { op: 'set', path: `rate/${uid}`, data: Object.assign(w, d, { m: tag }) };
}
/** Écriture payée de la sauvegarde de [cible] par [u]. */
const ecrire = async (u, data, cible = u, tag = `sv:${cible.uid}`) =>
  h.batch(u, [{ op: 'set', path: doc(cible), data }, await rateOp(u.uid, tag)]);
const profil = (u, nom) => [{ op: 'delete', path: `users/${u.uid}` }, { op: 'delete', path: `handles/${nom}` }];
const poser = (v = 5, env = B(16 * K)) => h.seed(doc(A), { env, v, at: T.ago(H) });

before(async () => { h = await creerHarnais(); console.log(`# moteur de règles : ${h.mode} (sauvegarde)`); });
after(async () => { await h.close(); });
beforeEach(async () => {
  await h.clear();
  for (const [u, name] of [[A, 'alice'], [E, 'eve']]) {
    await h.seed(`users/${u.uid}`, { handle: name, age15: true, createdAt: T.ago(24 * H) });
    await h.seed(`handles/${name}`, { uid: u.uid });
  }
});

describe('Sauvegarde : usage légitime', () => {
  it('LSV01 créer, relire, mettre à jour, effacer le contenu, recréer', async () => {
    await ok(h.get(A, doc(A)), 'lecture avant création');
    await ok(ecrire(A, sauv(1)), 'création');
    await ok(h.get(A, doc(A)), 'relecture');
    await ok(ecrire(A, sauv(2, { env: B(64 * K) })), 'mise à jour, 64 Kio');
    await ok(ecrire(A, sauv(3, { env: B(256 * K) })), 'mise à jour, 256 Kio');
    await ok(ecrire(A, sauv(4, { env: B(0) })), 'effacement du contenu');
    await ok(ecrire(A, sauv(5)), 'nouvelle sauvegarde après effacement');
  });
  it('LSV02 suppression du compte : sauvegarde et profil dans le même lot', async () => {
    await poser();
    await ok(h.batch(A, [{ op: 'delete', path: doc(A) }, ...profil(A, 'alice')]), 'suppression avec le profil');
    assert.equal(await h.raw(doc(A)), undefined);
  });
});

describe('Sauvegarde : attaques', () => {
  it('SV01 lire ou lister la sauvegarde d\'autrui', async () => {
    await poser();
    await ko(h.get(E, doc(A)), 'SV01 lecture par un tiers');
    await ko(h.get(null, doc(A)), 'SV01 lecture sans connexion');
    await ko(h.get({ uid: A.uid, verified: false }, doc(A)), 'SV01 e-mail non vérifié');
    await ko(h.list(E, 'sauvegardes', { limit: 1 }), 'SV01 liste');
    await ko(h.listGroup(E, 'sauvegardes', { limit: 1 }), 'SV01 requête de groupe');
  });
  it('SV02 créer, écraser ou supprimer la sauvegarde d\'autrui', async () => {
    await ko(ecrire(E, sauv(1), A), 'SV02 création par un tiers (étiquette de la victime)');
    await ko(ecrire(E, sauv(1), A, `sv:${E.uid}`), 'SV02 création par un tiers (son étiquette)');
    await poser();
    await ko(ecrire(E, sauv(6), A), 'SV02 écrasement par un tiers');
    // Profil de la victime déjà supprimé : seule l'identité protège encore le document.
    await h.clear();
    await poser();
    await ko(h.batch(E, [{ op: 'delete', path: doc(A) }]), 'SV02 suppression par un tiers');
  });
  it('SV03 remettre une ancienne version', async () => {
    await poser(5);
    for (const v of [1, 4, 5, 7, 5.5, '6']) await ko(ecrire(A, sauv(v)), `SV03 version ${v} après 5`);
    await ko(h.batch(A, [{ op: 'delete', path: doc(A) }]), 'SV03 effacer pour repartir de 1');
  });
  it('SV04 créer à une version choisie, ou vide', async () => {
    for (const v of [0, 2, -1, 1000]) await ko(ecrire(A, sauv(v)), `SV04 création à la version ${v}`);
    await ko(ecrire(A, sauv(1, { env: B(0) })), 'SV04 création vide');
  });
  it('SV05 taille, type, champs, heure', async () => {
    for (const n of [1, 16 * K - 1, 16 * K + 1, 100 * K, 512 * K]) await ko(ecrire(A, sauv(1, { env: B(n) })), `SV05 ${n} octets`);
    await ko(ecrire(A, sauv(1, { env: 'x'.repeat(16 * K) })), 'SV05 texte au lieu d\'octets');
    await ko(ecrire(A, sauv(1, { cle: 'secret' })), 'SV05 champ en trop');
    await ko(ecrire(A, { env: B(16 * K), v: 1 }), 'SV05 sans date');
    await ko(ecrire(A, sauv(1, { at: T.ago(H) })), 'SV05 date du client');
    await ko(ecrire(A, sauv(1, { at: T.in(H) })), 'SV05 date future');
  });
  it('SV06 écrire sans payer', async () => {
    await ko(h.batch(A, [{ op: 'set', path: doc(A), data: sauv(1) }]), 'SV06 création sans unité');
    await ko(ecrire(A, sauv(1), A, 'x'), 'SV06 création, autre étiquette');
    await poser();
    await ko(h.batch(A, [{ op: 'set', path: doc(A), data: sauv(6) }]), 'SV06 mise à jour sans unité');
    await ko(h.batch(A, [{ op: 'set', path: doc(A), data: sauv(6, { env: B(0) }) }]), 'SV06 effacement sans unité');
  });
  it('SV07 quota de 10 min épuisé', async () => {
    await poser();
    await h.seed(`rate/${A.uid}`, { ws: T.ago(MIN), n: 60, ds: T.ago(MIN), dn: 60, m: 'x' });
    await ko(ecrire(A, sauv(6)), 'SV07 61e unité');
  });
  it('SV08 après la suppression du compte : pas de sauvegarde orpheline, pas de suppression répétée', async () => {
    await h.clear();
    await ko(ecrire(A, sauv(1)), 'SV08 création sans profil');
    await ko(h.batch(A, [{ op: 'delete', path: doc(A) }]), 'SV08 suppression d\'un document absent');
  });
});
