#!/usr/bin/env python3
"""Build Android launcher icons from the EVN-Native project logo."""
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
logo_path = ROOT / "android" / "app" / "src" / "main" / "assets" / "launcher" / "evn_native_logo.png"
if not logo_path.is_file():
    raise SystemExit(f"Missing EVN-Native launcher logo: {logo_path}")

logo = Image.open(logo_path).convert("RGBA")

def square_logo(size, safe=False):
    # Keep the original logo artwork intact; contain it on a dark square field.
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 255))
    limit = int(size * (0.66 if safe else 0.88))
    scale = min(limit / logo.width, limit / logo.height)
    resized = logo.resize(
        (max(1, round(logo.width * scale)), max(1, round(logo.height * scale))),
        Image.Resampling.LANCZOS,
    )
    canvas.alpha_composite(resized, ((size - resized.width) // 2, (size - resized.height) // 2))
    return canvas

res = ROOT / "android" / "app / "src" / "main" / "res"
for density, px in {"mdpi":48, "hdpi":72, "xhdpi":96, "xxhdpi":144, "xxxhdpi":192}.items():
    folder = res / f"mipmap-{density}"
    folder.mkdir(parents=True, exist_ok=True)
    square_logo(px).convert("RGB").save(folder / "ic_launcher.png", quality=95)

adaptive = res / "drawable-nodpi"
adaptive.mkdir(parents=True, exist_ok=True)
square_logo(432, safe=True).save(adaptive / "ic_launcher_foreground.png")
print(f"Created Android launcher icons from {logo_path.name} ({logo.width}x{logo.height}).")
