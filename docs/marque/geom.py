"""Géométrie du logo Luzelle : un seul trait continu (traîne de la luciole).
Repère 100 x 100. Toutes les commandes sont absolues (M, L, C) pour PathMeasure / VectorDrawable."""
import math

K = 0.5523  # approximation du quart de cercle en Bézier

class P:
    def __init__(s): s.cmds = []; s.cur = None
    def M(s, x, y): s.cmds.append(('M', [(x, y)])); s.cur = (x, y); return s
    def L(s, x, y): s.cmds.append(('L', [(x, y)])); s.cur = (x, y); return s
    def C(s, a, b, c): s.cmds.append(('C', [a, b, c])); s.cur = c; return s
    def tf(s, f):
        q = P(); q.cmds = [(c, [f(*p) for p in pts]) for c, pts in s.cmds]; q.cur = f(*s.cur); return q
    def extend(s, o, skip_move=True):
        for c, pts in o.cmds:
            if c == 'M' and skip_move: continue
            s.cmds.append((c, pts))
        s.cur = o.cur; return s
    def d(s, nd=2):
        out = []
        for c, pts in s.cmds:
            out.append(c + ' '.join(f"{x:.{nd}f},{y:.{nd}f}" for x, y in pts))
        return ' '.join(out)

def _norm(x, y):
    n = math.hypot(x, y); return (x / n, y / n)

def handset_local():
    """Combiné vertical : écouteur en haut, micro en bas, pastilles tournées vers la gauche (-u),
    dos bombé vers la droite. Contour fermé, tangentes continues. Départ : face gauche du micro, vers le haut."""
    Lh, W, Pd, t, r, f = 17.0, 8.6, 8.4, 5.0, 2.7, 2.0
    bi, c_i = 1.6, 3.0     # dos intérieur : bombé / longueur des poignées
    bo, c_o = 2.6, 5.0     # dos extérieur
    p = P()
    p.M(-W, Lh - r)
    p.L(-W, Lh - Pd + r)
    p.C((-W, Lh - Pd + r - r*K), (-W + r - r*K, Lh - Pd), (-W + r, Lh - Pd))
    # congé intérieur bas -> dos intérieur
    y0 = Lh - Pd - f * 0.2
    ti = _norm(bi, -c_i)                     # tangente de départ du dos intérieur
    p.L(-f, Lh - Pd)
    p.C((-f + f*K, Lh - Pd), (0 - ti[0]*f*K*1.2, y0 - ti[1]*f*K*1.2), (0, y0))
    p.C((bi, y0 - c_i), (bi, -y0 + c_i), (0, -y0))
    p.C((0 - ti[0]*f*K*1.2, -y0 + ti[1]*f*K*1.2), (-f + f*K, -Lh + Pd), (-f, -Lh + Pd))
    p.L(-W + r, -Lh + Pd)
    p.C((-W + r - r*K, -Lh + Pd), (-W, -Lh + Pd - r + r*K), (-W, -Lh + Pd - r))
    p.L(-W, -Lh + r)
    p.C((-W, -Lh + r - r*K), (-W + r - r*K, -Lh), (-W + r, -Lh))
    # coin haut-droit -> dos extérieur (tangente continue)
    ya = Lh - r * 0.9
    to = _norm(bo, c_o)
    p.L(t - r, -Lh)
    p.C((t - r + r*K, -Lh), (t + 0.3 - to[0]*r*K, -ya - to[1]*r*K), (t + 0.3, -ya))
    p.C((t + 0.3 + bo, -ya + c_o), (t + 0.3 + bo, ya - c_o), (t + 0.3, ya))
    p.C((t + 0.3 - to[0]*r*K, ya + to[1]*r*K), (t - r + r*K, Lh), (t - r, Lh))
    p.L(-W + r, Lh)
    p.C((-W + r - r*K, Lh), (-W, Lh - r + r*K), (-W, Lh - r))
    return p

def rot(cx, cy, deg, sc=1.0):
    a = math.radians(deg); c, s = math.cos(a), math.sin(a)
    return lambda x, y: (cx + sc*(x*c - y*s), cy + sc*(x*s + y*c))

HX, HY, HS = 55.5, 39.5, 1.24
HA = 45.0
TIP, TJ, BX, E1, E2 = (8.0, 79.0), 58.0, 37.0, 13.0, 11.0
def logo(variant="full"):
    """Trait unique en spirale : pointe de la queue (dehors) → côté gauche → tour de la bulle (sens horaire)
    → le bas s'enroule vers l'intérieur → cordon → contour du combiné."""
    l, rgt, top, bot, R = 13.0, 87.0, 13.0, 71.0, 21.0
    tip = TIP
    p = P().M(*tip)
    p.C((tip[0] + 3.6, tip[1] - 2.6), (l, TJ + 9.5), (l, TJ))           # queue qui remonte dans le côté gauche
    p.L(l, top + R)
    p.C((l, top + R - R*K), (l + R - R*K, top), (l + R, top))
    p.L(rgt - R, top)
    p.C((rgt - R + R*K, top), (rgt, top + R - R*K), (rgt, top + R))
    p.L(rgt, bot - R)
    p.C((rgt, bot - R + R*K), (rgt - R + R*K, bot), (rgt - R, bot))
    p.L(BX, bot)
    h = handset_local().tf(rot(HX, HY, HA, HS))
    sx, sy = h.cmds[0][1][0]
    a = math.radians(HA); ux, uy = math.sin(a), -math.cos(a)     # tangente de départ du combiné
    nA = len(p.cmds)
    p.C((BX - E1, bot), (sx - ux*E2, sy - uy*E2), (sx, sy))       # enroulement vers l'intérieur
    nCurl = len(p.cmds)
    p.extend(h)
    p.nA, p.nCurl = nA, nCurl
    return p, tip

if __name__ == "__main__":
    p, _ = logo(); print(p.d())

def sample(p, n=40):
    pts = []; cur = None
    for c, ps in p.cmds:
        if c == 'M': cur = ps[0]; pts.append(cur)
        elif c == 'L':
            for i in range(1, n + 1):
                t = i / n; pts.append((cur[0] + (ps[0][0] - cur[0]) * t, cur[1] + (ps[0][1] - cur[1]) * t))
            cur = ps[0]
        else:
            a, b, d = ps
            for i in range(1, n + 1):
                t = i / n; u = 1 - t
                pts.append((u**3*cur[0] + 3*u*u*t*a[0] + 3*u*t*t*b[0] + t**3*d[0], u**3*cur[1] + 3*u*u*t*a[1] + 3*u*t*t*b[1] + t**3*d[1]))
            cur = d
    return pts

def min_circle(pts):
    # recherche simple : centre optimisé par descente sur la distance max
    cx = sum(x for x, _ in pts) / len(pts); cy = sum(y for _, y in pts) / len(pts); step = 5.0
    f = lambda x, y: max(math.hypot(px - x, py - y) for px, py in pts)
    best = f(cx, cy)
    while step > 0.01:
        moved = False
        for dx, dy in ((step, 0), (-step, 0), (0, step), (0, -step)):
            v = f(cx + dx, cy + dy)
            if v < best: best, cx, cy, moved = v, cx + dx, cy + dy, True
        if not moved: step /= 2
    return cx, cy, best
