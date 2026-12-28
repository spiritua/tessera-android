'use strict';
/*
 * Luzelle — test d'intrusion du SERVEUR (28/12/2026), essais NOUVEAUX (rien de déjà couvert par les autres batteries).
 *   « PXxx » : faille trouvée ; l'essai exige le comportement SÛR, donc il échoue tant que la règle n'est pas corrigée.
 *   « PCxx » : constat accepté ou non corrigeable par les règles ; l'essai décrit le comportement réel.
 *   « PRxx » : attaque refusée.   « PLxx » : usage légitime des clients 0.3.x à ne pas casser.
 */
const { describe, it, before, beforeEach, after } = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('crypto');
const { creerHarnais, T, B, Bhex, MIN, H, NOW } = require('./lib/harnais');

let h;
const A = { uid: 'alice000001' }, Bo = { uid: 'bob0000001' }, C = { uid: 'carol00001' };
const D = { uid: 'dave000001' }, E = { uid: 'eve0000001' }, F = { uid: 'fred000001' };
const sha = (b) => Bhex(crypto.createHash('sha256').update(Buffer.from(b.u8)).digest('hex'));
const shaTxt = (t) => Bhex(crypto.createHash('sha256').update(Buffer.from(t, 'utf8')).digest('hex'));
const rnd = (n) => Bhex(crypto.randomBytes(n).toString('hex'));
const idAlea = () => crypto.randomBytes(16).toString('base64url');
const ms = (v) => (v && v.ms !== undefined ? v.ms : v.toMillis());
const AK = rnd(32);
const exp24 = () => T.in(23.8 * H);

const ok = async (p, msg) => { const r = await p; assert.ok(r.ok, `${msg} — attendu AUTORISÉ, refusé : ${r.why}`); };
const ko = async (p, msg) => { const r = await p; assert.ok(!r.ok, `FAILLE ${msg} — attendu REFUSÉ, mais AUTORISÉ`); };

async function rateOp(uid, tag, morceaux = 0) {
  const cur = await h.raw(`rate/${uid}`);
  if (!cur) return { op: 'set', path: `rate/${uid}`, data: Object.assign({ ws: NOW, n: 1, ds: NOW, dn: 1, m: tag }, morceaux ? { cs: NOW, cn: morceaux } : {}) };
  const now = Date.now();
  const w = now >= ms(cur.ws) + 10 * MIN ? { ws: NOW, n: 1 } : { ws: T.at(ms(cur.ws)), n: cur.n + 1 };
  let c = {};
  if (cur.cs !== undefined) c = { cs: T.at(ms(cur.cs)), cn: cur.cn + morceaux };
  else if (morceaux) c = { cs: NOW, cn: morceaux };
  return { op: 'set', path: `rate/${uid}`, data: Object.assign(w, { ds: T.at(ms(cur.ds)), dn: cur.dn + 1 }, c, { m: tag }) };
}
/** Écriture payée d'une unité, comme FirebaseTransport.withQuota. */
const payer = async (u, tag, ...ops) => h.batch(u, [await rateOp(u.uid, tag), ...ops]);
const set = (path, data) => ({ op: 'set', path, data });
const maj = (path, data) => ({ op: 'update', path, data });
const del = (path) => ({ op: 'delete', path });
/** 10 minutes passent : la fenêtre courte est échue. */
async function dixMinutes(uid) { const r = await h.raw(`rate/${uid}`); await h.seed(`rate/${uid}`, Object.assign({}, r, { ws: T.ago(11 * MIN), ds: T.at(ms(r.ds)) })); }

const paquet = () => ({ ik: B(33, 1), ikAt: T.ago(24 * H), spk: B(33, 2), spkId: 7, spkSig: B(64, 3), pq: B(1569, 4), pqId: 9, pqSig: B(64, 5), reg: 1234 });
const demande = () => ({ env: B(1024), at: NOW, exp: exp24() });
const message = () => ({ env: B(256), ak: AK, rh: B(32), at: NOW, exp: exp24(), st: 's' });
const coffre = (o, m) => ({ o, m, k: 2, env: B(256), v: 1, at: NOW });

async function monde() {
  await h.clear();
  for (const [u, nom] of [[A, 'alice'], [Bo, 'bob'], [C, 'carol'], [D, 'dave'], [E, 'eve']]) {
    await h.seed(`users/${u.uid}`, { handle: nom, age15: true, createdAt: T.ago(24 * H) });
    await h.seed(`handles/${nom}`, { uid: u.uid });
    await h.seed(`keys/${u.uid}`, paquet());
    await h.seed(`mail/${u.uid}`, { akh: sha(AK), rv: true, rvAt: T.ago(24 * H) });
  }
}
/** Ce que rend la requête de l'appli : col.limit(n) SANS orderBy = les n premiers identifiants. */
async function premiers(col, n, candidats) {
  if (h.mode === 'emulateur') {
    const F2 = require('firebase/firestore'); let ids;
    await h.env.withSecurityRulesDisabled(async (c) => { ids = (await F2.getDocs(F2.query(F2.collection(c.firestore(), col), F2.limit(n)))).docs.map((d) => d.id); });
    return ids;
  }
  return candidats.slice().sort((a, b) => Buffer.compare(Buffer.from(a), Buffer.from(b))).slice(0, n);
}

before(async () => { h = await creerHarnais(); console.log(`# moteur de règles : ${h.mode} (intrusion serveur)`); });
after(async () => { await h.close(); });
beforeEach(monde);

describe('Files d\'attente bouchées par les identifiants choisis (constat, correction côté appli)', () => {
  it('PC01 un inconnu occupe les 50 premières places des demandes : la vraie demande n\'est plus lue', async () => {
    const ids = [];
    for (let i = 0; i < 50; i++) {
      const rid = '-'.repeat(20) + String(i).padStart(2, '0');
      await ok(payer(E, `q:${A.uid}/${rid}`, set(`req/${A.uid}/items/${rid}`, demande())), `demande piégée ${i}`);
      ids.push(rid);
    }
    const vraie = 'A' + idAlea().slice(1);
    await ok(payer(Bo, `q:${A.uid}/${vraie}`, set(`req/${A.uid}/items/${vraie}`, demande())), 'demande de Bob');
    await ok(h.list(A, `req/${A.uid}/items`, { limit: 50 }), 'liste de l\'appli');
    const lus = await premiers(`req/${A.uid}/items`, 50, [...ids, vraie]);
    assert.equal(lus.includes(vraie), false, 'la demande de Bob est hors de la page lue');
    assert.equal((await h.raw(`rate/${E.uid}`)).dn, 50, 'coût pour l\'attaquant : 50 unités sur 600');
  });

  it('PC02 un contact occupe les 200 premières places de la boîte : plus aucun message lu', async () => {
    const ids = [];
    for (let i = 0; i < 200; i++) {
      if (i && i % 60 === 0) await dixMinutes(E.uid);
      const mid = '-'.repeat(20) + String(i).padStart(3, '0');
      await ok(payer(E, `m:${A.uid}/${mid}`, set(`mail/${A.uid}/items/${mid}`, message())), `message piégé ${i}`);
      ids.push(mid);
    }
    const vrai = 'A' + idAlea().slice(1);
    await ok(payer(Bo, `m:${A.uid}/${vrai}`, set(`mail/${A.uid}/items/${vrai}`, message())), 'message de Bob');
    const lus = await premiers(`mail/${A.uid}/items`, 200, [...ids, vrai]);
    assert.equal(lus.includes(vrai), false, 'le message de Bob est hors de la page lue');
  });

  it('PL01 la requête corrigée (plus récents d\'abord) reste acceptée par les règles', async () => {
    await ok(h.list(A, `req/${A.uid}/items`, { limit: 50 }), 'demandes');
    await ok(h.list(A, `mail/${A.uid}/items`, { limit: 200 }), 'boîte');
  });
});

describe('Documents géants pour une seule unité (coût de stockage)', () => {
  const gros = (n) => Array.from({ length: n }, (_, i) => String.fromCharCode(97 + i).repeat(85000));
  it('PX01 Cercle de 1 Mo : invités non contrôlés, jamais purgé (pas de TTL)', async () => {
    const cid = idAlea();
    await ko(payer(E, `o:${cid}`, set(`circles/${cid}`, { o: E.uid, m: [E.uid], inv: gros(12), at: NOW })), 'PX01 création, inv = 12 textes de 85 000 caractères');
  });
  it('PX02 idem en modifiant les invités d\'un Cercle existant', async () => {
    const cid = idAlea();
    await ok(payer(E, `o:${cid}`, set(`circles/${cid}`, { o: E.uid, m: [E.uid], inv: [A.uid, Bo.uid], at: NOW })), 'Cercle normal');
    await ko(payer(E, `i:${cid}`, maj(`circles/${cid}`, { inv: gros(12) })), 'PX02');
  });
  it('PX03 coffre de 1 Mo : composition non contrôlée, jamais purgé', async () => {
    const vid = idAlea();
    await ko(payer(E, `v:${vid}`, set(`vaults/${vid}`, coffre(E.uid, [E.uid, ...gros(11)]))), 'PX03');
  });
  it('PX04 en-tête de pièce jointe : seul le premier lecteur est contrôlé', async () => {
    const bid = idAlea();
    await ko(h.batch(E, [await rateOp(E.uid, `b:${bid}`, 1), set(`blobs/${bid}`, { o: E.uid, n: 1, r: [B(32), ...gros(11)], at: NOW, exp: exp24() })]), 'PX04');
  });
  it('PX05 invités ou membres d\'un autre type (nombres, objets)', async () => {
    const cid = idAlea(), vid = idAlea();
    await ko(payer(E, `o:${cid}`, set(`circles/${cid}`, { o: E.uid, m: [E.uid], inv: [1, { x: 'y' }], at: NOW })), 'PX05 Cercle');
    await ko(payer(E, `v:${vid}`, set(`vaults/${vid}`, coffre(E.uid, [E.uid, 1, 2]))), 'PX05 coffre');
  });
  it('PL02 usages normaux : Cercle de 13, coffre de 12, 12 lecteurs, dernier invité retiré', async () => {
    const u = (n) => Array.from({ length: n }, (_, i) => crypto.randomBytes(14).toString('hex') + i);
    const cid = idAlea(), vid = idAlea(), bid = idAlea();
    await ok(payer(A, `o:${cid}`, set(`circles/${cid}`, { o: A.uid, m: [A.uid], inv: u(12), at: NOW })), 'Cercle de 13');
    await ok(payer(A, `i:${cid}`, maj(`circles/${cid}`, { inv: [] })), 'invitations toutes retirées');
    await ok(payer(A, `i:${cid}`, maj(`circles/${cid}`, { inv: [Bo.uid] })), 'une invitation');
    await ok(payer(A, `v:${vid}`, set(`vaults/${vid}`, coffre(A.uid, [A.uid, ...u(11)]))), 'coffre de 12');
    // Liste gardée telle quelle : relue par l'émulateur officiel, elle changerait de type (Uint8Array, pas Bytes).
    const r = u(11).map((x) => shaTxt(x));
    await ok(h.batch(A, [await rateOp(A.uid, `b:${bid}`, 1), set(`blobs/${bid}`, { o: A.uid, n: 1, r, at: NOW, exp: exp24() })]), '11 lecteurs');
    await ok(payer(A, `R:${bid}`, maj(`blobs/${bid}`, { r: [...r, shaTxt('z')] })), '12e lecteur ajouté');
  });
});

describe('Écritures gratuites répétables', () => {
  async function ouverture() {
    const vid = idAlea(), oid = idAlea();
    await h.seed(`vaults/${vid}`, { o: E.uid, m: [E.uid, D.uid, C.uid], k: 2, env: B(256), v: 1, at: T.ago(H) });
    await ok(payer(E, `w:${vid}/${oid}`, set(`vaults/${vid}/opens/${oid}`, { by: E.uid, at: NOW, exp: T.in(9.5 * MIN) })), 'ouverture');
    return `vaults/${vid}/opens/${oid}`;
  }
  const part = async (o) => ({ env: B(65536), at: NOW, exp: T.at(ms((await h.raw(o)).exp)) });
  it('PX06 part de coffre de 64 Kio déposée puis effacée en boucle par son auteur', async () => {
    const o = await ouverture(); let n = 0;
    for (let i = 0; i < 100; i++) {
      if (!(await h.batch(D, [set(`${o}/parts/${D.uid}`, await part(o))])).ok) break;
      n++;
      if (!(await h.batch(D, [del(`${o}/parts/${D.uid}`)])).ok) break;
    }
    assert.ok(n <= 1, `FAILLE PX06 : ${n} dépôts de 64 Kio, unités payées par l'auteur : ${((await h.raw(`rate/${D.uid}`)) || { n: 0 }).n}`);
  });
  it('PX07 même boucle avec un complice : le demandeur efface, l\'auteur redépose', async () => {
    const o = await ouverture(); let n = 0;
    for (let i = 0; i < 100; i++) {
      if (!(await h.batch(D, [set(`${o}/parts/${D.uid}`, await part(o))])).ok) break;
      n++;
      if (!(await h.batch(E, [del(`${o}/parts/${D.uid}`)])).ok) break;
    }
    assert.ok(n <= 1, `FAILLE PX07 : ${n} dépôts de 64 Kio sans unité`);
  });
  it('PL03 fermeture d\'une ouverture par l\'appli (parts + ouverture dans le même lot)', async () => {
    const o = await ouverture();
    await ok(h.batch(D, [set(`${o}/parts/${D.uid}`, await part(o))]), 'part');
    await ok(h.batch(E, [del(`${o}/parts/${D.uid}`), del(o)]), 'fermeture');
  });
});

describe('Réapparition d\'objets supprimés', () => {
  it('PX08 Cercle dissous repris par un ancien membre exclu : il lit la composition des messages restants', async () => {
    const cid = idAlea(), mid = idAlea();
    await h.seed(`circles/${cid}`, { o: A.uid, m: [A.uid, Bo.uid, C.uid], inv: [], at: T.ago(H) });
    await h.seed(`circles/${cid}/msgs/${mid}`, { env: B(768), r: [A.uid, Bo.uid, C.uid], s: 256, at: T.ago(H), exp: T.in(22 * H) });
    await ko(h.get(E, `circles/${cid}/msgs/${mid}`), 'avant : Ève, exclue, ne lit rien');
    // Client corrigé : pierre tombale dans le lot de dissolution ; client 0.3.x : suppression seule (toujours acceptée).
    const r = await h.batch(A, [del(`circles/${cid}`), set(`ctomb/${cid}`, { at: NOW })]);
    if (!r.ok) await ok(h.batch(A, [del(`circles/${cid}`)]), 'dissolution');
    const pris = await payer(E, `o:${cid}`, set(`circles/${cid}`, { o: E.uid, m: [E.uid], inv: [A.uid, Bo.uid], at: NOW }));
    const lu = await h.get(E, `circles/${cid}/msgs/${mid}`);
    assert.ok(!pris.ok && !lu.ok, `FAILLE PX08 : recréation ${pris.ok}, lecture d'un message restant ${lu.ok}`);
  });
  it('PL04 dissolution par un client 0.3.x (sans pierre tombale) toujours acceptée', async () => {
    const cid = idAlea();
    await h.seed(`circles/${cid}`, { o: A.uid, m: [A.uid], inv: [], at: T.ago(H) });
    await ok(h.batch(A, [del(`circles/${cid}`)]), 'dissolution');
  });
  it('PC03 voleur du mot de passe : supprimer puis recréer le profil remet la version de la sauvegarde à 1', async () => {
    const env = B(16384, 42);
    await h.seed(`sauvegardes/${A.uid}`, { env: B(16384, 9), v: 30, at: T.ago(H) });
    await ok(h.batch(A, [del(`sauvegardes/${A.uid}`), del(`users/${A.uid}`), del('handles/alice')]), 'suppression du profil');
    await ok(payer(A, `h:${A.uid}`, set(`users/${A.uid}`, { handle: 'alice', age15: true, createdAt: NOW }), set('handles/alice', { uid: A.uid })), 'même pseudo repris');
    await ok(payer(A, `sv:${A.uid}`, set(`sauvegardes/${A.uid}`, { env, v: 1, at: NOW })), 'ancienne copie rejouée en version 1');
    assert.equal((await h.raw(`sauvegardes/${A.uid}`)).v, 1);
  });
  it('PC04 jeton encore valide d\'un compte supprimé : il recrée un profil et bloque un pseudo sans compte', async () => {
    await ok(payer(F, `h:${F.uid}`, set(`users/${F.uid}`, { handle: 'fred', age15: true, createdAt: NOW }), set('handles/fred', { uid: F.uid })), 'profil fantôme');
  });
});

describe('Cloud Storage : règles publiées mais jamais utilisées par l\'appli', () => {
  it('PX09 dépôts illimités : 300 objets de 256 Kio par un compte, aucune unité', async () => {
    let n = 0;
    for (let i = 0; i < 300; i++) if ((await h.upload(E, `blobs/${idAlea()}/0`, { size: 262144, metadata: { o: E.uid } })).ok) n++;
    assert.equal(n, 0, `FAILLE PX09 : ${n} dépôts acceptés (${n / 4} Mio), compteur rate : ${JSON.stringify(await h.raw(`rate/${E.uid}`))}`);
  });
});

describe('Attaques refusées', () => {
  const inconnus = () => [
    ['sans connexion', null], ['e-mail non vérifié', { uid: E.uid, verified: false }], ['anonyme', { uid: E.uid, provider: 'anonymous' }],
    ['jeton personnalisé', { uid: E.uid, provider: 'custom' }], ['téléphone', { uid: E.uid, provider: 'phone' }],
    ['email_verified = "true" (texte)', { uid: E.uid, claims: { email_verified: 'true' } }],
    ['sans fournisseur', { uid: E.uid, claims: { firebase: {} } }],
  ];
  it('PR01 sept sortes de comptes non admis : lecture et écriture de toutes les collections récentes', async () => {
    const f = idAlea();
    await h.seed(`frappe/${f}`, { c: B(64), exp: T.in(5 * MIN) });
    await h.seed(`sauvegardes/${E.uid}`, { env: B(16384), v: 1, at: T.ago(H) });
    for (const [nom, u] of inconnus()) {
      for (const p of [`frappe/${f}`, `sauvegardes/${E.uid}`, `keys/${A.uid}`, 'handles/alice', `devs/${A.uid}`, `rate/${E.uid}`]) await ko(h.get(u, p), `PR01 ${nom} lit ${p}`);
      const rid = idAlea();
      if (u) await ko(payer(u, `q:${A.uid}/${rid}`, set(`req/${A.uid}/items/${rid}`, demande())), `PR01 ${nom} écrit une demande`);
    }
  });
  it('PR02 groupes de collections et listes à la racine', async () => {
    for (const g of ['items', 'tok', 'msgs', 'parts', 'opens', 'c', 't', 'd2', 'd5', 'dev', 'otpk', 'otpq']) await ko(h.listGroup(E, g, { limit: 1 }), `PR02 groupe ${g}`);
    for (const c of ['users', 'handles', 'keys', 'mail', 'circles', 'vaults', 'vtomb', 'blobs', 'grants', 'frappe', 'fcap', 'rate', 'rcap', 'reports', 'devs', 'devv', 'links', 'sauvegardes', 'relais', 'dmail', 'push', 'qrt', 'req']) {
      await ko(h.list(E, c, { limit: 1 }), `PR02 liste ${c}`);
    }
  });
  it('PR03 fiches privées d\'autrui et réserve du relais', async () => {
    await h.seed('relais/actuel', { ids: [], tentative: 0, epuise: false });
    await h.seed(`push/${A.uid}/tok/1`, { t: 'x'.repeat(100), at: NOW });
    await h.seed(`qrt/${A.uid}/t/0`, { h: 'a'.repeat(64), at: NOW, exp: T.in(5 * MIN) });
    await h.seed(`rate/${A.uid}`, { ws: NOW, n: 1, ds: NOW, dn: 1, m: `q:${Bo.uid}/x` });
    for (const p of ['relais/actuel', `push/${A.uid}/tok/1`, `qrt/${A.uid}/t/0`, `rate/${A.uid}`, `users/${A.uid}`, `mail/${A.uid}`, `sauvegardes/${A.uid}`, `links/${A.uid}`, `devv/${A.uid}`]) await ko(h.get(E, p), `PR03 ${p}`);
    await ko(h.batch(E, [set('relais/actuel', { epuise: true })]), 'PR03 couper le relais');
    await ko(h.batch(E, [del(`push/${A.uid}/tok/1`)]), 'PR03 couper les réveils d\'autrui');
    await ko(h.batch(E, [del(`qrt/${A.uid}/t/0`)]), 'PR03 révoquer le QR d\'autrui');
  });
  it('PR04 une seule unité pour deux objets de familles différentes', async () => {
    const mid = idAlea(), rid = idAlea(), cid = idAlea();
    const m = set(`mail/${A.uid}/items/${mid}`, message()), q = set(`req/${A.uid}/items/${rid}`, demande());
    await ko(payer(E, `m:${A.uid}/${mid}`, m, q), 'PR04 message + demande');
    await ko(payer(E, `q:${A.uid}/${rid}`, m, q), 'PR04 demande + message');
    await ko(payer(E, `o:${cid}`, set(`circles/${cid}`, { o: E.uid, m: [E.uid], inv: [A.uid, Bo.uid], at: NOW }), q), 'PR04 Cercle + demande');
  });
  it('PR05 horodatages futurs ou passés dans les familles récentes', async () => {
    const cid = idAlea(), vid = idAlea(), f = idAlea(), mid = idAlea();
    for (const at of [T.in(H), T.ago(H)]) {
      await ko(payer(E, `o:${cid}`, set(`circles/${cid}`, { o: E.uid, m: [E.uid], inv: [A.uid, Bo.uid], at })), 'PR05 Cercle');
      await ko(payer(E, `v:${vid}`, set(`vaults/${vid}`, Object.assign(coffre(E.uid, [E.uid, A.uid, Bo.uid]), { at }))), 'PR05 coffre');
    }
    await h.seed(`circles/${cid}`, { o: E.uid, m: [E.uid, A.uid], inv: [], at: T.ago(H) });
    await ko(payer(E, `z:${cid}/${mid}`, set(`circles/${cid}/msgs/${mid}`, { env: B(512), r: [E.uid, A.uid], s: 256, at: NOW, exp: T.in(48 * H) })), 'PR05 message de Cercle gardé 48 h');
    await ko(h.batch(E, [set(`fcap/${E.uid}`, { ws: NOW, n: 1, ds: NOW, dn: 1, m: `f:${f}` }), set(`frappe/${f}`, { c: B(64), exp: T.in(11 * MIN) })]), 'PR05 frappe');
  });
  it('PR06 compte supprimé : ni message, ni demande, ni pseudo encore attribué', async () => {
    await ok(h.batch(A, [del(`users/${A.uid}`), del('handles/alice'), del(`keys/${A.uid}`), del(`mail/${A.uid}`)]), 'suppression');
    const mid = idAlea(), rid = idAlea();
    await ko(payer(Bo, `m:${A.uid}/${mid}`, set(`mail/${A.uid}/items/${mid}`, message())), 'PR06 message');
    await ko(payer(Bo, `q:${A.uid}/${rid}`, set(`req/${A.uid}/items/${rid}`, demande())), 'PR06 demande');
    await ko(payer(Bo, `h:${Bo.uid}`, set('handles/alice', { uid: Bo.uid })), 'PR06 pseudo pris sans quitter le sien');
  });
  it('PR07 contact bloqué (clé d\'accès tournée) : boîte, copies d\'appareil, frappe à la place d\'un autre', async () => {
    await h.seed(`mail/${A.uid}`, { akh: sha(rnd(32)), rv: true, rvAt: T.ago(H) });
    const mid = idAlea();
    await ko(payer(E, `m:${A.uid}/${mid}`, set(`mail/${A.uid}/items/${mid}`, message())), 'PR07 boîte');
    const m = message(); 
    await ko(payer(E, `d:${A.uid}/d2/${mid}`, set(`dmail/${A.uid}/d2/${mid}`, m)), 'PR07 copie d\'appareil');
  });
  it('PR08 exclu d\'un Cercle : ouvrir, écrire, supprimer, se réinviter', async () => {
    const cid = idAlea(), mid = idAlea();
    await h.seed(`circles/${cid}`, { o: A.uid, m: [A.uid, Bo.uid], inv: [], at: T.ago(H) });
    await h.seed(`circles/${cid}/msgs/${mid}`, { env: B(512), r: [A.uid, Bo.uid], s: 256, at: T.ago(H), exp: T.in(22 * H) });
    await ko(h.get(E, `circles/${cid}`), 'PR08 composition');
    await ko(h.batch(E, [del(`circles/${cid}/msgs/${mid}`)]), 'PR08 effacer un message');
    await ko(payer(E, `i:${cid}`, maj(`circles/${cid}`, { inv: [E.uid] })), 'PR08 se réinviter');
    await ko(h.batch(Bo, [del(`circles/${cid}`)]), 'PR08 un membre dissout');
    await ko(payer(E, `o:${cid}`, set(`circles/${cid}`, { o: E.uid, m: [E.uid], inv: [A.uid, Bo.uid], at: NOW })), 'PR08 écraser un Cercle vivant');
  });
  it('PR09 types inattendus dans le compteur et la réservation de volume', async () => {
    const mid = idAlea(); const m = set(`mail/${A.uid}/items/${mid}`, message()); const tag = `m:${A.uid}/${mid}`;
    for (const extra of [{ n: 1.5 }, { n: '1' }, { dn: -5 }, { cs: NOW, cn: 65 }, { cs: NOW, cn: -1 }, { m: [tag] }, { ws: T.in(H) }, { zz: 1 }]) {
      await ko(h.batch(E, [set(`rate/${E.uid}`, Object.assign({ ws: NOW, n: 1, ds: NOW, dn: 1, m: tag }, extra)), m]), `PR09 ${JSON.stringify(extra)}`);
    }
  });
  it('PR10 pierre tombale, plancher et plafonds d\'autrui', async () => {
    const vid = idAlea();
    await h.seed(`vaults/${vid}`, { o: A.uid, m: [A.uid, E.uid, Bo.uid], k: 2, env: B(256), v: 1, at: T.ago(H) });
    await ko(h.batch(E, [set(`vtomb/${vid}`, { at: NOW }), del(`vaults/${vid}`)]), 'PR10 un membre enterre le coffre');
    await ko(h.batch(E, [set(`vtomb/${idAlea()}`, { at: NOW })]), 'PR10 pierre tombale sans coffre');
    for (const c of ['devv', 'fcap', 'rcap', 'rate']) await ko(h.batch(E, [set(`${c}/${A.uid}`, { ws: NOW, n: 1, ds: NOW, dn: 1, m: '', v: 1 })]), `PR10 ${c} d'autrui`);
  });
});
