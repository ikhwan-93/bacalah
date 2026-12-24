#!/usr/bin/env python3
"""Instance the Manrope variable font into the four static weights bundled by Bacalah.

Downloads the Google Fonts variable TTF (if not already cached locally via --source) and OFL
license text, instantiates weights 500, 600, 700, and 800 with fontTools, renames the name
table entries so Android and iOS see distinct family/full/PostScript names, and writes:
  - app/src/main/res/font/manrope_{medium,semibold,bold,extrabold}.ttf
  - ios/Bacalah/Resources/Fonts/Manrope-{Medium,SemiBold,Bold,ExtraBold}.ttf
  - licenses/Manrope-OFL.txt
"""

from __future__ import annotations

import argparse
import io
import urllib.request
from pathlib import Path

from fontTools import ttLib
from fontTools.ttLib.tables._n_a_m_e import NameRecord
from fontTools.varLib.instancer import instantiateVariableFont

ROOT = Path(__file__).resolve().parent.parent

FONT_URL = "https://raw.githubusercontent.com/google/fonts/main/ofl/manrope/Manrope%5Bwght%5D.ttf"
OFL_URL = "https://raw.githubusercontent.com/google/fonts/main/ofl/manrope/OFL.txt"

WEIGHTS = [
    (500, "Medium", "manrope_medium.ttf"),
    (600, "SemiBold", "manrope_semibold.ttf"),
    (700, "Bold", "manrope_bold.ttf"),
    (800, "ExtraBold", "manrope_extrabold.ttf"),
]

PLATFORM_IDS = [
    # (platformID, platEncID, langID)
    (3, 1, 0x409),  # Windows Unicode BMP English (US)
    (1, 0, 0),      # Macintosh Roman English
]


def fetch_bytes(url: str) -> bytes:
    with urllib.request.urlopen(url, timeout=60) as response:
        return response.read()


def set_name(name_table, name_id: int, value: str) -> None:
    for platform_id, plat_enc_id, lang_id in PLATFORM_IDS:
        existing = name_table.getName(name_id, platform_id, plat_enc_id, lang_id)
        if existing is not None:
            existing.string = value.encode(existing.getEncoding())
        else:
            nr = NameRecord()
            nr.nameID = name_id
            nr.platformID = platform_id
            nr.platEncID = plat_enc_id
            nr.langID = lang_id
            nr.string = value.encode(nr.getEncoding())
            name_table.names.append(nr)
    # Remove stale Macintosh/Windows records for other encodings of this ID that could disagree.
    seen = {(platform_id, plat_enc_id, lang_id) for platform_id, plat_enc_id, lang_id in PLATFORM_IDS}
    name_table.names = [
        n for n in name_table.names if n.nameID != name_id or (n.platformID, n.platEncID, n.langID) in seen
    ]


def build_instance(source_bytes: bytes, weight: int, weight_name: str) -> bytes:
    font = ttLib.TTFont(io.BytesIO(source_bytes))
    instantiateVariableFont(font, {"wght": weight}, inplace=True)

    # Clean up STAT axis value table references that still point at intermediate locations.
    if "STAT" in font:
        del font["STAT"]

    ps_name = f"Manrope-{weight_name}"
    full_name = ps_name
    family_name = "Manrope" if weight == 400 else f"Manrope {weight_name}"
    subfamily_name = "Regular" if weight == 400 else weight_name
    unique_id = f"{font['head'].fontRevision:.3f};BCLA;{ps_name}"

    name_table = font["name"]
    set_name(name_table, 1, family_name)
    set_name(name_table, 2, subfamily_name)
    set_name(name_table, 3, unique_id)
    set_name(name_table, 4, full_name)
    set_name(name_table, 6, ps_name)
    # Typographic family (16) groups all weights under "Manrope"; typographic subfamily (17) is weight name.
    set_name(name_table, 16, "Manrope")
    set_name(name_table, 17, weight_name)

    # OS/2 weight class and head macStyle / OS/2 fsSelection bits must match the static instance.
    font["OS/2"].usWeightClass = weight
    is_bold = weight >= 700
    mac_style = font["head"].macStyle
    mac_style = (mac_style | 0x01) if is_bold else (mac_style & ~0x01)
    font["head"].macStyle = mac_style
    fs_selection = font["OS/2"].fsSelection & ~0x61  # clear italic (0), bold (5), regular (6)
    if is_bold:
        fs_selection |= 0x20
    elif weight == 400:
        fs_selection |= 0x40
    font["OS/2"].fsSelection = fs_selection

    out = io.BytesIO()
    font.save(out)
    return out.getvalue()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, default=None, help="Optional local Manrope[wght].ttf path")
    parser.add_argument("--ofl-source", type=Path, default=None, help="Optional local OFL.txt path")
    args = parser.parse_args()

    source_bytes = args.source.read_bytes() if args.source else fetch_bytes(FONT_URL)
    if len(source_bytes) < 100_000:
        raise RuntimeError(f"Downloaded Manrope TTF is suspiciously small: {len(source_bytes)} bytes")
    ofl_bytes = args.ofl_source.read_bytes() if args.ofl_source else fetch_bytes(OFL_URL)

    android_font_dir = ROOT / "app/src/main/res/font"
    ios_font_dir = ROOT / "ios/Bacalah/Resources/Fonts"
    licenses_dir = ROOT / "licenses"
    for directory in (android_font_dir, ios_font_dir, licenses_dir):
        directory.mkdir(parents=True, exist_ok=True)

    for weight, weight_name, android_file in WEIGHTS:
        ttf = build_instance(source_bytes, weight, weight_name)
        (android_font_dir / android_file).write_bytes(ttf)
        (ios_font_dir / f"Manrope-{weight_name}.ttf").write_bytes(ttf)
        print(f"Wrote {android_file} and Manrope-{weight_name}.ttf ({len(ttf)} bytes)")

    (licenses_dir / "Manrope-OFL.txt").write_bytes(ofl_bytes)
    print(f"Wrote licenses/Manrope-OFL.txt ({len(ofl_bytes)} bytes)")


if __name__ == "__main__":
    main()
