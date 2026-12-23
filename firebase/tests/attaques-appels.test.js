'use strict';
/*
 * Luciole — attaques contre la signalisation des APPELS (agent « appels »).
 *
 * Choix : aucune collection nouvelle. Offre, réponse et fin d'appel sont des messages scellés Signal
 * ordinaires déposés dans mail/{uid}/items (palier 16 ou 64 Kio, SDP + candidats ICE + empreinte DTLS
 * chiffrés de bout en bout). Le serveur ne peut donc pas distinguer un appel d'un message : ces tests
 * vérifient que les protections de la boîte couvrent les attaques propres aux appels.
 * Aucune règle n'a été modifiée pour les appels.
 *
 * Chaque test « APPxx » est une attaque : elle DOIT être refusée. « LAPPxx » : usage légitime.
 */
const { describe, it, before, beforeEach, after } = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('crypto');
const { creerHarnais, T, B, Bhex, MIN, H, NOW } = require('./lib/harnais');

let h;
const A = { uid: 'alice000001' }, Bo = { uid: 'bob0000001' }, E = { uid: 'eve0000001' };

const sha = (b) => Bhex(crypto.createHash('sha256').update(Buffer.from(b.u8)).digest('hex'));
const rnd = (n) => Bhex(crypto.randomBytes(n).toString('hex'));
const idAlea = () => crypto.randomBytes(16).toString('base64url');
const ms = (v) => (v && v.ms !== undefined ? v.ms : v.toMillis());
const AK = { [A.uid]: rnd(32), [Bo.uid]: rnd(32), [E.uid]: rnd(32) };

const ok = async (p, msg) => { const r = await p; assert.ok(r.ok, `${msg} — attendu AUTORISÉ, refusé : ${r.why}`); };
const ko = async (p, msg) => { const r = await p; assert.ok(!r.ok, `${msg} — attendu REFUSÉ, mais AUTORISÉ`); };

async function rateOp(uid, tag) {
  const cur = await h.raw(`rate/${uid}`);
  if (!cur) return { op: 'set', path: `rate/${uid}`, data: { ws: NOW, n: 1, ds: NOW, dn: 1, m: tag } };
  const now = Date.now();
  const w = now >= ms(cur.ws) + 10 * MIN ? { ws: NOW, n: 1 } : { ws: T.at(ms(cur.ws)), n: cur.n + 1 };
  const d = now >= ms(cur.ds) + 24 * H ? { ds: NOW, dn: 1 } : { ds: T.at(ms(cur.ds)), dn: cur.dn + 1 };
  return { op: 'set', path: `rate/${uid}`, data: Object.assign(w, d, { m: tag }) };
}
/** Signal d'appel scellé (offre SDP complète : palier 16 Kio). */
async function sonner(from, to, { mid = idAlea(), over = {}, ak = AK[to], taille = 16384 } = {}) {
  const data = Object.assign({ env: B(taille), ak, rh: sha(rnd(32)), at: NOW, exp: T.in(23.5 * H), st: 's' }, over);
  const res = await h.batch(from, [{ op: 'set', path: `mail/${to}/items/${mid}`, data }, await rateOp(from.uid, `m:${to}/${mid}`)]);
  return Object.assign(res, { mid });
}

async function monde() {
  await h.clear();
  for (const [u, name] of [[A, 'alice'], [Bo, 'bob'], [E, 'eve']]) {
    await h.seed(`users/${u.uid}`, { handle: name, age15: true, createdAt: T.ago(24 * H) });
    await h.seed(`handles/${name}`, { uid: u.uid });
    await h.seed(`mail/${u.uid}`, { akh: sha(AK[u.uid]), rv: true, rvAt: T.ago(24 * H) });
  }
}

before(async () => { h = await creerHarnais(); console.log(`# appels — moteur de règles : ${h.mode}`); });
after(async () => { await h.close(); });
beforeEach(monde);

describe('Appels — usages légitimes (doivent PASSER)', () => {
  it('LAPP01 offre scellée (16 Kio) puis réponse scellée (64 Kio) entre contacts', async () => {
    const offre = await sonner(A, Bo.uid);
    await ok(offre, 'offre');
    await ok(sonner(Bo, A.uid, { taille: 65536 }), 'réponse');
    await ok(h.list(Bo, `mail/${Bo.uid}/items`, { limit: 200 }), 'écoute de sa boîte');
    await ok(h.batch(Bo, [{ op: 'delete', path: `mail/${Bo.uid}/items/${offre.mid}` }]), 'signal effacé dès sa lecture');
  });
});

describe('Appels — attaques (doivent être REFUSÉES)', () => {
  it('APP01 inconnu qui fait sonner (pas de clé d\'accès)', async () => {
    await ko(sonner(E, Bo.uid, { ak: rnd(32) }), 'APP01 clé inventée');
    await ko(sonner(E, Bo.uid, { ak: AK[E.uid] }), 'APP01 sa propre clé');
  });
  it('APP02 contact bloqué qui rappelle avec l\'ancienne clé d\'accès', async () => {
    const ancienne = AK[Bo.uid];
    await ok(h.batch(Bo, [{ op: 'update', path: `mail/${Bo.uid}`, data: { akh: sha(rnd(32)) } }, await rateOp(Bo.uid, `a:${Bo.uid}`)]), 'blocage = rotation');
    await ko(sonner(E, Bo.uid, { ak: ancienne }), 'APP02');
  });
  it('APP03 écouter les appels d\'autrui (lister sa boîte, groupe de collections)', async () => {
    await sonner(A, Bo.uid);
    await ko(h.list(E, `mail/${Bo.uid}/items`, { limit: 10 }), 'APP03 liste');
    await ko(h.listGroup(E, 'items', { limit: 10 }), 'APP03 groupe');
  });
  it('APP04 SDP ou candidats ICE en clair (champ supplémentaire)', async () => {
    await ko(sonner(A, Bo.uid, { over: { sdp: 'v=0 a=fingerprint:sha-256 AA' } }), 'APP04 sdp');
    await ko(sonner(A, Bo.uid, { over: { ice: '192.0.2.1' } }), 'APP04 ice');
    await ko(sonner(A, Bo.uid, { over: { from: A.uid, call: true } }), 'APP04 expéditeur / type');
  });
  it('APP05 injecter un SDP dans l\'offre d\'un autre (remplacer l\'enveloppe)', async () => {
    const offre = await sonner(A, Bo.uid);
    await ko(h.batch(E, [{ op: 'update', path: `mail/${Bo.uid}/items/${offre.mid}`, data: { env: B(16384, 9) } }]), 'APP05 par un tiers');
    await ko(h.batch(A, [{ op: 'update', path: `mail/${Bo.uid}/items/${offre.mid}`, data: { env: B(16384, 9) } }]), 'APP05 par l\'appelant lui-même');
  });
  it('APP06 supprimer la fin d\'appel ou l\'offre d\'autrui (faire sonner sans fin, cacher un appel)', async () => {
    const offre = await sonner(A, Bo.uid);
    await ko(h.batch(E, [{ op: 'delete', path: `mail/${Bo.uid}/items/${offre.mid}` }]), 'APP06 tiers');
    await ko(h.batch(A, [{ op: 'delete', path: `mail/${Bo.uid}/items/${offre.mid}` }]), 'APP06 expéditeur');
  });
  it('APP07 vieille offre présentée comme récente (horodatage client)', async () => {
    await ko(sonner(A, Bo.uid, { over: { at: T.in(MIN) } }), 'APP07 futur');
    await ko(sonner(A, Bo.uid, { over: { at: T.ago(5 * MIN) } }), 'APP07 antidaté');
  });
  it('APP08 spam de sonneries : 61e signal en 10 min', async () => {
    await h.seed(`rate/${A.uid}`, { ws: T.ago(2 * MIN), n: 60, ds: T.ago(2 * MIN), dn: 60, m: '' });
    await ko(sonner(A, Bo.uid), 'APP08');
  });
  it('APP09 offre SDP hors palier (taille révélant le type de signal)', async () => {
    await ko(sonner(A, Bo.uid, { taille: 20000 }), 'APP09 20000 octets');
    await ko(sonner(A, Bo.uid, { taille: 131072 }), 'APP09 128 Kio');
  });
  it('APP10 rafale de sonneries pour une seule unité (plusieurs offres dans un lot)', async () => {
    const m1 = idAlea(), m2 = idAlea();
    const d = () => ({ env: B(16384), ak: AK[Bo.uid], rh: sha(rnd(32)), at: NOW, exp: T.in(23.5 * H), st: 's' });
    await ko(h.batch(A, [
      { op: 'set', path: `mail/${Bo.uid}/items/${m1}`, data: d() },
      { op: 'set', path: `mail/${Bo.uid}/items/${m2}`, data: d() },
      await rateOp(A.uid, `m:${Bo.uid}/${m1}`),
    ]), 'APP10');
  });
});
