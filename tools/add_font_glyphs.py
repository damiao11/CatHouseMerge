"""Add any CJK characters used by the app's text that the bundled Noto Sans SC subset lacks.

The shipped app/src/main/res/font/noto_sans_sc.ttf is a ~1.8k-character subset (weight 400,
TrueType outlines). When new UI text uses a character outside the subset, Android falls back to
the system font for just that glyph, which looks visibly different (e.g. 焕 in 门廊焕新计划).

This script scans app/src/main and core/src/main for CJK characters, takes the missing ones from
Noto Sans CJK SC Regular (same Source Han Sans design; Android Studio ships it with layoutlib),
converts the cubic outlines to quadratic and appends them to the subset in place.

Usage (needs fonttools):  python3 tools/add_font_glyphs.py [--check]
"""
import pathlib
import sys

from fontTools.pens.cu2quPen import Cu2QuPen
from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools.ttLib import TTCollection, TTFont

ROOT = pathlib.Path(__file__).resolve().parent.parent
TARGET = ROOT / "app/src/main/res/font/noto_sans_sc.ttf"
SOURCE = pathlib.Path("/Applications/Android Studio.app/Contents/plugins/design-tools/resources/layoutlib/data/fonts/NotoSansCJK-Regular.ttc")
SCAN = [ROOT / "app/src/main", ROOT / "core/src/main"]
SUFFIXES = {".kt", ".json", ".xml", ".txt", ".csv"}


def used_chars():
    chars = set()
    for base in SCAN:
        for p in base.rglob("*"):
            if p.is_file() and p.suffix in SUFFIXES and "licenses" not in p.parts:
                chars.update(ch for ch in p.read_text(errors="ignore") if ord(ch) >= 0x2E80)
    return chars


def main():
    font = TTFont(TARGET)
    cmap = font.getBestCmap()
    missing = sorted(ch for ch in used_chars() if ord(ch) not in cmap)
    if "--check" in sys.argv:
        print("missing:", "".join(missing) or "none")
        sys.exit(1 if missing else 0)
    if not missing:
        print("nothing to add")
        return

    src = next(f for f in TTCollection(str(SOURCE)).fonts if f["name"].getDebugName(4) == "Noto Sans CJK SC Regular")
    src_cmap, src_glyphs = src.getBestCmap(), src.getGlyphSet()
    src_vmtx = src["vmtx"] if "vmtx" in src else None

    glyf, hmtx = font["glyf"], font["hmtx"]
    vmtx = font["vmtx"] if "vmtx" in font else None
    order = list(font.getGlyphOrder())
    added = []
    for ch in missing:
        src_name = src_cmap.get(ord(ch))
        if src_name is None:
            print(f"skip {ch}: not in source font")
            continue
        name = f"uni{ord(ch):04X}"
        pen = TTGlyphPen(None)
        src_glyphs[src_name].draw(Cu2QuPen(pen, max_err=1.0, reverse_direction=True))
        glyph = pen.glyph()
        glyph.recalcBounds(glyf)
        glyf.glyphs[name] = glyph
        order.append(name)
        hmtx[name] = (src["hmtx"][src_name][0], glyph.xMin if glyph.numberOfContours else 0)
        if vmtx is not None:
            vmtx[name] = src_vmtx[src_name] if src_vmtx is not None else (1000, 0)
        for table in font["cmap"].tables:
            if table.isUnicode():
                table.cmap[ord(ch)] = name
        added.append(ch)
    font.setGlyphOrder(order)
    glyf.glyphOrder = order
    font["maxp"].numGlyphs = len(order)
    font.save(TARGET)
    print("added:", "".join(added))


if __name__ == "__main__":
    main()
