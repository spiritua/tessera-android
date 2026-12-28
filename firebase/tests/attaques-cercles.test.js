'use strict';
/*
 * Luzelle — attaques contre les règles des Cercles (groupes), de l'ouverture des coffres de Cercle
 * (parts Shamir) et du partage avec consentement entre contacts réels.
 *   « LCxx » : usage légitime, DOIT passer.   « ACxx » : attaque, DOIT échouer.
 * Mêmes moteurs que tests/attaques.test.js (local par défaut, émulateurs officiels en CI).
 */
const { describe, it, before, beforeEach, after } = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('crypto');
const { creerHarnais, T, B, Bhex, MIN, H, NOW } = require('./lib/harnais');

let h;
const A = { uid: 'alice000001' }, Bo = { uid: 'bob0000001' }, C = { uid: 'carol00001' }, D = { uid: 'dave000001' };
const E = { uid: 'eve0000001' }, F = { uid: 'fred000001' };
const sha = (b) => Bhex(crypto.createHash('sha256').update(Buffer.from(b.u8)).digest('hex'));
const rnd = (n) => Bhex(crypto.randomBytes(n).toString('hex'));
const idAlea = () => crypto.randomBytes(16).toString('base64url');
const ms = (v) => (v && v.ms !== undefined ? v.ms : v.toMillis());
const AK = { [A.uid]: rnd(32), [Bo.uid]: rnd(32), [C.uid]: rnd(32), [D.uid]: rnd(32), [E.uid]: rnd(32), [F.uid]: rnd(32) };

/** Contrainte de liste des messages de Cercle (règle : at > maintenant - 24 h), comme le client. */
const vivants = () => [['at', '>', T.ago(23.75 * H)]];
const shaTxt = (t) => Bhex(crypto.createHash('sha256').update(Buffer.from(t, 'utf8')).digest('hex'));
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

async function monde() {
  await h.clear();
  for (const [u, name] of [[A, 'alice'], [Bo, 'bob'], [C, 'carol'], [D, 'dave'], [E, 'eve'], [F, 'fred']]) {
    await h.seed(`users/${u.uid}`, { handle: name, age15: true, createdAt: T.ago(24 * H) });
    await h.seed(`handles/${name}`, { uid: u.uid });
    await h.seed(`keys/${u.uid}`, { ik: B(33, 1), ikAt: T.ago(24 * H), spk: B(33, 2), spkId: 7, spkSig: B(64, 3), pq: B(1569, 4), pqId: 9, pqSig: B(64, 5), reg: 1234 });
    await h.seed(`mail/${u.uid}`, { akh: sha(AK[u.uid]), rv: true, rvAt: T.ago(24 * H) });
  }
}

/** Cercle semé : responsable A, membres [A, Bo, C], invité D. */
async function cercle({ m = [A.uid, Bo.uid, C.uid], inv = [D.uid], o = A.uid } = {}) {
  const cid = idAlea();
  await h.seed(`circles/${cid}`, { o, m, inv, at: T.ago(H) });
  return cid;
}
/** n comptes de plus (uid de 28 caractères, comme ceux de Firebase). */
const foule = (n) => Array.from({ length: n }, (_, i) => `membre${String(i).padStart(22, '0')}`);
/** En-tête d'une pièce jointe d'un morceau pour [lecteurs] (empreintes salées par bid, comme le client). */
async function entete(user, bid, lecteurs) {
  const rate = await rateOp(user.uid, `b:${bid}`);
  const cur = await h.raw(`rate/${user.uid}`);
  const vol = cur && cur.cs ? { cs: T.at(ms(cur.cs)), cn: cur.cn + 1 } : { cs: NOW, cn: 1 };
  Object.assign(rate.data, vol);
  return h.batch(user, [{ op: 'set', path: `blobs/${bid}`, data: { o: user.uid, n: 1, r: lecteurs.map((u) => shaTxt(`${u}/${bid}`)), at: NOW, exp: T.in(23.5 * H) } }, rate]);
}
/** Message de Cercle : un exemplaire scellé de s octets par membre, r = membres. */
function msgData(r, s = 1024, over = {}) {
  return Object.assign({ env: B(s * r.length), r, s, at: NOW, exp: T.in(23.5 * H) }, over);
}
async function ecrire(user, cid, r, { s = 1024, over = {}, mid = idAlea() } = {}) {
  return h.batch(user, [{ op: 'set', path: `circles/${cid}/msgs/${mid}`, data: msgData(r, s, over) }, await rateOp(user.uid, `z:${cid}/${mid}`)]);
}
async function semerMsg(cid, r, { age = MIN } = {}) {
  const mid = idAlea();
  await h.seed(`circles/${cid}/msgs/${mid}`, { env: B(1024 * r.length), r, s: 1024, at: T.ago(age), exp: T.in(24 * H - age) });
  return mid;
}
async function coffre(m = [A.uid, Bo.uid, C.uid, D.uid, E.uid]) {
  const vid = idAlea();
  await h.seed(`vaults/${vid}`, { o: m[0], m, k: 3, env: B(4096), v: 1, at: T.ago(H) });
  return vid;
}
async function ouverture(vid, by = A.uid, { exp = T.in(9 * MIN), at = T.ago(MIN) } = {}) {
  const oid = idAlea();
  await h.seed(`vaults/${vid}/opens/${oid}`, { by, at, exp });
  return oid;
}
const part = async (user, vid, oid, uid = user.uid, env = B(4096)) => {
  const o = await h.raw(`vaults/${vid}/opens/${oid}`);
  return h.batch(user, [{ op: 'set', path: `vaults/${vid}/opens/${oid}/parts/${uid}`, data: { env, at: NOW, exp: o ? o.exp : T.in(9 * MIN) } }]);
};
/** Liste des parts : bornée par l'heure de création de l'ouverture (at ≥ ouverture.at), comme le client. */
const depuis = async (vid, oid) => { const o = await h.raw(`vaults/${vid}/opens/${oid}`); return [['at', '>=', o.at]]; };

async function grant(over = {}) {
  const gid = idAlea();
  await h.seed(`grants/${gid}`, Object.assign({ a: A.uid, b: Bo.uid, c: C.uid, fp: B(32), sig: B(64), at: T.ago(MIN), exp: T.in(9 * MIN), u: false }, over));
  return gid;
}
/** Transfert : message scellé chez `to` (champ g) + consommation de l'autorisation, dans UN lot. */
async function transfert(from, to, gid, { mid = idAlea(), consumeMid = mid, extra = [] } = {}) {
  const r = rnd(32);
  return h.batch(from, [
    { op: 'set', path: `mail/${to}/items/${mid}`, data: { env: B(1024), ak: AK[to], rh: sha(r), at: NOW, exp: T.in(23.5 * H), st: 's', g: gid } },
    { op: 'update', path: `grants/${gid}`, data: { u: true, mh: shaTxt(consumeMid) } },
    await rateOp(from.uid, `m:${to}/${mid}`),
    ...extra,
  ]);
}

before(async () => { h = await creerHarnais(); console.log(`# moteur de règles : ${h.mode}`); });
after(async () => { await h.close(); });
beforeEach(monde);

// =====================================================================
describe('Cercles : usages légitimes (doivent PASSER)', () => {
  it('LC01 création d\'un Cercle : responsable seul membre, 2 à 12 invités', async () => {
    const cid = idAlea();
    await ok(h.batch(A, [{ op: 'set', path: `circles/${cid}`, data: { o: A.uid, m: [A.uid], inv: [Bo.uid, C.uid], at: NOW } }, await rateOp(A.uid, `o:${cid}`)]), 'création');
    await ok(h.get(Bo, `circles/${cid}`), 'l\'invité voit la composition');
    const cid13 = idAlea();
    await ok(h.batch(A, [{ op: 'set', path: `circles/${cid13}`, data: { o: A.uid, m: [A.uid], inv: foule(12), at: NOW } }, await rateOp(A.uid, `o:${cid13}`)]), 'Cercle de 13');
  });
  it('LC02 un invité accepte, un autre décline', async () => {
    const cid = await cercle({ m: [A.uid], inv: [Bo.uid, C.uid] });
    await ok(h.batch(Bo, [{ op: 'update', path: `circles/${cid}`, data: { m: [A.uid, Bo.uid], inv: [C.uid] } }, await rateOp(Bo.uid, `i:${cid}`)]), 'acceptation');
    await ok(h.batch(C, [{ op: 'update', path: `circles/${cid}`, data: { inv: [] } }, await rateOp(C.uid, `i:${cid}`)]), 'refus');
  });
  it('LC03 message de Cercle : un exemplaire scellé par membre, lu par les membres', async () => {
    const cid = await cercle();
    const mid = idAlea();
    await ok(ecrire(Bo, cid, [A.uid, Bo.uid, C.uid], { mid }), 'envoi');
    await ok(h.list(C, `circles/${cid}/msgs`, { limit: 200, where: vivants() }), 'liste');
    await ok(h.get(A, `circles/${cid}/msgs/${mid}`), 'lecture');
    await ok(ecrire(A, cid, [A.uid, Bo.uid, C.uid], { s: 4096 }), 'palier 4 Kio');
  });
  it('LC22 plus de 200 messages : page suivante, toujours bornée à 200 et à 24 h', async () => {
    const cid = await cercle();
    const mid = idAlea();
    await ok(ecrire(Bo, cid, [A.uid, Bo.uid, C.uid], { mid }), 'envoi');
    const chemin = `circles/${cid}/msgs`;
    const suite = ['at', T.ago(2 * H), mid];
    await ok(h.list(C, chemin, { limit: 200, where: vivants(), suite }), 'page suivante');
    await ko(h.list(C, chemin, { limit: 201, where: vivants(), suite }), 'page trop grande');
    await ko(h.list(C, chemin, { limit: 200, suite }), 'la place seule ne prouve pas les 24 h');
    await ko(h.list(D, chemin, { limit: 200, where: vivants(), suite }), 'non-membre');
  });
  it('LC20 Cercle de 13 : 13e invité, message au plus grand palier, pièce jointe pour les 12 autres', async () => {
    const membres = [A.uid, ...foule(12)];
    const plein = await cercle({ m: membres.slice(0, 11), inv: [] });
    await ok(h.batch(A, [{ op: 'update', path: `circles/${plein}`, data: { inv: membres.slice(11) } }, await rateOp(A.uid, `i:${plein}`)]), '12e et 13e invités');
    const cid = await cercle({ m: membres, inv: [] });
    const mid = idAlea();
    await ok(ecrire(A, cid, membres, { s: 65536, mid }), '13 exemplaires de 64 Kio (832 Kio)');
    const dernier = { uid: membres[12] };
    await ok(h.get(dernier, `circles/${cid}/msgs/${mid}`), 'le 13e membre lit');
    const bid = idAlea();
    await ok(entete(A, bid, membres.slice(1)), 'en-tête : 12 lecteurs');
    await h.seed(`blobs/${bid}/c/0`, { d: B(262144), at: NOW, exp: T.in(23 * H) });
    await ok(h.get(dernier, `blobs/${bid}/c/0`), 'le 12e lecteur lit le morceau');
    await ko(h.get(Bo, `blobs/${bid}/c/0`), 'hors du Cercle : morceau refusé');
    await ko(h.get(dernier, `blobs/${bid}`), 'l\'en-tête (expéditeur) reste caché aux lecteurs');
    await ko(entete(A, idAlea(), foule(13)), '13 lecteurs');
  });
  it('LC21 coffre : limite propre de 12 membres, même dans un Cercle de 13', async () => {
    const mk = async (m) => { const vid = idAlea(); return h.batch(A, [{ op: 'set', path: `vaults/${vid}`, data: { o: A.uid, m, k: 3, env: B(4096), v: 1, at: NOW } }, await rateOp(A.uid, `v:${vid}`)]); };
    await ok(mk([A.uid, ...foule(11)]), 'coffre de 12');
    await ko(mk([A.uid, ...foule(12)]), 'coffre de 13');
  });
  it('LC04 départ volontaire ; le responsable passe la main puis part', async () => {
    const cid = await cercle({ m: [A.uid, Bo.uid, C.uid, D.uid], inv: [] });
    await ok(h.batch(C, [{ op: 'update', path: `circles/${cid}`, data: { m: [A.uid, Bo.uid, D.uid] } }, await rateOp(C.uid, `i:${cid}`)]), 'départ de Carol');
    await ok(h.batch(A, [{ op: 'update', path: `circles/${cid}`, data: { m: [Bo.uid, D.uid], o: Bo.uid } }, await rateOp(A.uid, `i:${cid}`)]), 'le responsable part');
  });
  it('LC05 le responsable invite (13 au plus) et exclut', async () => {
    const cid = await cercle({ m: [A.uid, Bo.uid, C.uid], inv: [] });
    await ok(h.batch(A, [{ op: 'update', path: `circles/${cid}`, data: { inv: [D.uid, E.uid, F.uid, 'gina000001', 'hugo000001'] } }, await rateOp(A.uid, `i:${cid}`)]), 'invitations');
    await ok(h.batch(A, [{ op: 'update', path: `circles/${cid}`, data: { m: [A.uid, C.uid] } }, await rateOp(A.uid, `i:${cid}`)]), 'exclusion de Bob');
  });
  it('LC06 purge : message expiré supprimé par un membre ; dissolution par le responsable', async () => {
    const cid = await cercle();
    const old = await semerMsg(cid, [A.uid, Bo.uid, C.uid], { age: 25 * H });
    await ok(h.batch(C, [{ op: 'delete', path: `circles/${cid}/msgs/${old}` }]), 'purge');
    const fresh = await semerMsg(cid, [A.uid, Bo.uid, C.uid]);
    await ok(h.batch(A, [{ op: 'delete', path: `circles/${cid}/msgs/${fresh}` }]), 'responsable');
    await ok(h.batch(A, [{ op: 'delete', path: `circles/${cid}` }]), 'dissolution');
  });
  it('LC07 coffre : ouverture demandée, 2 parts données, lues par le demandeur puis effacées', async () => {
    const vid = await coffre();
    const oid = idAlea();
    await ok(h.batch(A, [{ op: 'set', path: `vaults/${vid}/opens/${oid}`, data: { by: A.uid, at: NOW, exp: T.in(10 * MIN - 5000) } }, await rateOp(A.uid, `w:${vid}/${oid}`)]), 'demande');
    await h.seed(`vaults/${vid}/opens/${oid}`, { by: A.uid, at: T.ago(MIN), exp: T.in(9 * MIN) });
    await ok(h.get(Bo, `vaults/${vid}/opens/${oid}`), 'les membres voient la demande');
    await ok(part(Bo, vid, oid), 'part de Bob');
    await ok(part(C, vid, oid), 'part de Carol');
    await ok(h.list(A, `vaults/${vid}/opens/${oid}/parts`, { limit: 12, where: await depuis(vid, oid) }), 'liste des parts');
    await ok(h.get(A, `vaults/${vid}/opens/${oid}/parts/${Bo.uid}`), 'lecture d\'une part');
    await ok(h.batch(A, [
      { op: 'delete', path: `vaults/${vid}/opens/${oid}/parts/${Bo.uid}` },
      { op: 'delete', path: `vaults/${vid}/opens/${oid}/parts/${C.uid}` },
      { op: 'delete', path: `vaults/${vid}/opens/${oid}` },
    ]), 'parts et demande effacées (un seul lot, comme closeOpening)');
  });
  it('LC08 partage : transfert unique, le destinataire contrôle l\'autorisation consommée', async () => {
    const gid = await grant();
    const mid = idAlea();
    await ok(transfert(Bo, C.uid, gid, { mid }), 'transfert');
    const r = await h.get(C, `grants/${gid}`);
    assert.ok(r.ok, 'Carol lit l\'autorisation');
    const g = await h.raw(`grants/${gid}`);
    assert.equal(g.u, true); assert.equal(g.mid, undefined);
    assert.deepEqual(Buffer.from(g.mh.u8 || g.mh.toUint8Array()), Buffer.from(shaTxt(mid).u8), 'mh = SHA-256(mid)');
  });
});

// =====================================================================
describe('Attaques : Cercles (doivent ÉCHOUER)', () => {
  it('AC01 membre exclu qui continue de lire', async () => {
    const cid = await cercle({ m: [A.uid, C.uid], inv: [] }); // Bob a été exclu
    const mid = await semerMsg(cid, [A.uid, Bo.uid, C.uid]);  // message envoyé avant l'exclusion
    await ko(h.list(Bo, `circles/${cid}/msgs`, { limit: 200, where: vivants() }), 'AC01 liste');
    await ko(h.get(Bo, `circles/${cid}/msgs/${mid}`), 'AC01 lecture');
    await ko(h.get(Bo, `circles/${cid}`), 'AC01 composition');
  });
  it('AC02 membre exclu qui continue d\'écrire', async () => {
    const cid = await cercle({ m: [A.uid, C.uid], inv: [] });
    await ko(ecrire(Bo, cid, [A.uid, C.uid]), 'AC02 avec la composition actuelle');
    await ko(ecrire(Bo, cid, [A.uid, Bo.uid, C.uid]), 'AC02 avec l\'ancienne composition');
    await ko(h.batch(Bo, [{ op: 'update', path: `circles/${cid}`, data: { m: [A.uid, C.uid, Bo.uid] } }, await rateOp(Bo.uid, `i:${cid}`)]), 'AC02 se réinscrire');
  });
  it('AC03 non-membre (et invité non accepté) qui écrit ou lit', async () => {
    const cid = await cercle();
    await ko(ecrire(E, cid, [A.uid, Bo.uid, C.uid]), 'AC03 inconnu écrit');
    await ko(ecrire(D, cid, [A.uid, Bo.uid, C.uid]), 'AC03 invité écrit');
    await ko(h.list(E, `circles/${cid}/msgs`, { limit: 10, where: vivants() }), 'AC03 inconnu liste');
    await ko(h.list(D, `circles/${cid}/msgs`, { limit: 10, where: vivants() }), 'AC03 invité liste');
    await ko(h.get(E, `circles/${cid}`), 'AC03 composition');
    const mid = await semerMsg(cid, [A.uid, Bo.uid, C.uid]);
    await ko(h.get(E, `circles/${cid}/msgs/${mid}`), 'AC03 lecture unitaire');
  });
  it('AC04 message de Cercle mal formé (exemplaires, tailles, champs)', async () => {
    const cid = await cercle();
    await ko(ecrire(A, cid, [A.uid, Bo.uid]), 'AC04 membre écarté en silence');
    await ko(ecrire(A, cid, [A.uid, Bo.uid, C.uid, E.uid]), 'AC04 inconnu ajouté');
    await ko(ecrire(A, cid, [Bo.uid, A.uid, C.uid]), 'AC04 ordre modifié');
    await ko(ecrire(A, cid, [A.uid, Bo.uid, C.uid], { s: 1000 }), 'AC04 palier non autorisé');
    await ko(ecrire(A, cid, [A.uid, Bo.uid, C.uid], { over: { env: B(1024 * 3 + 1) } }), 'AC04 taille incohérente');
    await ko(ecrire(A, cid, [A.uid, Bo.uid, C.uid], { over: { from: A.uid } }), 'AC04 champ expéditeur');
    await ko(ecrire(A, cid, [A.uid, Bo.uid, C.uid], { over: { at: T.ago(H) } }), 'AC04 horodatage client');
    await ko(ecrire(A, cid, [A.uid, Bo.uid, C.uid], { over: { exp: T.in(30 * 24 * H) } }), 'AC04 expiration lointaine');
    const mid = await semerMsg(cid, [A.uid, Bo.uid, C.uid]);
    await ko(h.batch(Bo, [{ op: 'update', path: `circles/${cid}/msgs/${mid}`, data: { env: B(3072, 9) } }]), 'AC04 réécrire un message');
    await ko(h.batch(Bo, [{ op: 'delete', path: `circles/${cid}/msgs/${mid}` }]), 'AC04 effacer le message d\'autrui avant 24 h');
  });
  it('AC05 composition : se coopter, inviter ou exclure sans être responsable', async () => {
    const cid = await cercle();
    await ko(h.batch(E, [{ op: 'update', path: `circles/${cid}`, data: { m: [A.uid, Bo.uid, C.uid, E.uid] } }, await rateOp(E.uid, `i:${cid}`)]), 'AC05 inconnu se coopte');
    await ko(h.batch(E, [{ op: 'update', path: `circles/${cid}`, data: { m: [A.uid, Bo.uid, C.uid, E.uid], inv: [D.uid] } }, await rateOp(E.uid, `i:${cid}`)]), 'AC05 inconnu « rejoint »');
    await ko(h.batch(Bo, [{ op: 'update', path: `circles/${cid}`, data: { inv: [D.uid, E.uid] } }, await rateOp(Bo.uid, `i:${cid}`)]), 'AC05 membre invite');
    await ko(h.batch(Bo, [{ op: 'update', path: `circles/${cid}`, data: { m: [Bo.uid, C.uid] } }, await rateOp(Bo.uid, `i:${cid}`)]), 'AC05 membre exclut');
    await ko(h.batch(Bo, [{ op: 'update', path: `circles/${cid}`, data: { m: [A.uid] } }, await rateOp(Bo.uid, `i:${cid}`)]), 'AC05 départ qui exclut aussi');
    await ko(h.batch(Bo, [{ op: 'update', path: `circles/${cid}`, data: { o: Bo.uid } }, await rateOp(Bo.uid, `i:${cid}`)]), 'AC05 prise de pouvoir');
    await ko(h.batch(D, [{ op: 'update', path: `circles/${cid}`, data: { m: [A.uid, Bo.uid, C.uid, D.uid, E.uid], inv: [] } }, await rateOp(D.uid, `i:${cid}`)]), 'AC05 invité qui fait entrer un ami');
    await ko(h.batch(D, [{ op: 'update', path: `circles/${cid}`, data: { m: [A.uid, Bo.uid, C.uid, D.uid], inv: [], o: D.uid } }, await rateOp(D.uid, `i:${cid}`)]), 'AC05 invité qui prend le pouvoir');
    await ko(h.batch(A, [{ op: 'update', path: `circles/${cid}`, data: { m: [A.uid, Bo.uid, C.uid, E.uid] } }, await rateOp(A.uid, `i:${cid}`)]), 'AC05 responsable ajoute sans invitation');
    await ko(h.batch(A, [{ op: 'update', path: `circles/${cid}`, data: { inv: foule(11) } }, await rateOp(A.uid, `i:${cid}`)]), 'AC05 plus de 13 personnes');
    await ko(h.batch(A, [{ op: 'update', path: `circles/${cid}`, data: { inv: [D.uid, Bo.uid] } }, await rateOp(A.uid, `i:${cid}`)]), 'AC05 inviter un membre');
    await ko(h.batch(A, [{ op: 'update', path: `circles/${cid}`, data: { m: [Bo.uid, C.uid] } }, await rateOp(A.uid, `i:${cid}`)]), 'AC05 responsable qui part sans passer la main');
    await ko(h.batch(Bo, [{ op: 'delete', path: `circles/${cid}` }]), 'AC05 dissolution par un membre');
  });
  it('AC06 création invalide (taille, doublons, membres imposés)', async () => {
    const mk = async (data) => { const cid = idAlea(); return h.batch(A, [{ op: 'set', path: `circles/${cid}`, data: Object.assign({ o: A.uid, m: [A.uid], inv: [Bo.uid, C.uid], at: NOW }, data) }, await rateOp(A.uid, `o:${cid}`)]); };
    await ko(mk({ inv: [Bo.uid] }), 'AC06 Cercle de 2');
    await ko(mk({ inv: foule(13) }), 'AC06 Cercle de 14');
    await ko(mk({ inv: [Bo.uid, Bo.uid] }), 'AC06 doublon');
    await ko(mk({ m: [A.uid, Bo.uid, C.uid], inv: [D.uid, E.uid] }), 'AC06 membres imposés sans consentement');
    await ko(mk({ o: Bo.uid }), 'AC06 responsable usurpé');
    await ko(mk({ inv: [A.uid, Bo.uid] }), 'AC06 s\'inviter soi-même');
    const cid = idAlea();
    await ko(h.batch(A, [{ op: 'set', path: `circles/${cid}`, data: { o: A.uid, m: [A.uid], inv: [Bo.uid, C.uid], at: NOW } }]), 'AC06 sans unité de quota');
  });
});

// =====================================================================
describe('Attaques : coffre de Cercle, parts Shamir (doivent ÉCHOUER)', () => {
  it('AC07 rejeu de part : réécrire, doubler ou déposer au nom d\'un autre', async () => {
    const vid = await coffre();
    const oid = await ouverture(vid);
    await ok(part(Bo, vid, oid), 'première part de Bob');
    await ko(part(Bo, vid, oid, Bo.uid, B(4096, 3)), 'AC07 réécrire sa part (rejeu sur place)');
    await ko(part(Bo, vid, oid, C.uid), 'AC07 déposer la part de Carol');
    await ko(part(A, vid, oid), 'AC07 le demandeur dépose sa propre part');
    await ko(part(F, vid, oid), 'AC07 non-membre');
    await ko(part(C, vid, oid, C.uid, B(1000)), 'AC07 part non scellée (taille libre)');
    await ko(h.batch(C, [{ op: 'set', path: `vaults/${vid}/opens/${oid}/parts/${C.uid}`, data: { env: B(4096), at: NOW, exp: (await h.raw(`vaults/${vid}/opens/${oid}`)).exp, x: 3 } }]), 'AC07 champ en clair');
    await ko(h.batch(C, [{ op: 'set', path: `vaults/${vid}/opens/${oid}/parts/${C.uid}`, data: { env: B(4096), at: NOW } }]), 'AC07 part sans date de purge (TTL)');
    await ko(h.batch(C, [{ op: 'set', path: `vaults/${vid}/opens/${oid}/parts/${C.uid}`, data: { env: B(4096), at: NOW, exp: T.in(30 * H) } }]), 'AC07 part qui survit à l\'ouverture');
  });
  it('AC08 part hors délai, lue par un autre membre, ou lue après le délai', async () => {
    const vid = await coffre();
    const late = await ouverture(vid, A.uid, { at: T.ago(11 * MIN), exp: T.ago(MIN) });
    await ko(part(Bo, vid, late), 'AC08 part après le délai');
    const oid = await ouverture(vid);
    await h.seed(`vaults/${vid}/opens/${oid}/parts/${Bo.uid}`, { env: B(4096), at: T.ago(MIN) });
    await ko(h.get(C, `vaults/${vid}/opens/${oid}/parts/${Bo.uid}`), 'AC08 autre membre lit la part');
    await ko(h.list(C, `vaults/${vid}/opens/${oid}/parts`, { limit: 12, where: await depuis(vid, oid) }), 'AC08 autre membre liste');
    await ko(h.get(F, `vaults/${vid}/opens/${oid}/parts/${Bo.uid}`), 'AC08 non-membre');
    await h.seed(`vaults/${vid}/opens/${late}/parts/${Bo.uid}`, { env: B(4096), at: T.ago(5 * MIN) });
    await ko(h.get(A, `vaults/${vid}/opens/${late}/parts/${Bo.uid}`), 'AC08 demandeur après le délai');
    await ko(h.list(A, `vaults/${vid}/opens/${late}/parts`, { limit: 12, where: await depuis(vid, late) }), 'AC08 liste après le délai');
  });
  it('AC09 demande d\'ouverture abusive', async () => {
    const vid = await coffre();
    const mk = async (user, data) => { const oid = idAlea(); return h.batch(user, [{ op: 'set', path: `vaults/${vid}/opens/${oid}`, data: Object.assign({ by: user.uid, at: NOW, exp: T.in(10 * MIN - 5000) }, data) }, await rateOp(user.uid, `w:${vid}/${oid}`)]); };
    await ko(mk(F, {}), 'AC09 non-membre');
    await ko(mk(Bo, { by: A.uid }), 'AC09 au nom d\'un autre');
    await ko(mk(A, { exp: T.in(2 * H) }), 'AC09 délai allongé');
    await ko(mk(A, { at: T.ago(H) }), 'AC09 horodatage client');
    const oid = await ouverture(vid);
    await ko(h.batch(Bo, [{ op: 'update', path: `vaults/${vid}/opens/${oid}`, data: { exp: T.in(9 * H) } }]), 'AC09 prolonger');
    await ko(h.batch(Bo, [{ op: 'delete', path: `vaults/${vid}/opens/${oid}` }]), 'AC09 annuler la demande d\'un autre');
    await ko(h.get(F, `vaults/${vid}/opens/${oid}`), 'AC09 non-membre lit la demande');
  });
});

// =====================================================================
describe('Attaques : partage avec consentement entre contacts (doivent ÉCHOUER)', () => {
  it('AC10 autorisation volée : le destinataire final ou un tiers la consomme', async () => {
    const gid = await grant();
    await ko(transfert(C, C.uid, gid), 'AC10 Carol se transfère le contenu');
    await ko(transfert(E, C.uid, gid), 'AC10 Eve utilise l\'autorisation de Bob');
    await ko(transfert(E, E.uid, gid), 'AC10 Eve vers sa propre boîte');
  });
  it('AC11 autorisation réutilisée : deux transferts, ou consommée pour un autre message', async () => {
    const gid = await grant();
    const m1 = idAlea(), m2 = idAlea();
    const r = rnd(32);
    await ko(transfert(Bo, C.uid, gid, { mid: m1, extra: [
      { op: 'set', path: `mail/${C.uid}/items/${m2}`, data: { env: B(1024), ak: AK[C.uid], rh: sha(r), at: NOW, exp: T.in(23.5 * H), st: 's', g: gid } },
    ] }), 'AC11 deux messages dans le même lot');
    await ko(transfert(Bo, C.uid, gid, { mid: m1, consumeMid: m2 }), 'AC11 consommée pour un autre message');
    await ok(transfert(Bo, C.uid, gid, { mid: m1 }), 'premier transfert légitime');
    await ko(transfert(Bo, C.uid, gid), 'AC11 second transfert');
    await ko(transfert(Bo, D.uid, gid), 'AC11 vers un autre destinataire');
  });
  it('AC12 autorisation détournée : celle d\'un autre auteur ou d\'un autre destinataire', async () => {
    const gid = await grant({ c: D.uid });
    await ko(transfert(Bo, C.uid, gid), 'AC12 destinataire non autorisé');
    const gid2 = await grant({ b: D.uid });
    await ko(transfert(Bo, C.uid, gid2), 'AC12 autorisation donnée à Dave');
    await ko(h.get(E, `grants/${gid}`), 'AC12 un tiers lit l\'autorisation');
  });
});
