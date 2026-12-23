'use strict';
/*
 * Tessera — batterie d'intégration : interactions entre fonctionnalités venues de branches
 * différentes (vidéo / volume des pièces jointes, appareils liés, signalements, Cercles, suppression
 * du compte). Un seul modèle de compteur : rate/{uid} (unités + volume cs/cn) pour tout ce qui coûte,
 * rcap/{uid} en plus pour les signalements ; les deux supprimables seulement une fois neutres.
 *   « LIxx » : usage légitime, DOIT passer.   « AIxx » : attaque, DOIT échouer.
 */
const { describe, it, before, beforeEach, after } = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('crypto');
const { creerHarnais, T, B, Bhex, MIN, H, NOW } = require('./lib/harnais');

let h;
const A = { uid: 'alice000001' }, Bo = { uid: 'bob0000001' }, C = { uid: 'carol00001' }, E = { uid: 'eve0000001' };
const sha = (b) => Bhex(crypto.createHash('sha256').update(Buffer.from(b.u8)).digest('hex'));
const rnd = (n) => Bhex(crypto.randomBytes(n).toString('hex'));
const idAlea = () => crypto.randomBytes(16).toString('base64url');
const ms = (v) => (v && v.ms !== undefined ? v.ms : v.toMillis());
const AK = { [A.uid]: rnd(32), [Bo.uid]: rnd(32), [C.uid]: rnd(32), [E.uid]: rnd(32) };

const ok = async (p, msg) => { const r = await p; assert.ok(r.ok, `${msg} — attendu AUTORISÉ, refusé : ${r.why}`); };
const ko = async (p, msg) => { const r = await p; assert.ok(!r.ok, `${msg} — attendu REFUSÉ, mais AUTORISÉ`); };

/** Compteur tel que le client unique (FirebaseTransport.withQuota) l'écrit : cs/cn TOUJOURS recopiés. */
async function rateOp(uid, tag, { perdreVolume = false } = {}) {
  const cur = await h.raw(`rate/${uid}`);
  if (!cur) return { op: 'set', path: `rate/${uid}`, data: { ws: NOW, n: 1, ds: NOW, dn: 1, m: tag } };
  const now = Date.now();
  const w = now >= ms(cur.ws) + 10 * MIN ? { ws: NOW, n: 1 } : { ws: T.at(ms(cur.ws)), n: cur.n + 1 };
  const d = now >= ms(cur.ds) + 24 * H ? { ds: NOW, dn: 1 } : { ds: T.at(ms(cur.ds)), dn: cur.dn + 1 };
  const v = (!perdreVolume && cur.cs !== undefined) ? { cs: T.at(ms(cur.cs)), cn: cur.cn } : {};
  return { op: 'set', path: `rate/${uid}`, data: Object.assign(w, d, v, { m: tag }) };
}
async function capOp(uid, tag) {
  const cur = await h.raw(`rcap/${uid}`);
  if (!cur) return { op: 'set', path: `rcap/${uid}`, data: { ds: NOW, dn: 1, m: tag } };
  const d = Date.now() >= ms(cur.ds) + 24 * H ? { ds: NOW, dn: 1 } : { ds: T.at(ms(cur.ds)), dn: cur.dn + 1 };
  return { op: 'set', path: `rcap/${uid}`, data: Object.assign(d, { m: tag }) };
}
/** Compteur « après une vidéo » : fenêtre de volume ouverte (40 morceaux réservés il y a 1 h). */
const apresVideo = (u) => h.seed(`rate/${u.uid}`, { ws: T.ago(MIN), n: 2, ds: T.ago(H), dn: 2, m: '', cs: T.ago(H), cn: 40 });

async function monde() {
  await h.clear();
  for (const [u, name] of [[A, 'alice'], [Bo, 'bob'], [C, 'carol'], [E, 'eve']]) {
    await h.seed(`users/${u.uid}`, { handle: name, age15: true, createdAt: T.ago(24 * H) });
    await h.seed(`handles/${name}`, { uid: u.uid });
    await h.seed(`keys/${u.uid}`, { ik: B(33, 1), ikAt: T.ago(24 * H), spk: B(33, 2), spkId: 7, spkSig: B(64, 3), pq: B(1569, 4), pqId: 9, pqSig: B(64, 5), reg: 1234 });
    await h.seed(`mail/${u.uid}`, { akh: sha(AK[u.uid]), rv: true, rvAt: T.ago(24 * H) });
  }
}

before(async () => { h = await creerHarnais(); console.log(`# moteur de règles : ${h.mode} (intégration)`); });
after(async () => { await h.close(); });
beforeEach(monde);

const cercleOps = async (user, cid, opts) => [
  { op: 'set', path: `circles/${cid}`, data: { o: user.uid, m: [user.uid], inv: [Bo.uid, C.uid], at: NOW } },
  await rateOp(user.uid, `o:${cid}`, opts),
];
const copieOps = async (from, to, box, mid, opts) => {
  const r = rnd(32);
  return [
    { op: 'set', path: `dmail/${to}/${box}/${mid}`, data: { env: B(1024), ak: AK[to], rh: sha(r), at: NOW, exp: T.in(23.5 * H), st: 's' } },
    await rateOp(from.uid, `d:${to}/${box}/${mid}`, opts),
  ];
};

describe('Intégration : usages légitimes (doivent PASSER)', () => {
  it('LI01 Cercle créé après l\'envoi d\'une vidéo (volume recopié)', async () => {
    await apresVideo(A);
    await ok(h.batch(A, await cercleOps(A, idAlea())), 'création de Cercle');
  });
  it('LI02 message de Cercle après une vidéo', async () => {
    await apresVideo(A);
    const cid = idAlea(), mid = idAlea();
    await h.seed(`circles/${cid}`, { o: A.uid, m: [A.uid, Bo.uid, C.uid], inv: [], at: T.ago(H) });
    await ok(h.batch(A, [
      { op: 'set', path: `circles/${cid}/msgs/${mid}`, data: { env: B(3 * 1024), r: [A.uid, Bo.uid, C.uid], s: 1024, at: NOW, exp: T.in(23.5 * H) } },
      await rateOp(A.uid, `z:${cid}/${mid}`),
    ]), 'message de Cercle');
  });
  it('LI03 copie pour un appareil lié après une vidéo', async () => {
    await apresVideo(A);
    await ok(h.batch(A, await copieOps(A, Bo.uid, 'd2', idAlea())), 'copie d2');
  });
  it('LI04 signalement après une vidéo : unité + plafond rcap dans le même lot', async () => {
    await apresVideo(Bo);
    const rid = idAlea();
    await ok(h.batch(Bo, [
      { op: 'set', path: `reports/${rid}`, data: { by: Bo.uid, t: E.uid, r: 'spam', at: NOW } },
      await rateOp(Bo.uid, `r:${rid}`), await capOp(Bo.uid, `r:${rid}`),
    ]), 'signalement');
  });
  it('LI05 suppression du compte avec appareils liés : boîtes d2-d5, paquets, liste, liaison, compteurs neutres', async () => {
    const mid = idAlea();
    await h.seed(`dmail/${A.uid}/d2/${mid}`, { env: B(1024), ak: AK[A.uid], rh: B(32, 1), at: T.ago(MIN), exp: T.in(23 * H), st: 's' });
    await h.seed(`keys/${A.uid}/dev/2`, { ik: B(33, 21), spk: B(33, 22), spkId: 70, spkSig: B(64, 23), pq: B(1569, 24), pqId: 90, pqSig: B(64, 25), reg: 4321 });
    await h.seed(`devs/${A.uid}`, { l: B(200, 3), sig: B(64, 4), v: 2, at: T.ago(H) });
    await h.seed(`links/${A.uid}`, { e: B(33, 5), at: T.ago(MIN) });
    await h.seed(`rate/${A.uid}`, { ws: T.ago(25 * H), n: 3, ds: T.ago(25 * H), dn: 3, m: '', cs: T.ago(25 * H), cn: 10 });
    await h.seed(`rcap/${A.uid}`, { ds: T.ago(25 * H), dn: 2, m: '' });
    await ok(h.list(A, `dmail/${A.uid}/d2`, { limit: 200 }), 'liste de la boîte d2');
    await ok(h.batch(A, [{ op: 'delete', path: `dmail/${A.uid}/d2/${mid}` }]), 'boîte d2');
    await ok(h.batch(A, [{ op: 'delete', path: `keys/${A.uid}/dev/2` }]), 'paquet d\'appareil');
    await ko(h.batch(A, [{ op: 'delete', path: `devs/${A.uid}` }]), 'liste supprimée sans retenir sa version (audit X13)');
    // Le plancher devv/{uid} retient la version : la liste ne pourra pas renaître en v1 (audit X13).
    await ok(h.batch(A, [{ op: 'delete', path: `devs/${A.uid}` }, { op: 'set', path: `devv/${A.uid}`, data: { v: 2 } }, { op: 'delete', path: `links/${A.uid}` }]), 'liste et liaison');
    await ok(h.batch(A, [{ op: 'delete', path: `rate/${A.uid}` }]), 'compteur neutre');
    await ok(h.batch(A, [{ op: 'delete', path: `rcap/${A.uid}` }]), 'plafond neutre');
  });
});

describe('Intégration : attaques (doivent ÉCHOUER)', () => {
  it('AI01 remettre le volume à zéro en passant par une autre fonctionnalité (Cercle, copie, signalement)', async () => {
    await apresVideo(A);
    await ko(h.batch(A, await cercleOps(A, idAlea(), { perdreVolume: true })), 'AI01 Cercle sans cs/cn');
    await ko(h.batch(A, await copieOps(A, Bo.uid, 'd2', idAlea(), { perdreVolume: true })), 'AI01 copie sans cs/cn');
    const rid = idAlea();
    await ko(h.batch(A, [
      { op: 'set', path: `reports/${rid}`, data: { by: A.uid, t: E.uid, r: 'spam', at: NOW } },
      await rateOp(A.uid, `r:${rid}`, { perdreVolume: true }), await capOp(A.uid, `r:${rid}`),
    ]), 'AI01 signalement sans cs/cn');
  });
  it('AI02 deux objets de fonctionnalités différentes pour une seule unité', async () => {
    const cid = idAlea(), mid = idAlea();
    const ops = await cercleOps(A, cid);
    const r = rnd(32);
    ops.unshift({ op: 'set', path: `dmail/${Bo.uid}/d2/${mid}`, data: { env: B(1024), ak: AK[Bo.uid], rh: sha(r), at: NOW, exp: T.in(23.5 * H), st: 's' } });
    await ko(h.batch(A, ops), 'AI02 Cercle + copie d\'appareil');
  });
  it('AI03 suppression du compte qui remet à zéro un plafond de signalements encore actif', async () => {
    await h.seed(`rate/${A.uid}`, { ws: T.ago(25 * H), n: 3, ds: T.ago(25 * H), dn: 3, m: '' });
    await h.seed(`rcap/${A.uid}`, { ds: T.ago(2 * H), dn: 10, m: '' });
    await ko(h.batch(A, [{ op: 'delete', path: `rate/${A.uid}` }, { op: 'delete', path: `rcap/${A.uid}` }]), 'AI03 rcap actif dans le lot de suppression');
    await ok(h.batch(A, [{ op: 'delete', path: `rate/${A.uid}` }]), 'le compteur neutre seul reste supprimable');
  });
  it('AI04 supprimer les appareils ou la boîte d\'appareil d\'autrui sous couvert de suppression de compte', async () => {
    const mid = idAlea();
    await h.seed(`dmail/${Bo.uid}/d2/${mid}`, { env: B(1024), ak: AK[Bo.uid], rh: B(32, 1), at: T.ago(MIN), exp: T.in(23 * H), st: 's' });
    await h.seed(`devs/${Bo.uid}`, { l: B(200, 3), sig: B(64, 4), v: 2, at: T.ago(H) });
    await ko(h.batch(A, [{ op: 'delete', path: `dmail/${Bo.uid}/d2/${mid}` }]), 'AI04 boîte d\'appareil d\'autrui');
    await ko(h.batch(A, [{ op: 'delete', path: `devs/${Bo.uid}` }]), 'AI04 liste d\'autrui');
  });
});
