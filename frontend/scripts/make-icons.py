"""Draws JobRadar's mark as favicon.svg and the PWA PNG icons.

The numbers repeat src/components/domain/mark.ts; change both together.
Run from frontend/: python3 scripts/make-icons.py
"""
import math
import numpy as np
from PIL import Image, ImageDraw

TILE = (26, 22, 19)
GREEN = (240, 104, 74)  # the vermilion signal
LINE = (255, 139, 112)
BLIP = (255, 241, 230)
OUTER, INNER, STROKE = 11.5, 6.25, 1.5
SWEEP, TRAIL = 45, 80
BLIP_AT = (22, 8.6, 1.6)
STEPS = 8


def point(bearing, r, c=16.0):
    a = math.radians(bearing)
    return c + r * math.sin(a), c - r * math.cos(a)


def slices():
    """Nested slices that all end on the sweep line, so they add up to a ramp with no seams."""
    start = SWEEP - TRAIL
    step = TRAIL / STEPS
    for i in range(STEPS):
        yield start + i * step, SWEEP, round(0.07 * (i + 1) / STEPS + 0.035, 3)


def svg():
    def sector(a, b, r):
        x0, y0 = point(a, r)
        x1, y1 = point(b, r)
        return f"M16 16L{x0:.2f} {y0:.2f}A{r} {r} 0 0 1 {x1:.2f} {y1:.2f}Z"

    lx, ly = point(SWEEP, OUTER)
    bx, by = point(BLIP_AT[0], BLIP_AT[1])
    parts = [f'<rect width="32" height="32" rx="7.5" fill="#1a1613"/>']
    parts += [f'<path d="{sector(a, b, OUTER)}" fill="#f0684a" opacity="{o}"/>' for a, b, o in slices()]
    parts += [
        f'<circle cx="16" cy="16" r="{OUTER}" fill="none" stroke="#f0684a" stroke-opacity="0.5" stroke-width="{STROKE}"/>',
        f'<circle cx="16" cy="16" r="{INNER}" fill="none" stroke="#f0684a" stroke-opacity="0.3" stroke-width="{STROKE}"/>',
        f'<path d="M16 16L{lx:.2f} {ly:.2f}" stroke="#ff8b70" stroke-width="{STROKE}" stroke-linecap="round"/>',
        '<circle cx="16" cy="16" r="1.6" fill="#ff8b70"/>',
        f'<circle cx="{bx:.2f}" cy="{by:.2f}" r="{BLIP_AT[2]}" fill="#fff1e6"/>',
    ]
    return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 32 32">\n  ' + "\n  ".join(parts) + "\n</svg>\n"


def png(size, scale=1.0, rounded=True):
    """scale < 1 shrinks the mark inside a full-bleed tile (maskable icons keep a safe zone)."""
    ss = 8
    big = size * ss
    u = big / 32.0
    img = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    if rounded:
        d.rounded_rectangle([0, 0, big - 1, big - 1], radius=7.5 * u, fill=TILE + (255,))
    else:
        d.rectangle([0, 0, big, big], fill=TILE + (255,))

    def to(xy):
        x, y = xy
        return ((16 + (x - 16) * scale) * u, (16 + (y - 16) * scale) * u)

    def overlay(draw_fn, alpha):
        layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
        draw_fn(ImageDraw.Draw(layer))
        a = layer.getchannel("A").point(lambda v: int(v * alpha))
        layer.putalpha(a)
        img.alpha_composite(layer)

    c = 16 * u
    # The afterglow as a smooth angular ramp (the SVG approximates it with slices).
    ys, xs = np.mgrid[0:big, 0:big] + 0.5
    dx, dy = xs - c, ys - c
    bearing = (np.degrees(np.arctan2(dx, -dy)) + 360) % 360
    lag = (SWEEP - bearing) % 360
    ramp = np.clip(1 - lag / TRAIL, 0, 1) ** 1.6 * 0.5
    inside = np.clip(OUTER * scale * u - np.hypot(dx, dy) + 0.5, 0, 1)
    glow = Image.new("RGBA", img.size, GREEN + (0,))
    glow.putalpha(Image.fromarray((ramp * inside * 255).astype(np.uint8)))
    img.alpha_composite(glow)
    for r, o in ((OUTER, 0.5), (INNER, 0.3)):
        rr = r * scale * u
        w = max(1, round(STROKE * scale * u))
        overlay(lambda dr: dr.ellipse([c - rr - w / 2, c - rr - w / 2, c + rr + w / 2, c + rr + w / 2], outline=GREEN + (255,), width=w), o)
    w = max(1, round(STROKE * scale * u))
    d.line([to((16, 16)), to(point(SWEEP, OUTER))], fill=LINE + (255,), width=w)
    ex, ey = to(point(SWEEP, OUTER))
    d.ellipse([ex - w / 2, ey - w / 2, ex + w / 2, ey + w / 2], fill=LINE + (255,))
    rc = 1.6 * scale * u
    d.ellipse([c - rc, c - rc, c + rc, c + rc], fill=LINE + (255,))
    bx, by = to(point(BLIP_AT[0], BLIP_AT[1]))
    rb = BLIP_AT[2] * scale * u
    d.ellipse([bx - rb, by - rb, bx + rb, by + rb], fill=BLIP + (255,))
    return img.resize((size, size), Image.LANCZOS)


if __name__ == "__main__":
    open("public/favicon.svg", "w").write(svg())
    png(180, rounded=False).save("public/icons/apple-touch-icon.png")
    png(192).save("public/icons/icon-192.png")
    png(512).save("public/icons/icon-512.png")
    png(192, scale=0.72, rounded=False).save("public/icons/icon-maskable-192.png")
    png(512, scale=0.72, rounded=False).save("public/icons/icon-maskable-512.png")
    print("ok")
