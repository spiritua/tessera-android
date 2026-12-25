'use strict';
const { describe, it } = require('node:test');
const assert = require('node:assert/strict');
const { execFileSync } = require('node:child_process');
const fs = require('node:fs');
const path = require('node:path');
const { demanderRelais, serveursUtiles, Quota, TTL_S, QUOTA_MAX, QUOTA_FENETRE_MS } = require('../relais');

const CLE = 'cle-factice-0001', JETON = 'jeton-factice-0002';
const REPONSE = {
  iceServers: [
    { urls: ['stun:stun.cloudflare.com:3478', 'stun:stun.cloudflare.com:53'] },
    {
      urls: [
        'turn:turn.cloudflare.com:3478?transport=udp', 'turn:turn.cloudflare.com:53?transport=udp',
        'turn:turn.cloudflare.com:80?transport=tcp', 'turns:turn.cloudflare.com:5349?transport=tcp',
        'turns:turn.cloudflare.com:443?transport=tcp',
      ],
      username: 'u', credential: 'c',
    },
  ],
};
const rep = (status, corps) => ({ ok: status >= 200 && status < 300, status, json: async () => corps });

describe('relais des appels', () => {
  it('requête conforme, sans identifiant de compte', async () => {
    let vu;
    const r = await demanderRelais({ cle: `${CLE}\n`, jeton: `${JETON}\n`, fetch: async (url, o) => { vu = { url, o }; return rep(201, REPONSE); } });
    assert.equal(vu.url, `https://rtc.live.cloudflare.com/v1/turn/keys/${CLE}/credentials/generate-ice-servers`);
    assert.equal(vu.o.method, 'POST');
    assert.equal(vu.o.headers.Authorization, `Bearer ${JETON}`);
    assert.deepEqual(JSON.parse(vu.o.body), { ttl: TTL_S }); // rien d'autre, donc ni uid ni customIdentifier
    assert.equal(r.ttl, TTL_S);
    assert.equal(TTL_S, 2 * 3600); // RelaisAppel.MARGE_MS (Kotlin) en dépend
  });

  it('garde les TURN, retire STUN et port 53', () => {
    const s = serveursUtiles(REPONSE);
    assert.equal(s.length, 1);
    assert.deepEqual(s[0].urls, [
      'turn:turn.cloudflare.com:3478?transport=udp', 'turn:turn.cloudflare.com:80?transport=tcp',
      'turns:turn.cloudflare.com:5349?transport=tcp', 'turns:turn.cloudflare.com:443?transport=tcp',
    ]);
    assert.deepEqual([s[0].username, s[0].credential], ['u', 'c']);
  });

  it('refuse une réponse vide, incomplète ou réduite au port 53', () => {
    for (const r of [null, {}, { iceServers: [] }, { iceServers: [{ urls: ['turn:a.b:3478'] }] },
      { iceServers: [{ urls: 'turn:a.b:53', username: 'u', credential: 'c' }] }]) {
      assert.throws(() => serveursUtiles(r), { code: 'reponse' });
    }
  });

  it('les erreurs ne révèlent ni la clé, ni le jeton, ni la réponse', async () => {
    const cas = [
      [async () => rep(401, { x: JETON }), 'http-401'],
      [async () => { throw new Error(`échec ${CLE} ${JETON}`); }, 'reseau'],
      [(_, o) => new Promise((_ok, ko) => o.signal.addEventListener('abort', () => ko(o.signal.reason))), 'delai'],
    ];
    // Minuteur actif : celui d'AbortSignal.timeout ne garde pas le processus en vie.
    const garde = setTimeout(() => {}, 5000);
    for (const [fetch, code] of cas) {
      await assert.rejects(demanderRelais({ cle: CLE, jeton: JETON, fetch, delaiMs: 20 }), (e) => {
        assert.equal(e.code, code);
        assert.ok(!`${e.stack}${JSON.stringify(e)}${e.cause}`.includes(CLE));
        assert.ok(!`${e.stack}${e.cause}`.includes(JETON));
        return true;
      });
    }
    clearTimeout(garde);
  });

  it('secret absent ou mal formé : aucune requête', async () => {
    let n = 0;
    const fetch = async () => { n++; return rep(201, REPONSE); };
    for (const [cle, jeton] of [['', JETON], [CLE, ''], ['../autre/cle', JETON], [CLE, 'avec espace']]) {
      await assert.rejects(demanderRelais({ cle, jeton, fetch }), { code: 'configuration' });
    }
    assert.equal(n, 0);
  });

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
      fs.symlinkSync(path.join(src, 'node_modules'), path.join(d, 'node_modules'));
      if (actif) fs.writeFileSync(path.join(d, 'relais.actif'), '');
      return execFileSync(process.execPath, ['-e', code], {
        cwd: d, encoding: 'utf8',
        env: { PATH: process.env.PATH, GCLOUD_PROJECT: 'demo', TURN_CLE_ID: CLE, TURN_CLE_JETON: JETON },
      }).trim().split('\n').pop();
    } finally { fs.rmSync(d, { recursive: true, force: true }); }
  };
  const LISTE = `const f=require('./index.js');const {declaredParams:p}=require('firebase-functions/params');
    console.log(JSON.stringify({f:Object.keys(f).sort(),p:p.map(x=>x.name).sort()}))`;

  it('sans relais.actif : ni fonction ni secret déclarés', () => {
    const r = JSON.parse(charger(false, LISTE));
    assert.ok(!r.f.includes('relaisAppel'));
    assert.deepEqual(r.p, ['IMPOSER_APP_CHECK']);
  });

  it('avec relais.actif : fonction et secrets déclarés', () => {
    const r = JSON.parse(charger(true, LISTE));
    assert.ok(r.f.includes('relaisAppel') && r.f.includes('revoquerSessions'));
    assert.deepEqual(r.p, ['IMPOSER_APP_CHECK', 'TURN_CLE_ID', 'TURN_CLE_JETON']);
  });

  it('exige un compte vérifié, rend les serveurs, borne les demandes, ne journalise aucun secret', () => {
    const r = JSON.parse(charger(true, `
      const journal=[]; console.error=(...a)=>journal.push(a.join(' '));
      let etat=201, corps='';
      globalThis.fetch=async(u,o)=>{corps=o.body;return {ok:etat===201,status:etat,json:async()=>(${JSON.stringify(REPONSE)})}};
      const f=require('./index.js').relaisAppel;
      const ok={uid:'uid-secret',token:{email_verified:true,firebase:{sign_in_provider:'password'}}};
      const essai=async(auth)=>{try{return await f.run({auth,data:null})}catch(e){return e.code}};
      (async()=>{
        const anonyme=await essai(undefined);
        const nonVerifie=await essai({uid:'x',token:{email_verified:false,firebase:{sign_in_provider:'password'}}});
        const bon=await essai(ok);
        etat=500; const panne=await essai(ok); etat=201;
        let dernier; for(let i=0;i<${QUOTA_MAX};i++) dernier=await essai(ok);
        process.stdout.write(JSON.stringify({anonyme,nonVerifie,bon,panne,dernier,corps,journal})+'\\n');
      })();`));
    assert.equal(r.anonyme, 'unauthenticated');
    assert.equal(r.nonVerifie, 'permission-denied');
    assert.equal(r.bon.iceServers[0].username, 'u');
    assert.equal(r.panne, 'unavailable');
    assert.equal(r.dernier, 'resource-exhausted');
    assert.ok(!r.corps.includes('uid-secret'));
    assert.deepEqual(r.journal, ['relaisAppel http-500']);
  });
});
