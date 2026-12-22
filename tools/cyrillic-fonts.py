#!/usr/bin/env python3
import os
import re
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

sys.path.insert(0, str(Path(__file__).resolve().parent))
import sscodex  # noqa: E402

GAME_FONTS = Path(sscodex.CORE) / "graphics/fonts"
OUT = Path(__file__).resolve().parent.parent / "mod/graphics/fonts"
TTF_DIR = Path(os.environ.get("SS_FONT_DIR") or next((d for d in ("/usr/share/fonts/TTF", "/usr/share/fonts/truetype/fira",
                                                                  "C:/Windows/Fonts", "/Library/Fonts") if Path(d, "FiraSans-Regular.ttf").is_file()),
                                                       "/usr/share/fonts/TTF"))
PATTERNS = ("insignia", "orbitron")
WEIGHT = os.environ.get("CYR_WEIGHT", "Regular")
GROW = int(os.environ.get("CYR_GROW", "1"))
TRACK = int(os.environ.get("CYR_TRACK", "1"))
GAIN = float(os.environ.get("CYR_GAIN", "1.35"))
EXTRA = [0x0401, 0x0451, 0x2116, 0x00AB, 0x00BB, 0x2014, 0x2013, 0x2026]
CHARS = list(range(0x0410, 0x0450)) + EXTRA


def ttf_for(name):
    n = name.lower()
    if "bold" in n:
        return TTF_DIR / "FiraSans-Bold.ttf"
    if n.startswith("orbitron"):
        return TTF_DIR / "FiraSans-SemiBold.ttf"
    return TTF_DIR / f"FiraSans-{WEIGHT}.ttf"


def parse(path):
    text = path.read_text(encoding="utf-8")
    chars = {}
    for line in text.splitlines():
        if line.startswith("char "):
            d = dict(re.findall(r"(\w+)=(-?\d+)", line))
            chars[int(d["id"])] = {k: int(v) for k, v in d.items()}
    common = dict(re.findall(r"(\w+)=(-?\d+)", re.search(r"^common .*$", text, re.M).group(0)))
    page = re.search(r'^page id=0 file="([^"]+)"', text, re.M).group(1)
    return text, chars, {k: int(v) for k, v in common.items()}, page


def fit_size(ttf, cap_height, probe="Н"):
    lo, hi = 4, 120
    best = lo
    while lo <= hi:
        mid = (lo + hi) // 2
        f = ImageFont.truetype(str(ttf), mid)
        x0, y0, x1, y1 = f.getbbox(probe, anchor="ls")
        if -y0 <= cap_height:
            best = mid
            lo = mid + 1
        else:
            hi = mid - 1
    return ImageFont.truetype(str(ttf), best)


def pow2(n):
    p = 1
    while p < n:
        p *= 2
    return p


def patch(fnt_path):
    text, chars, common, page = parse(fnt_path)
    ref = chars.get(ord("H")) or chars.get(ord("A"))
    if ref is None:
        return None
    upper = fit_size(ttf_for(fnt_path.stem), ref["height"] + GROW)
    xref = chars.get(ord("x"))
    lower = fit_size(ttf_for(fnt_path.stem), xref["height"] + GROW, "х") if xref else upper
    todo = [c for c in CHARS if c not in chars]
    glyphs = []
    for c in todo:
        ch = chr(c)
        font = lower if 0x0430 <= c <= 0x045F else upper
        x0, y0, x1, y1 = font.getbbox(ch, anchor="ls")
        w, h = max(1, x1 - x0), max(1, y1 - y0)
        img = Image.new("L", (w, h), 0)
        ImageDraw.Draw(img).text((-x0, -y0), ch, font=font, fill=255, anchor="ls")
        img = img.point(lambda v: min(255, round(v * GAIN)))
        glyphs.append((c, img, x0, y0, max(1, round(font.getlength(ch)) - TRACK)))
    src = Image.open(GAME_FONTS / page).convert("RGBA")
    W, H = src.size
    x = y = 1
    row = 0
    placed = []
    for c, img, x0, y0, adv in glyphs:
        if x + img.width + 1 > W:
            x = 1
            y += row + 1
            row = 0
        placed.append((c, img, x, y, x0, y0, adv))
        x += img.width + 1
        row = max(row, img.height)
    extra_h = y + row + 1
    newH = pow2(H + extra_h)
    out = Image.new("RGBA", (W, newH), (0, 0, 0, 0))
    out.paste(src, (0, 0))
    lines = []
    for c, img, gx, gy, x0, y0, adv in placed:
        a = img
        tile = Image.merge("RGBA", (a, a, a, a))
        out.paste(tile, (gx, H + gy))
        lines.append(
            f"char id={c:<4} x={gx:<5} y={H + gy:<5} width={img.width:<5} height={img.height:<5} "
            f"xoffset={x0:<5} yoffset={common['base'] + y0:<5} xadvance={adv:<5} page=0  chnl=15"
        )
    OUT.mkdir(parents=True, exist_ok=True)
    out.save(OUT / page)
    new = re.sub(r"scaleH=\d+", f"scaleH={newH}", text, count=1)
    new = re.sub(r"chars count=\d+", f"chars count={len(chars) + len(lines)}", new, count=1)
    m = list(re.finditer(r"^char .*$", new, re.M))[-1]
    new = new[: m.end()] + "\n" + "\n".join(lines) + new[m.end():]
    (OUT / fnt_path.name).write_text(new, encoding="utf-8")
    return len(lines), upper.size, lower.size, newH


def main():
    for f in sorted(GAME_FONTS.glob("*.fnt")):
        if not f.stem.startswith(PATTERNS):
            continue
        r = patch(f)
        print(f.name, r)


if __name__ == "__main__":
    sys.exit(main())
