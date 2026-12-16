# Regenerate with: python3 scripts/draw-icons.py public/icons
"""Renders JobRadar's radar icon (same shapes as public/favicon.svg) to PNG with PIL."""
import math, sys
from PIL import Image, ImageDraw

def hexc(h, a=255):
    h = h.lstrip('#'); return tuple(int(h[i:i+2], 16) for i in (0, 2, 4)) + (a,)

def draw(size, maskable, out):
    ss = 4; S = size * ss
    img = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    # 32-unit artwork; a maskable icon keeps it inside the central 80% safe zone on a full bleed.
    if maskable:
        d.rectangle([0, 0, S, S], fill=hexc('#0a1524'))
        k = S * 0.66 / 32; off = (S - 32 * k) / 2
    else:
        k = S / 32; off = 0
    P = lambda x, y: (off + x * k, off + y * k)
    def circle(cx, cy, r, **kw):
        x0, y0 = P(cx - r, cy - r); x1, y1 = P(cx + r, cy + r); d.ellipse([x0, y0, x1, y1], **kw)
    if not maskable:
        circle(16, 16, 15, fill=hexc('#0a1524'))
    w = max(1, round(1.25 * k))
    circle(16, 16, 10, outline=hexc('#24425f'), width=w)
    circle(16, 16, 14.2, outline=hexc('#24425f'), width=w)
    # Sweep wedge from 12 o'clock (angle -90) to the line end at (27.5, 7.2).
    end = math.degrees(math.atan2(7.2 - 16, 27.5 - 16))
    layer = Image.new('RGBA', (S, S), (0, 0, 0, 0)); ld = ImageDraw.Draw(layer)
    x0, y0 = P(1.5, 1.5); x1, y1 = P(30.5, 30.5)
    ld.pieslice([x0, y0, x1, y1], -90, end, fill=hexc('#2fc1b4', int(255 * 0.35)))
    img = Image.alpha_composite(img, layer); d = ImageDraw.Draw(img)
    d.line([P(16, 16), P(27.5, 7.2)], fill=hexc('#2fc1b4'), width=max(1, round(1.5 * k)))
    r = 0.75 * k
    for (x, y) in (P(16, 16), P(27.5, 7.2)):
        d.ellipse([x - r, y - r, x + r, y + r], fill=hexc('#2fc1b4'))
    circle(20.5, 11.5, 2.4, fill=hexc('#ff6884'))
    img.resize((size, size), Image.LANCZOS).save(out, optimize=True)

outdir = sys.argv[1]
for s in (192, 512):
    draw(s, False, f'{outdir}/icon-{s}.png')
    draw(s, True, f'{outdir}/icon-maskable-{s}.png')
draw(180, True, f'{outdir}/apple-touch-icon.png')
