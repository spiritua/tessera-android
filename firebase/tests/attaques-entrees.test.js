'use strict';
/*
 * Luzelle — attaques par les ENTRÉES (agent « formulaires ») : pseudos invalides ou réservés,
 * homoglyphes et caractères invisibles, chaînes géantes, types inattendus, clés en trop.
 *   « LExx » : usage légitime, DOIT passer.   « AExx » : attaque, DOIT échouer.
 * La charte du pseudo est identique à app/.../security/InputRules.kt (vérifié en fin de fichier).
 * Chaque protection nouvelle a sa mutation (mutations.js, préfixe « formulaires : »).
 */
const { describe, it, before, beforeEach, after } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('fs');
const path = require('path');
const { creerHarnais, T, B, MIN, H, NOW } = require('./lib/harnais');

let h;
const E = { uid: 'eve0000001' };
const ms = (v) => (v && v.ms !== undefined ? v.ms : v.toMillis());
const ok = async (p, msg) => { const r = await p; assert.ok(r.ok, `${msg} — attendu AUTORISÉ, refusé : ${r.why}`); };
const ko = async (p, msg) => { const r = await p; assert.ok(!r.ok, `FAILLE ${msg} — attendu REFUSÉ, mais AUTORISÉ`); };

async function rateOp(uid, tag) {
  const cur = await h.raw(`rate/${uid}`);
  if (!cur) return { op: 'set', path: `rate/${uid}`, data: { ws: NOW, n: 1, ds: NOW, dn: 1, m: tag } };
  const now = Date.now();
  const w = now >= ms(cur.ws) + 10 * MIN ? { ws: NOW, n: 1 } : { ws: T.at(ms(cur.ws)), n: cur.n + 1 };
  const d = now >= ms(cur.ds) + 24 * H ? { ds: NOW, dn: 1 } : { ds: T.at(ms(cur.ds)), dn: cur.dn + 1 };
  return { op: 'set', path: `rate/${uid}`, data: Object.assign(w, d, { m: tag }) };
}

let n = 0;
/** Nouvel utilisateur vérifié, sans profil. */
const neuf = () => ({ uid: `nouveau${String(++n).padStart(5, '0')}` });

/** Inscription : profil + pseudo dans le même lot (comme AccountSetup.finish). */
async function inscrire(u, handle, { profil = {}, pseudo = {} } = {}) {
  return h.batch(u, [
    { op: 'set', path: `users/${u.uid}`, data: Object.assign({ handle, age15: true, createdAt: NOW }, profil) },
    { op: 'set', path: `handles/${handle}`, data: Object.assign({ uid: u.uid }, pseudo) },
    await rateOp(u.uid, `h:${u.uid}`),
  ]);
}
/** Changement de pseudo de E (eve → nouveau). */
async function renommer(nouveau) {
  return h.batch(E, [
    { op: 'update', path: `users/${E.uid}`, data: { handle: nouveau } },
    { op: 'set', path: `handles/${nouveau}`, data: { uid: E.uid } },
    { op: 'delete', path: 'handles/eve' },
    await rateOp(E.uid, `h:${E.uid}`),
  ]);
}

const JETON = 'fcm:' + 'x'.repeat(148);
async function jeton(u, data, d = 1) {
  return h.batch(u, [{ op: 'set', path: `push/${u.uid}/tok/${d}`, data }, await rateOp(u.uid, `p:${u.uid}/${d}`)]);
}

before(async () => { h = await creerHarnais(); console.log(`# moteur de règles : ${h.mode} (entrées)`); });
after(async () => { await h.close(); });
beforeEach(async () => {
  await h.clear();
  await h.seed(`users/${E.uid}`, { handle: 'eve', age15: true, createdAt: T.ago(24 * H) });
  await h.seed('handles/eve', { uid: E.uid });
});

describe('Entrées : usages légitimes', () => {
  it('LE01 pseudos conformes à la charte', async () => {
    for (const p of ['boris', 'b0r1s_93', 'abc', 'a_b', 'x'.repeat(20), 'badminton', 'admiral', 'bestaffed', 'le__double']) {
      await ok(inscrire(neuf(), p), `inscription « ${p} »`);
    }
  });
  it('LE02 renommage vers un pseudo conforme', async () => {
    await ok(renommer('eve_nouvelle'), 'renommage');
  });
  it('LE03 un ancien pseudo (« _ » en bordure, réservé avant la charte) reste utilisable', async () => {
    const V = { uid: 'vieux00001' };
    await h.seed(`users/${V.uid}`, { handle: '_ancien', age15: true, createdAt: T.ago(48 * H) });
    await h.seed('handles/_ancien', { uid: V.uid });
    await ok(h.get(E, 'handles/_ancien'), 'recherche de l\'ancien pseudo');
    await ok(h.batch(V, [
      { op: 'update', path: `users/${V.uid}`, data: { handle: 'ancien_bis' } },
      { op: 'set', path: 'handles/ancien_bis', data: { uid: V.uid } },
      { op: 'delete', path: 'handles/_ancien' },
      await rateOp(V.uid, `h:${V.uid}`),
    ]), 'migration vers un pseudo conforme');
  });
  it('LE04 jeton FCM réaliste', async () => {
    await ok(jeton(E, { t: 'dA1b-C2d_E3:APA91b' + 'Zz09_-'.repeat(25), at: NOW }), 'jeton base64url');
  });
});

describe('Entrées : pseudos refusés à la réservation', () => {
  it('AE01 « _ » au début ou à la fin', async () => {
    for (const p of ['_boris', 'boris_', '_bo_', '__x']) await ko(inscrire(neuf(), p), `AE01 « ${p} »`);
    await ko(renommer('_eve'), 'AE01 renommage « _eve »');
  });
  it('AE02 pseudos réservés (liste exacte)', async () => {
    const regles = fs.readFileSync(path.join(__dirname, '..', 'firestore.rules'), 'utf8');
    const liste = regles.match(/function pseudosReserves\(\) \{\s*return \[([^\]]*)\]/)[1].match(/'([^']*)'/g).map((s) => s.slice(1, -1));
    assert.ok(liste.length >= 60, 'liste réservée lue dans les règles');
    for (const p of liste) await ko(inscrire(neuf(), p), `AE02 « ${p} »`);
    await ko(renommer('police'), 'AE02 renommage « police »');
  });
  it('AE03 mots réservés et leurs variantes (4/a, 3/e, 1/i/l, 0/o, 5/s, 7/t, « _ » intercalés)', async () => {
    for (const p of [
      'admin', '4dm1n', 'le_admin', 'administrateur', 'admin2', 'luciole', 'luc1ole', 'l_u_c_i_o_l_e', 'lucioleofficiel', 'luzelle', 'lu2elle', 'luzelle_officiel',
      't3ssera', 'tessera_fr', 'moderateur', 'm0derat1on', 'support', 'supp0rt_24', 'officiel', '0ff1c1al', 'helpdesk',
      's3curite', 'security_team', 'staff', 'staff_fr', 'le_staff',
    ]) await ko(inscrire(neuf(), p), `AE03 « ${p} »`);
  });
  it('AE04 homoglyphes, Unicode, invisibles et contrôles', async () => {
    for (const p of [
      'аdmin', // a cyrillique
      'bοris', // o grec
      'ｂｏｒｉｓ', // pleine chasse
      'borís', 'BORIS', 'Boris',
      'bo\u200bris', 'bo\u200dris', 'boris\u202e', 'bo ris', 'bo\tris', 'bo\u0000ris', 'bo\u3164ris',
      'bo-ris', 'bo.ris', 'bo$ris', 'bo%2Fris',
    ]) await ko(inscrire(neuf(), p), `AE04 « ${JSON.stringify(p)} »`);
  });
  it('AE05 chaînes géantes', async () => {
    await ko(inscrire(neuf(), 'x'.repeat(21)), 'AE05 21 caractères');
    await ko(inscrire(neuf(), 'x'.repeat(1400)), 'AE05 1 400 caractères');
    const U = neuf();
    await ko(h.batch(U, [
      { op: 'set', path: `users/${U.uid}`, data: { handle: 'y'.repeat(100000), age15: true, createdAt: NOW } },
      { op: 'set', path: 'handles/legit_u', data: { uid: U.uid } },
      await rateOp(U.uid, `h:${U.uid}`),
    ]), 'AE05 pseudo de 100 000 caractères dans le profil');
    await ko(jeton(E, { t: 'a'.repeat(4097), at: NOW }), 'AE05 jeton de 4 097 caractères');
  });
});

describe('Entrées : types inattendus et clés en trop', () => {
  it('AE06 types inattendus dans le profil et le pseudo', async () => {
    for (const handle of [123, ['boris'], { a: 1 }, null, true, B(8, 1)]) {
      const U = neuf();
      await ko(h.batch(U, [
        { op: 'set', path: `users/${U.uid}`, data: { handle, age15: true, createdAt: NOW } },
        { op: 'set', path: 'handles/legit_t', data: { uid: U.uid } },
        await rateOp(U.uid, `h:${U.uid}`),
      ]), `AE06 handle = ${JSON.stringify(handle)}`);
    }
    for (const [k, v] of [['age15', 'true'], ['age15', 1], ['createdAt', '2026-12-23'], ['createdAt', 0]]) {
      await ko(inscrire(neuf(), `typ_${k.toLowerCase()}`, { profil: { [k]: v } }), `AE06 ${k} = ${JSON.stringify(v)}`);
    }
    for (const uid of [12345678, null, ['x']]) {
      await ko(inscrire(neuf(), 'typ_uid', { pseudo: { uid } }), `AE06 handles.uid = ${JSON.stringify(uid)}`);
    }
    for (const t of [123456789, B(64, 2), ['x'.repeat(40)], null]) {
      await ko(jeton(E, { t, at: NOW }), `AE06 jeton = ${JSON.stringify(t)}`);
    }
  });
  it('AE07 clés en trop', async () => {
    await ko(inscrire(neuf(), 'cle_profil', { profil: { admin: true } }), 'AE07 users.admin');
    await ko(inscrire(neuf(), 'cle_role', { profil: { role: 'moderateur' } }), 'AE07 users.role');
    await ko(inscrire(neuf(), 'cle_pseudo', { pseudo: { verifie: true } }), 'AE07 handles.verifie');
    await ko(jeton(E, { t: JETON, at: NOW, plateforme: 'android' }), 'AE07 jeton + plateforme');
  });
  it('AE08 jeton FCM hors alphabet (injection, espaces, Unicode)', async () => {
    for (const t of [
      'x'.repeat(40) + '<script>', 'x'.repeat(40) + ' y', 'x'.repeat(40) + '\n', 'x'.repeat(40) + '\u202e',
      'x'.repeat(40) + 'é', 'x'.repeat(40) + '/../../', 'x'.repeat(40) + '"', '{"t":"' + 'x'.repeat(40) + '"}',
    ]) await ko(jeton(E, { t, at: NOW }), `AE08 ${JSON.stringify(t)}`);
  });
  it('AE09 pseudo du profil hors charte même si le document handles existe déjà', async () => {
    // handles/Boris ne peut pas être créé par un client ; s'il existait (outil, ancienne règle), le
    // profil ne pourrait quand même pas l'adopter.
    const U = neuf();
    await h.seed('handles/Boris', { uid: U.uid });
    await ko(h.batch(U, [
      { op: 'set', path: `users/${U.uid}`, data: { handle: 'Boris', age15: true, createdAt: NOW } },
      await rateOp(U.uid, `h:${U.uid}`),
    ]), 'AE09 création du profil avec « Boris »');
    await h.seed('handles/Eve2', { uid: E.uid });
    await ko(h.batch(E, [
      { op: 'update', path: `users/${E.uid}`, data: { handle: 'Eve2' } },
      { op: 'delete', path: 'handles/eve' },
      await rateOp(E.uid, `h:${E.uid}`),
    ]), 'AE09 renommage du profil en « Eve2 »');
  });
});

describe('Entrées : parité appli / règles', () => {
  it('LE05 même charte et mêmes pseudos réservés que security/InputRules.kt', () => {
    const regles = fs.readFileSync(path.join(__dirname, '..', 'firestore.rules'), 'utf8');
    const kt = fs.readFileSync(path.join(__dirname, '..', '..', 'app', 'src', 'main', 'java', 'com', 'spiritua', 'tessera', 'security', 'InputRules.kt'), 'utf8');
    const charte = kt.match(/const val HANDLE_RULES_REGEX = "([^"]*)"/)[1];
    const motif = kt.match(/const val RESERVED_RULES_REGEX =\s*((?:"[^"]*"\s*\+?\s*)+)/)[1].match(/"([^"]*)"/g).map((s) => s.slice(1, -1)).join('');
    const liste = kt.match(/val RESERVED_EXACT: List<String> = listOf\(([\s\S]*?)\)/)[1].match(/"([^"]*)"/g).map((s) => `'${s.slice(1, -1)}'`).join(', ');
    assert.ok(regles.includes(`h.matches('${charte}')`), 'charte du pseudo identique');
    assert.ok(regles.includes(`!h.matches('.*${motif}.*')`), 'motif réservé identique');
    assert.ok(regles.includes(`return [${liste}];`), 'liste réservée identique');
  });
});
