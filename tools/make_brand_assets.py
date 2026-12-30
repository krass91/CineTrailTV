"""Generates launcher icons and the Android TV banner for CineTrail TV."""
from __future__ import annotations

import math
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "app" / "src" / "main" / "res"
FONT_BOLD = RES / "font" / "montserrat_bold.ttf"
FONT_REG = RES / "font" / "onest_variable.ttf"

GOLD_LIGHT = (255, 218, 122)
GOLD = (245, 196, 81)
GOLD_DEEP = (214, 153, 40)
BG = (7, 8, 13)
WHITE = (248, 247, 243)
MUTED = (180, 184, 198)
RED = (255, 66, 84)


def lerp(a: int, b: int, t: float) -> int:
    return int(round(a + (b - a) * t))


def gradient(size: tuple[int, int], top: tuple[int, int, int], bottom: tuple[int, int, int]) -> Image.Image:
    w, h = size
    img = Image.new("RGB", size, top)
    px = img.load()
    for y in range(h):
        t = y / max(1, h - 1)
        c = (lerp(top[0], bottom[0], t), lerp(top[1], bottom[1], t), lerp(top[2], bottom[2], t))
        for x in range(w):
            px[x, y] = c
    return img


def radial_glow(img: Image.Image, center: tuple[float, float], radius: float, color: tuple[int, int, int], strength: int = 120) -> None:
    w, h = img.size
    glow = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(glow)
    steps = 36
    for i in range(steps, 0, -1):
        r = radius * i / steps
        a = int(strength * (1 - i / steps) ** 2.1)
        d.ellipse((center[0] - r, center[1] - r, center[0] + r, center[1] + r), fill=(*color, a))
    glow = glow.filter(ImageFilter.GaussianBlur(radius * 0.08))
    img.alpha_composite(glow)


def emblem(size: int, with_plate: bool = False) -> Image.Image:
    """Gold ring + play triangle emblem rendered at 4x and downsampled."""
    s = size * 4
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    cx = cy = s / 2

    if with_plate:
        plate = Image.new("RGBA", (s, s), (0, 0, 0, 0))
        pd = ImageDraw.Draw(plate)
        pd.rounded_rectangle((s * 0.045, s * 0.045, s * 0.955, s * 0.955), radius=s * 0.23, fill=(*BG, 255))
        img.alpha_composite(plate)

    # soft gold glow
    glow = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    gd.ellipse((cx - s * 0.40, cy - s * 0.40, cx + s * 0.40, cy + s * 0.40), fill=(245, 180, 50, 105))
    glow = glow.filter(ImageFilter.GaussianBlur(s * 0.055))
    img.alpha_composite(glow)

    # outer disc gradient
    mask = Image.new("L", (s, s), 0)
    md = ImageDraw.Draw(mask)
    outer = s * 0.335
    md.ellipse((cx - outer, cy - outer, cx + outer, cy + outer), fill=255)
    grad = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    gpx = grad.load()
    span = outer * 2
    for y in range(int(cy - outer) - 1, int(cy + outer) + 2):
        for x in range(int(cx - outer) - 1, int(cx + outer) + 2):
            if 0 <= x < s and 0 <= y < s:
                t = max(0.0, min(1.0, ((x - (cx - outer)) * 0.35 + (y - (cy - outer)) * 0.65) / span))
                gpx[x, y] = (lerp(GOLD_LIGHT[0], GOLD_DEEP[0], t), lerp(GOLD_LIGHT[1], GOLD_DEEP[1], t), lerp(GOLD_LIGHT[2], GOLD_DEEP[2], t), 255)
    img.paste(grad, (0, 0), mask)

    # dark inner disc
    inner = s * 0.268
    d = ImageDraw.Draw(img)
    d.ellipse((cx - inner, cy - inner, cx + inner, cy + inner), fill=(11, 13, 20, 255))
    # thin highlight along the inner rim
    d.ellipse((cx - inner, cy - inner, cx + inner, cy + inner), outline=(255, 236, 180, 100), width=max(1, int(s * 0.008)))

    # play triangle with slightly warm white fill
    t_r = inner * 0.88
    pts = [
        (cx - t_r * 0.50, cy - t_r * 0.70),
        (cx - t_r * 0.50, cy + t_r * 0.70),
        (cx + t_r * 0.76, cy),
    ]
    d.polygon(pts, fill=(*WHITE, 255))
    # tiny accent stroke inside triangle to keep it crisp after downscale
    d.line([pts[0], pts[2], pts[1]], fill=(255, 255, 255, 255), width=max(2, int(s * 0.012)), joint="curve")

    return img.resize((size, size), Image.LANCZOS)


def rounded_mask(size: int, radius_ratio: float = 0.22) -> Image.Image:
    m = Image.new("L", (size, size), 0)
    d = ImageDraw.Draw(m)
    d.rounded_rectangle((0, 0, size - 1, size - 1), radius=int(size * radius_ratio), fill=255)
    return m


def icon_image(size: int, round_icon: bool = False) -> Image.Image:
    s = size * 4
    bg = Image.new("RGBA", (s, s), (0, 0, 0, 255))
    grad = gradient((s, s), (18, 21, 33), (5, 6, 10)).convert("RGBA")
    bg.alpha_composite(grad)
    radial_glow(bg, (s * 0.30, s * 0.24), s * 0.62, (245, 190, 75), 75)
    radial_glow(bg, (s * 0.82, s * 0.86), s * 0.55, (50, 82, 160), 42)
    # faint film perforations down the sides
    d = ImageDraw.Draw(bg)
    hole = (255, 255, 255, 15)
    for i in range(6):
        y = s * (0.11 + i * 0.156)
        d.rounded_rectangle((s * 0.055, y, s * 0.115, y + s * 0.055), radius=s * 0.014, fill=hole)
        d.rounded_rectangle((s * 0.885, y, s * 0.945, y + s * 0.055), radius=s * 0.014, fill=hole)
    bg.alpha_composite(emblem(int(s * 0.72), with_plate=False), (int(s * 0.14), int(s * 0.14)))
    out = bg.resize((size, size), Image.LANCZOS)
    mask = Image.new("L", (size, size), 0)
    md = ImageDraw.Draw(mask)
    if round_icon:
        md.ellipse((0, 0, size - 1, size - 1), fill=255)
    else:
        md.rounded_rectangle((0, 0, size - 1, size - 1), radius=int(size * 0.22), fill=255)
    out.putalpha(mask)
    return out


def draw_tracked(draw: ImageDraw.ImageDraw, xy: tuple[float, float], text: str, font: ImageFont.FreeTypeFont, fill, tracking: float = 0.0) -> float:
    x, y = xy
    for ch in text:
        draw.text((x, y), ch, font=font, fill=fill)
        x += draw.textlength(ch, font=font) + tracking
    return x


def tracked_width(draw: ImageDraw.ImageDraw, text: str, font: ImageFont.FreeTypeFont, tracking: float = 0.0) -> float:
    return sum(draw.textlength(ch, font=font) for ch in text) + tracking * max(0, len(text) - 1)


def make_banner() -> Image.Image:
    w, h = 1280, 720  # 2x for a crisp 640x360 xhdpi asset
    bg = gradient((w, h), (14, 17, 28), (5, 6, 10)).convert("RGBA")
    radial_glow(bg, (w * 0.17, h * 0.50), h * 0.74, (245, 185, 65), 112)
    radial_glow(bg, (w * 0.95, h * 1.05), h * 0.58, (50, 78, 160), 50)

    # decorative concentric rings and film perforations on the far right
    deco = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    dd = ImageDraw.Draw(deco)
    for r, a in ((h * 0.62, 26), (h * 0.80, 20), (h * 0.98, 15)):
        dd.ellipse((w * 0.94 - r, h * 0.52 - r, w * 0.94 + r, h * 0.52 + r), outline=(245, 196, 81, a), width=3)
    for i in range(6):
        y = h * (0.09 + i * 0.148)
        dd.rounded_rectangle((w * 0.965, y, w * 0.965 + 22, y + 42), radius=10, fill=(255, 255, 255, 18))
    bg.alpha_composite(deco)

    # emblem
    em = emblem(292)
    bg.alpha_composite(em, (72, int((h - 292) / 2)))

    d = ImageDraw.Draw(bg)
    title_font = ImageFont.truetype(str(FONT_BOLD), 116)
    tv_font = ImageFont.truetype(str(FONT_BOLD), 116)
    tag_font = ImageFont.truetype(str(FONT_REG), 31)
    sub_font = ImageFont.truetype(str(FONT_BOLD), 28)
    live_font = ImageFont.truetype(str(FONT_BOLD), 24)

    x0 = 388
    y0 = 206
    title_w = draw_tracked(d, (x0, y0), "CINETRAIL", title_font, WHITE, 1.5)
    draw_tracked(d, (title_w + 24, y0), "TV", tv_font, GOLD, 1.5)

    # gold underline
    d.rounded_rectangle((x0 + 4, y0 + 142, x0 + 300, y0 + 150), radius=4, fill=GOLD)

    tag_text = "НОВИТЕ ФИЛМОВИ ТРЕЙЛЪРИ"
    # shrink tagline if the font happens to be wider than planned
    track = 3.6
    while tracked_width(d, tag_text, tag_font, track) > w - x0 - 58 and tag_font.size > 20:
        tag_font = ImageFont.truetype(str(FONT_REG), tag_font.size - 1)
    draw_tracked(d, (x0 + 4, y0 + 178), tag_text, tag_font, MUTED, track)

    sub_text = "ЕФИР  2026  →  1950"
    draw_tracked(d, (x0 + 4, y0 + 238), sub_text, sub_font, GOLD, 3.2)

    # LIVE pill top right
    live_text = "В ЕФИРА"
    lw = tracked_width(d, live_text, live_font, 1.8)
    pill_w = lw + 78
    px1 = w - 46
    px0 = px1 - pill_w
    py0, py1 = 38, 94
    d.rounded_rectangle((px0, py0, px1, py1), radius=28, fill=(22, 14, 18, 205), outline=(255, 66, 84, 170), width=2)
    d.ellipse((px0 + 24, py0 + 19, px0 + 45, py0 + 40), fill=RED)
    draw_tracked(d, (px0 + 57, py0 + 18), live_text, live_font, WHITE, 1.8)

    out = bg.resize((640, 360), Image.LANCZOS).convert("RGB")
    return out


def main() -> None:
    sizes = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for folder, size in sizes.items():
        d = RES / f"mipmap-{folder}"
        d.mkdir(parents=True, exist_ok=True)
        icon_image(size, round_icon=False).save(d / "ic_launcher.png")
        icon_image(size, round_icon=True).save(d / "ic_launcher_round.png")

    # Adaptive icon foreground (432x432 @ xxxhdpi, content safely inside the 66dp mask).
    fg_size = 432
    fg = Image.new("RGBA", (fg_size * 2, fg_size * 2), (0, 0, 0, 0))
    fg.alpha_composite(emblem(int(fg_size * 2 * 0.58)), (int(fg_size * 2 * 0.21), int(fg_size * 2 * 0.21)))
    fg = fg.resize((fg_size, fg_size), Image.LANCZOS)
    (RES / "mipmap-xxxhdpi").mkdir(parents=True, exist_ok=True)
    fg.save(RES / "mipmap-xxxhdpi" / "ic_launcher_foreground.png")

    banner_dir = RES / "drawable-xhdpi"
    banner_dir.mkdir(parents=True, exist_ok=True)
    banner = make_banner()
    banner.save(banner_dir / "tv_banner.png")
    # A larger copy helps some TV launchers that request xxhdpi assets.
    banner_xx = RES / "drawable-xxhdpi"
    banner_xx.mkdir(parents=True, exist_ok=True)
    banner.resize((960, 540), Image.LANCZOS).save(banner_xx / "tv_banner.png")

    banner.save(ROOT / "screenshots" / "banner_preview.png")
    print("Brand assets generated.")


if __name__ == "__main__":
    main()

