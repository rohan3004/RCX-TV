"""Build RCX-TV's text fonts: Inter (Latin) + Anek Devanagari (Hindi), merged per weight.

Inputs (not committed, download Inter 4.0 from https://github.com/rsms/inter/releases):
  INTER_DIR/Inter-{Regular,Medium,SemiBold,Bold}.ttf, INTER_DIR/InterDisplay-Bold.ttf   (extras/ttf in the zip)
  anek_devanagari_{regular,semibold,bold}.ttf in this directory (Devanagari-only subsets of Anek Devanagari, committed)
Output (res/font): rcx_text_{regular,medium,semibold,bold}.ttf and rcx_num_bold.ttf (Inter Display, Latin only,
used with the tnum feature for clocks and channel numbers).
Compose picks a font per weight, not per character, so Latin and Devanagari share one file per weight.
Usage: python build_inter.py /path/to/inter/ttf
"""
import os, sys
from fontTools.ttLib import TTFont
from fontTools.ttLib.scaleUpem import scale_upem
from fontTools import subset
from fontTools.merge import Merger, Options as MergeOptions

HERE = os.path.dirname(os.path.abspath(__file__))
INTER = sys.argv[1]
OUT = os.path.join(HERE, "..", "..", "android", "app", "src", "main", "res", "font")
LATIN = (list(range(0x20, 0x7F)) + list(range(0xA0, 0x100)) + list(range(0x2010, 0x2028)) + [0x2030, 0x2039, 0x203A]
         + [0x20AC, 0x20B9, 0x2122, 0x2190, 0x2191, 0x2192, 0x2193, 0x2212, 0x2022, 0x25CF])
FEATURES = ["kern", "tnum", "ccmp", "locl", "mark", "mkmk", "case", "calt", "liga"]
# weight -> (Inter file, Devanagari source weight)
WEIGHTS = {"regular": ("Inter-Regular", "regular"), "medium": ("Inter-Medium", "regular"),
           "semibold": ("Inter-SemiBold", "semibold"), "bold": ("Inter-Bold", "bold")}


def latin_subset(path, dst):
    f = TTFont(path)
    o = subset.Options()
    o.layout_features = FEATURES
    o.hinting = False
    o.notdef_outline = True
    o.name_IDs = [1, 2, 4, 6]
    o.glyph_names = True
    s = subset.Subsetter(o)
    s.populate(unicodes=LATIN)
    s.subset(f)
    if f["head"].unitsPerEm != 2000:
        scale_upem(f, 2000)
    f.save(dst)


os.makedirs(OUT, exist_ok=True)
for name, (inter, deva) in WEIGHTS.items():
    lat = os.path.join(HERE, f"_lat_{name}.ttf")
    latin_subset(os.path.join(INTER, inter + ".ttf"), lat)
    mo = MergeOptions()
    mo.drop_tables = ["STAT", "gasp", "prep", "fpgm", "cvt ", "meta", "DSIG"]
    merged = Merger(options=mo).merge([lat, os.path.join(HERE, f"anek_devanagari_{deva}.ttf")])
    l = TTFont(lat)
    for a in ("ascent", "descent", "lineGap"):
        setattr(merged["hhea"], a, getattr(l["hhea"], a))
    for a in ("sTypoAscender", "sTypoDescender", "sTypoLineGap", "usWinAscent", "usWinDescent", "usWeightClass"):
        setattr(merged["OS/2"], a, getattr(l["OS/2"], a))
    merged["name"] = l["name"]
    merged["post"].formatType = 3.0
    dst = os.path.join(OUT, f"rcx_text_{name}.ttf")
    merged.save(dst)
    os.remove(lat)
    print(name, os.path.getsize(dst))
num = os.path.join(OUT, "rcx_num_bold.ttf")
latin_subset(os.path.join(INTER, "InterDisplay-Bold.ttf"), num)
print("num", os.path.getsize(num))
