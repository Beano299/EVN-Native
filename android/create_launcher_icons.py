#!/usr/bin/env python3
"""Build Android launcher icons from EV Nova's original splash PICT resource."""
import importlib.util
import os
import sys
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
GAME = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "inputs" / "EV Nova"
sys.path.insert(0, str(ROOT / "tools"))
from nova_types import read_rez

spec = importlib.util.spec_from_file_location("evnova_extract_art", ROOT / "site" / "design" / "extract_art.py")
art = importlib.util.module_from_spec(spec)
spec.loader.exec_module(art)

rez_path = GAME / "Nova Files" / "Nova Titles 1.rez"
if not rez_path.is_file():
    raise SystemExit(f"Missing original artwork resource: {rez_path}")
resources = read_rez(rez_path.read_bytes())
splash = next((data for kind, rid, data in resources if kind == "PICT" and rid == 131), None)
if splash is None:
    raise SystemExit("Original EV Nova splash artwork (PICT 131) was not found.")

width, height, rgba = art.decode_pict(splash)
source = Image.frombytes("RGBA", (width, height), bytes(rgba))
# Contain the complete original splash art on a black, square field; do not redraw or replace it.
def square_art(size, safe=False):
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 255))
    max_w = int(size * (0.66 if safe else 1.0))
    max_h = int(size * (0.66 if safe else 1.0))
    scale = min(max_w / source.width, max_h / source.height)
    resized = source.resize((round(source.width * scale), round(source.height * scale)), Image.Resampling.LANCZOS)
    canvas.alpha_composite(resized, ((size - resized.width) // 2, (size - resized.height) // 2))
    return canvas

res = ROOT / "android" / "app" / "src" / "main" / "res"
for density, px in {"mdpi":48, "hdpi":72, "xhdpi":96, "xxhdpi":144, "xxxhdpi":192}.items():
    folder = res / f"mipmap-{density}"
    folder.mkdir(parents=True, exist_ok=True)
    square_art(px).convert("RGB").save(folder / "ic_launcher.png", quality=95)
adaptive = res / "drawable-nodpi"
adaptive.mkdir(parents=True, exist_ok=True)
square_art(432, safe=True).save(adaptive / "ic_launcher_foreground.png")
print(f"Created launcher icons from original PICT 131 ({width}x{height}).")
