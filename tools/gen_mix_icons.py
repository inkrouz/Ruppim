#!/usr/bin/env python3
"""Builds the 210 icons of the mixed potions (first potion + second potion, 15 kinds) and puts them into
src/main/resources/ruppim_icons.mcpack. The icons are cut out of the reference table
tools/mix_icons_reference.png.

Run from the repository root: python3 tools/gen_mix_icons.py
"""
import io
import json
import zipfile
from pathlib import Path

from PIL import Image

PACK = Path("src/main/resources/ruppim_icons.mcpack")
REFERENCE = Path("tools/mix_icons_reference.png")
VERSION = [1, 0, 9]

# Reference table 15x15 (the icons as they must look): row = the first potion in the menu, column = the
# second. Every cell is a 16x16 icon drawn 4 times bigger. Order = MixIcons.KINDS in the core.
KINDS = ["swiftness", "slowness", "strength", "healing", "harming", "leaping", "regeneration",
         "fire_resistance", "water_breathing", "invisibility", "nightvision", "weakness", "poison",
         "turtle_master", "slow_falling"]
GRID_X, GRID_Y, PITCH, CELL = 173, 153, 70, 64
BACKGROUND = (70, 70, 78)  # colour behind the icons in the table: becomes transparent


def cut_icon(table, row, col):
    x, y = GRID_X + PITCH * col, GRID_Y + PITCH * row
    cell = table.crop((x, y, x + CELL, y + CELL)).resize((16, 16), Image.NEAREST)
    px = cell.load()
    for yy in range(16):
        for xx in range(16):
            if px[xx, yy][:3] == BACKGROUND:
                px[xx, yy] = (0, 0, 0, 0)
    return cell


def main():
    zin = zipfile.ZipFile(PACK)
    files = {n: zin.read(n) for n in zin.namelist() if not n.endswith("/")}
    zin.close()

    table = Image.open(REFERENCE).convert("RGBA")
    data = json.loads(files["textures/item_texture.json"])
    texture_data = data["texture_data"]

    for name in [n for n in files if n.startswith("textures/items/mix/")]:
        del files[name]
    for key in [k for k in texture_data if k.startswith("ruppim_mix_")]:
        del texture_data[key]

    for a in range(len(KINDS)):
        for b in range(len(KINDS)):
            if a == b:
                continue
            buf = io.BytesIO()
            cut_icon(table, a, b).save(buf, "PNG")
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
