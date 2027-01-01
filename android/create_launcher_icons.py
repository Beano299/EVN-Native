#!/usr/bin/env python3
"""Build Android launcher icons from the EVN-Native project logo.

The silver outer frame is shifted to cyan/teal and the orange planetary
horizon to a darker teal. The EV/NOVA lettering and all other artwork
(stars, dark space, shadows and white NATIVE lettering) are preserved.
"""
from pathlib import Path
from PIL import Image, ImageFilter
import colorsys
import math

ROOT = Path(__file__).resolve().parents[1]
logo_path = ROOT / "android" / "app" / "src" / "main" / "assets" / "launcher" / "evn_native_logo.png"
if not logo_path.is_file():
    raise SystemExit(f"Missing EVN-Native launcher logo: {logo_path}")

logo = Image.open(logo_path).convert("RGBA")
pixels = logo.load()
width, height = logo.size

# Recolour only the thin silver rounded-square rim. The geometric distance
# test follows the rounded rectangle rather than affecting the white title.
cx, cy = width / 2, height / 2
half_w, half_h = width * 0.405, height * 0.405
radius = width * 0.18
for y in range(height):
    for x in range(width):
        r, g, b, a = pixels[x, y]
        if a == 0:
            continue
        nx, ny = abs(x + 0.5 - cx), abs(y + 0.5 - cy)
        qx, qy = max(nx - (half_w - radius), 0), max(ny - (half_h - radius), 0)
        outside = math.hypot(qx, qy) + min(max(nx - (half_w - radius), ny - (half_h - radius)), 0) - radius
        # Rim is a neutral, mid/high-value stroke close to the rounded edge.
        if abs(outside) <= width * 0.015:
            h, s, v = colorsys.rgb_to_hsv(r / 255, g / 255, b / 255)
            if s < 0.30 and 0.28 < v < 0.92:
                nr, ng, nb = colorsys.hsv_to_rgb(0.515, max(0.28, s * 0.75 + 0.28), min(1.0, v * 0.96))
                pixels[x, y] = (round(nr * 255), round(ng * 255), round(nb * 255), a)

# Give the small NATIVE wordmark slightly heavier strokes so it remains legible
# after Android downsizes the icon. Only the lettering's tight lower-centre
# region is processed; the surrounding planet and shadows remain untouched.
wordmark = logo.crop((285, 765, 745, 870))
wordmark_mask = Image.new("L", wordmark.size, 0)
wordmark_pixels = wordmark.load()
mask_pixels = wordmark_mask.load()
for wy in range(wordmark.height):
    for wx in range(wordmark.width):
        wr, wg, wb, wa = wordmark_pixels[wx, wy]
        wh, ws, wv = colorsys.rgb_to_hsv(wr / 255, wg / 255, wb / 255)
        if wa > 0 and ws < 0.34 and wv > 0.62:
            mask_pixels[wx, wy] = 255
wordmark_mask = wordmark_mask.filter(ImageFilter.MaxFilter(5))
wordmark_overlay = Image.new("RGBA", wordmark.size, (248, 250, 252, 0))
wordmark_overlay.putalpha(wordmark_mask)
logo.alpha_composite(wordmark_overlay, (285, 765))
pixels = logo.load()

# Turn the orange planetary glow/horizon into a deeper cyan/teal gradient.
# Limit the mask to the lower section so warm highlights elsewhere are untouched.
for y in range(int(height * 0.70), height):
    for x in range(width):
        r, g, b, a = pixels[x, y]
        if a == 0:
            continue
        h, s, v = colorsys.rgb_to_hsv(r / 255, g / 255, b / 255)
        if 0.025 <= h <= 0.13 and s > 0.42 and v > 0.25:
            # Preserve the original light-to-dark shading while shifting hue.
            teal_v = min(0.88, v * 0.78)
            teal_s = min(0.95, max(0.55, s * 0.92))
            nr, ng, nb = colorsys.hsv_to_rgb(0.515, teal_s, teal_v)
            pixels[x, y] = (round(nr * 255), round(ng * 255), round(nb * 255), a)

def square_logo(size, safe=False):
    # Keep the logo artwork intact; contain it on a dark square field.
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 255))
    limit = int(size * (0.66 if safe else 0.88))
    scale = min(limit / logo.width, limit / logo.height)
    resized = logo.resize(
        (max(1, round(logo.width * scale)), max(1, round(logo.height * scale))),
        Image.Resampling.LANCZOS,
    )
    canvas.alpha_composite(resized, ((size - resized.width) // 2, (size - resized.height) // 2))
    return canvas

res = ROOT / "android" / "app" / "src" / "main" / "res"
for density, px in {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}.items():
    folder = res / f"mipmap-{density}"
    folder.mkdir(parents=True, exist_ok=True)
    square_logo(px).convert("RGB").save(folder / "ic_launcher.png", quality=95)

adaptive = res / "drawable-nodpi"
adaptive.mkdir(parents=True, exist_ok=True)
square_logo(432, safe=True).save(adaptive / "ic_launcher_foreground.png")
print(f"Created recoloured Android launcher icons from {logo_path.name} ({logo.width}x{logo.height}).")
