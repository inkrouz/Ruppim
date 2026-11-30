#!/usr/bin/env python3
"""Builds the 105 icons of the mixed potions (one per pair of 15 potion kinds) and puts them into
src/main/resources/ruppim_icons.mcpack. The bottle is taken from the common mixed potion icon:
glass and cork stay, the liquid is split diagonally between the colours of the two kinds.

Run from the repository root: python3 tools/gen_mix_icons.py
"""
import io
import json
import zipfile
from pathlib import Path

from PIL import Image

PACK = Path("src/main/resources/ruppim_icons.mcpack")
VERSION = [1, 0, 8]

# order = MixIcons.KINDS in the core
KINDS = [
    ("swiftness", (51, 235, 255)),
    ("slowness", (111, 140, 190)),
    ("strength", (230, 180, 20)),
    ("healing", (248, 36, 35)),
    ("harming", (122, 58, 70)),
    ("leaping", (205, 225, 60)),
    ("regeneration", (205, 92, 171)),
    ("fire_resistance", (228, 154, 58)),
    ("water_breathing", (95, 150, 160)),
    ("invisibility", (200, 210, 225)),
    ("nightvision", (130, 205, 50)),
    ("weakness", (70, 80, 80)),
    ("poison", (80, 140, 55)),
    ("turtle_master", (110, 100, 190)),
    ("slow_falling", (230, 200, 190)),
]

GLASS_CORK = {
    (0xd4, 0xe5, 0xf7), (0xb3, 0xcf, 0xec), (0x5d, 0x8f, 0xc2), (0x8b, 0xad, 0xd0),
    (0xd4, 0x6d, 0x49), (0xa9, 0x47, 0x25), (0xcc, 0xaf, 0xa5), (0x97, 0x37, 0x16),
}
ROW_SHADE = {8: 1.12, 9: 1.0, 10: 1.0, 11: 0.94, 12: 0.84, 13: 0.68}


def shade(color, factor):
    return tuple(max(0, min(255, int(c * factor))) for c in color)


def build_icon(template, a, b):
    ca, cb = KINDS[a][1], KINDS[b][1]
    img = template.copy()
    px = img.load()
    for y in range(16):
        for x in range(16):
            r, g, bl, al = px[x, y]
            if al == 0 or (r, g, bl) in GLASS_CORK:
                continue
            # a "/" line through the middle of the liquid
            d = (x - 8) + (y - 10.5) * 1.4
            if abs(d) < 0.9:
                use_a = (x + y) % 2 == 0  # one pixel of dithering on the border
            else:
                use_a = d < 0
            color = ca if use_a else cb
            factor = ROW_SHADE.get(y, 1.0)
            if x in (4, 5, 12) and y >= 9:
                factor *= 0.88  # sides of the bottle are darker
            px[x, y] = shade(color, factor) + (255,)
    return img


def main():
    zin = zipfile.ZipFile(PACK)
    files = {n: zin.read(n) for n in zin.namelist() if not n.endswith("/")}
    zin.close()

    template = Image.open(io.BytesIO(files["textures/items/ruppim_mixed_potion.png"])).convert("RGBA")
    data = json.loads(files["textures/item_texture.json"])
    texture_data = data["texture_data"]

    for name in [n for n in files if n.startswith("textures/items/mix/")]:
        del files[name]
    for key in [k for k in texture_data if k.startswith("ruppim_mix_")]:
        del texture_data[key]

    for a in range(len(KINDS)):
        for b in range(a + 1, len(KINDS)):
            icon = build_icon(template, a, b)
            buf = io.BytesIO()
            icon.save(buf, "PNG")
            files["textures/items/mix/ruppim_mix_%d_%d.png" % (a, b)] = buf.getvalue()
            texture_data["ruppim_mix_%d_%d" % (a, b)] = {"textures": "textures/items/mix/ruppim_mix_%d_%d" % (a, b)}

    files["textures/item_texture.json"] = json.dumps(data, indent=2).encode()

    manifest = json.loads(files["manifest.json"])
    manifest["header"]["version"] = VERSION
    for module in manifest["modules"]:
        module["version"] = VERSION
    files["manifest.json"] = json.dumps(manifest, indent=2).encode()

    with zipfile.ZipFile(PACK, "w", zipfile.ZIP_DEFLATED) as zout:
        for name in sorted(files):
            zout.writestr(name, files[name])
    print("icons:", sum(1 for n in files if n.startswith("textures/items/mix/")), "version", VERSION)


if __name__ == "__main__":
    main()
