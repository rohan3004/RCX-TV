#!/usr/bin/env python3
"""Renders the legacy launcher PNGs and the TV banner from the TV mark (same geometry as
res/drawable/ic_launcher_foreground.xml). Needs Pillow. Run from the repo root:
    python3 tools/make_icons.py
"""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont, ImageChops

RES = Path(__file__).resolve().parent.parent / "android/app/src/main/res"
SS = 4  # supersampling factor
BG_TOP, BG_BOT = (0x1B, 0x1F, 0x27), (0x0F, 0x11, 0x15)
AMBER_TOP, AMBER_BOT = (0x7D, 0xA8, 0xFF), (0x3F, 0x78, 0xF0)  # accent blue gradient (names kept)
STROKE = 2.2  # mark units (24-unit grid)


def vgrad(w, h, top, bot):
    col = Image.new("RGB", (1, h))
    for y in range(h):
        t = y / max(h - 1, 1)
        col.putpixel((0, y), tuple(round(top[i] + (bot[i] - top[i]) * t) for i in range(3)))
    return col.resize((w, h))


def mark_mask(size_px):
    """Alpha mask (L) of the TV mark; the mark's 22x22 unit box (1..23) fills size_px."""
    n = size_px * SS
    k = n / 22.0
    m = Image.new("L", (n, n), 0)
    d = ImageDraw.Draw(m)
    p = lambda x, y: ((x - 1) * k, (y - 1) * k)
    w = STROKE * k
    r = w / 2

    def line(pts):
        pts = [p(*q) for q in pts]
        d.line(pts, fill=255, width=round(w), joint="curve")
        for x, y in (pts[0], pts[-1]):
            d.ellipse((x - r, y - r, x + r, y + r), fill=255)

    # body: stroke centred on the 3..21 x 7..21 rounded rect (corner radius 4.8)
    x0, y0 = p(3, 7)
    x1, y1 = p(21, 21)
    d.rounded_rectangle((x0 - r, y0 - r, x1 + r, y1 + r), radius=4.8 * k + r, fill=255)
    d.rounded_rectangle((x0 + r, y0 + r, x1 - r, y1 - r), radius=max(4.8 * k - r, 1), fill=0)
    line([(17, 3), (12, 7), (7, 3)])  # antenna
    line([(15, 7), (15, 21)])  # speaker divider
    for y in (11, 14, 17):  # speaker dots
        line([(18, y), (18, y)])
    return m.resize((size_px, size_px), Image.LANCZOS)


def amber_mark(size_px):
    m = mark_mask(size_px)
    img = vgrad(size_px, size_px, AMBER_TOP, AMBER_BOT).convert("RGBA")
    img.putalpha(m)
    return img


def icon(px, shape):
    n = px * SS
    pad = round(n * 0.03)
    bg = vgrad(n, n, BG_TOP, BG_BOT).convert("RGBA")
    # very subtle top highlight
    hl = Image.new("L", (1, n))
    for y in range(n):
        hl.putpixel((0, y), max(0, round(14 * (1 - y / (n * 0.55)))))
    hl = hl.resize((n, n))
    bg.paste(Image.new("RGBA", (n, n), (255, 255, 255, 255)), (0, 0), hl)
    mask = Image.new("L", (n, n), 0)
    md = ImageDraw.Draw(mask)
    box = (pad, pad, n - pad, n - pad)
    if shape == "round":
        md.ellipse(box, fill=255)
    else:
        md.rounded_rectangle(box, radius=round((n - 2 * pad) * 0.225), fill=255)
    out = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    out.paste(bg, (0, 0), mask)
    span = round(n * (0.55 if shape == "round" else 0.60))
    mk = amber_mark(span // SS)
    mk = mk.resize((span // SS * SS, span // SS * SS), Image.LANCZOS)
    out.alpha_composite(mk, ((n - mk.width) // 2, (n - mk.height) // 2))
    return out.resize((px, px), Image.LANCZOS)


def banner():
    w, h = 640, 360
    n = SS
    img = vgrad(w, h, BG_TOP, BG_BOT).convert("RGBA")
    hl = Image.new("L", (1, h))
    for y in range(h):
        hl.putpixel((0, y), max(0, round(12 * (1 - y / (h * 0.6)))))
    img.paste(Image.new("RGBA", (w, h), (255, 255, 255, 255)), (0, 0), hl.resize((w, h)))
    mark_px = 165
    mk = amber_mark(mark_px)
    mx = 64
    img.alpha_composite(mk, (mx, (h - mark_px) // 2))
    font = ImageFont.truetype(str(RES / "font/rcx_text_bold.ttf"), 54)
    sub = ImageFont.truetype(str(RES / "font/rcx_text_medium.ttf"), 54)
    d = ImageDraw.Draw(img)
    tx = mx + mark_px + 40
    # "RCX" in white, "Live TV+" in amber, kept on one line
    parts = [("RCX", (245, 245, 247), font), (" - ", (120, 120, 126), sub), ("Live TV+", AMBER_TOP, font)]
    total = sum(d.textlength(t, font=f) for t, _, f in parts)
    avail = w - tx - 40
    if total > avail:
        scale = avail / total
        font = ImageFont.truetype(str(RES / "font/rcx_text_bold.ttf"), int(54 * scale))
        sub = ImageFont.truetype(str(RES / "font/rcx_text_medium.ttf"), int(54 * scale))
        parts = [(t, c, font if f is parts[0][2] or f is parts[2][2] else sub) for t, c, f in parts]
    x = tx
    asc, desc = parts[0][2].getmetrics()
    y = (h - (asc + desc)) // 2
    for t, c, f in parts:
        d.text((x, y), t, font=f, fill=c)
        x += d.textlength(t, font=f)
    return img.convert("RGB")


def main():
    sizes = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for b, px in sizes.items():
        icon(px, "square").save(RES / f"mipmap-{b}/ic_launcher.png")
        icon(px, "round").save(RES / f"mipmap-{b}/ic_launcher_round.png")
    banner().save(RES / "drawable-xhdpi/tv_banner.png")
    print("ok")


if __name__ == "__main__":
    main()
