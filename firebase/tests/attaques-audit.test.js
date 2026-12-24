'use strict';
/*
 * Luzelle — attaques de l'AUDIT INDÉPENDANT (déc. 2026), absentes de la batterie d'origine.
 *   « Xnn » : attaque. Elle DOIT être refusée. Un test en échec = une attaque qui PASSE = une faille.
 *   « Xnn (RÉSIDUEL) » : attaque qu'aucune règle ne peut fermer sans casser une fonction voulue
 *   (justification dans le titre et dans docs/ATTAQUES.md) ; le test vérifie alors les BORNES qui
 *   restent garanties, pas la faille elle-même.
 * Corrections : branche feat/fix-serveur (voir « Suivi des corrections serveur » dans
 * docs/audit/RAPPORT-AUDIT-2026-12-22.md). Rejoué sur le moteur local ET l'émulateur officiel (CI).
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
const vivants = () => [['at', '>', T.ago(23.75 * H)]];
const rnd = (n) => Bhex(crypto.randomBytes(n).toString('hex'));
const idAlea = () => crypto.randomBytes(16).toString('base64url');
const ms = (v) => (v && v.ms !== undefined ? v.ms : v.toMillis());
const AK = { [A.uid]: rnd(32), [Bo.uid]: rnd(32), [C.uid]: rnd(32), [D.uid]: rnd(32), [E.uid]: rnd(32) };

const ko = async (p, msg) => { const r = await p; assert.ok(!r.ok, `FAILLE ${msg} — attendu REFUSÉ, mais AUTORISÉ`); };
const okPrep = async (p, msg) => { const r = await p; assert.ok(r.ok, `préparation ${msg} refusée : ${r.why}`); };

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

async function monde() {
  await h.clear();
  for (const [u, name] of [[A, 'alice'], [Bo, 'bob'], [C, 'carol'], [D, 'dave'], [E, 'eve']]) {
    await h.seed(`users/${u.uid}`, { handle: name, age15: true, createdAt: T.ago(24 * H) });
    await h.seed(`handles/${name}`, { uid: u.uid });
    await h.seed(`keys/${u.uid}`, paquet());
    await h.seed(`mail/${u.uid}`, { akh: sha(AK[u.uid]), rv: true, rvAt: T.ago(24 * H) });
  }
  for (let k = 0; k < 20; k++) await h.seed(`keys/${Bo.uid}/otpk/${k}`, { pk: B(33, 9) });
}

before(async () => { h = await creerHarnais(); console.log(`# moteur de règles : ${h.mode}`); });
after(async () => { await h.close(); });
beforeEach(monde);

// =====================================================================
describe('Audit : quotas et déni de service par facture (doivent ÉCHOUER)', () => {
  it('X01 morceaux en double par zéro initial (« 0 » et « 00 ») : 2 morceaux pour 1 réservé', async () => {
    const bid = idAlea();
    await okPrep(h.batch(E, [
      { op: 'set', path: `blobs/${bid}`, data: { o: E.uid, n: 1, r: [lecteur(A.uid, bid)], at: NOW, exp: T.in(23.5 * H) } },
      await rateOp(E.uid, `b:${bid}`, 1),
    ]), 'en-tête n=1');
    const ent = await h.raw(`blobs/${bid}`);
    await okPrep(h.batch(E, [{ op: 'set', path: `blobs/${bid}/c/0`, data: { d: B(262144), at: NOW, exp: ent.exp } }]), 'morceau 0');
    await ko(h.batch(E, [{ op: 'set', path: `blobs/${bid}/c/00`, data: { d: B(262144), at: NOW, exp: ent.exp } }]), 'X01 morceau « 00 » non réservé');
    await ko(h.batch(E, [{ op: 'set', path: `blobs/${bid}/c/01`, data: { d: B(262144), at: NOW, exp: ent.exp } }]), 'X01 morceau « 01 »');
  });

  it('X02 écritures illimitées sans unité de quota (épuiser les 20 000 écritures/jour du projet Spark)', async () => {
    // Un seul compte vérifié, aucune unité dépensée : 150 mises à jour de sa liste d'appareils,
    // de son pseudo d'étiquette de compteur, de sa boîte… (ici devs/{uid}, v+1 à chaque fois).
    await okPrep(h.batch(E, [
      { op: 'set', path: `devs/${E.uid}`, data: { l: B(64), sig: B(64), v: 1, at: NOW } },
      { op: 'set', path: `devv/${E.uid}`, data: { v: 1 } },
      await rateOp(E.uid, `l:${E.uid}`),
    ]), 'liste v1 (payée)');
    let passees = 0;
    for (let v = 2; v <= 151; v++) {
      const r = await h.batch(E, [
        { op: 'set', path: `devs/${E.uid}`, data: { l: B(2048), sig: B(64), v, at: NOW } },
        { op: 'set', path: `devv/${E.uid}`, data: { v } },
      ]);
      if (r.ok) passees++;
    }
    // Autres réécritures « sans effet » autrefois gratuites : paquet de clés identique, profil
    // identique, effacement répété d'une étiquette déjà vide.
    for (let i = 0; i < 20; i++) {
      if ((await h.batch(E, [{ op: 'update', path: `keys/${E.uid}`, data: { reg: 1234 } }])).ok) passees++;
      if ((await h.batch(E, [{ op: 'update', path: `users/${E.uid}`, data: { handle: 'eve' } }])).ok) passees++;
      if ((await h.batch(E, [{ op: 'update', path: `rate/${E.uid}`, data: { m: '' } }])).ok) passees++;
    }
    for (let i = 0; i < 50; i++) {
      const r = await h.batch(E, [{ op: 'update', path: `mail/${E.uid}`, data: { akh: sha(rnd(32)) } }]);
      if (r.ok) passees++;
    }
    // Une seule passe : le premier effacement de l'étiquette (une fois, sans contrepartie).
    assert.ok(passees <= 1, `FAILLE X02 — ${passees} écritures gratuites acceptées d'affilée (aucun plafond hors « unités »)`);
  });

  it('X03 lectures illimitées : télécharger 500 fois le même morceau (sortie réseau 10 Gio/mois du forfait Spark)', async () => {
    const bid = idAlea();
    await h.seed(`blobs/${bid}`, { o: A.uid, n: 1, r: [lecteur(Bo.uid, bid)], at: T.ago(MIN), exp: T.in(23 * H) });
    await h.seed(`blobs/${bid}/c/0`, { d: B(262144), at: T.ago(MIN), exp: T.in(23 * H) });
    await okPrep(h.get(Bo, `blobs/${bid}/c/0`), 'lecture par le destinataire déclaré');
    await okPrep(h.get(A, `blobs/${bid}/c/0`), 'lecture par l\'expéditeur (propriétaire)');
    let lus = 0;
    for (let i = 0; i < 500; i++) if ((await h.get(E, `blobs/${bid}/c/0`)).ok) lus++;
    assert.ok(lus < 100, `FAILLE X03 — ${lus} lectures de 256 Kio par un tiers sans aucun plafond (≈ ${(lus / 4).toFixed(0)} Mio)`);
  });

  it('X04 Cercle : le responsable change les invitations en boucle sans unité (spam, écritures gratuites)', async () => {
    const cid = idAlea();
    await h.seed(`circles/${cid}`, { o: E.uid, m: [E.uid], inv: [A.uid, Bo.uid], at: T.ago(H) });
    let n = 0;
    const cibles = [[A.uid, Bo.uid], [C.uid, D.uid], [A.uid, C.uid], [Bo.uid, D.uid]];
    for (let i = 0; i < 80; i++) {
      const r = await h.batch(E, [{ op: 'update', path: `circles/${cid}`, data: { inv: cibles[i % 4] } }]);
      if (r.ok) n++;
    }
    assert.ok(n < 61, `FAILLE X04 — ${n} changements d'invitations gratuits`);
  });

  it('X05 pseudos : changer de pseudo en boucle sans unité (squat, écritures gratuites)', async () => {
    let cur = 'eve', n = 0;
    for (let i = 0; i < 70; i++) {
      const next = `eve_${i}`;
      const r = await h.batch(E, [
        { op: 'set', path: `handles/${next}`, data: { uid: E.uid } },
        { op: 'update', path: `users/${E.uid}`, data: { handle: next } },
        { op: 'delete', path: `handles/${cur}` },
      ]);
      if (r.ok) { n++; cur = next; }
    }
    assert.ok(n < 61, `FAILLE X05 — ${n} changements de pseudo gratuits`);
  });

  it('X06 énumérer les prékeys à usage unique par lecture unitaire (0..999), sans unité', async () => {
    let lus = 0;
    for (let k = 0; k < 20; k++) if ((await h.get(E, `keys/${Bo.uid}/otpk/${k}`)).ok) lus++;
    assert.ok(lus <= 1, `FAILLE X06 — ${lus} prékeys lues une à une par un tiers (la limite de liste à 1 est contournée)`);
  });
});

// =====================================================================
describe('Audit : escalades (doivent ÉCHOUER)', () => {
  // X07-X08 (AUD-05) : la chaîne d'attaque était « lire l'autorisation → y lire mid → lire le document
  // chez Carol (champ ak) → écrire chez Carol ». Corrigé : l'autorisation ne contient plus que
  // mh = SHA-256(mid) (mid = 128 bits aléatoires : aucune inversion possible) ; le bénéficiaire ne
  // peut plus y inscrire mid en clair ; sans mid, Alice ne peut ni lire ni lister la boîte de Carol.
  async function transfertLegitime() {
    const gid = idAlea(), mid = idAlea(), r = rnd(32);
    await h.seed(`grants/${gid}`, { a: A.uid, b: Bo.uid, c: C.uid, fp: B(32), sig: B(64), at: T.ago(MIN), exp: T.in(9 * MIN), u: false });
    await okPrep(h.batch(Bo, [
      { op: 'set', path: `mail/${C.uid}/items/${mid}`, data: { env: B(1024), ak: AK[C.uid], rh: sha(r), at: NOW, exp: T.in(23.5 * H), st: 's', g: gid } },
      { op: 'update', path: `grants/${gid}`, data: { u: true, mh: shaTxt(mid) } },
      await rateOp(Bo.uid, `m:${C.uid}/${mid}`),
    ]), 'transfert légitime de Bob vers Carol');
    return { gid, mid };
  }
  it('X07 partage : l\'auteur lit l\'autorisation, apprend le mid du transfert et lit la CLÉ D\'ACCÈS de la boîte du destinataire', async () => {
    const { gid } = await transfertLegitime();
    const g = await h.get(A, `grants/${gid}`);
    assert.ok(g.ok, 'lecture de l\'autorisation par son auteur');
    const vu = await h.raw(`grants/${gid}`); // ce que l'auteur reçoit
    assert.ok(!('mid' in vu), 'FAILLE X07 — l\'autorisation révèle encore mid à son auteur');
    assert.deepEqual(Object.keys(vu).sort(), ['a', 'at', 'b', 'c', 'exp', 'fp', 'mh', 'sig', 'u'], 'champs de l\'autorisation consommée');
    await ko(h.list(A, `mail/${C.uid}/items`, { limit: 200 }), 'X07 Alice cherche le document chez Carol (liste)');
  });

  it('X08 … puis écrit chez Carol sans être son contact (clé d\'accès volée)', async () => {
    // La fuite ne peut pas être rétablie : consommation avec mid en clair, ou avec les deux, refusée.
    const gid = idAlea(), mid = idAlea(), r = rnd(32);
    await h.seed(`grants/${gid}`, { a: A.uid, b: Bo.uid, c: C.uid, fp: B(32), sig: B(64), at: T.ago(MIN), exp: T.in(9 * MIN), u: false });
    const item = { op: 'set', path: `mail/${C.uid}/items/${mid}`, data: { env: B(1024), ak: AK[C.uid], rh: sha(r), at: NOW, exp: T.in(23.5 * H), st: 's', g: gid } };
    await ko(h.batch(Bo, [item, { op: 'update', path: `grants/${gid}`, data: { u: true, mid } }, await rateOp(Bo.uid, `m:${C.uid}/${mid}`)]), 'X08 mid en clair dans l\'autorisation');
    await ko(h.batch(Bo, [item, { op: 'update', path: `grants/${gid}`, data: { u: true, mh: shaTxt(mid), mid } }, await rateOp(Bo.uid, `m:${C.uid}/${mid}`)]), 'X08 mh et mid');
    // Sans la clé d'accès (qu'Alice n'a plus aucun moyen de lire), le dépôt chez Carol est refusé.
    await ko(h.batch(A, [
      { op: 'set', path: `mail/${C.uid}/items/${idAlea()}`, data: { env: B(1024), ak: rnd(32), rh: sha(r), at: NOW, exp: T.in(23.5 * H), st: 's' } },
      await rateOp(A.uid, `m:${C.uid}/x`),
    ]), 'X08 dépôt chez Carol sans sa clé d\'accès');
  });

  it('X09 coffre : UN membre (sans les k-1 autres) supprime le coffre partagé', async () => {
    const vid = idAlea();
    await h.seed(`vaults/${vid}`, { o: A.uid, m: [A.uid, Bo.uid, C.uid, D.uid, E.uid], k: 3, env: B(4096), v: 1, at: T.ago(H) });
    await ko(h.batch(E, [{ op: 'delete', path: `vaults/${vid}` }]), 'X09 suppression unilatérale du coffre 3 sur 5');
    await ko(h.batch(E, [{ op: 'delete', path: `vaults/${vid}` }, { op: 'set', path: `vtomb/${vid}`, data: { at: NOW } }]), 'X09 avec pierre tombale');
  });

  it('X10 coffre : UN membre écrase le contenu chiffré (v+1) sans unité ni accord des autres', async () => {
    const vid = idAlea();
    await h.seed(`vaults/${vid}`, { o: A.uid, m: [A.uid, Bo.uid, C.uid, D.uid, E.uid], k: 3, env: B(4096), v: 1, at: T.ago(H) });
    await ko(h.batch(E, [{ op: 'update', path: `vaults/${vid}`, data: { env: B(65536, 0), v: 2, at: NOW } }]), 'X10 écrasement');
    await ko(h.batch(E, [{ op: 'update', path: `vaults/${vid}`, data: { env: B(65536, 0), v: 2, at: NOW } }, await rateOp(E.uid, `e:${vid}`)]), 'X10 écrasement payé');
    await ko(h.batch(A, [{ op: 'update', path: `vaults/${vid}`, data: { env: B(65536, 0), v: 2, at: NOW } }, await rateOp(A.uid, `e:${vid}`)]), 'X10 écrasement par le créateur');
  });

  it('X11 coffre : suppression puis RECRÉATION au même identifiant (substitution, retour à v=1)', async () => {
    const vid = idAlea();
    await h.seed(`vaults/${vid}`, { o: A.uid, m: [A.uid, Bo.uid, C.uid, D.uid, E.uid], k: 3, env: B(4096), v: 7, at: T.ago(H) });
    // Un membre ne supprime plus (X09) ; le créateur supprime en posant une pierre tombale.
    await ko(h.batch(A, [{ op: 'delete', path: `vaults/${vid}` }]), 'X11 suppression sans pierre tombale');
    await okPrep(h.batch(A, [{ op: 'delete', path: `vaults/${vid}` }, { op: 'set', path: `vtomb/${vid}`, data: { at: NOW } }]), 'suppression par le créateur');
    await ko(h.batch(E, [
      { op: 'set', path: `vaults/${vid}`, data: { o: E.uid, m: [E.uid, A.uid, Bo.uid], k: 2, env: B(4096), v: 1, at: NOW } },
      await rateOp(E.uid, `v:${vid}`),
    ]), 'X11 recréation au même vid');
    await ko(h.batch(A, [
      { op: 'set', path: `vaults/${vid}`, data: { o: A.uid, m: [E.uid, A.uid, Bo.uid], k: 2, env: B(4096), v: 1, at: NOW } },
      await rateOp(A.uid, `v:${vid}`),
    ]), 'X11 recréation par le créateur lui-même');
  });

  it('X12 ouverture de coffre : reprise d\'un identifiant d\'ouverture expiré, les parts d\'autrui redeviennent lisibles', async () => {
    const vid = idAlea(), oid = idAlea();
    await h.seed(`vaults/${vid}`, { o: A.uid, m: [A.uid, Bo.uid, C.uid, D.uid, E.uid], k: 3, env: B(4096), v: 1, at: T.ago(H) });
    await h.seed(`vaults/${vid}/opens/${oid}`, { by: A.uid, at: T.ago(20 * MIN), exp: T.ago(10 * MIN) });
    await h.seed(`vaults/${vid}/opens/${oid}/parts/${Bo.uid}`, { env: B(4096), at: T.ago(15 * MIN) });
    await okPrep(h.batch(E, [{ op: 'delete', path: `vaults/${vid}/opens/${oid}` }]), 'Eve purge l\'ouverture expirée d\'Alice');
    await okPrep(h.batch(E, [
      { op: 'set', path: `vaults/${vid}/opens/${oid}`, data: { by: E.uid, at: NOW, exp: T.in(9.5 * MIN) } },
      await rateOp(E.uid, `w:${vid}/${oid}`),
    ]), 'Eve recrée la même ouverture');
    await ko(h.get(E, `vaults/${vid}/opens/${oid}/parts/${Bo.uid}`), 'X12 Eve lit la part que Bob a déposée pour Alice');
    const o = await h.raw(`vaults/${vid}/opens/${oid}`);
    await ko(h.list(E, `vaults/${vid}/opens/${oid}/parts`, { limit: 12, where: [['at', '>=', T.ago(H)]] }), 'X12 Eve liste les parts anciennes');
    await okPrep(h.list(E, `vaults/${vid}/opens/${oid}/parts`, { limit: 12, where: [['at', '>=', o.at]] }), 'liste bornée à son ouverture');
  });

  it('X13 appareils : retour arrière de la liste signée par suppression puis recréation (v=1)', async () => {
    await h.seed(`devs/${Bo.uid}`, { l: B(64), sig: B(64), v: 5, at: T.ago(H) });
    // Suppression seule refusée : le plancher devv/{uid} doit retenir la version supprimée.
    await ko(h.batch(Bo, [{ op: 'delete', path: `devs/${Bo.uid}` }]), 'X13 suppression sans plancher');
    await ko(h.batch(Bo, [{ op: 'delete', path: `devs/${Bo.uid}` }, { op: 'set', path: `devv/${Bo.uid}`, data: { v: 1 } }]), 'X13 plancher sous-évalué');
    await okPrep(h.batch(Bo, [{ op: 'delete', path: `devs/${Bo.uid}` }, { op: 'set', path: `devv/${Bo.uid}`, data: { v: 5 } }]), 'suppression (le plancher retient v5)');
    const v1 = [{ op: 'set', path: `devs/${Bo.uid}`, data: { l: B(64, 1), sig: B(64, 1), v: 1, at: NOW } }, await rateOp(Bo.uid, `l:${Bo.uid}`)];
    await ko(h.batch(Bo, v1), 'X13 liste v1 rejouée après v5');
    await ko(h.batch(Bo, [...v1, { op: 'set', path: `devv/${Bo.uid}`, data: { v: 1 } }]), 'X13 liste v1 + plancher ramené à 1');
    await ko(h.batch(Bo, [{ op: 'delete', path: `devv/${Bo.uid}` }]), 'X13 suppression du plancher');
    await okPrep(h.batch(Bo, [
      { op: 'set', path: `devs/${Bo.uid}`, data: { l: B(64, 1), sig: B(64, 1), v: 6, at: NOW } },
      { op: 'set', path: `devv/${Bo.uid}`, data: { v: 6 } }, await rateOp(Bo.uid, `l:${Bo.uid}`),
    ]), 'nouvelle liste légitime en v6');
  });

  it('X14 retrait : contenu « effacé » remplacé par une chaîne vide (confusion de type)', async () => {
    const mid = idAlea(), r = rnd(32);
    await h.seed(`mail/${Bo.uid}/items/${mid}`, { env: B(1024), ak: AK[Bo.uid], rh: sha(r), at: T.ago(MIN), exp: T.in(23 * H), st: 's' });
    await ko(h.batch(A, [{ op: 'update', path: `mail/${Bo.uid}/items/${mid}`, data: { st: 'r', rr: r, env: '' } }]), 'X14 env = "" (texte)');
  });

  it('X15 coffre : création avec doublons dans la composition (seuil k atteint par une seule personne)', async () => {
    const vid = idAlea();
    await ko(h.batch(E, [
      { op: 'set', path: `vaults/${vid}`, data: { o: E.uid, m: [E.uid, E.uid, E.uid, A.uid], k: 3, env: B(4096), v: 1, at: NOW } },
      await rateOp(E.uid, `v:${vid}`),
    ]), 'X15 m avec doublons');
  });
});

// =====================================================================
describe('Audit : fuites de métadonnées et conservation (doivent ÉCHOUER)', () => {
  // RÉSIDUEL (AUD-15, faible) : chaque contact doit lire la liste signée et les paquets des appareils
  // liés pour chiffrer vers eux ; les règles ne connaissent pas les contacts (le graphe social n'est
  // jamais stocké en clair) et un chemin-capacité dérivé de la clé d'accès casserait à chaque
  // rotation. Restent garantis : rien d'écrivable par un tiers, aucun nom d'appareil, l'historique de
  // version (devv) illisible par autrui, les prékeys à usage unique non énumérables (X06).
  it('X16 (RÉSIDUEL) tout compte vérifié lit la liste d\'appareils d\'autrui — bornes garanties', async () => {
    await h.seed(`devs/${Bo.uid}`, { l: B(256), sig: B(64), v: 4, at: T.ago(H) });
    await h.seed(`devv/${Bo.uid}`, { v: 4 });
    await ko(h.get(E, `devv/${Bo.uid}`), 'X16 plancher de version lu par un tiers');
    await ko(h.batch(E, [{ op: 'set', path: `devs/${Bo.uid}`, data: { l: B(64), sig: B(64), v: 5, at: NOW } }, { op: 'set', path: `devv/${Bo.uid}`, data: { v: 5 } }, await rateOp(E.uid, `l:${Bo.uid}`)]), 'X16 écriture par un tiers');
    await ko(h.list(E, 'devs', { limit: 10 }), 'X16 énumération des listes');
  });
  it('X17 (RÉSIDUEL) tout compte vérifié sonde les appareils liés d\'autrui — bornes garanties', async () => {
    await h.seed(`keys/${Bo.uid}/dev/2`, { ik: B(33), spk: B(33), spkId: 1, spkSig: B(64), pq: B(1569), pqId: 1, pqSig: B(64), reg: 5 });
    await ko(h.list(E, `keys/${Bo.uid}/dev`, { limit: 10 }), 'X17 énumération');
    await ko(h.batch(E, [{ op: 'delete', path: `keys/${Bo.uid}/dev/2` }]), 'X17 effacement par un tiers');
    await ko(h.get(E, `keys/${Bo.uid}/otpk/0`), 'X17 prékeys unitaires (X06)');
  });
  it('X18 pièce jointe : l\'en-tête révèle l\'uid de l\'expéditeur (o) à quiconque connaît bid (scellement de l\'expéditeur annulé)', async () => {
    const bid = idAlea();
    await h.seed(`blobs/${bid}`, { o: A.uid, n: 1, at: T.ago(MIN), exp: T.in(23 * H) });
    await ko(h.get(Bo, `blobs/${bid}`), 'X18 lecture de o par le destinataire');
  });
  it('X19 Cercle : un membre liste des messages de PLUS de 24 h (la liste ignore le délai imposé à get)', async () => {
    const cid = idAlea(), mid = idAlea();
    await h.seed(`circles/${cid}`, { o: A.uid, m: [A.uid, Bo.uid, C.uid], inv: [], at: T.ago(48 * H) });
    await h.seed(`circles/${cid}/msgs/${mid}`, { env: B(3072), r: [A.uid, Bo.uid, C.uid], s: 1024, at: T.ago(30 * H), exp: T.ago(6 * H) });
    await ko(h.list(C, `circles/${cid}/msgs`, { limit: 200 }), 'X19 liste sans délai');
    await ko(h.list(C, `circles/${cid}/msgs`, { limit: 200, where: [['at', '>', T.ago(30 * H)]] }), 'X19 liste bornée à 30 h');
    await okPrep(h.list(C, `circles/${cid}/msgs`, { limit: 200, where: vivants() }), 'liste bornée à moins de 24 h');
  });
  it('X20 copies d\'appareil lié (dmail) : listables après 24 h, et AUCUNE politique TTL (d2..d5)', async () => {
    const fs = require('fs'), path = require('path');
    const idx = JSON.parse(fs.readFileSync(path.join(__dirname, '..', 'firestore.indexes.json'), 'utf8'));
    const ttl = new Set(idx.fieldOverrides.filter(f => f.ttl).map(f => f.collectionGroup));
    const manquants = ['d2', 'd3', 'd4', 'd5', 'opens', 'parts', 'links'].filter(g => !ttl.has(g));
    assert.equal(manquants.length, 0, `FAILLE X20 — pas de TTL pour : ${manquants.join(', ')}`);
  });
  // RÉSIDUEL (AUD-19, info) : l'invité doit voir QUI est dans le Cercle pour consentir en
  // connaissance de cause (même choix que les messageries de groupe). Restent garantis : il ne lit
  // ni ne liste aucun message, ne modifie pas la composition, et perd l'accès s'il décline.
  it('X21 (RÉSIDUEL) invité (pas encore accepté) lit la composition — bornes garanties', async () => {
    const cid = idAlea(), mid = idAlea();
    await h.seed(`circles/${cid}`, { o: A.uid, m: [A.uid, Bo.uid, C.uid], inv: [E.uid], at: T.ago(H) });
    await h.seed(`circles/${cid}/msgs/${mid}`, { env: B(3072), r: [A.uid, Bo.uid, C.uid], s: 1024, at: T.ago(MIN), exp: T.in(23 * H) });
    await ko(h.get(E, `circles/${cid}/msgs/${mid}`), 'X21 lecture d\'un message avant d\'accepter');
    await ko(h.list(E, `circles/${cid}/msgs`, { limit: 10, where: vivants() }), 'X21 liste avant d\'accepter');
    await ko(h.batch(E, [{ op: 'update', path: `circles/${cid}`, data: { m: [A.uid, Bo.uid, C.uid, E.uid, D.uid], inv: [] } }, await rateOp(E.uid, `i:${cid}`)]), 'X21 entrer avec un complice');
    await okPrep(h.batch(E, [{ op: 'update', path: `circles/${cid}`, data: { inv: [] } }, await rateOp(E.uid, `i:${cid}`)]), 'l\'invité décline');
    await ko(h.get(E, `circles/${cid}`), 'X21 composition relue après avoir décliné');
  });
});
