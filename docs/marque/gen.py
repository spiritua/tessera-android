"""Génère toute la marque Luciole depuis geom.py : géométrie partagée (JS), SVG, VectorDrawables Android,
constantes Kotlin. Repère commun : viewport d'icône adaptative 108 x 108."""
import math, json, pathlib
from geom import logo, sample, min_circle, P

OUT = pathlib.Path(__file__).parent / "out"; OUT.mkdir(exist_ok=True)
RES = pathlib.Path(__file__).resolve().parents[2] / "app/src/main/res"  # docs/marque/ → racine du dépôt

p0, tip0 = logo()
cx, cy, r = min_circle(sample(p0))
SAFE = 32.0                       # rayon utile (zone de sécurité 33 dp)
STROKE_L = 4.0                    # épaisseur du trait, unités logo
FLY_L = 21.0                      # longueur de la luciole, unités logo
LIFT_DEG = 58.0
k = SAFE / (r + STROKE_L / 2 + 0.6)
f = lambda x, y: (54 + (x - cx) * k, 54 + (y - cy) * k)
p = p0.tf(f); p.nA, p.nCurl = p0.nA, p0.nCurl
STROKE = round(STROKE_L * k, 3)
FLY = round(FLY_L * k, 3)

def sub(path, a, b, move_from):
    q = P(); q.M(*move_from)
    for c, pts in path.cmds[a:b]: q.cmds.append((c, pts))
    return q
def end_of(path, i):
    return path.cmds[i - 1][1][-1]

D = p.d(3)
A = sub(p, 1, p.nA, p.cmds[0][1][0])
A.cmds = [p.cmds[0]] + p.cmds[1:p.nA]
B = P(); B.cmds = [('M', [end_of(p, p.nA)])] + p.cmds[p.nA:]
CURL0 = end_of(p, p.nA); CURL1 = end_of(p, p.nCurl)

# pose finale : tangente analytique de la dernière Bézier
c2, e = p.cmds[-1][1][1], p.cmds[-1][1][2]
ang = math.atan2(e[1] - c2[1], e[0] - c2[0])
LIFT = math.radians(LIFT_DEG)    # au repos, la luciole s'écarte du trait (envol), lanterne sur l'extrémité
def fly_pose(ex, ey, a, s, lift):
    b = a - lift; c, n = math.cos(b), math.sin(b)
    return ex + c * s * 0.30, ey + n * s * 0.30, b
FX, FY, angf = fly_pose(e[0], e[1], ang, FLY, LIFT)
ANG = math.degrees(angf)

geo = dict(d=D, dA=A.d(3), dB=B.d(3), curl0=CURL0, curl1=CURL1, stroke=STROKE, fly=FLY, end=e, ang=ang,
           fx=FX, fy=FY, lift=LIFT, angf=angf, tip=f(*tip0), k=k)
(OUT / "geom.js").write_text("window.G = " + json.dumps(geo) + ";\n")
print(json.dumps({kk: v for kk, v in geo.items() if kk not in ('d', 'dA', 'dB')}, indent=0))

# ---------------------------------------------------------------- luciole (repère local, s = 1)
LX = -0.34
WING = "M0.56,0 A0.29,0.095 0 1,1 -0.02,0 A0.29,0.095 0 1,1 0.56,0 Z"     # ellipse centre (0.27,0)
LANTERN = "M-0.12,0 A0.22,0.125 0 1,1 -0.56,0 A0.22,0.125 0 1,1 -0.12,0 Z"
def elytron(sg):
    return (f"M0.13,{sg*0.006:.3f} C0.13,{sg*0.17:.3f} -0.12,{sg*0.19:.3f} -0.33,{sg*0.075:.3f} "
            f"C-0.26,{sg*0.025:.3f} -0.06,{sg*0.004:.3f} 0.13,{sg*0.006:.3f} Z")
PRONOTUM = "M0.12,-0.12 C0.26,-0.12 0.32,-0.06 0.32,0 C0.32,0.06 0.26,0.12 0.12,0.12 Z"
def gloss(sg): return f"M0.07,{sg*0.09:.3f} Q-0.08,{sg*0.13:.3f} -0.22,{sg*0.1:.3f}"
def antenna(sg): return f"M0.31,{sg*0.03:.3f} Q0.42,{sg*0.05:.3f} 0.50,{sg*0.14:.3f}"
HALO_R = 1.0
WING_ROT = math.degrees(2.45)

# ---------------------------------------------------------------- SVG
def svg_firefly(theme, mono=None):
    dark = theme == 'dark'
    g = [f'<g transform="translate({FX:.3f} {FY:.3f}) rotate({ANG:.3f}) scale({FLY:.3f})">']
    if not mono:
        g.append(f'<circle cx="{LX}" cy="0" r="{HALO_R}" fill="url(#halo)"/>')
    for sg in ((-1, 1) if not mono else ()):
        g.append(f'<g transform="translate(0.06 {sg*0.05}) rotate({sg*WING_ROT:.2f})">')
        if mono: g.append(f'<path d="{WING}" fill="{mono}" fill-opacity="0.45"/>')
        else: g.append(f'<path d="{WING}" fill="{"#E1F5EE" if dark else "#284640"}" fill-opacity="{0.2 if dark else 0.14}" '
                       f'stroke="{"#F0FFFA" if dark else "#19322A"}" stroke-opacity="{0.5 if dark else 0.35}" stroke-width="0.018"/>')
        g.append('</g>')
    g.append(f'<path d="{LANTERN}" fill="{mono or "url(#lantern)"}"/>')
    ink = mono or ('#1E2724' if dark else '#1A2421')
    for sg in (-1, 1): g.append(f'<path d="{elytron(sg)}" fill="{ink}"/>')
    if mono:
        g.append(f'<path d="{PRONOTUM}" fill="{ink}"/>')
        for sg in (-1, 1): g.append(f'<path d="{antenna(sg)}" fill="none" stroke="{ink}" stroke-width="0.04" stroke-linecap="round"/>')
    else:
        g.append(f'<path d="{PRONOTUM}" fill="{ink}" stroke="#D8BE7A" stroke-width="0.03" stroke-linejoin="round"/>')
        for sg in (-1, 1): g.append(f'<path d="{gloss(sg)}" fill="none" stroke="#FFFFFF" stroke-opacity="0.38" stroke-width="0.02" stroke-linecap="round"/>')
        for sg in (-1, 1): g.append(f'<path d="{antenna(sg)}" fill="none" stroke="{ink}" stroke-width="0.022" stroke-linecap="round"/>')
    g.append('</g>')
    return "\n".join(g)

_pts = sample(p)
_x0, _x1 = min(x for x, _ in _pts), max(x for x, _ in _pts); _y0, _y1 = min(y for _, y in _pts), max(y for _, y in _pts)
_side = max(_x1 - _x0, _y1 - _y0) * 1.22
VB = (round((_x0 + _x1) / 2 - _side / 2, 2), round((_y0 + _y1) / 2 - _side / 2, 2), round(_side, 2), round(_side, 2))
print("viewBox", VB)
def svg_logo(theme):
    dark, mono = theme == 'dark', theme == 'mono'
    jade, warm = ('#2ED3A0', '#D2F27A') if dark else ('#11896A', '#11896A')
    if mono: jade = warm = '#F3F5F4'
    bg = {'dark': '#0A0C0B', 'light': '#F4F6F5', 'mono': None}[theme]
    parts = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{VB[0]} {VB[1]} {VB[2]} {VB[3]}" width="1024" height="1024" role="img" aria-label="Luciole">',
             '<defs>',
             f'<linearGradient id="curl" gradientUnits="userSpaceOnUse" x1="{CURL0[0]:.2f}" y1="{CURL0[1]:.2f}" x2="{CURL1[0]:.2f}" y2="{CURL1[1]:.2f}"><stop offset="0" stop-color="{jade}"/><stop offset="1" stop-color="{warm}"/></linearGradient>',
             '<radialGradient id="halo"><stop offset="0" stop-color="#F0FFAA" stop-opacity="0.62"/><stop offset="0.3" stop-color="#D6F56E" stop-opacity="0.31"/><stop offset="1" stop-color="#D6F56E" stop-opacity="0"/></radialGradient>',
             '<linearGradient id="lantern" x1="0" y1="0" x2="1" y2="0"><stop offset="0" stop-color="#FCFFE4"/><stop offset="0.55" stop-color="#E2F97A"/><stop offset="1" stop-color="#A9DE5E"/></linearGradient>',
             f'<filter id="glow" x="-20%" y="-20%" width="140%" height="140%"><feGaussianBlur stdDeviation="{STROKE*0.75:.2f}"/></filter>',
             '</defs>']
    if bg:
        parts.append(f'<rect x="{VB[0]}" y="{VB[1]}" width="{VB[2]}" height="{VB[3]}" fill="{bg}"/>')
    sw = f'stroke-width="{STROKE}" stroke-linecap="round" stroke-linejoin="round" fill="none"'
    if dark:
        parts.append(f'<g filter="url(#glow)" opacity="0.85"><path d="{A.d(3)}" stroke="{jade}" {sw.replace(str(STROKE), str(round(STROKE*1.6,3)))}/>'
                     f'<path d="{B.d(3)}" stroke="url(#curl)" {sw.replace(str(STROKE), str(round(STROKE*1.6,3)))}/></g>')
    parts.append(f'<path d="{A.d(3)}" stroke="{jade}" {sw}/>')
    parts.append(f'<path d="{B.d(3)}" stroke="url(#curl)" {sw}/>')
    parts.append(svg_firefly('dark' if dark else 'light', mono='#F3F5F4' if mono else None))
    parts.append('</svg>')
    return "\n".join(parts)

for t, name in (('dark', 'logo-sombre.svg'), ('light', 'logo-clair.svg'), ('mono', 'logo-monochrome.svg')):
    (OUT / name).write_text(svg_logo(t))

# ---------------------------------------------------------------- Android
def hexa(rgb, a=1.0):
    return f"#{round(a*255):02X}{rgb.lstrip('#').upper()}"

def vd_path(d, **kw):
    attrs = "".join(f'\n        android:{kk}="{v}"' for kk, v in kw.items())
    return f'    <path{attrs}\n        android:pathData="{d}" />'

def vd_grad_stroke(d, width, c0, c1, a=1.0):
    return (f'    <path\n        android:strokeWidth="{width}"\n        android:strokeLineCap="round"\n        android:strokeLineJoin="round"\n'
            f'        android:pathData="{d}">\n        <aapt:attr name="android:strokeColor">\n'
            f'            <gradient android:type="linear" android:startX="{CURL0[0]:.2f}" android:startY="{CURL0[1]:.2f}" android:endX="{CURL1[0]:.2f}" android:endY="{CURL1[1]:.2f}">\n'
            f'                <item android:offset="0" android:color="{hexa(c0, a)}" />\n                <item android:offset="1" android:color="{hexa(c1, a)}" />\n'
            f'            </gradient>\n        </aapt:attr>\n    </path>')

def vd_firefly(mono=False):
    out = [f'    <!-- Luciole : lanterne au bout du trait (repère local, longueur 1). -->',
           f'    <group android:translateX="{FX:.3f}" android:translateY="{FY:.3f}" android:rotation="{ANG:.3f}" android:scaleX="{FLY}" android:scaleY="{FLY}">']
    ind = "    "
    def P_(d, **kw): out.append("\n".join(ind + l for l in vd_path(d, **kw).split("\n")))
    if not mono:
        out.append(f'''        <path android:pathData="M{LX - HALO_R},0 A{HALO_R},{HALO_R} 0 1,1 {LX + HALO_R},0 A{HALO_R},{HALO_R} 0 1,1 {LX - HALO_R},0 Z">
            <aapt:attr name="android:fillColor">
                <gradient android:type="radial" android:centerX="{LX}" android:centerY="0" android:gradientRadius="{HALO_R}">
                    <item android:offset="0" android:color="#9EF0FFAA" />
                    <item android:offset="0.3" android:color="#4FD6F56E" />
                    <item android:offset="1" android:color="#00D6F56E" />
                </gradient>
            </aapt:attr>
        </path>''')
    for sg in ((-1, 1) if not mono else ()):
        out.append(f'        <group android:translateX="0.06" android:translateY="{sg*0.05}" android:rotation="{sg*WING_ROT:.2f}">')
        if mono: out.append(f'            <path android:fillColor="#73FFFFFF" android:pathData="{WING}" />')
        else: out.append(f'            <path android:fillColor="#33E1F5EE" android:strokeColor="#80F0FFFA" android:strokeWidth="0.018" android:pathData="{WING}" />')
        out.append('        </group>')
    if mono: out.append(f'        <path android:fillColor="#FFFFFFFF" android:pathData="{LANTERN}" />')
    else: out.append(f'''        <path android:pathData="{LANTERN}">
            <aapt:attr name="android:fillColor">
                <gradient android:type="linear" android:startX="-0.56" android:startY="0" android:endX="-0.12" android:endY="0">
                    <item android:offset="0" android:color="#FFFCFFE4" />
                    <item android:offset="0.55" android:color="#FFE2F97A" />
                    <item android:offset="1" android:color="#FFA9DE5E" />
                </gradient>
            </aapt:attr>
        </path>''')
    ink = "#FFFFFFFF" if mono else "#FF1E2724"
    for sg in (-1, 1): out.append(f'        <path android:fillColor="{ink}" android:pathData="{elytron(sg)}" />')
    if mono:
        out.append(f'        <path android:fillColor="{ink}" android:pathData="{PRONOTUM}" />')
        for sg in (-1, 1): out.append(f'        <path android:strokeColor="{ink}" android:strokeWidth="0.04" android:strokeLineCap="round" android:pathData="{antenna(sg)}" />')
    else:
        out.append(f'        <path android:fillColor="{ink}" android:strokeColor="#FFD8BE7A" android:strokeWidth="0.03" android:strokeLineJoin="round" android:pathData="{PRONOTUM}" />')
        for sg in (-1, 1): out.append(f'        <path android:strokeColor="#61FFFFFF" android:strokeWidth="0.02" android:strokeLineCap="round" android:pathData="{gloss(sg)}" />')
        for sg in (-1, 1): out.append(f'        <path android:strokeColor="{ink}" android:strokeWidth="0.022" android:strokeLineCap="round" android:pathData="{antenna(sg)}" />')
    out.append('    </group>')
    return "\n".join(out)

HEAD = ('<?xml version="1.0" encoding="utf-8"?>\n{c}\n<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        '    xmlns:aapt="http://schemas.android.com/aapt"\n    android:width="108dp"\n    android:height="108dp"\n'
        '    android:viewportWidth="108"\n    android:viewportHeight="108">\n')
GEN = "<!-- Généré par docs/marque/gen.py (voir docs/MARQUE.md) : ne pas modifier à la main. -->"

def fg():
    sw = dict(strokeLineCap="round", strokeLineJoin="round")
    body = [
        '    <!-- Halo de la traînée (2 passes larges et transparentes : pas de flou dans un VectorDrawable). -->',
        vd_path(A.d(3), strokeColor=hexa('#2ED3A0', 0.10), strokeWidth=round(STROKE * 2.8, 3), **sw),
        vd_grad_stroke(B.d(3), round(STROKE * 2.8, 3), '#2ED3A0', '#D2F27A', 0.10),
        vd_path(A.d(3), strokeColor=hexa('#2ED3A0', 0.18), strokeWidth=round(STROKE * 1.8, 3), **sw),
        vd_grad_stroke(B.d(3), round(STROKE * 1.8, 3), '#2ED3A0', '#D2F27A', 0.18),
        '    <!-- Trait : queue + bulle (jade), puis enroulement + combiné (jade → vert luciole). -->',
        vd_path(A.d(3), strokeColor="#FF2ED3A0", strokeWidth=STROKE, **sw),
        vd_grad_stroke(B.d(3), STROKE, '#2ED3A0', '#D2F27A'),
        vd_firefly(),
    ]
    return HEAD.format(c=GEN + "\n<!-- Logo Luciole : la traînée d'une luciole dessine une bulle puis un combiné, d'un seul trait. -->") + "\n".join(body) + "\n</vector>\n"

def mono():
    sw = dict(strokeLineCap="round", strokeLineJoin="round")
    body = [vd_path(p.d(3), strokeColor="#FFFFFFFF", strokeWidth=STROKE, **sw), vd_firefly(mono=True)]
    return HEAD.format(c=GEN + "\n<!-- Icône thématique (Android 13+) : seule l'opacité compte, le système teinte. -->") + "\n".join(body) + "\n</vector>\n"

def bg():
    return HEAD.format(c=GEN + "\n<!-- Fond de l'icône : noir presque neutre, lueur jade en haut, or ancien en bas (verre plat). -->") + '''    <path
        android:fillColor="#FF0A0C0B"
        android:pathData="M0,0h108v108h-108z" />
    <path android:pathData="M0,0h108v108h-108z">
        <aapt:attr name="android:fillColor">
            <gradient android:type="radial" android:centerX="54" android:centerY="-6" android:gradientRadius="88">
                <item android:offset="0" android:color="#2E2ED3A0" />
                <item android:offset="1" android:color="#002ED3A0" />
            </gradient>
        </aapt:attr>
    </path>
    <path android:pathData="M0,0h108v108h-108z">
        <aapt:attr name="android:fillColor">
            <gradient android:type="radial" android:centerX="54" android:centerY="116" android:gradientRadius="80">
                <item android:offset="0" android:color="#1CD8BE7A" />
                <item android:offset="1" android:color="#00D8BE7A" />
            </gradient>
        </aapt:attr>
    </path>
    <path android:pathData="M0,0h108v54h-108z">
        <aapt:attr name="android:fillColor">
            <gradient android:type="linear" android:startX="0" android:startY="0" android:endX="40" android:endY="54">
                <item android:offset="0" android:color="#0EFFFFFF" />
                <item android:offset="1" android:color="#00FFFFFF" />
            </gradient>
        </aapt:attr>
    </path>
</vector>
'''

if RES.exists():
    (RES / "drawable/ic_launcher_foreground.xml").write_text(fg())
    (RES / "drawable/ic_launcher_monochrome.xml").write_text(mono())
    (RES / "drawable/ic_launcher_background.xml").write_text(bg())

# ---------------------------------------------------------------- Kotlin : constantes de géométrie
def plen(path):
    pts = sample(path, 400); return sum(math.hypot(pts[i+1][0]-pts[i][0], pts[i+1][1]-pts[i][1]) for i in range(len(pts)-1))
_curl = P(); _curl.cmds = [('M', [CURL0]), p.cmds[p.nA]]
LEN, LEN_A, LEN_C = plen(p), plen(A), plen(_curl)
W0, W1 = LEN_A / LEN, (LEN_A + LEN_C) / LEN
KT = RES.parent / "java/com/spiritua/tessera/ui/components/LucioleMark.kt"
if KT.exists():
    src = KT.read_text()
    i0 = src.index("    // ===== généré"); i1 = src.index("    // ===== fin du bloc généré =====")
    block = (f'    // ===== généré par la chaîne de marque (docs/marque/gen.py) : ne pas modifier à la main =====\n'
             f'    const val PATH = "{D}"\n'
             f'    /** Épaisseur du trait (unités du viewport 108). */\n    const val STROKE = {STROKE}f\n'
             f'    /** Longueur du corps de la luciole. */\n    const val FLY = {FLY}f\n'
             f'    /** Tangente au bout du trait (radians) et écart de la luciole au repos (envol). */\n'
             f'    const val END_ANGLE = {ang:.7f}f\n    const val LIFT = {LIFT:.7f}f\n'
             f'    /** Fractions de longueur : début et fin de l\'enroulement (passage du jade au vert luciole). */\n'
             f'    const val W0 = {W0:.5f}f\n    const val W1 = {W1:.5f}f\n')
    KT.write_text(src[:i0] + block + src[i1:])
print("W0 W1", round(W0, 5), round(W1, 5))

# ---------------------------------------------------------------- SVG miroir de l'icône adaptative (aperçus)
def svg_icon(monochrome=False):
    jade, warm = '#2ED3A0', '#D2F27A'
    sw = 'stroke-linecap="round" stroke-linejoin="round" fill="none"'
    defs = (f'<defs><linearGradient id="curl" gradientUnits="userSpaceOnUse" x1="{CURL0[0]:.2f}" y1="{CURL0[1]:.2f}" x2="{CURL1[0]:.2f}" y2="{CURL1[1]:.2f}"><stop offset="0" stop-color="{jade}"/><stop offset="1" stop-color="{warm}"/></linearGradient>'
            '<radialGradient id="halo"><stop offset="0" stop-color="#F0FFAA" stop-opacity="0.62"/><stop offset="0.3" stop-color="#D6F56E" stop-opacity="0.31"/><stop offset="1" stop-color="#D6F56E" stop-opacity="0"/></radialGradient>'
            '<linearGradient id="lantern" x1="0" y1="0" x2="1" y2="0"><stop offset="0" stop-color="#FCFFE4"/><stop offset="0.55" stop-color="#E2F97A"/><stop offset="1" stop-color="#A9DE5E"/></linearGradient>'
            '<radialGradient id="bgj" gradientUnits="userSpaceOnUse" cx="54" cy="-6" r="88"><stop offset="0" stop-color="#2ED3A0" stop-opacity="0.18"/><stop offset="1" stop-color="#2ED3A0" stop-opacity="0"/></radialGradient>'
            '<radialGradient id="bgo" gradientUnits="userSpaceOnUse" cx="54" cy="116" r="80"><stop offset="0" stop-color="#D8BE7A" stop-opacity="0.11"/><stop offset="1" stop-color="#D8BE7A" stop-opacity="0"/></radialGradient>'
            '<linearGradient id="bgs" gradientUnits="userSpaceOnUse" x1="0" y1="0" x2="40" y2="54"><stop offset="0" stop-color="#FFFFFF" stop-opacity="0.055"/><stop offset="1" stop-color="#FFFFFF" stop-opacity="0"/></linearGradient></defs>')
    out = ['<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" width="432" height="432">', defs]
    if monochrome:
        out.append(f'<path d="{p.d(3)}" stroke="#FFFFFF" stroke-width="{STROKE}" {sw}/>')
        out.append(svg_firefly('dark', mono='#FFFFFF'))
    else:
        out += ['<rect width="108" height="108" fill="#0A0C0B"/>', '<rect width="108" height="108" fill="url(#bgj)"/>',
                '<rect width="108" height="108" fill="url(#bgo)"/>', '<rect width="108" height="54" fill="url(#bgs)"/>']
        for w, a in ((2.8, 0.10), (1.8, 0.18)):
            out.append(f'<path d="{A.d(3)}" stroke="{jade}" stroke-opacity="{a}" stroke-width="{STROKE*w:.3f}" {sw}/>')
            out.append(f'<path d="{B.d(3)}" stroke="url(#curl)" stroke-opacity="{a}" stroke-width="{STROKE*w:.3f}" {sw}/>')
        out.append(f'<path d="{A.d(3)}" stroke="{jade}" stroke-width="{STROKE}" {sw}/>')
        out.append(f'<path d="{B.d(3)}" stroke="url(#curl)" stroke-width="{STROKE}" {sw}/>')
        out.append(svg_firefly('dark'))
    out.append('</svg>')
    return "\n".join(out)
(OUT / "icone-108.svg").write_text(svg_icon())
(OUT / "icone-monochrome-108.svg").write_text(svg_icon(True))
