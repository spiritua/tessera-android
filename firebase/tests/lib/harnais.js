'use strict';
/*
 * Harnais commun aux deux moteurs :
 *  - HARNAIS=local (défaut) : interpréteur de règles ./regles.js (bac à sable sans émulateur) ;
 *  - HARNAIS=emulateur      : émulateurs officiels Firestore + Storage via @firebase/rules-unit-testing
 *                             (à lancer par `npm run test:emulateur`, ex. dans GitHub Actions).
 * Les tests n'utilisent que cette interface : ils sont identiques dans les deux modes.
 */
const fs = require('fs');
const path = require('path');
const R = require('./regles');

const ROOT = path.join(__dirname, '..', '..');
const FIRESTORE_RULES = fs.readFileSync(path.join(ROOT, 'firestore.rules'), 'utf8');
const STORAGE_RULES = fs.readFileSync(path.join(ROOT, 'storage.rules'), 'utf8');
const BUCKET = 'tessera-test.appspot.com';

// ---------- Valeurs portables ----------
const NOW = Symbol('heure-serveur');
const T = {
  now: NOW,                                        // = serverTimestamp() → request.time
  at: (ms) => new R.Ts(Math.round(ms)),            // horodatage fixé par le client
  ago: (ms) => new R.Ts(Math.round(Date.now() - ms)),
  in: (ms) => new R.Ts(Math.round(Date.now() + ms)),
};
const MIN = 60000, H = 3600000;
const B = (n, fill = 7) => new R.Bytes(new Uint8Array(n).fill(fill));
const Bhex = (hex) => new R.Bytes(Uint8Array.from(Buffer.from(hex, 'hex')));

function resolveLocal(v, now) {
  if (v === NOW) return new R.Ts(now);
  if (Array.isArray(v)) return v.map(x => resolveLocal(x, now));
  if (v && typeof v === 'object' && Object.getPrototypeOf(v) === Object.prototype) {
    const o = {}; for (const k of Object.keys(v)) o[k] = resolveLocal(v[k], now); return o;
  }
  return v;
}

// ---------- Moteur local ----------
class Local {
  constructor() {
    this.fsAst = R.parse(FIRESTORE_RULES);
    this.stAst = R.parse(STORAGE_RULES);
    this.docs = new Map();
    this.objects = new Map();
  }
  async clear() { this.docs.clear(); this.objects.clear(); }
  async seed(p, data) { this.docs.set(p, resolveLocal(data, Date.now())); }
  async seedObject(p, { size, contentType = 'application/octet-stream', metadata = {}, timeCreated = T.now }) {
    this.objects.set(p, { size, contentType, metadata, timeCreated: timeCreated === NOW ? new R.Ts(Date.now()) : timeCreated });
  }
  async raw(p) { return this.docs.get(p); }

  _auth(user) {
    if (!user) return null;
    return {
      uid: user.uid,
      token: Object.assign({
        email: user.uid + '@exemple.test',
        email_verified: user.verified !== false,
        firebase: { sign_in_provider: user.provider || 'password' },
      }, user.claims || {}),
    };
  }
  _resource(p, data) {
    if (data === undefined) return null;
    const segs = p.split('/');
    return { data, id: segs[segs.length - 1], __name__: new R.RPath(['databases', '(default)', 'documents', ...segs]) };
  }
  _ctx(pre, post, limit) {
    const seen = new Set();
    return {
      docAccess: (fn, pth) => {
        const s = pth.segs;
        if (s[0] !== 'databases' || s[2] !== 'documents') R.RuleError && (() => { throw new R.RuleError('chemin hors base'); })();
        const p = s.slice(3).join('/');
        const after = fn.endsWith('After');
        seen.add(p + (after ? '#apres' : ''));
        if (seen.size > limit) throw new R.RuleError('trop d\'accès documents');
        const db = after ? post : pre;
        if (fn.startsWith('exists')) return db.has(p);
        if (!db.has(p)) throw new R.RuleError('get : document absent ' + p);
        return this._resource(p, db.get(p));
      },
    };
  }
  _eval(user, segs, method, vars, ctx, svc = 'cloud.firestore') {
    const base = Object.assign({ database: '(default)' }, vars);
    const ast = svc === 'cloud.firestore' ? this.fsAst : this.stAst;
    const full = svc === 'cloud.firestore' ? ['databases', '(default)', 'documents', ...segs] : segs;
    return R.authorize(ast, svc, full, method, base, ctx);
  }

  async batch(user, ops) {
    const now = Date.now();
    const pre = this.docs;
    const post = new Map(pre);
    const plan = [];
    for (const op of ops) {
      const existed = post.has(op.path);
      if (op.op === 'delete') { plan.push({ op, method: 'delete', existed }); post.delete(op.path); continue; }
      const data = resolveLocal(op.data, now);
      if (op.op === 'update') {
        if (!existed) return { ok: false, why: 'update : document introuvable' };
        post.set(op.path, Object.assign({}, post.get(op.path), data));
        plan.push({ op, method: 'update' });
      } else { // set
        post.set(op.path, data);
        plan.push({ op, method: pre.has(op.path) ? 'update' : 'create' });
      }
    }
    const limit = ops.length > 1 ? 20 : 10;
    const auth = this._auth(user);
    for (const st of plan) {
      const p = st.op.path;
      const request = {
        auth, time: new R.Ts(now), method: st.method,
        path: new R.RPath(['databases', '(default)', 'documents', ...p.split('/')]),
        resource: st.method === 'delete' ? null : this._resource(p, post.get(p)),
      };
      const r = this._eval(user, p.split('/'), st.method, { request, resource: this._resource(p, pre.get(p)) }, this._ctx(pre, post, limit));
      if (!r.allowed) return { ok: false, why: `${st.method} ${p} refusé ${r.errors.slice(0, 3).join(' | ')}` };
    }
    this.docs = post;
    return { ok: true };
  }
  async get(user, p) {
    const auth = this._auth(user);
    const request = { auth, time: new R.Ts(Date.now()), method: 'get', path: new R.RPath(['databases', '(default)', 'documents', ...p.split('/')]) };
    const r = this._eval(user, p.split('/'), 'get', { request, resource: this._resource(p, this.docs.get(p)) }, this._ctx(this.docs, this.docs, 10));
    return { ok: r.allowed, why: r.errors.join(' | '), data: r.allowed ? this.docs.get(p) : undefined };
  }
  async list(user, coll, { limit, where = [] } = {}) {
    const auth = this._auth(user);
    const now = Date.now();
    const request = { auth, time: new R.Ts(now), method: 'list', query: limit === undefined ? {} : { limit } };
    // Règles de liste qui portent sur `resource` : comme Firestore, la requête doit PROUVER la
    // condition par ses contraintes. On évalue la règle sur le document « pire cas » permis par les
    // contraintes where (borne exclue : ± 1 ms) ; un champ non contraint est absent, donc refusé.
    const data = {};
    for (const [champ, op, valeur] of where) {
      const v = resolveLocal(valeur, now);
      if (op === '>') data[champ] = v instanceof R.Ts ? new R.Ts(v.ms + 1) : v + 1;
      else if (op === '<') data[champ] = v instanceof R.Ts ? new R.Ts(v.ms - 1) : v - 1;
      else if (['>=', '<=', '=='].includes(op)) data[champ] = v;
      else throw new Error('opérateur where non simulé : ' + op);
    }
    const resource = this._resource(`${coll}/__liste__`, data);
    const r = this._eval(user, [...coll.split('/'), '__liste__'], 'list', { request, resource }, this._ctx(this.docs, this.docs, 10));
    return { ok: r.allowed, why: r.errors.join(' | ') };
  }
  async listGroup(user, group, { limit } = {}) {
    const auth = this._auth(user);
    const request = { auth, time: new R.Ts(Date.now()), method: 'list', query: limit === undefined ? {} : { limit } };
    // Une requête de groupe n'est autorisée que par un match /{chemin=**}/<groupe>/{id}.
    const r = this._eval(user, ['__groupe__', group, '__liste__'], 'list', { request }, this._ctx(this.docs, this.docs, 10));
    return { ok: r.allowed, why: r.errors.join(' | ') };
  }
  // ----- Storage -----
  async upload(user, p, { size, contentType = 'application/octet-stream', metadata = {} }) {
    const existing = this.objects.get(p);
    const now = Date.now();
    const method = existing ? 'update' : 'create';
    const request = {
      auth: this._auth(user), time: new R.Ts(now), method,
      resource: { size, contentType, metadata, name: p, bucket: BUCKET },
    };
    const resource = existing ? Object.assign({ name: p, bucket: BUCKET }, existing) : null;
    const r = this._eval(user, ['b', BUCKET, 'o', ...p.split('/')], method, { request, resource }, this._ctx(this.docs, this.docs, 10), 'firebase.storage');
    if (r.allowed) this.objects.set(p, { size, contentType, metadata, timeCreated: new R.Ts(now) });
    return { ok: r.allowed, why: r.errors.join(' | ') };
  }
  async download(user, p) {
    const existing = this.objects.get(p);
    const request = { auth: this._auth(user), time: new R.Ts(Date.now()), method: 'get' };
    const resource = existing ? Object.assign({ name: p, bucket: BUCKET }, existing) : null;
    const r = this._eval(user, ['b', BUCKET, 'o', ...p.split('/')], 'get', { request, resource }, this._ctx(this.docs, this.docs, 10), 'firebase.storage');
    return { ok: r.allowed, why: r.errors.join(' | ') };
  }
  async close() {}
}

// ---------- Émulateur officiel ----------
class Emulateur {
  async init() {
    const rut = require('@firebase/rules-unit-testing');
    this.fsmod = require('firebase/firestore');
    this.stmod = require('firebase/storage');
    this.env = await rut.initializeTestEnvironment({
      projectId: 'tessera-test',
      firestore: { rules: FIRESTORE_RULES },
      storage: { rules: STORAGE_RULES },
    });
  }
  _conv(v) {
    const F = this.fsmod;
    if (v === NOW) return F.serverTimestamp();
    if (v instanceof R.Ts) return F.Timestamp.fromMillis(v.ms);
    if (v instanceof R.Bytes) return F.Bytes.fromUint8Array(v.u8);
    if (v && typeof v.toMillis === 'function') return F.Timestamp.fromMillis(v.toMillis());
    if (Array.isArray(v)) return v.map(x => this._conv(x));
    if (v && typeof v === 'object') { const o = {}; for (const k of Object.keys(v)) o[k] = this._conv(v[k]); return o; }
    return v;
  }
  _ctx(user) {
    if (!user) return this.env.unauthenticatedContext();
    return this.env.authenticatedContext(user.uid, Object.assign({
      email: user.uid + '@exemple.test',
      email_verified: user.verified !== false,
      firebase: { sign_in_provider: user.provider || 'password' },
    }, user.claims || {}));
  }
  async clear() { await this.env.clearFirestore(); try { await this.env.clearStorage(); } catch (_) { /* vide */ } }
  async seed(p, data) {
    await this.env.withSecurityRulesDisabled(async (c) => { await this.fsmod.setDoc(this.fsmod.doc(c.firestore(), p), this._conv(data)); });
  }
  async seedObject(p, { size, contentType = 'application/octet-stream', metadata = {}, timeCreated }) {
    if (timeCreated && timeCreated !== NOW) throw new Error('SKIP_EMULATEUR: timeCreated non simulable dans l\'émulateur Storage');
    await this.env.withSecurityRulesDisabled(async (c) => {
      await this.stmod.uploadBytes(this.stmod.ref(c.storage(BUCKET), p), new Uint8Array(size), { contentType, customMetadata: metadata });
    });
  }
  async raw(p) {
    let out; await this.env.withSecurityRulesDisabled(async (c) => { const s = await this.fsmod.getDoc(this.fsmod.doc(c.firestore(), p)); out = s.exists() ? s.data() : undefined; });
    return out;
  }
  async _try(fn) { try { await fn(); return { ok: true }; } catch (e) { return { ok: false, why: String(e && (e.code || e.message)) }; } }
  async batch(user, ops) {
    const F = this.fsmod; const db = this._ctx(user).firestore();
    return this._try(async () => {
      const b = F.writeBatch(db);
      for (const op of ops) {
        const ref = F.doc(db, op.path);
        if (op.op === 'set') b.set(ref, this._conv(op.data));
        else if (op.op === 'update') b.update(ref, this._conv(op.data));
        else b.delete(ref);
      }
      await b.commit();
    });
  }
  async get(user, p) { const F = this.fsmod; const db = this._ctx(user).firestore(); return this._try(() => F.getDoc(F.doc(db, p))); }
  /** suite = [champ, valeur, id] : page suivante, triée par ce champ puis par identifiant (le moteur local n'en tient pas compte). */
  async list(user, coll, { limit, where = [], suite } = {}) {
    const F = this.fsmod; const db = this._ctx(user).firestore();
    const c = where.map(([champ, op, valeur]) => F.where(champ, op, this._conv(valeur)));
    if (suite) c.push(F.orderBy(suite[0]), F.orderBy(F.documentId()), F.startAfter(this._conv(suite[1]), suite[2]));
    if (limit !== undefined) c.push(F.limit(limit));
    return this._try(() => F.getDocs(F.query(F.collection(db, coll), ...c)));
  }
  async listGroup(user, group, { limit } = {}) {
    const F = this.fsmod; const db = this._ctx(user).firestore();
    const q = limit === undefined ? F.query(F.collectionGroup(db, group)) : F.query(F.collectionGroup(db, group), F.limit(limit));
    return this._try(() => F.getDocs(q));
  }
  async upload(user, p, { size, contentType = 'application/octet-stream', metadata = {} }) {
    const S = this.stmod; const st = this._ctx(user).storage(BUCKET);
    return this._try(() => S.uploadBytes(S.ref(st, p), new Uint8Array(size), { contentType, customMetadata: metadata }));
  }
  async download(user, p) { const S = this.stmod; const st = this._ctx(user).storage(BUCKET); return this._try(() => S.getMetadata(S.ref(st, p))); }
  async close() { await this.env.cleanup(); }
}

async function creerHarnais() {
  if (process.env.HARNAIS === 'emulateur') { const e = new Emulateur(); await e.init(); e.mode = 'emulateur'; return e; }
  const l = new Local(); l.mode = 'local'; return l;
}

module.exports = { creerHarnais, T, B, Bhex, MIN, H, NOW };
