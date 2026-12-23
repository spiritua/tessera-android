'use strict';
/*
 * Luciole — batterie de l'agent « appareils et modération » (section « ===== appareils ===== »
 * de firestore.rules) : appareils liés (devs, keys/{uid}/dev, dmail, links) et signalements
 * avec preuves (reports, rcap).
 *   Lxx-D… : usages légitimes, DOIVENT passer.   AD… : attaques, DOIVENT être refusées.
 * Rappel : les règles ne savent pas vérifier une signature. La validité cryptographique de la
 * liste d'appareils (signature de l'appareil principal, version) est vérifiée par les clients
 * (app/…/devices/DeviceList.kt, tests JVM DeviceListTest) ; ici on teste ce que le serveur impose.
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

function paquet(over = {}) {
  return Object.assign({ ik: B(33, 1), ikAt: NOW, spk: B(33, 2), spkId: 7, spkSig: B(64, 3), pq: B(1569, 4), pqId: 9, pqSig: B(64, 5), reg: 1234 }, over);
}
function paquetAppareil(over = {}) {
  return Object.assign({ ik: B(33, 21), spk: B(33, 22), spkId: 70, spkSig: B(64, 23), pq: B(1569, 24), pqId: 90, pqSig: B(64, 25), reg: 4321 }, over);
}
async function rateOp(uid, tag) {
  const cur = await h.raw(`rate/${uid}`);
  if (!cur) return { op: 'set', path: `rate/${uid}`, data: { ws: NOW, n: 1, ds: NOW, dn: 1, m: tag } };
  const now = Date.now();
  const w = now >= ms(cur.ws) + 10 * MIN ? { ws: NOW, n: 1 } : { ws: T.at(ms(cur.ws)), n: cur.n + 1 };
  const d = now >= ms(cur.ds) + 24 * H ? { ds: NOW, dn: 1 } : { ds: T.at(ms(cur.ds)), dn: cur.dn + 1 };
  return { op: 'set', path: `rate/${uid}`, data: Object.assign(w, d, { m: tag }) };
}
/** Opération « plafond de signalements » (rcap/{uid}) avec l'étiquette `tag`. */
async function capOp(uid, tag) {
  const cur = await h.raw(`rcap/${uid}`);
  if (!cur) return { op: 'set', path: `rcap/${uid}`, data: { ds: NOW, dn: 1, m: tag } };
  const d = Date.now() >= ms(cur.ds) + 24 * H ? { ds: NOW, dn: 1 } : { ds: T.at(ms(cur.ds)), dn: cur.dn + 1 };
  return { op: 'set', path: `rcap/${uid}`, data: Object.assign(d, { m: tag }) };
}

// ---------- Appareils ----------
const liste = (v, over = {}) => Object.assign({ l: B(200, 3), sig: B(64, 4), v, at: NOW }, over);
/** Publication de la liste de `cible` par `payeur` : liste + plancher devv/{cible} (même v) + unité. */
async function listeOps(cible, payeur, v, over = {}) {
  return [
    { op: 'set', path: `devs/${cible}`, data: liste(v, over) },
    { op: 'set', path: `devv/${cible}`, data: { v: over.v !== undefined ? over.v : v } },
    await rateOp(payeur, `l:${cible}`),
  ];
}
const lien = (over = {}) => Object.assign({ e: B(33, 5), at: NOW, exp: T.in(9.5 * MIN) }, over);

function copie(to, over = {}) {
  const r = rnd(32);
  return { r, data: Object.assign({ env: B(1024), ak: AK[to], rh: sha(r), at: NOW, exp: T.in(23.5 * H), st: 's' }, over) };
}
async function envoyerCopie(from, to, box = 'd2', { mid = idAlea(), over = {}, sansUnite = false } = {}) {
  const c = copie(to, over);
  const ops = [{ op: 'set', path: `dmail/${to}/${box}/${mid}`, data: c.data }];
  if (!sansUnite) ops.push(await rateOp(from.uid, `d:${to}/${box}/${mid}`));
  const res = await h.batch(from, ops);
  return Object.assign(res, { mid, r: c.r });
}
async function semerCopie(to, box = 'd2', { age = MIN, st = 's', mid = idAlea() } = {}) {
  const r = rnd(32);
  await h.seed(`dmail/${to}/${box}/${mid}`, { env: B(1024), ak: AK[to], rh: sha(r), at: T.ago(age), exp: T.in(23 * H - age), st });
  return { mid, r };
}

// ---------- Signalements ----------
async function signaler(user, { by = user.uid, t = E.uid, r = 'harcelement', extra = {}, sansCap = false, rid = idAlea() } = {}) {
  const ops = [{ op: 'set', path: `reports/${rid}`, data: Object.assign({ by, t, r, at: NOW }, extra) }, await rateOp(user.uid, `r:${rid}`)];
  if (!sansCap) ops.push(await capOp(user.uid, `r:${rid}`));
  return h.batch(user, ops);
}
const preuve = (n = 65536) => ({ ev: B(n, 5), k: B(8, 6) });

async function monde() {
  await h.clear();
  for (const [u, name] of [[A, 'alice'], [Bo, 'bob'], [E, 'eve']]) {
    await h.seed(`users/${u.uid}`, { handle: name, age15: true, createdAt: T.ago(24 * H) });
    await h.seed(`handles/${name}`, { uid: u.uid });
    await h.seed(`keys/${u.uid}`, Object.assign(paquet(), { ikAt: T.ago(24 * H) }));
    await h.seed(`mail/${u.uid}`, { akh: sha(AK[u.uid]), rv: true, rvAt: T.ago(24 * H) });
  }
  await h.seed(`devs/${Bo.uid}`, { l: B(200, 3), sig: B(64, 4), v: 3, at: T.ago(H) });
  await h.seed(`keys/${Bo.uid}/dev/2`, paquetAppareil());
}

before(async () => { h = await creerHarnais(); console.log(`# moteur de règles : ${h.mode} (appareils et modération)`); });
after(async () => { await h.close(); });
beforeEach(monde);

// =====================================================================
describe('Appareils et modération : usages légitimes (doivent PASSER)', () => {
  it('L-D01 liste d\'appareils : création v1, mise à jour v+1, lecture par un contact', async () => {
    await ok(h.batch(A, await listeOps(A.uid, A.uid, 1)), 'création v1');
    await ok(h.batch(A, await listeOps(A.uid, A.uid, 2, { l: B(300, 8) })), 'v2 (ajout d\'un appareil)');
    await ok(h.batch(Bo, await listeOps(Bo.uid, Bo.uid, 4)), 'v4 d\'une liste ancienne (sans plancher) : le plancher est créé');
    await ok(h.get(Bo, `devs/${A.uid}`), 'lecture par un contact');
  });
  it('L-D02 paquet de clés d\'un appareil lié : publication par le titulaire, lecture par un contact', async () => {
    await ok(h.batch(A, [{ op: 'set', path: `keys/${A.uid}/dev/2`, data: paquetAppareil() }, await rateOp(A.uid, `y:${A.uid}/2`)]), 'publication');
    await ok(h.batch(A, [{ op: 'set', path: `keys/${A.uid}/dev/5`, data: paquetAppareil({ pq: B(1568, 1) }) }, await rateOp(A.uid, `y:${A.uid}/5`)]), 'appareil 5, Kyber 1568');
    await ok(h.get(Bo, `keys/${A.uid}/dev/2`), 'lecture');
    await ok(h.batch(A, [{ op: 'delete', path: `keys/${A.uid}/dev/2` }]), 'révocation');
  });
  it('L-D03 copie d\'un message pour l\'appareil 2 : dépôt, liste, lecture, ouverture, suppression', async () => {
    const m = await envoyerCopie(A, Bo.uid, 'd2');
    assert.ok(m.ok, `dépôt — refusé : ${m.why}`);
    await ok(h.list(Bo, `dmail/${Bo.uid}/d2`, { limit: 200 }), 'liste');
    await ok(h.get(Bo, `dmail/${Bo.uid}/d2/${m.mid}`), 'lecture');
    await ok(h.get(A, `dmail/${Bo.uid}/d2/${m.mid}`), 'suivi par capacité');
    await ok(h.batch(Bo, [{ op: 'update', path: `dmail/${Bo.uid}/d2/${m.mid}`, data: { st: 'o' } }]), 'ouverture');
    await ok(h.batch(Bo, [{ op: 'delete', path: `dmail/${Bo.uid}/d2/${m.mid}` }]), 'suppression');
  });
  it('L-D04 copie vers ses propres appareils (synchronisation des messages envoyés)', async () => {
    await ok(envoyerCopie(Bo, Bo.uid, 'd3'), 'copie pour soi');
  });
  it('L-D05 retrait d\'une copie dans les 5 min puis décision signée', async () => {
    const m = await semerCopie(Bo.uid, 'd2', { age: 2 * MIN });
    await ok(h.batch(A, [{ op: 'update', path: `dmail/${Bo.uid}/d2/${m.mid}`, data: { st: 'r', rr: m.r, env: B(0) } }]), 'retrait');
    await ok(h.batch(Bo, [{ op: 'update', path: `dmail/${Bo.uid}/d2/${m.mid}`, data: { st: 'x', ack: B(64) } }]), 'accusé');
  });
  it('L-D06 liaison par QR : clé éphémère, réponse unique, réponse principale unique, suppression', async () => {
    await ok(h.batch(A, [{ op: 'set', path: `links/${A.uid}`, data: lien() }, await rateOp(A.uid, `L:${A.uid}`)]), 'QR affiché');
    await ok(h.get(A, `links/${A.uid}`), 'lecture (nouvel appareil, même compte)');
    await ok(h.batch(A, [{ op: 'update', path: `links/${A.uid}`, data: { r: B(400, 6) } }]), 'réponse du nouvel appareil');
    await ok(h.batch(A, [{ op: 'update', path: `links/${A.uid}`, data: { a: B(20000, 7) } }]), 'réponse de l\'appareil principal');
    await ok(h.batch(A, [{ op: 'delete', path: `links/${A.uid}` }]), 'nettoyage');
  });
  it('L-D07 signalement avec preuves rescellées (16 Kio à 768 Kio) et sans preuve', async () => {
    for (const n of [16384, 65536, 262144, 786432]) await ok(signaler(Bo, { extra: preuve(n) }), `preuves ${n}`);
    await ok(signaler(Bo, { r: 'spam' }), 'sans preuve');
  });
  it('L-D08 plafond : 10 signalements par 24 h, puis nouvelle fenêtre', async () => {
    for (let i = 0; i < 10; i++) await ok(signaler(A, { r: 'spam' }), `signalement ${i + 1}`);
    await h.seed(`rcap/${A.uid}`, { ds: T.ago(25 * H), dn: 10, m: '' });
    await h.seed(`rate/${A.uid}`, { ws: T.ago(11 * MIN), n: 1, ds: T.ago(H), dn: 20, m: '' });
    await ok(signaler(A, { r: 'spam' }), 'nouvelle fenêtre de 24 h');
  });
  it('L-D09 suppression du compte : plafond de signalements neutre (fenêtre échue) supprimable', async () => {
    await h.seed(`rcap/${A.uid}`, { ds: T.ago(25 * H), dn: 4, m: '' });
    await ok(h.batch(A, [{ op: 'delete', path: `rcap/${A.uid}` }]), 'plafond neutre');
  });
});

// =====================================================================
describe('Attaques : appareils liés (doivent ÉCHOUER)', () => {
  it('AD01 appareil fantôme : écrire, écraser ou supprimer la liste d\'appareils d\'autrui', async () => {
    await ko(h.batch(E, await listeOps(A.uid, E.uid, 1)), 'AD01 création chez autrui');
    await ko(h.batch(E, await listeOps(Bo.uid, E.uid, 4)), 'AD01 mise à jour chez autrui');
    await ko(h.batch(E, [{ op: 'delete', path: `devs/${Bo.uid}` }, { op: 'set', path: `devv/${Bo.uid}`, data: { v: 3 } }]), 'AD01 suppression chez autrui');
  });
  it('AD02 liste : saut de version, retour arrière, rejeu, horodatage client, champs en trop, tailles', async () => {
    await ko(h.batch(Bo, await listeOps(Bo.uid, Bo.uid, 10)), 'AD02 saut de version');
    await ko(h.batch(Bo, await listeOps(Bo.uid, Bo.uid, 2)), 'AD02 retour arrière');
    await ko(h.batch(Bo, await listeOps(Bo.uid, Bo.uid, 3)), 'AD02 même version (rejeu)');
    await ko(h.batch(Bo, await listeOps(Bo.uid, Bo.uid, 4, { at: T.ago(H) })), 'AD02 horodatage client');
    await ko(h.batch(Bo, await listeOps(Bo.uid, Bo.uid, 4, { nom: 'Tablette' })), 'AD02 champ en clair');
    await ko(h.batch(Bo, await listeOps(Bo.uid, Bo.uid, 4, { sig: B(63) })), 'AD02 signature tronquée');
    await ko(h.batch(Bo, await listeOps(Bo.uid, Bo.uid, 4, { l: B(5000) })), 'AD02 liste géante');
    await ko(h.batch(Bo, await listeOps(Bo.uid, Bo.uid, 4, { l: 'texte' })), 'AD02 liste en texte');
    await ko(h.batch(A, await listeOps(A.uid, A.uid, 7)), 'AD02 création à une version arbitraire');
    await ko(h.batch(Bo, await listeOps(Bo.uid, Bo.uid, 4, { v: '4' })), 'AD02 version texte');
  });
  it('AD03 paquet d\'appareil chez autrui, identifiant hors 2..5, champs en trop, tailles', async () => {
    await ko(h.batch(E, [{ op: 'set', path: `keys/${A.uid}/dev/2`, data: paquetAppareil() }, await rateOp(E.uid, `y:${A.uid}/2`)]), 'AD03 chez autrui');
    await ko(h.batch(E, [{ op: 'set', path: `keys/${Bo.uid}/dev/2`, data: paquetAppareil({ ik: B(33, 99) }) }, await rateOp(E.uid, `y:${A.uid}/2`)]), 'AD03 remplacement chez autrui');
    await ko(h.batch(E, [{ op: 'delete', path: `keys/${Bo.uid}/dev/2` }]), 'AD03 révocation par un tiers');
    for (const d of ['1', '6', '0', 'x', '22']) {
      await ko(h.batch(A, [{ op: 'set', path: `keys/${A.uid}/dev/${d}`, data: paquetAppareil() }, await rateOp(A.uid, `y:${A.uid}/${d}`)]), `AD03 appareil ${d}`);
    }
    await ko(h.batch(A, [{ op: 'set', path: `keys/${A.uid}/dev/2`, data: paquetAppareil({ ikAt: NOW }) }, await rateOp(A.uid, `y:${A.uid}/2`)]), 'AD03 champ en trop');
    await ko(h.batch(A, [{ op: 'set', path: `keys/${A.uid}/dev/2`, data: paquetAppareil({ ik: B(32) }) }, await rateOp(A.uid, `y:${A.uid}/2`)]), 'AD03 ik 32 octets');
    await ko(h.batch(A, [{ op: 'set', path: `keys/${A.uid}/dev/2`, data: paquetAppareil({ pq: B(800) }) }, await rateOp(A.uid, `y:${A.uid}/2`)]), 'AD03 Kyber absent');
    await ko(h.batch(A, [{ op: 'set', path: `keys/${A.uid}/dev/2`, data: paquetAppareil({ reg: 0 }) }, await rateOp(A.uid, `y:${A.uid}/2`)]), 'AD03 reg 0');
  });
  it('AD04 copie : sans clé d\'accès, mauvaise clé, boîte arbitraire, champs en trop, taille, heure, sans unité', async () => {
    await ko(envoyerCopie(E, Bo.uid, 'd2', { over: { ak: rnd(32) } }), 'AD04 mauvaise clé d\'accès (inconnu, bloqué)');
    await ko(envoyerCopie(E, Bo.uid, 'd2', { over: { ak: B(16) } }), 'AD04 clé tronquée');
    for (const box of ['d1', 'd6', 'items', 'D2', 'd2x']) {
      await ko(envoyerCopie(A, Bo.uid, box), `AD04 boîte ${box}`);
    }
    await ko(envoyerCopie(A, Bo.uid, 'd2', { over: { from: A.uid } }), 'AD04 champ expéditeur');
    await ko(envoyerCopie(A, Bo.uid, 'd2', { over: { env: B(1000) } }), 'AD04 taille non remplie');
    await ko(envoyerCopie(A, Bo.uid, 'd2', { over: { at: T.ago(H) } }), 'AD04 horodatage antidaté');
    await ko(envoyerCopie(A, Bo.uid, 'd2', { over: { st: 'o' } }), 'AD04 état forcé');
    await ko(envoyerCopie(A, Bo.uid, 'd2', { over: { exp: T.in(300 * H) } }), 'AD04 expiration lointaine');
    await ko(envoyerCopie(A, Bo.uid, 'd2', { sansUnite: true }), 'AD04 sans unité de quota');
    await ko(envoyerCopie(A, Bo.uid, 'd2', { mid: 'court' }), 'AD04 identifiant devinable');
  });
  it('AD05 lire la boîte d\'appareil d\'autrui, liste non bornée, lecture après 24 h, groupe de collections', async () => {
    const m = await semerCopie(Bo.uid, 'd2');
    await ko(h.list(E, `dmail/${Bo.uid}/d2`, { limit: 10 }), 'AD05 liste par un tiers');
    await ko(h.list(Bo, `dmail/${Bo.uid}/d2`, { limit: 500 }), 'AD05 liste non bornée');
    const vieux = await semerCopie(Bo.uid, 'd2', { age: 25 * H });
    await ko(h.get(Bo, `dmail/${Bo.uid}/d2/${vieux.mid}`), 'AD05 lecture après 24 h');
    await ko(h.listGroup(E, 'd2', { limit: 10 }), 'AD05 groupe de collections');
    await ko(h.batch(E, [{ op: 'delete', path: `dmail/${Bo.uid}/d2/${m.mid}` }]), 'AD05 suppression par un tiers');
  });
  it('AD06 copie : ouverture par un tiers, retrait tardif / sans secret / « lu » masqué, accusé par un tiers', async () => {
    const m = await semerCopie(Bo.uid, 'd2', { age: 2 * MIN });
    await ko(h.batch(E, [{ op: 'update', path: `dmail/${Bo.uid}/d2/${m.mid}`, data: { st: 'o' } }]), 'AD06 ouverture par un tiers');
    await ko(h.batch(A, [{ op: 'update', path: `dmail/${Bo.uid}/d2/${m.mid}`, data: { st: 'r', rr: rnd(32), env: B(0) } }]), 'AD06 sans le secret');
    await ko(h.batch(A, [{ op: 'update', path: `dmail/${Bo.uid}/d2/${m.mid}`, data: { st: 'r', rr: m.r } }]), 'AD06 contenu non effacé');
    const tard = await semerCopie(Bo.uid, 'd2', { age: 6 * MIN });
    await ko(h.batch(A, [{ op: 'update', path: `dmail/${Bo.uid}/d2/${tard.mid}`, data: { st: 'r', rr: tard.r, env: B(0) } }]), 'AD06 après 5 min');
    await h.seed(`mail/${Bo.uid}`, { akh: sha(AK[Bo.uid]), rv: false, rvAt: T.ago(H) });
    const cache = await semerCopie(Bo.uid, 'd2', { age: MIN });
    await ko(h.batch(A, [{ op: 'update', path: `dmail/${Bo.uid}/d2/${cache.mid}`, data: { st: 'r', rr: cache.r, env: B(0) } }]), 'AD06 « lu » masqué chez le destinataire');
    await ko(h.batch(Bo, [{ op: 'update', path: `dmail/${Bo.uid}/d2/${cache.mid}`, data: { st: 'o' } }]), 'AD06 ouverture publiée malgré « lu » masqué');
    await h.seed(`mail/${Bo.uid}`, { akh: sha(AK[Bo.uid]), rv: true, rvAt: T.ago(24 * H) });
    await h.seed(`mail/${A.uid}`, { akh: sha(AK[A.uid]), rv: false, rvAt: T.ago(H) });
    const m2 = await semerCopie(Bo.uid, 'd2', { age: MIN });
    await ko(h.batch(A, [{ op: 'update', path: `dmail/${Bo.uid}/d2/${m2.mid}`, data: { st: 'r', rr: m2.r, env: B(0) } }]), 'AD06 « lu » masqué chez l\'expéditeur');
    const r = await semerCopie(Bo.uid, 'd2', { st: 'r' });
    await ko(h.batch(E, [{ op: 'update', path: `dmail/${Bo.uid}/d2/${r.mid}`, data: { st: 'x', ack: B(64) } }]), 'AD06 accusé par un tiers');
    await ko(h.batch(Bo, [{ op: 'update', path: `dmail/${Bo.uid}/d2/${r.mid}`, data: { st: 's' } }]), 'AD06 restauration');
  });
  it('AD07 liaison : celle d\'autrui, réponses multiples ou dans le désordre, après 10 min, formes', async () => {
    await h.seed(`links/${Bo.uid}`, { e: B(33, 5), at: T.ago(MIN) });
    await ko(h.get(E, `links/${Bo.uid}`), 'AD07 lecture par un tiers');
    await ko(h.batch(E, [{ op: 'update', path: `links/${Bo.uid}`, data: { r: B(400) } }]), 'AD07 réponse par un tiers');
    await ko(h.batch(E, [{ op: 'set', path: `links/${E.uid}`, data: lien({ a: B(400) }) }, await rateOp(E.uid, `L:${E.uid}`)]), 'AD07 création avec réponse');
    await ko(h.batch(Bo, [{ op: 'update', path: `links/${Bo.uid}`, data: { a: B(400) } }]), 'AD07 réponse principale avant le nouvel appareil');
    await ok(h.batch(Bo, [{ op: 'update', path: `links/${Bo.uid}`, data: { r: B(400) } }]), 'réponse légitime');
    await ko(h.batch(Bo, [{ op: 'update', path: `links/${Bo.uid}`, data: { r: B(400, 9) } }]), 'AD07 2e réponse (substitution)');
    await ok(h.batch(Bo, [{ op: 'update', path: `links/${Bo.uid}`, data: { a: B(400) } }]), 'réponse principale légitime');
    await ko(h.batch(Bo, [{ op: 'update', path: `links/${Bo.uid}`, data: { a: B(400, 9) } }]), 'AD07 2e réponse principale');
    await ko(h.batch(Bo, [{ op: 'update', path: `links/${Bo.uid}`, data: { e: B(33, 1) } }]), 'AD07 clé éphémère remplacée');
    await h.seed(`links/${Bo.uid}`, { e: B(33, 5), at: T.ago(11 * MIN) });
    await ko(h.get(Bo, `links/${Bo.uid}`), 'AD07 lecture après 10 min');
    await ko(h.batch(Bo, [{ op: 'update', path: `links/${Bo.uid}`, data: { r: B(400) } }]), 'AD07 réponse après 10 min');
    await h.clear();
    await ko(h.batch(A, [{ op: 'set', path: `links/${A.uid}`, data: lien({ e: B(32) }) }, await rateOp(A.uid, `L:${A.uid}`)]), 'AD07 clé éphémère 32 octets');
    await ko(h.batch(A, [{ op: 'set', path: `links/${A.uid}`, data: lien({ at: T.ago(H) }) }, await rateOp(A.uid, `L:${A.uid}`)]), 'AD07 horodatage client');
    await ko(h.batch(A, [{ op: 'set', path: `links/${A.uid}`, data: lien({ s: B(32) }) }, await rateOp(A.uid, `L:${A.uid}`)]), 'AD07 secret du QR envoyé au serveur');
    await ko(h.batch(A, [{ op: 'set', path: `links/${A.uid}`, data: lien({ exp: T.in(2 * H) }) }, await rateOp(A.uid, `L:${A.uid}`)]), 'AD07 expiration lointaine (TTL contournée)');
    await ko(h.batch(A, [{ op: 'set', path: `links/${A.uid}`, data: { e: B(33), at: NOW } }, await rateOp(A.uid, `L:${A.uid}`)]), 'AD07 sans date de purge (TTL)');
    await ko(h.batch(A, [{ op: 'set', path: `links/${A.uid}`, data: lien() }]), 'AD07 liaison sans unité (recréations gratuites)');
    await h.seed(`links/${A.uid}`, { e: B(33, 5), at: T.ago(MIN) });
    await ko(h.batch(A, [{ op: 'update', path: `links/${A.uid}`, data: { r: B(9000) } }]), 'AD07 réponse géante');
  });
});

// =====================================================================
describe('Attaques : signalements avec preuves (doivent ÉCHOUER)', () => {
  it('AD08 11e signalement en 24 h, sans plafond, plafond remis à zéro ou antidaté', async () => {
    await h.seed(`rcap/${A.uid}`, { ds: T.ago(H), dn: 10, m: '' });
    await ko(signaler(A), 'AD08 11e signalement');
    await ko(signaler(Bo, { sansCap: true }), 'AD08 sans compteur de plafond');
    await ko(h.batch(A, [{ op: 'delete', path: `rcap/${A.uid}` }]), 'AD08 suppression du compteur');
    await h.seed(`rcap/${Bo.uid}`, { ds: T.ago(25 * H), dn: 4, m: '' });
    await ko(h.batch(A, [{ op: 'delete', path: `rcap/${Bo.uid}` }]), 'AD08 suppression du plafond (neutre) d\'autrui');
    await ko(h.batch(A, [{ op: 'set', path: `rcap/${A.uid}`, data: { ds: NOW, dn: 1, m: '' } }]), 'AD08 fenêtre anticipée');
    await ko(h.batch(A, [{ op: 'set', path: `rcap/${A.uid}`, data: { ds: T.ago(H), dn: 3, m: '' } }]), 'AD08 décrément');
    await ko(h.batch(A, [{ op: 'set', path: `rcap/${A.uid}`, data: { ds: T.ago(30 * H), dn: 1, m: '' } }]), 'AD08 fenêtre antidatée');
    await ko(h.batch(E, [{ op: 'set', path: `rcap/${A.uid}`, data: { ds: NOW, dn: 1, m: '' } }]), 'AD08 compteur d\'autrui');
    await ko(h.batch(Bo, [{ op: 'set', path: `rcap/${Bo.uid}`, data: { ds: NOW, dn: 1, m: '', x: 1 } }]), 'AD08 champ en trop');
  });
  it('AD09 preuves : taille libre, sans empreinte de clé, empreinte mal formée, champ en clair', async () => {
    await ko(signaler(Bo, { extra: { ev: B(50000), k: B(8) } }), 'AD09 taille non remplie');
    await ko(signaler(Bo, { extra: { ev: B(2000000), k: B(8) } }), 'AD09 preuve géante');
    await ko(signaler(Bo, { extra: { ev: B(65536) } }), 'AD09 sans empreinte de clé');
    await ko(signaler(Bo, { extra: { ev: B(65536), k: B(32) } }), 'AD09 empreinte de 32 octets');
    await ko(signaler(Bo, { extra: { k: B(8) } }), 'AD09 empreinte sans preuve');
    await ko(signaler(Bo, { extra: Object.assign(preuve(), { texte: 'message en clair' }) }), 'AD09 contenu en clair');
    await ko(signaler(Bo, { extra: { ev: 'texte', k: B(8) } }), 'AD09 preuve en texte');
  });
  it('AD10 signaler au nom d\'autrui, se signaler soi-même, motif inventé, horodatage client, lecture', async () => {
    await ko(signaler(E, { by: A.uid, t: Bo.uid }), 'AD10 au nom d\'autrui');
    await ko(signaler(E, { t: E.uid }), 'AD10 soi-même');
    await ko(signaler(E, { r: 'je_veux_bannir' }), 'AD10 motif inventé');
    await ko(signaler(E, { extra: { at: T.ago(H) } }), 'AD10 horodatage client');
    await ko(signaler(E, { rid: 'court' }), 'AD10 identifiant devinable');
    await h.seed('reports/rrrrrrrrrrrrrrrrrrrrrr', Object.assign({ by: Bo.uid, t: E.uid, r: 'spam', at: T.ago(H) }, preuve()));
    await ko(h.get(E, 'reports/rrrrrrrrrrrrrrrrrrrrrr'), 'AD10 lecture par la cible');
    await ko(h.get(Bo, 'reports/rrrrrrrrrrrrrrrrrrrrrr'), 'AD10 relecture par l\'auteur');
    await ko(h.batch(E, [{ op: 'delete', path: 'reports/rrrrrrrrrrrrrrrrrrrrrr' }]), 'AD10 effacement par la cible');
    await ko(h.batch(Bo, [{ op: 'update', path: 'reports/rrrrrrrrrrrrrrrrrrrrrr', data: { r: 'autre' } }]), 'AD10 modification');
  });
});
