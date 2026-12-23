/*
 * Tessera — cryptographie des outils de modération hors ligne (generer-cle.html, lire-signalement.html).
 * SOURCE UNIQUE : ce fichier est recopié tel quel dans les deux pages par tools/moderation/web/construire.py
 * (les pages doivent fonctionner seules, en double-cliquant, sans aucun fichier à côté ni réseau).
 *
 * Formats (identiques à l'appli et aux scripts Python) :
 *  - Clé de modération : X25519 brute (32 octets). Publique en base64 → ModerationKey.PUBLIC_KEY_B64.
 *  - Preuves « TSV1 » (moderation/EvidenceSealer.kt, tessera_preuves.py) :
 *      "TSV1" ‖ k(8) ‖ eph(32) ‖ nonce(12) ‖ AES-256-GCM(HKDF-SHA256(X25519(eph, mod), eph ‖ mod,
 *      "tessera/moderation/v1"), nonce, JSON ‖ 0x80 ‖ 0x00…, aad = "TSV1" ‖ k ‖ eph)
 *  - Engagements d'expéditeur (moderation/Franking.kt, tessera_franking.py) : XEdDSA sur
 *      "tessera/franking/v1\n" ‖ expéditeur ‖ "\n" ‖ destinataire ‖ "\n" ‖ id ‖ "\n" ‖ date ‖ "\n" ‖ HMAC(fk, empreinte)
 *  - Fichier de clé privée « tessera-cle-moderation » v1 (tessera_cle.py) : JSON,
 *      clé = PBKDF2-HMAC-SHA256(phrase NFC, sel 16 o, 1 000 000 itérations, 32 o)
 *      ct  = AES-256-GCM(clé, nonce 12 o, privée brute 32 o, aad = "tessera/cle-moderation/v1\n" ‖ pub base64)
 *    Lit aussi l'ancien format PEM PKCS#8 chiffré (PBES2) de generer_cle.py.
 *
 * X25519 et Ed25519 sont implémentés ici (BigInt) : pas de dépendance au support X25519 du navigateur.
 * WebCrypto ne sert qu'aux primitives standard (SHA, HMAC, HKDF, PBKDF2, AES-GCM/CBC, aléa).
 * Ces calculs ne sont pas à temps constant : acceptable sur un ordinateur hors ligne utilisé par une seule personne.
 */
"use strict";
const TM = (() => {
  const subtle = globalThis.crypto.subtle;
  const te = new TextEncoder();
  const td = new TextDecoder("utf-8", { fatal: true });
  const P = 2n ** 255n - 19n;
  const L = 2n ** 252n + 27742317777372353535851937790883648493n;
  const ITERATIONS = 1000000;
  const KEYFILE_FORMAT = "tessera-cle-moderation";
  const KEYFILE_AAD = "tessera/cle-moderation/v1\n";
  const MAGIC = te.encode("TSV1");
  const INFO = te.encode("tessera/moderation/v1");
  const OVERHEAD = 4 + 8 + 32 + 12 + 16;
  const SIZES = [16384, 65536, 262144, 786432];
  const FRANK_DOMAIN = "tessera/franking/v1\n";

  // ---------- outils ----------
  const concat = (...a) => {
    const out = new Uint8Array(a.reduce((n, x) => n + x.length, 0));
    let o = 0;
    for (const x of a) { out.set(x, o); o += x.length; }
    return out;
  };
  const equal = (a, b) => {
    if (a.length !== b.length) return false;
    let d = 0;
    for (let i = 0; i < a.length; i++) d |= a[i] ^ b[i];
    return d === 0;
  };
  const b64 = (u8) => {
    let s = "";
    for (let i = 0; i < u8.length; i += 0x8000) s += String.fromCharCode.apply(null, u8.subarray(i, i + 0x8000));
    return btoa(s);
  };
  const unb64 = (s) => {
    const clean = String(s).replace(/[\s]/g, "").replace(/-/g, "+").replace(/_/g, "/");
    const bin = atob(clean);
    const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out;
  };
  const hex = (u8) => Array.from(u8, (x) => x.toString(16).padStart(2, "0")).join("");
  const random = (n) => globalThis.crypto.getRandomValues(new Uint8Array(n));
  const mod = (a, m = P) => { const r = a % m; return r >= 0n ? r : r + m; };
  const pow = (b, e, m = P) => {
    let r = 1n; b = mod(b, m);
    while (e > 0n) { if (e & 1n) r = (r * b) % m; b = (b * b) % m; e >>= 1n; }
    return r;
  };
  const inv = (a) => pow(a, P - 2n);
  const le2n = (b) => { let n = 0n; for (let i = b.length - 1; i >= 0; i--) n = (n << 8n) | BigInt(b[i]); return n; };
  const n2le = (n, len = 32) => { const o = new Uint8Array(len); for (let i = 0; i < len; i++) { o[i] = Number(n & 255n); n >>= 8n; } return o; };

  // ---------- hachages (WebCrypto) ----------
  const sha256 = async (d) => new Uint8Array(await subtle.digest("SHA-256", d));
  const sha512 = async (d) => new Uint8Array(await subtle.digest("SHA-512", d));
  const hmac256 = async (key, data) => {
    const k = await subtle.importKey("raw", key, { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
    return new Uint8Array(await subtle.sign("HMAC", k, data));
  };
  const hkdf256 = async (ikm, salt, info, len) => {
    const k = await subtle.importKey("raw", ikm, "HKDF", false, ["deriveBits"]);
    return new Uint8Array(await subtle.deriveBits({ name: "HKDF", hash: "SHA-256", salt, info }, k, len * 8));
  };
  const pbkdf2 = async (pass, salt, iterations, hash = "SHA-256", len = 32) => {
    const k = await subtle.importKey("raw", pass, "PBKDF2", false, ["deriveBits"]);
    return new Uint8Array(await subtle.deriveBits({ name: "PBKDF2", hash, salt, iterations }, k, len * 8));
  };
  const gcm = async (key, nonce, data, aad, decrypt) => {
    const k = await subtle.importKey("raw", key, "AES-GCM", false, [decrypt ? "decrypt" : "encrypt"]);
    const p = { name: "AES-GCM", iv: nonce, additionalData: aad, tagLength: 128 };
    return new Uint8Array(await (decrypt ? subtle.decrypt(p, k, data) : subtle.encrypt(p, k, data)));
  };

  // ---------- X25519 (RFC 7748) ----------
  const BASE9 = n2le(9n);
  function x25519(scalar, u) {
    const k = Uint8Array.from(scalar);
    k[0] &= 248; k[31] &= 127; k[31] |= 64;
    const uu = Uint8Array.from(u); uu[31] &= 127;
    const s = le2n(k), x1 = mod(le2n(uu));
    let x2 = 1n, z2 = 0n, x3 = x1, z3 = 1n, swap = 0n;
    for (let t = 254; t >= 0; t--) {
      const kt = (s >> BigInt(t)) & 1n;
      swap ^= kt;
      if (swap) { [x2, x3] = [x3, x2]; [z2, z3] = [z3, z2]; }
      swap = kt;
      const A = mod(x2 + z2), AA = (A * A) % P, B = mod(x2 - z2), BB = (B * B) % P, E = mod(AA - BB);
      const C = mod(x3 + z3), D = mod(x3 - z3), DA = (D * A) % P, CB = (C * B) % P;
      x3 = mod((DA + CB) * (DA + CB));
      z3 = mod(x1 * mod((DA - CB) * (DA - CB)));
      x2 = (AA * BB) % P;
      z2 = mod(E * (AA + 121665n * E));
    }
    if (swap) { [x2, x3] = [x3, x2]; [z2, z3] = [z3, z2]; }
    return n2le(mod(x2 * inv(z2)));
  }
  const publicFromPrivate = (priv) => x25519(priv, BASE9);
  const keyId = async (pub) => (await sha256(pub)).slice(0, 8);

  // ---------- Ed25519 : vérification seule (RFC 8032) ----------
  const Dc = mod(-121665n * inv(121666n));
  const SQRT_M1 = pow(2n, (P - 1n) / 4n);
  function recoverX(y, sign) {
    if (y >= P) return null;
    const x2 = mod((y * y - 1n) * inv(Dc * y * y + 1n));
    if (x2 === 0n) return sign ? null : 0n;
    let x = pow(x2, (P + 3n) / 8n);
    if (mod(x * x - x2) !== 0n) x = (x * SQRT_M1) % P;
    if (mod(x * x - x2) !== 0n) return null;
    if ((x & 1n) !== BigInt(sign)) x = P - x;
    return x;
  }
  const ptAdd = (p, q) => {
    const A = mod((p[1] - p[0]) * (q[1] - q[0])), B = mod((p[1] + p[0]) * (q[1] + q[0]));
    const C = mod(p[3] * 2n * Dc * q[3]), D = mod(p[2] * 2n * q[2]);
    const E = B - A, F = D - C, G = D + C, H = B + A;
    return [mod(E * F), mod(G * H), mod(F * G), mod(E * H)];
  };
  const ptMul = (s, p) => {
    let q = [0n, 1n, 1n, 0n];
    while (s > 0n) { if (s & 1n) q = ptAdd(q, p); p = ptAdd(p, p); s >>= 1n; }
    return q;
  };
  const ptEncode = (p) => {
    const zi = inv(p[2]), x = mod(p[0] * zi), y = mod(p[1] * zi);
    const b = n2le(y); b[31] |= Number(x & 1n) << 7;
    return b;
  };
  const ptDecode = (b) => {
    if (b.length !== 32) return null;
    const c = Uint8Array.from(b); const sign = c[31] >> 7; c[31] &= 127;
    const y = le2n(c), x = recoverX(y, sign);
    return x === null ? null : [x, y, 1n, mod(x * y)];
  };
  const By = mod(4n * inv(5n));
  const BP = [recoverX(By, 0), By, 1n, mod(recoverX(By, 0) * By)];
  async function ed25519Verify(pub, msg, sig) {
    if (sig.length !== 64) return false;
    const A = ptDecode(pub); if (!A) return false;
    const R = sig.slice(0, 32), s = le2n(sig.slice(32));
    if (s >= L) return false;
    const h = mod(le2n(await sha512(concat(R, pub, msg))), L);
    const negA = [mod(-A[0]), A[1], A[2], mod(-A[3])];
    return equal(ptEncode(ptAdd(ptMul(s, BP), ptMul(h, negA))), R);
  }
  /** XEdDSA (libsignal) : clé 0x05 ‖ u (Montgomery) → Edwards, bit de signe dans l'octet 63 de la signature. */
  async function xeddsaVerify(identityKey, message, signature) {
    if (identityKey.length !== 33 || identityKey[0] !== 0x05 || signature.length !== 64) return false;
    const u = mod(le2n(identityKey.slice(1)));
    if (mod(u + 1n) === 0n) return false;
    const y = mod((u - 1n) * inv(u + 1n));
    const a = n2le(y);
    a[31] = (a[31] & 0x7f) | (signature[63] & 0x80);
    const sig = Uint8Array.from(signature); sig[63] &= 0x7f;
    return ed25519Verify(a, message, sig);
  }

  // ---------- engagements d'expéditeur ----------
  async function frankDigest(kind, text, media) {
    const parts = [te.encode(kind), new Uint8Array([0])];
    if (text != null) parts.push(te.encode(text));
    if (media != null) parts.push(await sha256(media));
    return sha256(concat(...parts));
  }
  async function frankStatement(sender, recipient, cid, at, fk, dig) {
    const c = await hmac256(fk, dig);
    return concat(te.encode(FRANK_DOMAIN + sender + "\n" + recipient + "\n" + cid + "\n" + at + "\n"), c);
  }
  /** « valide », « invalide », « invalide (contenu absent) » ou « absent » (comme tessera_franking.verifier_message). */
  async function verifyMessage(doc, m, media) {
    const raw = m.franking;
    if (!raw) return "absent";
    try {
      const tag = JSON.parse(raw);
      const kind = String(m.kind || "").toLowerCase();
      let dig;
      if (kind === "text") dig = await frankDigest("text", m.text || "", null);
      else if (["image", "voice", "file"].includes(kind) && media) dig = await frankDigest(kind, null, media);
      else return "invalide (contenu absent)";
      const at = typeof tag.at === "number" ? String(Math.trunc(tag.at)) : String(BigInt(tag.at));
      const st = await frankStatement(doc.target, doc.reporter, tag.cid, at, unb64(tag.fk), dig);
      return (await xeddsaVerify(unb64(doc.targetIdentity || ""), st, unb64(tag.sig))) ? "valide" : "invalide";
    } catch (e) {
      return "invalide";
    }
  }

  // ---------- fichier de clé privée ----------
  const normPass = (p) => te.encode(String(p).normalize("NFC"));
  async function generateKeyPair() {
    const priv = random(32);
    return { priv, pub: publicFromPrivate(priv) };
  }
  async function makeKeyFile(priv, passphrase, iterations = ITERATIONS) {
    const pub = publicFromPrivate(priv);
    const salt = random(16), nonce = random(12);
    const key = await pbkdf2(normPass(passphrase), salt, iterations);
    const ct = await gcm(key, nonce, priv, te.encode(KEYFILE_AAD + b64(pub)), false);
    key.fill(0);
    return JSON.stringify({
      format: KEYFILE_FORMAT, v: 1,
      avertissement: "CLÉ PRIVÉE de modération Tessera (chiffrée par phrase de passe). Ne jamais la partager, l'envoyer ni la mettre dans un cloud.",
      pub: b64(pub), k: hex(await keyId(pub)),
      kdf: "PBKDF2-HMAC-SHA256", iterations, salt: b64(salt), chiffrement: "AES-256-GCM", nonce: b64(nonce), ct: b64(ct),
      creee: new Date().toISOString(),
    }, null, 2) + "\n";
  }

  // DER minimal (PKCS#8 chiffré de l'ancien generer_cle.py)
  function der(buf, pos = 0) {
    const tag = buf[pos]; let len = buf[pos + 1], off = pos + 2;
    if (len & 0x80) { const n = len & 0x7f; len = 0; for (let i = 0; i < n; i++) len = len * 256 + buf[off + i]; off += n; }
    if (off + len > buf.length) throw new Error("DER tronqué");
    return { tag, start: off, end: off + len, next: off + len, body: buf.subarray(off, off + len) };
  }
  function derChildren(buf, node) {
    const out = []; let p = node.start;
    while (p < node.end) { const c = der(buf, p); out.push(c); p = c.next; }
    return out;
  }
  const oidHex = (n) => hex(n.body);
  const OID = {
    pbes2: "2a864886f70d01050d", pbkdf2: "2a864886f70d01050c", x25519: "2b656e",
    sha1: "2a864886f70d0207", sha256: "2a864886f70d0209", sha384: "2a864886f70d020a", sha512: "2a864886f70d020b",
    aes128: "608648016503040102", aes192: "608648016503040116", aes256: "60864801650304012a",
  };
  function x25519FromPkcs8(d) {
    const top = der(d); const kids = derChildren(d, top);
    const alg = derChildren(d, kids[1]);
    if (oidHex(alg[0]) !== OID.x25519) throw new Error("ce n'est pas une clé X25519");
    const inner = der(kids[2].body);
    if (inner.tag !== 0x04 || inner.body.length !== 32) throw new Error("clé X25519 mal formée");
    return Uint8Array.from(inner.body);
  }
  async function readPem(text, passphrase) {
    const m = /-----BEGIN ([A-Z ]+)-----([\s\S]+?)-----END \1-----/.exec(text);
    if (!m) throw new Error("fichier PEM illisible");
    const d = unb64(m[2]);
    if (m[1] === "PRIVATE KEY") return x25519FromPkcs8(d);
    if (m[1] !== "ENCRYPTED PRIVATE KEY") throw new Error("type PEM inattendu : " + m[1]);
    const top = der(d); const [algId, enc] = derChildren(d, top);
    const [oid, params] = derChildren(d, algId);
    if (oidHex(oid) !== OID.pbes2) throw new Error("chiffrement PEM non pris en charge (PBES2 attendu)");
    const [kdf, cipher] = derChildren(d, params);
    const [kdfOid, kdfParams] = derChildren(d, kdf);
    if (oidHex(kdfOid) !== OID.pbkdf2) throw new Error("dérivation PEM non prise en charge (PBKDF2 attendu)");
    const kp = derChildren(d, kdfParams);
    const salt = kp[0].body; const iter = Number(le2n(Uint8Array.from(kp[1].body).reverse()));
    let hash = "SHA-1";
    for (const c of kp.slice(2)) if (c.tag === 0x30) {
      const h = oidHex(derChildren(d, c)[0]);
      hash = { [OID.sha1]: "SHA-1", [OID.sha256]: "SHA-256", [OID.sha384]: "SHA-384", [OID.sha512]: "SHA-512" }[h];
      if (!hash) throw new Error("fonction de hachage PEM inconnue");
    }
    const [cOid, iv] = derChildren(d, cipher);
    const klen = { [OID.aes128]: 16, [OID.aes192]: 24, [OID.aes256]: 32 }[oidHex(cOid)];
    if (!klen) throw new Error("algorithme PEM non pris en charge (AES-CBC attendu)");
    const key = await pbkdf2(normPass(passphrase), salt, iter, hash, klen);
    const k = await subtle.importKey("raw", key, "AES-CBC", false, ["decrypt"]);
    let plain;
    try { plain = new Uint8Array(await subtle.decrypt({ name: "AES-CBC", iv: iv.body }, k, enc.body)); }
    catch (e) { throw new Error("phrase de passe incorrecte"); }
    try { return x25519FromPkcs8(plain); } catch (e) { throw new Error("phrase de passe incorrecte"); }
  }
  /** Ouvre un fichier de clé (JSON v1 ou PEM). Renvoie { priv, pub, k }. Erreur claire si la phrase est fausse. */
  async function openKeyFile(text, passphrase) {
    let priv;
    const t = String(text).trim();
    if (t.startsWith("{")) {
      let j;
      try { j = JSON.parse(t); } catch (e) { throw new Error("fichier de clé illisible"); }
      if (j.format !== KEYFILE_FORMAT || j.v !== 1) throw new Error("ce fichier n'est pas une clé de modération Tessera");
      if (j.kdf !== "PBKDF2-HMAC-SHA256" || !(j.iterations >= 100000)) throw new Error("paramètres de clé non pris en charge");
      const key = await pbkdf2(normPass(passphrase), unb64(j.salt), j.iterations);
      try { priv = await gcm(key, unb64(j.nonce), unb64(j.ct), te.encode(KEYFILE_AAD + j.pub), true); }
      catch (e) { throw new Error("phrase de passe incorrecte (ou fichier modifié)"); }
      finally { key.fill(0); }
      if (priv.length !== 32 || !equal(publicFromPrivate(priv), unb64(j.pub))) throw new Error("fichier de clé incohérent");
    } else if (t.startsWith("-----BEGIN")) {
      priv = await readPem(t, passphrase);
    } else {
      throw new Error("ce fichier n'est pas une clé de modération Tessera");
    }
    const pub = publicFromPrivate(priv);
    return { priv, pub, k: hex(await keyId(pub)) };
  }

  // ---------- preuves TSV1 ----------
  async function openEvidence(priv, sealed) {
    const pub = publicFromPrivate(priv);
    if (sealed.length <= OVERHEAD || !equal(sealed.subarray(0, 4), MAGIC)) throw new Error("ce fichier n'est pas un signalement Tessera (format TSV1 attendu)");
    const kid = sealed.slice(4, 12);
    if (!equal(kid, await keyId(pub))) throw new Error("signalement scellé pour une AUTRE clé de modération (repère " + hex(kid) + ", votre clé : " + hex(await keyId(pub)) + ")");
    const eph = sealed.slice(12, 44), nonce = sealed.slice(44, 56);
    const shared = x25519(priv, eph);
    if (shared.every((x) => x === 0)) throw new Error("clé éphémère invalide");
    const key = await hkdf256(shared, concat(eph, pub), INFO, 32);
    shared.fill(0);
    let padded;
    try { padded = await gcm(key, nonce, sealed.slice(56), sealed.slice(0, 44), true); }
    catch (e) { throw new Error("signalement altéré ou illisible (échec de l'authentification AES-GCM)"); }
    finally { key.fill(0); }
    let i = padded.length - 1;
    while (i >= 0 && padded[i] === 0) i--;
    if (i < 0 || padded[i] !== 0x80) throw new Error("remplissage invalide");
    return padded.slice(0, i);
  }
  /** Ouvre et analyse : document + pour chaque message, engagement et pièce jointe décodée. */
  async function readReport(priv, sealed) {
    const doc = JSON.parse(td.decode(await openEvidence(priv, sealed)));
    const messages = [];
    for (const m of doc.messages || []) {
      const media = m.media ? unb64(m.media) : null;
      messages.push({ ...m, media: undefined, mediaBytes: media, engagement: await verifyMessage(doc, m, media) });
    }
    return { doc, messages };
  }
  /** Seulement pour les tests : scelle comme l'appli (EvidenceSealer.seal). */
  async function sealEvidence(modPub, plain) {
    const target = SIZES.find((s) => s - OVERHEAD >= plain.length + 1);
    if (!target) throw new Error("trop volumineux");
    const padded = new Uint8Array(target - OVERHEAD); padded.set(plain); padded[plain.length] = 0x80;
    const e = random(32), eph = publicFromPrivate(e);
    const shared = x25519(e, modPub);
    const header = concat(MAGIC, await keyId(modPub), eph);
    const key = await hkdf256(shared, concat(eph, modPub), INFO, 32);
    const nonce = random(12);
    return concat(header, nonce, await gcm(key, nonce, padded, header, false));
  }

  return {
    ITERATIONS, b64, unb64, hex, x25519, publicFromPrivate, keyId, ed25519Verify, xeddsaVerify, frankDigest,
    frankStatement, verifyMessage, generateKeyPair, makeKeyFile, openKeyFile, openEvidence, readReport, sealEvidence,
  };
})();
if (typeof module !== "undefined") module.exports = TM;
