'use strict';
/*
 * Luzelle — QR de contact à usage unique (docs/SECURITE.md § 16), lots EXACTEMENT comme FirebaseTransport :
 *   Bob (affiche son QR)                          Alice (scanne)
 *   1. publishQrToken : lot {rate Q:bob/s, set qrt/{bob}/t/{s} = {h, at, exp}}
 *      watchQrToken  : get qrt/{bob}/t/{s}
 *                                                 2. sendQrContactRequest : lot {rate q:bob/h,
 *                                                    set req/{bob}/items/{h} = {env, at, exp, q, s},
 *                                                    delete qrt/{bob}/t/{s}}
 *   3. revokeQrToken : delete qrt/{bob}/t/{s}
 * h = SHA-256(jeton) en hexadécimal minuscule ; le jeton (22 caractères base64url) n'est que dans le QR.
 *   « LQxx » : usage légitime, DOIT passer.   « AQxx » : attaque, DOIT échouer.
 */
const { describe, it, before, beforeEach, after } = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('crypto');
const { creerHarnais, T, B, Bhex, MIN, H, NOW } = require('./lib/harnais');

let h;
const A = { uid: 'G5jPhzxMRSWNpihwY1B3' };   // Alice (scanne)
const Bo = { uid: 'Q7kLm2NpRsTuVwXyZ0a1' };  // Bob (montre son QR)
const E = { uid: 'eve0000001' };             // Ève (tiers malveillant)
const sha = (b) => Bhex(crypto.createHash('sha256').update(Buffer.from(b.u8)).digest('hex'));
const rnd = (n) => Bhex(crypto.randomBytes(n).toString('hex'));
const idAlea = () => crypto.randomBytes(16).toString('base64url');
const jeton = () => crypto.randomBytes(16).toString('base64url');            // 22 caractères
const empreinte = (q) => crypto.createHash('sha256').update(q, 'utf8').digest('hex');
const ms = (v) => (v && v.ms !== undefined ? v.ms : v.toMillis());

const ok = async (p, msg) => { const r = await p; assert.ok(r.ok, `${msg} — attendu AUTORISÉ, refusé : ${r.why}`); };
const ko = async (p, msg) => { const r = await p; assert.ok(!r.ok, `${msg} — attendu REFUSÉ, mais AUTORISÉ`); };

async function rateOp(uid, tag) {
  const cur = await h.raw(`rate/${uid}`);
  if (!cur) return { op: 'set', path: `rate/${uid}`, data: { ws: NOW, n: 1, ds: NOW, dn: 1, m: tag } };
  const now = Date.now();
  const w = now >= ms(cur.ws) + 10 * MIN ? { ws: NOW, n: 1 } : { ws: T.at(ms(cur.ws)), n: cur.n + 1 };
  const d = now >= ms(cur.ds) + 24 * H ? { ds: NOW, dn: 1 } : { ds: T.at(ms(cur.ds)), dn: cur.dn + 1 };
  const v = cur.cs !== undefined ? { cs: T.at(ms(cur.cs)), cn: cur.cn } : {};
  return { op: 'set', path: `rate/${uid}`, data: Object.assign(w, d, v, { m: tag }) };
}

const paquet = (f) => ({ ik: B(33, f), ikAt: T.ago(2 * H), spk: B(33, f + 1), spkId: 1000 + f, spkSig: B(64, 3), pq: B(1569, 4), pqId: 2000 + f, pqSig: B(64, 5), reg: 1234 });
const exp24 = () => T.in(23 * H + 50 * MIN);
async function compte(u, pseudo, f) {
  await h.seed(`users/${u.uid}`, { handle: pseudo, age15: true, createdAt: T.ago(2 * H) });
  await h.seed(`handles/${pseudo}`, { uid: u.uid });
  await h.seed(`keys/${u.uid}`, paquet(f));
  await h.seed(`mail/${u.uid}`, { akh: sha(rnd(32)), rv: true, rvAt: T.ago(2 * H) });
}

/** publishQrToken : jeton publié dans l'emplacement s (création ou remplacement). */
async function publierOps(u, s, q, expire = T.in(5 * MIN)) {
  return [await rateOp(u.uid, `Q:${u.uid}/${s}`), { op: 'set', path: `qrt/${u.uid}/t/${s}`, data: { h: empreinte(q), at: NOW, exp: expire } }];
}
/** sendQrContactRequest : demande prouvant le jeton + consommation dans le même lot. */
async function demandeQrOps(from, to, s, q, { rid = empreinte(q), env = B(1024, 1), consommer = true, extra = {} } = {}) {
  const ops = [
    await rateOp(from.uid, `q:${to.uid}/${rid}`),
    { op: 'set', path: `req/${to.uid}/items/${rid}`, data: Object.assign({ env, at: NOW, exp: exp24(), q, s: String(s) }, extra) },
  ];
  if (consommer) ops.push({ op: 'delete', path: `qrt/${to.uid}/t/${s}` });
  return ops;
}

before(async () => { h = await creerHarnais(); console.log(`# moteur de règles : ${h.mode} (QR à usage unique)`); });
after(async () => { await h.close(); });
beforeEach(async () => {
  await h.clear();
  await compte(A, 'alice', 11);
  await compte(Bo, 'bob', 21);
  await compte(E, 'eve', 31);
});

describe('QR à usage unique : lots réels (doivent PASSER)', () => {
  it('LQ01 publication, écoute, demande qui consomme le jeton, réception', async () => {
    const q = jeton();
    await ok(h.batch(Bo, await publierOps(Bo, 0, q)), 'publication du jeton (unité Q:)');
    await ok(h.get(Bo, `qrt/${Bo.uid}/t/0`), 'écoute de mon emplacement');
    await ok(h.batch(A, await demandeQrOps(A, Bo, 0, q)), 'demande par QR + consommation');
    assert.equal(await h.raw(`qrt/${Bo.uid}/t/0`), undefined, 'jeton consommé');
    const req = await h.raw(`req/${Bo.uid}/items/${empreinte(q)}`);
    assert.ok(req && req.q === q, 'demande déposée sous l\'empreinte du jeton');
    await ok(h.list(Bo, `req/${Bo.uid}/items`, { limit: 50 }), 'liste des demandes');
    await ok(h.batch(Bo, [{ op: 'delete', path: `req/${Bo.uid}/items/${empreinte(q)}` }]), 'demande traitée supprimée');
  });

  it('LQ02 renouvellement : remplacer l\'emplacement révoque l\'ancien jeton', async () => {
    const q1 = jeton(), q2 = jeton();
    await ok(h.batch(Bo, await publierOps(Bo, 0, q1)), 'premier jeton');
    await ok(h.batch(Bo, await publierOps(Bo, 0, q2)), 'nouveau jeton (remplacement payé)');
    await ko(h.batch(A, await demandeQrOps(A, Bo, 0, q1)), 'ancien jeton (révoqué)');
    await ok(h.batch(A, await demandeQrOps(A, Bo, 0, q2)), 'jeton courant');
  });

  it('LQ03 trois emplacements, révocation par le titulaire', async () => {
    for (const s of [0, 1, 2]) await ok(h.batch(Bo, await publierOps(Bo, s, jeton())), `emplacement ${s}`);
    await ok(h.batch(Bo, [{ op: 'delete', path: `qrt/${Bo.uid}/t/1` }]), 'révocation (écran quitté)');
  });

  it('LQ04 la demande par @pseudo garde son fonctionnement', async () => {
    const rid = idAlea();
    await ok(h.batch(A, [await rateOp(A.uid, `q:${Bo.uid}/${rid}`), { op: 'set', path: `req/${Bo.uid}/items/${rid}`, data: { env: B(4096, 1), at: NOW, exp: exp24() } }]), 'demande par pseudo');
  });

  it('LQ05 exp dans la tolérance (5 min ± 1 min)', async () => {
    await ok(h.batch(Bo, await publierOps(Bo, 0, jeton(), T.in(4 * MIN + 30000))), 'exp à 4 min 30');
    await ok(h.batch(Bo, await publierOps(Bo, 1, jeton(), T.in(5 * MIN + 50000))), 'exp à 5 min 50');
  });
});

describe('QR à usage unique : attaques (doivent ÉCHOUER)', () => {
  it('AQ01 réutilisation du jeton (deuxième demande, demande supprimée ou non)', async () => {
    const q = jeton();
    await ok(h.batch(Bo, await publierOps(Bo, 0, q)), 'publication');
    await ok(h.batch(A, await demandeQrOps(A, Bo, 0, q)), 'première demande');
    await ko(h.batch(A, await demandeQrOps(A, Bo, 0, q)), 'même jeton, deuxième fois');
    await ko(h.batch(E, await demandeQrOps(E, Bo, 0, q)), 'même jeton (photo), par un tiers');
    await ko(h.batch(E, await demandeQrOps(E, Bo, 0, q, { consommer: false })), 'même jeton sans supprimer l\'emplacement');
    // Bob a traité (supprimé) la demande : le jeton reste inutilisable.
    await ok(h.batch(Bo, [{ op: 'delete', path: `req/${Bo.uid}/items/${empreinte(q)}` }]), 'demande traitée');
    await ko(h.batch(E, await demandeQrOps(E, Bo, 0, q)), 'rejeu après traitement');
  });

  it('AQ02 deux demandes simultanées avec le même jeton : une seule passe', async () => {
    const q = jeton();
    await ok(h.batch(Bo, await publierOps(Bo, 0, q)), 'publication');
    const opsA = await demandeQrOps(A, Bo, 0, q);
    const opsE = await demandeQrOps(E, Bo, 0, q);
    const [ra, re] = await Promise.all([h.batch(A, opsA), h.batch(E, opsE)]);
    assert.equal([ra, re].filter(r => r.ok).length, 1, `exactement une demande acceptée (A : ${ra.ok}, E : ${re.ok})`);
    // Même expéditeur, deux lots en parallèle.
    const q2 = jeton();
    await ok(h.batch(Bo, await publierOps(Bo, 1, q2)), 'publication 2');
    const r2 = await Promise.all([h.batch(A, await demandeQrOps(A, Bo, 1, q2)), h.batch(A, await demandeQrOps(A, Bo, 1, q2, { env: B(4096, 2) }))]);
    assert.ok(r2.filter(r => r.ok).length <= 1, 'au plus une demande pour un jeton');
  });

  it('AQ03 jeton expiré (délai at + 5 min, ou exp dépassé)', async () => {
    const q = jeton();
    await h.seed(`qrt/${Bo.uid}/t/0`, { h: empreinte(q), at: T.ago(5 * MIN + 5000), exp: T.in(30000) });
    await ko(h.batch(A, await demandeQrOps(A, Bo, 0, q)), 'publié il y a 5 min 05 (exp encore futur)');
    const q2 = jeton();
    await h.seed(`qrt/${Bo.uid}/t/1`, { h: empreinte(q2), at: T.ago(2 * MIN), exp: T.ago(1000) });
    await ko(h.batch(A, await demandeQrOps(A, Bo, 1, q2)), 'exp dépassé');
    // Témoin : même forme, encore valable.
    const q3 = jeton();
    await h.seed(`qrt/${Bo.uid}/t/2`, { h: empreinte(q3), at: T.ago(4 * MIN), exp: T.in(MIN) });
    await ok(h.batch(A, await demandeQrOps(A, Bo, 2, q3)), 'publié il y a 4 min : valable');
  });

  it('AQ04 jeton d\'un autre utilisateur', async () => {
    const qE = jeton();
    await ok(h.batch(E, await publierOps(E, 0, qE)), 'Ève publie son jeton');
    // Le jeton d'Ève ne vaut rien chez Bob (emplacement de Bob absent, ou autre empreinte).
    await ko(h.batch(A, await demandeQrOps(A, Bo, 0, qE)), 'jeton d\'Ève présenté chez Bob (emplacement vide)');
    await ok(h.batch(Bo, await publierOps(Bo, 0, jeton())), 'Bob publie le sien');
    await ko(h.batch(A, await demandeQrOps(A, Bo, 0, qE)), 'jeton d\'Ève présenté chez Bob');
    // Consommer le jeton de Bob avec une demande déposée ailleurs (chez Ève).
    const qB = jeton();
    await ok(h.batch(Bo, await publierOps(Bo, 1, qB)), 'Bob, emplacement 1');
    await ko(h.batch(A, [await rateOp(A.uid, `q:${E.uid}/${empreinte(qB)}`),
      { op: 'set', path: `req/${E.uid}/items/${empreinte(qB)}`, data: { env: B(1024, 1), at: NOW, exp: exp24(), q: qB, s: '1' } },
      { op: 'delete', path: `qrt/${Bo.uid}/t/1` }]), 'jeton de Bob consommé pour une demande chez Ève');
    // Publier dans l'emplacement d'autrui.
    await ko(h.batch(E, [await rateOp(E.uid, `Q:${Bo.uid}/2`), { op: 'set', path: `qrt/${Bo.uid}/t/2`, data: { h: empreinte(jeton()), at: NOW, exp: T.in(5 * MIN) } }]), 'Ève écrit un jeton chez Bob');
    // Demande à soi-même par son propre QR.
    const qS = jeton();
    await ok(h.batch(Bo, await publierOps(Bo, 2, qS)), 'Bob, emplacement 2');
    await ko(h.batch(Bo, await demandeQrOps(Bo, Bo, 2, qS)), 'Bob scanne son propre QR');
  });

  it('AQ05 exp falsifié à la publication', async () => {
    await ko(h.batch(Bo, await publierOps(Bo, 0, jeton(), T.in(30 * MIN))), 'exp à 30 min');
    await ko(h.batch(Bo, await publierOps(Bo, 0, jeton(), T.in(6 * MIN + 30000))), 'exp à 6 min 30');
    await ko(h.batch(Bo, await publierOps(Bo, 0, jeton(), T.in(2 * MIN))), 'exp à 2 min');
    await ko(h.batch(Bo, await publierOps(Bo, 0, jeton(), T.ago(MIN))), 'exp passé');
    await ko(h.batch(Bo, [await rateOp(Bo.uid, `Q:${Bo.uid}/0`), { op: 'set', path: `qrt/${Bo.uid}/t/0`, data: { h: empreinte(jeton()), at: T.ago(MIN), exp: T.in(5 * MIN) } }]), 'at fixé par le client');
    await ko(h.batch(Bo, [await rateOp(Bo.uid, `Q:${Bo.uid}/0`), { op: 'set', path: `qrt/${Bo.uid}/t/0`, data: { h: empreinte(jeton()), at: NOW, exp: 1e15 } }]), 'exp non horodatage');
    // Prolonger un jeton : réécrire la même empreinte avec un at neuf.
    const q = jeton();
    await ok(h.batch(Bo, await publierOps(Bo, 0, q)), 'publication');
    await ko(h.batch(Bo, await publierOps(Bo, 0, q)), 'même empreinte republiée (prolongation)');
    // Forme de l'empreinte et champs.
    await ko(h.batch(Bo, [await rateOp(Bo.uid, `Q:${Bo.uid}/1`), { op: 'set', path: `qrt/${Bo.uid}/t/1`, data: { h: empreinte(jeton()).toUpperCase(), at: NOW, exp: T.in(5 * MIN) } }]), 'empreinte en majuscules');
    await ko(h.batch(Bo, [await rateOp(Bo.uid, `Q:${Bo.uid}/1`), { op: 'set', path: `qrt/${Bo.uid}/t/1`, data: { h: empreinte(jeton()), at: NOW, exp: T.in(5 * MIN), q: jeton() } }]), 'champ en trop');
  });

  it('AQ06 liste des jetons refusée à tous', async () => {
    await ok(h.batch(Bo, await publierOps(Bo, 0, jeton())), 'publication');
    await ko(h.list(E, `qrt/${Bo.uid}/t`, { limit: 3 }), 'liste par un tiers');
    await ko(h.list(Bo, `qrt/${Bo.uid}/t`, { limit: 3 }), 'liste par le titulaire');
    await ko(h.listGroup(E, 't', { limit: 10 }), 'requête de groupe');
  });

  it('AQ07 lecture du jeton par un tiers', async () => {
    await ok(h.batch(Bo, await publierOps(Bo, 0, jeton())), 'publication');
    await ko(h.get(E, `qrt/${Bo.uid}/t/0`), 'lecture de l\'emplacement par Ève');
    await ko(h.get(A, `qrt/${Bo.uid}/t/0`), 'lecture par Alice');
    await ko(h.get(E, `req/${Bo.uid}/items/${empreinte(jeton())}`), 'lecture d\'une demande de Bob');
    // Suppression gratuite (sabotage) sans déposer de demande.
    await ko(h.batch(E, [{ op: 'delete', path: `qrt/${Bo.uid}/t/0` }]), 'Ève efface le jeton de Bob');
    // Suppression en s'appuyant sur une demande déjà existante.
    const q = jeton();
    await ok(h.batch(Bo, await publierOps(Bo, 1, q)), 'emplacement 1');
    await h.seed(`req/${Bo.uid}/items/${empreinte(q)}`, { env: B(1024, 1), at: T.ago(MIN), exp: exp24(), q, s: '1' });
    await ko(h.batch(E, [{ op: 'delete', path: `qrt/${Bo.uid}/t/1` }]), 'suppression adossée à une demande préexistante');
  });

  it('AQ08 dépassement du nombre de jetons actifs (emplacements 0 à 2)', async () => {
    for (const s of ['3', '9', '00', 'x', '-1']) {
      await ko(h.batch(Bo, [await rateOp(Bo.uid, `Q:${Bo.uid}/${s}`), { op: 'set', path: `qrt/${Bo.uid}/t/${s}`, data: { h: empreinte(jeton()), at: NOW, exp: T.in(5 * MIN) } }]), `emplacement ${s}`);
    }
    await ko(h.batch(Bo, [await rateOp(Bo.uid, `Q:${Bo.uid}`), { op: 'set', path: `qrt/${Bo.uid}`, data: { h: empreinte(jeton()), at: NOW, exp: T.in(5 * MIN) } }]), 'document parent');
    // Révoquer un emplacement vide : écriture gratuite répétable, refusée.
    await ko(h.batch(Bo, [{ op: 'delete', path: `qrt/${Bo.uid}/t/2` }]), 'suppression d\'un emplacement absent');
    // Demande qui vise un emplacement hors bornes.
    const q = jeton();
    await h.seed(`qrt/${Bo.uid}/t/7`, { h: empreinte(q), at: NOW, exp: T.in(5 * MIN) });
    await ko(h.batch(A, await demandeQrOps(A, Bo, 7, q)), 'emplacement 7 (semé hors règles)');
  });

  it('AQ09 quota : publication et demande payantes', async () => {
    const q = jeton();
    await ko(h.batch(Bo, [{ op: 'set', path: `qrt/${Bo.uid}/t/0`, data: { h: empreinte(q), at: NOW, exp: T.in(5 * MIN) } }]), 'publication sans unité');
    await ko(h.batch(Bo, [await rateOp(Bo.uid, `Q:${Bo.uid}/1`), { op: 'set', path: `qrt/${Bo.uid}/t/0`, data: { h: empreinte(q), at: NOW, exp: T.in(5 * MIN) } }]), 'unité d\'un autre emplacement');
    await ok(h.batch(Bo, await publierOps(Bo, 0, q)), 'publication payée');
    await ko(h.batch(Bo, [{ op: 'set', path: `qrt/${Bo.uid}/t/0`, data: { h: empreinte(jeton()), at: NOW, exp: T.in(5 * MIN) } }]), 'remplacement sans unité');
    const sans = (await demandeQrOps(A, Bo, 0, q)).slice(1);
    await ko(h.batch(A, sans), 'demande par QR sans unité');
    // Fenêtre de 10 min épuisée : plus de nouveau jeton.
    const cur = await h.raw(`rate/${Bo.uid}`);
    await h.seed(`rate/${Bo.uid}`, { ws: T.at(ms(cur.ws)), n: 60, ds: T.at(ms(cur.ds)), dn: 60, m: 'x' });
    await ko(h.batch(Bo, await publierOps(Bo, 1, jeton())), 'quota de 60 unités atteint');
  });

  it('AQ10 ancien format et demandes mal formées', async () => {
    // Ancien QR (TESSERA1) : pas de jeton ; la demande sous un identifiant d'empreinte sans q est refusée.
    const q = jeton();
    await ok(h.batch(Bo, await publierOps(Bo, 0, q)), 'publication');
    await ko(h.batch(A, [await rateOp(A.uid, `q:${Bo.uid}/${empreinte(q)}`), { op: 'set', path: `req/${Bo.uid}/items/${empreinte(q)}`, data: { env: B(1024, 1), at: NOW, exp: exp24() } }]), 'identifiant d\'empreinte sans jeton (ancien client)');
    // Jeton prouvé mais identifiant aléatoire (forme pseudo) ou empreinte en majuscules.
    await ko(h.batch(A, await demandeQrOps(A, Bo, 0, q, { rid: idAlea() })), 'jeton avec identifiant aléatoire');
    await ko(h.batch(A, await demandeQrOps(A, Bo, 0, q, { rid: empreinte(q).toUpperCase() })), 'empreinte en majuscules');
    // Mauvais jeton pour la bonne empreinte ; jeton de mauvaise forme.
    await ko(h.batch(A, await demandeQrOps(A, Bo, 0, jeton(), { rid: empreinte(q) })), 'autre jeton, empreinte publiée');
    await ko(h.batch(A, await demandeQrOps(A, Bo, 0, q + 'A', { rid: empreinte(q + 'A') })), 'jeton de 23 caractères');
    await ko(h.batch(A, await demandeQrOps(A, Bo, 0, q, { extra: { s: 0 } })), 'emplacement numérique');
    await ko(h.batch(A, await demandeQrOps(A, Bo, 0, q, { extra: { ak: rnd(32) } })), 'champ en trop (ancienne clé d\'accès)');
    await ko(h.batch(A, await demandeQrOps(A, Bo, 0, q, { env: B(256, 1) })), 'enveloppe hors tailles');
    // Clé d'accès d'un ancien QR : elle ne fabrique ni demande par QR ni jeton.
    await ko(h.batch(A, await demandeQrOps(A, Bo, 1, q)), 'emplacement 1 vide');
    // Jeton hors forme dont le titulaire aurait publié l'empreinte (client modifié) : refusé quand même.
    const long = 'a'.repeat(300);
    await ok(h.batch(Bo, await publierOps(Bo, 2, long)), 'empreinte d\'un jeton hors forme (titulaire)');
    await ko(h.batch(A, await demandeQrOps(A, Bo, 2, long)), 'jeton de 300 caractères');
    // Témoin : la demande correcte passe toujours.
    await ok(h.batch(A, await demandeQrOps(A, Bo, 0, q)), 'demande correcte');
  });

  it('AQ11 sceau : une demande par QR exige toutes les preuves dans le même lot', async () => {
    const q = jeton();
    await ok(h.batch(Bo, await publierOps(Bo, 0, q)), 'publication');
    // Demande d'abord, consommation dans un lot séparé : la demande seule est refusée.
    await ko(h.batch(A, await demandeQrOps(A, Bo, 0, q, { consommer: false })), 'demande sans consommer le jeton');
    await ko(h.batch(A, [{ op: 'delete', path: `qrt/${Bo.uid}/t/0` }]), 'consommation sans demande');
    // Demande d'un compte incomplet (sans boîte) : mêmes protections que par pseudo.
    await h.seed('users/zzz0000001', { handle: 'zed', age15: true, createdAt: T.ago(H) });
    await h.seed('keys/zzz0000001', paquet(41));
    const Z = { uid: 'zzz0000001' };
    await ko(h.batch(Z, await demandeQrOps(Z, Bo, 0, q)), 'expéditeur sans boîte');
    await ko(h.batch({ uid: A.uid, verified: false }, await demandeQrOps(A, Bo, 0, q)), 'e-mail non vérifié');
  });
});
