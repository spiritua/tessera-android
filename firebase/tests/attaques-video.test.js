'use strict';
/*
 * Luciole — attaques « vidéo et compte » :
 *  - volume des pièces jointes (cs/cn) : l'en-tête réserve ses morceaux, les morceaux sont gratuits ;
 *  - saturation : réservation absente/inexacte, plafond journalier, remise à zéro, réécriture de morceaux ;
 *  - suppression du compte : compteur supprimable seulement s'il est neutre.
 * Mêmes conventions que attaques.test.js : « Lxx » doit PASSER, « Axx » doit ÉCHOUER.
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
const MORCEAU = 262144;

const ok = async (p, msg) => { const r = await p; assert.ok(r.ok, `${msg} — attendu AUTORISÉ, refusé : ${r.why}`); };
const ko = async (p, msg) => { const r = await p; assert.ok(!r.ok, `${msg} — attendu REFUSÉ, mais AUTORISÉ`); };

/** Compteur suivant (comme FirebaseTransport.commitWithQuota) ; `morceaux` = réservation de volume. */
async function rateOp(uid, tag, morceaux = 0, over = {}) {
  const cur = await h.raw(`rate/${uid}`);
  let data;
  if (!cur) {
    data = { ws: NOW, n: 1, ds: NOW, dn: 1, m: tag };
    if (morceaux) Object.assign(data, { cs: NOW, cn: morceaux });
  } else {
    const now = Date.now();
    const w = now >= ms(cur.ws) + 10 * MIN ? { ws: NOW, n: 1 } : { ws: T.at(ms(cur.ws)), n: cur.n + 1 };
    const d = now >= ms(cur.ds) + 24 * H ? { ds: NOW, dn: 1 } : { ds: T.at(ms(cur.ds)), dn: cur.dn + 1 };
    let c = {};
    if (cur.cs !== undefined) {
      c = now >= ms(cur.cs) + 24 * H && morceaux ? { cs: NOW, cn: morceaux } : { cs: T.at(ms(cur.cs)), cn: cur.cn + morceaux };
    } else if (morceaux) c = { cs: NOW, cn: morceaux };
    data = Object.assign(w, d, c, { m: tag });
  }
  return { op: 'set', path: `rate/${uid}`, data: Object.assign(data, over) };
}
// r : lecteurs déclarés, SHA-256(uid + '/' + bid) (audit X03) ; ici, Bob.
const lecteur = (uid, bid) => Bhex(crypto.createHash('sha256').update(`${uid}/${bid}`, 'utf8').digest('hex'));
const entete = (o, n, bid = 'x') => ({ o: o.uid, n, r: [lecteur(Bo.uid, bid)], at: NOW, exp: T.in(23.5 * H) });
async function enTete(user, n, { bid = idAlea(), morceaux = n, over = {} } = {}) {
  const r = await h.batch(user, [{ op: 'set', path: `blobs/${bid}`, data: entete(user, n, bid) }, await rateOp(user.uid, `b:${bid}`, morceaux, over)]);
  return Object.assign(r, { bid });
}
async function morceau(user, bid, i) {
  const ent = await h.raw(`blobs/${bid}`);
  return h.batch(user, [{ op: 'set', path: `blobs/${bid}/c/${i}`, data: { d: B(MORCEAU, i & 0xff), at: NOW, exp: ent ? ent.exp : T.in(23 * H) } }]);
}
function message(to) {
  const r = rnd(32);
  return { env: B(1024), ak: AK[to], rh: sha(r), at: NOW, exp: T.in(23.5 * H), st: 's' };
}
async function envoyer(from, to) {
  const mid = idAlea();
  return h.batch(from, [{ op: 'set', path: `mail/${to}/items/${mid}`, data: message(to) }, await rateOp(from.uid, `m:${to}/${mid}`)]);
}

async function monde() {
  await h.clear();
  for (const [u, name] of [[A, 'alice'], [Bo, 'bob'], [E, 'eve']]) {
    await h.seed(`users/${u.uid}`, { handle: name, age15: true, createdAt: T.ago(48 * H) });
    await h.seed(`handles/${name}`, { uid: u.uid });
    await h.seed(`keys/${u.uid}`, { ik: B(33, 1), ikAt: T.ago(48 * H), spk: B(33, 2), spkId: 7, spkSig: B(64, 3), pq: B(1569, 4), pqId: 9, pqSig: B(64, 5), reg: 1234 });
    await h.seed(`mail/${u.uid}`, { akh: sha(AK[u.uid]), rv: true, rvAt: T.ago(48 * H) });
  }
}

before(async () => { h = await creerHarnais(); });
after(async () => { await h.close(); });
beforeEach(monde);

// =====================================================================
describe('Vidéo : volume des pièces jointes (doivent PASSER)', () => {
  it('LV01 vidéo de 16 Mio : l\'en-tête réserve 64 morceaux, les 64 morceaux sont gratuits', async () => {
    const r = await enTete(A, 64);
    await ok(r, 'en-tête + réservation de 64');
    for (const i of [0, 1, 31, 63]) await ok(morceau(A, r.bid, i), `morceau ${i} sans unité`);
    const rate = await h.raw(`rate/${A.uid}`);
    assert.equal(rate.n, 1, 'une seule unité dépensée pour toute la pièce jointe');
    assert.equal(rate.cn, 64);
    await ok(h.get(Bo, `blobs/${r.bid}/c/63`), 'lecture par le destinataire');
  });
  it('LV02 plusieurs vidéos dans la fenêtre de 10 min, puis messages ordinaires', async () => {
    for (let k = 0; k < 3; k++) await ok(enTete(A, 64), `vidéo ${k + 1}`);
    await ok(envoyer(A, Bo.uid), 'message après les vidéos (volume inchangé)');
    assert.equal((await h.raw(`rate/${A.uid}`)).cn, 192);
  });
  it('LV03 jusqu\'à 768 morceaux par 24 h (pile au plafond)', async () => {
    await h.seed(`rate/${A.uid}`, { ws: T.ago(MIN), n: 3, ds: T.ago(H), dn: 3, cs: T.ago(H), cn: 740, m: '' });
    await ok(enTete(A, 28), '740 + 28 = 768');
  });
  it('LV04 fenêtre de volume échue : un message ne la touche pas, une vidéo la renouvelle', async () => {
    await h.seed(`rate/${A.uid}`, { ws: T.ago(MIN), n: 3, ds: T.ago(H), dn: 3, cs: T.ago(25 * H), cn: 768, m: '' });
    await ok(envoyer(A, Bo.uid), 'message avec fenêtre de volume échue');
    await ok(enTete(A, 64), 'nouvelle fenêtre de volume');
    assert.equal((await h.raw(`rate/${A.uid}`)).cn, 64);
  });
  it('LV05 compteur ancien (sans cs/cn) : la première vidéo ouvre la fenêtre de volume', async () => {
    await h.seed(`rate/${A.uid}`, { ws: T.ago(MIN), n: 5, ds: T.ago(H), dn: 5, m: '' });
    await ok(enTete(A, 10), 'première réservation');
  });
  it('LV06 purge : morceaux et en-tête supprimés dans le même lot', async () => {
    const r = await enTete(A, 2);
    await morceau(A, r.bid, 0); await morceau(A, r.bid, 1);
    await ok(h.batch(A, [
      { op: 'delete', path: `blobs/${r.bid}/c/0` }, { op: 'delete', path: `blobs/${r.bid}/c/1` }, { op: 'delete', path: `blobs/${r.bid}` },
    ]), 'purge');
  });
});

// =====================================================================
describe('Vidéo : attaques de saturation (doivent ÉCHOUER)', () => {
  it('AV01 en-tête sans réservation de volume', async () => {
    const bid = idAlea();
    await ko(h.batch(E, [{ op: 'set', path: `blobs/${bid}`, data: entete(E, 64) }, await rateOp(E.uid, `b:${bid}`)]), 'AV01 sans cs/cn');
    await h.seed(`rate/${E.uid}`, { ws: T.ago(MIN), n: 3, ds: T.ago(H), dn: 3, cs: T.ago(H), cn: 10, m: '' });
    await ko(enTete(E, 64, { morceaux: 0 }), 'AV01 cn inchangé');
  });
  it('AV02 réservation inexacte (moins, ou plus, que n)', async () => {
    await ko(enTete(E, 64, { morceaux: 1 }), 'AV02 64 morceaux pour 1 réservé');
    await h.seed(`rate/${E.uid}`, { ws: T.ago(MIN), n: 3, ds: T.ago(H), dn: 3, cs: T.ago(H), cn: 10, m: '' });
    await ko(enTete(E, 64, { morceaux: 63 }), 'AV02 63 au lieu de 64');
    await ko(enTete(E, 1, { morceaux: 2 }), 'AV02 2 au lieu de 1');
  });
  it('AV03 dépasser 768 morceaux par 24 h', async () => {
    await h.seed(`rate/${E.uid}`, { ws: T.ago(MIN), n: 3, ds: T.ago(H), dn: 3, cs: T.ago(H), cn: 740, m: '' });
    await ko(enTete(E, 29), 'AV03 769e morceau');
    await ko(enTete(E, 64), 'AV03 804');
  });
  it('AV04 remettre le volume à zéro (suppression des champs, fenêtre anticipée, décrément, antidate)', async () => {
    await h.seed(`rate/${E.uid}`, { ws: T.ago(MIN), n: 3, ds: T.ago(H), dn: 3, cs: T.ago(H), cn: 768, m: '' });
    const cur = await h.raw(`rate/${E.uid}`);
    const base = { ws: T.at(ms(cur.ws)), n: 4, ds: T.at(ms(cur.ds)), dn: 4, m: '' };
    await ko(h.batch(E, [{ op: 'set', path: `rate/${E.uid}`, data: base }]), 'AV04 cs/cn effacés');
    await ko(h.batch(E, [{ op: 'set', path: `rate/${E.uid}`, data: Object.assign({}, base, { cs: NOW, cn: 0 }) }]), 'AV04 nouvelle fenêtre anticipée');
    await ko(h.batch(E, [{ op: 'set', path: `rate/${E.uid}`, data: Object.assign({}, base, { cs: T.at(ms(cur.cs)), cn: 100 }) }]), 'AV04 décrément');
    await ko(h.batch(E, [{ op: 'set', path: `rate/${E.uid}`, data: Object.assign({}, base, { cs: T.ago(30 * H), cn: 0 }) }]), 'AV04 fenêtre antidatée');
    await ko(h.batch(E, [{ op: 'update', path: `rate/${E.uid}`, data: { cn: 0 } }]), 'AV04 sans unité');
  });
  it('AV05 effacer puis réécrire un morceau sans payer', async () => {
    const r = await enTete(E, 2);
    await ok(morceau(E, r.bid, 0), 'morceau légitime');
    await ko(h.batch(E, [{ op: 'delete', path: `blobs/${r.bid}/c/0` }]), 'AV05 suppression du morceau seul');
    await ok(h.batch(E, [{ op: 'delete', path: `blobs/${r.bid}/c/0` }, { op: 'delete', path: `blobs/${r.bid}` }]), 'purge complète');
    await ko(morceau(E, r.bid, 0), 'AV05 morceau sur en-tête supprimé');
  });
  it('AV06 créer un morceau dans le lot qui supprime l\'en-tête', async () => {
    const r = await enTete(E, 8);
    const ent = await h.raw(`blobs/${r.bid}`);
    await ko(h.batch(E, [
      { op: 'delete', path: `blobs/${r.bid}` },
      { op: 'set', path: `blobs/${r.bid}/c/5`, data: { d: B(MORCEAU), at: NOW, exp: ent.exp } },
    ]), 'AV06');
  });
  it('AV11 supprimer un morceau orphelin d\'autrui (en-tête déjà effacé)', async () => {
    const bid = idAlea();
    await h.seed(`blobs/${bid}/c/0`, { d: B(MORCEAU), at: T.ago(H), exp: T.in(22 * H) });
    await ko(h.batch(E, [{ op: 'delete', path: `blobs/${bid}/c/0` }]), 'AV11');
  });
  it('AV07 deux en-têtes pour une seule unité', async () => {
    const b1 = idAlea(), b2 = idAlea();
    await ko(h.batch(E, [
      { op: 'set', path: `blobs/${b1}`, data: entete(E, 32) }, { op: 'set', path: `blobs/${b2}`, data: entete(E, 32) },
      await rateOp(E.uid, `b:${b1}`, 32),
    ]), 'AV07');
  });
  it('AV08 grosse réservation glissée dans un message (plus de 64 d\'un coup) ou compteur créé gonflé', async () => {
    await h.seed(`rate/${E.uid}`, { ws: T.ago(MIN), n: 3, ds: T.ago(H), dn: 3, cs: T.ago(H), cn: 10, m: '' });
    const mid = idAlea();
    await ko(h.batch(E, [{ op: 'set', path: `mail/${Bo.uid}/items/${mid}`, data: message(Bo.uid) }, await rateOp(E.uid, `m:${Bo.uid}/${mid}`, 100)]), 'AV08 +100');
    await h.clear(); await monde();
    await ko(h.batch(E, [{ op: 'set', path: `rate/${E.uid}`, data: { ws: NOW, n: 1, ds: NOW, dn: 1, cs: NOW, cn: 500, m: '' } }]), 'AV08 création à 500');
    await ko(h.batch(E, [{ op: 'set', path: `rate/${E.uid}`, data: { ws: NOW, n: 1, ds: NOW, dn: 1, cs: T.ago(30 * H), cn: 0, m: '' } }]), 'AV08 création antidatée');
    await ko(h.batch(E, [{ op: 'set', path: `rate/${E.uid}`, data: { ws: NOW, n: 1, ds: NOW, dn: 1, cs: NOW, m: '' } }]), 'AV08 cs sans cn');
  });
});

// =====================================================================
describe('Suppression du compte (compteur neutre seulement)', () => {
  const neutre = () => ({ ws: T.ago(25 * H), n: 60, ds: T.ago(25 * H), dn: 600, cs: T.ago(25 * H), cn: 768, m: '' });
  it('LV07 suppression complète : profil, pseudo, clés, prékeys, boîte, demandes, compteur neutre', async () => {
    await h.seed(`rate/${E.uid}`, neutre());
    await h.seed(`keys/${E.uid}/otpk/4`, { pk: B(33) });
    await h.seed(`keys/${E.uid}/otpq/4`, { pk: B(1569), sig: B(64) });
    const mid = idAlea(), rid = idAlea();
    await h.seed(`mail/${E.uid}/items/${mid}`, { env: B(1024), ak: AK[E.uid], rh: rnd(32), at: T.ago(H), exp: T.in(22 * H), st: 's' });
    await h.seed(`req/${E.uid}/items/${rid}`, { env: B(1024), at: T.ago(H), exp: T.in(22 * H) });
    await ok(h.list(E, `mail/${E.uid}/items`, { limit: 200 }), 'liste boîte');
    await ok(h.list(E, `keys/${E.uid}/otpk`, { limit: 1 }), 'liste prékeys');
    await ok(h.batch(E, [
      { op: 'delete', path: `keys/${E.uid}/otpk/4` }, { op: 'delete', path: `keys/${E.uid}/otpq/4` },
      { op: 'delete', path: `mail/${E.uid}/items/${mid}` }, { op: 'delete', path: `req/${E.uid}/items/${rid}` },
    ]), 'sous-collections');
    await ok(h.batch(E, [
      { op: 'delete', path: `users/${E.uid}` }, { op: 'delete', path: 'handles/eve' },
      { op: 'delete', path: `keys/${E.uid}` }, { op: 'delete', path: `mail/${E.uid}` },
      { op: 'delete', path: `rate/${E.uid}` },
    ]), 'documents principaux + compteur neutre');
  });
  it('LV08 compteur ancien (sans cs) et neutre : supprimable', async () => {
    await h.seed(`rate/${E.uid}`, { ws: T.ago(25 * H), n: 1, ds: T.ago(25 * H), dn: 1, m: '' });
    await ok(h.batch(E, [{ op: 'delete', path: `rate/${E.uid}` }]), 'LV08');
  });
  it('AV09 supprimer un compteur encore actif pour le remettre à zéro', async () => {
    await h.seed(`rate/${E.uid}`, Object.assign(neutre(), { ws: T.ago(MIN) }));
    await ko(h.batch(E, [{ op: 'delete', path: `rate/${E.uid}` }]), 'AV09 fenêtre de 10 min en cours');
    await h.seed(`rate/${E.uid}`, Object.assign(neutre(), { ds: T.ago(23 * H) }));
    await ko(h.batch(E, [{ op: 'delete', path: `rate/${E.uid}` }]), 'AV09 fenêtre de 24 h en cours');
    await h.seed(`rate/${E.uid}`, Object.assign(neutre(), { cs: T.ago(23 * H) }));
    await ko(h.batch(E, [{ op: 'delete', path: `rate/${E.uid}` }]), 'AV09 fenêtre de volume en cours');
    await ko(h.batch(E, [
      { op: 'delete', path: `users/${E.uid}` }, { op: 'delete', path: 'handles/eve' },
      { op: 'delete', path: `keys/${E.uid}` }, { op: 'delete', path: `mail/${E.uid}` },
      { op: 'delete', path: `rate/${E.uid}` },
    ]), 'AV09 sous couvert de suppression de compte');
  });
  it('AV10 supprimer le compteur d\'autrui', async () => {
    await h.seed(`rate/${A.uid}`, neutre());
    await ko(h.batch(E, [{ op: 'delete', path: `rate/${A.uid}` }]), 'AV10');
  });
});
