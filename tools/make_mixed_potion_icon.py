#!/usr/bin/env python3
"""Icon of the mixed potion: the vanilla bottle filled with a rainbow liquid.

Usage: make_mixed_potion_icon.py potion.png potion_overlay.png out.png   (vanilla item textures)
"""
import sys
from PIL import Image

bottle = Image.open(sys.argv[1]).convert('RGBA')
liquid = Image.open(sys.argv[2]).convert('RGBA')

# from the surface of the liquid to the bottom of the bottle
RAINBOW = [(255, 55, 65), (255, 145, 25), (255, 230, 40), (60, 215, 75), (40, 165, 255), (165, 75, 235)]

_, top, _, bottom = liquid.getbbox()
colored = Image.new('RGBA', liquid.size)
brightest = max(p[0] for p in liquid.getdata() if p[3])
for y in range(liquid.height):
    for x in range(liquid.width):
        gray, _, _, alpha = liquid.getpixel((x, y))
        if alpha:
            band = RAINBOW[min(len(RAINBOW) - 1, (y - top) * len(RAINBOW) // (bottom - top))]
            # the vanilla shading stays: darker pixels of the overlay stay darker
            shade = 0.55 + 0.45 * gray / brightest
            colored.putpixel((x, y), tuple(int(c * shade) for c in band) + (alpha,))

colored.alpha_composite(bottle)
colored.save(sys.argv[3], optimize=True)
