// Luciole v2 — moteur de référence (canvas 2D) : « photo en pose longue d'une luciole la nuit ».
// LucioleMark.kt / LucioleOpening.kt en sont la transcription : mêmes constantes, même échantillonnage,
// même minutage. Repère : viewport d'icône 108 x 108. Aucune couche floue : le halo est fait de petits
// tampons (sprite à dégradé radial), le cœur de segments fins d'épaisseur modulée (plume : pleins et déliés).
const L = {};
// ---------------------------------------------------------------- constantes (unités du viewport 108)
L.U = {
  DS: 0.35,          // pas d'échantillonnage le long du trait
  W_THIN: 0.30,      // délié
  W_THICK: 1.22,     // plein
  NIB: -0.62,        // angle de la plume (rad) : les traits perpendiculaires sont les pleins
  PER: 13.5,          // période des éclats le long du trait
  DUTY: 0.60,        // part allumée d'une période
  LOW: 0.20,         // intensité entre deux éclats, pendant le vol
  LOW_LOGO: 0.56,    // ... sur le logo final (pointillé lumineux discret)
  FLOOR: 0.42,       // persistance : la queue descend jusqu'à cette intensité
  TAU: 0.30,         // constante de temps de la persistance (fraction du tracé)
  AMP: 0.40,         // amplitude des micro-oscillations du vol
  HALO_R: 3.1,       // rayon d'un tampon de halo
  HALO_EVERY: 3,     // un tampon tous les N échantillons
  HALO_A: 0.13,     // opacité d'un tampon
  FLY: 6.2,          // longueur de la luciole
};
// Palette : nuit bleutée, lueur bioluminescente chaude, or pâle.
L.C = {
  NIGHT0: '#080B12', NIGHT1: '#030407',
  CORE: [208, 236, 104],   // ~ #D0EC68, corps de la lueur
  HOT: [255, 251, 230],    // cœur blanc chaud
  HALO0: [224, 242, 150], HALO1: [150, 204, 92],
  GOLD: [217, 195, 138],   // or pâle #D9C38A
  INK: [12, 14, 20],       // corps de la luciole
  INK_LIGHT: [28, 40, 36], // trait sur fond clair
  NIGHT: [7, 10, 15],      // teinte de fond sous le logo (mélange opaque du cœur)
  PAPER: [246, 243, 236],  // fond clair
  WORD: '#EEE9DD',
};
// Minutage (ms).
L.T = { dim1: 320, entry0: 100, entry1: 520, trace0: 520, trace1: 1640, land1: 1860, damp1: 2020,
  p1: 1900, p2: 2110, pulseLen: 150, word0: 1960, word1: 2460, end: 2540 };

const lerp = (a, b, t) => a + (b - a) * t, clamp01 = (x) => Math.max(0, Math.min(1, x));
const smooth = (x) => { x = clamp01(x); return x * x * (3 - 2 * x); };
L.easeOutCubic = (x) => 1 - Math.pow(1 - clamp01(x), 3);
L.easeInOutSine = (x) => -(Math.cos(Math.PI * clamp01(x)) - 1) / 2;
const bump = (x) => (x > 0 && x < 1) ? Math.sin(Math.PI * x) : 0;
// Bruit lissé (somme de sinus incommensurables) : écart latéral du vol, en fonction de l'abscisse s.
L.noise = (s) => 0.55 * Math.sin(s * 0.273 + 0.6) + 0.30 * Math.sin(s * 0.571 + 2.1) + 0.15 * Math.sin(s * 1.13 + 4.0);
// Motif des éclats le long du trait (phase légèrement irrégulière : une luciole n'est pas un métronome).
L.pulseAt = (s) => {
  const ph = s / L.U.PER + 0.16 * Math.sin(s / 13.7 + 1.3) + 0.08 * Math.sin(s / 5.3 + 0.4);
  const f = ph - Math.floor(ph);
  if (f > L.U.DUTY) return 0;
  return Math.pow(Math.sin(Math.PI * f / L.U.DUTY), 0.6);  // montée et extinction douces
};
L.calli = (ang) => L.U.W_THIN + (L.U.W_THICK - L.U.W_THIN) * Math.abs(Math.sin(ang - L.U.NIB));

// Piste : échantillons à pas constant + toutes les grandeurs pré-calculées (identique en Kotlin).
// px/py : positions ; t : instant de passage (0..1, vitesse naturelle) ; p : éclat ; e : exposition ; w : épaisseur.
L.track = function (px, py, ds, withSpeed) {
  const n = px.length, ang = new Float64Array(n), nz = new Float64Array(n), p = new Float64Array(n),
    w = new Float64Array(n), e = new Float64Array(n), t = new Float64Array(n), damp = new Float64Array(n);
  for (let i = 0; i < n; i++) {
    const a = Math.max(0, i - 1), b = Math.min(n - 1, i + 1);
    ang[i] = Math.atan2(py[b] - py[a], px[b] - px[a]);
  }
  const len = ds * (n - 1);
  // courbure lissée -> vitesse : la luciole ralentit dans les virages serrés, marque deux courtes pauses
  const k = new Float64Array(n);
  for (let i = 0; i < n; i++) {
    const a = Math.max(0, i - 1), b = Math.min(n - 1, i + 1);
    let d = ang[b] - ang[a]; while (d > Math.PI) d -= 2 * Math.PI; while (d < -Math.PI) d += 2 * Math.PI;
    k[i] = Math.abs(d) / ((b - a) * ds);
  }
  const v = new Float64Array(n);
  for (let i = 0; i < n; i++) {
    let acc = 0, m = 0; for (let j = Math.max(0, i - 6); j <= Math.min(n - 1, i + 6); j++) { acc += k[j]; m++; }
    const s = i * ds, u = s / len;
    let vi = 1 / Math.sqrt(1 + 2.4 * acc / m);
    if (withSpeed) {
      vi *= 1 - 0.62 * Math.exp(-Math.pow((u - 0.235) / 0.018, 2)) - 0.55 * Math.exp(-Math.pow((u - 0.60) / 0.016, 2));
      vi *= 0.72 + 0.28 * smooth(u / 0.05);              // arrive de l'entrée un peu plus lentement
      vi *= 0.30 + 0.70 * smooth((1 - u) / 0.09);        // freine pour se poser
      vi *= 1 + 0.10 * Math.sin(s * 0.19 + 0.7);         // petites accélérations
    }
    v[i] = vi;
  }
  let acc = 0; t[0] = 0;
  for (let i = 1; i < n; i++) { acc += ds * 2 / (v[i] + v[i - 1]); t[i] = acc; }
  for (let i = 0; i < n; i++) {
    t[i] /= acc; const s = i * ds;
    nz[i] = L.noise(s);
    damp[i] = smooth((len - s) / 5.0) * smooth(s / 2.0);  // pas d'écart à la pointe ni au point de pose
    p[i] = L.pulseAt(s);
    e[i] = Math.min(1.45, Math.pow(1 / v[i], 0.45));       // plus lente = plus exposée (plus lumineuse)
    w[i] = L.calli(ang[i]) * (0.80 + 0.20 * p[i]);
  }
  return { n, px, py, ang, nz, damp, p, w, e, t, len, ds };
};

L.build = function (G) {
  const el = document.createElementNS('http://www.w3.org/2000/svg', 'path'); el.setAttribute('d', G.d);
  const len = el.getTotalLength(), n = Math.ceil(len / L.U.DS) + 1, ds = len / (n - 1);
  const px = new Float64Array(n), py = new Float64Array(n);
  for (let i = 0; i < n; i++) { const q = el.getPointAtLength(i * ds); px[i] = q.x; py[i] = q.y; }
  const g = { G, main: L.track(px, py, ds, true) };
  // entrée : courbe d'approche par le bas à gauche, qui rejoint la pointe de la queue dans l'axe du trait
  const m = g.main, a0 = m.ang[0], E = [[-30, 150], [-2, 126], [m.px[0] - Math.cos(a0) * 14, m.py[0] - Math.sin(a0) * 14], [m.px[0], m.py[0]]];
  const N = 90, ex = new Float64Array(N), ey = new Float64Array(N);
  for (let i = 0; i < N; i++) { const u = i / (N - 1), q = 1 - u;
    ex[i] = q * q * q * E[0][0] + 3 * q * q * u * E[1][0] + 3 * q * u * u * E[2][0] + u * u * u * E[3][0];
    ey[i] = q * q * q * E[0][1] + 3 * q * q * u * E[1][1] + 3 * q * u * u * E[2][1] + u * u * u * E[3][1]; }
  g.entry = L.track(ex, ey, Math.hypot(ex[1] - ex[0], ey[1] - ey[0]), false);
  for (let i = 0; i < N; i++) g.entry.p[i] = bump((g.entry.t[i] - 0.38) / 0.36); // un seul éclat pendant l'approche
  g.halo = L.sprite(64);
  return g;
};
// Sprite du halo (dégradé radial pré-rendu, 1 tampon = 1 drawImage).
L.sprite = function (px) {
  const c = document.createElement('canvas'); c.width = c.height = px; const x = c.getContext('2d'), r = px / 2;
  const gr = x.createRadialGradient(r, r, 0, r, r, r);
  gr.addColorStop(0, `rgba(${L.C.HALO0},1)`); gr.addColorStop(0.18, `rgba(${L.C.HALO0},0.55)`);
  gr.addColorStop(0.5, `rgba(${L.C.HALO1},0.16)`); gr.addColorStop(1, `rgba(${L.C.HALO1},0)`);
  x.fillStyle = gr; x.fillRect(0, 0, px, px); return c;
};
// Position d'un échantillon avec son écart de vol.
const ox = (tr, i, amp) => tr.px[i] - Math.sin(tr.ang[i]) * L.U.AMP * amp * tr.nz[i] * tr.damp[i];
const oy = (tr, i, amp) => tr.py[i] + Math.cos(tr.ang[i]) * L.U.AMP * amp * tr.nz[i] * tr.damp[i];
// Indice et fraction de la tête pour l'instant normalisé h.
L.headIndex = (tr, h) => {
  if (h <= 0) return [0, 0]; if (h >= 1) return [tr.n - 1, 0];
  let lo = 0, hi = tr.n - 1; while (hi - lo > 1) { const mid = (lo + hi) >> 1; if (tr.t[mid] <= h) lo = mid; else hi = mid; }
  return [lo, (h - tr.t[lo]) / (tr.t[lo + 1] - tr.t[lo])];
};
L.headPos = (tr, h, amp) => {
  const [k, f] = L.headIndex(tr, h), k1 = Math.min(tr.n - 1, k + 1);
  return [lerp(ox(tr, k, amp), ox(tr, k1, amp), f), lerp(oy(tr, k, amp), oy(tr, k1, amp), f), tr.ang[k], tr.p[k]];
};
// Traînée jusqu'à l'instant h. o : amp, low, floor, tau, alpha, light, mono, halo, hot, fadeAll (entrée).
L.trail = function (ctx, g, tr, h, o) {
  const { amp = 0, low = L.U.LOW_LOGO, floor = 1, tau = L.U.TAU, alpha = 1, light = false, mono = null, halo = true, hot = true, gone = 0, scaleW = 1 } = o;
  if (h <= 0 || alpha <= 0) return;
  const [k, f] = L.headIndex(tr, h), last = f > 0 ? k + 1 : k;
  const X = new Float64Array(last + 1), Y = new Float64Array(last + 1), I = new Float64Array(last + 1);
  for (let i = 0; i <= last; i++) {
    X[i] = ox(tr, i, amp); Y[i] = oy(tr, i, amp);
    const ti = Math.min(tr.t[i], h), pers = floor + (1 - floor) * Math.exp(-(h - ti) / tau);
    I[i] = (low + (1 - low) * tr.p[i]) * tr.e[i] * pers * alpha * (1 - gone);
  }
  if (f > 0) { X[last] = lerp(X[k], X[last], f); Y[last] = lerp(Y[k], Y[last], f); }
  ctx.lineCap = 'butt';
  if (halo && !light && !mono) {
    const R = L.U.HALO_R;
    for (let i = 0; i <= last; i += L.U.HALO_EVERY) {
      const a = Math.min(1, L.U.HALO_A * I[i]); if (a < 0.002) continue;
      const r = R * (0.75 + 0.35 * tr.p[i]);
      ctx.globalAlpha = a; ctx.drawImage(g.halo, X[i] - r, Y[i] - r, 2 * r, 2 * r);
    }
    ctx.globalAlpha = 1;
  }
  // cœur : segments opaques à bouts ronds (mélange vers la teinte du fond) -> aucune couture ni surbrillance
  ctx.lineCap = 'round';
  const base = light ? L.C.PAPER : L.C.NIGHT, mix = (c, a) => c.map((v, j) => Math.round(base[j] + (v - base[j]) * a));
  for (let i = 0; i < last; i++) {
    const a = Math.min(1, I[i]); if (a < 0.01) continue;
    ctx.lineWidth = tr.w[i] * scaleW;
    let c;
    if (mono) c = mix(mono, Math.min(1, 0.45 + 0.55 * a));
    else if (light) c = mix(L.C.INK_LIGHT, Math.min(1, 0.40 + 0.60 * a));
    else c = mix(L.C.CORE, Math.min(1, 0.06 + 0.84 * Math.pow(a, 1.35)));
    ctx.strokeStyle = `rgb(${c})`;
    ctx.beginPath(); ctx.moveTo(X[i], Y[i]); ctx.lineTo(X[i + 1], Y[i + 1]); ctx.stroke();
  }
  if (hot && !light && !mono) { // filet chaud au cœur, d'autant plus blanc que l'éclat est fort
    for (let i = 0; i < last; i++) {
      const a = Math.min(1, I[i]), h2 = Math.pow(clamp01((I[i] - 0.22) / 0.85), 1.2); if (a < 0.02) continue;
      const b = Math.min(1, 0.06 + 0.84 * Math.pow(a, 1.35)), under = L.C.CORE.map((v, j) => L.C.NIGHT[j] + (v - L.C.NIGHT[j]) * b);
      const k = 0.25 * b + 0.75 * h2, c = under.map((v, j) => Math.round(v + (L.C.HOT[j] - v) * k));
      ctx.lineWidth = tr.w[i] * 0.42 * scaleW; ctx.strokeStyle = `rgb(${c})`;
      ctx.beginPath(); ctx.moveTo(X[i], Y[i]); ctx.lineTo(X[i + 1], Y[i + 1]); ctx.stroke();
    }
  }
};

// ---------------------------------------------------------------- la luciole
// Repère local : origine = base des ailes (thorax), +x = tête, longueur totale 1 (tête +0.40, lanterne -0.62).
// fold : 0 en vol (élytres ouverts, ailes membraneuses qui battent), 1 posée. beat : temps (ms) pour le battement.
// lantern : 0..1. La lanterne est le point (-0.52, 0).
L.LANT = -0.52;
const rgba = (c, a) => `rgba(${c[0]},${c[1]},${c[2]},${a})`;
L.elytronPath = (ctx) => { ctx.beginPath(); ctx.moveTo(0, 0); ctx.bezierCurveTo(-0.06, 0.13, -0.42, 0.15, -0.60, 0.05); ctx.bezierCurveTo(-0.62, 0.02, -0.60, 0.0, -0.58, -0.005); ctx.lineTo(0, -0.005); ctx.closePath(); };
L.firefly = function (ctx, x, y, ang, s, o = {}) {
  const { fold = 0, beat = 0, lantern = 0.4, alpha = 1, light = false, mono: monoA = null, glow = true } = o;
  const mono = monoA ? rgba(monoA, 1) : null;
  if (alpha <= 0) return;
  ctx.save(); ctx.translate(x, y); ctx.rotate(ang); ctx.scale(s, s); ctx.globalAlpha = alpha;
  const LX = L.LANT, ink = mono || rgba(light ? L.C.INK_LIGHT : L.C.INK, 1);
  // lueur de la lanterne (éclaire légèrement le corps)
  if (glow && !mono) {
    const R = 0.55 + 0.45 * lantern, a = (light ? 0.35 : 0.75) * (0.15 + 0.85 * lantern);
    const gr = ctx.createRadialGradient(LX, 0, 0, LX, 0, R);
    gr.addColorStop(0, rgba(L.C.HOT, a)); gr.addColorStop(0.22, rgba(L.C.HALO0, a * 0.45)); gr.addColorStop(1, rgba(L.C.HALO1, 0));
    ctx.fillStyle = gr; ctx.beginPath(); ctx.arc(LX, 0, R, 0, 2 * Math.PI); ctx.fill();
  }
  // ailes membraneuses (vol) : éventail translucide = flou de battement
  const open = 1 - fold;
  if (open > 0.02 && !mono) {
    const amp = 0.50, K = 7;
    for (const sg of [-1, 1]) for (let j = 0; j < K; j++) {
      const ph = Math.sin(beat * 0.09 + j * 2.3 + (sg > 0 ? 0.9 : 0));
      const th = sg * (2.15 + amp * ((j / (K - 1)) - 0.5) * (0.8 + 0.2 * ph));
      ctx.save(); ctx.translate(0.05, sg * 0.03); ctx.rotate(th); ctx.scale(open * (0.96 + 0.04 * ph), open);
      ctx.beginPath(); ctx.moveTo(0, 0); ctx.bezierCurveTo(0.10, -0.075, 0.52, -0.085, 0.66, -0.01); ctx.bezierCurveTo(0.56, 0.055, 0.14, 0.05, 0, 0);
      ctx.fillStyle = light ? rgba([40, 60, 70], 0.035) : rgba([206, 220, 238], 0.034); ctx.fill();
      ctx.restore();
    }
  }
  // abdomen (visible sous les élytres ouverts) puis lanterne
  ctx.beginPath(); ctx.ellipse(-0.24, 0, 0.36, 0.105, 0, 0, 2 * Math.PI); ctx.fillStyle = ink; ctx.fill();
  if (!mono) {
    const gl = ctx.createLinearGradient(LX - 0.12, 0, LX + 0.13, 0), b = 0.25 + 0.75 * lantern;
    const lc = (c) => c.map((v) => Math.min(255, Math.round(60 + (v - 60) * b)));
    gl.addColorStop(0, rgba(lc(L.C.HOT), 1)); gl.addColorStop(0.6, rgba(lc(L.C.CORE), 1)); gl.addColorStop(1, rgba(lc([150, 190, 80]), 1));
    ctx.beginPath(); ctx.ellipse(LX, 0, 0.12, 0.092, 0, 0, 2 * Math.PI); ctx.fillStyle = gl; ctx.fill();
  } else { ctx.beginPath(); ctx.ellipse(LX, 0, 0.12, 0.092, 0, 0, 2 * Math.PI); ctx.fillStyle = mono; ctx.fill(); }
  // pattes (repliées en vol, posées sinon)
  ctx.lineCap = 'round'; ctx.lineJoin = 'round'; ctx.lineWidth = 0.016; ctx.strokeStyle = ink;
  for (const sg of [-1, 1]) for (const [bx, a1, a2, l1, l2] of [[0.10, 0.9, 0.3, 0.10, 0.08], [0.0, 1.45, -0.2, 0.11, 0.09], [-0.08, 2.0, -0.5, 0.12, 0.11]]) {
    const ext = 0.45 + 0.55 * fold, k1 = sg * a1, kx = bx + Math.cos(k1) * l1 * ext, ky = Math.sin(k1) * l1 * ext;
    const k2 = k1 + sg * a2 * (0.4 + 0.6 * fold) - sg * 0.6 * open;
    ctx.beginPath(); ctx.moveTo(bx, sg * 0.05); ctx.lineTo(kx, ky); ctx.lineTo(kx + Math.cos(k2) * l2 * ext, ky + Math.sin(k2) * l2 * ext); ctx.stroke();
  }
  // élytres : noir bleuté à reflets irisés discrets, filet d'or pâle
  for (const sg of [-1, 1]) {
    ctx.save(); ctx.translate(0.11, sg * 0.012); ctx.rotate(sg * (0.36 * open + 0.015)); ctx.scale(1, sg);
    L.elytronPath(ctx);
    if (mono) { ctx.fillStyle = mono; ctx.fill(); }
    else {
      const gi = ctx.createLinearGradient(0, -0.01, -0.05, 0.14);
      if (light) { gi.addColorStop(0, '#1B2622'); gi.addColorStop(1, '#2A3632'); }
      else { gi.addColorStop(0, '#0B0D14'); gi.addColorStop(0.55, '#171631'); gi.addColorStop(0.8, '#12282C'); gi.addColorStop(1, '#0A0C12'); }
      ctx.fillStyle = gi; ctx.fill();
      ctx.beginPath(); ctx.moveTo(-0.08, 0.075); ctx.bezierCurveTo(-0.22, 0.10, -0.38, 0.10, -0.50, 0.07);
      ctx.lineWidth = 0.018; ctx.strokeStyle = light ? 'rgba(255,255,255,0.10)' : 'rgba(170,190,255,0.14)'; ctx.stroke();
      L.elytronPath(ctx); ctx.lineWidth = 0.008; ctx.strokeStyle = rgba(L.C.GOLD, light ? 0.9 : 0.85); ctx.stroke();
    }
    ctx.restore();
  }
  // pronotum : bouclier arrondi, marges translucides d'or pâle, grande tache centrale sombre (vrai lampyre)
  ctx.beginPath(); ctx.moveTo(0.10, -0.145); ctx.bezierCurveTo(0.25, -0.16, 0.40, -0.10, 0.40, 0); ctx.bezierCurveTo(0.40, 0.10, 0.25, 0.16, 0.10, 0.145); ctx.quadraticCurveTo(0.085, 0, 0.10, -0.145); ctx.closePath();
  if (mono) { ctx.fillStyle = mono; ctx.fill(); }
  else {
    ctx.fillStyle = light ? rgba([150, 124, 72], 0.85) : rgba([150, 128, 86], 0.55); ctx.fill();
    ctx.beginPath(); ctx.moveTo(0.11, -0.10); ctx.bezierCurveTo(0.22, -0.115, 0.335, -0.06, 0.34, 0); ctx.bezierCurveTo(0.335, 0.06, 0.22, 0.115, 0.11, 0.10); ctx.closePath();
    ctx.fillStyle = ink; ctx.fill();
    ctx.beginPath(); ctx.moveTo(0.10, -0.145); ctx.bezierCurveTo(0.25, -0.16, 0.40, -0.10, 0.40, 0); ctx.bezierCurveTo(0.40, 0.10, 0.25, 0.16, 0.10, 0.145);
    ctx.lineWidth = 0.009; ctx.strokeStyle = rgba(L.C.GOLD, 0.9); ctx.stroke();
  }
  // antennes filiformes
  ctx.lineWidth = 0.013; ctx.strokeStyle = mono || (light ? rgba(L.C.INK_LIGHT, 0.9) : rgba(L.C.GOLD, 0.55));
  for (const sg of [-1, 1]) { ctx.beginPath(); ctx.moveTo(0.39, sg * 0.035); ctx.bezierCurveTo(0.50, sg * 0.05, 0.58, sg * 0.11, 0.66, sg * 0.22); ctx.stroke(); }
  ctx.restore();
};
// Pose de la luciole pour une lanterne en (x, y) : le corps est en avant de la lanterne, selon ang.
L.bodyAt = (x, y, ang, s) => [x - Math.cos(ang) * L.LANT * s, y - Math.sin(ang) * L.LANT * s];
L.REST_TURN = -0.30; // posée, elle s'écarte un peu du trait (rad)

// Logo statique : trace complète, pointillé discret, luciole posée la lanterne sur l'extrémité.
L.logo = function (ctx, g, o = {}) {
  const m = g.main;
  L.trail(ctx, g, m, 1, { light: o.light, mono: o.mono, low: L.U.LOW_LOGO, scaleW: o.scaleW || 1, alpha: o.alpha ?? 1 });
  if (o.noFly) return;
  const a = m.ang[m.n - 1] + L.REST_TURN, [bx, by] = L.bodyAt(m.px[m.n - 1], m.py[m.n - 1], a, L.U.FLY);
  L.firefly(ctx, bx, by, a, L.U.FLY, { fold: 1, lantern: 0.6, light: o.light, mono: o.mono, alpha: o.flyAlpha ?? o.alpha ?? 1 });
};

// ---------------------------------------------------------------- animation d'ouverture
L.state = function (t, splash = true) {
  const T = L.T, st = {};
  st.ghost = splash ? (1 - smooth(t / T.dim1)) : 0;
  st.entry = (t - T.entry0) / (T.entry1 - T.entry0);
  st.h = clamp01((t - T.trace0) / (T.trace1 - T.trace0));
  const land = smooth((t - T.trace1) / (T.land1 - T.trace1));
  st.land = land;
  st.amp = 1 - smooth((t - T.trace1 + 60) / (T.damp1 - T.trace1 + 60));
  st.low = lerp(L.U.LOW, L.U.LOW_LOGO, smooth((t - T.trace1) / (T.damp1 - T.trace1)));
  st.floor = lerp(L.U.FLOOR, 1, smooth((t - T.trace1 + 120) / (T.damp1 - T.trace1 + 120)));
  st.pulse = bump((t - T.p1) / T.pulseLen) + bump((t - T.p2) / T.pulseLen);
  st.word = clamp01((t - T.word0) / (T.word1 - T.word0));
  st.bokeh = smooth((t - 80) / 700);
  return st;
};
// Dessin du logo animé dans le repère 108 (déjà posé).
L.frame = function (ctx, g, t, splash = true) {
  const st = L.state(t, splash), m = g.main, E = g.entry, U = L.U;
  if (st.ghost > 0) L.logo(ctx, g, { alpha: 0.85 * st.ghost });
  // entrée : une courte trace (un éclat) qui s'éteint comme une persistance
  if (st.entry > 0) {
    const he = L.easeOutCubic(Math.min(1, st.entry)); // ralentit à l'approche
    const gone = st.entry > 1 ? clamp01((t - L.T.entry1) / 380) : 0;
    L.trail(ctx, g, E, Math.min(1, he), { amp: 1.6, low: 0, floor: 0, tau: 0.22, gone: smooth(gone), hot: true });
    if (st.entry <= 1) {
      const [x, y, a, p] = L.headPos(E, he, 1.6), [bx, by] = L.bodyAt(x, y, a, U.FLY);
      L.firefly(ctx, bx, by, a + 0.06 * Math.sin(t * 0.013), U.FLY, { beat: t, lantern: 0.1 + 0.9 * p, alpha: smooth(st.entry * 4) });
    }
  }
  if (st.entry > 1) {
    L.trail(ctx, g, m, st.h, { amp: st.amp, low: st.low, floor: st.floor });
    const [x, y, a0, p] = L.headPos(m, st.h, st.amp);
    const a = a0 + L.REST_TURN * st.land + 0.07 * (1 - st.land) * Math.sin(t * 0.017 + 1.0);
    const [bx, by] = L.bodyAt(x, y, a, U.FLY);
    const lantern = st.h < 1 ? 0.15 + 0.85 * p : lerp(0.15 + 0.85 * m.p[m.n - 1], 0.6, st.land) + 0.4 * st.pulse;
    L.firefly(ctx, bx, by, a, U.FLY, { fold: st.land, beat: t, lantern: Math.min(1.3, lantern) });
  }
  return st;
};
// Fond de nuit (écran entier, en px) + quelques lucioles lointaines floues qui clignotent (bokeh).
// Bokeh : [dx, dy] depuis le centre (dp), rayon (dp), opacité max, période (ms), phase, dérive (dp/s).
L.BOKEH = [[-150, -330, 15, 0.16, 2300, 0.10, 4, -2], [138, -250, 9, 0.12, 1900, 0.55, -3, 2], [-118, 210, 22, 0.10, 2700, 0.32, 3, -3],
  [160, 300, 13, 0.13, 2100, 0.80, -2, -2], [-30, -420, 7, 0.10, 1700, 0.68, 2, 3], [70, 400, 28, 0.07, 3100, 0.20, -3, 1], [-180, 30, 6, 0.10, 1500, 0.45, 2, 2]];
L.backdrop = function (ctx, w, h, dp, t, k = 1) {
  const gr = ctx.createLinearGradient(0, 0, 0, h); gr.addColorStop(0, L.C.NIGHT0); gr.addColorStop(1, L.C.NIGHT1);
  ctx.fillStyle = gr; ctx.fillRect(0, 0, w, h);
  const cx = w / 2, cy = h / 2;
  const rg = ctx.createRadialGradient(cx, cy, 0, cx, cy, 260 * dp);
  rg.addColorStop(0, 'rgba(120,150,110,0.07)'); rg.addColorStop(1, 'rgba(120,150,110,0)'); ctx.fillStyle = rg; ctx.fillRect(0, 0, w, h);
  if (k <= 0) return;
  for (const [dx, dy, r, a, per, ph, vx, vy] of L.BOKEH) {
    const f = (t / per + ph) % 1, fl = 0.18 + 0.82 * Math.pow(bump(f / 0.42), 1.5);
    const x = cx + (dx + vx * t / 1000) * dp, y = cy + (dy + vy * t / 1000) * dp, R = r * dp;
    const b = ctx.createRadialGradient(x, y, 0, x, y, R);
    b.addColorStop(0, `rgba(${L.C.HALO0},${a * fl * k})`); b.addColorStop(0.55, `rgba(${L.C.HALO1},${a * fl * k * 0.55})`); b.addColorStop(1, `rgba(${L.C.HALO1},0)`);
    ctx.fillStyle = b; ctx.beginPath(); ctx.arc(x, y, R, 0, 2 * Math.PI); ctx.fill();
  }
};
// Scène complète (fond, logo animé dans un carré de 288 dp centré, mot « Luciole »).
L.scene = function (ctx, g, W, H, dp, t, splash = true) {
  ctx.setTransform(1, 0, 0, 1, 0, 0);
  const st0 = L.state(t, splash);
  L.backdrop(ctx, W, H, dp, t, st0.bokeh);
  const cs = 288 * dp; ctx.save(); ctx.translate(W / 2 - cs / 2, H / 2 - cs / 2); ctx.scale(cs / 108, cs / 108);
  const st = L.frame(ctx, g, t, splash); ctx.restore();
  L.word(ctx, W / 2, H / 2 + 94 * dp, dp, t);
  return st;
};
// « Luciole » en Cormorant Garamond : le mot s'allume avec les deux éclats de la luciole (un premier palier au
// premier éclat, la pleine lumière au second), ivoire chaud teinté de la lueur, halo discret ; les lettres se resserrent.
L.WORD = { size: 46, weight: 400, sp0: 0.16, sp1: 0.07, rise: 4, color: [246, 238, 200], dim: [150, 160, 92], glow: [224, 242, 150] };
L.wordLight = (t) => {
  const T = L.T, a = 0.5 * smooth((t - T.p1 + 20) / 190) + 0.5 * smooth((t - T.p2 + 10) / 330);
  return { a, flash: bump((t - T.p1) / T.pulseLen) * 0.9 + bump((t - T.p2) / T.pulseLen), e: L.easeOutCubic((t - T.p1 + 20) / 560) };
};
L.word = function (ctx, x, y, dp, t) {
  const W = L.WORD, w = L.wordLight(t); if (w.a <= 0) return;
  const sp = lerp(W.sp0, W.sp1, w.e), fs = W.size * dp;
  ctx.save(); ctx.font = `${W.weight} ${fs}px "Luciole Garamond"`; ctx.textAlign = 'center'; ctx.textBaseline = 'top';
  ctx.letterSpacing = `${sp * fs}px`;
  const yy = y + (1 - w.e) * W.rise * dp, xx = x + sp * fs / 2;
  // halo : la lueur de la luciole sur les lettres (plus forte pendant les éclats)
  ctx.shadowColor = `rgba(${W.glow},${Math.min(1, 0.32 * w.a + 0.35 * w.flash)})`; ctx.shadowBlur = (10 + 8 * w.flash) * dp;
  const k = Math.min(1, w.a + 0.15 * w.flash), c = W.color.map((v, j) => Math.round(W.dim[j] + (v - W.dim[j]) * k));
  ctx.globalAlpha = smooth(w.a * 1.8); ctx.fillStyle = `rgb(${c})`; ctx.fillText('Luciole', xx, yy);
  ctx.restore();
};
window.L = L;
