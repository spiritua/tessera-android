/*
 * Luciole — sauvegarde de la clé de modération par QR code (generer-cle.html, lire-signalement.html).
 * SOURCE UNIQUE : recopié tel quel dans les deux pages par tools/moderation/web/construire.py.
 *
 *  - QR.encoder(texte, niveau, versionMax) : générateur QR (ISO/IEC 18004), mode octets (UTF-8),
 *    correction d'erreur M ou Q, plus petite version possible, masque choisi par pénalité. Aucune dépendance.
 *  - QR.compacter(fichier) : fichier de clé → texte le plus court SANS PERTE et 100 % ASCII (JSON minifié,
 *    accents échappés : c'est encore un fichier de clé valide, lisible par les pages et par tessera_cle.py ;
 *    PEM laissé tel quel).
 *  - QR.sauvegarde(fichier) : texte(s) à mettre en QR. Un seul si lisible (version ≤ VERSION_MAX),
 *    sinon 2 ou 3 morceaux préfixés « LUCIOLE-CLE i/n ».
 *  - QR.recoller(texte) : inverse (morceaux dans n'importe quel ordre, espaces et retours à la ligne entre eux).
 */
"use strict";
const QR = (() => {
  const VERSION_MAX = 18;   // 89 × 89 modules : se lit sans peine sur un écran avec l'appareil photo d'un téléphone
  const NIVEAUX = { M: { ord: 1, bits: 0 }, Q: { ord: 2, bits: 3 } };
  // ISO/IEC 18004 tableau 9 : octets de correction par bloc, et nombre de blocs (index = version).
  const ECC = [
    null,
    [-1, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26, 26, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28],
    [-1, 13, 22, 18, 26, 18, 24, 18, 22, 20, 24, 28, 26, 24, 20, 30, 24, 28, 28, 26, 30, 28, 30, 30, 30, 30, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30],
  ];
  const BLOCS = [
    null,
    [-1, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16, 17, 17, 18, 20, 21, 23, 25, 26, 28, 29, 31, 33, 35, 37, 38, 40, 43, 45, 47, 49],
    [-1, 1, 1, 2, 2, 4, 4, 6, 6, 8, 8, 8, 10, 12, 16, 12, 17, 16, 18, 21, 20, 23, 23, 25, 27, 29, 34, 34, 35, 38, 40, 43, 45, 48, 51, 53, 56, 59, 62, 65, 68],
  ];

  const modulesBruts = (v) => {
    let r = (16 * v + 128) * v + 64;
    if (v >= 2) { const n = Math.floor(v / 7) + 2; r -= (25 * n - 10) * n - 55; if (v >= 7) r -= 36; }
    return r;
  };
  const octetsDonnees = (v, n) => Math.floor(modulesBruts(v) / 8) - ECC[n.ord][v] * BLOCS[n.ord][v];
  /** Nombre maximal d'octets (UTF-8) qu'un QR de cette version contient en mode octets. */
  const capacite = (v, niveau = "M") => Math.floor((octetsDonnees(v, NIVEAUX[niveau]) * 8 - 4 - (v <= 9 ? 8 : 16)) / 8);

  // ---------- Reed-Solomon sur GF(256), polynôme 0x11D ----------
  const mul = (x, y) => { let z = 0; for (let i = 7; i >= 0; i--) { z = (z << 1) ^ ((z >>> 7) * 0x11d); z ^= ((y >>> i) & 1) * x; } return z; };
  function diviseur(deg) {
    const r = new Array(deg).fill(0); r[deg - 1] = 1; let racine = 1;
    for (let i = 0; i < deg; i++) {
      for (let j = 0; j < deg; j++) { r[j] = mul(r[j], racine); if (j + 1 < deg) r[j] ^= r[j + 1]; }
      racine = mul(racine, 2);
    }
    return r;
  }
  function reste(donnees, div) {
    const r = div.map(() => 0);
    for (const b of donnees) { const f = b ^ r.shift(); r.push(0); div.forEach((c, i) => { r[i] ^= mul(c, f); }); }
    return r;
  }

  function positionsAlignement(v, taille) {
    if (v === 1) return [];
    const n = Math.floor(v / 7) + 2;
    const pas = Math.floor((v * 8 + n * 3 + 5) / (n * 4 - 4)) * 2;
    const r = [6];
    for (let p = taille - 7; r.length < n; p -= pas) r.splice(1, 0, p);
    return r;
  }

  /** Renvoie { version, taille, niveau, masque, modules } (modules[y][x] : true = noir). */
  function encoder(texte, niveau = "M", versionMax = 40) {
    const n = NIVEAUX[niveau];
    if (!n) throw new Error("niveau de correction QR non pris en charge : " + niveau);
    const octets = new TextEncoder().encode(texte);
    let v = 1;
    while (v <= versionMax && capacite(v, niveau) < octets.length) v++;
    if (v > versionMax) throw new Error(`trop long pour un QR code de version ${versionMax} (${octets.length} octets)`);
    // Flux de bits : mode octets (0100), longueur, données, terminateur, bourrage.
    const bits = [];
    const ajouter = (val, len) => { for (let i = len - 1; i >= 0; i--) bits.push((val >>> i) & 1); };
    ajouter(4, 4); ajouter(octets.length, v <= 9 ? 8 : 16);
    for (const b of octets) ajouter(b, 8);
    const capBits = octetsDonnees(v, n) * 8;
    ajouter(0, Math.min(4, capBits - bits.length));
    ajouter(0, (8 - bits.length % 8) % 8);
    for (let p = 0xec; bits.length < capBits; p ^= 0xec ^ 0x11) ajouter(p, 8);
    const donnees = [];
    for (let i = 0; i < bits.length; i += 8) donnees.push(bits.slice(i, i + 8).reduce((a, b) => (a << 1) | b, 0));

    // Blocs + correction, puis entrelacement.
    const nb = BLOCS[n.ord][v], lenEcc = ECC[n.ord][v], brut = Math.floor(modulesBruts(v) / 8);
    const courts = nb - brut % nb, lenCourt = Math.floor(brut / nb);
    const div = diviseur(lenEcc), blocs = [];
    for (let i = 0, k = 0; i < nb; i++) {
      const d = donnees.slice(k, k + lenCourt - lenEcc + (i < courts ? 0 : 1));
      k += d.length;
      const e = reste(d, div);
      if (i < courts) d.push(0);
      blocs.push(d.concat(e));
    }
    const mots = [];
    for (let i = 0; i < blocs[0].length; i++) blocs.forEach((b, j) => { if (i !== lenCourt - lenEcc || j >= courts) mots.push(b[i]); });

    // Matrice et motifs fixes.
    const taille = v * 4 + 17;
    const m = Array.from({ length: taille }, () => new Array(taille).fill(false));
    const fixe = Array.from({ length: taille }, () => new Array(taille).fill(false));
    const poser = (x, y, noir) => { m[y][x] = noir; fixe[y][x] = true; };
    for (let i = 0; i < taille; i++) { poser(6, i, i % 2 === 0); poser(i, 6, i % 2 === 0); }
    for (const [cx, cy] of [[3, 3], [taille - 4, 3], [3, taille - 4]]) {
      for (let dy = -4; dy <= 4; dy++) for (let dx = -4; dx <= 4; dx++) {
        const x = cx + dx, y = cy + dy, d = Math.max(Math.abs(dx), Math.abs(dy));
        if (x >= 0 && x < taille && y >= 0 && y < taille) poser(x, y, d !== 2 && d !== 4);
      }
    }
    const al = positionsAlignement(v, taille), dern = al.length - 1;
    al.forEach((ax, i) => al.forEach((ay, j) => {
      if ((i === 0 && j === 0) || (i === 0 && j === dern) || (i === dern && j === 0)) return;
      for (let dy = -2; dy <= 2; dy++) for (let dx = -2; dx <= 2; dx++) poser(ax + dx, ay + dy, Math.max(Math.abs(dx), Math.abs(dy)) !== 1);
    }));
    const format = (masque) => {
      const d = (n.bits << 3) | masque; let r = d;
      for (let i = 0; i < 10; i++) r = (r << 1) ^ ((r >>> 9) * 0x537);
      const b = ((d << 10) | r) ^ 0x5412, bit = (i) => ((b >>> i) & 1) === 1;
      for (let i = 0; i <= 5; i++) poser(8, i, bit(i));
      poser(8, 7, bit(6)); poser(8, 8, bit(7)); poser(7, 8, bit(8));
      for (let i = 9; i < 15; i++) poser(14 - i, 8, bit(i));
      for (let i = 0; i < 8; i++) poser(taille - 1 - i, 8, bit(i));
      for (let i = 8; i < 15; i++) poser(8, taille - 15 + i, bit(i));
      poser(8, taille - 8, true);
    };
    format(0);
    if (v >= 7) {
      let r = v;
      for (let i = 0; i < 12; i++) r = (r << 1) ^ ((r >>> 11) * 0x1f25);
      const b = (v << 12) | r;
      for (let i = 0; i < 18; i++) {
        const noir = ((b >>> i) & 1) === 1, a = taille - 11 + i % 3, c = Math.floor(i / 3);
        poser(a, c, noir); poser(c, a, noir);
      }
    }
    // Placement en zigzag.
    let i = 0;
    for (let droite = taille - 1; droite >= 1; droite -= 2) {
      if (droite === 6) droite = 5;
      for (let vert = 0; vert < taille; vert++) for (let j = 0; j < 2; j++) {
        const x = droite - j, y = ((droite + 1) & 2) === 0 ? taille - 1 - vert : vert;
        if (!fixe[y][x] && i < mots.length * 8) { m[y][x] = ((mots[i >>> 3] >>> (7 - (i & 7))) & 1) === 1; i++; }
      }
    }
    const MASQUES = [
      (x, y) => (x + y) % 2 === 0, (x, y) => y % 2 === 0, (x) => x % 3 === 0, (x, y) => (x + y) % 3 === 0,
      (x, y) => (Math.floor(x / 3) + Math.floor(y / 2)) % 2 === 0, (x, y) => (x * y) % 2 + (x * y) % 3 === 0,
      (x, y) => ((x * y) % 2 + (x * y) % 3) % 2 === 0, (x, y) => ((x + y) % 2 + (x * y) % 3) % 2 === 0,
    ];
    const masquer = (k) => { for (let y = 0; y < taille; y++) for (let x = 0; x < taille; x++) if (!fixe[y][x] && MASQUES[k](x, y)) m[y][x] = !m[y][x]; };
    let meilleur = 0, min = Infinity;
    for (let k = 0; k < 8; k++) {
      masquer(k); format(k);
      const p = penalite(m, taille);
      if (p < min) { min = p; meilleur = k; }
      masquer(k);
    }
    masquer(meilleur); format(meilleur);
    return { version: v, taille, niveau, masque: meilleur, modules: m };
  }

  function penalite(m, t) {
    let p = 0, noirs = 0;
    const lignes = [];
    for (let y = 0; y < t; y++) lignes.push(m[y]);
    for (let x = 0; x < t; x++) lignes.push(m.map((r) => r[x]));
    const motifA = [1, 0, 1, 1, 1, 0, 1, 0, 0, 0, 0], motifB = [0, 0, 0, 0, 1, 0, 1, 1, 1, 0, 1];
    for (const l of lignes) {
      let run = 1;
      for (let i = 1; i <= t; i++) {
        if (i < t && l[i] === l[i - 1]) run++;
        else { if (run >= 5) p += run - 2; run = 1; }
      }
      for (let i = 0; i + 11 <= t; i++) {
        let a = true, b = true;
        for (let j = 0; j < 11; j++) { const c = l[i + j] ? 1 : 0; if (c !== motifA[j]) a = false; if (c !== motifB[j]) b = false; }
        if (a) p += 40; if (b) p += 40;
      }
    }
    for (let y = 0; y < t; y++) for (let x = 0; x < t; x++) {
      if (m[y][x]) noirs++;
      if (x + 1 < t && y + 1 < t && m[y][x] === m[y][x + 1] && m[y][x] === m[y + 1][x] && m[y][x] === m[y + 1][x + 1]) p += 3;
    }
    const total = t * t;
    p += (Math.ceil(Math.abs(noirs * 20 - total * 10) / total) - 1) * 10;
    return p;
  }

  // ---------- texte de la clé ----------
  const PREFIXE = "LUCIOLE-CLE";
  /** Fichier de clé → texte le plus court sans perte, en ASCII (JSON minifié ; PEM tel quel, sans \r). */
  function compacter(fichier) {
    const t = String(fichier).replace(/^\uFEFF/, "").trim();
    if (t.startsWith("{")) {
      let j;
      try { j = JSON.parse(t); } catch (e) { throw new Error("fichier de clé illisible"); }
      // Caractères non ASCII échappés (\u00e9…) : même valeur JSON, et aucun lecteur QR ne peut se tromper d'encodage.
      return JSON.stringify(j).replace(/[\u007f-\uffff]/g, (c) => "\\u" + c.charCodeAt(0).toString(16).padStart(4, "0"));
    }
    if (t.startsWith("-----BEGIN")) return t.replace(/\r/g, "");
    throw new Error("ce fichier n'est pas une clé de modération Luciole");
  }
  /** Coupe en n morceaux de longueur voisine, jamais à côté d'un espace (recoller() enlève les blancs). */
  function couper(t, n) {
    const out = []; let debut = 0;
    for (let i = 1; i < n; i++) {
      let c = Math.round(t.length * i / n);
      const mauvais = (k) => /\s/.test(t[k - 1] || "") || /\s/.test(t[k] || "") || /[\uDC00-\uDFFF]/.test(t[k] || "");
      while (c < t.length - 1 && mauvais(c)) c++;
      out.push(t.slice(debut, c)); debut = c;
    }
    out.push(t.slice(debut));
    return out;
  }
  /** Textes à mettre en QR codes : [texte] ou [« LUCIOLE-CLE 1/2\n… », « LUCIOLE-CLE 2/2\n… »]. */
  function sauvegarde(fichier, versionMax = VERSION_MAX, niveau = "M") {
    const t = compacter(fichier);
    const tient = (s) => new TextEncoder().encode(s).length <= capacite(versionMax, niveau);
    if (tient(t)) return [t];
    for (const n of [2, 3]) {
      const parts = couper(t, n).map((p, i) => `${PREFIXE} ${i + 1}/${n}\n${p}`);
      if (parts.every(tient)) return parts;
    }
    throw new Error("clé trop longue pour 3 QR codes");
  }
  /** Texte collé (contenu d'un ou de plusieurs QR, dans n'importe quel ordre) → texte du fichier de clé. */
  function recoller(texte) {
    const t = String(texte).replace(/^\uFEFF/, "").replace(/\r/g, "");
    const re = new RegExp(PREFIXE + "\\s+(\\d)\\s*/\\s*(\\d)", "g");
    const reperes = [...t.matchAll(re)];
    if (!reperes.length) return t.trim();
    if (t.slice(0, reperes[0].index).trim()) throw new Error("texte inattendu avant « " + PREFIXE + " 1/… »");
    const n = Number(reperes[0][2]);
    const morceaux = new Array(n).fill(null);
    reperes.forEach((r, k) => {
      const i = Number(r[1]), tot = Number(r[2]);
      if (tot !== n || i < 1 || i > n) throw new Error(`morceaux incohérents (${i}/${tot} avec des morceaux sur ${n})`);
      const corps = t.slice(r.index + r[0].length, k + 1 < reperes.length ? reperes[k + 1].index : t.length).trim();
      if (morceaux[i - 1] !== null && morceaux[i - 1] !== corps) throw new Error(`le morceau ${i}/${n} a été collé deux fois avec des contenus différents`);
      morceaux[i - 1] = corps;
    });
    const manquants = morceaux.map((c, i) => (c === null ? `${i + 1}/${n}` : null)).filter(Boolean);
    if (manquants.length) throw new Error("il manque le(s) morceau(x) " + manquants.join(", "));
    return morceaux.join("");
  }

  return { VERSION_MAX, capacite, encoder, compacter, sauvegarde, recoller };
})();
if (typeof module !== "undefined") module.exports = QR;
