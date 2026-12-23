'use strict';
/*
 * Mini-interpréteur du langage des règles de sécurité Firebase (rules_version 2).
 *
 * Pourquoi : l'émulateur officiel (cloud-firestore-emulator.jar) se télécharge depuis
 * storage.googleapis.com, hôte bloqué dans le bac à sable de développement. Ce moteur
 * permet de lancer la batterie d'attaques localement. En CI (GitHub Actions), la même
 * batterie tourne contre l'émulateur officiel (HARNAIS=emulateur) : c'est l'émulateur
 * qui fait foi.
 *
 * Sémantique reproduite (sous-ensemble utilisé par nos règles) :
 *  - match imbriqués, jokers {x} et {x=**}, allow read/write/get/list/create/update/delete ;
 *  - fonctions avec let, portée lexicale, variables de chemin ;
 *  - erreurs = refus ; && et || tolèrent l'erreur comme le moteur Google
 *    (erreur || vrai = vrai ; erreur && faux = faux) ;
 *  - get/exists (état avant), getAfter/existsAfter (état après le lot), limite d'accès
 *    documents (10 par requête simple, 20 par lot) ;
 *  - types : null, bool, int, float, string, bytes, list, map, set, timestamp, duration, path ;
 *  - méthodes : size, matches, keys, values, diff().affectedKeys(), hasOnly/hasAll/hasAny,
 *    get(k, défaut), toMillis, hashing.sha256, duration.value, int(), string()...
 */
const crypto = require('crypto');

class RuleError extends Error {}
const fail = (m) => { throw new RuleError(m); };

// ---------- Valeurs ----------
class Bytes { constructor(u8) { this.u8 = u8 instanceof Uint8Array ? u8 : Uint8Array.from(u8); } }
class Ts { constructor(ms) { this.ms = ms; } }
class Dur { constructor(ms) { this.ms = ms; } }
class RSet { constructor(arr) { this.items = []; for (const x of arr) if (!this.items.some(y => eq(x, y))) this.items.push(x); } }
class RPath { constructor(segs) { this.segs = segs; } toString() { return '/' + this.segs.join('/'); } }
class MapDiff {
  constructor(a, b) { this.a = a; this.b = b; }
  added() { return new RSet(Object.keys(this.a).filter(k => !(k in this.b))); }
  removed() { return new RSet(Object.keys(this.b).filter(k => !(k in this.a))); }
  changed() { return new RSet(Object.keys(this.a).filter(k => k in this.b && !eq(this.a[k], this.b[k]))); }
  unchanged() { return new RSet(Object.keys(this.a).filter(k => k in this.b && eq(this.a[k], this.b[k]))); }
  affected() { return new RSet([...this.added().items, ...this.removed().items, ...this.changed().items]); }
}
const isMap = (v) => v !== null && typeof v === 'object' && (Object.getPrototypeOf(v) === Object.prototype || Object.getPrototypeOf(v) === null);

function typeOf(v) {
  if (v === null || v === undefined) return 'null';
  if (typeof v === 'boolean') return 'bool';
  if (typeof v === 'number') return Number.isInteger(v) ? 'int' : 'float';
  if (typeof v === 'string') return 'string';
  if (v instanceof Bytes) return 'bytes';
  if (v instanceof Ts) return 'timestamp';
  if (v instanceof Dur) return 'duration';
  if (v instanceof RSet) return 'set';
  if (v instanceof RPath) return 'path';
  if (v instanceof MapDiff) return 'mapdiff';
  if (Array.isArray(v)) return 'list';
  if (isMap(v)) return 'map';
  return 'unknown';
}

function eq(a, b) {
  const ta = typeOf(a), tb = typeOf(b);
  if ((ta === 'int' || ta === 'float') && (tb === 'int' || tb === 'float')) return a === b;
  if (ta !== tb) return false;
  switch (ta) {
    case 'null': return true;
    case 'bytes': return a.u8.length === b.u8.length && a.u8.every((x, i) => x === b.u8[i]);
    case 'timestamp': case 'duration': return a.ms === b.ms;
    case 'path': return a.toString() === b.toString();
    case 'list': return a.length === b.length && a.every((x, i) => eq(x, b[i]));
    case 'set': return a.items.length === b.items.length && a.items.every(x => b.items.some(y => eq(x, y)));
    case 'map': { const ka = Object.keys(a), kb = Object.keys(b); return ka.length === kb.length && ka.every(k => k in b && eq(a[k], b[k])); }
    default: return a === b;
  }
}

function cmp(a, b) {
  const ta = typeOf(a), tb = typeOf(b);
  const num = (t) => t === 'int' || t === 'float';
  if (num(ta) && num(tb)) return a < b ? -1 : a > b ? 1 : 0;
  if (ta === 'string' && tb === 'string') return a < b ? -1 : a > b ? 1 : 0;
  if ((ta === 'timestamp' && tb === 'timestamp') || (ta === 'duration' && tb === 'duration')) return a.ms < b.ms ? -1 : a.ms > b.ms ? 1 : 0;
  fail(`comparaison impossible ${ta}/${tb}`);
}

// ---------- Lexer ----------
function lex(src) {
  const toks = []; let i = 0;
  const two = ['==', '!=', '<=', '>=', '&&', '||', '**'];
  while (i < src.length) {
    const c = src[i];
    if (/\s/.test(c)) { i++; continue; }
    if (src.startsWith('//', i)) { while (i < src.length && src[i] !== '\n') i++; continue; }
    if (src.startsWith('/*', i)) { const j = src.indexOf('*/', i + 2); i = j < 0 ? src.length : j + 2; continue; }
    if (/[A-Za-z_]/.test(c)) { let j = i; while (j < src.length && /[A-Za-z0-9_]/.test(src[j])) j++; toks.push({ t: 'id', v: src.slice(i, j) }); i = j; continue; }
    if (/[0-9]/.test(c)) {
      let j = i; while (j < src.length && /[0-9]/.test(src[j])) j++;
      let isF = false;
      if (src[j] === '.' && /[0-9]/.test(src[j + 1] || '')) { isF = true; j++; while (j < src.length && /[0-9]/.test(src[j])) j++; }
      toks.push({ t: 'num', v: Number(src.slice(i, j)), f: isF }); i = j; continue;
    }
    if (c === '"' || c === "'") {
      let j = i + 1, s = '';
      while (j < src.length && src[j] !== c) {
        if (src[j] === '\\') { const n = src[j + 1]; s += n === 'n' ? '\n' : n === 't' ? '\t' : n; j += 2; } else s += src[j++];
      }
      toks.push({ t: 'str', v: s }); i = j + 1; continue;
    }
    const d = src.slice(i, i + 2);
    if (two.includes(d)) { toks.push({ t: 'op', v: d }); i += 2; continue; }
    if ('{}()[];,.:?!=<>+-*/%$'.includes(c)) { toks.push({ t: 'op', v: c }); i++; continue; }
    throw new Error(`Caractère inattendu '${c}' à ${i}`);
  }
  toks.push({ t: 'eof' });
  return toks;
}

// ---------- Parser ----------
function parse(src) {
  const T = lex(src); let p = 0;
  const peek = (o = 0) => T[p + o];
  const is = (v, o = 0) => { const k = T[p + o]; return k && (k.t === 'op' || k.t === 'id') && k.v === v; };
  const next = () => T[p++];
  const expect = (v) => { const k = next(); if (!k || k.v !== v) throw new Error(`Attendu '${v}', trouvé '${k && k.v}' (jeton ${p})`); return k; };
  const ident = () => { const k = next(); if (k.t !== 'id') throw new Error(`Identifiant attendu, trouvé ${k.v}`); return k.v; };

  function program() {
    const out = { services: [] };
    while (peek().t !== 'eof') {
      if (is('rules_version')) { next(); expect('='); next(); if (is(';')) next(); continue; }
      if (is('service')) {
        next(); let name = ident(); while (is('.')) { next(); name += '.' + ident(); }
        expect('{'); out.services.push({ name, body: body() }); expect('}'); continue;
      }
      throw new Error('Jeton inattendu au niveau supérieur : ' + peek().v);
    }
    return out;
  }
  function pattern() {
    const segs = [];
    while (is('/')) {
      next();
      if (is('{')) {
        next(); const name = ident(); let rest = false;
        if (is('=')) { next(); expect('**'); rest = true; }
        expect('}'); segs.push({ v: name, rest });
      } else {
        let s = ident(); while (is('-')) { next(); s += '-' + ident(); } segs.push({ lit: s });
      }
    }
    return segs;
  }
  function body() {
    const b = { matches: [], allows: [], fns: {} };
    while (!is('}')) {
      if (is('match')) { next(); const pat = pattern(); expect('{'); b.matches.push({ pat, body: body() }); expect('}'); }
      else if (is('allow')) {
        next(); const methods = [ident()]; while (is(',')) { next(); methods.push(ident()); }
        let cond = { k: 'lit', v: true };
        if (is(':')) { next(); expect('if'); cond = expr(); }
        expect(';'); b.allows.push({ methods, cond });
      } else if (is('function')) {
        next(); const name = ident(); expect('('); const params = [];
        if (!is(')')) { params.push(ident()); while (is(',')) { next(); params.push(ident()); } }
        expect(')'); expect('{'); const lets = [];
        while (is('let')) { next(); const n = ident(); expect('='); lets.push([n, expr()]); expect(';'); }
        expect('return'); const ret = expr(); if (is(';')) next(); expect('}');
        b.fns[name] = { params, lets, ret };
      } else throw new Error('Jeton inattendu dans un bloc : ' + peek().v);
    }
    return b;
  }
  function expr() { return ternary(); }
  function ternary() {
    const c = or();
    if (is('?')) { next(); const a = ternary(); expect(':'); const b = ternary(); return { k: 'tern', c, a, b }; }
    return c;
  }
  function or() { let l = and(); while (is('||')) { next(); l = { k: 'or', l, r: and() }; } return l; }
  function and() { let l = rel(); while (is('&&')) { next(); l = { k: 'and', l, r: rel() }; } return l; }
  function rel() {
    let l = add();
    for (;;) {
      if (['==', '!=', '<', '<=', '>', '>='].some(o => is(o))) { const op = next().v; l = { k: 'bin', op, l, r: add() }; }
      else if (is('in')) { next(); l = { k: 'bin', op: 'in', l, r: add() }; }
      else if (is('is')) { next(); l = { k: 'is', l, type: ident() }; }
      else return l;
    }
  }
  function add() { let l = mul(); while (is('+') || is('-')) { const op = next().v; l = { k: 'bin', op, l, r: mul() }; } return l; }
  function mul() { let l = unary(); while (is('*') || is('/') || is('%')) { const op = next().v; l = { k: 'bin', op, l, r: unary() }; } return l; }
  function unary() {
    if (is('!')) { next(); return { k: 'not', e: unary() }; }
    if (is('-')) { next(); return { k: 'neg', e: unary() }; }
    return postfix();
  }
  function postfix() {
    let e = primary();
    for (;;) {
      if (is('.')) { next(); const name = ident(); if (is('(')) e = { k: 'mcall', obj: e, name, args: args() }; else e = { k: 'member', obj: e, name }; }
      else if (is('[')) { next(); const i = expr(); expect(']'); e = { k: 'index', obj: e, i }; }
      else return e;
    }
  }
  function args() { expect('('); const a = []; if (!is(')')) { a.push(expr()); while (is(',')) { next(); a.push(expr()); } } expect(')'); return a; }
  function primary() {
    const k = peek();
    if (k.t === 'num') { next(); return { k: 'lit', v: k.v, f: k.f }; }
    if (k.t === 'str') { next(); return { k: 'lit', v: k.v }; }
    if (is('(')) { next(); const e = expr(); expect(')'); return e; }
    if (is('[')) { next(); const items = []; if (!is(']')) { items.push(expr()); while (is(',')) { next(); items.push(expr()); } } expect(']'); return { k: 'list', items }; }
    if (is('{')) {
      next(); const entries = [];
      if (!is('}')) { do { if (is(',')) next(); const key = expr(); expect(':'); entries.push([key, expr()]); } while (is(',')); }
      expect('}'); return { k: 'map', entries };
    }
    if (is('/')) { // littéral de chemin
      const segs = [];
      while (is('/')) {
        next();
        if (is('$')) { next(); expect('('); segs.push({ e: expr() }); expect(')'); }
        else { let s = ident(); while (is('-')) { next(); s += '-' + ident(); } segs.push({ lit: s }); }
      }
      return { k: 'path', segs };
    }
    if (k.t === 'id') {
      next();
      if (k.v === 'true') return { k: 'lit', v: true };
      if (k.v === 'false') return { k: 'lit', v: false };
      if (k.v === 'null') return { k: 'lit', v: null };
      if (is('(')) return { k: 'call', name: k.v, args: args() };
      return { k: 'var', name: k.v };
    }
    throw new Error('Expression inattendue : ' + k.v);
  }
  return program();
}

// ---------- Évaluation ----------
const UNITS = { w: 604800000, d: 86400000, h: 3600000, m: 60000, s: 1000, ms: 1, ns: 1e-6 };

function member(obj, name) {
  const t = typeOf(obj);
  if (t === 'map') { if (!(name in obj)) fail(`champ absent : ${name}`); return obj[name]; }
  fail(`accès .${name} sur ${t}`);
}

function callMethod(obj, name, a) {
  const t = typeOf(obj);
  const need = (n) => { if (a.length !== n) fail(`${name} : ${n} argument(s) attendu(s)`); };
  const asItems = (v) => { const tv = typeOf(v); if (tv === 'list') return v; if (tv === 'set') return v.items; fail('liste attendue'); };
  if (t === 'string') {
    switch (name) {
      case 'size': return [...obj].length;
      case 'matches': need(1); if (typeOf(a[0]) !== 'string') fail('regex'); return new RegExp('^(?:' + a[0] + ')$', 'u').test(obj);
      case 'lower': return obj.toLowerCase();
      case 'upper': return obj.toUpperCase();
      case 'trim': return obj.trim();
      case 'split': need(1); return obj.split(a[0]);
      case 'toUtf8': return new Bytes(Buffer.from(obj, 'utf8'));
    }
  }
  if (t === 'list' || t === 'set') {
    const items = t === 'list' ? obj : obj.items;
    switch (name) {
      case 'size': return items.length;
      case 'hasAll': need(1); return asItems(a[0]).every(x => items.some(y => eq(x, y)));
      case 'hasAny': need(1); return asItems(a[0]).some(x => items.some(y => eq(x, y)));
      case 'hasOnly': need(1); return items.every(x => asItems(a[0]).some(y => eq(x, y)));
      case 'toSet': return new RSet(items);
      case 'union': return new RSet([...items, ...asItems(a[0])]);
      case 'difference': return new RSet(items.filter(x => !asItems(a[0]).some(y => eq(x, y))));
      case 'intersection': return new RSet(items.filter(x => asItems(a[0]).some(y => eq(x, y))));
      case 'removeAll': return items.filter(x => !asItems(a[0]).some(y => eq(x, y)));
      case 'concat': return [...items, ...asItems(a[0])];
      case 'join': return items.join(a[0]);
    }
  }
  if (t === 'map') {
    switch (name) {
      case 'keys': return Object.keys(obj);
      case 'values': return Object.values(obj);
      case 'size': return Object.keys(obj).length;
      case 'get': need(2); { const k = a[0]; if (typeOf(k) === 'list') { let cur = obj; for (const kk of k) { if (typeOf(cur) !== 'map' || !(kk in cur)) return a[1]; cur = cur[kk]; } return cur; } return k in obj ? obj[k] : a[1]; }
      case 'diff': need(1); if (typeOf(a[0]) !== 'map') fail('diff : map attendue'); return new MapDiff(obj, a[0]);
    }
  }
  if (t === 'mapdiff') {
    switch (name) {
      case 'addedKeys': return obj.added(); case 'removedKeys': return obj.removed();
      case 'changedKeys': return obj.changed(); case 'affectedKeys': return obj.affected();
      case 'unchangedKeys': return obj.unchanged();
    }
  }
  if (t === 'bytes') { if (name === 'size') return obj.u8.length; if (name === 'toBase64') return Buffer.from(obj.u8).toString('base64');
    // Comme le moteur officiel : hexadécimal en MAJUSCULES (les règles appellent .lower()).
    if (name === 'toHexString') return Buffer.from(obj.u8).toString('hex').toUpperCase(); }
  if (t === 'timestamp') {
    switch (name) {
      case 'toMillis': return obj.ms;
      case 'seconds': return Math.floor(obj.ms / 1000);
      case 'date': return new Ts(Math.floor(obj.ms / 86400000) * 86400000);
    }
  }
  if (t === 'duration') { if (name === 'seconds') return Math.floor(obj.ms / 1000); }
  if (t === 'namespace') return obj.fns[name](a);
  fail(`méthode ${name} inconnue sur ${t}`);
}

function binop(op, l, r) {
  const tl = typeOf(l), tr = typeOf(r);
  const num = (t) => t === 'int' || t === 'float';
  switch (op) {
    case '==': return eq(l, r);
    case '!=': return !eq(l, r);
    case '<': return cmp(l, r) < 0;
    case '<=': return cmp(l, r) <= 0;
    case '>': return cmp(l, r) > 0;
    case '>=': return cmp(l, r) >= 0;
    case 'in':
      if (tr === 'list') return r.some(x => eq(x, l));
      if (tr === 'set') return r.items.some(x => eq(x, l));
      if (tr === 'map') { if (tl !== 'string') fail('clé de map'); return l in r; }
      fail(`in sur ${tr}`);
    case '+':
      if (num(tl) && num(tr)) return l + r;
      if (tl === 'string' && tr === 'string') return l + r;
      if (tl === 'list' && tr === 'list') return [...l, ...r];
      if (tl === 'timestamp' && tr === 'duration') return new Ts(l.ms + r.ms);
      if (tl === 'duration' && tr === 'timestamp') return new Ts(l.ms + r.ms);
      if (tl === 'duration' && tr === 'duration') return new Dur(l.ms + r.ms);
      fail(`+ sur ${tl}/${tr}`);
    case '-':
      if (num(tl) && num(tr)) return l - r;
      if (tl === 'timestamp' && tr === 'duration') return new Ts(l.ms - r.ms);
      if (tl === 'timestamp' && tr === 'timestamp') return new Dur(l.ms - r.ms);
      if (tl === 'duration' && tr === 'duration') return new Dur(l.ms - r.ms);
      fail(`- sur ${tl}/${tr}`);
    case '*': if (num(tl) && num(tr)) return l * r; fail('*');
    case '/': if (num(tl) && num(tr)) { if (r === 0) fail('division par zéro'); return tl === 'int' && tr === 'int' ? Math.trunc(l / r) : l / r; } fail('/');
    case '%': if (tl === 'int' && tr === 'int') { if (r === 0) fail('modulo zéro'); return l % r; } fail('%');
  }
  fail('opérateur ' + op);
}

const TYPE_TESTS = {
  bool: t => t === 'bool', int: t => t === 'int', float: t => t === 'float', number: t => t === 'int' || t === 'float',
  string: t => t === 'string', list: t => t === 'list', map: t => t === 'map', timestamp: t => t === 'timestamp',
  duration: t => t === 'duration', path: t => t === 'path', bytes: t => t === 'bytes', set: t => t === 'set',
};

class Scope {
  constructor(parent, vars = {}, fns = {}) { this.parent = parent; this.vars = vars; this.fns = fns; }
  lookup(n) { for (let s = this; s; s = s.parent) if (Object.prototype.hasOwnProperty.call(s.vars, n)) return s.vars[n]; fail(`variable inconnue : ${n}`); }
  fn(n) { for (let s = this; s; s = s.parent) if (Object.prototype.hasOwnProperty.call(s.fns, n)) return { f: s.fns[n], scope: s }; return null; }
}

function evaluate(node, scope, ctx, depth = 0) {
  if (depth > 40) fail('profondeur max');
  const ev = (n, s = scope) => evaluate(n, s, ctx, depth + 1);
  switch (node.k) {
    case 'lit': return node.v;
    case 'list': return node.items.map(x => ev(x));
    case 'map': { const o = {}; for (const [k, v] of node.entries) { const kk = ev(k); if (typeof kk !== 'string') fail('clé'); o[kk] = ev(v); } return o; }
    case 'var': return scope.lookup(node.name);
    case 'path': return new RPath(node.segs.map(s => { if (s.lit) return s.lit; const v = ev(s.e); if (typeof v !== 'string') fail('segment de chemin non textuel'); return v; }).flatMap(s => s.split('/')).filter(Boolean));
    case 'tern': { const c = ev(node.c); if (typeof c !== 'boolean') fail('condition non booléenne'); return c ? ev(node.a) : ev(node.b); }
    case 'or': {
      let le = null, l;
      try { l = ev(node.l); if (typeof l !== 'boolean') fail('|| non booléen'); if (l) return true; } catch (e) { if (!(e instanceof RuleError)) throw e; le = e; }
      const r = ev(node.r); if (typeof r !== 'boolean') fail('|| non booléen');
      if (r) return true; if (le) throw le; return false;
    }
    case 'and': {
      let le = null, l;
      try { l = ev(node.l); if (typeof l !== 'boolean') fail('&& non booléen'); if (!l) return false; } catch (e) { if (!(e instanceof RuleError)) throw e; le = e; }
      const r = ev(node.r); if (typeof r !== 'boolean') fail('&& non booléen');
      if (!r) return false; if (le) throw le; return true;
    }
    case 'not': { const v = ev(node.e); if (typeof v !== 'boolean') fail('! non booléen'); return !v; }
    case 'neg': { const v = ev(node.e); if (typeof v === 'number') return -v; fail('-'); }
    case 'bin': return binop(node.op, ev(node.l), ev(node.r));
    case 'is': { const t = TYPE_TESTS[node.type]; if (!t) fail('type inconnu ' + node.type); return t(typeOf(ev(node.l))); }
    case 'member': return member(ev(node.obj), node.name);
    case 'index': {
      const o = ev(node.obj), i = ev(node.i), t = typeOf(o);
      if (t === 'list') { if (typeOf(i) !== 'int' || i < 0 || i >= o.length) fail('index hors limites'); return o[i]; }
      if (t === 'map') { if (typeof i !== 'string' || !(i in o)) fail('clé absente'); return o[i]; }
      if (t === 'path') { if (typeOf(i) !== 'int' || i < 0 || i >= o.segs.length) fail('index'); return o.segs[i]; }
      fail('index sur ' + t);
    }
    case 'mcall': {
      if (node.obj.k === 'var' && ['duration', 'hashing', 'timestamp', 'math'].includes(node.obj.name)) {
        const a = node.args.map(x => ev(x));
        if (node.obj.name === 'duration' && node.name === 'value') {
          if (typeOf(a[0]) !== 'int' || !(a[1] in UNITS)) fail('duration.value'); return new Dur(a[0] * UNITS[a[1]]);
        }
        if (node.obj.name === 'timestamp' && node.name === 'value') { if (typeOf(a[0]) !== 'int') fail('timestamp.value'); return new Ts(a[0]); }
        if (node.obj.name === 'hashing' && node.name === 'sha256') {
          const v = a[0]; let buf;
          if (typeof v === 'string') buf = Buffer.from(v, 'utf8'); else if (v instanceof Bytes) buf = Buffer.from(v.u8); else fail('sha256 : string ou bytes');
          return new Bytes(crypto.createHash('sha256').update(buf).digest());
        }
        if (node.obj.name === 'math' && node.name === 'abs') return Math.abs(a[0]);
        fail(`${node.obj.name}.${node.name} non pris en charge`);
      }
      const o = ev(node.obj);
      return callMethod(o, node.name, node.args.map(x => ev(x)));
    }
    case 'call': {
      const a = () => node.args.map(x => ev(x));
      const user = scope.fn(node.name);
      if (user) {
        const vals = a(); const { f, scope: defScope } = user;
        if (vals.length !== f.params.length) fail(`arité ${node.name}`);
        const vars = {}; f.params.forEach((n, i) => { vars[n] = vals[i]; });
        // portée : lexicale (bloc de définition) + variables de la requête
        const fs = new Scope(defScope, vars);
        for (const [n, e] of f.lets) fs.vars[n] = evaluate(e, fs, ctx, depth + 1);
        return evaluate(f.ret, fs, ctx, depth + 1);
      }
      switch (node.name) {
        case 'exists': case 'existsAfter': case 'get': case 'getAfter': {
          const [pth] = a(); if (!(pth instanceof RPath)) fail('chemin attendu');
          return ctx.docAccess(node.name, pth);
        }
        case 'int': { const [v] = a(); if (typeof v === 'number') return Math.trunc(v); if (typeof v === 'string' && /^-?\d+$/.test(v)) return parseInt(v, 10); fail('int()'); }
        case 'float': { const [v] = a(); if (typeof v === 'number') return v; if (typeof v === 'string' && !isNaN(Number(v))) return Number(v); fail('float()'); }
        case 'string': { const [v] = a(); const t = typeOf(v); if (['int', 'float', 'bool', 'string'].includes(t)) return String(v); if (t === 'null') return 'null'; fail('string()'); }
        case 'debug': { const [v] = a(); return v; }
        case 'path': { const [v] = a(); if (typeof v !== 'string') fail('path()'); return new RPath(v.split('/').filter(Boolean)); }
      }
      fail(`fonction inconnue : ${node.name}`);
    }
  }
  fail('nœud inconnu ' + node.k);
}

// ---------- Correspondance des chemins ----------
function matchPat(pat, segs) {
  // retourne { vars, rest } ; rest = segments restants (pour les match imbriqués)
  const vars = {}; let i = 0;
  for (let k = 0; k < pat.length; k++) {
    const p = pat[k];
    if (p.rest) { if (i >= segs.length && k === 0) return null; vars[p.v] = new RPath(segs.slice(i)); return { vars, rest: [], wildRest: true }; }
    if (i >= segs.length) return null;
    if (p.lit !== undefined) { if (p.lit !== segs[i]) return null; } else vars[p.v] = segs[i];
    i++;
  }
  return { vars, rest: segs.slice(i) };
}

const METHOD_GROUPS = { read: ['get', 'list'], write: ['create', 'update', 'delete'] };

/** Évalue une requête : renvoie { allowed, errors[] } */
function authorize(ast, serviceName, segs, method, baseVars, ctx) {
  const svc = ast.services.find(s => s.name === serviceName);
  if (!svc) return { allowed: false, errors: ['service absent'] };
  const errors = [];
  let allowed = false;
  const root = new Scope(null, baseVars, {});
  function walk(body, scope, remaining) {
    const sc = new Scope(scope, {}, body.fns);
    for (const m of body.matches) {
      const r = matchPat(m.pat, remaining);
      if (!r) continue;
      const inner = new Scope(sc, r.vars, {});
      if (r.rest.length === 0) {
        const innerFns = new Scope(inner, {}, m.body.fns);
        for (const al of m.body.allows) {
          const ok = al.methods.some(x => x === method || (METHOD_GROUPS[x] || []).includes(method));
          if (!ok) continue;
          try {
            const v = evaluate(al.cond, innerFns, ctx);
            if (v === true) allowed = true;
          } catch (e) { if (e instanceof RuleError) errors.push(e.message); else throw e; }
          if (allowed) return;
        }
      }
      if (r.rest.length > 0 || m.body.matches.length) walk(m.body, inner, r.rest);
      if (allowed) return;
    }
  }
  walk(svc.body, root, segs);
  return { allowed, errors };
}

module.exports = { parse, authorize, Bytes, Ts, Dur, RPath, RSet, RuleError, typeOf, eq };
