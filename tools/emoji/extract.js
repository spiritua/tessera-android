// Exécuté DANS la page de la démo (Playwright) : lit les définitions TE2/TE3 telles que la démo les
// affiche, insère chaque SVG avec les feuilles de style de la démo, et relève pour chaque élément :
// géométrie, peinture calculée (héritage CSS résolu par le navigateur), transformation, animation
// (nom, durée, délai, courbe, origine sur la boîte englobante) et images-clés effectives.
// Rien n'est recopié à la main : tout vient des objets JS de la démo.
(legacyCombos) => {
  const slug = n => n.toLowerCase().normalize('NFD').replace(/[^a-z]/g, '');
  const items = [];
  // 1. Spéciaux
  TE2.special.forEach(e => items.push({ kind: 's', cat: 'speciaux', name: e.name, code: slug(e.name), svg: e.svg }));
  // 2. Visages : par catégorie, d'abord chaque visage dans sa couleur d'origine, puis les 11 autres couleurs.
  for (const [cat, l] of TE2.CAT) {
    for (const [n, c, e, m, x] of l) items.push({ kind: 'f', cat, name: n, code: slug(n), color: c, orig: true, svg: TE2.make(c, e, m, x, n) });
    for (let k = 0; k < TE2.COLORS.length; k++) {
      for (const [n, c, e, m, x] of l) {
        if (k === c) continue;
        items.push({ kind: 'f', cat, name: n, code: slug(n), color: k, orig: false, svg: TE2.make(k, e, m, x, n) });
      }
    }
  }
  // 3. Gestes : 6 teintes (jaune d'abord)
  for (let t = 0; t < TE3.TONES.length; t++) TE3.GEST.forEach((g, i) => items.push({ kind: 'g', cat: 'gestes', name: g.name, code: slug(g.name), tone: t, svg: TE3.gest(i, t) }));
  // 4. Objets
  for (const [cat, l] of TE3.obj) l.forEach(it => items.push({ kind: 'o', cat, name: it.name, code: slug(it.name), svg: it.svg }));
  // 5. Anciens identifiants (atelier TE2 : couleur × yeux × bouche × accessoire)
  const legacy = legacyCombos.map(([c, e, m, x]) => ({ svg: TE2.make(c, e, m, x) }));

  const host = document.createElement('div');
  host.style.cssText = 'position:absolute;left:0;top:0;width:100px';
  document.body.appendChild(host);
  const all = items.concat(legacy);
  host.innerHTML = all.map(i => '<div style="width:100px;height:100px">' + i.svg + '</div>').join('');
  const svgs = host.querySelectorAll(':scope > div > svg');

  // Phase 1 : animations (propriétés animation-* : jamais animées elles-mêmes)
  const animOf = new Map();
  svgs.forEach(svg => svg.querySelectorAll('*').forEach(el => {
    const cs = getComputedStyle(el);
    if (cs.animationName && cs.animationName !== 'none') {
      animOf.set(el, { name: cs.animationName, dur: cs.animationDuration, delay: cs.animationDelay, tf: cs.animationTimingFunction, cls: el.getAttribute('class') });
    }
  }));
  // Origines déclarées et images-clés effectives (la dernière définition gagne)
  const origins = {}, keyframes = {};
  for (const sh of document.styleSheets) {
    let rules; try { rules = sh.cssRules } catch (e) { continue }
    for (const r of rules) {
      if (r.type === CSSRule.STYLE_RULE && /^\.te \.[\w-]+$/.test(r.selectorText) && r.style.transformOrigin) origins[r.selectorText.slice(5)] = r.style.transformOrigin;
      if (r.type === CSSRule.KEYFRAMES_RULE) {
        const ks = [];
        for (const k of r.cssRules) ks.push({ key: k.keyText, transform: k.style.transform || null, opacity: k.style.opacity || null, filter: k.style.filter || null });
        keyframes[r.name] = ks;
      }
    }
  }
  // Phase 2 : peinture et boîtes sans animation
  const st = document.createElement('style');
  st.textContent = '.te, .te *{animation:none!important}';
  document.head.appendChild(st);

  const num = v => parseFloat(v);
  function node(el) {
    const tag = el.tagName.toLowerCase();
    const out = { tag };
    const tr = el.transform && el.transform.baseVal && el.transform.baseVal.numberOfItems ? el.transform.baseVal.consolidate().matrix : null;
    if (tr) out.m = [tr.a, tr.b, tr.c, tr.d, tr.e, tr.f];
    const cs = getComputedStyle(el);
    out.opacity = num(cs.opacity);
    if (tag === 'g' || tag === 'svg') {
      const a = animOf.get(el);
      if (a) {
        const bb = el.getBBox();
        a.bbox = [bb.x, bb.y, bb.width, bb.height];
        a.origin = origins[a.cls] || 'center';
        out.anim = a;
      }
      out.ch = [...el.children].map(node).filter(Boolean);
      return out;
    }
    if (animOf.get(el)) out.leafAnim = true; // non attendu : signalé par le convertisseur
    out.paint = {
      fill: cs.fill, fillOpacity: num(cs.fillOpacity), fillRule: cs.fillRule,
      stroke: cs.stroke, strokeOpacity: num(cs.strokeOpacity), sw: num(cs.strokeWidth),
      cap: cs.strokeLinecap, join: cs.strokeLinejoin, miter: num(cs.strokeMiterlimit),
    };
    const at = n => el.getAttribute(n);
    if (tag === 'path') out.d = at('d');
    else if (tag === 'circle') out.g = [num(at('cx') || 0), num(at('cy') || 0), num(at('r'))];
    else if (tag === 'ellipse') out.g = [num(at('cx') || 0), num(at('cy') || 0), num(at('rx')), num(at('ry'))];
    else if (tag === 'rect') out.g = [num(at('x') || 0), num(at('y') || 0), num(at('width')), num(at('height')), num(at('rx') || at('ry') || 0), num(at('ry') || at('rx') || 0)];
    else if (tag === 'text') out.text = { x: num(at('x') || 0), y: num(at('y') || 0), size: num(cs.fontSize), weight: cs.fontWeight, anchor: cs.textAnchor, family: cs.fontFamily, s: el.textContent };
    else return { tag, unsupported: true };
    return out;
  }
  const trees = [...svgs].map(svg => node(svg));
  return {
    items: items.map((it, i) => ({ ...it, svg: undefined, tree: trees[i] })),
    legacy: legacy.map((_, i) => trees[items.length + i]),
    keyframes, origins,
    colors: TE2.COLORS, tones: TE3.TONES,
    cats: TE2.CAT.map(c => c[0]).concat(TE3.obj.map(o => o[0])),
    svgs: items.map(i => i.svg),
    // Réactions rapides de la démo (grille #rxGrid, dans l'ordre affiché)
    quick: [...document.querySelectorAll('#rxGrid button')].map(b => slug(b.getAttribute('aria-label') || '')),
  };
}
