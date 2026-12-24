"""Marque Luzelle v2 — génère depuis geom.py : géométrie partagée (out/geom.js), logos SVG (sombre, clair,
monochrome), icône adaptative et logo du splash (VectorDrawables), constante PATH de LucioleMark.kt.
Repère commun : viewport d'icône adaptative 108 x 108. Les formules (pas, plume, éclats) sont celles de
luciole.js (L.U, L.calli, L.pulseAt) : le trait statique est le même que la fin de l'animation."""
import math, json, pathlib
from geom import logo, sample, min_circle, P

OUT = pathlib.Path(__file__).parent / "out"; OUT.mkdir(exist_ok=True)
RES = pathlib.Path(__file__).resolve().parents[2] / "app/src/main/res"

# ---------------------------------------------------------------- géométrie (inchangée depuis v1)
p0, tip0 = logo()
cx, cy, r = min_circle(sample(p0))
SAFE, STROKE_L = 32.0, 4.0
k = SAFE / (r + STROKE_L / 2 + 0.6)
f = lambda x, y: (54 + (x - cx) * k, 54 + (y - cy) * k)
p = p0.tf(f)
D = p.d(3)
(OUT / "geom.js").write_text("window.G = " + json.dumps(dict(d=D)) + ";\n")

# ---------------------------------------------------------------- constantes partagées avec luciole.js
DS, W_THIN, W_THICK, NIB, PER, DUTY = 0.35, 0.30, 1.22, -0.62, 13.5, 0.60
LOW_LOGO, FLY, LANT, REST_TURN = 0.56, 6.2, -0.52, -0.30
GOLD, CORE, HOT, INK, INK_LIGHT = "#D9C38A", "#D0EC68", "#FFFBE6", "#0C0E14", "#1C2824"
NIGHT0, NIGHT1, PAPER = "#080B12", "#030407", "#F6F3EC"

def pulse_at(s):
    ph = s / PER + 0.16 * math.sin(s / 13.7 + 1.3) + 0.08 * math.sin(s / 5.3 + 0.4)
    fr = ph - math.floor(ph)
    return 0.0 if fr > DUTY else math.sin(math.pi * fr / DUTY) ** 0.6
def calli(a): return W_THIN + (W_THICK - W_THIN) * abs(math.sin(a - NIB))

# échantillonnage à pas constant (≈ PathMeasure / getPointAtLength)
fine = sample(p, 300)
cum = [0.0]
for i in range(1, len(fine)): cum.append(cum[-1] + math.hypot(fine[i][0] - fine[i - 1][0], fine[i][1] - fine[i - 1][1]))
LEN = cum[-1]; N = math.ceil(LEN / DS) + 1; ds = LEN / (N - 1)
PX, PY = [], []
j = 0
for i in range(N):
    s = i * ds
    while j < len(cum) - 2 and cum[j + 1] < s: j += 1
    t = 0 if cum[j + 1] == cum[j] else (s - cum[j]) / (cum[j + 1] - cum[j])
    PX.append(fine[j][0] + (fine[j + 1][0] - fine[j][0]) * t); PY.append(fine[j][1] + (fine[j + 1][1] - fine[j][1]) * t)
ANG = [math.atan2(PY[min(N - 1, i + 1)] - PY[max(0, i - 1)], PX[min(N - 1, i + 1)] - PX[max(0, i - 1)]) for i in range(N)]
PUL = [pulse_at(i * ds) for i in range(N)]
WID = [calli(ANG[i]) * (0.80 + 0.20 * PUL[i]) for i in range(N)]
END = (PX[-1], PY[-1]); END_ANG = ANG[-1]
print(f"longueur {LEN:.1f}, {N} échantillons, fin {END[0]:.2f},{END[1]:.2f} angle {math.degrees(END_ANG):.1f}°")

def ribbon(i0, i1, wf, cap=True):
    """Contour fermé d'un ruban d'épaisseur variable entre les échantillons i0..i1 (bouts ronds)."""
    if i1 <= i0: return ""
    L_, R_ = [], []
    idx = list(range(i0, i1 + 1, 2)); idx[-1:] = [] if idx[-1] == i1 else []; idx.append(i1)
    for i in idx:
        w = wf(i) / 2; nx, ny = -math.sin(ANG[i]), math.cos(ANG[i])
        L_.append((PX[i] + nx * w, PY[i] + ny * w)); R_.append((PX[i] - nx * w, PY[i] - ny * w))
    pts = L_ + R_[::-1]
    d = "M" + " L".join(f"{x:.2f},{y:.2f}" for x, y in L_)
    w1 = wf(i1) / 2; w0 = wf(i0) / 2
    d += f" A{w1:.2f},{w1:.2f} 0 0,1 {R_[-1][0]:.2f},{R_[-1][1]:.2f}" if cap else f" L{R_[-1][0]:.2f},{R_[-1][1]:.2f}"
    d += " L" + " L".join(f"{x:.2f},{y:.2f}" for x, y in R_[::-1][1:])
    d += f" A{w0:.2f},{w0:.2f} 0 0,1 {L_[0][0]:.2f},{L_[0][1]:.2f} Z" if cap else " Z"
    return d

def runs(th):
    """Plages d'échantillons où l'éclat dépasse th."""
    out, a = [], None
    for i in range(N):
        if PUL[i] > th and a is None: a = i
        if (PUL[i] <= th or i == N - 1) and a is not None: out.append((a, i)); a = None
    return out
def mix(c1, c2, t):
    a = [int(c1[i:i + 2], 16) for i in (1, 3, 5)]; b = [int(c2[i:i + 2], 16) for i in (1, 3, 5)]
    return "#" + "".join(f"{round(x + (y - x) * t):02X}" for x, y in zip(a, b))

def trail_layers(scale=1.0, base_mix=0.62, theme="dark"):
    """Couches du trait statique : [(d, couleur, opacité)], du fond vers le haut."""
    wf = lambda i: WID[i] * scale
    ink = {"dark": CORE, "light": INK_LIGHT, "mono": "#FFFFFF"}[theme]
    bgc = {"dark": "#070A0F", "light": PAPER, "mono": None}[theme]
    full = ribbon(0, N - 1, wf)
    if theme in ("mono", "light"): return [(full, ink, 1.0)]   # plume d'encre : seuls les pleins et déliés
    L_ = [(full, mix(bgc, ink, base_mix), 1.0)]
    for th in (0.12, 0.3, 0.5, 0.7, 0.88):                     # éclats : paliers fins, sans bouts ronds
        for a, b in runs(th): L_.append((ribbon(a, b, wf, cap=False), mix(bgc, ink, base_mix + (1 - base_mix) * (th + 0.12)), 1.0))
    for th, k_ in ((0.45, 0.45), (0.7, 0.85)):
        for a, b in runs(th): L_.append((ribbon(a, b, lambda i: WID[i] * scale * 0.40, cap=False), mix(CORE, HOT, k_), 1.0))
    return L_

# ---------------------------------------------------------------- la luciole posée (repère local, longueur 1)
def ell(cx_, cy_, rx, ry):
    return f"M{cx_ - rx:.3f},{cy_:.3f} A{rx:.3f},{ry:.3f} 0 1,1 {cx_ + rx:.3f},{cy_:.3f} A{rx:.3f},{ry:.3f} 0 1,1 {cx_ - rx:.3f},{cy_:.3f} Z"
ELYTRON = "M0,0 C-0.06,0.13 -0.42,0.15 -0.60,0.05 C-0.62,0.02 -0.60,0 -0.58,-0.005 L0,-0.005 Z"
PRONO = "M0.10,-0.145 C0.25,-0.16 0.40,-0.10 0.40,0 C0.40,0.10 0.25,0.16 0.10,0.145 Q0.085,0 0.10,-0.145 Z"
PRONO_EDGE = "M0.10,-0.145 C0.25,-0.16 0.40,-0.10 0.40,0 C0.40,0.10 0.25,0.16 0.10,0.145"
SPOT = "M0.11,-0.10 C0.22,-0.115 0.335,-0.06 0.34,0 C0.335,0.06 0.22,0.115 0.11,0.10 Z"
def antenna(sg): return f"M0.39,{sg*0.035:.3f} C0.50,{sg*0.05:.3f} 0.58,{sg*0.11:.3f} 0.66,{sg*0.22:.3f}"
def legs():
    out = []
    for sg in (-1, 1):
        for bx, a1, a2, l1, l2 in ((0.10, 0.9, 0.3, 0.10, 0.08), (0.0, 1.45, -0.2, 0.11, 0.09), (-0.08, 2.0, -0.5, 0.12, 0.11)):
            k1 = sg * a1; kx, ky = bx + math.cos(k1) * l1, math.sin(k1) * l1; k2 = k1 + sg * a2
            out.append(f"M{bx:.3f},{sg*0.05:.3f} L{kx:.3f},{ky:.3f} L{kx + math.cos(k2)*l2:.3f},{ky + math.sin(k2)*l2:.3f}")
    return " ".join(out)
REST_A = END_ANG + REST_TURN
BX, BY = END[0] - math.cos(REST_A) * LANT * FLY, END[1] - math.sin(REST_A) * LANT * FLY

def fly_parts(theme):
    """Éléments de la luciole posée : liste de dict (d, fill/stroke, width, alpha, group=transform optionnel)."""
    mono = theme == "mono"; light = theme == "light"
    ink = "#FFFFFF" if mono else (INK_LIGHT if light else INK)
    parts = []
    if not mono: parts.append(dict(kind="glow", d=ell(LANT, 0, 0.82, 0.82), cx=LANT, r=0.82))
    parts.append(dict(d=legs(), stroke=ink, w=0.016))
    parts.append(dict(d=ell(-0.24, 0, 0.36, 0.105), fill=ink))
    parts.append(dict(kind="lantern" if not mono else None, d=ell(LANT, 0, 0.12, 0.092), fill=ink if mono else "#E9F5A6"))
    for sg in (-1, 1):
        g = dict(tx=0.11, ty=sg * 0.012, rot=math.degrees(sg * 0.015), sy=sg)
        parts.append(dict(d=ELYTRON, fill=ink if mono else ("#22302B" if light else "#121424"), group=g))
        if not mono: parts.append(dict(d=ELYTRON, stroke=GOLD, w=0.008, alpha=0.85, group=g))
    if mono: parts.append(dict(d=PRONO, fill=ink))
    else:
        parts.append(dict(d=PRONO, fill="#967C48" if light else "#967F56", alpha=0.85 if light else 0.55))
        parts.append(dict(d=SPOT, fill=ink))
        parts.append(dict(d=PRONO_EDGE, stroke=GOLD, w=0.009, alpha=0.9))
    for sg in (-1, 1): parts.append(dict(d=antenna(sg), stroke=ink if (mono or light) else GOLD, w=0.013, alpha=1 if (mono or light) else 0.55))
    return parts

# ---------------------------------------------------------------- SVG
def svg_fly(theme):
    out = [f'<g transform="translate({BX:.3f} {BY:.3f}) rotate({math.degrees(REST_A):.3f}) scale({FLY})">']
    for q in fly_parts(theme):
        if q.get("kind") == "glow":
            out.append(f'<circle cx="{LANT}" cy="0" r="0.82" fill="url(#lglow)"/>'); continue
        attrs = f'd="{q["d"]}"'
        if "fill" in q: attrs += f' fill="{"url(#lant)" if q.get("kind") == "lantern" else q["fill"]}"'
        else: attrs += f' fill="none" stroke="{q["stroke"]}" stroke-width="{q["w"]}" stroke-linecap="round" stroke-linejoin="round"'
        if q.get("alpha", 1) < 1: attrs += f' opacity="{q["alpha"]}"'
        if "group" in q:
            g = q["group"]; out.append(f'<g transform="translate({g["tx"]} {g["ty"]:.3f}) rotate({g["rot"]:.3f}) scale(1 {g["sy"]})"><path {attrs}/></g>')
        else: out.append(f'<path {attrs}/>')
    out.append("</g>")
    return "\n".join(out)

_x0, _x1, _y0, _y1 = min(PX), max(PX), min(PY), max(PY)
_side = max(_x1 - _x0, _y1 - _y0) * 1.24
VB = (round((_x0 + _x1) / 2 - _side / 2, 2), round((_y0 + _y1) / 2 - _side / 2, 2), round(_side, 2), round(_side, 2))
DEFS = ('<radialGradient id="lglow"><stop offset="0" stop-color="#FFFBE6" stop-opacity="0.62"/><stop offset="0.25" stop-color="#E0F296" stop-opacity="0.28"/>'
        '<stop offset="1" stop-color="#96CC5C" stop-opacity="0"/></radialGradient>'
        '<linearGradient id="lant" x1="0" y1="0" x2="1" y2="0"><stop offset="0" stop-color="#FFFBE6"/><stop offset="0.6" stop-color="#D0EC68"/><stop offset="1" stop-color="#96BE50"/></linearGradient>')
def svg_logo(theme):
    bg = {"dark": None, "light": PAPER, "mono": None}[theme]
    o = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{VB[0]} {VB[1]} {VB[2]} {VB[3]}" width="1024" height="1024" role="img" aria-label="Luzelle">',
         f'<defs>{DEFS}<linearGradient id="night" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="{NIGHT0}"/><stop offset="1" stop-color="{NIGHT1}"/></linearGradient>'
         f'<filter id="halo" x="-20%" y="-20%" width="140%" height="140%"><feGaussianBlur stdDeviation="1.6"/></filter></defs>']
    if theme == "dark": o.append(f'<rect x="{VB[0]}" y="{VB[1]}" width="{VB[2]}" height="{VB[3]}" fill="url(#night)"/>')
    if bg: o.append(f'<rect x="{VB[0]}" y="{VB[1]}" width="{VB[2]}" height="{VB[3]}" fill="{bg}"/>')
    if theme == "dark":
        o.append(f'<path d="{ribbon(0, N - 1, lambda i: WID[i] * 2.2)}" fill="#A8D468" opacity="0.30" filter="url(#halo)"/>')
    for d, c, a in trail_layers(theme=theme):
        o.append(f'<path d="{d}" fill="{"#F3F0E8" if theme == "mono" else c}"/>')
    o.append(svg_fly(theme).replace('fill="#FFFFFF"', 'fill="#F3F0E8"').replace('stroke="#FFFFFF"', 'stroke="#F3F0E8"') if theme == "mono" else svg_fly(theme))
    o.append("</svg>")
    return "\n".join(o)
for t, name in (("dark", "logo-sombre.svg"), ("light", "logo-clair.svg"), ("mono", "logo-monochrome.svg")):
    (OUT / name).write_text(svg_logo(t))

# ---------------------------------------------------------------- icône : trait plus franc, luciole réduite à un point de lumière
ICON_SCALE = 2.35       # épaisseur du ruban de l'icône (x la plume du logo) : lisible à 48 px
def icon_layers(mono=False):
    wf = lambda i: WID[i] * ICON_SCALE
    if mono: return [(ribbon(0, N - 1, wf), "#FFFFFF", 1.0)]
    L_ = [(ribbon(0, N - 1, lambda i: WID[i] * ICON_SCALE + 3.4), "#A8D468", 0.07),
          (ribbon(0, N - 1, lambda i: WID[i] * ICON_SCALE + 1.6), "#C4E47A", 0.12),
          (ribbon(0, N - 1, wf), mix("#070A0F", CORE, 0.74), 1.0)]
    for th, k_ in ((0.3, 0.12), (0.6, 0.28)):
        for a, b in runs(th): L_.append((ribbon(a, b, wf, cap=False), mix(CORE, HOT, k_), 1.0))
    L_.append((ribbon(0, N - 1, lambda i: WID[i] * ICON_SCALE * 0.36), mix(CORE, HOT, 0.55), 1.0))
    return L_
DOT_R = 2.1
def icon_svg(mono=False):
    o = ['<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" width="432" height="432">',
         '<defs><radialGradient id="dot"><stop offset="0" stop-color="#FFFBE6" stop-opacity="0.95"/><stop offset="0.3" stop-color="#E0F296" stop-opacity="0.45"/><stop offset="1" stop-color="#96CC5C" stop-opacity="0"/></radialGradient>'
         '<linearGradient id="bg" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#0B0F18"/><stop offset="1" stop-color="#040508"/></linearGradient>'
         '<radialGradient id="bgw" gradientUnits="userSpaceOnUse" cx="54" cy="54" r="60"><stop offset="0" stop-color="#7C9670" stop-opacity="0.10"/><stop offset="1" stop-color="#7C9670" stop-opacity="0"/></radialGradient></defs>']
    if not mono: o += ['<rect width="108" height="108" fill="url(#bg)"/>', '<rect width="108" height="108" fill="url(#bgw)"/>']
    for d, c, a in icon_layers(mono): o.append(f'<path d="{d}" fill="{c}" fill-opacity="{a}"/>')
    if mono: o.append(f'<circle cx="{END[0]:.2f}" cy="{END[1]:.2f}" r="{DOT_R * 0.9:.2f}" fill="#FFFFFF"/>')
    else:
        o.append(f'<circle cx="{END[0]:.2f}" cy="{END[1]:.2f}" r="{DOT_R * 3.2:.2f}" fill="url(#dot)"/>')
        o.append(f'<circle cx="{END[0]:.2f}" cy="{END[1]:.2f}" r="{DOT_R * 0.75:.2f}" fill="#FFFBE6"/>')
    o.append('</svg>')
    return "\n".join(o)
(OUT / "icone-108.svg").write_text(icon_svg()); (OUT / "icone-monochrome-108.svg").write_text(icon_svg(True))

# ---------------------------------------------------------------- Android : VectorDrawables
def hexa(c, a=1.0): return f"#{round(a * 255):02X}{c.lstrip('#').upper()}"
HEAD = ('<?xml version="1.0" encoding="utf-8"?>\n{c}\n<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        '    xmlns:aapt="http://schemas.android.com/aapt"\n    android:width="108dp"\n    android:height="108dp"\n'
        '    android:viewportWidth="108"\n    android:viewportHeight="108">\n')
GEN = "<!-- Généré par docs/marque/gen.py (voir docs/MARQUE.md) : ne pas modifier à la main. -->"
def vfill(d, c, a=1.0): return f'    <path android:fillColor="{hexa(c, a)}" android:pathData="{d}" />'
def vradial(cx_, cy_, r_, stops, d=None):
    d = d or ell(cx_, cy_, r_, r_)
    items = "\n".join(f'                <item android:offset="{o}" android:color="{c}" />' for o, c in stops)
    return (f'    <path android:pathData="{d}">\n        <aapt:attr name="android:fillColor">\n'
            f'            <gradient android:type="radial" android:centerX="{cx_:.3f}" android:centerY="{cy_:.3f}" android:gradientRadius="{r_:.3f}">\n'
            f'{items}\n            </gradient>\n        </aapt:attr>\n    </path>')
DOT_STOPS = [(0, "#F2FFFBE6"), (0.3, "#73E0F296"), (1, "#0096CC5C")]
def vd_icon_fg():
    body = ["    <!-- Traînée de la luciole (ruban calligraphique : pleins et déliés, éclats plus clairs). -->"]
    body += [vfill(d, c, a) for d, c, a in icon_layers()]
    body.append("    <!-- La luciole, réduite à un point de lumière au bout du trait. -->")
    body.append(vradial(END[0], END[1], DOT_R * 3.2, DOT_STOPS))
    body.append(vfill(ell(END[0], END[1], DOT_R * 0.75, DOT_R * 0.75), "#FFFBE6"))
    return HEAD.format(c=GEN + "\n<!-- Icône Luzelle v2 : la trace d'une luciole en pose longue dessine une bulle et un combiné. -->") + "\n".join(body) + "\n</vector>\n"
def vd_icon_mono():
    body = [vfill(d, c, a) for d, c, a in icon_layers(True)] + [vfill(ell(END[0], END[1], DOT_R * 0.9, DOT_R * 0.9), "#FFFFFF")]
    return HEAD.format(c=GEN + "\n<!-- Icône thématique (Android 13+) : seule l'opacité compte, le système teinte. -->") + "\n".join(body) + "\n</vector>\n"
def vd_icon_bg():
    return HEAD.format(c=GEN + "\n<!-- Fond de l'icône : nuit bleutée, très légère lueur au centre. -->") + '''    <path android:pathData="M0,0h108v108h-108z">
        <aapt:attr name="android:fillColor">
            <gradient android:type="linear" android:startX="0" android:startY="0" android:endX="0" android:endY="108">
                <item android:offset="0" android:color="#FF0B0F18" />
                <item android:offset="1" android:color="#FF040508" />
            </gradient>
        </aapt:attr>
    </path>
''' + vradial(54, 54, 60, [(0, "#1A7C9670"), (1, "#007C9670")], d="M0,0h108v108h-108z") + "\n</vector>\n"
def vd_fly(theme="dark"):
    out = [f'    <group android:translateX="{BX:.3f}" android:translateY="{BY:.3f}" android:rotation="{math.degrees(REST_A):.3f}" android:scaleX="{FLY}" android:scaleY="{FLY}">']
    for q in fly_parts(theme):
        if q.get("kind") == "glow":
            out.append("    " + vradial(LANT, 0, 0.82, [(0, "#9EFFFBE6"), (0.25, "#47E0F296"), (1, "#0096CC5C")]).replace("\n", "\n    ")); continue
        if q.get("kind") == "lantern":
            p_ = (f'        <path android:pathData="{q["d"]}">\n            <aapt:attr name="android:fillColor">\n'
                  f'                <gradient android:type="linear" android:startX="{LANT - 0.12}" android:startY="0" android:endX="{LANT + 0.12}" android:endY="0">\n'
                  f'                    <item android:offset="0" android:color="#FFFFFBE6" />\n                    <item android:offset="0.6" android:color="#FFD0EC68" />\n'
                  f'                    <item android:offset="1" android:color="#FF96BE50" />\n                </gradient>\n            </aapt:attr>\n        </path>')
        elif "fill" in q: p_ = f'        <path android:fillColor="{hexa(q["fill"], q.get("alpha", 1))}" android:pathData="{q["d"]}" />'
        else: p_ = (f'        <path android:strokeColor="{hexa(q["stroke"], q.get("alpha", 1))}" android:strokeWidth="{q["w"]}" '
                    f'android:strokeLineCap="round" android:strokeLineJoin="round" android:pathData="{q["d"]}" />')
        if "group" in q:
            g = q["group"]
            p_ = (f'        <group android:translateX="{g["tx"]}" android:translateY="{g["ty"]:.3f}" android:rotation="{g["rot"]:.3f}" android:scaleY="{g["sy"]}">\n'
                  + "    " + p_.lstrip(" ").join(["    ", ""]) + "\n        </group>")
        out.append(p_)
    out.append("    </group>")
    return "\n".join(out)
def vd_splash():
    body = ["    <!-- Logo fin (comme la fin de l'animation) : l'ouverture Compose repart de cette image. -->",
            vfill(ribbon(0, N - 1, lambda i: WID[i] * 2.6), "#A8D468", 0.10)]
    body += [vfill(d, c, a) for d, c, a in trail_layers()]
    body.append(vd_fly())
    return HEAD.format(c=GEN + "\n<!-- Splash Android 12+ : logo Luzelle fin (voir LucioleOpening.kt). -->") + "\n".join(body) + "\n</vector>\n"
if RES.exists():
    (RES / "drawable/ic_launcher_foreground.xml").write_text(vd_icon_fg())
    (RES / "drawable/ic_launcher_monochrome.xml").write_text(vd_icon_mono())
    (RES / "drawable/ic_launcher_background.xml").write_text(vd_icon_bg())
    (RES / "drawable/ic_splash_logo.xml").write_text(vd_splash())

# ---------------------------------------------------------------- Kotlin : tracé partagé
KT = RES.parent / "java/com/spiritua/tessera/ui/components/LucioleMark.kt"
if KT.exists():
    src = KT.read_text()
    i0 = src.index("    // ===== généré"); i1 = src.index("    // ===== fin du bloc généré =====")
    block = (f'    // ===== généré par la chaîne de marque (docs/marque/gen.py) : ne pas modifier à la main =====\n'
             f'    const val PATH = "{D}"\n')
    KT.write_text(src[:i0] + block + src[i1:])
