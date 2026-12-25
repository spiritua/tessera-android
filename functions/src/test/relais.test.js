'use strict';
const { describe, it } = require('node:test');
const assert = require('node:assert/strict');
const { execFileSync } = require('node:child_process');
const fs = require('node:fs');
const path = require('node:path');
const {
  Metered, Reserve, serveursUtiles, Quota, VIE_S, RENOUVELLEMENT_MS, RESTE_MIN_MS, PROPAGATION_MS, PAUSE_MS, QUOTA_MAX, QUOTA_FENETRE_MS,
} = require('../relais');
const { FauxFirestore } = require('./faux-firestore');

const APP = 'appli-factice', CLE = 'cle-factice-0002';
// Forme documentée : un tableau, une adresse par serveur.
const REPONSE = [
  { urls: 'stun:stun.exemple.org:80' },
  { urls: 'turn:relais.exemple.org:80', username: 'u', credential: 'c' },
  { urls: 'turn:relais.exemple.org:80?transport=tcp', username: 'u', credential: 'c' },
  { urls: 'turn:relais.exemple.org:53', username: 'u', credential: 'c' },
  { urls: 'turns:relais.exemple.org:443?transport=tcp', username: 'u', credential: 'c' },
];
const rep = (status, corps) => ({ ok: status >= 200 && status < 300, status, json: async () => corps });

/** Metered simulé ; [o] : réponses remplacées. */
function faux(o = {}) {
  const vus = [];
  const fetch = async (url, r) => {
    const u = new URL(url);
    vus.push({ methode: r.method, chemin: u.pathname, hote: u.host, params: Object.fromEntries(u.searchParams), corps: r.body && JSON.parse(r.body), o: r });
    const cle = `${r.method} ${u.pathname.split('/').pop()}`;
    if (o[cle]) return o[cle](r);
    if (cle === 'POST credential') return rep(200, { username: 'u', password: 'c', expiryInSeconds: vus.at(-1).corps.expiryInSeconds, apiKey: 'cle-de-lecture' });
    if (cle === 'GET credentials') return rep(200, REPONSE);
    if (cle === 'GET current_usage') return rep(200, { quotaInGB: 0.5, usageInGB: 0.1, overageInGB: 0 });
    return rep(200, { success: true });
  };
  return { vus, fetch };
}

describe('Metered', () => {
  it('crée un identifiant qui expire, sans rien dire du compte', async () => {
    const f = faux();
    const s = await new Metered({ app: `https://${APP}.metered.live\n`, cle: `${CLE}\n`, fetch: f.fetch }).creer(VIE_S);
    assert.deepEqual(f.vus.map((v) => `${v.methode} ${v.hote}${v.chemin}`), [
      `POST ${APP}.metered.live/api/v1/turn/credential`, `GET ${APP}.metered.live/api/v1/turn/credentials`]);
    assert.deepEqual(f.vus[0].corps, { expiryInSeconds: VIE_S }); // rien d'autre : ni uid, ni pseudo, ni étiquette
    assert.deepEqual(f.vus[0].params, { secretKey: CLE });
    assert.deepEqual(f.vus[1].params, { apiKey: 'cle-de-lecture' });
    assert.ok(f.vus.every((v) => v.o.redirect === 'error'));
    assert.equal(s.length, 3);
  });

  it('identifiant sans expiration : refusé et supprimé, jamais donné pour temporaire', async () => {
    for (const expiryInSeconds of [undefined, null, 0, 999999]) {
      const f = faux({ 'POST credential': () => rep(200, { username: 'fixe', apiKey: 'k', expiryInSeconds }) });
      await assert.rejects(new Metered({ app: APP, cle: CLE, fetch: f.fetch }).creer(VIE_S), { code: 'sans-expiration' });
      assert.deepEqual([f.vus.at(-1).methode, f.vus.at(-1).corps], ['DELETE', { username: 'fixe' }]);
    }
  });

  it('quota : épuisé, disponible, ou illisible', async () => {
    const m = (r) => new Metered({ app: APP, cle: CLE, fetch: faux({ 'GET current_usage': () => r }).fetch }).epuise();
    assert.equal(await m(rep(200, { quotaInGB: 0.5, usageInGB: 0.5 })), true);
    assert.equal(await m(rep(200, { quotaInGB: 0.5, usageInGB: 0.4 })), false);
    assert.equal(await m(rep(400, {})), false);
    assert.equal(await m(rep(200, {})), false);
  });

  it('garde les TURN, retire STUN et port 53, accepte les deux formes de liste', () => {
    for (const r of [REPONSE, { iceServers: REPONSE }]) {
      assert.deepEqual(serveursUtiles(r).flatMap((x) => x.urls), [
        'turn:relais.exemple.org:80', 'turn:relais.exemple.org:80?transport=tcp', 'turns:relais.exemple.org:443?transport=tcp']);
    }
  });

  it('refuse une réponse vide, incomplète ou réduite au port 53', () => {
    for (const r of [null, {}, [], { iceServers: [] }, [{ urls: ['turn:a.b:3478'] }], [{ urls: 'turn:a.b:53', username: 'u', credential: 'c' }]]) {
      assert.throws(() => serveursUtiles(r), { code: 'reponse' });
    }
  });

  it('les erreurs ne révèlent ni l\'appli, ni la clé, ni la réponse', async () => {
    const cas = [
      [async () => rep(401, { x: CLE }), 'http-401'],
      [async (u) => { throw new Error(`échec ${u}`); }, 'reseau'],
      [(_, o) => new Promise((_ok, ko) => o.signal.addEventListener('abort', () => ko(o.signal.reason))), 'delai'],
    ];
    // Minuteur actif : celui d'AbortSignal.timeout ne garde pas le processus en vie.
    const garde = setTimeout(() => {}, 5000);
    for (const [fetch, code] of cas) {
      await assert.rejects(new Metered({ app: APP, cle: CLE, fetch, delaiMs: 20 }).creer(VIE_S), (e) => {
        assert.equal(e.code, code);
        for (const s of [APP, CLE]) assert.ok(!`${e.stack}${JSON.stringify(e)}${e.cause}`.includes(s));
        return true;
      });
    }
    clearTimeout(garde);
  });

  it('secret absent ou mal formé : refusé avant toute requête', () => {
    for (const [app, cle] of [['', CLE], [APP, ''], ['autre.site/x?', CLE], ['a@b', CLE], [APP, 'avec espace']]) {
      assert.throws(() => new Metered({ app, cle }), { code: 'configuration' });
    }
  });
});

describe('réserve d\'identifiants', () => {
  const MIN = 60_000;
  function banc() {
    const b = { t: Date.UTC(2027, 0, 1), crees: 0, epuise: false, panne: false, db: new FauxFirestore() };
    const f = { epuise: async () => b.epuise, creer: async (v) => { if (b.panne) throw Object.assign(new Error('x'), { code: 'http-500' }); b.crees++; assert.equal(v, VIE_S); return [{ urls: ['turn:x.org:80'], username: `u${b.crees}`, credential: 'c' }]; } };
    b.reserve = () => new Reserve(b.db, () => f, () => b.t);
    b.servir = async () => { try { return await b.reserve().servir(); } catch (e) { return e.code; } };
    return b;
  }

  it('première demande : prépare, sert une fois l\'identifiant utilisable', async () => {
    const b = banc();
    assert.equal(await b.servir(), 'preparation');
    assert.equal(await b.servir(), 'preparation');
    b.t += PROPAGATION_MS - 1;
    assert.equal(await b.servir(), 'preparation');
    b.t += 1;
    const r = await b.servir();
    assert.equal(r.iceServers[0].username, 'u1');
    assert.deepEqual(Object.keys(r).sort(), ['iceServers', 'ttl']);
    assert.equal(r.ttl, VIE_S - PROPAGATION_MS / 1000);
    assert.equal(b.crees, 1);
  });

  it('deux jours de tâche planifiée : toujours prêt, 2 h devant soi, 3 identifiants vivants au plus', async () => {
    const b = banc();
    await b.reserve().renouveler();
    b.t += 3 * MIN;
    let minimum = Infinity;
    for (let i = 1; i <= 2 * 24 * 60; i++) {
      b.t += MIN;
      if (i % 120 === 0) await b.reserve().renouveler();
      const r = await b.servir();
      assert.ok(r.iceServers, `minute ${i} : ${r}`);
      minimum = Math.min(minimum, r.ttl);
      assert.ok(b.db.docs.get('relais/actuel').ids.filter((x) => x.a > b.t).length <= 3);
    }
    assert.ok(minimum * 1000 >= VIE_S * 1000 - RENOUVELLEMENT_MS - 10 * MIN, `${minimum} s`);
    assert.ok(minimum * 1000 >= RESTE_MIN_MS);
    assert.ok(b.crees <= 26, `${b.crees} créations`);
  });

  it('tâche planifiée en panne : la demande suivante renouvelle, sans coupure', async () => {
    const b = banc();
    await b.reserve().renouveler();
    b.t += RENOUVELLEMENT_MS + 11 * MIN;
    assert.equal((await b.servir()).iceServers[0].username, 'u1');
    assert.equal(b.crees, 2);
    b.t += 3 * MIN;
    assert.equal((await b.servir()).iceServers[0].username, 'u2');
  });

  it('fournisseur en panne : une seule tentative par pause', async () => {
    const c = banc();
    c.panne = true;
    assert.equal(await c.servir(), 'http-500');
    c.panne = false;
    assert.equal(await c.servir(), 'preparation');
    assert.equal(c.crees, 0);
    c.t += PAUSE_MS;
    await c.servir();
    assert.equal(c.crees, 1);
  });

  it('quota mensuel épuisé : relais refusé aussitôt, repris quand il revient', async () => {
    const b = banc();
    await b.reserve().renouveler();
    b.t += RENOUVELLEMENT_MS;
    b.epuise = true;
    await assert.rejects(b.reserve().renouveler(), { code: 'quota-epuise' });
    b.t += 3 * MIN;
    assert.equal(await b.servir(), 'quota-epuise');
    assert.equal(b.crees, 1);
    b.epuise = false;
    b.t += RENOUVELLEMENT_MS;
    await b.reserve().renouveler();
    b.t += 3 * MIN;
    assert.equal((await b.servir()).iceServers[0].username, 'u2');
  });
});

describe('quota par compte', () => {
  it('quota par compte, fenêtre glissante, mémoire bornée', () => {
    let t = 0;
    const q = new Quota({ maintenant: () => t, maxComptes: 2 });
    for (let i = 0; i < QUOTA_MAX; i++) { t = i * 1000; assert.equal(q.autoriser('a'), true); }
    assert.equal(q.autoriser('a'), false);
    assert.equal(q.autoriser('b'), true);
    t = QUOTA_FENETRE_MS; // la première demande vient de sortir de la fenêtre
    assert.equal(q.autoriser('a'), true);
    assert.equal(q.autoriser('a'), false);
    q.autoriser('c');
    assert.equal(q.comptes.size, 2);
  });
});

// La fonction n'est déclarée que si le script de déploiement a posé le fichier relais.actif : un secret
// déclaré mais absent ferait échouer le déploiement de TOUTES les fonctions.
describe('déclaration de relaisAppel', () => {
  const src = path.join(__dirname, '..');
  const charger = (actif, code) => {
    const d = fs.mkdtempSync(path.join(require('node:os').tmpdir(), 'relais-'));
    try {
      for (const f of fs.readdirSync(src).filter((n) => n.endsWith('.js'))) fs.copyFileSync(path.join(src, f), path.join(d, f));
      fs.mkdirSync(path.join(d, 'test'));
      fs.copyFileSync(path.join(__dirname, 'faux-firestore.js'), path.join(d, 'test', 'faux-firestore.js'));
      fs.symlinkSync(path.join(src, 'node_modules'), path.join(d, 'node_modules'));
      if (actif) fs.writeFileSync(path.join(d, 'relais.actif'), '');
      return execFileSync(process.execPath, ['-e', code], {
        cwd: d, encoding: 'utf8',
        env: { PATH: process.env.PATH, GCLOUD_PROJECT: 'demo', METERED_APP: APP, METERED_CLE_SECRETE: CLE },
      }).trim().split('\n').pop();
    } finally { fs.rmSync(d, { recursive: true, force: true }); }
  };
  const LISTE = `const f=require('./index.js');const {declaredParams:p}=require('firebase-functions/params');
    console.log(JSON.stringify({f:Object.keys(f).sort(),p:p.map(x=>x.name).sort()}))`;

  it('sans relais.actif : ni fonction ni secret déclarés', () => {
    const r = JSON.parse(charger(false, LISTE));
    assert.ok(!r.f.includes('relaisAppel') && !r.f.includes('renouvelerRelais'));
    assert.deepEqual(r.p, ['IMPOSER_APP_CHECK']);
  });

  it('avec relais.actif : fonction et secrets déclarés', () => {
    const r = JSON.parse(charger(true, LISTE));
    assert.ok(r.f.includes('relaisAppel') && r.f.includes('renouvelerRelais') && r.f.includes('revoquerSessions'));
    assert.deepEqual(r.p, ['IMPOSER_APP_CHECK', 'METERED_APP', 'METERED_CLE_SECRETE']);
  });

  it('exige un compte vérifié, rend les serveurs, borne les demandes, ne journalise aucun secret', () => {
    const r = JSON.parse(charger(true, `
      const journal=[]; console.error=(...a)=>journal.push(a.join(' '));
      let etat=200, envoye='';
      const {FauxFirestore}=require('./test/faux-firestore'); const db=new FauxFirestore();
      const A=require('firebase-admin/firestore'); 
      globalThis.fetch=async(u,o)=>{envoye+=u+(o.body||'');return {ok:etat===200,status:etat,json:async()=>
        u.includes('/credential?')?{username:'u',apiKey:'k',expiryInSeconds:${VIE_S}}:u.includes('usage')?{}:${JSON.stringify(REPONSE)}}};
      Object.defineProperty(A,'getFirestore',{value:()=>db});
      const vrai=Date.now; let decalage=0; Date.now=()=>vrai()+decalage;
      const f=require('./index.js').relaisAppel;
      const ok={uid:'uid-secret',token:{email_verified:true,firebase:{sign_in_provider:'password'}}};
      const essai=async(auth)=>{try{return await f.run({auth,data:null})}catch(e){return e.code}};
      (async()=>{
        const anonyme=await essai(undefined);
        const nonVerifie=await essai({uid:'x',token:{email_verified:false,firebase:{sign_in_provider:'password'}}});
        etat=500; const panne=await essai(ok); etat=200;
        decalage+=${PAUSE_MS}; const prepare=await essai(ok);
        decalage+=${PROPAGATION_MS}; const bon=await essai(ok);
        let dernier; for(let i=0;i<${QUOTA_MAX};i++) dernier=await essai(ok);
        process.stdout.write(JSON.stringify({anonyme,nonVerifie,bon,panne,prepare,dernier,envoye,journal})+'\\n');
      })();`));
    assert.equal(r.anonyme, 'unauthenticated');
    assert.equal(r.nonVerifie, 'permission-denied');
    assert.equal(r.bon.iceServers[0].username, 'u');
    assert.equal(r.panne, 'unavailable');
    assert.equal(r.dernier, 'resource-exhausted');
    assert.equal(r.prepare, 'unavailable');
    assert.ok(r.envoye.includes('expiryInSeconds') && !r.envoye.includes('uid-secret'));
    assert.deepEqual(r.journal, ['relais http-500', 'relais preparation']);
  });
});
