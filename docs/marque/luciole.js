// Luciole — moteur de référence (canvas 2D). LucioleMark.kt / LucioleOpening.kt en sont la transcription
// exacte : mêmes constantes, mêmes tranches, même minutage. Repère : viewport d'icône 108 x 108.
// PathMeasure.getSegment ≈ points échantillonnés de SVGPathElement.getPointAtLength.
const L = {};
L.BG = [10, 12, 11]; L.JADE = [46, 211, 160]; L.WARM = [210, 242, 122]; L.HOT = [252, 255, 222];
L.N_FADE = 32; L.N_GLOW_FADE = 8; L.N_HOT = 14;
L.T = { dimEnd: 260, entry0: 140, entry1: 440, trace0: 440, trace1: 1400, settle1: 1560, p1: 1440, p2: 1650, pulseLen: 170, word0: 1620, word1: 1980, end: 2150 };
L.FADE_LEN = 0.35; L.FADE_MIN = 0.35; L.GHOST = 0.10; L.HOT_SPAN = 0.22;

L.build = function (G) {
  const mk = (d) => { const el = document.createElementNS('http://www.w3.org/2000/svg', 'path'); el.setAttribute('d', d); return el; };
  const el = mk(G.d), len = el.getTotalLength();
  const lenA = mk(G.dA).getTotalLength();
  // fin de l'enroulement = début du combiné : longueur de la sous-trajectoire jusqu'à curl1
  const elB = mk(G.dB), lenB = elB.getTotalLength();
  let curlLen = 0; // recherche du point de B le plus proche de curl1 dans les 30 premiers %
  { let best = 1e9; for (let i = 0; i <= 600; i++) { const l = lenB * 0.4 * i / 600, q = elB.getPointAtLength(l); const dd = Math.hypot(q.x - G.curl1[0], q.y - G.curl1[1]); if (dd < best) { best = dd; curlLen = l; } } }
  const n = 2400, pts = [];
  for (let i = 0; i <= n; i++) { const q = el.getPointAtLength(len * i / n); pts.push([q.x, q.y]); }
  return { G, len, n, pts, w0: lenA / len, w1: (lenA + curlLen) / len };
};
const lerp = (a, b, t) => a + (b - a) * t, clamp01 = (x) => Math.max(0, Math.min(1, x));
const smooth = (x) => { x = clamp01(x); return x * x * (3 - 2 * x); };
L.easeInOutCubic = (x) => { x = clamp01(x); return x < 0.5 ? 4 * x * x * x : 1 - Math.pow(-2 * x + 2, 3) / 2; };
L.easeOutCubic = (x) => 1 - Math.pow(1 - clamp01(x), 3);
L.colorAt = (g, u) => { const k = smooth((u - g.w0) / (g.w1 - g.w0)); return L.JADE.map((v, i) => Math.round(v + (L.WARM[i] - v) * k)); };
L.pos = (g, u) => { const f = clamp01(u) * g.n, i = Math.min(g.n - 1, Math.floor(f)), t = f - i; return [lerp(g.pts[i][0], g.pts[i + 1][0], t), lerp(g.pts[i][1], g.pts[i + 1][1], t)]; };
L.tan = (g, u) => { const a = L.pos(g, Math.max(0, u - 0.002)), b = L.pos(g, Math.min(1, u + 0.002)); return Math.atan2(b[1] - a[1], b[0] - a[0]); };
function seg(ctx, g, u0, u1) { // ≈ PathMeasure.getSegment(u0*len, u1*len)
  const i0 = u0 * g.n, i1 = u1 * g.n; ctx.beginPath(); ctx.moveTo(...L.pos(g, u0));
  for (let i = Math.ceil(i0); i < i1; i++) ctx.lineTo(...g.pts[i]);
  ctx.lineTo(...L.pos(g, u1));
}
// Découpe [0, head] en tranches : fines là où la couleur (enroulement) ou l'alpha (queue estompée) varient,
// une seule tranche ailleurs (évite les coutures d'anticrénelage). n = tranches par zone variable.
L.pieces = function (g, head, fading, n) {
  const cuts = new Set([0, head]);
  const add = (a, b) => { for (let i = 0; i <= n; i++) { const u = a + (b - a) * i / n; if (u > 0 && u < head) cuts.add(u); } };
  add(g.w0, g.w1);
  if (fading) add(Math.max(0, head - L.FADE_LEN), head);
  const c = [...cuts].sort((x, y) => x - y), out = [];
  for (let i = 0; i + 1 < c.length; i++) if (c[i + 1] - c[i] > 1e-5) out.push([c[i], c[i + 1]]);
  return out;
};
L.OVERLAP = 0.0025; // recouvrement des tranches (fraction de longueur)
// Traînée tracée de 0 à head. Alpha de queue : 1 près de la tête, descend jusqu'à fadeMin à FADE_LEN derrière.
L.trail = function (ctx, g, head, o) {
  const { fadeMin = 1, alpha = 1, glow = true, hot = true, light = false } = o;
  const S = g.G.stroke, sc = ctx.getTransform().a, fading = fadeMin < 1;
  const fa = (u) => { const d = (head - u) / L.FADE_LEN; return d >= 1 ? fadeMin : 1 - (1 - fadeMin) * d; };
  const col = (u) => light ? [17, 137, 106] : L.colorAt(g, u);
  ctx.lineJoin = 'round';
  if (glow && !light) {
    const P = L.pieces(g, head, fading, L.N_GLOW_FADE), ov = alpha < 1 ? 0 : L.OVERLAP;
    for (const [w, a, s] of [[1.6, 0.55, 1.5], [1.0, 0.7, 0.55]]) {
      ctx.filter = `blur(${s * S * sc}px)`; ctx.lineWidth = w * S;
      P.forEach(([u0, u1], i) => {
        const m = (u0 + u1) / 2, c = col(m);
        ctx.lineCap = (i === 0 || i === P.length - 1) ? 'round' : 'butt';
        ctx.strokeStyle = `rgba(${c},${a * fa(m) * alpha})`; seg(ctx, g, u0, Math.min(head, u1 + ov)); ctx.stroke();
      });
    }
    ctx.filter = 'none';
  }
  ctx.lineWidth = S;
  const P = L.pieces(g, head, fading, L.N_FADE), ov = alpha < 1 ? 0 : L.OVERLAP;
  P.forEach(([u0, u1], i) => {
    // estompage par mélange vers le fond (opaque) : pas de surbrillance aux recouvrements
    const m = (u0 + u1) / 2, f = fa(m), c = col(m).map((v, j) => Math.round(L.BG[j] + (v - L.BG[j]) * f));
    ctx.lineCap = (i === 0 || i === P.length - 1) ? 'round' : 'butt';
    ctx.strokeStyle = `rgba(${c},${alpha})`; seg(ctx, g, u0, Math.min(head, u1 + ov)); ctx.stroke();
  });
  if (hot && !light) {
    ctx.lineWidth = S * 0.30; ctx.lineCap = 'butt';
    const a0 = Math.max(0, head - L.HOT_SPAN);
    for (let k = 0; k < L.N_HOT; k++) {
      const u0 = lerp(a0, head, k / L.N_HOT), u1 = lerp(a0, head, (k + 1) / L.N_HOT), q = (k + 0.5) / L.N_HOT;
      ctx.strokeStyle = `rgba(${L.HOT},${0.6 * q * q * alpha})`; seg(ctx, g, u0, u1); ctx.stroke();
    }
  }
};
// Luciole (vue de dessus), origine = centre du corps, +x = tête. s = longueur.
L.firefly = function (ctx, x, y, ang, s, o = {}) {
  const { pulse = 0, alpha = 1, light = false } = o;
  ctx.save(); ctx.translate(x, y); ctx.rotate(ang); ctx.scale(s, s); ctx.globalAlpha = alpha;
  const lx = -0.34;
  { const R = 1.0 + 0.8 * pulse, a0 = (light ? 0.5 : 0.62) * (0.8 + 0.2 * pulse) * (1 + 0.5 * pulse);
    const gr = ctx.createRadialGradient(lx, 0, 0, lx, 0, R);
    gr.addColorStop(0, `rgba(240,255,170,${Math.min(1, a0)})`); gr.addColorStop(0.3, `rgba(214,245,110,${Math.min(1, a0) * 0.5})`); gr.addColorStop(1, 'rgba(214,245,110,0)');
    ctx.fillStyle = gr; ctx.beginPath(); ctx.arc(lx, 0, R, 0, Math.PI * 2); ctx.fill(); }
  const ink = light ? '#1A2421' : '#1E2724';
  for (const sg of [-1, 1]) {
    ctx.save(); ctx.translate(0.06, sg * 0.05); ctx.rotate(sg * 2.45);
    ctx.beginPath(); ctx.ellipse(0.27, 0, 0.29, 0.095, 0, 0, Math.PI * 2);
    ctx.fillStyle = light ? 'rgba(40,70,64,0.14)' : 'rgba(225,245,238,0.20)'; ctx.fill();
    ctx.lineWidth = 0.018; ctx.strokeStyle = light ? 'rgba(25,50,42,0.35)' : 'rgba(240,255,250,0.50)'; ctx.stroke();
    ctx.restore();
  }
  { ctx.beginPath(); ctx.ellipse(lx, 0, 0.22, 0.125, 0, 0, Math.PI * 2);
    const ga = ctx.createLinearGradient(lx - 0.22, 0, lx + 0.22, 0);
    ga.addColorStop(0, '#FCFFE4'); ga.addColorStop(0.55, '#E2F97A'); ga.addColorStop(1, '#A9DE5E'); ctx.fillStyle = ga; ctx.fill();
    if (pulse > 0) { ctx.fillStyle = `rgba(255,255,240,${0.55 * pulse})`; ctx.fill(); } }
  ctx.fillStyle = ink;
  for (const sg of [-1, 1]) {
    ctx.beginPath(); ctx.moveTo(0.13, sg * 0.006);
    ctx.bezierCurveTo(0.13, sg * 0.17, -0.12, sg * 0.19, -0.33, sg * 0.075);
    ctx.bezierCurveTo(-0.26, sg * 0.025, -0.06, sg * 0.004, 0.13, sg * 0.006); ctx.fill();
  }
  ctx.beginPath(); ctx.moveTo(0.12, -0.12); ctx.bezierCurveTo(0.26, -0.12, 0.32, -0.06, 0.32, 0); ctx.bezierCurveTo(0.32, 0.06, 0.26, 0.12, 0.12, 0.12); ctx.closePath();
  ctx.fill(); ctx.lineWidth = 0.03; ctx.lineJoin = 'round'; ctx.strokeStyle = '#D8BE7A'; ctx.stroke();
  ctx.lineCap = 'round'; ctx.lineWidth = 0.02; ctx.strokeStyle = 'rgba(255,255,255,0.38)';
  for (const sg of [-1, 1]) { ctx.beginPath(); ctx.moveTo(0.07, sg * 0.09); ctx.quadraticCurveTo(-0.08, sg * 0.13, -0.22, sg * 0.1); ctx.stroke(); }
  ctx.lineWidth = 0.022; ctx.strokeStyle = ink;
  for (const sg of [-1, 1]) { ctx.beginPath(); ctx.moveTo(0.31, sg * 0.03); ctx.quadraticCurveTo(0.42, sg * 0.05, 0.50, sg * 0.14); ctx.stroke(); }
  ctx.restore();
};
// Pose : lanterne sur le point (x,y), corps orienté selon ang - lift.
L.pose = (x, y, ang, s, lift) => { const b = ang - lift; return { x: x + Math.cos(b) * s * 0.30, y: y + Math.sin(b) * s * 0.30, a: b }; };
L.logo = function (ctx, g, o = {}) {
  L.trail(ctx, g, 1, { light: o.light, alpha: o.alpha ?? 1 });
  const e = L.pos(g, 1), p = L.pose(e[0], e[1], g.G.ang, g.G.fly, g.G.lift);
  L.firefly(ctx, p.x, p.y, p.a, g.G.fly, { light: o.light, alpha: o.flyAlpha ?? o.alpha ?? 1 });
};
// État de l'animation d'ouverture au temps t (ms).
L.state = function (t, splash = true) {
  const T = L.T, st = {};
  st.ghost = splash ? (t < T.dimEnd ? lerp(1, L.GHOST, L.easeOutCubic(t / T.dimEnd)) : L.GHOST) : L.GHOST;
  st.ghostFly = splash ? Math.max(0, 1 - t / T.dimEnd) : 0;
  st.head = L.easeInOutCubic((t - T.trace0) / (T.trace1 - T.trace0));
  const settle = L.easeOutCubic((t - T.trace1) / (T.settle1 - T.trace1));
  st.fadeMin = lerp(L.FADE_MIN, 1, settle); st.lift = settle;
  st.entry = t < T.entry0 ? -1 : (t < T.entry1 ? (t - T.entry0) / (T.entry1 - T.entry0) : 2);
  const bump = (x) => (x > 0 && x < 1) ? Math.sin(Math.PI * x) : 0;
  st.pulse = bump((t - T.p1) / T.pulseLen) + bump((t - T.p2) / T.pulseLen);
  st.word = L.easeOutCubic((t - T.word0) / (T.word1 - T.word0));
  return st;
};
// Dessine l'animation dans un repère 108 déjà posé (canvas de 288 dp, comme l'icône du splash).
L.frame = function (ctx, g, t, splash = true) {
  const st = L.state(t, splash);
  if (st.ghost > 0 && st.fadeMin < 1) { // fantôme : le logo du splash qui s'éteint
    const a = st.ghost * (1 - smooth((t - L.T.trace1) / 160));
    if (a > 0) L.trail(ctx, g, 1, { alpha: a, glow: st.ghost > 0.3, hot: false });
  }
  if (st.ghostFly > 0) { const e = L.pos(g, 1), p = L.pose(e[0], e[1], g.G.ang, g.G.fly, g.G.lift); L.firefly(ctx, p.x, p.y, p.a, g.G.fly, { alpha: st.ghostFly }); }
  if (st.entry >= 0 && st.entry <= 1) { // entrée : vol depuis le bas-gauche jusqu'à la pointe de la queue
    const u = L.easeOutCubic(st.entry), P0 = [-24, 128], P1 = [6, 96], P2 = L.pos(g, 0);
    const bx = (1 - u) * (1 - u) * P0[0] + 2 * (1 - u) * u * P1[0] + u * u * P2[0], by = (1 - u) * (1 - u) * P0[1] + 2 * (1 - u) * u * P1[1] + u * u * P2[1];
    const tx = 2 * (1 - u) * (P1[0] - P0[0]) + 2 * u * (P2[0] - P1[0]), ty = 2 * (1 - u) * (P1[1] - P0[1]) + 2 * u * (P2[1] - P1[1]);
    const a = Math.atan2(ty, tx), p = L.pose(bx, by, a, g.G.fly, 0);
    L.firefly(ctx, p.x, p.y, a, g.G.fly, { alpha: smooth(st.entry * 3) });
  } else if (st.entry > 1) {
    if (st.head > 0) L.trail(ctx, g, st.head, { fadeMin: st.fadeMin });
    const e = L.pos(g, st.head), ang = L.tan(g, st.head), p = L.pose(e[0], e[1], ang, g.G.fly, g.G.lift * st.lift);
    L.firefly(ctx, p.x, p.y, p.a, g.G.fly, { pulse: st.pulse });
  }
  return st;
};
// Fond = composable Backdrop de l'appli (Glass.kt) : lueur jade en haut à gauche, or en bas à droite.
L.backdrop = function (ctx, w, h) {
  ctx.fillStyle = '#0A0C0B'; ctx.fillRect(0, 0, w, h);
  let gr = ctx.createRadialGradient(w * 0.2, -h * 0.02, 0, w * 0.2, -h * 0.02, w * 0.95);
  gr.addColorStop(0, 'rgba(46,211,160,0.16)'); gr.addColorStop(1, 'rgba(46,211,160,0)'); ctx.fillStyle = gr; ctx.fillRect(0, 0, w, h);
  gr = ctx.createRadialGradient(w * 0.9, h * 1.02, 0, w * 0.9, h * 1.02, w * 0.9);
  gr.addColorStop(0, 'rgba(216,190,122,0.10)'); gr.addColorStop(1, 'rgba(216,190,122,0)'); ctx.fillStyle = gr; ctx.fillRect(0, 0, w, h);
};
window.L = L;
