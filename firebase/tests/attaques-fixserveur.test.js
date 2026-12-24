'use strict';
/*
 * Luzelle — garde-fous ajoutés par les CORRECTIONS SERVEUR de l'audit du 22/12/2026 (feat/fix-serveur).
 *   « CSxx » : attaques contre les nouvelles protections, elles DOIVENT être refusées ;
 *   les préparations (okPrep) vérifient au passage que l'usage légitime reste possible.
 * Complète tests/attaques-audit.test.js (X01-X21). Chaque protection a sa mutation (mutations.js).
 */
const { describe, it, before, beforeEach, after } = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('crypto');
const { creerHarnais, T, B, Bhex, MIN, H, NOW } = require('./lib/harnais');

let h;
const A = { uid: 'alice000001' }, Bo = { uid: 'bob0000001' }, C = { uid: 'carol00001' };
const D = { uid: 'dave000001' }, E = { uid: 'eve0000001' };
const sha = (b) => Bhex(crypto.createHash('sha256').update(Buffer.from(b.u8)).digest('hex'));
const shaTxt = (t) => Bhex(crypto.createHash('sha256').update(Buffer.from(t, 'utf8')).digest('hex'));
const lecteur = (uid, bid) => shaTxt(`${uid}/${bid}`);
const rnd = (n) => Bhex(crypto.randomBytes(n).toString('hex'));
const idAlea = () => crypto.randomBytes(16).toString('base64url');
const ms = (v) => (v && v.ms !== undefined ? v.ms : v.toMillis());
const AK = { [A.uid]: rnd(32), [Bo.uid]: rnd(32), [C.uid]: rnd(32), [D.uid]: rnd(32), [E.uid]: rnd(32) };
const vivants = () => [['at', '>', T.ago(23.75 * H)]];

const ko = async (p, msg) => { const r = await p; assert.ok(!r.ok, `FAILLE ${msg} — attendu REFUSÉ, mais AUTORISÉ`); };
const okPrep = async (p, msg) => { const r = await p; assert.ok(r.ok, `usage légitime ${msg} refusé : ${r.why}`); };

async function rateOp(uid, tag, morceaux = 0) {
  const cur = await h.raw(`rate/${uid}`);
  if (!cur) {
    const data = { ws: NOW, n: 1, ds: NOW, dn: 1, m: tag };
    if (morceaux) Object.assign(data, { cs: NOW, cn: morceaux });
    return { op: 'set', path: `rate/${uid}`, data };
  }
  const now = Date.now();
  const w = now >= ms(cur.ws) + 10 * MIN ? { ws: NOW, n: 1 } : { ws: T.at(ms(cur.ws)), n: cur.n + 1 };
  const d = now >= ms(cur.ds) + 24 * H ? { ds: NOW, dn: 1 } : { ds: T.at(ms(cur.ds)), dn: cur.dn + 1 };
  let c = {};
  if (cur.cs !== undefined) c = { cs: T.at(ms(cur.cs)), cn: cur.cn + morceaux };
  else if (morceaux) c = { cs: NOW, cn: morceaux };
  return { op: 'set', path: `rate/${uid}`, data: Object.assign(w, d, c, { m: tag }) };
}
const paquet = (o = {}) => Object.assign({ ik: B(33, 1), ikAt: T.ago(24 * H), spk: B(33, 2), spkId: 7, spkSig: B(64, 3), pq: B(1569, 4), pqId: 9, pqSig: B(64, 5), reg: 1234 }, o);
const paquetAppareil = () => ({ ik: B(33, 21), spk: B(33, 22), spkId: 70, spkSig: B(64, 23), pq: B(1569, 24), pqId: 90, pqSig: B(64, 25), reg: 4321 });

async function monde() {
  await h.clear();
  for (const [u, name] of [[A, 'alice'], [Bo, 'bob'], [C, 'carol'], [D, 'dave'], [E, 'eve']]) {
    await h.seed(`users/${u.uid}`, { handle: name, age15: true, createdAt: T.ago(24 * H) });
    await h.seed(`handles/${name}`, { uid: u.uid });
    await h.seed(`keys/${u.uid}`, paquet());
    await h.seed(`mail/${u.uid}`, { akh: sha(AK[u.uid]), rv: true, rvAt: T.ago(24 * H) });
  }
}

before(async () => { h = await creerHarnais(); console.log(`# moteur de règles : ${h.mode} (corrections serveur)`); });
after(async () => { await h.close(); });
beforeEach(monde);

// =====================================================================
describe('Corrections serveur : écritures payantes (AUD-01)', () => {
  it('CS01 compteur : l\'étiquette ne s\'efface qu\'une fois', async () => {
    await h.seed(`rate/${E.uid}`, { ws: T.ago(MIN), n: 3, ds: T.ago(H), dn: 9, m: 'm:x/y' });
    await okPrep(h.batch(E, [{ op: 'update', path: `rate/${E.uid}`, data: { m: '' } }]), 'effacement');
    await ko(h.batch(E, [{ op: 'update', path: `rate/${E.uid}`, data: { m: '' } }]), 'CS01 réécriture d\'une étiquette vide');
  });
  it('CS02 profil, pseudo, clés, boîte, paquet d\'appareil : jamais sans unité', async () => {
    await h.clear();
    await ko(h.batch(C, [
      { op: 'set', path: `users/${C.uid}`, data: { handle: 'carol', age15: true, createdAt: NOW } },
      { op: 'set', path: 'handles/carol', data: { uid: C.uid } },
    ]), 'CS02 inscription sans unité');
    await okPrep(h.batch(C, [
      { op: 'set', path: `users/${C.uid}`, data: { handle: 'carol', age15: true, createdAt: NOW } },
      { op: 'set', path: 'handles/carol', data: { uid: C.uid } }, await rateOp(C.uid, `h:${C.uid}`),
    ]), 'inscription payée');
    await ko(h.batch(C, [{ op: 'set', path: `keys/${C.uid}`, data: paquet({ ikAt: NOW }) }]), 'CS02 clés sans unité');
    await ko(h.batch(C, [{ op: 'set', path: `keys/${C.uid}`, data: paquet({ ikAt: NOW }) }, await rateOp(C.uid, `y:${E.uid}`)]), 'CS02 clés payées sous l\'étiquette d\'autrui');
    await okPrep(h.batch(C, [{ op: 'set', path: `keys/${C.uid}`, data: paquet({ ikAt: NOW }) }, await rateOp(C.uid, `y:${C.uid}`)]), 'clés payées');
    await ko(h.batch(C, [{ op: 'set', path: `mail/${C.uid}`, data: { akh: sha(AK[C.uid]), rv: true, rvAt: NOW } }]), 'CS02 boîte sans unité');
    await okPrep(h.batch(C, [{ op: 'set', path: `mail/${C.uid}`, data: { akh: sha(AK[C.uid]), rv: true, rvAt: NOW } }, await rateOp(C.uid, `a:${C.uid}`)]), 'boîte payée');
    await ko(h.batch(C, [{ op: 'set', path: `keys/${C.uid}/dev/2`, data: paquetAppareil() }]), 'CS02 paquet d\'appareil sans unité');
    await ko(h.batch(C, [{ op: 'set', path: `keys/${C.uid}/dev/2`, data: paquetAppareil() }, await rateOp(C.uid, `y:${C.uid}/3`)]), 'CS02 paquet d\'appareil payé pour un autre appareil');
    await okPrep(h.batch(C, [{ op: 'set', path: `keys/${C.uid}/dev/2`, data: paquetAppareil() }, await rateOp(C.uid, `y:${C.uid}/2`)]), 'paquet d\'appareil payé');
  });
  it('CS03 Cercle : chaque transition coûte une unité à son auteur', async () => {
    const cid = idAlea();
    await h.seed(`circles/${cid}`, { o: A.uid, m: [A.uid, Bo.uid], inv: [C.uid, D.uid], at: T.ago(H) });
    await ko(h.batch(C, [{ op: 'update', path: `circles/${cid}`, data: { m: [A.uid, Bo.uid, C.uid], inv: [D.uid] } }]), 'CS03 accepter sans unité');
    await ko(h.batch(D, [{ op: 'update', path: `circles/${cid}`, data: { inv: [C.uid] } }]), 'CS03 décliner sans unité');
    await ko(h.batch(Bo, [{ op: 'update', path: `circles/${cid}`, data: { m: [A.uid] } }]), 'CS03 partir sans unité');
    await ko(h.batch(A, [{ op: 'update', path: `circles/${cid}`, data: { m: [A.uid] } }]), 'CS03 exclure sans unité');
    await okPrep(h.batch(C, [{ op: 'update', path: `circles/${cid}`, data: { m: [A.uid, Bo.uid, C.uid], inv: [D.uid] } }, await rateOp(C.uid, `i:${cid}`)]), 'accepter (payé)');
  });
});

// =====================================================================
describe('Corrections serveur : pièces jointes à lecteurs déclarés (AUD-01 X03, AUD-15 X18)', () => {
  const entete = (o, bid, r, n = 1) => ({ o: o.uid, n, r, at: NOW, exp: T.in(23.5 * H) });
  it('CS04 en-tête : lecteurs obligatoires, bornés, sans doublon', async () => {
    const mk = async (r) => { const bid = idAlea(); return h.batch(A, [{ op: 'set', path: `blobs/${bid}`, data: entete(A, bid, r) }, await rateOp(A.uid, `b:${bid}`, 1)]); };
    const bid = idAlea();
    await ko(h.batch(A, [{ op: 'set', path: `blobs/${bid}`, data: { o: A.uid, n: 1, at: NOW, exp: T.in(23.5 * H) } }, await rateOp(A.uid, `b:${bid}`, 1)]), 'CS04 sans lecteurs');
    await ko(mk([]), 'CS04 liste de lecteurs vide');
    await ko(mk([rnd(32), rnd(32), rnd(32), rnd(32), rnd(32), rnd(32), rnd(32), rnd(32), rnd(32), rnd(32), rnd(32), rnd(32), rnd(32)]), 'CS04 13 lecteurs');
    const x = rnd(32);
    await ko(mk([x, x]), 'CS04 lecteur en double');
    await ko(mk([Bo.uid]), 'CS04 uid en clair au lieu de l\'empreinte');
    await okPrep(mk([rnd(32), rnd(32), rnd(32), rnd(32), rnd(32), rnd(32), rnd(32), rnd(32), rnd(32), rnd(32), rnd(32), rnd(32)]), '12 lecteurs (Cercle + transferts)');
  });
  it('CS05 morceaux : propriétaire et lecteurs déclarés seulement ; empreinte salée par bid', async () => {
    const bid = idAlea(), autre = idAlea();
    await h.seed(`blobs/${bid}`, { o: A.uid, n: 1, r: [lecteur(Bo.uid, bid), lecteur(C.uid, autre)], at: T.ago(MIN), exp: T.in(23 * H) });
    await h.seed(`blobs/${bid}/c/0`, { d: B(262144), at: T.ago(MIN), exp: T.in(23 * H) });
    await okPrep(h.get(Bo, `blobs/${bid}/c/0`), 'lecteur déclaré');
    await ko(h.get(E, `blobs/${bid}/c/0`), 'CS05 inconnu');
    await ko(h.get(C, `blobs/${bid}/c/0`), 'CS05 empreinte calculée pour un autre blob');
    await ko(h.get(Bo, `blobs/${bid}`), 'CS05 en-tête (o = expéditeur) lu par le destinataire');
  });
  it('CS06 ajout de lecteurs : propriétaire seul, payé, jamais de retrait', async () => {
    const bid = idAlea();
    await h.seed(`blobs/${bid}`, { o: A.uid, n: 1, r: [lecteur(Bo.uid, bid)], at: T.ago(MIN), exp: T.in(23 * H) });
    const plus = [lecteur(Bo.uid, bid), lecteur(C.uid, bid)];
    await ko(h.batch(A, [{ op: 'update', path: `blobs/${bid}`, data: { r: plus } }]), 'CS06 ajout sans unité');
    await ko(h.batch(Bo, [{ op: 'update', path: `blobs/${bid}`, data: { r: plus } }, await rateOp(Bo.uid, `R:${bid}`)]), 'CS06 ajout par un lecteur');
    await ko(h.batch(A, [{ op: 'update', path: `blobs/${bid}`, data: { r: [lecteur(C.uid, bid)] } }, await rateOp(A.uid, `R:${bid}`)]), 'CS06 remplacement (retrait de Bob)');
    await ko(h.batch(A, [{ op: 'update', path: `blobs/${bid}`, data: { r: [lecteur(C.uid, bid), lecteur(D.uid, bid)] } }, await rateOp(A.uid, `R:${bid}`)]), 'CS06 retrait de Bob déguisé en ajout');
    await ko(h.batch(A, [{ op: 'update', path: `blobs/${bid}`, data: { r: plus, n: 9 } }, await rateOp(A.uid, `R:${bid}`)]), 'CS06 n modifié');
    await ko(h.batch(A, [{ op: 'update', path: `blobs/${bid}`, data: { r: [lecteur(Bo.uid, bid)] } }, await rateOp(A.uid, `R:${bid}`)]), 'CS06 réécriture identique');
    await okPrep(h.batch(A, [{ op: 'update', path: `blobs/${bid}`, data: { r: plus } }, await rateOp(A.uid, `R:${bid}`)]), 'ajout du destinataire final');
    await h.seed(`blobs/${bid}/c/0`, { d: B(262144), at: T.ago(MIN), exp: T.in(23 * H) });
    await okPrep(h.get(C, `blobs/${bid}/c/0`), 'le destinataire final lit');
  });
  it('CS07 indice de morceau canonique (« 7 » oui, « 07 » non)', async () => {
    const bid = idAlea();
    await okPrep(h.batch(A, [{ op: 'set', path: `blobs/${bid}`, data: entete(A, bid, [lecteur(Bo.uid, bid)], 8) }, await rateOp(A.uid, `b:${bid}`, 8)]), 'en-tête de 8');
    const ent = await h.raw(`blobs/${bid}`);
    await okPrep(h.batch(A, [{ op: 'set', path: `blobs/${bid}/c/7`, data: { d: B(262144), at: NOW, exp: ent.exp } }]), 'morceau 7');
    await ko(h.batch(A, [{ op: 'set', path: `blobs/${bid}/c/07`, data: { d: B(262144), at: NOW, exp: ent.exp } }]), 'CS07 morceau « 07 »');
  });
});

// =====================================================================
describe('Corrections serveur : liste d\'appareils monotone (AUD-02)', () => {
  it('CS08 plancher devv : illisible par autrui, jamais supprimé, jamais en recul, toujours égal à la liste', async () => {
    await okPrep(h.batch(A, [
      { op: 'set', path: `devs/${A.uid}`, data: { l: B(64), sig: B(64), v: 1, at: NOW } },
      { op: 'set', path: `devv/${A.uid}`, data: { v: 1 } }, await rateOp(A.uid, `l:${A.uid}`),
    ]), 'liste v1');
    await ko(h.get(E, `devv/${A.uid}`), 'CS08 lecture par un tiers');
    await ko(h.batch(A, [{ op: 'delete', path: `devv/${A.uid}` }]), 'CS08 suppression du plancher');
    await ko(h.batch(A, [{ op: 'set', path: `devv/${A.uid}`, data: { v: 0 } }]), 'CS08 plancher qui recule');
    await ko(h.batch(A, [{ op: 'set', path: `devv/${A.uid}`, data: { v: 2 } }]), 'CS08 plancher qui avance seul');
    await ko(h.batch(A, [{ op: 'set', path: `devs/${A.uid}`, data: { l: B(64), sig: B(64), v: 2, at: NOW } }, await rateOp(A.uid, `l:${A.uid}`)]), 'CS08 liste v2 sans plancher');
    await ko(h.batch(A, [
      { op: 'set', path: `devs/${A.uid}`, data: { l: B(64), sig: B(64), v: 2, at: NOW } },
      { op: 'set', path: `devv/${A.uid}`, data: { v: 3 } }, await rateOp(A.uid, `l:${A.uid}`),
    ]), 'CS08 plancher en avance sur la liste');
    await ko(h.batch(A, [
      { op: 'set', path: `devs/${A.uid}`, data: { l: B(64), sig: B(64), v: 2, at: NOW } },
      { op: 'set', path: `devv/${A.uid}`, data: { v: 2 } },
    ]), 'CS08 liste v2 sans unité');
    await ko(h.batch(A, [{ op: 'set', path: `devv/${A.uid}`, data: { v: 2, x: 1 } }]), 'CS08 champ en trop');
    await ko(h.batch(E, [{ op: 'set', path: `devv/${E.uid}`, data: { v: 1 } }]), 'CS08 plancher sans liste');
    // Liste ancienne (sans plancher) : plancher créé seul, ou retenu à une autre valeur que la liste.
    await h.seed(`devs/${Bo.uid}`, { l: B(64), sig: B(64), v: 3, at: T.ago(H) });
    await ko(h.batch(Bo, [{ op: 'set', path: `devv/${Bo.uid}`, data: { v: 9 } }]), 'CS08 plancher créé seul à une valeur libre');
    await ko(h.batch(Bo, [{ op: 'delete', path: `devs/${Bo.uid}` }, { op: 'set', path: `devv/${Bo.uid}`, data: { v: 9 } }]), 'CS08 plancher surévalué à la suppression');
    await okPrep(h.batch(Bo, [{ op: 'delete', path: `devs/${Bo.uid}` }, { op: 'set', path: `devv/${Bo.uid}`, data: { v: 3 } }]), 'suppression, plancher = 3');
    await ko(h.batch(Bo, [{ op: 'set', path: `devs/${Bo.uid}`, data: { l: B(64), sig: B(64), v: 4, at: NOW } }, await rateOp(Bo.uid, `l:${Bo.uid}`)]), 'CS08 liste recréée sans avancer le plancher');
  });
  it('CS15 défense en profondeur : état incohérent (plancher au-dessus de la liste)', async () => {
    // État impossible à atteindre par les règles, semé pour vérifier que chaque condition tient seule.
    await h.seed(`devs/${Bo.uid}`, { l: B(64), sig: B(64), v: 2, at: T.ago(H) });
    await h.seed(`devv/${Bo.uid}`, { v: 3 });
    await ko(h.batch(E, [{ op: 'set', path: `devs/${Bo.uid}`, data: { l: B(64), sig: B(64), v: 3, at: NOW } }, await rateOp(E.uid, `l:${Bo.uid}`)]), 'CS15 tiers qui met à jour la liste');
    await ko(h.batch(Bo, [
      { op: 'set', path: `devs/${Bo.uid}`, data: { l: B(64), sig: B(64), v: 3, at: NOW } },
      { op: 'set', path: `devv/${Bo.uid}`, data: { v: 3 } }, await rateOp(Bo.uid, `l:${Bo.uid}`),
    ]), 'CS15 plancher réécrit sans avancer');
    await h.seed(`devs/${Bo.uid}`, { l: B(64), sig: B(64), v: 5, at: T.ago(H) });
    await ko(h.batch(Bo, [{ op: 'delete', path: `devs/${Bo.uid}` }]), 'CS15 suppression avec un plancher inférieur à la liste');
    // Coffre avec pierre tombale déjà posée : seul le créateur supprime.
    const vid = idAlea();
    await h.seed(`vaults/${vid}`, { o: A.uid, m: [A.uid, Bo.uid, C.uid], k: 2, env: B(4096), v: 1, at: T.ago(H) });
    await h.seed(`vtomb/${vid}`, { at: T.ago(MIN) });
    await ko(h.batch(Bo, [{ op: 'delete', path: `vaults/${vid}` }]), 'CS15 suppression du coffre par un membre');
  });
});

// =====================================================================
describe('Corrections serveur : coffres et ouvertures (AUD-06, AUD-07)', () => {
  const coffre = (o = {}) => Object.assign({ o: A.uid, m: [A.uid, Bo.uid, C.uid, D.uid, E.uid], k: 3, env: B(4096), v: 1, at: NOW }, o);
  it('CS09 création : créateur déclaré, sans doublon', async () => {
    const mk = async (o) => { const vid = idAlea(); return h.batch(A, [{ op: 'set', path: `vaults/${vid}`, data: coffre(o) }, await rateOp(A.uid, `v:${vid}`)]); };
    await ko(mk({ o: Bo.uid }), 'CS09 créateur usurpé');
    await ko(mk({ m: [A.uid, Bo.uid, Bo.uid, C.uid] }), 'CS09 doublon');
    const vid = idAlea();
    await ko(h.batch(A, [{ op: 'set', path: `vaults/${vid}`, data: { m: [A.uid, Bo.uid, C.uid], k: 2, env: B(4096), v: 1, at: NOW } }, await rateOp(A.uid, `v:${vid}`)]), 'CS09 sans créateur');
    await okPrep(mk({}), 'création');
  });
  it('CS10 pierre tombale : seulement dans le lot de suppression du créateur ; départ payé', async () => {
    const vid = idAlea();
    await h.seed(`vaults/${vid}`, coffre({ at: T.ago(H) }));
    await ko(h.batch(A, [{ op: 'set', path: `vtomb/${vid}`, data: { at: NOW } }]), 'CS10 pierre tombale sans suppression');
    await ko(h.batch(Bo, [{ op: 'delete', path: `vaults/${vid}` }, { op: 'set', path: `vtomb/${vid}`, data: { at: NOW } }]), 'CS10 suppression par un membre');
    await ko(h.batch(A, [{ op: 'delete', path: `vaults/${vid}` }, { op: 'set', path: `vtomb/${vid}`, data: { at: T.ago(H) } }]), 'CS10 pierre tombale antidatée');
    await ko(h.batch(Bo, [{ op: 'update', path: `vaults/${vid}`, data: { m: [A.uid, C.uid, D.uid, E.uid] } }]), 'CS10 départ sans unité');
    await ko(h.batch(A, [{ op: 'update', path: `vaults/${vid}`, data: { m: [Bo.uid, C.uid, D.uid, E.uid] } }, await rateOp(A.uid, `e:${vid}`)]), 'CS10 le créateur « part » (il supprime)');
    await okPrep(h.batch(Bo, [{ op: 'update', path: `vaults/${vid}`, data: { m: [A.uid, C.uid, D.uid, E.uid] } }, await rateOp(Bo.uid, `e:${vid}`)]), 'départ payé');
    await okPrep(h.batch(A, [{ op: 'delete', path: `vaults/${vid}` }, { op: 'set', path: `vtomb/${vid}`, data: { at: NOW } }]), 'suppression par le créateur');
    await ko(h.get(A, `vtomb/${vid}`), 'CS10 lecture de la pierre tombale');
    await ko(h.batch(A, [{ op: 'delete', path: `vtomb/${vid}` }]), 'CS10 suppression de la pierre tombale');
  });
  it('CS11 parts : date de purge = celle de l\'ouverture ; lecture et liste bornées à l\'ouverture courante', async () => {
    const vid = idAlea(), oid = idAlea();
    await h.seed(`vaults/${vid}`, coffre({ at: T.ago(H) }));
    await h.seed(`vaults/${vid}/opens/${oid}`, { by: A.uid, at: T.ago(MIN), exp: T.in(9 * MIN) });
    const o = await h.raw(`vaults/${vid}/opens/${oid}`);
    await ko(h.batch(Bo, [{ op: 'set', path: `vaults/${vid}/opens/${oid}/parts/${Bo.uid}`, data: { env: B(4096), at: NOW, exp: T.in(9.5 * MIN) } }]), 'CS11 date de purge différente de l\'ouverture');
    await okPrep(h.batch(Bo, [{ op: 'set', path: `vaults/${vid}/opens/${oid}/parts/${Bo.uid}`, data: { env: B(4096), at: NOW, exp: o.exp } }]), 'part de Bob');
    await h.seed(`vaults/${vid}/opens/${oid}/parts/${C.uid}`, { env: B(4096), at: T.ago(2 * MIN), exp: o.exp });
    await ko(h.get(A, `vaults/${vid}/opens/${oid}/parts/${C.uid}`), 'CS11 part antérieure à l\'ouverture');
    await okPrep(h.get(A, `vaults/${vid}/opens/${oid}/parts/${Bo.uid}`), 'part courante');
    await ko(h.list(A, `vaults/${vid}/opens/${oid}/parts`, { limit: 12 }), 'CS11 liste non bornée');
    await ko(h.list(A, `vaults/${vid}/opens/${oid}/parts`, { limit: 12, where: [['at', '>=', T.ago(5 * MIN)]] }), 'CS11 liste bornée avant l\'ouverture');
    await okPrep(h.list(A, `vaults/${vid}/opens/${oid}/parts`, { limit: 12, where: [['at', '>=', o.at]] }), 'liste bornée à l\'ouverture');
  });
});

// =====================================================================
describe('Corrections serveur : délais et types (AUD-07, AUD-18)', () => {
  it('CS12 messages de Cercle : liste sans borne de temps, ou bornée au-delà de 24 h, refusée', async () => {
    const cid = idAlea();
    await h.seed(`circles/${cid}`, { o: A.uid, m: [A.uid, Bo.uid, C.uid], inv: [], at: T.ago(H) });
    await ko(h.list(Bo, `circles/${cid}/msgs`, { limit: 200 }), 'CS12 sans borne');
    await ko(h.list(Bo, `circles/${cid}/msgs`, { limit: 200, where: [['at', '>', T.ago(25 * H)]] }), 'CS12 bornée à 25 h');
    await ko(h.list(Bo, `circles/${cid}/msgs`, { limit: 201, where: vivants() }), 'CS12 limite dépassée');
    await okPrep(h.list(Bo, `circles/${cid}/msgs`, { limit: 200, where: vivants() }), 'liste bornée');
  });
  it('CS13 retrait d\'une copie d\'appareil : contenu remplacé par une chaîne vide', async () => {
    const mid = idAlea(), r = rnd(32);
    await h.seed(`dmail/${Bo.uid}/d2/${mid}`, { env: B(1024), ak: AK[Bo.uid], rh: sha(r), at: T.ago(MIN), exp: T.in(23 * H), st: 's' });
    await ko(h.batch(A, [{ op: 'update', path: `dmail/${Bo.uid}/d2/${mid}`, data: { st: 'r', rr: r, env: '' } }]), 'CS13 env = ""');
    await okPrep(h.batch(A, [{ op: 'update', path: `dmail/${Bo.uid}/d2/${mid}`, data: { st: 'r', rr: r, env: B(0) } }]), 'retrait');
  });
  it('CS14 politiques TTL déclarées pour toutes les collections qui expirent', async () => {
    const fs = require('fs'), path = require('path');
    const idx = JSON.parse(fs.readFileSync(path.join(__dirname, '..', 'firestore.indexes.json'), 'utf8'));
    const ttl = new Map(idx.fieldOverrides.filter(f => f.ttl).map(f => [f.collectionGroup, f.fieldPath]));
    for (const g of ['items', 'blobs', 'c', 'grants', 'msgs', 'd2', 'd3', 'd4', 'd5', 'opens', 'parts', 'links']) {
      assert.equal(ttl.get(g), 'exp', `TTL manquante : groupe ${g}, champ exp`);
    }
  });
});
