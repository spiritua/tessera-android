'use strict';
/*
 * Luzelle — attaques contre « en train d'écrire » (docs/SECURITE.md § 22).
 *   frappe/{f} = { c, exp } : signal chiffré de 64 octets, f = capacité ; fcap/{uid} : compteur à part.
 *   « FRxx » : attaques, elles DOIVENT être refusées ; « LFRxx » : usage légitime.
 */
const { describe, it, before, beforeEach, after } = require('node:test');
const assert = require('node:assert/strict');
const { creerHarnais, T, B, MIN, H, NOW } = require('./lib/harnais');

let h;
const A = { uid: 'alice000001' }, E = { uid: 'eve0000001' };
const F = 'F'.repeat(22), F2 = 'G'.repeat(22);
const ms = (v) => (v && v.ms !== undefined ? v.ms : v.toMillis());
const signal = (o = {}) => Object.assign({ c: B(64), exp: T.in(5 * MIN) }, o);
const ok = async (p, msg) => { const r = await p; assert.ok(r.ok, `${msg} — attendu AUTORISÉ, refusé : ${r.why}`); };
const ko = async (p, msg) => { const r = await p; assert.ok(!r.ok, `FAILLE ${msg} — attendu REFUSÉ, mais AUTORISÉ`); };

async function compteur(uid, tag) {
  const cur = await h.raw(`fcap/${uid}`);
  if (!cur) return { op: 'set', path: `fcap/${uid}`, data: { ws: NOW, n: 1, ds: NOW, dn: 1, m: tag } };
  const now = Date.now();
  const w = now >= ms(cur.ws) + 10 * MIN ? { ws: NOW, n: 1 } : { ws: T.at(ms(cur.ws)), n: cur.n + 1 };
  const d = now >= ms(cur.ds) + 24 * H ? { ds: NOW, dn: 1 } : { ds: T.at(ms(cur.ds)), dn: cur.dn + 1 };
  return { op: 'set', path: `fcap/${uid}`, data: Object.assign(w, d, { m: tag }) };
}
const poser = async (u, f = F, data = signal(), tag = `f:${f}`) =>
  h.batch(u, [{ op: 'set', path: `frappe/${f}`, data }, await compteur(u.uid, tag)]);
const cap = (o = {}) => h.seed(`fcap/${A.uid}`, Object.assign({ ws: T.ago(MIN), n: 1, ds: T.ago(MIN), dn: 1, m: 'x' }, o));
const seul = (u, data, uid = u.uid) => h.batch(u, [{ op: 'set', path: `fcap/${uid}`, data }]);
/** Vide l'étiquette ; [o] : changements en plus (attaques). */
async function vider(u, o = {}, uid = u.uid, col = 'fcap') {
  const c = await h.raw(`${col}/${uid}`);
  return h.batch(u, [{ op: 'set', path: `${col}/${uid}`, data: Object.assign({ ws: T.at(ms(c.ws)), n: c.n, ds: T.at(ms(c.ds)), dn: c.dn, m: '' }, o) }]);
}

before(async () => { h = await creerHarnais(); console.log(`# moteur de règles : ${h.mode} (frappe)`); });
after(async () => { await h.close(); });
beforeEach(async () => { await h.clear(); });

describe('Frappe : usage légitime', () => {
  it('LFR01 poser, relire, réécrire ; écouter un emplacement encore vide', async () => {
    await ok(h.get(E, `frappe/${F}`), 'écoute avant le premier signal');
    await ok(poser(A), 'premier signal');
    await ok(poser(A), 'réécriture sur place');
    await ok(h.get(E, `frappe/${F}`), 'lecture par qui connaît f');
    assert.equal((await h.raw(`fcap/${A.uid}`)).n, 2);
  });
  it('LFR02 le compteur des vrais messages n\'est pas touché, même épuisé', async () => {
    await h.seed(`rate/${A.uid}`, { ws: T.ago(MIN), n: 60, ds: T.ago(MIN), dn: 60, m: 'x' });
    await ok(poser(A), 'signal avec le quota des messages épuisé');
    assert.equal((await h.raw(`rate/${A.uid}`)).n, 60);
  });
  it('LFR03 nouvelle fenêtre de 10 min puis de 24 h ; compteur échu supprimable', async () => {
    await cap({ ws: T.ago(11 * MIN), n: 30, ds: T.ago(H), dn: 40 });
    await ok(poser(A), 'fenêtre de 10 min échue');
    await cap({ ws: T.ago(25 * H), n: 30, ds: T.ago(25 * H), dn: 150 });
    await ok(poser(A), 'fenêtre de 24 h échue');
    await cap({ ws: T.ago(25 * H), ds: T.ago(25 * H) });
    await ok(h.batch(A, [{ op: 'delete', path: `fcap/${A.uid}` }]), 'compteur échu');
  });
  it('LFR04 suppression du compte : étiquette vidée, nombres et dates gardés', async () => {
    await ok(poser(A), 'préparation');
    const { ws, ds } = await h.raw(`fcap/${A.uid}`);
    await ok(vider(A), 'vider l\'étiquette d\'un compteur actif');
    const c = await h.raw(`fcap/${A.uid}`);
    assert.equal(c.m, '');
    assert.deepEqual([c.n, c.dn, ms(c.ws), ms(c.ds)], [1, 1, ms(ws), ms(ds)]);
    // Même geste sur le compteur des messages, dont l'étiquette nomme la boîte du destinataire.
    await h.seed(`rate/${A.uid}`, { ws: T.ago(MIN), n: 3, ds: T.ago(MIN), dn: 3, m: `m:${E.uid}/${F}` });
    await ok(vider(A, {}, A.uid, 'rate'), 'vider l\'étiquette de rate');
    assert.equal((await h.raw(`rate/${A.uid}`)).m, '');
  });
});

describe('Relais des appels : réserve d\'identifiants', () => {
  it('RL01 relais/actuel n\'est ni lisible ni modifiable par un client', async () => {
    await h.seed('relais/actuel', { ids: [], tentative: 1, epuise: false });
    await ko(h.get(A, 'relais/actuel'), 'RL01 lecture');
    await ko(h.list(A, 'relais', { limit: 1 }), 'RL01 liste');
    await ko(h.batch(A, [{ op: 'set', path: 'relais/actuel', data: { ids: [], tentative: 0, epuise: true } }]), 'RL01 écriture');
    await ko(h.batch(A, [{ op: 'delete', path: 'relais/actuel' }]), 'RL01 suppression');
  });
});

describe('Frappe : attaques', () => {
  it('FR01 découvrir ou effacer les signaux', async () => {
    await ok(poser(A), 'préparation');
    await ko(h.list(E, 'frappe', { limit: 1 }), 'FR01 liste');
    await ko(h.listGroup(E, 'frappe', { limit: 1 }), 'FR01 requête de groupe');
    await ko(h.get(null, `frappe/${F}`), 'FR01 lecture sans connexion');
    await ko(h.get({ uid: E.uid, verified: false }, `frappe/${F}`), 'FR01 e-mail non vérifié');
    await ko(h.batch(A, [{ op: 'delete', path: `frappe/${F}` }]), 'FR01 suppression');
  });
  it('FR02 forme du signal : champs en clair, taille, type, identifiant devinable', async () => {
    await ko(poser(A, F, signal({ de: A.uid })), 'FR02 expéditeur en clair');
    for (const n of [0, 63, 65, 4096]) await ko(poser(A, F, signal({ c: B(n) })), `FR02 ${n} octets`);
    await ko(poser(A, F, signal({ c: 'x'.repeat(64) })), 'FR02 texte');
    for (const f of ['1', A.uid, 'x'.repeat(41)]) await ko(poser(A, f), `FR02 identifiant ${f}`);
    await ko(poser({ uid: A.uid, verified: false }), 'FR02 e-mail non vérifié');
  });
  it('FR03 durée : expiration absente, passée, trop lointaine, non horodatée', async () => {
    await ko(poser(A, F, { c: B(64) }), 'FR03 sans expiration');
    await ko(poser(A, F, signal({ exp: T.ago(MIN) })), 'FR03 passée');
    await ko(poser(A, F, signal({ exp: T.in(12 * MIN) })), 'FR03 douze minutes');
    await ko(poser(A, F, signal({ exp: 5 })), 'FR03 nombre');
  });
  it('FR04 signal gratuit, ou une unité pour deux signaux', async () => {
    await ko(h.batch(A, [{ op: 'set', path: `frappe/${F}`, data: signal() }]), 'FR04 sans compteur');
    await ko(poser(A, F, signal(), `f:${F2}`), 'FR04 autre étiquette');
    await ko(h.batch(A, [{ op: 'set', path: `frappe/${F}`, data: signal() }, { op: 'set', path: `frappe/${F2}`, data: signal() },
      await compteur(A.uid, `f:${F}`)]), 'FR04 deux signaux');
    await ok(poser(A), 'préparation');
    await ko(h.batch(A, [{ op: 'set', path: `frappe/${F}`, data: signal() }]), 'FR04 réécriture sans compteur');
  });
  it('FR05 plafonds : 31e signal en 10 min, 151e en 24 h', async () => {
    await cap({ n: 30, dn: 30 });
    await ko(poser(A), 'FR05 31e');
    await cap({ ws: T.ago(11 * MIN), n: 1, dn: 150 });
    await ko(poser(A), 'FR05 151e');
  });
  it('FR06 compteur : remise à zéro, saut, forme, compteur d\'autrui', async () => {
    await ko(seul(A, { ws: NOW, n: -50, ds: NOW, dn: 1, m: '' }), 'FR06 création négative');
    await ko(seul(A, { ws: NOW, n: 1, ds: NOW, dn: -50, m: '' }), 'FR06 création négative (jour)');
    await ko(seul(A, { ws: T.ago(9 * MIN), n: 1, ds: NOW, dn: 1, m: '' }), 'FR06 fenêtre antidatée');
    await ko(seul(A, { ws: NOW, n: 1, ds: T.ago(23 * H), dn: 1, m: '' }), 'FR06 jour antidaté');
    await ko(seul(E, { ws: NOW, n: 1, ds: NOW, dn: 1, m: '' }, A.uid), 'FR06 créé chez autrui');
    const ws = Date.now() - MIN;
    const base = { ws: T.at(ws), n: 20, ds: T.at(ws), dn: 20, m: 'x' };
    await h.seed(`fcap/${A.uid}`, base);
    await ko(seul(A, { ...base, n: 1, dn: 21 }), 'FR06 retour en arrière');
    await ko(seul(A, { ...base, n: 21, dn: 21, z: 1 }), 'FR06 champ en trop');
    await ko(seul(A, { ...base, n: 21, dn: 21, m: 'x'.repeat(49) }), 'FR06 étiquette longue');
    await ko(seul(E, { ...base, n: 21, dn: 21 }, A.uid), 'FR06 consommer le compteur d\'autrui');
    await ko(h.get(E, `fcap/${A.uid}`), 'FR06 lire le compteur d\'autrui');
    await ko(h.batch(A, [{ op: 'delete', path: `fcap/${A.uid}` }]), 'FR06 supprimer un compteur actif');
    await cap({ ws: T.ago(25 * H), ds: T.ago(25 * H) });
    await ko(h.batch(E, [{ op: 'delete', path: `fcap/${A.uid}` }]), 'FR06 supprimer le compteur d\'autrui');
  });
  it('FR07 vider l\'étiquette ne rapporte rien : ni remise à zéro, ni signal, ni écriture répétable', async () => {
    await cap({ n: 30, dn: 30 });
    await ko(vider(A, { n: 1 }), 'FR07 compteur de 10 min baissé');
    await ko(vider(A, { dn: 1 }), 'FR07 compteur du jour baissé');
    await ko(vider(A, { ws: T.ago(20 * MIN) }), 'FR07 fenêtre vieillie');
    await ko(vider(A, { ds: T.ago(30 * H) }), 'FR07 jour vieilli');
    await ko(vider(A, { m: `f:${F}` }), 'FR07 étiquette choisie sans payer');
    await ko(vider(E, {}, A.uid), 'FR07 compteur d\'autrui');
    const c = await h.raw(`fcap/${A.uid}`);
    await ko(h.batch(A, [{ op: 'set', path: `frappe/${F}`, data: signal() },
      { op: 'set', path: `fcap/${A.uid}`, data: { ws: T.at(ms(c.ws)), n: c.n, ds: T.at(ms(c.ds)), dn: c.dn, m: '' } }]), 'FR07 signal payé par un effacement');
    await ok(vider(A), 'première fois');
    await ko(vider(A), 'FR07 deuxième fois : écriture gratuite répétable');
    await ko(poser(A), 'FR07 31e signal après effacement');
  });
});
