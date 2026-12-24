#!/usr/bin/env python3
"""Build Android and iOS launcher icons from the root icon.png artwork.

Crops the inner dark tile out of icon.png, drops the metallic rim and sage corners by compositing
the interior over a solid navy square through an inset rounded-rectangle mask, then writes:
  - Android legacy mipmaps (square + round) and adaptive foreground / monochrome drawables
  - adaptive icon XML in mipmap-anydpi-v26 and values/colors.xml
  - iOS AppIcon.appiconset (1024x1024 RGB, no alpha) and asset catalog Contents.json files
"""

from __future__ import annotations

import json
from pathlib import Path
from statistics import median

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app/src/main/res"

LEGACY_DENSITIES = {
    "mdpi": 48,
    "hdpi": 72,
    "xhdpi": 96,
    "xxhdpi": 144,
    "xxxhdpi": 192,
}

BACALAH_INK_950 = "#061014"


def sample_interior_navy(crop: Image.Image) -> tuple[int, int, int]:
    """Median colour of a clean interior navy patch near the left edge (away from the cat glow)."""
    patch = crop.crop((40, 680, 70, 730))
    px = patch.load()
    pixels = [px[x, y] for x in range(patch.width) for y in range(patch.height)]
    r = int(median(p[0] for p in pixels))
    g = int(median(p[1] for p in pixels))
    b = int(median(p[2] for p in pixels))
    return (r, g, b)


def hex_color(rgb: tuple[int, int, int]) -> str:
    return "#{:02X}{:02X}{:02X}".format(*rgb)


def build_square_tile(navy: tuple[int, int, int]) -> Image.Image:
    source = Image.open(ROOT / "icon.png").convert("RGBA")
    crop = source.crop((320, 320, 1728, 1728))
    size = crop.width  # 1408

    # Interior dark edge starts ~20px inside the crop; corners curve with radius ~235.
    inset = 28
    radius = 232
    mask = Image.new("L", (size, size), 0)
    draw = ImageDraw.Draw(mask)
    draw.rounded_rectangle((inset, inset, size - 1 - inset, size - 1 - inset), radius=radius, fill=255)

    background = Image.new("RGBA", (size, size), navy + (255,))
    square = Image.composite(crop, background, mask)
    return square.convert("RGB")


def make_round_icon(square: Image.Image, size: int) -> Image.Image:
    resized = square.resize((size, size), Image.Resampling.LANCZOS).convert("RGBA")
    scale = 4
    big = size * scale
    mask = Image.new("L", (big, big), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, big - 1, big - 1), fill=255)
    mask = mask.resize((size, size), Image.Resampling.LANCZOS)
    resized.putalpha(mask)
    return resized


def make_foreground(square: Image.Image) -> Image.Image:
    canvas = Image.new("RGBA", (432, 432), (0, 0, 0, 0))
    inner = square.resize((288, 288), Image.Resampling.LANCZOS).convert("RGBA")
    canvas.paste(inner, (72, 72))
    return canvas


def make_monochrome(square: Image.Image) -> Image.Image:
    # Silhouette of bright cat / book / glow: alpha ramps from luma 85 to 235 over dark navy (~luma 50).
    luma = square.convert("L")
    lut = [max(0, min(255, int((v - 85) * 255 / (235 - 85)))) for v in range(256)]
    alpha = luma.point(lut)
    inner_alpha = alpha.resize((288, 288), Image.Resampling.LANCZOS)
    final_alpha = Image.new("L", (432, 432), 0)
    final_alpha.paste(inner_alpha, (72, 72))

    canvas = Image.new("RGBA", (432, 432), (255, 255, 255, 255))
    canvas.putalpha(final_alpha)
    return canvas


def write_json(path: Path, payload: dict) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")


def write_adaptive_icons() -> None:
    xml = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />
</adaptive-icon>
"""
    folder = RES / "mipmap-anydpi-v26"
    folder.mkdir(parents=True, exist_ok=True)
    (folder / "ic_launcher.xml").write_text(xml, encoding="utf-8", newline="\n")
    (folder / "ic_launcher_round.xml").write_text(xml, encoding="utf-8", newline="\n")


def main() -> None:
    crop = Image.open(ROOT / "icon.png").convert("RGB").crop((320, 320, 1728, 1728))
    navy = sample_interior_navy(crop)
    navy_hex = hex_color(navy)
    print(f"Sampled interior navy: {navy} -> {navy_hex}")

    square = build_square_tile(navy)

    for density, size in LEGACY_DENSITIES.items():
        folder = RES / f"mipmap-{density}"
        folder.mkdir(parents=True, exist_ok=True)
        square.resize((size, size), Image.Resampling.LANCZOS).save(
            folder / "ic_launcher.png", format="PNG", optimize=False
        )
        make_round_icon(square, size).save(
            folder / "ic_launcher_round.png", format="PNG", optimize=False
        )

    drawable = RES / "drawable"
    drawable.mkdir(parents=True, exist_ok=True)
    make_foreground(square).save(drawable / "ic_launcher_foreground.png", format="PNG", optimize=False)
    make_monochrome(square).save(drawable / "ic_launcher_monochrome.png", format="PNG", optimize=False)

    values = RES / "values"
    values.mkdir(parents=True, exist_ok=True)
    colors_xml = f"""<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="ic_launcher_background">{navy_hex}</color>
    <color name="bacalah_background">{BACALAH_INK_950}</color>
</resources>
"""
    (values / "colors.xml").write_text(colors_xml, encoding="utf-8", newline="\n")
    write_adaptive_icons()

    ios_set = ROOT / "ios/Bacalah/Resources/Assets.xcassets/AppIcon.appiconset"
    ios_set.mkdir(parents=True, exist_ok=True)
    ios_icon = square.resize((1024, 1024), Image.Resampling.LANCZOS).convert("RGB")
    ios_icon.save(ios_set / "icon-1024.png", format="PNG", optimize=False)

    write_json(
        ios_set / "Contents.json",
        {
            "images": [
                {
                    "filename": "icon-1024.png",
                    "idiom": "universal",
                    "platform": "ios",
                    "size": "1024x1024",
                }
            ],
            "info": {"author": "xcode", "version": 1},
        },
    )
    write_json(
        ROOT / "ios/Bacalah/Resources/Assets.xcassets/Contents.json",
        {"info": {"author": "xcode", "version": 1}},
    )
    print("Wrote Android mipmaps, adaptive drawables/XML, colors.xml and iOS AppIcon asset catalog.")


if __name__ == "__main__":
    main()
