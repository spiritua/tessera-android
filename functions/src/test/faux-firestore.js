'use strict';
/* Firestore Admin simulé (en mémoire), juste ce qu'utilisent reveil.js, nettoyage.js et relais.js. */
class Ts {
  constructor(m) { this.m = m; }
  static fromMillis(m) { return new Ts(m); }
  toMillis() { return this.m; }
}
const val = (v) => (v instanceof Ts ? v.m : v);

class Snap {
  constructor(db, path, data) { this.db = db; this.ref = db.doc(path); this.id = path.split('/').pop(); this._d = data; }
  get exists() { return this._d !== undefined; }
  data() { return this._d; }
  get(k) { return this._d && this._d[k]; }
}
class Ref {
  constructor(db, path) { this.db = db; this.path = path; this.id = path.split('/').pop(); }
  async get() { this.db.lectures++; return new Snap(this.db, this.path, this.db.docs.get(this.path)); }
  async set(d) { this.db.docs.set(this.path, d); }
}
class Query {
  constructor(db, test, f = [], o = null, n = Infinity, after = null) { Object.assign(this, { db, test, f, o, n, after }); }
  where(k, op, v) { if (op !== '<') throw new Error('op'); return new Query(this.db, this.test, [...this.f, [k, v]], this.o, this.n, this.after); }
  orderBy(k) { return new Query(this.db, this.test, this.f, k, this.n, this.after); }
  limit(n) { return new Query(this.db, this.test, this.f, this.o, n, this.after); }
  startAfter(s) { return new Query(this.db, this.test, this.f, this.o, this.n, s); }
  async get() {
    if (this.db.sansIndex && this.db.sansIndex(this)) throw new Error('FAILED_PRECONDITION: index manquant');
    let rows = [...this.db.docs.entries()].filter(([p]) => this.test(p))
      .filter(([, d]) => this.f.every(([k, v]) => d[k] !== undefined && val(d[k]) < val(v)));
    if (this.o) rows.sort((a, b) => val(a[1][this.o]) - val(b[1][this.o]) || (a[0] < b[0] ? -1 : 1));
    if (this.after) {
      const i = rows.findIndex(([p]) => p === this.after.ref.path);
      const av = val(this.after.data()[this.o]);
      rows = i >= 0 ? rows.slice(i + 1) : rows.filter(([p, d]) => val(d[this.o]) > av || (val(d[this.o]) === av && p > this.after.ref.path));
    }
    rows = rows.slice(0, this.n);
    this.db.lectures += Math.max(1, rows.length);
    const docs = rows.map(([p, d]) => new Snap(this.db, p, d));
    return { docs, size: docs.length, empty: docs.length === 0 };
  }
}
class FauxFirestore {
  constructor() { this.docs = new Map(); this.lectures = 0; this.suppressions = 0; }
  set(p, d) { this.docs.set(p, d); }
  doc(p) { return new Ref(this, p); }
  collection(c) { return new Query(this, (p) => { const s = p.split('/'); return s.length === 2 && s[0] === c; }); }
  collectionGroup(g) { return new Query(this, (p) => { const s = p.split('/'); return s.length % 2 === 0 && s[s.length - 2] === g; }); }
  async getAll(...refs) { this.lectures += refs.length; return refs.map((r) => new Snap(this, r.path, this.docs.get(r.path))); }
  batch() {
    const ops = [];
    return { delete: (r) => ops.push(r.path), commit: async () => { ops.forEach((p) => { this.docs.delete(p); this.suppressions++; }); } };
  }
  async runTransaction(fn) {
    const ops = [];
    const r = await fn({
      get: (x) => x.get(),
      delete: (x) => ops.push(() => this.docs.delete(x.path)),
      set: (x, d) => ops.push(() => this.docs.set(x.path, JSON.parse(JSON.stringify(d)))),
    });
    ops.forEach((o) => o());
    return r;
  }
}
module.exports = { FauxFirestore, Ts };
