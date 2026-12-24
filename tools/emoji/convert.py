#!/usr/bin/env python3
"""
Convertisseur des emojis Luzelle : démo HTML (TE2/TE3, pe/emoji) -> données compactes pour l'appli.

  python3 tools/emoji/convert.py [chemin/de/la/demo/index.html]

1. Ouvre la démo dans Chromium (Playwright) et exécute tools/emoji/extract.js : chaque emoji est
   inséré tel que la démo le dessine ; le navigateur résout l'héritage CSS, les transformations,
   les animations (nom, durée, délai, courbe) et les boîtes englobantes (transform-box: fill-box).
2. Convertit les textes SVG (« $ », « z », « 1 ») en contours (Liberation Sans Bold, métrique Arial).
3. Écrit app/src/main/assets/emoji/luciole_emoji.json (nœuds dédoublonnés).
   Planches de référence de la démo : tools/emoji/reference.py.

Aucun dessin n'est recopié à la main : tout vient des définitions JS.
"""
import json
import os
import re
import sys

from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.ttLib import TTFont
from playwright.sync_api import sync_playwright

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
DEMO = sys.argv[1] if len(sys.argv) > 1 else '/home/claude/pe/demo/index.html'
OUT = os.path.join(ROOT, 'app/src/main/assets/emoji/luciole_emoji.json')
FONT = '/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf'

# Anciens identifiants (« :N: » insérés par l'ancien sélecteur) : même algorithme que l'ancien
# EmojiCatalog.all (couleur × yeux × bouche, puis 236 variantes à accessoire). Les parties de l'ancien
# système portent les mêmes noms que l'atelier TE2 : on les redessine avec les vraies parties.
OLD_EYES = ['points', 'joie', 'dodo', 'clin', 'coeurs', 'grands', 'croix', 'fache']
OLD_MOUTHS = ['sourire', 'rire', 'langue', 'neutre', 'triste', 'o', 'vague', 'dents']
OLD_EXTRAS = ['aucun', 'larmes', 'joues', 'aureole', 'coeurs']


def legacy_combos():
    out = []
    for c in range(12):
        for e in OLD_EYES:
            for m in OLD_MOUTHS:
                out.append([c, e, m, 'aucun'])
    i = 0
    while len(out) < 1004:
        out.append([i % 12, OLD_EYES[(i // 3) % 8], OLD_MOUTHS[(i // 7) % 8], OLD_EXTRAS[1:][i % 4]])
        i += 1
    return out


# Noms anglais (recherche fr + en). Les noms français viennent de la démo.
EN = {
    # spéciaux
    'Cœur emboîté': 'Interlocked heart', 'Scellé': 'Sealed', 'Rebrouillé': 'Rescrambled', 'Défi lancé': 'Challenge sent',
    'Défi réussi': 'Challenge won', "Ça s'emboîte": 'It fits', 'Pièce posée': 'Piece placed', 'Fresque': 'Mosaic',
    'Chrono': 'Timer', 'Bouclier': 'Shield', 'Clé neuve': 'New key', 'Murmure': 'Whisper',
    # Joie
    'Sourire': 'Smile', 'Grand sourire': 'Big smile', 'Mort de rire': 'Laughing out loud', 'Hilare': 'Hilarious',
    'Tout content': 'So happy', 'Rayonnant': 'Beaming', 'Rougissant': 'Blushing', 'Fier': 'Proud', 'Langue tirée': 'Tongue out',
    'Taquin': 'Teasing', 'Mdr langue': 'LOL tongue', 'Malicieux': 'Mischievous', 'Ange': 'Angel', 'Fêtard': 'Party animal',
    'Roi': 'King', 'Star': 'Star', 'Pailleté': 'Sparkly', 'Soulagé': 'Relieved',
    # Amour
    'Amoureux': 'In love', 'Coup de foudre': 'Love at first sight', 'Bisou': 'Kiss', 'Câlin': 'Hug', 'Timide': 'Shy',
    'Fleur bleue': 'Sentimental', 'Coquet': 'Flirty', 'Doux rêve': 'Sweet dream', 'Charmeur': 'Charmer', 'Romantique': 'Romantic',
    # Émotions
    'Neutre': 'Neutral', 'Pensif': 'Thoughtful', 'Sceptique': 'Skeptical', 'Inquiet': 'Worried', 'Gêné': 'Embarrassed',
    'Triste': 'Sad', 'Très triste': 'Very sad', 'Effondré': 'Devastated', 'Surpris': 'Surprised', 'Choqué': 'Shocked',
    'Mort de peur': 'Terrified', 'Fâché': 'Annoyed', 'Furieux': 'Furious', 'Diable': 'Devil', 'Dégoûté': 'Disgusted',
    'Étourdi': 'Dizzy', 'K.O.': 'Knocked out', 'Muet': 'Zipped mouth', "Mal à l'aise": 'Uneasy', 'Boudeur': 'Sulky',
    # Humeur
    'Endormi': 'Sleepy', 'Fatigué': 'Tired', 'Zen': 'Zen', 'Rêveur': 'Dreamy', 'Malade': 'Sick', 'Gelé': 'Freezing',
    'Brûlant': 'Hot', 'Riche': 'Rich', 'Gourmand': 'Yummy', 'Curieux': 'Curious', 'Blessé': 'Hurt', 'Concentré': 'Focused',
    # Style
    'Cool': 'Cool', 'Intello': 'Nerd', 'Gentleman': 'Gentleman', 'Moustachu': 'Mustache', 'Mélomane': 'Music lover',
    'Chanteur': 'Singer', 'En feu': 'On fire', 'Sportif': 'Sporty', 'Détective': 'Detective', 'Rockeur': 'Rocker',
    'Princesse': 'Princess', 'DJ': 'DJ', 'Chef': 'Chef', 'Boss': 'Boss',
    # gestes
    'Pouce levé': 'Thumbs up', 'Pouce baissé': 'Thumbs down', 'Coucou': 'Waving hand', 'Tope là': 'High five', 'Bravo': 'Clapping',
    'Poing': 'Fist', 'Check': 'Fist bump', 'Merci': 'Thank you', 'Muscle': 'Flexed biceps', 'Index levé': 'Index pointing up', 'Victoire': 'Victory',
    # objets
    'Pizza': 'Pizza', 'Burger': 'Burger', 'Frites': 'Fries', 'Croissant': 'Croissant', 'Gâteau': 'Cake', 'Glace': 'Ice cream',
    'Café': 'Coffee', 'Donut': 'Donut', 'Fraise': 'Strawberry', 'Pastèque': 'Watermelon',
    'Martini': 'Martini', 'Mojito': 'Mojito', 'Margarita': 'Margarita', 'Bière': 'Beer', 'Vin rouge': 'Red wine',
    'Champagne': 'Champagne', 'Santé !': 'Cheers!', 'Shaker': 'Shaker', 'Citron': 'Lemon', 'Glaçon': 'Ice cube',
    'Football': 'Football', 'Basket': 'Basketball', 'Manette': 'Game controller', 'Micro': 'Microphone', 'Trophée': 'Trophy',
    'Médaille': 'Medal', 'Dé': 'Die', 'Haltère': 'Dumbbell',
    'Cadeau': 'Gift', 'Ballon': 'Balloon', "Feu d'artifice": 'Fireworks', 'Bougie': 'Candle', 'Soleil': 'Sun', 'Lune': 'Moon',
    'Étoile filante': 'Shooting star', 'Arc-en-ciel': 'Rainbow', 'Fleur': 'Flower', 'Flamme': 'Flame',
}
CATS = [  # clé, fr, en (ordre des onglets)
    ('speciaux', 'Spéciaux', 'Specials'), ('Joie', 'Joie', 'Joy'), ('Amour', 'Amour', 'Love'), ('Émotions', 'Émotions', 'Emotions'),
    ('Humeur', 'Humeur', 'Mood'), ('Style', 'Style', 'Style'), ('gestes', 'Gestes', 'Gestures'), ('Nourriture', 'Nourriture', 'Food'),
    ('Bar & cocktails', 'Bar & cocktails', 'Bar & cocktails'), ('Sport & loisirs', 'Sport & loisirs', 'Sports & games'),
    ('Fête & nature', 'Fête & nature', 'Party & nature'),
]
COLOR_EN = {'Soleil': 'Sun', 'Corail': 'Coral', 'Menthe': 'Mint', 'Violet': 'Violet', 'Rose': 'Rose', 'Citron': 'Lemon', 'Ciel': 'Sky',
            'Pomme': 'Apple', 'Lilas': 'Lilac', 'Sable': 'Sand', 'Cacao': 'Cocoa', 'Bonbon': 'Candy'}
TONE_EN = {'Jaune': 'Yellow', 'Clair': 'Light', 'Sable': 'Sand', 'Caramel': 'Caramel', 'Cacao': 'Cocoa', 'Ébène': 'Ebony'}

EASE = {'linear': (0, 0, 1, 1), 'ease': (0.25, 0.1, 0.25, 1), 'ease-in': (0.42, 0, 1, 1), 'ease-out': (0, 0, 0.58, 1),
        'ease-in-out': (0.42, 0, 0.58, 1)}


def r4(v):
    v = round(float(v), 3)
    return int(v) if v == int(v) else v


def color(s, mul=1.0):
    """'rgb(…)'/'rgba(…)'/'none' -> ARGB 32 bits (int non signé) ou None."""
    if s is None or s == 'none':
        return None
    m = re.match(r'rgba?\(([^)]*)\)', s)
    if not m:
        raise ValueError('couleur non gérée : ' + s)
    p = [float(x) for x in m.group(1).replace('/', ',').split(',')]
    a = (p[3] if len(p) > 3 else 1.0) * mul
    if a <= 0:
        return None
    return (round(a * 255) << 24) | (round(p[0]) << 16) | (round(p[1]) << 8) | round(p[2])


def timing(tf):
    tf = tf.strip()
    if tf in EASE:
        return [0] + list(EASE[tf])
    m = re.match(r'cubic-bezier\(([^)]*)\)', tf)
    if m:
        return [0] + [r4(x) for x in m.group(1).split(',')]
    m = re.match(r'steps\((\d+)(?:,\s*(\S+))?\)', tf)
    if m:
        pos = (m.group(2) or 'end').strip()
        return [1, int(m.group(1)), 1 if pos in ('start', 'jump-start') else 0]
    raise ValueError('courbe non gérée : ' + tf)


def seconds_ms(s):
    s = s.strip()
    return round(float(s[:-2])) if s.endswith('ms') else round(float(s[:-1]) * 1000)


def parse_transform(t):
    """Liste CSS -> [tx, ty, rot, sx, sy] (toutes les listes de la démo sont dans l'ordre T·R·S)."""
    v = [0.0, 0.0, 0.0, 1.0, 1.0]
    if not t or t == 'none':
        return v
    order = []
    for fn, args in re.findall(r'([a-zA-Z]+)\(([^)]*)\)', t):
        a = [float(re.sub(r'(px|deg)$', '', x.strip())) for x in args.split(',')]
        order.append(fn[0])
        if fn == 'translate':
            v[0] = a[0]; v[1] = a[1] if len(a) > 1 else 0.0
        elif fn == 'translateX': v[0] = a[0]
        elif fn == 'translateY': v[1] = a[0]
        elif fn == 'rotate': v[2] = a[0]
        elif fn == 'scale':
            v[3] = a[0]; v[4] = a[1] if len(a) > 1 else a[0]
        elif fn == 'scaleX': v[3] = a[0]
        elif fn == 'scaleY': v[4] = a[0]
        else: raise ValueError('fonction non gérée : ' + fn)
    # T avant R avant S ; R et S échangés seulement si l'échelle est uniforme (commutent alors).
    if 'r' in order and 's' in order and order.index('s') < order.index('r') and v[3] != v[4]:
        raise ValueError('ordre non canonique : ' + t)
    return v


def offsets(key):
    out = []
    for k in key.split(','):
        k = k.strip()
        out.append(0.0 if k == 'from' else 1.0 if k == 'to' else float(k[:-1]) / 100)
    return out


def tracks(kfs):
    tr, op, br = [], [], []
    for k in kfs:
        for o in offsets(k['key']):
            if k['transform']:
                tr.append([r4(o)] + [r4(x) for x in parse_transform(k['transform'])])
            if k['opacity'] is not None:
                op.append([r4(o), r4(k['opacity'])])
            if k['filter']:
                m = re.match(r'brightness\(([\d.]+)\)', k['filter'])
                if not m: raise ValueError('filtre non géré : ' + k['filter'])
                br.append([r4(o), r4(m.group(1))])
    key = lambda e: e[0]
    return sorted(tr, key=key), sorted(op, key=key), sorted(br, key=key)


def origin(spec, bbox):
    x, y, w, h = bbox
    parts = spec.split()
    if len(parts) == 1:
        parts.append('center')
    def one(p, start, size, is_x):
        kw = {'center': 0.5, 'left': 0.0, 'right': 1.0, 'top': 0.0, 'bottom': 1.0}
        if p in kw: return start + kw[p] * size
        if p.endswith('%'): return start + float(p[:-1]) / 100 * size
        if p.endswith('px'): return start + float(p[:-2])
        raise ValueError('origine non gérée : ' + spec)
    return r4(one(parts[0], x, w, True)), r4(one(parts[1], y, h, False))


# ---------- texte -> contours
_font = TTFont(FONT)
_gs = _font.getGlyphSet()
_cmap = _font.getBestCmap()
_upem = _font['head'].unitsPerEm


def text_path(t):
    k = t['size'] / _upem
    adv = sum(_gs[_cmap[ord(ch)]].width for ch in t['s']) * k
    x = t['x'] - (adv / 2 if t['anchor'] == 'middle' else adv if t['anchor'] == 'end' else 0)
    pen = SVGPathPen(_gs, ntos=lambda v: str(r4(v)))
    for ch in t['s']:
        g = _gs[_cmap[ord(ch)]]
        g.draw(TransformPen(pen, (k, 0, 0, -k, x, t['y'])))
        x += g.width * k
    return pen.getCommands()


# ---------- tables dédoublonnées
class Tables:
    def __init__(self):
        self.nodes, self.node_ix = [], {}
        self.paints, self.paint_ix = [], {}
        self.anims, self.anim_ix = [], {}

    def add(self, lst, ix, v):
        k = json.dumps(v, separators=(',', ':'))
        if k not in ix:
            ix[k] = len(lst); lst.append(v)
        return ix[k]

    def paint(self, p, opacity):
        cap = {'butt': 0, 'round': 1, 'square': 2}[p['cap']]
        join = {'miter': 0, 'round': 1, 'bevel': 2}[p['join']]
        v = [color(p['fill'], p['fillOpacity']), color(p['stroke'], p['strokeOpacity']), r4(p['sw']), cap, join,
             1 if p['fillRule'] == 'evenodd' else 0, r4(opacity), r4(p['miter'])]
        return self.add(self.paints, self.paint_ix, v)

    def anim(self, a, keyframes):
        kf = keyframes[a['name']]
        tr, op, br = tracks(kf)
        v = [a['name'][3:], seconds_ms(a['dur']), timing(a['tf']), tr, op, br]
        return self.add(self.anims, self.anim_ix, v)

    def node(self, n, keyframes):
        m = [r4(x) for x in n['m']] if n.get('m') else None
        if m == [1, 0, 0, 1, 0, 0]:
            m = None
        if n.get('unsupported') or n.get('leafAnim'):
            raise ValueError('élément non géré : ' + json.dumps(n)[:200])
        tag = n['tag']
        if tag in ('svg', 'g'):
            ch = [self.node(c, keyframes) for c in n['ch']]
            a = n.get('anim')
            if a:
                ox, oy = origin(a['origin'], a['bbox'])
                v = ['g', m, self.anim(a, keyframes), seconds_ms(a['delay']), ox, oy, r4(n['opacity']), ch]
            else:
                if m is None and n['opacity'] == 1 and len(ch) == 1:
                    return ch[0]  # groupe neutre
                v = ['g', m, -1, 0, 0, 0, r4(n['opacity']), ch]
            return self.add(self.nodes, self.node_ix, v)
        p = self.paint(n['paint'], n['opacity'])
        if tag == 'path': v = ['p', m, n['d'], p]
        elif tag == 'circle': v = ['c', m] + [r4(x) for x in n['g']] + [p]
        elif tag == 'ellipse': v = ['e', m] + [r4(x) for x in n['g']] + [p]
        elif tag == 'rect': v = ['r', m] + [r4(x) for x in n['g']] + [p]
        elif tag == 'text': v = ['p', m, text_path(n['text']), p]
        else: raise ValueError(tag)
        return self.add(self.nodes, self.node_ix, v)


def main():
    with sync_playwright() as pw:
        b = pw.chromium.launch()
        pg = b.new_page()
        pg.goto('file://' + DEMO)
        pg.wait_for_function('typeof TE2 !== "undefined" && typeof TE3 !== "undefined"')
        d = pg.evaluate(open(os.path.join(os.path.dirname(__file__), 'extract.js')).read(), legacy_combos())
        b.close()
    t = Tables()
    colors = [c[0] for c in d['colors']]
    tones = [c[0] for c in d['tones']]
    emojis, seen = [], set()
    for it in d['items']:
        fr, en = it['name'], EN[it['name']]
        if it['kind'] == 'f':
            code = it['code'] if it['orig'] else '%s~%d' % (it['code'], it['color'])
            if not it['orig']:
                fr += ' (%s)' % colors[it['color']]; en += ' (%s)' % COLOR_EN[colors[it['color']]]
        elif it['kind'] == 'g':
            code = it['code'] if it['tone'] == 0 else '%s~%d' % (it['code'], it['tone'])
            if it['tone']:
                fr += ' (%s)' % tones[it['tone']]; en += ' (%s)' % TONE_EN[tones[it['tone']]]
        else:
            code = it['code']
        if code in seen:
            raise ValueError('code en double : ' + code)
        seen.add(code)
        emojis.append([code, fr, en, it['cat'], t.node(it['tree'], d['keyframes'])])
    legacy = [t.node(n, d['keyframes']) for n in d['legacy']]
    assert len(emojis) == 1004, len(emojis)
    cat_keys = [c[0] for c in CATS]
    assert all(e[3] in cat_keys for e in emojis)
    quick = [q for q in d['quick'] if q in seen]
    assert len(quick) >= 12, d['quick']
    out = {'v': 1, 'quick': quick, 'source': 'pe/emoji (TE2, TE3) via tools/emoji/convert.py', 'cats': CATS, 'paints': t.paints,
           'anims': t.anims, 'nodes': t.nodes, 'emojis': emojis, 'legacy': legacy}
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, 'w') as f:
        json.dump(out, f, ensure_ascii=False, separators=(',', ':'))
    print('emojis', len(emojis), 'noeuds', len(t.nodes), 'peintures', len(t.paints), 'animations', len(t.anims),
          'octets', os.path.getsize(OUT))


if __name__ == '__main__':
    main()
