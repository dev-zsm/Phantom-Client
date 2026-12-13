"""
Phantom cape + matching elytra texture (Mio / Future style HD cape), 64x32 vanilla layout at 16x = 1024x512.
Drawn at 4x supersampling then downscaled for smooth edges.

Vanilla layout (base pixels):
  cape   : outer face x1..11 y1..17, inner face x12..22 y1..17, top x1..11 y0..1, bottom x11..21 y0..1,
           sides x0..1 / x11..12 y1..17
  elytra : box at u=22 (w10 h20 d2): top 24..34 / 34..44 y0..2, side 22..24, front 24..34, side 34..36,
           back (outer, the visible wing) 36..46, all y2..22
"""
import math
import random
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageChops

S = 16            # final pixels per vanilla pixel
SS = 4            # supersampling
U = S * SS        # canvas pixels per vanilla pixel
W, H = 64 * U, 32 * U

ACCENT = (130, 60, 220)        # client color (ClickGui default)
NIGHT_TOP = (10, 9, 28)
NIGHT_BOT = (28, 14, 52)
SKIN_DARK = (24, 32, 62)
SKIN = (52, 70, 128)
SKIN_LIGHT = (98, 122, 190)
MEMBRANE = (40, 54, 104)
MEMBRANE_LIGHT = (86, 108, 176)
BONE = (214, 198, 168)
BONE_DARK = (150, 132, 106)
EYE = (120, 255, 90)

random.seed(7)


def box(x0, y0, x1, y1):
    return (int(x0 * U), int(y0 * U), int(x1 * U), int(y1 * U))


def vgradient(size, top, bottom):
    w, h = size
    g = Image.new("RGBA", (1, h))
    for y in range(h):
        t = y / max(1, h - 1)
        g.putpixel((0, y), tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3)) + (255,))
    return g.resize((w, h))


def radial(size, center, radius, inner, outer):
    w, h = size
    small = Image.new("RGBA", (w // 8 + 1, h // 8 + 1))
    cx, cy = center[0] / 8, center[1] / 8
    r = radius / 8
    px = small.load()
    for y in range(small.size[1]):
        for x in range(small.size[0]):
            t = min(1.0, math.hypot(x - cx, y - cy) / r)
            px[x, y] = tuple(int(inner[i] + (outer[i] - inner[i]) * t) for i in range(4))
    return small.resize((w, h), Image.BILINEAR)


def bezier(points, steps=40):
    out = []
    n = len(points) - 1
    for k in range(steps + 1):
        t = k / steps
        x = y = 0.0
        for i, (px, py) in enumerate(points):
            c = math.comb(n, i) * (1 - t) ** (n - i) * t ** i
            x += c * px
            y += c * py
        out.append((x, y))
    return out


def night_panel(img, rect, stars=True, trim=True, seed=0):
    """Fabric background: night gradient, weave noise, faint stars, accent trim."""
    x0, y0, x1, y1 = rect
    w, h = x1 - x0, y1 - y0
    panel = vgradient((w, h), NIGHT_TOP, NIGHT_BOT)
    # purple haze in the lower half
    haze = radial((w, h), (w * 0.5, h * 0.78), max(w, h) * 0.75, ACCENT + (70,), ACCENT + (0,))
    panel.alpha_composite(haze)
    # weave
    rnd = random.Random(seed)
    weave = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(weave)
    step = max(2, U // 6)
    for x in range(0, w, step):
        d.line([(x, 0), (x, h)], fill=(255, 255, 255, rnd.randint(2, 7)), width=max(1, step // 3))
    for y in range(0, h, step):
        d.line([(0, y), (w, y)], fill=(0, 0, 0, rnd.randint(6, 14)), width=max(1, step // 3))
    panel.alpha_composite(weave)
    if stars:
        st = Image.new("RGBA", (w, h), (0, 0, 0, 0))
        d = ImageDraw.Draw(st)
        for _ in range(int(w * h / (U * U) * 0.9)):
            sx, sy = rnd.uniform(0, w), rnd.uniform(0, h * 0.7)
            r = rnd.uniform(0.02, 0.07) * U
            a = rnd.randint(60, 200)
            d.ellipse((sx - r, sy - r, sx + r, sy + r), fill=(220, 215, 255, a))
        panel.alpha_composite(st.filter(ImageFilter.GaussianBlur(U * 0.02)))
    if trim:
        d = ImageDraw.Draw(panel)
        t = max(2, int(U * 0.28))
        d.rectangle((0, 0, w - 1, t), fill=ACCENT + (255,))
        d.rectangle((0, h - 1 - t, w - 1, h - 1), fill=ACCENT + (255,))
        d.rectangle((0, 0, t, h - 1), fill=ACCENT + (255,))
        d.rectangle((w - 1 - t, 0, w - 1, h - 1), fill=ACCENT + (255,))
        inner = int(U * 0.5)
        d.rectangle((inner, inner, w - 1 - inner, h - 1 - inner), outline=ACCENT + (110,), width=max(1, int(U * 0.06)))
    img.alpha_composite(panel, (x0, y0))


def mottle(size, seed, scale, alpha):
    """Soft skin spots: low-res noise blown up."""
    rnd = random.Random(seed)
    w, h = size
    sw, sh = max(2, int(w / scale)), max(2, int(h / scale))
    small = Image.new("L", (sw, sh))
    small.putdata([rnd.randint(0, 255) for _ in range(sw * sh)])
    big = small.resize((w, h), Image.BICUBIC).filter(ImageFilter.GaussianBlur(scale * 0.15))
    dark = Image.new("RGBA", (w, h), SKIN_DARK + (0,))
    dark.putalpha(big.point(lambda v: int(max(0, v - 128) / 127 * alpha)))
    light = Image.new("RGBA", (w, h), SKIN_LIGHT + (0,))
    light.putalpha(big.point(lambda v: int(max(0, 128 - v) / 128 * alpha * 0.6)))
    dark.alpha_composite(light)
    return dark


def jagged(a, b, teeth, depth, toward, rnd):
    """Tattered membrane edge from a to b: irregular little teeth bitten toward `toward`."""
    pts = []
    for k in range(teeth * 2 + 1):
        t = k / (teeth * 2)
        x = a[0] + (b[0] - a[0]) * t
        y = a[1] + (b[1] - a[1]) * t
        if k % 2:
            dx, dy = toward[0] - x, toward[1] - y
            ln = math.hypot(dx, dy) or 1
            dd = depth * rnd.uniform(0.4, 1.0)
            x += dx / ln * dd
            y += dy / ln * dd
        pts.append((x, y))
    return pts


def membrane_fill(size, mask, light_center, radius, seed):
    grad = radial(size, light_center, radius, MEMBRANE_LIGHT + (250,), MEMBRANE + (240,))
    out = Image.new("RGBA", size, (0, 0, 0, 0))
    out.paste(grad, (0, 0), mask)
    out.alpha_composite(mottle(size, seed, U * 0.9, 110))
    out.putalpha(ImageChops.multiply(out.getchannel("A"), mask))
    return out


def wing_shape(side, cx, cy, sw, sh):
    """Phantom wing polygon (top-down), side = -1 left / +1 right. Returns polygon + rib lines."""
    def p(x, y):
        return (cx + side * x * sw, cy + y * sh)
    shoulder = p(0.05, -0.17)
    leading = bezier([shoulder, p(0.18, -0.36), p(0.36, -0.30), p(0.50, -0.10)], 30)
    tip = p(0.50, -0.10)
    # trailing edge: scallops between the finger ribs, back to the body
    finger_ends = [p(0.50, -0.10), p(0.42, 0.10), p(0.30, 0.20), p(0.17, 0.24), p(0.06, 0.17)]
    trailing = []
    for a, b in zip(finger_ends, finger_ends[1:]):
        mx, my = (a[0] + b[0]) / 2, (a[1] + b[1]) / 2
        # scallop bulges toward the body (tattered membrane)
        dx, dy = mx - cx, my - (cy - 0.15 * sh)
        ln = math.hypot(dx, dy) or 1
        dent = 0.07 * sh
        ctrl = (mx - dx / ln * dent, my - dy / ln * dent)
        trailing += bezier([a, ctrl, b], 14)
    poly = leading + trailing
    elbow = p(0.22, -0.27)
    ribs = [(shoulder, elbow, finger_ends[0])] + [(elbow, e, None) for e in finger_ends[1:4]]
    return poly, ribs, leading


def draw_phantom(img, center, sw, sh):
    """Top-down phantom: long tattered wings, mottled skin, bony arms and spine, triangular head, glowing eyes."""
    cx, cy = center
    rnd = random.Random(5)
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    shadow = Image.new("RGBA", img.size, (0, 0, 0, 0))
    sd = ImageDraw.Draw(shadow)
    d = ImageDraw.Draw(layer)

    def P(side, x, y):
        return (cx + side * x * sw, cy + y * sh)

    for side in (-1, 1):
        shoulder = P(side, 0.06, -0.25)
        elbow = P(side, 0.27, -0.30)
        tip = P(side, 0.50, -0.06)
        leading = bezier([shoulder, P(side, 0.15, -0.34), elbow, P(side, 0.42, -0.24), tip], 40)
        # trailing edge, long and swept back, tattered with tan tips like the mob
        fingers = [tip, P(side, 0.40, 0.12), P(side, 0.26, 0.22), P(side, 0.12, 0.20), P(side, 0.065, 0.10)]
        toward = P(side, 0.22, -0.18)
        trailing = []
        for a, b in zip(fingers, fingers[1:]):
            mx, my = (a[0] + b[0]) / 2, (a[1] + b[1]) / 2
            dx, dy = toward[0] - mx, toward[1] - my
            ln = math.hypot(dx, dy) or 1
            mid = (mx + dx / ln * 0.05 * sh, my + dy / ln * 0.05 * sh)
            trailing += jagged(a, mid, 4, 0.025 * sh, toward, rnd) + jagged(mid, b, 4, 0.025 * sh, toward, rnd)[1:]
        poly = leading + trailing
        sd.polygon([(x + U * 0.3, y + U * 0.4) for x, y in poly], fill=(0, 0, 0, 170))

        mask = Image.new("L", img.size, 0)
        ImageDraw.Draw(mask).polygon(poly, fill=255)
        layer.alpha_composite(membrane_fill(img.size, mask, P(side, 0.22, -0.25), 0.40 * sw, 20 + side))
        # tan, worn trailing band (phantom wing tips)
        band = Image.new("RGBA", img.size, (0, 0, 0, 0))
        ImageDraw.Draw(band).line(trailing, fill=BONE_DARK + (210,), width=int(U * 0.55), joint="curve")
        band = band.filter(ImageFilter.GaussianBlur(U * 0.15))
        band.putalpha(ImageChops.multiply(band.getchannel("A"), mask))
        layer.alpha_composite(band)
        # thin veins from the arm
        for _ in range(18):
            a = P(side, rnd.uniform(0.10, 0.40), rnd.uniform(-0.28, -0.12))
            b = (a[0] + side * rnd.uniform(-0.02, 0.06) * sw, a[1] + rnd.uniform(0.08, 0.22) * sh)
            v = Image.new("RGBA", img.size, (0, 0, 0, 0))
            ImageDraw.Draw(v).line(bezier([a, ((a[0] + b[0]) / 2 + side * U * 0.3, (a[1] + b[1]) / 2), b], 8),
                                   fill=SKIN_DARK + (120,), width=max(1, int(U * 0.06)))
            v.putalpha(ImageChops.multiply(v.getchannel("A"), mask))
            layer.alpha_composite(v)
        # bones: arm along the leading edge + finger struts into the membrane
        d.line(leading, fill=BONE_DARK + (255,), width=int(U * 0.34), joint="curve")
        d.line(leading, fill=BONE + (255,), width=int(U * 0.20), joint="curve")
        for f in fingers[1:4]:
            strut = bezier([elbow, ((elbow[0] + f[0]) / 2, (elbow[1] + f[1]) / 2 - 0.02 * sh), f], 16)
            d.line(strut, fill=BONE_DARK + (230,), width=int(U * 0.20), joint="curve")
            d.line(strut, fill=BONE + (230,), width=int(U * 0.10), joint="curve")
        r = U * 0.24
        d.ellipse((elbow[0] - r, elbow[1] - r, elbow[0] + r, elbow[1] + r), fill=BONE + (255,), outline=BONE_DARK + (255,), width=int(U * 0.07))

    # body + tail
    body_l = bezier([(cx, cy - 0.40 * sh), (cx - 0.10 * sw, cy - 0.34 * sh), (cx - 0.09 * sw, cy + 0.02 * sh), (cx - 0.015 * sw, cy + 0.36 * sh)], 40)
    body = body_l + [(2 * cx - x, y) for x, y in reversed(body_l)]
    sd.polygon([(x + U * 0.3, y + U * 0.4) for x, y in body], fill=(0, 0, 0, 180))
    bmask = Image.new("L", img.size, 0)
    ImageDraw.Draw(bmask).polygon(body, fill=255)
    bodyimg = Image.new("RGBA", img.size, (0, 0, 0, 0))
    bodyimg.paste(radial(img.size, (cx, cy - 0.18 * sh), 0.32 * sh, SKIN_LIGHT + (255,), SKIN_DARK + (255,)), (0, 0), bmask)
    bodyimg.alpha_composite(mottle(img.size, 33, U * 0.6, 120))
    bodyimg.putalpha(ImageChops.multiply(bodyimg.getchannel("A"), bmask))
    layer.alpha_composite(bodyimg)
    # vertebrae
    spine = bezier([(cx, cy - 0.30 * sh), (cx, cy + 0.05 * sh), (cx, cy + 0.34 * sh)], 14)
    d.line(spine, fill=SKIN_DARK + (255,), width=int(U * 0.14))
    for i, (x, y) in enumerate(spine[1:-1]):
        r = U * (0.24 - i * 0.012)
        d.ellipse((x - r, y - r * 0.55, x + r, y + r * 0.55), fill=BONE + (255,), outline=BONE_DARK + (255,), width=max(1, int(U * 0.05)))
    # tail fin (like the mob's)
    tx, ty = cx, cy + 0.36 * sh
    fin = [(tx, ty - 0.01 * sh), (tx + 0.11 * sw, ty + 0.07 * sh), (tx + 0.04 * sw, ty + 0.06 * sh), (tx, ty + 0.11 * sh),
           (tx - 0.04 * sw, ty + 0.06 * sh), (tx - 0.11 * sw, ty + 0.07 * sh)]
    sd.polygon([(x + U * 0.3, y + U * 0.4) for x, y in fin], fill=(0, 0, 0, 160))
    fmask = Image.new("L", img.size, 0)
    ImageDraw.Draw(fmask).polygon(fin, fill=255)
    layer.alpha_composite(membrane_fill(img.size, fmask, (tx, ty), 0.12 * sw, 41))
    for s in (-1, 1):
        d.line([(tx, ty), (tx + s * 0.10 * sw, ty + 0.065 * sh)], fill=BONE + (255,), width=int(U * 0.1))
    # head: wide triangular skull
    hx, hy = cx, cy - 0.38 * sh
    head = [(hx, hy - 0.075 * sh), (hx - 0.11 * sw, hy + 0.0 * sh), (hx - 0.075 * sw, hy + 0.055 * sh),
            (hx + 0.075 * sw, hy + 0.055 * sh), (hx + 0.11 * sw, hy + 0.0 * sh)]
    sd.polygon([(x + U * 0.3, y + U * 0.4) for x, y in head], fill=(0, 0, 0, 180))
    hmask = Image.new("L", img.size, 0)
    ImageDraw.Draw(hmask).polygon(head, fill=255)
    himg = Image.new("RGBA", img.size, (0, 0, 0, 0))
    himg.paste(radial(img.size, (hx, hy - 0.02 * sh), 0.10 * sw, SKIN_LIGHT + (255,), SKIN_DARK + (255,)), (0, 0), hmask)
    himg.alpha_composite(mottle(img.size, 51, U * 0.4, 90))
    himg.putalpha(ImageChops.multiply(himg.getchannel("A"), hmask))
    layer.alpha_composite(himg)
    d.line(head + [head[0]], fill=SKIN_DARK + (255,), width=int(U * 0.08))
    d.line([(hx, hy - 0.06 * sh), (hx, hy + 0.05 * sh)], fill=BONE_DARK + (200,), width=int(U * 0.07))

    img.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(U * 0.4)))
    img.alpha_composite(layer)

    # glowing eyes on the sides of the skull
    glow = Image.new("RGBA", img.size, (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    eyes = [(hx + s * 0.062 * sw, hy + 0.012 * sh) for s in (-1, 1)]
    for ex, ey in eyes:
        r = 0.04 * sw
        gd.ellipse((ex - r * 2.4, ey - r * 1.8, ex + r * 2.4, ey + r * 1.8), fill=EYE + (190,))
    img.alpha_composite(glow.filter(ImageFilter.GaussianBlur(U * 0.5)))
    ed = ImageDraw.Draw(img)
    for s, (ex, ey) in zip((-1, 1), eyes):
        r = 0.032 * sw
        ed.polygon([(ex - s * r * 1.2, ey - r * 0.3), (ex + s * r * 1.3, ey - r * 0.9), (ex + s * r * 1.0, ey + r * 0.6), (ex - s * r * 0.9, ey + r * 0.6)],
                   fill=EYE + (255,))
        ed.ellipse((ex - r * 0.3, ey - r * 0.3, ex + r * 0.3, ey + r * 0.3), fill=(240, 255, 230, 255))


def draw_phantom_old(img, center, span):
    """Realistic-ish top-down phantom: membrane wings, bony ribs, segmented body, glowing eyes."""
    cx, cy = center
    sw = span            # full wing span
    sh = span * 1.05     # height scale
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    shadow = Image.new("RGBA", img.size, (0, 0, 0, 0))
    sd = ImageDraw.Draw(shadow)
    d = ImageDraw.Draw(layer)

    wings = [wing_shape(s, cx, cy, sw, sh) for s in (-1, 1)]
    # drop shadow
    for poly, _, _ in wings:
        sd.polygon([(x + U * 0.25, y + U * 0.35) for x, y in poly], fill=(0, 0, 0, 150))

    # membranes with a light-to-dark gradient from the arm to the trailing edge
    for side, (poly, ribs, leading) in zip((-1, 1), wings):
        mask = Image.new("L", img.size, 0)
        ImageDraw.Draw(mask).polygon(poly, fill=255)
        grad = radial(img.size, (cx + side * 0.22 * sw, cy - 0.27 * sh), 0.42 * sw,
                      MEMBRANE_LIGHT + (245,), MEMBRANE + (235,))
        membrane = Image.new("RGBA", img.size, (0, 0, 0, 0))
        membrane.paste(grad, (0, 0), mask)
        # veins
        vd = ImageDraw.Draw(membrane)
        rnd = random.Random(11 + side)
        for _ in range(26):
            a = (cx + side * rnd.uniform(0.08, 0.30) * sw, cy + rnd.uniform(-0.25, 0.05) * sh)
            b = (a[0] + side * rnd.uniform(0.04, 0.16) * sw, a[1] + rnd.uniform(0.04, 0.20) * sh)
            vd.line([a, b], fill=SKIN_DARK + (90,), width=max(1, int(U * 0.05)))
        membrane.putalpha(ImageChops.multiply(membrane.getchannel("A"), mask))
        layer.alpha_composite(membrane)
        # dark rim along the trailing edge
        d.line(poly[len(leading):] + [poly[len(leading)]], fill=SKIN_DARK + (230,), width=int(U * 0.12), joint="curve")
        # bones: arm + fingers, tapering
        for a, b, c in ribs:
            pts = [a, b] + ([c] if c else [])
            for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
                for k, wdt in enumerate((0.30, 0.18)):
                    d.line([(x0, y0), (x1, y1)], fill=(BONE_DARK if k == 0 else BONE) + (255,), width=int(U * wdt))
        d.line(leading, fill=BONE + (255,), width=int(U * 0.22), joint="curve")
        # joint knuckle
        ex, ey = ribs[0][1]
        r = U * 0.22
        d.ellipse((ex - r, ey - r, ex + r, ey + r), fill=BONE + (255,), outline=BONE_DARK + (255,), width=int(U * 0.06))

    # body: head -> tail teardrop
    body_l = bezier([(cx, cy - 0.44 * sh), (cx - 0.11 * sw, cy - 0.36 * sh), (cx - 0.09 * sw, cy - 0.05 * sh), (cx, cy + 0.40 * sh)], 40)
    body_r = [(2 * cx - x, y) for x, y in reversed(body_l)]
    body = body_l + body_r
    sd.polygon([(x + U * 0.25, y + U * 0.35) for x, y in body], fill=(0, 0, 0, 160))
    bmask = Image.new("L", img.size, 0)
    ImageDraw.Draw(bmask).polygon(body, fill=255)
    bgrad = radial(img.size, (cx, cy - 0.2 * sh), 0.30 * sh, SKIN_LIGHT + (255,), SKIN_DARK + (255,))
    bodyimg = Image.new("RGBA", img.size, (0, 0, 0, 0))
    bodyimg.paste(bgrad, (0, 0), bmask)
    layer.alpha_composite(bodyimg)
    # spine with vertebrae
    spine = bezier([(cx, cy - 0.30 * sh), (cx, cy + 0.10 * sh), (cx, cy + 0.38 * sh)], 12)
    d.line(spine, fill=BONE_DARK + (255,), width=int(U * 0.16))
    for i, (x, y) in enumerate(spine[1:-1]):
        r = U * (0.20 - i * 0.008)
        d.ellipse((x - r, y - r * 0.6, x + r, y + r * 0.6), fill=BONE + (255,))
    # tail fins
    tx, ty = cx, cy + 0.40 * sh
    for s in (-1, 1):
        fin = [(tx, ty - 0.02 * sh), (tx + s * 0.10 * sw, ty + 0.08 * sh), (tx + s * 0.03 * sw, ty + 0.05 * sh), (tx, ty + 0.10 * sh)]
        sd.polygon([(x + U * 0.2, y + U * 0.3) for x, y in fin], fill=(0, 0, 0, 140))
        d.polygon(fin, fill=MEMBRANE_LIGHT + (255,), outline=SKIN_DARK + (255,))
        d.line([fin[0], fin[1]], fill=BONE + (255,), width=int(U * 0.1))
    # head
    hx, hy = cx, cy - 0.37 * sh
    head = [(hx, hy - 0.08 * sh), (hx - 0.085 * sw, hy - 0.01 * sh), (hx - 0.06 * sw, hy + 0.06 * sh), (hx + 0.06 * sw, hy + 0.06 * sh), (hx + 0.085 * sw, hy - 0.01 * sh)]
    d.polygon(head, fill=SKIN + (255,), outline=SKIN_DARK + (255,), width=int(U * 0.08))
    d.line([(hx, hy - 0.07 * sh), (hx, hy + 0.05 * sh)], fill=SKIN_DARK + (200,), width=int(U * 0.08))

    shadow = shadow.filter(ImageFilter.GaussianBlur(U * 0.35))
    img.alpha_composite(shadow)
    img.alpha_composite(layer)

    # glowing eyes
    glow = Image.new("RGBA", img.size, (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    eyes = []
    for s in (-1, 1):
        ex, ey = hx + s * 0.045 * sw, hy + 0.005 * sh
        eyes.append((ex, ey))
        r = 0.035 * sw
        gd.ellipse((ex - r * 2.2, ey - r * 1.6, ex + r * 2.2, ey + r * 1.6), fill=EYE + (170,))
    img.alpha_composite(glow.filter(ImageFilter.GaussianBlur(U * 0.45)))
    ed = ImageDraw.Draw(img)
    for s, (ex, ey) in zip((-1, 1), eyes):
        r = 0.035 * sw
        ed.polygon([(ex - s * r * 1.3, ey - r * 0.6), (ex + s * r * 1.2, ey - r * 0.9), (ex + s * r * 0.9, ey + r * 0.7), (ex - s * r * 1.1, ey + r * 0.5)],
                   fill=EYE + (255,))
        ed.ellipse((ex - r * 0.35, ey - r * 0.35, ex + r * 0.35, ey + r * 0.35), fill=(235, 255, 225, 255))


def elytra_face(img, rect, mirror, seed):
    """One elytra face: same night fabric + phantom membrane with ribs, tattered wing silhouette."""
    x0, y0, x1, y1 = rect
    w, h = x1 - x0, y1 - y0
    face = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    night_panel(face, (0, 0, w, h), stars=True, trim=False, seed=seed)
    fd = ImageDraw.Draw(face)

    def p(fx, fy):  # fx 0..1 (0 = body side, 1 = outer leading edge), fy 0..1 top->bottom
        fx = 1 - fx if mirror else fx
        return (fx * w, fy * h)

    rnd = random.Random(seed)
    # silhouette: shoulder taper at the top, tattered phantom trailing edge toward the body side / bottom
    toward = p(0.80, 0.20)
    fingers = [p(1.0, 1.0), p(0.62, 0.97), p(0.30, 0.82), p(0.06, 0.55), p(0.0, 0.16)]
    trailing = []
    for a, b in zip(fingers, fingers[1:]):
        mx, my = (a[0] + b[0]) / 2, (a[1] + b[1]) / 2
        dx, dy = toward[0] - mx, toward[1] - my
        ln = math.hypot(dx, dy) or 1
        mid = (mx + dx / ln * 0.06 * h, my + dy / ln * 0.06 * h)
        trailing += jagged(a, mid, 3, 0.03 * h, toward, rnd) + jagged(mid, b, 3, 0.03 * h, toward, rnd)[1:]
    sil = [p(0.10, 0.0), p(1.0, 0.0)] + trailing
    mask = Image.new("L", (w, h), 0)
    ImageDraw.Draw(mask).polygon(sil, fill=255)

    # phantom membrane over the night fabric (fabric shows through slightly near the shoulder)
    mem = membrane_fill((w, h), mask, p(0.85, 0.12), 0.9 * h, 60 + seed)
    mem.putalpha(mem.getchannel("A").point(lambda v: int(v * 0.88)))
    face.alpha_composite(mem)
    band = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    ImageDraw.Draw(band).line(trailing, fill=BONE_DARK + (220,), width=int(U * 0.7), joint="curve")
    face.alpha_composite(band.filter(ImageFilter.GaussianBlur(U * 0.18)))
    # finger struts fanning from the shoulder, like the emblem's
    root = p(0.90, 0.03)
    for f in fingers[:4]:
        strut = bezier([root, ((root[0] + f[0]) / 2 + (U * 0.4 if not mirror else -U * 0.4), (root[1] + f[1]) / 2), f], 18)
        fd.line(strut, fill=BONE_DARK + (235,), width=int(U * 0.26), joint="curve")
        fd.line(strut, fill=BONE + (235,), width=int(U * 0.13), joint="curve")
    # bony arm on the leading edge + accent seam, and the shoulder knuckle
    fd.line([p(0.96, 0.0), p(0.96, 1.0)], fill=BONE_DARK + (255,), width=int(U * 0.42))
    fd.line([p(0.96, 0.0), p(0.96, 1.0)], fill=BONE + (255,), width=int(U * 0.24))
    fd.line([p(1.0, 0.0), p(1.0, 1.0)], fill=ACCENT + (255,), width=int(U * 0.30))
    fd.line([p(0.0, 0.0), p(1.0, 0.0)], fill=ACCENT + (255,), width=int(U * 0.40))
    r = U * 0.32
    fd.ellipse((root[0] - r, root[1] - r, root[0] + r, root[1] + r), fill=BONE + (255,), outline=BONE_DARK + (255,), width=int(U * 0.08))

    face.putalpha(ImageChops.multiply(face.getchannel("A"), mask))
    rim = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    ImageDraw.Draw(rim).line(trailing, fill=SKIN_DARK + (255,), width=int(U * 0.16), joint="curve")
    rim.putalpha(ImageChops.multiply(rim.getchannel("A"), mask))
    face.alpha_composite(rim)
    img.alpha_composite(face, (x0, y0))


def main(out_path, preview_path):
    img = Image.new("RGBA", (W, H), (0, 0, 0, 0))

    # ---------------- cape
    night_panel(img, box(1, 1, 11, 17), seed=1)                       # outer face (the design)
    draw_phantom(img, (6 * U, 8.7 * U), 9.7 * U, 14.0 * U)
    inner = Image.new("RGBA", (10 * U, 16 * U), NIGHT_TOP + (255,))   # inner face: plain dark lining
    ImageDraw.Draw(inner).rectangle((0, 0, 10 * U - 1, 16 * U - 1), outline=ACCENT + (255,), width=int(U * 0.28))
    img.alpha_composite(inner, (12 * U, 1 * U))
    for r in (box(0, 1, 1, 17), box(11, 1, 12, 17), box(1, 0, 11, 1), box(11, 0, 21, 1)):  # edges
        ImageDraw.Draw(img).rectangle(r, fill=ACCENT + (255,))

    # ---------------- elytra (u=22): sides, outer (back) face and inner (front) face
    for r in (box(22, 2, 24, 22), box(34, 2, 36, 22), box(24, 0, 34, 2), box(34, 0, 44, 2)):
        ImageDraw.Draw(img).rectangle(r, fill=ACCENT + (255,))
    elytra_face(img, box(36, 2, 46, 22), mirror=False, seed=3)        # outer
    elytra_face(img, box(24, 2, 34, 22), mirror=True, seed=4)         # inner

    final = img.resize((64 * S, 32 * S), Image.LANCZOS)
    final.save(out_path)

    # preview: texture on a checkerboard + the cape face and an elytra pair enlarged
    prev = Image.new("RGBA", (64 * S, 32 * S + 520), (40, 40, 40, 255))
    chk = Image.new("RGBA", (64 * S, 32 * S))
    cd = ImageDraw.Draw(chk)
    for yy in range(0, 32 * S, 16):
        for xx in range(0, 64 * S, 16):
            cd.rectangle((xx, yy, xx + 15, yy + 15), fill=(70, 70, 70, 255) if (xx + yy) // 16 % 2 else (90, 90, 90, 255))
    chk.alpha_composite(final)
    prev.paste(chk, (0, 0))
    cape = final.crop((1 * S, 1 * S, 11 * S, 17 * S)).resize((10 * S * 2 // 2 * 2 // 2 + 160, 16 * S * 2 // 2 * 2 // 2 + 256))
    prev.alpha_composite(cape.resize((200, 320)), (20, 32 * S + 100))
    wing = final.crop((36 * S, 2 * S, 46 * S, 22 * S)).resize((160, 320))
    prev.alpha_composite(wing.transpose(Image.FLIP_LEFT_RIGHT), (300, 32 * S + 100))
    prev.alpha_composite(wing, (470, 32 * S + 100))
    prev.save(preview_path)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
