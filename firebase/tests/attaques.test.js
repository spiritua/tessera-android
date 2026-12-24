'use strict';
/*
 * Luzelle — batterie d'attaques contre les règles Firestore / Storage.
 *   npm test                 → moteur local (bac à sable)
 *   npm run test:emulateur   → émulateurs officiels Firebase (CI GitHub Actions)
 * Chaque test « Axx » est une attaque : elle DOIT être refusée.
 * Chaque test « Lxx » est un usage légitime : il DOIT passer.
 */
const { describe, it, before, beforeEach, after } = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('crypto');
const { creerHarnais, T, B, Bhex, MIN, H, NOW } = require('./lib/harnais');

let h;
const A = { uid: 'alice000001' }, Bo = { uid: 'bob0000001' }, E = { uid: 'eve0000001' }, C = { uid: 'carol00001' };
const NONVERIF = { uid: 'nonverif01', verified: false };
const ANON = { uid: 'anon000001', provider: 'anonymous', verified: false };
const TEL = { uid: 'tel0000001', provider: 'phone' };

const sha = (b) => Bhex(crypto.createHash('sha256').update(Buffer.from(b.u8)).digest('hex'));
const shaTxt = (t) => Bhex(crypto.createHash('sha256').update(Buffer.from(t, 'utf8')).digest('hex'));
// Lecteur déclaré d'une pièce jointe : SHA-256(uid + '/' + bid).
const lecteur = (uid, bid) => shaTxt(`${uid}/${bid}`);
const rnd = (n) => Bhex(crypto.randomBytes(n).toString('hex'));
const idAlea = () => crypto.randomBytes(16).toString('base64url');
const ms = (v) => (v && v.ms !== undefined ? v.ms : v.toMillis());
const AK = { [A.uid]: rnd(32), [Bo.uid]: rnd(32), [E.uid]: rnd(32), [C.uid]: rnd(32) };

const ok = async (p, msg) => { const r = await p; assert.ok(r.ok, `${msg} — attendu AUTORISÉ, refusé : ${r.why}`); };
const ko = async (p, msg) => { const r = await p; assert.ok(!r.ok, `${msg} — attendu REFUSÉ, mais AUTORISÉ`); };

function paquet(over = {}) {
  return Object.assign({ ik: B(33, 1), ikAt: NOW, spk: B(33, 2), spkId: 7, spkSig: B(64, 3), pq: B(1569, 4), pqId: 9, pqSig: B(64, 5), reg: 1234 }, over);
}
/** Opération compteur de quota pour `uid`, étiquette `tag` (lit l'état courant). */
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
  // Volume des pièces jointes (cs/cn) : conservé, ou réservé par un en-tête (vidéo).
  let c = {};
  if (cur.cs !== undefined) {
    c = now >= ms(cur.cs) + 24 * H && morceaux ? { cs: NOW, cn: morceaux } : { cs: T.at(ms(cur.cs)), cn: cur.cn + morceaux };
  } else if (morceaux) c = { cs: NOW, cn: morceaux };
  return { op: 'set', path: `rate/${uid}`, data: Object.assign(w, d, c, { m: tag }) };
}
function message(to, over = {}) {
  const r = rnd(32);
  return { r, data: Object.assign({ env: B(1024), ak: AK[to], rh: sha(r), at: NOW, exp: T.in(23.5 * H), st: 's' }, over) };
}
async function envoyer(from, to, { mid = idAlea(), over = {}, extraOps = [] } = {}) {
  const m = message(to, over);
  const res = await h.batch(from, [{ op: 'set', path: `mail/${to}/items/${mid}`, data: m.data }, await rateOp(from.uid, `m:${to}/${mid}`), ...extraOps]);
  return Object.assign(res, { mid, r: m.r });
}
/** Message déjà présent (semé) dans la boîte de `to`, envoyé il y a `age` ms. */
async function semerMessage(to, { age = MIN, st = 's', mid = idAlea() } = {}) {
  const r = rnd(32);
  await h.seed(`mail/${to}/items/${mid}`, { env: B(1024), ak: AK[to], rh: sha(r), at: T.ago(age), exp: T.in(23 * H - age), st });
  return { mid, r };
}

async function monde() {
  await h.clear();
  for (const [u, name] of [[A, 'alice'], [Bo, 'bob'], [E, 'eve'], [C, 'carol']]) {
    await h.seed(`users/${u.uid}`, { handle: name, age15: true, createdAt: T.ago(24 * H) });
    await h.seed(`handles/${name}`, { uid: u.uid });
    await h.seed(`keys/${u.uid}`, Object.assign(paquet(), { ikAt: T.ago(24 * H) }));
    await h.seed(`mail/${u.uid}`, { akh: sha(AK[u.uid]), rv: true, rvAt: T.ago(24 * H) });
  }
  for (const k of ['1', '2', '3']) await h.seed(`keys/${Bo.uid}/otpk/${k}`, { pk: B(33, 9) });
  await h.seed(`keys/${Bo.uid}/otpq/1`, { pk: B(1569, 9), sig: B(64, 9) });
}

before(async () => { h = await creerHarnais(); console.log(`# moteur de règles : ${h.mode}`); });
after(async () => { await h.close(); });
beforeEach(monde);

// =====================================================================
describe('Usages légitimes (doivent PASSER)', () => {
  it('L01 inscription : profil + pseudo dans le même lot', async () => {
    await h.clear();
    await ok(h.batch(C, [
      { op: 'set', path: `users/${C.uid}`, data: { handle: 'carol', age15: true, createdAt: NOW } },
      { op: 'set', path: 'handles/carol', data: { uid: C.uid } },
      await rateOp(C.uid, `h:${C.uid}`),
    ]), 'inscription');
  });
  it('L02 publication du paquet de clés', async () => {
    await h.batch(A, [{ op: 'delete', path: `keys/${A.uid}` }]);
    await ok(h.batch(A, [{ op: 'set', path: `keys/${A.uid}`, data: paquet() }, await rateOp(A.uid, `y:${A.uid}`)]), 'publication clés');
  });
  it('L03 rotation de la prékey signée (même identité)', async () => {
    await ok(h.batch(A, [{ op: 'update', path: `keys/${A.uid}`, data: { spk: B(33, 8), spkId: 8, spkSig: B(64, 8) } }, await rateOp(A.uid, `y:${A.uid}`)]), 'rotation spk');
  });
  it('L04 changement de clé d\'identité avec horodatage serveur (alerte contacts)', async () => {
    await ok(h.batch(A, [{ op: 'update', path: `keys/${A.uid}`, data: { ik: B(33, 66), ikAt: NOW } }, await rateOp(A.uid, `y:${A.uid}`)]), 'nouvelle ik');
  });
  it('L05 dépôt de prékeys à usage unique', async () => {
    await ok(h.batch(A, [
      { op: 'set', path: `keys/${A.uid}/otpk/10`, data: { pk: B(33) } },
      { op: 'set', path: `keys/${A.uid}/otpq/10`, data: { pk: B(1569), sig: B(64) } },
    ]), 'dépôt prékeys');
  });
  it('L06 consommation d\'une prékey d\'autrui contre une unité', async () => {
    await ok(h.list(A, `keys/${Bo.uid}/otpk`, { limit: 1 }), 'liste 1 prékey');
    await ko(h.get(A, `keys/${Bo.uid}/otpk/1`), 'lecture unitaire de la prékey d\'autrui (audit X06 : liste à 1 seulement)');
    await ok(h.get(Bo, `keys/${Bo.uid}/otpk/1`), 'lecture de sa propre prékey');
    await ok(h.batch(A, [{ op: 'delete', path: `keys/${Bo.uid}/otpk/1` }, await rateOp(A.uid, `k:${Bo.uid}/1`)]), 'consommation');
  });
  it('L07 réglages de boîte et bascule du statut « lu »', async () => {
    await h.batch(C, [{ op: 'delete', path: `mail/${C.uid}` }]);
    await ok(h.batch(C, [{ op: 'set', path: `mail/${C.uid}`, data: { akh: sha(AK[C.uid]), rv: false, rvAt: NOW } }, await rateOp(C.uid, `a:${C.uid}`)]), 'création boîte');
    await ok(h.batch(C, [{ op: 'update', path: `mail/${C.uid}`, data: { rv: true, rvAt: NOW } }, await rateOp(C.uid, `a:${C.uid}`)]), 'bascule lu');
    await ok(h.batch(C, [{ op: 'update', path: `mail/${C.uid}`, data: { akh: sha(rnd(32)) } }, await rateOp(C.uid, `a:${C.uid}`)]), 'rotation clé d\'accès (blocage)');
  });
  it('L08 envoi d\'un message scellé', async () => { await ok(envoyer(A, Bo.uid), 'envoi'); });
  it('L09 le destinataire liste, lit et ouvre', async () => {
    const m = await envoyer(A, Bo.uid);
    await ok(h.list(Bo, `mail/${Bo.uid}/items`, { limit: 50 }), 'liste');
    await ok(h.get(Bo, `mail/${Bo.uid}/items/${m.mid}`), 'lecture');
    await ok(h.batch(Bo, [{ op: 'update', path: `mail/${Bo.uid}/items/${m.mid}`, data: { st: 'o' } }]), 'ouverture');
  });
  it('L10 l\'expéditeur suit l\'état par capacité (identifiant secret)', async () => {
    const m = await envoyer(A, Bo.uid);
    await ok(h.get(A, `mail/${Bo.uid}/items/${m.mid}`), 'suivi');
  });
  it('L11 retrait dans les 5 min puis décision signée du destinataire', async () => {
    const m = await semerMessage(Bo.uid, { age: 2 * MIN });
    await ok(h.batch(A, [{ op: 'update', path: `mail/${Bo.uid}/items/${m.mid}`, data: { st: 'r', rr: m.r, env: B(0) } }]), 'retrait');
    await ok(h.batch(Bo, [{ op: 'update', path: `mail/${Bo.uid}/items/${m.mid}`, data: { st: 'x', ack: B(64) } }]), 'accusé');
  });
  it('L12 le destinataire supprime son message', async () => {
    const m = await semerMessage(Bo.uid);
    await ok(h.batch(Bo, [{ op: 'delete', path: `mail/${Bo.uid}/items/${m.mid}` }]), 'suppression');
  });
  it('L13 demande de contact d\'un inconnu', async () => {
    const rid = idAlea();
    await ok(h.batch(E, [{ op: 'set', path: `req/${Bo.uid}/items/${rid}`, data: { env: B(1024), at: NOW, exp: T.in(23.5 * H) } }, await rateOp(E.uid, `q:${Bo.uid}/${rid}`)]), 'demande');
    await ok(h.list(Bo, `req/${Bo.uid}/items`, { limit: 20 }), 'liste demandes');
  });
  it('L26 ajout par @pseudo : demande (4 Kio), lecture et suppression par le destinataire, réponse dans la boîte du demandeur', async () => {
    const rid = idAlea();
    await ok(h.get(E, 'handles/bob'), 'recherche du pseudo exact');
    await ok(h.get(E, `keys/${Bo.uid}`), 'clés du destinataire');
    await ok(h.batch(E, [{ op: 'set', path: `req/${Bo.uid}/items/${rid}`, data: { env: B(4096), at: NOW, exp: T.in(23.5 * H) } }, await rateOp(E.uid, `q:${Bo.uid}/${rid}`)]), 'demande');
    await ok(h.get(Bo, `req/${Bo.uid}/items/${rid}`), 'lecture');
    await ok(h.batch(Bo, [{ op: 'delete', path: `req/${Bo.uid}/items/${rid}` }]), 'traitée puis supprimée');
    await ok(envoyer(Bo, E.uid), 'acceptation : message scellé avec la clé d\'accès remise dans la demande');
  });
  it('L14 pièce jointe chiffrée découpée (Firestore)', async () => {
    const bid = idAlea();
    await ok(h.batch(A, [{ op: 'set', path: `blobs/${bid}`, data: { o: A.uid, n: 2, r: [lecteur(Bo.uid, bid)], at: NOW, exp: T.in(23.5 * H) } }, await rateOp(A.uid, `b:${bid}`, 2)]), 'en-tête');
    const ent = await h.raw(`blobs/${bid}`);
    await ok(h.batch(A, [{ op: 'set', path: `blobs/${bid}/c/0`, data: { d: B(262144), at: NOW, exp: ent.exp } }, await rateOp(A.uid, `c:${bid}/0`)]), 'morceau 0');
    await ok(h.get(Bo, `blobs/${bid}/c/0`), 'lecture morceau par le destinataire déclaré');
    await ok(h.get(A, `blobs/${bid}/c/0`), 'lecture morceau par le propriétaire');
    await ok(h.get(A, `blobs/${bid}`), 'en-tête lu par son propriétaire');
  });
  it('L15 partage avec consentement : autorisation puis transfert unique', async () => {
    const gid = idAlea(), mid = idAlea();
    await ok(h.batch(A, [{ op: 'set', path: `grants/${gid}`, data: { a: A.uid, b: Bo.uid, c: C.uid, fp: B(32), sig: B(64), at: NOW, exp: T.in(10 * MIN - 5000), u: false } }, await rateOp(A.uid, `g:${gid}`)]), 'autorisation');
    await h.seed(`grants/${gid}`, { a: A.uid, b: Bo.uid, c: C.uid, fp: B(32), sig: B(64), at: T.ago(MIN), exp: T.in(9 * MIN), u: false });
    await ok(envoyer(Bo, C.uid, { mid, over: { g: gid }, extraOps: [{ op: 'update', path: `grants/${gid}`, data: { u: true, mh: shaTxt(mid) } }] }), 'transfert');
  });
  it('L16 coffre de Cercle : création, contenu immuable, suppression par le créateur (pierre tombale)', async () => {
    const vid = idAlea();
    const m = [A.uid, Bo.uid, C.uid, E.uid, 'dave000001'];
    await ok(h.batch(A, [{ op: 'set', path: `vaults/${vid}`, data: { o: A.uid, m, k: 3, env: B(4096), v: 1, at: NOW } }, await rateOp(A.uid, `v:${vid}`)]), 'création coffre');
    await ko(h.batch(Bo, [{ op: 'update', path: `vaults/${vid}`, data: { env: B(4096, 2), v: 2, at: NOW } }, await rateOp(Bo.uid, `e:${vid}`)]), 'contenu immuable (audit X10)');
    await ok(h.batch(A, [{ op: 'delete', path: `vaults/${vid}` }, { op: 'set', path: `vtomb/${vid}`, data: { at: NOW } }]), 'suppression par le créateur');
  });
  it('L17 signalement', async () => {
    const rid = idAlea();
    await ok(h.batch(Bo, [{ op: 'set', path: `reports/${rid}`, data: { by: Bo.uid, t: E.uid, r: 'harcelement', at: NOW } }, await rateOp(Bo.uid, `r:${rid}`),
      { op: 'set', path: `rcap/${Bo.uid}`, data: { ds: NOW, dn: 1, m: `r:${rid}` } }]), 'signalement (plafond rcap : section appareils)');
  });
  it('L18 compteur : effacement d\'étiquette et nouvelle fenêtre après 10 min', async () => {
    await envoyer(A, Bo.uid);
    await ok(h.batch(A, [{ op: 'update', path: `rate/${A.uid}`, data: { m: '' } }]), 'effacement');
    await h.seed(`rate/${A.uid}`, { ws: T.ago(11 * MIN), n: 60, ds: T.ago(H), dn: 100, m: '' });
    await ok(envoyer(A, Bo.uid), 'nouvelle fenêtre');
  });
  it('L19 changement de pseudo (ancien libéré dans le même lot)', async () => {
    await ok(h.batch(A, [
      { op: 'update', path: `users/${A.uid}`, data: { handle: 'alice_2' } },
      { op: 'set', path: 'handles/alice_2', data: { uid: A.uid } },
      { op: 'delete', path: 'handles/alice' },
      await rateOp(A.uid, `h:${A.uid}`),
    ]), 'changement pseudo');
  });
  it('L21 départ volontaire d\'un Cercle', async () => {
    const vid = idAlea();
    await h.seed(`vaults/${vid}`, { o: A.uid, m: [A.uid, Bo.uid, C.uid, 'dave000001'], k: 3, env: B(4096), v: 3, at: T.ago(H) });
    await ok(h.batch(Bo, [{ op: 'update', path: `vaults/${vid}`, data: { m: [A.uid, C.uid, 'dave000001'] } }, await rateOp(Bo.uid, `e:${vid}`)]), 'départ');
  });
  it('L22 suppression de compte : profil + pseudo + clés + boîte', async () => {
    await ok(h.batch(E, [
      { op: 'delete', path: `users/${E.uid}` }, { op: 'delete', path: 'handles/eve' },
      { op: 'delete', path: `keys/${E.uid}` }, { op: 'delete', path: `mail/${E.uid}` },
    ]), 'suppression de compte');
  });
  it('L23 compteur : 60e unité de la fenêtre encore acceptée', async () => {
    await h.seed(`rate/${A.uid}`, { ws: T.ago(MIN), n: 59, ds: T.ago(H), dn: 100, m: '' });
    await ok(envoyer(A, Bo.uid), '60e unité');
  });
  it('L24 purge sans TTL : le destinataire liste puis supprime par lot ses éléments expirés', async () => {
    const m1 = await semerMessage(Bo.uid, { age: 25 * H }), m2 = await semerMessage(Bo.uid, { age: 26 * H, st: 'o' });
    const rid = idAlea();
    await h.seed(`req/${Bo.uid}/items/${rid}`, { env: B(1024), at: T.ago(25 * H), exp: T.ago(H) });
    await ok(h.list(Bo, `mail/${Bo.uid}/items`, { limit: 200 }), 'liste des expirés');
    await ok(h.list(Bo, `req/${Bo.uid}/items`, { limit: 50 }), 'liste des demandes expirées');
    await ok(h.batch(Bo, [
      { op: 'delete', path: `mail/${Bo.uid}/items/${m1.mid}` },
      { op: 'delete', path: `mail/${Bo.uid}/items/${m2.mid}` },
      { op: 'delete', path: `req/${Bo.uid}/items/${rid}` },
    ]), 'purge de la boîte');
    assert.equal(await h.raw(`mail/${Bo.uid}/items/${m1.mid}`), undefined);
  });
  it('L25 purge sans TTL : l\'expéditeur supprime en-tête + morceaux expirés dans un même lot ; autorisation expirée effacée', async () => {
    const bid = idAlea();
    await h.seed(`blobs/${bid}`, { o: A.uid, n: 2, at: T.ago(25 * H), exp: T.ago(H) });
    await h.seed(`blobs/${bid}/c/0`, { d: B(262144), at: T.ago(25 * H), exp: T.ago(H) });
    await h.seed(`blobs/${bid}/c/1`, { d: B(262144), at: T.ago(25 * H), exp: T.ago(H) });
    await ok(h.batch(A, [
      { op: 'delete', path: `blobs/${bid}/c/0` }, { op: 'delete', path: `blobs/${bid}/c/1` },
      { op: 'delete', path: `blobs/${bid}` },
    ]), 'purge du blob');
    assert.equal(await h.raw(`blobs/${bid}/c/1`), undefined);
    const g1 = idAlea(), g2 = idAlea();
    for (const g of [g1, g2]) await h.seed(`grants/${g}`, { a: A.uid, b: Bo.uid, c: C.uid, fp: B(32), sig: B(64), at: T.ago(H), exp: T.ago(50 * MIN), u: g === g2, ...(g === g2 ? { mh: rnd(32) } : {}) });
    await ok(h.batch(A, [{ op: 'delete', path: `grants/${g1}` }]), 'auteur');
    await ok(h.batch(Bo, [{ op: 'delete', path: `grants/${g2}` }]), 'bénéficiaire');
  });
  it('L20 (option Blaze) Storage : dépôt et lecture d\'un morceau', async () => {
    const p = `blobs/${idAlea()}/0`;
    await ok(h.upload(A, p, { size: 262144, metadata: { o: A.uid } }), 'dépôt');
    await ok(h.download(Bo, p), 'lecture');
  });
});

// =====================================================================
describe('Attaques : comptes et identité (doivent ÉCHOUER)', () => {
  it('A01 visiteur non connecté lit des clés publiques', async () => { await ko(h.get(null, `keys/${A.uid}`), 'A01'); });
  it('A02 compte à e-mail non vérifié publie des clés', async () => {
    await h.seed(`users/${NONVERIF.uid}`, { handle: 'nv', age15: true, createdAt: T.ago(H) });
    await ko(h.batch(NONVERIF, [{ op: 'set', path: `keys/${NONVERIF.uid}`, data: paquet() }]), 'A02');
  });
  it('A03 compte anonyme / téléphone écrit ou lit', async () => {
    await ko(h.get(ANON, `keys/${A.uid}`), 'A03 anonyme');
    await ko(h.get(TEL, `keys/${A.uid}`), 'A03 téléphone');
  });
  it('A04 énumérer tous les pseudos', async () => { await ko(h.list(E, 'handles', { limit: 10 }), 'A04'); });
  it('A05 énumérer tous les utilisateurs (clés, boîtes, profils)', async () => {
    await ko(h.list(E, 'keys', { limit: 10 }), 'A05 keys');
    await ko(h.list(E, 'mail', { limit: 10 }), 'A05 mail');
    await ko(h.list(E, 'users', { limit: 10 }), 'A05 users');
  });
  it('A06 lire le profil privé d\'autrui', async () => { await ko(h.get(E, `users/${A.uid}`), 'A06'); });
  it('A07 voler un pseudo déjà pris', async () => {
    await ko(h.batch(E, [
      { op: 'update', path: `users/${E.uid}`, data: { handle: 'alice' } },
      { op: 'set', path: 'handles/alice', data: { uid: E.uid } },
      { op: 'delete', path: 'handles/eve' },
      await rateOp(E.uid, `h:${E.uid}`),
    ]), 'A07');
  });
  it('A08 supprimer le pseudo d\'autrui pour le libérer', async () => { await ko(h.batch(E, [{ op: 'delete', path: 'handles/alice' }]), 'A08'); });
  it('A09 thésauriser des pseudos (garder l\'ancien)', async () => {
    await ko(h.batch(E, [
      { op: 'update', path: `users/${E.uid}`, data: { handle: 'eve_bis' } },
      { op: 'set', path: 'handles/eve_bis', data: { uid: E.uid } },
      await rateOp(E.uid, `h:${E.uid}`),
    ]), 'A09');
    await ko(h.batch(E, [{ op: 'set', path: 'handles/squat_1', data: { uid: E.uid } }]), 'A09 sans profil');
  });
  it('A10 pseudo invalide / injection de chemin', async () => {
    for (const bad of ['Alice', 'a', 'x'.repeat(21), 'ad..min', 'a%2Fb', 'admin ']) {
      await ko(h.batch(E, [
        { op: 'update', path: `users/${E.uid}`, data: { handle: bad } },
        { op: 'set', path: `handles/${encodeURIComponent(bad)}`, data: { uid: E.uid } },
        { op: 'delete', path: 'handles/eve' },
        await rateOp(E.uid, `h:${E.uid}`),
      ]), `A10 « ${bad} »`);
    }
  });
  it('A11 inscription sans déclaration 15 ans et plus', async () => {
    await h.clear();
    await ko(h.batch(C, [
      { op: 'set', path: `users/${C.uid}`, data: { handle: 'carol', age15: false, createdAt: NOW } },
      { op: 'set', path: 'handles/carol', data: { uid: C.uid } },
      await rateOp(C.uid, `h:${C.uid}`),
    ]), 'A11');
  });
  it('A12 substitution de clé : écraser le paquet d\'autrui', async () => {
    await ko(h.batch(E, [{ op: 'set', path: `keys/${A.uid}`, data: paquet({ ik: B(33, 66) }) }, await rateOp(E.uid, `y:${A.uid}`)]), 'A12 set');
    await ko(h.batch(E, [{ op: 'update', path: `keys/${A.uid}`, data: { ik: B(33, 66), ikAt: NOW } }, await rateOp(E.uid, `y:${A.uid}`)]), 'A12 update');
    await ko(h.batch(E, [{ op: 'delete', path: `keys/${A.uid}` }]), 'A12 delete');
  });
  it('A13 changer de clé d\'identité en silence (sans ikAt serveur)', async () => {
    await ko(h.batch(A, [{ op: 'update', path: `keys/${A.uid}`, data: { ik: B(33, 66) } }, await rateOp(A.uid, `y:${A.uid}`)]), 'A13 sans ikAt');
    await ko(h.batch(A, [{ op: 'update', path: `keys/${A.uid}`, data: { ik: B(33, 66), ikAt: T.ago(30 * 24 * H) } }, await rateOp(A.uid, `y:${A.uid}`)]), 'A13 ikAt antidaté');
  });
  it('A14 clés mal formées (taille, type, champ en trop)', async () => {
    await h.batch(A, [{ op: 'delete', path: `keys/${A.uid}` }]);
    await ko(h.batch(A, [{ op: 'set', path: `keys/${A.uid}`, data: paquet({ ik: B(32) }) }, await rateOp(A.uid, `y:${A.uid}`)]), 'A14 taille');
    await ko(h.batch(A, [{ op: 'set', path: `keys/${A.uid}`, data: paquet({ ik: 'AAAA' }) }, await rateOp(A.uid, `y:${A.uid}`)]), 'A14 type');
    await ko(h.batch(A, [{ op: 'set', path: `keys/${A.uid}`, data: paquet({ admin: true }) }, await rateOp(A.uid, `y:${A.uid}`)]), 'A14 champ');
    await ko(h.batch(A, [{ op: 'set', path: `keys/${A.uid}`, data: paquet({ reg: 1.5 }) }, await rateOp(A.uid, `y:${A.uid}`)]), 'A14 flottant');
  });
  it('A15 vider les prékeys d\'autrui (sans unité ou 2 pour 1 unité)', async () => {
    await ko(h.batch(E, [{ op: 'delete', path: `keys/${Bo.uid}/otpk/1` }]), 'A15 sans unité');
    await ko(h.batch(E, [
      { op: 'delete', path: `keys/${Bo.uid}/otpk/1` }, { op: 'delete', path: `keys/${Bo.uid}/otpk/2` },
      await rateOp(E.uid, `k:${Bo.uid}/1`),
    ]), 'A15 amplification');
  });
  it('A16 injecter une prékey piégée chez autrui', async () => {
    await ko(h.batch(E, [{ op: 'set', path: `keys/${Bo.uid}/otpk/99`, data: { pk: B(33, 6) } }]), 'A16');
  });
  it('A17 aspirer toutes les prékeys d\'un coup', async () => {
    await ko(h.list(E, `keys/${Bo.uid}/otpk`, { limit: 50 }), 'A17 limite 50');
    await ko(h.list(E, `keys/${Bo.uid}/otpk`), 'A17 sans limite');
  });
});

// =====================================================================
describe('Attaques : messagerie (doivent ÉCHOUER)', () => {
  it('A18 lire la boîte de quelqu\'un d\'autre', async () => {
    await semerMessage(Bo.uid);
    await ko(h.list(E, `mail/${Bo.uid}/items`, { limit: 10 }), 'A18');
  });
  it('A19 aspirer sa boîte sans limite (requête non bornée)', async () => { await ko(h.list(Bo, `mail/${Bo.uid}/items`), 'A19'); });
  it('A20 écrire chez quelqu\'un sans sa clé d\'accès (inconnu ou bloqué)', async () => {
    await ko(envoyer(E, Bo.uid, { over: { ak: rnd(32) } }), 'A20 clé fausse');
    await ko(envoyer(E, Bo.uid, { over: { ak: AK[E.uid] } }), 'A20 clé d\'une autre boîte');
  });
  it('A21 usurper un expéditeur / dépenser le quota d\'un autre', async () => {
    await ko(envoyer(E, Bo.uid, { over: { from: A.uid } }), 'A21 champ from');
    const mid = idAlea(); const m = message(Bo.uid);
    await ko(h.batch(E, [{ op: 'set', path: `mail/${Bo.uid}/items/${mid}`, data: m.data }, { op: 'set', path: `rate/${A.uid}`, data: { ws: NOW, n: 1, ds: NOW, dn: 1, m: `m:${Bo.uid}/${mid}` } }]), 'A21 quota d\'Alice');
  });
  it('A22 horodatage truqué (horloge du client)', async () => {
    await ko(envoyer(A, Bo.uid, { over: { at: T.ago(10 * MIN) } }), 'A22 passé');
    await ko(envoyer(A, Bo.uid, { over: { at: T.in(10 * MIN) } }), 'A22 futur');
  });
  it('A23 expiration au-delà de 24 h (garder le message)', async () => {
    await ko(envoyer(A, Bo.uid, { over: { exp: T.in(365 * 24 * H) } }), 'A23 un an');
    await ko(envoyer(A, Bo.uid, { over: { exp: null } }), 'A23 sans TTL');
    await ko(envoyer(A, Bo.uid, { over: { exp: T.in(H) } }), 'A23 trop court (hors protocole)');
  });
  it('A24 taille non remplie ou géante', async () => {
    await ko(envoyer(A, Bo.uid, { over: { env: B(1000) } }), 'A24 1000 o');
    await ko(envoyer(A, Bo.uid, { over: { env: B(131072) } }), 'A24 128 Kio');
  });
  it('A25 types incorrects', async () => {
    await ko(envoyer(A, Bo.uid, { over: { env: 'bonjour en clair' } }), 'A25 env texte');
    await ko(envoyer(A, Bo.uid, { over: { st: 'o' } }), 'A25 déjà ouvert');
    await ko(envoyer(A, Bo.uid, { over: { rh: 'abc' } }), 'A25 rh texte');
  });
  it('A26 modifier le contenu d\'un message d\'autrui', async () => {
    const m = await semerMessage(Bo.uid);
    await ko(h.batch(E, [{ op: 'update', path: `mail/${Bo.uid}/items/${m.mid}`, data: { env: B(1024, 1) } }]), 'A26 tiers');
    await ko(h.batch(Bo, [{ op: 'update', path: `mail/${Bo.uid}/items/${m.mid}`, data: { env: B(1024, 1) } }]), 'A26 destinataire');
    await ko(h.batch(E, [{ op: 'set', path: `mail/${Bo.uid}/items/${m.mid}`, data: message(Bo.uid).data }, await rateOp(E.uid, `m:${Bo.uid}/${m.mid}`)]), 'A26 écrasement');
  });
  it('A27 effacer le message d\'autrui', async () => {
    const m = await semerMessage(Bo.uid);
    await ko(h.batch(E, [{ op: 'delete', path: `mail/${Bo.uid}/items/${m.mid}` }]), 'A27');
  });
  it('A28 retirer après 5 minutes', async () => {
    const m = await semerMessage(Bo.uid, { age: 6 * MIN });
    await ko(h.batch(A, [{ op: 'update', path: `mail/${Bo.uid}/items/${m.mid}`, data: { st: 'r', rr: m.r, env: B(0) } }]), 'A28');
  });
  it('A29 retirer un message déjà ouvert', async () => {
    const m = await semerMessage(Bo.uid, { st: 'o' });
    await ko(h.batch(A, [{ op: 'update', path: `mail/${Bo.uid}/items/${m.mid}`, data: { st: 'r', rr: m.r, env: B(0) } }]), 'A29');
  });
  it('A30 retirer sans connaître le secret de retrait (tiers)', async () => {
    const m = await semerMessage(Bo.uid);
    await ko(h.batch(E, [{ op: 'update', path: `mail/${Bo.uid}/items/${m.mid}`, data: { st: 'r', rr: rnd(32), env: B(0) } }]), 'A30');
  });
  it('A31 retrait quand le « lu » est masqué (chez le destinataire ou l\'expéditeur)', async () => {
    let m = await semerMessage(Bo.uid);
    await h.seed(`mail/${Bo.uid}`, { akh: sha(AK[Bo.uid]), rv: false, rvAt: T.ago(24 * H) });
    await ko(h.batch(A, [{ op: 'update', path: `mail/${Bo.uid}/items/${m.mid}`, data: { st: 'r', rr: m.r, env: B(0) } }]), 'A31 destinataire masque');
    await monde(); m = await semerMessage(Bo.uid);
    await h.seed(`mail/${A.uid}`, { akh: sha(AK[A.uid]), rv: false, rvAt: T.ago(24 * H) });
    await ko(h.batch(A, [{ op: 'update', path: `mail/${Bo.uid}/items/${m.mid}`, data: { st: 'r', rr: m.r, env: B(0) } }]), 'A31 expéditeur masque');
  });
  it('A32 réactiver le « lu » juste avant de retirer', async () => {
    const m = await semerMessage(Bo.uid, { age: 2 * MIN });
    await h.seed(`mail/${A.uid}`, { akh: sha(AK[A.uid]), rv: false, rvAt: T.ago(24 * H) });
    await ok(h.batch(A, [{ op: 'update', path: `mail/${A.uid}`, data: { rv: true, rvAt: NOW } }, await rateOp(A.uid, `a:${A.uid}`)]), 'bascule');
    await ko(h.batch(A, [{ op: 'update', path: `mail/${Bo.uid}/items/${m.mid}`, data: { st: 'r', rr: m.r, env: B(0) } }]), 'A32');
    await ko(h.batch(A, [{ op: 'update', path: `mail/${A.uid}`, data: { rv: false, rvAt: T.ago(48 * H) } }, await rateOp(A.uid, `a:${A.uid}`)]), 'A32 rvAt antidaté');
  });
  it('A33 lire un message expiré (TTL pas encore passé)', async () => {
    const m = await semerMessage(Bo.uid, { age: 25 * H });
    await ko(h.get(A, `mail/${Bo.uid}/items/${m.mid}`), 'A33 expéditeur');
    await ko(h.get(Bo, `mail/${Bo.uid}/items/${m.mid}`), 'A33 destinataire');
  });
  it('A34 restaurer un message retiré ou refuser sans signature', async () => {
    const m = await semerMessage(Bo.uid, { st: 'r' });
    await ko(h.batch(Bo, [{ op: 'update', path: `mail/${Bo.uid}/items/${m.mid}`, data: { st: 's' } }]), 'A34 restauration');
    await ko(h.batch(Bo, [{ op: 'update', path: `mail/${Bo.uid}/items/${m.mid}`, data: { st: 'n' } }]), 'A34 sans signature');
    await ko(h.batch(E, [{ op: 'update', path: `mail/${Bo.uid}/items/${m.mid}`, data: { st: 'x', ack: B(64) } }]), 'A34 accusé par un tiers');
  });
  it('A35 inondation : 61e envoi dans la fenêtre de 10 min', async () => {
    await h.seed(`rate/${E.uid}`, { ws: T.ago(MIN), n: 60, ds: T.ago(H), dn: 100, m: '' });
    await ko(envoyer(E, Bo.uid, { over: { ak: AK[Bo.uid] } }), 'A35');
  });
  it('A36 amplification : 2 messages pour 1 unité dans le même lot', async () => {
    const m1 = idAlea(), m2 = idAlea();
    await ko(h.batch(A, [
      { op: 'set', path: `mail/${Bo.uid}/items/${m1}`, data: message(Bo.uid).data },
      { op: 'set', path: `mail/${Bo.uid}/items/${m2}`, data: message(Bo.uid).data },
      await rateOp(A.uid, `m:${Bo.uid}/${m1}`),
    ]), 'A36');
  });
  it('A37 remettre son compteur à zéro', async () => {
    await h.seed(`rate/${E.uid}`, { ws: T.ago(MIN), n: 60, ds: T.ago(H), dn: 100, m: '' });
    await ko(h.batch(E, [{ op: 'delete', path: `rate/${E.uid}` }]), 'A37 suppression');
    await ko(h.batch(E, [{ op: 'set', path: `rate/${E.uid}`, data: { ws: NOW, n: 1, ds: NOW, dn: 1, m: '' } }]), 'A37 nouvelle fenêtre anticipée');
    await ko(h.batch(E, [{ op: 'update', path: `rate/${E.uid}`, data: { n: 0 } }]), 'A37 décrément');
    await ko(h.batch(E, [{ op: 'update', path: `rate/${E.uid}`, data: { ws: T.ago(20 * MIN) } }]), 'A37 fenêtre antidatée');
    await ko(h.batch(E, [{ op: 'update', path: `rate/${E.uid}`, data: { n: -100, m: 'x' } }]), 'A37 négatif');
  });
  it('A38 demandes de contact abusives (géante, à soi, sans unité)', async () => {
    const rid = idAlea();
    await ko(h.batch(E, [{ op: 'set', path: `req/${Bo.uid}/items/${rid}`, data: { env: B(65536), at: NOW, exp: T.in(23.5 * H) } }, await rateOp(E.uid, `q:${Bo.uid}/${rid}`)]), 'A38 géante');
    await ko(h.batch(E, [{ op: 'set', path: `req/${Bo.uid}/items/${rid}`, data: { env: B(1024), at: NOW, exp: T.in(23.5 * H) } }]), 'A38 sans unité');
    await ko(h.get(E, `req/${Bo.uid}/items/${rid}`), 'A38 relire');
  });
  it('A39 identifiant devinable ou injection dans l\'identifiant', async () => {
    for (const bad of ['1', 'message', 'a'.repeat(41), 'abc..def.ghi.jkl.mnopqrst', 'aaaaaaaaaaaaaaaaaaaaa%2F']) {
      await ko(envoyer(A, Bo.uid, { mid: bad }), `A39 « ${bad} »`);
    }
  });
});

// =====================================================================
describe('Attaques : pièces jointes (doivent ÉCHOUER)', () => {
  async function blob(owner = A, age = 0) {
    const bid = idAlea();
    await h.seed(`blobs/${bid}`, { o: owner.uid, n: 2, r: [lecteur(Bo.uid, bid)], at: T.ago(age), exp: T.in(23 * H - age) });
    return bid;
  }
  it('A40 lire un morceau expiré', async () => {
    const bid = await blob(A, 25 * H);
    await h.seed(`blobs/${bid}/c/0`, { d: B(262144), at: T.ago(25 * H), exp: T.ago(2 * H) });
    await ko(h.get(Bo, `blobs/${bid}/c/0`), 'A40 morceau');
    await ko(h.get(Bo, `blobs/${bid}`), 'A40 en-tête');
  });
  it('A41 morceau géant ou de taille non standard', async () => {
    const bid = await blob(); const ent = await h.raw(`blobs/${bid}`);
    await ko(h.batch(A, [{ op: 'set', path: `blobs/${bid}/c/0`, data: { d: B(300000), at: NOW, exp: ent.exp } }, await rateOp(A.uid, `c:${bid}/0`)]), 'A41 300 ko');
    await ko(h.batch(A, [{ op: 'set', path: `blobs/${bid}/c/0`, data: { d: B(1000), at: NOW, exp: ent.exp } }, await rateOp(A.uid, `c:${bid}/0`)]), 'A41 1 ko');
    await ko(h.batch(A, [{ op: 'set', path: `blobs/${idAlea()}`, data: { o: A.uid, n: 5000, r: [lecteur(Bo.uid, 'x')], at: NOW, exp: T.in(23.5 * H) } }, await rateOp(A.uid, 'b:x')]), 'A41 en-tête 5000 morceaux');
  });
  it('A42 écrire un morceau dans la pièce jointe d\'autrui', async () => {
    const bid = await blob(A); const ent = await h.raw(`blobs/${bid}`);
    await ko(h.batch(E, [{ op: 'set', path: `blobs/${bid}/c/1`, data: { d: B(262144), at: NOW, exp: ent.exp } }, await rateOp(E.uid, `c:${bid}/1`)]), 'A42');
  });
  it('A43 morceau hors limites (i ≥ n)', async () => {
    const bid = await blob(A); const ent = await h.raw(`blobs/${bid}`);
    await ko(h.batch(A, [{ op: 'set', path: `blobs/${bid}/c/7`, data: { d: B(262144), at: NOW, exp: ent.exp } }, await rateOp(A.uid, `c:${bid}/7`)]), 'A43');
  });
  it('A44 réécrire un morceau existant (substitution)', async () => {
    const bid = await blob(A); const ent = await h.raw(`blobs/${bid}`);
    await h.seed(`blobs/${bid}/c/0`, { d: B(262144), at: T.ago(MIN), exp: ent.exp });
    await ko(h.batch(A, [{ op: 'set', path: `blobs/${bid}/c/0`, data: { d: B(262144, 1), at: NOW, exp: ent.exp } }, await rateOp(A.uid, `c:${bid}/0`)]), 'A44');
  });
});

// =====================================================================
describe('Attaques : partage avec consentement (doivent ÉCHOUER)', () => {
  async function grant(over = {}) {
    const gid = idAlea();
    await h.seed(`grants/${gid}`, Object.assign({ a: A.uid, b: Bo.uid, c: C.uid, fp: B(32), sig: B(64), at: T.ago(MIN), exp: T.in(9 * MIN), u: false }, over));
    return gid;
  }
  const transfert = (from, to, gid, mid = idAlea()) => envoyer(from, to, { mid, over: { g: gid }, extraOps: [{ op: 'update', path: `grants/${gid}`, data: { u: true, mh: shaTxt(mid) } }] });
  it('A45 rejouer une autorisation déjà utilisée', async () => {
    const gid = await grant({ u: true, mh: rnd(32) });
    await ko(transfert(Bo, C.uid, gid), 'A45');
    await ko(h.batch(Bo, [{ op: 'update', path: `grants/${gid}`, data: { u: true, mh: rnd(32) } }]), 'A45 reconsommer');
  });
  it('A46 élargir une autorisation (autre destinataire, autre contenu, plus long)', async () => {
    const gid = await grant();
    await ko(h.batch(Bo, [{ op: 'update', path: `grants/${gid}`, data: { c: E.uid } }]), 'A46 destinataire');
    await ko(h.batch(Bo, [{ op: 'update', path: `grants/${gid}`, data: { fp: B(32, 1) } }]), 'A46 empreinte');
    await ko(h.batch(Bo, [{ op: 'update', path: `grants/${gid}`, data: { exp: T.in(30 * 24 * H) } }]), 'A46 durée');
    await ko(transfert(Bo, E.uid, gid), 'A46 transfert vers un autre');
    await ko(h.batch(Bo, [{ op: 'update', path: `grants/${gid}`, data: { u: true, mh: rnd(32), c: E.uid, exp: T.in(30 * 24 * H) } }]), 'A46 élargir en consommant');
  });
  it('A47 utiliser l\'autorisation destinée à un autre', async () => {
    const gid = await grant();
    await ko(transfert(E, C.uid, gid), 'A47');
  });
  it('A48 autorisation expirée (> 10 min)', async () => {
    const gid = await grant({ at: T.ago(11 * MIN), exp: T.ago(MIN) });
    await ko(transfert(Bo, C.uid, gid), 'A48');
  });
  it('A49 transfert marqué sans consommer l\'autorisation', async () => {
    const gid = await grant();
    await ko(envoyer(Bo, C.uid, { over: { g: gid } }), 'A49');
  });
  it('A50 forger une autorisation au nom de l\'auteur', async () => {
    const gid = idAlea();
    await ko(h.batch(E, [{ op: 'set', path: `grants/${gid}`, data: { a: A.uid, b: E.uid, c: C.uid, fp: B(32), sig: B(64), at: NOW, exp: T.in(10 * MIN), u: false } }, await rateOp(E.uid, `g:${gid}`)]), 'A50');
  });
  it('A51 lire l\'autorisation d\'autrui', async () => {
    const gid = await grant();
    await ko(h.get(E, `grants/${gid}`), 'A51');
    await ko(h.list(E, 'grants', { limit: 10 }), 'A51 liste');
  });
});

// =====================================================================
describe('Attaques : coffres, signalements, Storage (doivent ÉCHOUER)', () => {
  async function coffre() {
    const vid = idAlea();
    await h.seed(`vaults/${vid}`, { m: [A.uid, Bo.uid, C.uid], k: 2, env: B(4096), v: 3, at: T.ago(H) });
    return vid;
  }
  it('A52 lire le coffre d\'un Cercle dont on n\'est pas membre', async () => { await ko(h.get(E, `vaults/${await coffre()}`), 'A52'); });
  it('A53 s\'ajouter soi-même à un Cercle', async () => {
    const vid = await coffre();
    await ko(h.batch(E, [{ op: 'update', path: `vaults/${vid}`, data: { m: [A.uid, Bo.uid, C.uid, E.uid], v: 4, at: NOW } }, await rateOp(E.uid, `e:${vid}`)]), 'A53');
  });
  it('A54 retour arrière de version / seuil abaissé à 1', async () => {
    const vid = await coffre();
    await ko(h.batch(A, [{ op: 'update', path: `vaults/${vid}`, data: { env: B(4096, 9), v: 2, at: NOW } }, await rateOp(A.uid, `e:${vid}`)]), 'A54 version');
    await ko(h.batch(A, [{ op: 'update', path: `vaults/${vid}`, data: { k: 1, v: 4, at: NOW } }, await rateOp(A.uid, `e:${vid}`)]), 'A54 seuil 1');
  });
  it('A55 lire les signalements', async () => {
    await h.seed('reports/rrrrrrrrrrrrrrrrrrrrrr', { by: Bo.uid, t: E.uid, r: 'spam', at: T.ago(H) });
    await ko(h.get(E, 'reports/rrrrrrrrrrrrrrrrrrrrrr'), 'A55 get');
    await ko(h.list(E, 'reports', { limit: 5 }), 'A55 liste');
  });
  it('A56 signaler au nom d\'un autre', async () => {
    const rid = idAlea();
    await ko(h.batch(E, [{ op: 'set', path: `reports/${rid}`, data: { by: A.uid, t: Bo.uid, r: 'spam', at: NOW } }, await rateOp(E.uid, `r:${rid}`)]), 'A56');
  });
  it('A57 Storage : lire un objet expiré', async (t) => {
    const p = `blobs/${idAlea()}/0`;
    try { await h.seedObject(p, { size: 262144, metadata: { o: A.uid }, timeCreated: T.ago(25 * H) }); }
    catch (e) { if (String(e.message).startsWith('SKIP_EMULATEUR')) return t.skip('horodatage non simulable dans l\'émulateur'); throw e; }
    await ko(h.download(Bo, p), 'A57');
  });
  it('A58 Storage : dépôt géant, mauvais type, écrasement, non vérifié, propriétaire usurpé', async () => {
    const p = `blobs/${idAlea()}/0`;
    await ko(h.upload(A, p, { size: 50 * 1024 * 1024, metadata: { o: A.uid } }), 'A58 géant');
    await ko(h.upload(A, p, { size: 262144, contentType: 'image/jpeg', metadata: { o: A.uid } }), 'A58 jpeg en clair');
    await ko(h.upload(NONVERIF, p, { size: 262144, metadata: { o: NONVERIF.uid } }), 'A58 non vérifié');
    await ko(h.upload(E, p, { size: 262144, metadata: { o: A.uid } }), 'A58 propriétaire usurpé');
    await ok(h.upload(A, p, { size: 262144, metadata: { o: A.uid } }), 'dépôt légitime');
    await ko(h.upload(A, p, { size: 262144, metadata: { o: A.uid } }), 'A58 écrasement');
  });
});

// =====================================================================
describe('Attaques trouvées par revue manuelle des règles v1 (doivent ÉCHOUER)', () => {
  it('A59 requête de groupe de collections (toutes les boîtes / toutes les prékeys)', async () => {
    await semerMessage(Bo.uid);
    await ko(h.listGroup(E, 'items', { limit: 10 }), 'A59 items');
    await ko(h.listGroup(E, 'otpk', { limit: 10 }), 'A59 otpk');
  });
  it('A60 thésauriser des pseudos en supprimant puis recréant son profil', async () => {
    await ko(h.batch(E, [{ op: 'delete', path: `users/${E.uid}` }]), 'A60 suppression sans libérer le pseudo');
  });
  it('A61 ajouter un morceau après l\'expiration de la pièce jointe', async () => {
    const bid = idAlea();
    await h.seed(`blobs/${bid}`, { o: A.uid, n: 2, at: T.ago(25 * H), exp: T.ago(H) });
    const ent = await h.raw(`blobs/${bid}`);
    await ko(h.batch(A, [{ op: 'set', path: `blobs/${bid}/c/0`, data: { d: B(262144), at: NOW, exp: ent.exp } }, await rateOp(A.uid, `c:${bid}/0`)]), 'A61');
  });
  it('A62 lire les réglages de boîte d\'autrui (statut « lu », date de bascule)', async () => {
    await ko(h.get(E, `mail/${Bo.uid}`), 'A62');
  });
  it('A63 marquer « ouvert » alors que le statut « lu » est masqué (fuite vers l\'expéditeur)', async () => {
    const m = await semerMessage(Bo.uid);
    await h.seed(`mail/${Bo.uid}`, { akh: sha(AK[Bo.uid]), rv: false, rvAt: T.ago(24 * H) });
    await ko(h.batch(Bo, [{ op: 'update', path: `mail/${Bo.uid}/items/${m.mid}`, data: { st: 'o' } }]), 'A63');
  });
  it('A64 membre malveillant : exclure les autres, ajouter des complices, changer le seuil', async () => {
    const vid = idAlea();
    await h.seed(`vaults/${vid}`, { m: [A.uid, Bo.uid, C.uid, 'dave000001', 'fred000001'], k: 3, env: B(4096), v: 3, at: T.ago(H) });
    await ko(h.batch(A, [{ op: 'update', path: `vaults/${vid}`, data: { m: [A.uid, E.uid, 'sybil00001'], v: 4, at: NOW } }, await rateOp(A.uid, `e:${vid}`)]), 'A64 exclusion');
    await ko(h.batch(A, [{ op: 'update', path: `vaults/${vid}`, data: { k: 2, v: 4, at: NOW } }, await rateOp(A.uid, `e:${vid}`)]), 'A64 seuil');
  });
  it('A65 épuiser le quota journalier du projet Spark (601e unité en 24 h)', async () => {
    await h.seed(`rate/${E.uid}`, { ws: T.ago(11 * MIN), n: 60, ds: T.ago(5 * H), dn: 600, m: '' });
    await ko(envoyer(E, Bo.uid, { over: { ak: AK[Bo.uid] } }), 'A65');
  });
  it('A66 étiquette géante dans le compteur (gonfler le stockage)', async () => {
    await ko(h.batch(E, [{ op: 'set', path: `rate/${E.uid}`, data: { ws: NOW, n: 1, ds: NOW, dn: 1, m: 'x'.repeat(500000) } }]), 'A66');
  });
  it('A67 libérer son pseudo en le gardant dans son profil (pseudo fantôme)', async () => {
    await ko(h.batch(E, [{ op: 'delete', path: 'handles/eve' }]), 'A67');
  });
  it('A68 marquer « ouvert » un message d\'autrui', async () => {
    const m = await semerMessage(Bo.uid);
    await ko(h.batch(E, [{ op: 'update', path: `mail/${Bo.uid}/items/${m.mid}`, data: { st: 'o' } }]), 'A68');
  });
});

// =====================================================================
describe('Attaques du 3e tour (contre les règles v2, doivent ÉCHOUER)', () => {
  it('A69 rejouer le secret de retrait d\'un message sur un autre', async () => {
    const m1 = await semerMessage(Bo.uid), m2 = await semerMessage(Bo.uid);
    await ko(h.batch(A, [{ op: 'update', path: `mail/${Bo.uid}/items/${m2.mid}`, data: { st: 'r', rr: m1.r, env: B(0) } }]), 'A69');
  });
  it('A70 retrait qui garde le contenu sur le serveur', async () => {
    const m = await semerMessage(Bo.uid);
    await ko(h.batch(A, [{ op: 'update', path: `mail/${Bo.uid}/items/${m.mid}`, data: { st: 'r', rr: m.r } }]), 'A70');
  });
  it('A71 activer le « lu » sans horodatage serveur (rvAt figé)', async () => {
    await h.seed(`mail/${A.uid}`, { akh: sha(AK[A.uid]), rv: false, rvAt: T.ago(48 * H) });
    await ko(h.batch(A, [{ op: 'update', path: `mail/${A.uid}`, data: { rv: true } }]), 'A71');
  });
  it('A72 consommer l\'autorisation d\'autrui pour la « brûler »', async () => {
    const gid = idAlea();
    await h.seed(`grants/${gid}`, { a: A.uid, b: Bo.uid, c: C.uid, fp: B(32), sig: B(64), at: T.ago(MIN), exp: T.in(9 * MIN), u: false });
    await ko(h.batch(E, [{ op: 'update', path: `grants/${gid}`, data: { u: true, mh: rnd(32) } }]), 'A72');
  });
  it('A73 l\'expéditeur restaure un message retiré', async () => {
    const m = await semerMessage(Bo.uid, { st: 'r' });
    await ko(h.batch(A, [{ op: 'update', path: `mail/${Bo.uid}/items/${m.mid}`, data: { st: 's', env: B(1024) } }]), 'A73');
  });
  it('A74 compte non vérifié qui connaît l\'identifiant d\'un message', async () => {
    const m = await semerMessage(Bo.uid);
    await ko(h.get(NONVERIF, `mail/${Bo.uid}/items/${m.mid}`), 'A74');
  });
  it('A75 changer de pseudo sans libérer l\'ancien en le faisant pointer ailleurs', async () => {
    await ko(h.batch(E, [
      { op: 'update', path: `users/${E.uid}`, data: { handle: 'eve_2' } },
      { op: 'set', path: 'handles/eve_2', data: { uid: E.uid } },
    ]), 'A75');
  });
  it('A76 créer un deuxième compteur pour doubler son quota', async () => {
    const mid = idAlea();
    await h.seed(`rate/${E.uid}`, { ws: T.ago(MIN), n: 60, ds: T.ago(H), dn: 100, m: '' });
    await ko(h.batch(E, [
      { op: 'set', path: `mail/${Bo.uid}/items/${mid}`, data: message(Bo.uid).data },
      { op: 'set', path: `rate/${E.uid}x`, data: { ws: NOW, n: 1, ds: NOW, dn: 1, m: `m:${Bo.uid}/${mid}` } },
    ]), 'A76');
  });
  it('A77 Cercle : un membre change le seuil en partant', async () => {
    const vid = idAlea();
    await h.seed(`vaults/${vid}`, { m: [A.uid, Bo.uid, C.uid, 'dave000001'], k: 3, env: B(4096), v: 3, at: T.ago(H) });
    await ko(h.batch(Bo, [{ op: 'update', path: `vaults/${vid}`, data: { m: [A.uid, C.uid, 'dave000001'], k: 2 } }]), 'A77');
    await ko(h.batch(Bo, [{ op: 'update', path: `vaults/${vid}`, data: { m: [A.uid, 'dave000001'] } }]), 'A77 exclure en partant');
  });
  it('A78 purger (supprimer) les pièces jointes d\'autrui', async () => {
    const bid = idAlea();
    await h.seed(`blobs/${bid}`, { o: A.uid, n: 1, at: T.ago(25 * H), exp: T.ago(H) });
    await h.seed(`blobs/${bid}/c/0`, { d: B(262144), at: T.ago(25 * H), exp: T.ago(H) });
    await ko(h.batch(E, [{ op: 'delete', path: `blobs/${bid}` }]), 'A78 en-tête');
    await ko(h.batch(E, [{ op: 'delete', path: `blobs/${bid}/c/0` }]), 'A78 morceau');
    await ko(h.batch(Bo, [{ op: 'delete', path: `blobs/${bid}/c/0` }, { op: 'delete', path: `blobs/${bid}` }]), 'A78 destinataire');
  });
  it('A79 purger l\'autorisation ou la boîte d\'autrui', async () => {
    const gid = idAlea();
    await h.seed(`grants/${gid}`, { a: A.uid, b: Bo.uid, c: C.uid, fp: B(32), sig: B(64), at: T.ago(H), exp: T.ago(50 * MIN), u: false });
    await ko(h.batch(E, [{ op: 'delete', path: `grants/${gid}` }]), 'A79 tiers');
    await ko(h.batch(C, [{ op: 'delete', path: `grants/${gid}` }]), 'A79 destinataire final');
    const m = await semerMessage(Bo.uid, { age: 25 * H });
    await ko(h.batch(A, [{ op: 'delete', path: `mail/${Bo.uid}/items/${m.mid}` }]), 'A79 boîte d\'autrui');
    const rid = idAlea();
    await h.seed(`req/${Bo.uid}/items/${rid}`, { env: B(1024), at: T.ago(25 * H), exp: T.ago(H) });
    await ko(h.batch(E, [{ op: 'delete', path: `req/${Bo.uid}/items/${rid}` }]), 'A79 demande d\'autrui');
  });
  // ----- Demandes de contact par @pseudo (ajout de contact réel) -----
  const demande = async (from, to, { rid = idAlea(), data = {} } = {}) =>
    h.batch(from, [{ op: 'set', path: `req/${to}/items/${rid}`, data: Object.assign({ env: B(4096), at: NOW, exp: T.in(23.5 * H) }, data) }, await rateOp(from.uid, `q:${to}/${rid}`)]);
  it('A80 demande vers un compte inexistant ou sans clés (sonder des uid)', async () => {
    await ko(demande(E, 'fantome0001'), 'A80 uid inexistant');
    await h.batch(C, [{ op: 'delete', path: `keys/${C.uid}` }]);
    await ko(demande(E, C.uid), 'A80 sans clés');
  });
  it('A81 demande par un compte incomplet (sans clés publiées ou sans boîte : invérifiable, sans réponse possible)', async () => {
    await h.batch(E, [{ op: 'delete', path: `keys/${E.uid}` }]);
    await ko(demande(E, Bo.uid), 'A81 sans clés');
    await h.seed(`keys/${E.uid}`, paquet());
    await h.batch(E, [{ op: 'delete', path: `mail/${E.uid}` }]);
    await ko(demande(E, Bo.uid), 'A81 sans boîte');
  });
  it('A82 usurpation : pseudo, uid ou clé d\'accès en clair dans la demande', async () => {
    await ko(demande(E, Bo.uid, { data: { h: 'alice' } }), 'A82 pseudo en clair');
    await ko(demande(E, Bo.uid, { data: { from: A.uid } }), 'A82 expéditeur en clair');
    await ko(demande(E, Bo.uid, { data: { ak: AK[E.uid] } }), 'A82 clé d\'accès en clair');
    await ko(demande(E, Bo.uid, { data: { env: B(1000) } }), 'A82 taille hors palier');
  });
  it('A83 lire ou lister les demandes d\'autrui', async () => {
    const rid = idAlea();
    await h.seed(`req/${Bo.uid}/items/${rid}`, { env: B(4096), at: T.ago(MIN), exp: T.in(23 * H) });
    await ko(h.list(E, `req/${Bo.uid}/items`, { limit: 1 }), 'A83 liste');
    await ko(h.get(A, `req/${Bo.uid}/items/${rid}`), 'A83 lecture');
    await ko(h.batch(E, [{ op: 'update', path: `req/${Bo.uid}/items/${rid}`, data: { env: B(4096, 1) } }]), 'A83 réécriture');
  });
  it('A84 énumérer les pseudos (liste, compte non vérifié)', async () => {
    await ko(h.list(E, 'handles', { limit: 1 }), 'A84 liste 1');
    await ko(h.get(NONVERIF, 'handles/alice'), 'A84 non vérifié');
    await ko(h.get(ANON, 'handles/alice'), 'A84 anonyme');
  });
  it('A85 inonder quelqu\'un de demandes (61e demande en 10 min)', async () => {
    await h.seed(`rate/${E.uid}`, { ws: T.ago(MIN), n: 60, ds: T.ago(H), dn: 60, m: '' });
    await ko(demande(E, Bo.uid), 'A85');
  });
});
