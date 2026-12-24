"""Generates the black hole map icons in graphics/svfx/icons/.

Usage: python tools/make_icons.py

Both icons fade from warm gold at the hole to violet at the rim, hinting at both black hole looks.

The game multiplies icons by the type's iconColor. In Starscape mode it then draws them a second time, as added
light in a paler iconColor, which about doubles their brightness. The files are divided by all that first, so the
colours below are what shows on the map. If you change TINT, change iconColor in data/config/planets.json too.
"""
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

from make_star_surfaces import fbm, smoothstep

MOD = Path(__file__).resolve().parent.parent
OUT = MOD / "graphics" / "svfx" / "icons"
VANILLA_SPIRAL = MOD.parent.parent / "starsector-core" / "graphics" / "icons" / "blackhole.png"

SIZE = 128
SUPERSAMPLE = 4

# The game also uses iconColor for black hole names in text, so it is a pale lilac instead of plain white.
TINT = np.array([255, 228, 255.0])
STARSCAPE_TINT = TINT + (TINT + 255) / 2  # both passes together

# Vanilla's star symbols are 60% opaque. The thin spiral needs a little more to look equally strong.
SPIRAL_STRENGTH = 0.75

WARM = np.array([255, 228, 186.0])
MIDDLE = np.array([206, 182, 214.0])
COOL = np.array([134, 104, 160.0])


def grid():
    n = SIZE * SUPERSAMPLE
    c = (np.arange(n) + 0.5) / n * 2 - 1
    return np.meshgrid(c, -c)


def colours(d):
    """Gold at d = 0, violet at d = 1."""
    d = np.clip(d, 0, 1)[..., None]
    return np.where(d < 0.4, WARM + (MIDDLE - WARM) * d / 0.4, MIDDLE + (COOL - MIDDLE) * (d - 0.4) / 0.6)


def save(name, tint, rgb, light, dark):
    """light: coverage 0..1 of the coloured shape, dark: coverage 0..1 of the black drawn underneath it."""
    alpha = light + dark * (1 - light)
    # Average premultiplied values, so edges don't pick up dark or light fringes.
    pixels = np.dstack([rgb / tint * light[..., None], alpha])
    pixels = pixels.reshape(SIZE, SUPERSAMPLE, SIZE, SUPERSAMPLE, 4).mean((1, 3))
    a = pixels[..., 3:]
    rgba = np.dstack([pixels[..., :3] / np.maximum(a, 1e-4), a])
    Image.fromarray(np.clip(rgba * 255 + 0.5, 0, 255).astype(np.uint8), "RGBA").save(OUT / name)
    print(name)


def spiral():
    """Starscape off: vanilla's spiral with a black centre and a soft dark backing."""
    x, y = grid()
    r = np.hypot(x, y)
    n = SIZE * SUPERSAMPLE
    shape = Image.open(VANILLA_SPIRAL).convert("RGBA").resize((n, n), Image.BICUBIC).getchannel("A")
    backing = np.asarray(shape.filter(ImageFilter.GaussianBlur(5 * SUPERSAMPLE))) / 255
    eye = 1 - smoothstep(0.123, 0.146, r)  # the gap in the middle of the spiral has a radius of 0.117
    light = np.asarray(shape) / 255 * (1 - eye) * (1 - 0.45 * smoothstep(0.25, 1.0, r))
    save("svfx_black_hole.png", TINT, colours(r / 0.95) * SPIRAL_STRENGTH, light,
         np.maximum(eye, np.minimum(backing, 0.55)))


def starscape():
    """Starscape on: a soft, painterly black hole whose two arms wind the same way as the spiral."""
    x, y = grid()
    r = np.hypot(x, y)
    hole = 1 - smoothstep(0.150, 0.170, r)
    ring = np.exp(-((r - 0.186) / 0.015) ** 2)
    d = np.clip((r - 0.22) / 0.74, 0, 1)

    winding = 3.0 * np.log(np.maximum(r, 0.05)) - np.arctan2(y, x)
    arms = (0.5 + 0.5 * np.cos(2 * winding + 0.8)) ** 1.5
    streaks = fbm(np.dstack([np.cos(winding) * 2.2, np.sin(winding) * 2.2, r * 9]).astype(np.float32) + 40, 5, 4)
    clumps = fbm(np.dstack([x * 9, y * 9, 0 * x]).astype(np.float32) + 40, 9, 4)
    disc = (smoothstep(0.205, 0.25, r) * (1 - d) ** 1.35 * (0.22 + 0.95 * arms)
            * (0.55 + 0.9 * (streaks - 0.25)) * (0.80 + 0.20 * smoothstep(0.25, 0.60, clumps)))
    glow = (0.20 * np.exp(-np.maximum(r - 0.18, 0) / 0.14) * smoothstep(0.16, 0.19, r)
            * (1 - smoothstep(0.7, 0.98, r)))

    light = np.clip(np.maximum(ring, disc) + glow, 0, 1)
    save("svfx_black_hole_starscape.png", STARSCAPE_TINT, colours((r - 0.18) / 0.72), light,
         np.maximum(hole, 0.35 * (1 - smoothstep(0.35, 0.85, r))))


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    spiral()
    starscape()
