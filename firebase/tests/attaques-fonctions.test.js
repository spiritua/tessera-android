'use strict';
/*
 * Luciole — attaques contre la collection des JETONS DE NOTIFICATION (agent « fonctions serveur »).
 *   push/{uid}/tok/{d} : jeton FCM de l'appareil d (1 à 5), lu par les fonctions reveil* (compte de
 *   service). Titulaire seul, taille bornée, heure serveur, chaque publication payée d'une unité.
 *   « FNxx » : attaques, elles DOIVENT être refusées ; « LFNxx » : usage légitime.
 * Chaque protection a sa mutation (mutations.js, préfixe « fonctions : »).
 */
const { describe, it, before, beforeEach, after } = require('node:test');
const assert = require('node:assert/strict');
const { creerHarnais, T, B, MIN, H, NOW } = require('./lib/harnais');

let h;
const A = { uid: 'alice000001' }, E = { uid: 'eve0000001' };
const ms = (v) => (v && v.ms !== undefined ? v.ms : v.toMillis());
const JETON = 'fcm:' + 'x'.repeat(148);
const jeton = (o = {}) => Object.assign({ t: JETON, at: NOW }, o);
const tok = (u, d = 1) => `push/${u.uid}/tok/${d}`;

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
/** Publication payée du jeton de l'appareil d de u. */
async function publier(u, d = 1, data = jeton(), etiquette = `p:${u.uid}/${d}`) {
  return h.batch(u, [{ op: 'set', path: tok(u, d), data }, await rateOp(u.uid, etiquette)]);
}

before(async () => { h = await creerHarnais(); console.log(`# moteur de règles : ${h.mode} (fonctions)`); });
after(async () => { await h.close(); });
beforeEach(async () => {
  await h.clear();
  for (const [u, name] of [[A, 'alice'], [E, 'eve']]) {
    await h.seed(`users/${u.uid}`, { handle: name, age15: true, createdAt: T.ago(24 * H) });
    await h.seed(`handles/${name}`, { uid: u.uid });
  }
});

describe('Jetons de notification : usage légitime', () => {
  it('LFN01 publier, faire tourner, relire, lister, supprimer son jeton', async () => {
    await ok(publier(A, 1), 'publication (appareil principal)');
    await ok(publier(A, 3), 'publication (appareil lié 3)');
    await ok(publier(A, 1, jeton({ t: 'fcm:' + 'y'.repeat(150) })), 'rotation du jeton');
    await ok(h.get(A, tok(A)), 'relecture');
    await ok(h.list(A, `push/${A.uid}/tok`, { limit: 5 }), 'liste de ses appareils');
    await ok(h.batch(A, [{ op: 'delete', path: tok(A, 3) }]), 'suppression (déconnexion)');
  });
  it('LFN02 bornes de taille : 32 et 4096 caractères', async () => {
    await ok(publier(A, 1, jeton({ t: 'a'.repeat(32) })), '32 caractères');
    await ok(publier(A, 2, jeton({ t: 'a'.repeat(4096) })), '4096 caractères');
  });
});

describe('Jetons de notification : attaques', () => {
  it('FN01 lire ou lister les jetons d\'autrui (relier un téléphone à un compte)', async () => {
    await h.seed(tok(A), { t: JETON, at: T.ago(H) });
    await ko(h.get(E, tok(A)), 'FN01 lecture par un tiers');
    await ko(h.list(E, `push/${A.uid}/tok`, { limit: 5 }), 'FN01 liste par un tiers');
    await ko(h.get(null, tok(A)), 'FN01 lecture sans connexion');
    await ko(h.listGroup(E, 'tok', { limit: 5 }), 'FN01 requête de groupe sur tous les jetons');
  });
  it('FN02 liste non bornée de ses propres jetons', async () => {
    await ko(h.list(A, `push/${A.uid}/tok`), 'FN02 sans limite');
    await ko(h.list(A, `push/${A.uid}/tok`, { limit: 6 }), 'FN02 limite 6');
  });
  it('FN03 écrire ou supprimer le jeton d\'autrui (détourner ses réveils)', async () => {
    await h.seed(tok(A), { t: JETON, at: T.ago(H) });
    await ko(h.batch(E, [{ op: 'set', path: tok(A), data: jeton({ t: 'fcm:eve' + 'e'.repeat(60) }) }, await rateOp(E.uid, `p:${A.uid}/1`)]), 'FN03 remplacement par un tiers');
    await ko(h.batch(E, [{ op: 'set', path: tok(A, 2), data: jeton() }, await rateOp(E.uid, `p:${A.uid}/2`)]), 'FN03 ajout par un tiers');
    await ko(h.batch(E, [{ op: 'delete', path: tok(A) }]), 'FN03 suppression par un tiers');
  });
  it('FN04 publication gratuite ou payée sous une autre étiquette', async () => {
    await ko(h.batch(A, [{ op: 'set', path: tok(A), data: jeton() }]), 'FN04 création sans unité');
    await ok(publier(A, 1), 'création payée');
    await ko(h.batch(A, [{ op: 'set', path: tok(A), data: jeton({ t: 'fcm:' + 'z'.repeat(150) }) }]), 'FN04 rotation sans unité');
    await ko(h.batch(A, [{ op: 'set', path: tok(A), data: jeton() }]), 'FN04 réécriture identique sans unité');
    await ko(publier(A, 1, jeton(), `p:${A.uid}/2`), 'FN04 unité étiquetée pour un autre appareil');
    await ko(publier(A, 1, jeton(), `p:${E.uid}/1`), 'FN04 unité étiquetée pour un autre compte');
  });
  it('FN05 numéro d\'appareil hors 1 à 5', async () => {
    for (const d of ['0', '6', '9', '01', '1a', 'x', '10']) await ko(publier(A, d), `FN05 appareil « ${d} »`);
  });
  it('FN06 jeton hors bornes ou d\'un autre type (stockage gratuit)', async () => {
    await ko(publier(A, 1, jeton({ t: 'a'.repeat(31) })), 'FN06 31 caractères');
    await ko(publier(A, 1, jeton({ t: 'a'.repeat(4097) })), 'FN06 4097 caractères');
    await ko(publier(A, 1, jeton({ t: B(200) })), 'FN06 octets');
    await ko(publier(A, 1, jeton({ t: ['a'.repeat(40)] })), 'FN06 liste');
  });
  it('FN07 champs en plus ou en moins', async () => {
    await ko(publier(A, 1, jeton({ uid: E.uid })), 'FN07 champ en plus');
    await ko(publier(A, 1, jeton({ x: B(60000) })), 'FN07 charge cachée');
    await ko(publier(A, 1, { t: JETON }), 'FN07 sans date');
    await ko(publier(A, 1, { at: NOW }), 'FN07 sans jeton');
  });
  it('FN08 date fixée par le client (échapper au nettoyage des jetons périmés)', async () => {
    await ko(publier(A, 1, jeton({ at: T.in(365 * 24 * H) })), 'FN08 date dans le futur');
    await ko(publier(A, 1, jeton({ at: T.ago(MIN) })), 'FN08 date passée');
  });
  it('FN09 supprimer un jeton absent (écriture gratuite répétable)', async () => {
    await ko(h.batch(A, [{ op: 'delete', path: tok(A, 4) }]), 'FN09 suppression d\'un document absent');
  });
  it('FN10 compte non vérifié, anonyme ou par téléphone', async () => {
    await ko(publier({ uid: A.uid, verified: false }, 1), 'FN10 e-mail non vérifié');
    await ko(publier({ uid: A.uid, provider: 'anonymous' }, 1), 'FN10 anonyme');
    await ko(publier({ uid: A.uid, provider: 'phone' }, 1), 'FN10 téléphone');
  });
});
