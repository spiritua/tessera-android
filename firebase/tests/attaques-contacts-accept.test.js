'use strict';
/*
 * Luciole — demande de contact par @pseudo, de bout en bout, lot par lot EXACTEMENT comme
 * FirebaseTransport les envoie (bogue « demande impossible à accepter » du 23/12/2026) :
 *   Alice (demandeuse)                         Bob (destinataire)
 *   1. lookupHandle  : get handles/{bob}
 *   2. fetchIdentityKey / fetchKeys : get keys/{bob}
 *      consumeOneTime : list keys/{bob}/otpk (limit 1) + lot {rate k:bob/kid, delete otpk/kid}
 *                       idem otpq (j:bob/kid) ; stock vide → prékeys de dernier recours
 *   3. sendContactRequest : lot {rate q:bob/rid, set req/{bob}/items/{rid}}
 *                                              4. list req/{bob}/items (limit 50), get keys/{alice},
 *                                                 get handles/{alice}, delete req/{bob}/items/{rid}
 *                                              5. acceptRequest → sendControl(ACCEPT) :
 *                                                 lot {rate m:alice/mid, set mail/{alice}/items/{mid}}
 *   6. inbox : list mail/{alice}/items (limit 200), delete de l'acceptation
 * Cas réel : un des deux comptes a « remplacé la clé du compte » (nouvelle identité, nouvelle clé
 * d'accès de boîte) entre la demande et l'acceptation.
 *   « LCxx » : usage légitime, DOIT passer.   « ACxx » : lot fautif ou attaque, DOIT échouer.
 */
const { describe, it, before, beforeEach, after } = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('crypto');
const { creerHarnais, T, B, Bhex, MIN, H, NOW } = require('./lib/harnais');

let h;
const A = { uid: 'G5jPhzxMRSWNpihwY1B3' };   // Alice, forme d'un uid Firebase réel
const Bo = { uid: 'Q7kLm2NpRsTuVwXyZ0a1' };  // Bob
const AG = { uid: Bo.uid, provider: 'google.com' }; // Bob connecté par Google
const E = { uid: 'eve0000001' };
const sha = (b) => Bhex(crypto.createHash('sha256').update(Buffer.from(b.u8)).digest('hex'));
const rnd = (n) => Bhex(crypto.randomBytes(n).toString('hex'));
const idAlea = () => crypto.randomBytes(16).toString('base64url');
const ms = (v) => (v && v.ms !== undefined ? v.ms : v.toMillis());

const ok = async (p, msg) => { const r = await p; assert.ok(r.ok, `${msg} — attendu AUTORISÉ, refusé : ${r.why}`); };
const ko = async (p, msg) => { const r = await p; assert.ok(!r.ok, `${msg} — attendu REFUSÉ, mais AUTORISÉ`); };

/** Compteur réécrit en entier, comme FirebaseTransport.commitWithQuota (cs/cn recopiés). */
async function rateOp(uid, tag) {
  const cur = await h.raw(`rate/${uid}`);
  if (!cur) return { op: 'set', path: `rate/${uid}`, data: { ws: NOW, n: 1, ds: NOW, dn: 1, m: tag } };
  const now = Date.now();
  const w = now >= ms(cur.ws) + 10 * MIN ? { ws: NOW, n: 1 } : { ws: T.at(ms(cur.ws)), n: cur.n + 1 };
  const d = now >= ms(cur.ds) + 24 * H ? { ds: NOW, dn: 1 } : { ds: T.at(ms(cur.ds)), dn: cur.dn + 1 };
  const v = cur.cs !== undefined ? { cs: T.at(ms(cur.cs)), cn: cur.cn } : {};
  return { op: 'set', path: `rate/${uid}`, data: Object.assign(w, d, v, { m: tag }) };
}

const paquet = (ikFill, ikAt) => ({
  ik: B(33, ikFill), ikAt, spk: B(33, ikFill + 1), spkId: 1000 + ikFill, spkSig: B(64, 3), pq: B(1569, 4), pqId: 2000 + ikFill, pqSig: B(64, 5), reg: 1234,
});
const exp = () => T.in(23 * H + 50 * MIN);   // exp24() du client : maintenant + 23 h 50

/** Compte entièrement mis en service (AccountSetup.finish) : profil, pseudo, clés, 3 prékeys, boîte. */
async function compte(u, pseudo, ak, ikFill, nbPrekeys = 3) {
  await h.seed(`users/${u.uid}`, { handle: pseudo, age15: true, createdAt: T.ago(2 * H) });
  await h.seed(`handles/${pseudo}`, { uid: u.uid });
  await h.seed(`keys/${u.uid}`, paquet(ikFill, T.ago(2 * H)));
  for (let k = 0; k < nbPrekeys; k++) {
    await h.seed(`keys/${u.uid}/otpk/${k}`, { pk: B(33, 6) });
    await h.seed(`keys/${u.uid}/otpq/${k}`, { pk: B(1569, 8), sig: B(64, 9) });
  }
  await h.seed(`mail/${u.uid}`, { akh: sha(ak), rv: true, rvAt: T.ago(2 * H) });
}

/** Prékey à usage unique consommée comme FirebaseTransport.consumeOneTime (list limit 1 puis lot payé). */
async function consommer(user, owner, kind) {
  const l = await h.list(user, `keys/${owner}/${kind}`, { limit: 1 });
  assert.ok(l.ok, `liste ${kind} (limit 1) refusée : ${l.why}`);
  // Premier document (ordre des identifiants) : le harnais ne renvoie pas les documents, on le relit.
  let kid = null;
  for (let k = 0; k < 10 && kid === null; k++) if (await h.raw(`keys/${owner}/${kind}/${k}`)) kid = String(k);
  if (kid === null) return null;                        // stock vide : dernier recours
  const tag = (kind === 'otpk' ? 'k:' : 'j:') + `${owner}/${kid}`;
  await ok(h.batch(user, [await rateOp(user.uid, tag), { op: 'delete', path: `keys/${owner}/${kind}/${kid}` }]), `consommation ${kind}/${kid}`);
  return kid;
}

/** Envoi de la demande (requestByHandle → sendContactRequest). */
async function demandeOps(from, to, rid, env = B(1024, 1)) {
  return [await rateOp(from.uid, `q:${to.uid}/${rid}`), { op: 'set', path: `req/${to.uid}/items/${rid}`, data: { env, at: NOW, exp: exp() } }];
}
/** Acceptation (sendControl → MessageService.sendContent → FirebaseTransport.send). */
async function envoiOps(from, to, mid, ak, env = B(1024, 2)) {
  return [
    await rateOp(from.uid, `m:${to.uid}/${mid}`),
    { op: 'set', path: `mail/${to.uid}/items/${mid}`, data: { env, ak, rh: rnd(32), at: NOW, exp: exp(), st: 's' } },
  ];
}

/** « Remplacer la clé du compte » (AccountSetup.finish asPrimary, téléphone réinstallé). */
async function remplacerCle(u, ikFill, nouvelleAk) {
  await ok(h.batch(u, [await rateOp(u.uid, `y:${u.uid}`), { op: 'set', path: `keys/${u.uid}`, data: paquet(ikFill, NOW) }]), 'nouveau paquet (ik neuve, ikAt = maintenant)');
  for (const kind of ['otpk', 'otpq']) {
    for (let k = 0; k < 3; k++) await ok(h.batch(u, [{ op: 'delete', path: `keys/${u.uid}/${kind}/${k}` }]), `ancienne prékey ${kind}/${k} supprimée`);
  }
  await ok(h.batch(u, [
    { op: 'set', path: `keys/${u.uid}/otpk/0`, data: { pk: B(33, 16) } },
    { op: 'set', path: `keys/${u.uid}/otpq/0`, data: { pk: B(1569, 18), sig: B(64, 19) } },
  ]), 'nouvelles prékeys');
  await ok(h.batch(u, [await rateOp(u.uid, `a:${u.uid}`), { op: 'set', path: `mail/${u.uid}`, data: { akh: sha(nouvelleAk), rv: true, rvAt: T.at(ms((await h.raw(`mail/${u.uid}`)).rvAt)) } }]), 'boîte : nouvelle clé d\'accès');
}

let AK_A, AK_B;
before(async () => { h = await creerHarnais(); console.log(`# moteur de règles : ${h.mode} (acceptation d'une demande de contact)`); });
after(async () => { await h.close(); });
beforeEach(async () => {
  await h.clear();
  AK_A = rnd(32); AK_B = rnd(32);
  await compte(A, 'alice', AK_A, 11);
  await compte(Bo, 'bob', AK_B, 21);
  await h.seed('users/eve0000001', { handle: 'eve', age15: true, createdAt: T.ago(24 * H) });
  await h.seed('handles/eve', { uid: E.uid });
});

/** Parcours complet jusqu'à la demande déposée chez Bob ; renvoie son identifiant. */
async function demandeDeposee() {
  await ok(h.get(A, 'handles/bob'), 'lookupHandle');
  await ok(h.get(A, `keys/${Bo.uid}`), 'fetchIdentityKey / fetchKeys');
  assert.equal(await consommer(A, Bo.uid, 'otpk'), '0');
  assert.equal(await consommer(A, Bo.uid, 'otpq'), '0');
  const rid = idAlea();
  await ok(h.batch(A, await demandeOps(A, Bo, rid)), 'demande scellée + unité');
  return rid;
}

describe('Demande de contact puis acceptation : lots réels (doivent PASSER)', () => {
  it('LC01 parcours complet : demande, réception, acceptation, réception de l\'acceptation', async () => {
    const rid = await demandeDeposee();
    // Bob : écouteur des demandes, authentification de l'expéditeur, suppression.
    await ok(h.list(Bo, `req/${Bo.uid}/items`, { limit: 50 }), 'liste des demandes (limit 50)');
    await ok(h.get(Bo, `keys/${A.uid}`), 'clé publiée de l\'expéditeur (Source.SERVER)');
    await ok(h.get(Bo, 'handles/alice'), 'anti-usurpation : pseudo annoncé');
    await ok(h.batch(Bo, [{ op: 'delete', path: `req/${Bo.uid}/items/${rid}` }]), 'demande traitée supprimée');
    // Acceptation : session déjà ouverte par le message PreKey d'Alice, aucune prékey consommée.
    const mid = idAlea();
    await ok(h.batch(Bo, await envoiOps(Bo, A, mid, AK_A)), 'acceptation scellée dans la boîte d\'Alice (unité m:)');
    // Alice reçoit l'acceptation puis l'efface.
    await ok(h.list(A, `mail/${A.uid}/items`, { limit: 200 }), 'boîte d\'Alice');
    await ok(h.batch(A, [{ op: 'delete', path: `mail/${A.uid}/items/${mid}` }]), 'acceptation traitée supprimée');
  });

  it('LC02 Bob connecté par Google, compteur déjà entamé (fenêtre ouverte, volume vidéo recopié)', async () => {
    await h.seed(`rate/${Bo.uid}`, { ws: T.ago(2 * MIN), n: 5, ds: T.ago(3 * H), dn: 40, m: '', cs: T.ago(H), cn: 12 });
    await demandeDeposee();
    await ok(h.batch(AG, await envoiOps(AG, A, idAlea(), AK_A)), 'acceptation (Google, n+1, cs/cn recopiés)');
  });

  it('LC03 destinataire sans aucune prékey à usage unique : repli sur la prékey signée et la Kyber de dernier recours', async () => {
    await h.clear();
    await compte(A, 'alice', AK_A, 11);
    await compte(Bo, 'bob', AK_B, 21, 0);
    assert.equal(await consommer(A, Bo.uid, 'otpk'), null, 'stock vide');
    assert.equal(await consommer(A, Bo.uid, 'otpq'), null, 'stock Kyber vide');
    const rid = idAlea();
    await ok(h.batch(A, await demandeOps(A, Bo, rid)), 'demande sans prékey à usage unique');
    await ok(h.batch(Bo, await envoiOps(Bo, A, idAlea(), AK_A)), 'acceptation');
  });

  it('LC04 demandes croisées : chacun dépose sa demande, puis l\'acceptation directe', async () => {
    await demandeDeposee();
    assert.equal(await consommer(Bo, A.uid, 'otpk'), '0');
    await ok(h.batch(Bo, await demandeOps(Bo, A, idAlea())), 'demande croisée de Bob');
    await ok(h.batch(A, await envoiOps(A, Bo, idAlea(), AK_B)), 'acceptation directe par Alice');
  });

  it('LC05 la demandeuse a remplacé sa clé AVANT de demander : demande et acceptation passent (liste d\'appareils et devv sans effet)', async () => {
    await h.seed(`devs/${A.uid}`, { l: B(200, 3), sig: B(64, 4), v: 3, at: T.ago(H) }); // liste signée par l'ANCIENNE identité
    await h.seed(`devv/${A.uid}`, { v: 3 });
    const ak2 = rnd(32);
    await remplacerCle(A, 12, ak2);
    await demandeDeposee();
    await ok(h.batch(Bo, await envoiOps(Bo, A, idAlea(), ak2)), 'acceptation avec la clé d\'accès remise dans la demande');
  });

  it('LC06 le destinataire a remplacé sa clé : sa NOUVELLE prékey est consommée, la demande passe', async () => {
    await remplacerCle(Bo, 22, rnd(32));
    assert.equal(await consommer(A, Bo.uid, 'otpk'), '0');
    const rid = idAlea();
    await ok(h.batch(A, await demandeOps(A, Bo, rid)), 'demande vers la nouvelle identité');
    await ok(h.batch(Bo, await envoiOps(Bo, A, idAlea(), AK_A)), 'acceptation');
  });

  it('LC07 demande périmée (clé d\'accès changée) : l\'appli renvoie une demande neuve, acceptée en retour', async () => {
    await demandeDeposee();
    await remplacerCle(A, 12, rnd(32));
    // Correction : Bob renvoie SA demande ; Alice (qui l'avait en « envoyée ») accepte directement.
    assert.equal(await consommer(Bo, A.uid, 'otpk'), '0');
    await ok(h.batch(Bo, await demandeOps(Bo, A, idAlea())), 'demande neuve de Bob vers la nouvelle identité d\'Alice');
    const akNeuve = rnd(32);
    await h.seed(`mail/${A.uid}`, { akh: sha(akNeuve), rv: true, rvAt: T.ago(2 * H) });
    await ok(h.batch(A, await envoiOps(A, Bo, idAlea(), AK_B)), 'acceptation directe d\'Alice (clé d\'accès de Bob reçue dans sa demande)');
  });

  it('LC08 réessai après un délai dépassé : le second lot repart avec un nouvel identifiant et paie sa propre unité', async () => {
    await demandeDeposee();
    await ok(h.batch(Bo, await envoiOps(Bo, A, idAlea(), AK_A)), 'premier essai (arrivé après le délai)');
    await ok(h.batch(Bo, await envoiOps(Bo, A, idAlea(), AK_A)), 'réessai');
  });
});

describe('Demande de contact : refus attendus (doivent ÉCHOUER)', () => {
  it('AC01 CAUSE DU BOGUE : acceptation d\'une demande dont l\'auteur a depuis remplacé sa clé (ancienne clé d\'accès)', async () => {
    await demandeDeposee();
    await remplacerCle(A, 12, rnd(32));
    await ko(h.batch(Bo, await envoiOps(Bo, A, idAlea(), AK_A)), 'AC01 ancienne clé d\'accès remise dans la demande');
  });
  it('AC02 acceptation après un blocage chez la demandeuse (rotation de la clé d\'accès)', async () => {
    await demandeDeposee();
    await ok(h.batch(A, [await rateOp(A.uid, `a:${A.uid}`), { op: 'set', path: `mail/${A.uid}`, data: { akh: sha(rnd(32)), rv: true, rvAt: T.at(ms((await h.raw(`mail/${A.uid}`)).rvAt)) } }]), 'rotation');
    await ko(h.batch(Bo, await envoiOps(Bo, A, idAlea(), AK_A)), 'AC02 clé d\'accès périmée');
  });
  it('AC03 demande sans unité, ou unité d\'un autre objet', async () => {
    const rid = idAlea();
    await ko(h.batch(A, [{ op: 'set', path: `req/${Bo.uid}/items/${rid}`, data: { env: B(1024), at: NOW, exp: exp() } }]), 'AC03 sans unité');
    await ko(h.batch(A, [await rateOp(A.uid, `m:${Bo.uid}/${rid}`), { op: 'set', path: `req/${Bo.uid}/items/${rid}`, data: { env: B(1024), at: NOW, exp: exp() } }]), 'AC03 étiquette m: au lieu de q:');
  });
  it('AC04 demande d\'un compte sans boîte aux lettres (on ne pourrait pas lui répondre)', async () => {
    await h.clear();
    await compte(Bo, 'bob', AK_B, 21);
    await h.seed(`users/${A.uid}`, { handle: 'alice', age15: true, createdAt: T.ago(2 * H) });
    await h.seed('handles/alice', { uid: A.uid });
    await h.seed(`keys/${A.uid}`, paquet(11, T.ago(2 * H)));
    await ko(h.batch(A, await demandeOps(A, Bo, idAlea())), 'AC04 boîte absente');
  });
  it('AC05 demande d\'un compte sans clés publiées, ou vers un compte sans clés', async () => {
    await h.clear();
    await compte(Bo, 'bob', AK_B, 21);
    await h.seed(`users/${A.uid}`, { handle: 'alice', age15: true, createdAt: T.ago(2 * H) });
    await h.seed(`mail/${A.uid}`, { akh: sha(AK_A), rv: true, rvAt: T.ago(2 * H) });
    await ko(h.batch(A, await demandeOps(A, Bo, idAlea())), 'AC05 expéditeur sans clés');
    await ko(h.batch(Bo, await demandeOps(Bo, E, idAlea())), 'AC05 destinataire sans clés');
  });
  it('AC06 demande à soi-même, taille d\'enveloppe hors palier, horodatage client', async () => {
    await ko(h.batch(A, await demandeOps(A, A, idAlea())), 'AC06 à soi-même');
    await ko(h.batch(A, await demandeOps(A, Bo, idAlea(), B(2048))), 'AC06 2048 octets');
    const rid = idAlea();
    await ko(h.batch(A, [await rateOp(A.uid, `q:${Bo.uid}/${rid}`), { op: 'set', path: `req/${Bo.uid}/items/${rid}`, data: { env: B(1024), at: T.ago(MIN), exp: exp() } }]), 'AC06 at client');
  });
  it('AC07 lire, lister ou supprimer les demandes d\'autrui', async () => {
    const rid = await demandeDeposee();
    await ko(h.list(E, `req/${Bo.uid}/items`, { limit: 50 }), 'AC07 liste d\'autrui');
    await ko(h.get(A, `req/${Bo.uid}/items/${rid}`), 'AC07 relire sa propre demande déposée');
    await ko(h.batch(A, [{ op: 'delete', path: `req/${Bo.uid}/items/${rid}` }]), 'AC07 retirer sa demande chez autrui');
    await ko(h.list(Bo, `req/${Bo.uid}/items`, { limit: 51 }), 'AC07 liste non bornée');
  });
  it('AC08 vider les prékeys d\'autrui sans payer, ou les énumérer', async () => {
    await ko(h.batch(A, [{ op: 'delete', path: `keys/${Bo.uid}/otpk/0` }]), 'AC08 sans unité');
    await ko(h.list(A, `keys/${Bo.uid}/otpk`, { limit: 2 }), 'AC08 liste de 2');
    await ko(h.get(A, `keys/${Bo.uid}/otpk/1`), 'AC08 lecture unitaire');
  });
});
