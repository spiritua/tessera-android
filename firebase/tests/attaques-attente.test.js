'use strict';
/*
 * Luzelle — mise en service d'un compte (AccountSetup.finish), lot par lot, EXACTEMENT comme
 * FirebaseTransport les envoie (bogue « attente infinie » du 23/12/2026) :
 *   1. claimHandle      : rate (h:uid) + users/{uid} + handles/{pseudo}
 *   2. publishKeys      : rate (y:uid) + keys/{uid}
 *   3. publishOneTimeKeys : lot de suppressions des mêmes identifiants, puis lot de 200 créations
 *                         (100 otpk + 100 otpq)
 *   4. configureMailbox : rate (a:uid) + mail/{uid}
 * puis les reprises (nouvelle tentative après une interruption) et les jetons (Google, e-mail non vérifié).
 *   « LFxx » : usage légitime, DOIT passer.   « AFxx » : attaque ou lot fautif, DOIT échouer.
 */
const { describe, it, before, beforeEach, after } = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('crypto');
const { creerHarnais, T, B, Bhex, MIN, H, NOW } = require('./lib/harnais');

let h;
const A = { uid: 'G5jPhzxMRSWNpihwY1B3' };                 // forme d'un uid Firebase réel (20+ car.)
const AG = { uid: A.uid, provider: 'google.com' };         // même compte, connecté par Google
const ANV = { uid: A.uid, verified: false };               // jeton émis AVANT le clic du lien
const E = { uid: 'eve0000001' };
const PSEUDO = 'elyzion';
const sha = (b) => Bhex(crypto.createHash('sha256').update(Buffer.from(b.u8)).digest('hex'));
const AK = Bhex(crypto.randomBytes(32).toString('hex'));
const ms = (v) => (v && v.ms !== undefined ? v.ms : v.toMillis());

const ok = async (p, msg) => { const r = await p; assert.ok(r.ok, `${msg} — attendu AUTORISÉ, refusé : ${r.why}`); };
const ko = async (p, msg) => { const r = await p; assert.ok(!r.ok, `${msg} — attendu REFUSÉ, mais AUTORISÉ`); };

/** Compteur réécrit en entier, comme FirebaseTransport.commitWithQuota. */
async function rateOp(uid, tag) {
  const cur = await h.raw(`rate/${uid}`);
  if (!cur) return { op: 'set', path: `rate/${uid}`, data: { ws: NOW, n: 1, ds: NOW, dn: 1, m: tag } };
  const now = Date.now();
  const w = now >= ms(cur.ws) + 10 * MIN ? { ws: NOW, n: 1 } : { ws: T.at(ms(cur.ws)), n: cur.n + 1 };
  const d = now >= ms(cur.ds) + 24 * H ? { ds: NOW, dn: 1 } : { ds: T.at(ms(cur.ds)), dn: cur.dn + 1 };
  return { op: 'set', path: `rate/${uid}`, data: Object.assign(w, d, { m: tag }) };
}

const paquet = (ikFill = 1, ikAt = NOW) => ({
  ik: B(33, ikFill), ikAt, spk: B(33, 2), spkId: 7, spkSig: B(64, 3), pq: B(1569, 4), pqId: 1000, pqSig: B(64, 5), reg: 1234,
});

const claimOps = async (u = A) => [
  await rateOp(u.uid, `h:${u.uid}`),
  { op: 'set', path: `users/${u.uid}`, data: { handle: PSEUDO, age15: true, createdAt: NOW } },
  { op: 'set', path: `handles/${PSEUDO}`, data: { uid: u.uid } },
];
const keysOps = async (u = A, p = paquet()) => [await rateOp(u.uid, `y:${u.uid}`), { op: 'set', path: `keys/${u.uid}`, data: p }];
const ids = (from, n) => Array.from({ length: n }, (_, i) => from + i);
const clearOps = (uid, list) => list.flatMap(id => [
  { op: 'delete', path: `keys/${uid}/otpk/${id}` },
  { op: 'delete', path: `keys/${uid}/otpq/${id}` },
]);
const otkOps = (uid, list) => [
  ...list.map(id => ({ op: 'set', path: `keys/${uid}/otpk/${id}`, data: { pk: B(33, 6) } })),
  ...list.map(id => ({ op: 'set', path: `keys/${uid}/otpq/${id}`, data: { pk: B(1569, 8), sig: B(64, 9) } })),
];
const mailOps = async (u = A, rvAt = NOW, rv = true) => [
  await rateOp(u.uid, `a:${u.uid}`),
  { op: 'set', path: `mail/${u.uid}`, data: { akh: sha(AK), rv, rvAt } },
];

/** Séquence complète de finish (inscription), avec les lots réels. */
async function finishComplet(u = A) {
  await ok(h.batch(u, await claimOps(u)), 'lot 1 : pseudo + profil + unité');
  await ok(h.batch(u, await keysOps(u)), 'lot 2 : paquet de clés + unité');
  await ok(h.batch(u, clearOps(u.uid, ids(0, 100))), 'lot 3a : suppression préalable des prékeys de mêmes identifiants');
  await ok(h.batch(u, otkOps(u.uid, ids(0, 100))), 'lot 3b : 200 prékeys à usage unique');
  await ok(h.batch(u, await mailOps(u)), 'lot 4 : boîte aux lettres + unité');
}

before(async () => { h = await creerHarnais(); console.log(`# moteur de règles : ${h.mode} (attente infinie)`); });
after(async () => { await h.close(); });
beforeEach(async () => {
  await h.clear();
  await h.seed('users/eve0000001', { handle: 'eve', age15: true, createdAt: T.ago(24 * H) });
  await h.seed('handles/eve', { uid: E.uid });
});

describe('Mise en service : lots du client contre les règles', () => {
  it('LF01 inscription complète (pseudo, clés, 200 prékeys, boîte) : chaque lot passe', async () => {
    await finishComplet();
    assert.equal((await h.raw(`rate/${A.uid}`)).n, 3, 'trois unités payées (h, y, a)');
  });

  it('LF02 connexion Google sur le même compte (fournisseur google.com) : mêmes lots acceptés', async () => {
    await finishComplet(AG);
  });

  it('AF01 jeton non rafraîchi après le clic du lien (email_verified encore faux) : tout est refusé', async () => {
    await ko(h.batch(ANV, await claimOps(ANV)), 'pseudo avec un jeton périmé');
    await ok(h.batch(A, await claimOps(A)), 'le même lot passe avec un jeton renouvelé (getIdToken(true))');
    await ko(h.batch(ANV, await keysOps(ANV)), 'clés avec un jeton périmé');
  });
});

describe('Mise en service : reprise après une interruption (idempotence)', () => {
  beforeEach(async () => {
    // État de production relevé le 23/12 : pseudo, profil, clés et compteur écrits ; ni prékeys ni boîte.
    await ok(h.batch(A, await claimOps()), 'pseudo');
    await ok(h.batch(A, await keysOps()), 'clés');
  });

  it('AF02 rejouer la réservation du pseudo (ancien client) est refusé : le client doit la sauter', async () => {
    await ko(h.batch(A, await claimOps()), 'second lot de réservation (createdAt changé, handles réécrit)');
  });

  it('LF03 republier le même paquet (ikAt conservé) passe ; ikAt changé sans changer ik est refusé', async () => {
    await h.seed(`keys/${A.uid}`, paquet(1, T.ago(MIN))); // publié il y a une minute (évite la même milliseconde)
    const ikAt = T.at(ms((await h.raw(`keys/${A.uid}`)).ikAt));
    await ok(h.batch(A, await keysOps(A, paquet(1, ikAt))), 'même identité, ikAt conservé');
    await ko(h.batch(A, await keysOps(A, paquet(1, NOW))), 'même identité, ikAt remis à maintenant');
  });

  it('LF04 nouvelle identité (téléphone effacé) : ikAt = maintenant, puis purge des anciennes prékeys', async () => {
    await ok(h.batch(A, otkOps(A.uid, ids(0, 3))), 'anciennes prékeys');
    await ok(h.batch(A, await keysOps(A, paquet(11, NOW))), 'paquet d\'une nouvelle identité');
    for (const id of ids(0, 3)) {
      await ok(h.batch(A, [{ op: 'delete', path: `keys/${A.uid}/otpk/${id}` }]), `purge otpk ${id}`);
      await ok(h.batch(A, [{ op: 'delete', path: `keys/${A.uid}/otpq/${id}` }]), `purge otpq ${id}`);
    }
  });

  it('AF03 prékeys déjà en ligne sous les mêmes identifiants : le lot de création seul est refusé', async () => {
    await ok(h.batch(A, otkOps(A.uid, ids(0, 100))), 'première publication');
    await ko(h.batch(A, otkOps(A.uid, ids(0, 100))), 'seconde publication sans suppression préalable');
  });

  it('LF05 reprise des prékeys : suppression préalable (documents présents ou absents) puis création', async () => {
    await ok(h.batch(A, otkOps(A.uid, ids(0, 40))), 'publication partielle d\'une tentative précédente');
    await ok(h.batch(A, clearOps(A.uid, ids(0, 100))), 'suppression des 200 identifiants (60 absents)');
    await ok(h.batch(A, otkOps(A.uid, ids(0, 100))), 'création des 200 prékeys');
  });

  it('LF06 boîte : création, puis réécriture identique (rvAt conservé) ; rvAt changé seul refusé', async () => {
    await ok(h.batch(A, await mailOps()), 'création de la boîte');
    await h.seed(`mail/${A.uid}`, { akh: sha(AK), rv: true, rvAt: T.ago(MIN) }); // créée il y a une minute
    const rvAt = T.at(ms((await h.raw(`mail/${A.uid}`)).rvAt));
    await ok(h.batch(A, await mailOps(A, rvAt)), 'réécriture identique');
    await ko(h.batch(A, await mailOps(A, NOW)), 'rvAt remis à maintenant sans changer rv');
  });

  it('LF07 reprise complète après interruption (connexion : sans pseudo) : clés, prékeys, boîte passent', async () => {
    const ikAt = T.at(ms((await h.raw(`keys/${A.uid}`)).ikAt));
    await ok(h.batch(A, await keysOps(A, paquet(1, ikAt))), 'clés (republication identique)');
    await ok(h.batch(A, clearOps(A.uid, ids(0, 100))), 'suppression préalable');
    await ok(h.batch(A, otkOps(A.uid, ids(0, 100))), 'prékeys');
    await ok(h.batch(A, await mailOps()), 'boîte');
  });
});

describe('Mise en service : attaques sur les nouveaux lots', () => {
  beforeEach(async () => {
    await finishComplet();
  });

  it('AF04 un tiers ne vide pas les prékeys d\'autrui par lot de suppressions sans unité', async () => {
    await ko(h.batch(E, clearOps(A.uid, ids(0, 2))), 'suppression en lot sans quota');
    await ko(h.batch(E, [{ op: 'delete', path: `keys/${A.uid}/otpk/5` }]), 'suppression unitaire sans quota');
  });

  it('AF05 un tiers ne publie pas de prékeys chez autrui', async () => {
    await h.seed(`keys/${E.uid}`, paquet(3, T.ago(H)));
    await ko(h.batch(E, otkOps(A.uid, ids(500, 1))), 'prékey créée chez autrui');
  });

  it('AF06 un profil sans réservation de pseudo dans le même lot est refusé', async () => {
    await ko(h.batch(E, [await rateOp(E.uid, `h:${E.uid}`), { op: 'set', path: `users/${E.uid}`, data: { handle: 'autre', age15: true, createdAt: NOW } }]), 'profil seul');
  });
});
