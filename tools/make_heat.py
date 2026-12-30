"""Generates graphics/svfx/planets/svfx_giant_heat.jpg: how Aka Mainyu glows. Its day side is "an eternal hellish maelstrom", its night side cold.
Between them it is blue, as the game made it.

Usage: python tools/make_heat.py [--out=file]     (3 seconds)

The game adds this picture to the surface, below the clouds and without any light of the star. TidalLock keeps the planet turned so that
the star always stands above the same place of the picture (SUN). Folds and streaks come from the finished pictures of make_giants.py, so
they fit the clouds above them. Run this again after changing those.
"""
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
PLANETS = ROOT / "graphics" / "svfx" / "planets"
W, H = 1024, 512
SUN = (0.5, 98 / 180)  # where the star stands, from the left and from the top. Follows from TidalLock, SaveTest checks it
DOWNWIND = 10  # degrees that the wind carries the hottest place away from there
# How hot it is, and the colour that belongs to it
HEAT = [(0.0, (0, 0, 0)), (0.18, (70, 6, 0)), (0.42, (190, 34, 2)), (0.68, (255, 104, 14)), (0.88, (255, 180, 70)), (1.0, (255, 232, 170))]
BLUE = (10, 26, 205)  # of the day side away from the heat. "Hot Jupiter, stark blue" says the game's script
COLD = (5, 11, 60)  # glimmer of the night side


def folds(name, channel):
    """Streaks of a finished picture, around 0.5, without its differences between large areas."""
    picture = Image.open(PLANETS / name)
    grey = picture.getchannel("A") if channel == "A" else picture.convert("L")
    wide = np.asarray(grey.resize((W, H), Image.LANCZOS)).astype(np.float32) / 255
    three = np.concatenate([wide] * 3, 1)  # goes on across the seam
    soft = np.asarray(Image.fromarray((three * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(40))).astype(np.float32)[:, W:2 * W] / 255
    fine = wide - soft
    return np.clip(0.5 + 0.22 * fine / fine.std(), 0, 1)


def main():
    out = next((Path(a[6:]) for a in sys.argv[1:] if a.startswith("--out=")), PLANETS / "svfx_giant_heat.jpg")
    lon = (np.arange(W) + 0.5) / W * 2 * np.pi
    lat = np.pi / 2 - (np.arange(H) + 0.5) / H * np.pi
    lon, lat = np.meshgrid(lon, lat)

    def height(u, v):
        """Sine of the height above the horizon of something that stands above this place of the picture."""
        a, b = u * 2 * np.pi, np.pi / 2 - v * np.pi
        return np.sin(lat) * np.sin(b) + np.cos(lat) * np.cos(b) * np.cos(lon - a)

    streaks = 0.6 * folds("svfx_giant_amber.jpg", "L") + 0.4 * folds("svfx_giant_clouds3.png", "A")
    hot = np.clip(height(SUN[0] + DOWNWIND / 360, SUN[1]), 0, 1)
    # The streaks shift the edges of heat and day, or lines would cross the planet
    up = height(*SUN) + 0.16 * (streaks - 0.5)
    close = np.clip((up - 0.35) / 0.55, 0, 1)
    close = close * close * (3 - 2 * close)
    heat = np.clip((0.35 + 0.65 * hot ** 1.5) * (0.1 + 1.25 * streaks ** 1.4) * close, 0, 1)
    at, colours = zip(*HEAT)
    rgb = np.stack([np.interp(heat, at, [c[i] for c in colours]) for i in range(3)], -1)
    night = np.clip(-height(*SUN) / 0.5 + 0.3, 0, 1)[..., None]
    rgb += np.array(COLD) * night * (0.35 + 1.1 * streaks[..., None])
    ring = np.clip(up / 0.30 + 0.35, 0, 1) * (1 - close)
    rgb += np.array(BLUE) * (ring * (0.25 + 1.0 * streaks))[..., None]
    Image.fromarray(np.clip(rgb + 0.5, 0, 255).astype(np.uint8)).save(out, quality=93, subsampling=0)
    print(out.name, out.stat().st_size // 1024, "KiB")


if __name__ == "__main__":
    main()
