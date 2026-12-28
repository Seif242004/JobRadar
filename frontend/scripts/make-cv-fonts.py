"""Makes the fonts CV studio draws CVs with: open fonts cut down to Latin text, as plain TrueType.

They have the widths of the fonts most CVs are written in (Carlito for Calibri, Liberation for Arial and
Times New Roman, Caladea for Cambria, Gelasio for Georgia), so a line breaks where it did in the file.

    pip install fonttools brotli
    python make-cv-fonts.py <folder of a Linux font install> <node_modules/@fontsource> <out folder>
"""

import io
import sys
from pathlib import Path

from fontTools.pens.cu2quPen import Cu2QuPen
from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools.subset import Options, Subsetter
from fontTools.ttLib import TTFont, newTable

SYSTEM = {
    "carlito": "crosextra/Carlito",
    "caladea": "crosextra/Caladea",
    "sans": "liberation/LiberationSans",
    "serif": "liberation/LiberationSerif",
}
WEB = {
    "gelasio": ("gelasio", 400),
    "garamond": ("eb-garamond", 400),
    "lato": ("lato", 400),
    "roboto": ("roboto", 400),
    "opensans": ("open-sans", 400),
    "montserrat": ("montserrat", 400),
    "poppins": ("poppins", 400),
    "inter": ("inter", 400),
    "cmu": ("cmu-serif", 500),
}
STYLES = {"r": "Regular", "b": "Bold", "i": "Italic", "bi": "BoldItalic"}
TEXT = [
    *range(0x20, 0x7F), *range(0xA0, 0x180), 0x2BC, 0x2C6, 0x2DA, 0x2DC, *range(0x2010, 0x2016), *range(0x2018, 0x201F),
    0x2020, 0x2022, 0x2026, 0x2030, 0x2032, 0x2039, 0x203A, 0x2044, 0x20AC, 0x2122, 0x2212, 0x2215, 0x2248, 0x2264,
    0x2265, 0x25AA, 0x25CB, 0x25CF, 0x25E6, 0x25A0, 0xFB01, 0xFB02,
]
 
# Marks people decorate lists and headings with; the text fonts have few of them.
SYMBOLS = [ord(c) for c in " ★☆✓✔✗✘✦➢➤➔→⇒■□▪▫◆◇◦○●❖☎✉►▸▶»⌂✆✱"]


def to_truetype(font: TTFont) -> None:
    """Curves as TrueType draws them: the PDF writer embeds one kind of font only."""
    if "glyf" in font:
        return
    order, glyphs, out = font.getGlyphOrder(), font.getGlyphSet(), {}
    for name in order:
        pen = TTGlyphPen(glyphs)
        glyphs[name].draw(Cu2QuPen(pen, 1.0, reverse_direction=True))
        out[name] = pen.glyph()
    font["loca"], font["glyf"] = newTable("loca"), newTable("glyf")
    font["glyf"].glyphOrder, font["glyf"].glyphs = order, out
    maxp = font["maxp"]
    maxp.tableVersion = 0x00010000
    for field in ("maxZones maxTwilightPoints maxStorage maxFunctionDefs maxInstructionDefs maxStackElements "
                  "maxSizeOfInstructions maxComponentElements maxPoints maxContours maxCompositePoints "
                  "maxCompositeContours maxComponentDepth").split():
        setattr(maxp, field, 1 if field == "maxZones" else 0)
    for tag in ("CFF ", "VORG"):
        if tag in font:
            del font[tag]
    font.sfntVersion = "\x00\x01\x00\x00"


def cut(source: Path, target: Path, letters: list[int] = TEXT) -> None:
    font = TTFont(source)
    font.flavor = None
    options = Options()
    options.layout_features = []
    options.hinting = False
    options.notdef_outline = True
    options.name_IDs = [0, 1, 2, 6, 13, 14]
    options.drop_tables += ["GPOS", "GSUB", "GDEF", "kern", "DSIG", "FFTM", "gasp", "STAT", "meta"]
    subsetter = Subsetter(options)
    subsetter.populate(unicodes=letters)
    subsetter.subset(font)
    to_truetype(font)
    data = io.BytesIO()
    font.save(data)
    target.write_bytes(data.getvalue())
    print(target.name, len(data.getvalue()) // 1024, "KB")


def main() -> None:
    system, web, out = (Path(p) for p in sys.argv[1:4])
    for name, path in SYSTEM.items():
        for style, suffix in STYLES.items():
            cut(system / f"{path}-{suffix}.ttf", out / f"{name}-{style}.ttf")
    cut(system / "dejavu/DejaVuSans.ttf", out / "symbols-r.ttf", SYMBOLS)
    for name, (package, regular) in WEB.items():
        for style in STYLES:
            weight = 700 if "b" in style else regular
            slope = "italic" if "i" in style else "normal"
            cut(web / package / "files" / f"{package}-latin-{weight}-{slope}.woff2", out / f"{name}-{style}.ttf")


main()
