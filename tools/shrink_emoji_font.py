#!/usr/bin/env python3
"""
Shrinks the colour emoji font (CBDT/CBLC) by re-rendering every emoji at the size the
keyboard actually draws it: iOS shows keyboard emoji at 32 pt = 96 px on a 3x screen,
the font ships them at 136 px. Images are resized (Lanczos) and saved as palette PNGs.

Usage: python3 tools/shrink_emoji_font.py <in.ttf> <out.ttf> [target_px=96]
Needs: fonttools, Pillow, imagequant (pip install fonttools pillow imagequant)
"""
import io, sys
from fontTools.ttLib import TTFont
from PIL import Image
import imagequant

src, dst = sys.argv[1], sys.argv[2]
target = int(sys.argv[3]) if len(sys.argv) > 3 else 96
f = TTFont(src)
strike_tbl = f["CBLC"].strikes[0]
bst = strike_tbl.bitmapSizeTable
strike = f["CBDT"].strikeData[0]
first = next(iter(strike.values()))
s = target / first.metrics.width
r = lambda v: int(round(v * s))

before = after = 0
for name, g in strike.items():
    data = g.imageData
    before += len(data)
    im = Image.open(io.BytesIO(data)).convert("RGBA")
    w, h = max(1, r(im.width)), max(1, r(im.height))
    small = im.resize((w, h), Image.LANCZOS)
    try:
        q = imagequant.quantize_pil_image(small, dithering_level=1.0, max_colors=256, min_quality=70, max_quality=100)
    except RuntimeError:
        q = small
    b = io.BytesIO(); q.save(b, format="PNG", optimize=True)
    g.imageData = b.getvalue()
    after += len(g.imageData)
    m = g.metrics
    m.width, m.height = w, h
    m.BearingX, m.BearingY, m.Advance = r(m.BearingX), r(m.BearingY), r(m.Advance)

bst.ppemX = bst.ppemY = r(bst.ppemX)
for lm in (bst.hori, bst.vert):
    lm.ascender, lm.descender, lm.widthMax = r(lm.ascender), r(lm.descender), r(lm.widthMax)
f.save(dst)
print(f"images {before/1e6:.1f} MB -> {after/1e6:.1f} MB, ppem {bst.ppemX}")
