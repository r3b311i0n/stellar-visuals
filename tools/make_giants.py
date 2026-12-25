"""Generates the surfaces of gas and ice giants in graphics/svfx/planets/.

Usage: python tools/make_giants.py [--draft] [--size=4096] [--out=folder] [name ...]     (no names = all, about a minute each)
--draft makes them half as large and skips supersampling: about 10x faster, for tuning only.
--wind makes only the wind maps, --check only checks the finished pictures.

svfx_giant_<name>.jpg is the surface, svfx_giant_<name>_wind.png the wind at that moment, which svfx_giant.frag uses to
let the clouds drift. Both have to come from the same settings, or storms get torn apart: after a change to a giant make both.

Nothing is painted on top. Every point of the picture is followed BACKWARDS through a changing wind on the sphere
(jets, eddies that ride with them, storms) and takes the colour of the place where its air started. That gives
curls, ragged edges and wakes by itself, and the picture is never resampled, so nothing blurs.

Every picture is an equirectangular map, north pole on top. Positions are 3D vectors, so there is no seam and no
pinching at the poles. Speeds are in m/s, latitudes in degrees, times in days.
"""
import os
import re
import shutil
import sys
import tempfile
import time
from concurrent.futures import ProcessPoolExecutor
from functools import lru_cache, partial
from pathlib import Path

import numpy as np
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parent))
from make_star_surfaces import hash01, smoothstep  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "graphics" / "svfx" / "planets"
W, H = 2048, 1024
SUPERSAMPLE = 2
WIND_W = 512
BAND_ROWS, BLOCK = 16, 512  # work in blocks small enough for the CPU cache
FIELD_W, FIELD_H = 1536, 768  # grid of the eddies, fine enough for their smallest swirls
LIFE = 4.0  # days an eddy lives
STEP = 0.2
SPINNING = 5.0  # days a small storm has been turning. More winds it up into rings like those of a tree
PER_MS = 0.001209  # radians a day for 1 m/s, on a planet as large as Jupiter
RAD = np.pi / 180


# ---------------------------------------------------------------- noise

def rotation(seed):
    q, r = np.linalg.qr(np.random.default_rng(seed).normal(size=(3, 3)))
    return (q * np.sign(np.diag(r))).astype(np.float32)


def gradient_noise(p, seed):
    """Smooth noise around 0, about -1..1. Turned at random, so that the grid can't line up with the bands."""
    p = p @ rotation(seed) + np.float32(60.0 + seed % 7 * 0.37)
    i = np.floor(p).astype(np.int32)
    f = (p - i).astype(np.float32)
    u = f * f * f * (f * (f * 6 - 15) + 10)
    out = np.zeros(p.shape[:-1], np.float32)
    for dx in (0, 1):
        wx = u[..., 0] if dx else 1 - u[..., 0]
        for dy in (0, 1):
            wy = u[..., 1] if dy else 1 - u[..., 1]
            for dz in (0, 1):
                wz = u[..., 2] if dz else 1 - u[..., 2]
                h = hash01(i[..., 0] + dx, i[..., 1] + dy, i[..., 2] + dz, seed)
                angle = h * np.float32(2 * np.pi)
                up = 2 * ((h * 997.0) % 1.0) - 1
                side = np.sqrt(1 - up * up)
                slope = (side * np.cos(angle) * (f[..., 0] - dx) + side * np.sin(angle) * (f[..., 1] - dy) + up * (f[..., 2] - dz))
                out += wx * wy * wz * slope
    return out * 1.6


def fractal(p, seed, octaves, gain=0.5):
    total, amp, norm = 0.0, 1.0, 0.0
    for o in range(octaves):
        total = total + amp * gradient_noise(p * np.float32(2.03 ** o), seed + 101 * o)
        norm += amp * amp
        amp *= gain
    return total / norm ** 0.5


def points(w, h, first=0, last=None):
    """Unit vectors, picture row 0 is the north pole."""
    lon = (np.arange(w, dtype=np.float64) + 0.5) / w * 2 * np.pi
    lat = (0.5 - (np.arange(first, last or h, dtype=np.float64) + 0.5) / h) * np.pi
    lon, lat = np.meshgrid(lon, lat)
    return np.stack([np.cos(lat) * np.cos(lon), np.cos(lat) * np.sin(lon), np.sin(lat)], -1).astype(np.float32)


# ---------------------------------------------------------------- planets

# Jupiter's jets (latitude, speed). Between two jets lies a bright zone or a dark belt.
JUPITER = [(-90, 0), (-75, 0), (-67, 30), (-64, 0), (-61.7, 28), (-57, 0), (-53.1, 35), (-48, 0), (-43.6, 38), (-39.6, -5), (-36.4, 33),
           (-32.4, -20), (-26.5, 45), (-19.7, -60), (-14, 20), (-10, 95), (-7, 132), (-3, 85), (0, 78), (3, 88), (6.9, 108), (10, 55),
           (17.2, -25), (20.5, 20), (23.8, 148), (27, 20), (31.2, -32), (35.5, 30), (39.4, -14), (43, 20), (45.5, -4), (48, 28), (52, 0),
           (56, 18), (61, 0), (65, 22), (76, 8), (90, 0)]
# (latitude, brightness 0..1)
JUPITER_BANDS = [(-90, 0.42), (-66, 0.45), (-58, 0.50), (-53, 0.42), (-48, 0.55), (-44, 0.46), (-40, 0.60), (-36, 0.44), (-32, 0.66),
                 (-28, 0.62), (-26.5, 0.78), (-21.5, 0.84), (-19.6, 0.34), (-17, 0.24), (-14, 0.42), (-12, 0.34), (-8.5, 0.18), (-7, 0.62),
                 (-4, 0.88), (0, 0.80), (3, 0.90), (6.5, 0.72), (7.6, 0.14), (12, 0.20), (16.5, 0.26), (18.5, 0.76), (22.5, 0.80),
                 (24.2, 0.36), (28, 0.44), (31, 0.68), (35, 0.46), (39, 0.62), (43, 0.44), (47, 0.56), (52, 0.46), (60, 0.48), (90, 0.40)]


def random_bands(seed, equator, narrow, calm, contrast):
    """Jets and bands of a made-up planet: alternating, narrower towards the poles, never evenly spaced."""
    rng = np.random.default_rng(seed)
    jets, bands = [(0.0, equator[1] * 0.75)], [(0.0, 0.5 + 0.40 * contrast)]
    for side in (-1, 1):
        lat, fast, width = equator[0] * rng.uniform(0.85, 1.15), True, 0.0
        jets.append((side * lat, equator[1]))
        bands.append((side * (lat - 1.2), 0.5 + 0.34 * contrast))
        zone = False
        while lat < 62:
            width = narrow * (1.25 - lat / 90) * rng.uniform(0.6, 1.5)
            level = 0.5 + contrast * (rng.uniform(0.10, 0.36) if zone else -rng.uniform(0.12, 0.40)) * (1.1 - lat / 90)
            bands += [(side * (lat + 0.18 * width), level), (side * (lat + 0.55 * width), level + contrast * rng.uniform(-0.14, 0.14)),
                      (side * (lat + 0.86 * width), level + contrast * rng.uniform(-0.05, 0.05))]
            lat += width
            fast = not fast
            jets.append((side * lat, rng.uniform(25, 60) * calm * (1.2 - lat / 90) if fast else -rng.uniform(8, 40) * calm * (1.2 - lat / 90)))
            zone = not zone
        jets += [(side * 76, 6.0), (side * 90, 0.0)]
        bands += [(side * 70, 0.44), (side * 90, 0.40)]
    return sorted(jets), sorted(bands)


def storm(lat, lon, size, speed, kind="white", spin=1, wake=0.0):
    """size = half width and half height in degrees, spin 1 = anticyclone (nearly all are)."""
    return dict(lat=lat, lon=lon, a=size[0], b=size[1], v=speed, kind=kind, spin=spin, wake=wake)


def ovals(seed, lat, count, size, speed=45, kind="white", spin=1, spread=360.0, start=0.0):
    """A row of storms at one latitude, with uneven gaps."""
    rng = np.random.default_rng(seed)
    gaps = rng.uniform(0.5, 1.6, count)
    lons = start + np.cumsum(gaps) / gaps.sum() * spread
    sizes = size * rng.choice([0.55, 0.75, 1.0, 1.4], count, p=[0.3, 0.35, 0.25, 0.1]) * rng.uniform(0.85, 1.15, count)
    return [storm(lat + rng.uniform(-0.8, 0.8), lon % 360, (s * rng.uniform(1.0, 1.5), s * rng.uniform(0.65, 0.85)),
                  speed * rng.uniform(0.7, 1.2), kind, spin) for lon, s in zip(lons, sizes)]


def polar(seed, count, size=1.0):
    """Small storms of both kinds near the poles, where there are no bands any more."""
    rng = np.random.default_rng(seed)
    lat = np.degrees(np.arcsin(rng.uniform(np.sin(58 * RAD), np.sin(86 * RAD), count))) * rng.choice([-1, 1], count)
    return [storm(la, rng.uniform(0, 360), (size * s, size * s * 0.85), 30 * s, rng.choice(["pale", "dark"]), rng.choice([1, 1, -1]))
            for la, s in zip(lat, rng.uniform(0.35, 1.0, count) ** 1.5 * 1.4)]


def three_jets(equator, poleward, at):
    """Wind of an ice giant: against the rotation at the equator, with it towards the poles."""
    return [(lat, equator + (poleward - equator) * np.sin(min(1, abs(lat) / at) * np.pi / 2) ** 2 * (1 if abs(lat) < at else np.cos((abs(lat) - at) / (90 - at) * np.pi / 2)))
            for lat in range(-90, 91, 5)]


RUST = random_bands(21, (9, 120), 9.5, 1.2, 1.0)
BROWN = random_bands(45, (12, 170), 11, 1.0, 0.85)
GREY = random_bands(33, (6, 100), 7.5, 1.1, 0.8)
GOLD = random_bands(12, (24, 380), 8, 0.9, 0.55)

# days:    how long the air is followed. Longer = finer, more mixed
# eddies:  speed of the swirls in m/s,  per: radians a day for 1 m/s
# lines:   strength of the fine stripes, streaks and patches: of the uneven brightness the wind then draws out, soft: width of the band edges
# ramp:    (brightness, rgb), blush: colour that patches of the planet lean to, haze: colour of the poles
# cirrus:  white clouds high up: list of (latitude, width, how much of it is covered), only followed for cirrus_days
GIANTS = {
    "cream": dict(seed=3, jets=JUPITER, bands=JUPITER_BANDS, days=12, eddies=4.0, festoons=0.14,
                  storms=ovals(5, -40.5, 7, 1.9) + ovals(6, 19.2, 4, 1.5) + ovals(7, 15.6, 5, 1.9, 30, "barge", -1)
                  + ovals(8, -33.5, 12, 0.9, 30) + ovals(9, 41, 9, 1.0, 30) + ovals(11, -52, 14, 0.9, 30) + polar(10, 110),
                  ramp=[(0.0, (122, 82, 56)), (0.25, (176, 130, 94)), (0.5, (212, 181, 145)), (0.75, (236, 219, 191)), (1.0, (251, 246, 234))],
                  blush=(1.05, 0.95, 0.88), haze=(168, 158, 146)),
    "gold": dict(seed=12, jets=GOLD[0], bands=GOLD[1], days=6, eddies=2.0, per=0.00143, lines=0.8, streaks=0.5, patches=0.4, soft=1.4,
                 storms=ovals(13, 38, 5, 0.9, 30) + ovals(14, -41, 6, 0.8, 30) + polar(15, 50, 0.7),
                 ramp=[(0.0, (160, 122, 80)), (0.25, (196, 158, 110)), (0.5, (223, 190, 140)), (0.75, (240, 214, 168)), (1.0, (251, 236, 206))],
                 blush=(1.03, 0.98, 0.92), haze=(172, 162, 132)),
    "rust": dict(seed=21, jets=RUST[0], bands=RUST[1], days=12, eddies=4.5, festoons=0.2,
                 storms=ovals(22, -29, 6, 1.8) + ovals(23, 34, 9, 1.1) + ovals(24, -46, 9, 1.0) + ovals(25, 24, 4, 1.7, 30, "barge", -1) + polar(26, 100),
                 ramp=[(0.0, (74, 28, 18)), (0.25, (130, 58, 36)), (0.5, (178, 100, 66)), (0.75, (214, 156, 116)), (1.0, (242, 214, 184))],
                 blush=(1.08, 0.93, 0.86), haze=(142, 104, 88)),
    "brown": dict(seed=45, jets=BROWN[0], bands=BROWN[1], days=11, eddies=4.0, festoons=0.16,
                  storms=ovals(46, 31, 7, 1.6, 45, "pale") + ovals(47, -36, 9, 1.2, 40, "pale") + ovals(48, -22, 3, 2.2, 30, "barge", -1) + polar(49, 100),
                  ramp=[(0.0, (40, 27, 21)), (0.25, (72, 51, 39)), (0.5, (108, 82, 63)), (0.75, (146, 117, 91)), (1.0, (194, 166, 134))],
                  blush=(1.06, 0.96, 0.90), haze=(94, 84, 78)),
    "grey": dict(seed=33, jets=GREY[0], bands=GREY[1], days=12, eddies=4.2, festoons=0.12,
                 storms=ovals(34, -34, 8, 1.6) + ovals(35, 28, 6, 1.4) + ovals(36, 45, 10, 0.9) + ovals(37, -18, 4, 1.6, 30, "barge", -1) + polar(38, 110),
                 ramp=[(0.0, (98, 92, 90)), (0.25, (140, 134, 130)), (0.5, (180, 176, 171)), (0.75, (212, 210, 206)), (1.0, (243, 243, 241))],
                 blush=(1.05, 0.98, 0.91), haze=(146, 152, 160)),
    # The only one with a great red spot and its wake, for one to three planets in a game
    "storm": dict(seed=62, jets=JUPITER, bands=JUPITER_BANDS, days=12, eddies=4.2, festoons=0.16, lines=0.85,
                  storms=[storm(-22.3, 200, (8.2, 5.4), 72, "great", 1, 1.0)] + ovals(63, -39.5, 9, 1.8) + ovals(64, 19.5, 5, 1.3)
                  + ovals(65, 15.4, 5, 2.0, 30, "barge", -1) + ovals(66, 41, 9, 1.0, 30) + ovals(67, -51, 12, 0.9, 30) + polar(68, 110),
                  ramp=[(0.0, (112, 66, 44)), (0.25, (172, 114, 78)), (0.5, (211, 170, 130)), (0.75, (237, 214, 182)), (1.0, (252, 246, 232))],
                  blush=(1.07, 0.93, 0.84), haze=(160, 148, 140)),
    "blue": dict(seed=71, jets=three_jets(-380, 230, 72), per=0.0035, days=5, eddies=4.0, barrier=0.0, lines=0.45, streaks=0.7, patches=0.8, soft=5,
                 bands=[(-90, 0.44), (-74, 0.48), (-61, 0.20), (-49, 0.40), (-31, 0.64), (-13, 0.44), (4, 0.58), (20, 0.44), (37, 0.64), (57, 0.38), (90, 0.34)],
                 storms=ovals(72, -34, 3, 2.0, 60, "dark") + polar(74, 40, 0.8), cirrus=[(-28, 5, 0.56), (-41, 3, 0.46), (26, 4, 0.52), (-66, 4, 0.36), (6, 6, 0.24), (45, 4, 0.34)],
                 ramp=[(0.0, (38, 84, 156)), (0.25, (58, 114, 184)), (0.5, (84, 146, 208)), (0.75, (118, 180, 226)), (1.0, (168, 214, 240))],
                 blush=(0.94, 1.02, 1.0), haze=(92, 140, 186), hood=0.3),
    "azure": dict(seed=81, jets=three_jets(-90, 240, 58), per=0.0034, days=6, eddies=2.6, barrier=0.0, lines=0.5, streaks=0.6, patches=0.6, soft=3,
                  bands=[(-90, 0.62), (-70, 0.58), (-55, 0.40), (-42, 0.56), (-28, 0.42), (-14, 0.54), (0, 0.44), (12, 0.56), (26, 0.40), (40, 0.52), (54, 0.36), (70, 0.50), (90, 0.56)],
                  storms=ovals(82, 33, 4, 1.8, 50, "dark") + ovals(83, -36, 6, 1.0, 40, "pale") + polar(84, 50, 0.8), cirrus=[(35, 4, 0.46), (-22, 4, 0.36), (51, 3, 0.36), (-46, 3, 0.34)],
                  ramp=[(0.0, (30, 88, 142)), (0.25, (50, 122, 172)), (0.5, (78, 156, 198)), (0.75, (116, 190, 216)), (1.0, (172, 222, 234))],
                  blush=(0.96, 1.03, 0.97), haze=(104, 164, 190), hood=0.35),
    "pale": dict(seed=91, jets=three_jets(-80, 230, 58), per=0.0034, days=6, eddies=2.0, barrier=0.0, lines=0.35, streaks=0.5, patches=0.5, soft=6,
                 bands=[(-90, 0.70), (-60, 0.68), (-45, 0.62), (-38, 0.44), (-20, 0.42), (0, 0.50), (18, 0.42), (35, 0.44), (46, 0.40), (60, 0.34), (90, 0.32)],
                 storms=ovals(92, 30, 2, 1.4, 40, "dark"), cirrus=[(31, 4, 0.14), (-33, 4, 0.10)],
                 ramp=[(0.0, (132, 188, 200)), (0.25, (154, 208, 218)), (0.5, (176, 223, 231)), (0.75, (198, 235, 240)), (1.0, (222, 247, 249))],
                 blush=(0.97, 1.01, 1.0), haze=(204, 232, 234), hood=0.25),
    # Its description: "The icy cloud-cover whorls almost placidly but for a single great dark storm over the southern pole"
    "balar": dict(seed=95, jets=[(-90, 0), (-83, 60), (-74, 330), (-66, 40)] + [j for j in three_jets(-120, 180, 55) if j[0] > -60], per=0.0034, days=6, eddies=4.0,
                  barrier=0.0, lines=0.5, streaks=1.0, patches=1.2, soft=1.6, swirl=True,
                  bands=[(-90, 0.10), (-78, 0.02), (-73, 0.06), (-70, 0.74), (-64, 0.62), (-52, 0.50), (-34, 0.60), (-14, 0.48), (6, 0.58), (26, 0.46), (44, 0.58), (64, 0.46), (90, 0.50)],
                  storms=polar(97, 0), cirrus=[(-63, 4, 0.45), (-40, 5, 0.14), (30, 6, 0.14)],
                  ramp=[(0.0, (24, 58, 104)), (0.25, (54, 108, 160)), (0.5, (88, 152, 198)), (0.75, (126, 186, 218)), (1.0, (178, 220, 238))],
                  blush=(0.95, 1.02, 1.0), haze=(96, 150, 190), hood=0.0),
    # The colours of Unknown Skies' Fluorescent Giant as they look under its clouds: dark blue, violet wisps, one electric blue band.
    # The game draws this picture a second time as its glow, so it is darker than it will look
    "fluorescent": dict(seed=101, jets=RUST[0], days=10, eddies=5.0, barrier=0.4, lines=0.6, streaks=0.9, patches=1.0, soft=1.6, festoons=0.2,
                        bands=[(-90, 0.44), (-60, 0.38), (-44, 0.34), (-37, 0.44), (-33, 0.92), (-26, 0.98), (-21, 0.46), (-12, 0.36), (-8, 0.72), (-4, 0.38),
                               (10, 0.42), (22, 0.48), (30, 0.30), (45, 0.18), (58, 0.34), (90, 0.42)],
                        storms=ovals(102, -15, 5, 1.7, 45, "pale") + ovals(103, 26, 7, 1.5, 45, "pale") + polar(104, 60),
                        cirrus=[(4, 13, 0.54), (40, 10, 0.50), (-46, 9, 0.50)], cirrus_days=6, cirrus_colour=(122, 62, 190),
                        ramp=[(0.0, (18, 7, 82)), (0.25, (28, 16, 116)), (0.5, (35, 27, 148)), (0.75, (44, 40, 212)), (1.0, (56, 56, 255))],
                        blush=(1.25, 1.02, 1.0), haze=(80, 40, 146), hood=0.75),
    # Not a surface: a thin veil the game turns a little faster than the planet. White, only its opacity counts
    "haze": dict(seed=111, jets=JUPITER, bands=[(-90, 0), (90, 0)], days=5, eddies=5.0, storms=[], veil=True,
                 ramp=[(0, (255, 255, 255)), (1, (255, 255, 255))], blush=(1, 1, 1), haze=(255, 255, 255)),
    # The old gas giant's change of colour from band to band. Under the strong tints of Melikah or Chaxiraxi it becomes their purple and blue
    "amber": dict(seed=161, jets=JUPITER, days=11, eddies=4.4, festoons=0.2, lines=0.8, streaks=1.0, patches=1.2,
                  bands=[(-90, 0.52), (-70, 0.56), (-60, 0.48), (-54, 0.34), (-47, 0.50), (-40, 0.76), (-33, 0.70), (-27, 0.52), (-20, 0.34), (-15, 0.25), (-10, 0.44), (-6, 0.72),
                         (2, 0.86), (9, 0.80), (14, 0.50), (17, 0.32), (21, 0.66), (25, 0.78), (30, 0.52), (36, 0.28), (43, 0.20), (48, 0.40), (54, 0.56), (62, 0.48), (75, 0.44), (90, 0.34)],
                  tones=[(-90, (0.94, 0.98, 2.1)), (-66, (0.97, 0.99, 1.75)), (-55, (0.98, 0.98, 1.15)), (-44, (1.0, 0.99, 0.85)), (-30, (1.0, 1.0, 1.0)), (-17, (1.04, 0.90, 0.7)), (-7, (1.0, 1.0, 0.75)),
                         (3, (1.0, 0.99, 0.88)), (14, (1.02, 0.95, 0.75)), (23, (1.0, 1.0, 1.35)), (31, (1.0, 0.98, 1.2)), (41, (1.02, 0.90, 1.1)), (55, (0.98, 1.0, 1.5)), (70, (0.96, 0.96, 1.7)), (90, (0.92, 0.90, 1.6))],
                  storms=ovals(162, -33, 6, 2.0) + ovals(163, 28, 5, 1.8, 45, "pale") + ovals(164, -17, 4, 2.2, 30, "barge", -1) + ovals(165, 47, 9, 1.1, 30) + ovals(166, -50, 10, 1.1, 30) + polar(167, 100),
                  ramp=[(0.0, (142, 76, 24)), (0.25, (186, 121, 42)), (0.5, (214, 157, 59)), (0.75, (235, 180, 76)), (1.0, (252, 211, 120))],
                  blush=(1.05, 0.93, 0.95), haze=(196, 148, 92), hood=0.2),
    # Also only opacity and relief: loose banks of cloud for hand-made gas giants, in the colour their clouds have always had.
    # Closed bands look like a zebra there, and one picture for all makes them look alike
    "clouds1": dict(seed=131, jets=RUST[0], fast=0.5, days=5, eddies=4.2, barrier=0.2, lines=0.4, streaks=1.0, patches=0.6, soft=6, storms=[], veil=(0.14, 0.82), banks=(0.44, 0.14, 2.2),
                    bands=[(-90, 0.44), (-40, 0.50), (-18, 0.42), (5, 0.52), (30, 0.44), (90, 0.44)],
                    ramp=[(0, (255, 255, 255)), (1, (255, 255, 255))], blush=(1, 1, 1), haze=(255, 255, 255)),
    "clouds2": dict(seed=142, jets=JUPITER, fast=0.45, days=6, eddies=4.6, barrier=0.2, lines=0.3, streaks=0.8, patches=0.6, soft=4, storms=[], veil=(0.14, 0.82), banks=(0.44, 0.13, 2.8),
                    bands=[(-90, 0.44), (-50, 0.42), (-31, 0.60), (-16, 0.38), (-4, 0.44), (9, 0.56), (24, 0.40), (45, 0.50), (90, 0.44)],
                    ramp=[(0, (255, 255, 255)), (1, (255, 255, 255))], blush=(1, 1, 1), haze=(255, 255, 255)),
    "clouds3": dict(seed=153, jets=GREY[0], fast=0.35, days=6, eddies=5.4, barrier=0.0, lines=0.3, streaks=0.7, patches=0.6, soft=8, storms=[], veil=(0.14, 0.82), banks=(0.50, 0.14, 1.6),
                    bands=[(-90, 0.44), (-25, 0.54), (10, 0.45), (40, 0.52), (90, 0.44)],
                    ramp=[(0, (255, 255, 255)), (1, (255, 255, 255))], blush=(1, 1, 1), haze=(255, 255, 255)),
}

# How much detail each finished picture has: coarse (2 to 31 waves around the planet) and fine (32 to 511), in percent of the brightness
DETAIL = {"cream": (6.69, 4.02), "gold": (1.3, 0.91), "rust": (10.53, 8.71), "brown": (8.11, 6.57),
          "grey": (5.15, 4.49), "storm": (7.51, 4.42), "blue": (3.34, 2.36), "azure": (3.07, 2.31),
          "pale": (0.63, 0.49), "balar": (3.56, 3.29), "fluorescent": (7.47, 4.77), "amber": (3.39, 2.40)}


# ---------------------------------------------------------------- wind

class Wind:
    def __init__(self, cfg, fields):
        self.cfg, self.fields = cfg, fields
        lat = np.linspace(-90, 90, 4097)
        jets = np.array(cfg["jets"], float)
        speed = np.interp(lat, jets[:, 0], jets[:, 1])
        smooth = np.exp(-0.5 * (np.arange(-40, 41) * (180 / 4096) / 0.8) ** 2)
        speed = np.convolve(np.pad(speed, 40, "edge"), smooth / smooth.sum(), "valid") * cfg.get("fast", 1.0)
        self.per = cfg.get("per", PER_MS)
        turn = speed * self.per / np.maximum(np.cos(lat * RAD), 0.12)  # radians of longitude a day
        self.turn = turn.astype(np.float32)
        self.shear = np.gradient(turn, lat * RAD).astype(np.float32)
        self.storms = [dict(s, turn=float(np.interp(s["lat"], lat, turn))) for s in cfg["storms"]]

    def table(self, values, lat):
        x = (lat + np.float32(np.pi / 2)) * np.float32(4096 / np.pi)
        i = np.clip(x.astype(np.int32), 0, 4095)
        low = values[i]
        return low + (values[i + 1] - low) * (x - i)

    def eddies(self, lon, lat, turn, shear, t):
        """Two sets of swirls that take turns, each carried and stretched by the jets while it lives. Returns east and north."""
        east = north = 0.0
        for layer in (0, 1):
            life = (t + layer * LIFE / 2) / LIFE
            number = int(np.floor(life))
            phase = life - number
            weight = np.sin(np.pi * phase) ** 2
            if weight < 1e-3:
                continue
            days = np.float32((phase - 0.5) * LIFE)
            x = ((lon - turn * days) * np.float32(1 / (2 * np.pi))) % 1.0 * FIELD_W - 0.5
            y = np.clip((0.5 - lat * np.float32(1 / np.pi)) * FIELD_H - 0.5, 0, FIELD_H - 1.001)
            i, j = np.floor(x).astype(np.int32), y.astype(np.int32)
            fx, fy = x - i, y - j
            i0, i1 = i % FIELD_W, (i + 1) % FIELD_W
            field = self.fields[layer * 8 + number]
            row = j * FIELD_W
            top, low = field.take(row + i0), field.take(row + FIELD_W + i0)
            top += (field.take(row + i1) - top) * fx
            low += (field.take(row + FIELD_W + i1) - low) * fx
            top += (low - top) * fy
            north = north + np.float32(weight) * top.imag
            east = east + np.float32(weight) * (top.real + top.imag * np.cos(lat) * shear * days)  # keeps the stretched swirls free of sources
        return east, north

    def at(self, p, t):
        """Velocity in radians a day as a 3D vector."""
        x, y, z = p[..., 0], p[..., 1], np.clip(p[..., 2], -1, 1)
        lon, lat = np.arctan2(y, x), np.arcsin(z)
        cos = np.maximum(np.sqrt(np.maximum(1 - z * z, 0)), 1e-4)
        turn, shear = self.table(self.turn, lat), self.table(self.shear, lat)
        east, north = self.eddies(lon, lat, turn, shear, t)
        zonal = turn * cos

        f = self.cfg.get("festoons", 0)
        if f:
            along = lon - 104 * self.per * t
            wave = np.exp(-((lat / RAD - 7.5) / 2.6) ** 2) * (0.55 + 0.45 * np.sin(along * 2 + 1.3) * np.cos(along * 3))
            north = north + f * 24 * self.per * wave * (np.cos(9 * along + 1.1 * np.sin(along * 2)) + 0.8 * np.cos(17 * along + 0.9 * np.sin(along * 4 + 1)))
        if self.cfg.get("swirl"):  # makes the storm on the pole uneven, not a perfect disc
            wave = np.exp(-((lat / RAD + 71) / 7) ** 2)
            north = north + self.per * wave * (22 * np.cos(2 * lon - 1.1 * t) + 14 * np.cos(3 * lon - 1.7 * t + 1))
        for s in self.storms:
            if s["wake"]:  # rough air to the west of a great storm, on its side facing the equator
                behind = (lon - np.float32((s["lon"] * RAD + s["turn"] * t) % (2 * np.pi)) + 2 * np.pi) % (2 * np.pi) / RAD - 360  # 0 to -360
                rough = 1 + s["wake"] * 3.0 * smoothstep(-95, -45, behind) * smoothstep(-6, -12, behind) * np.exp(-((lat / RAD + 15.5) / 5) ** 2)
                east, north = east * rough, north * rough

        begun = float(smoothstep(0, 1, t - self.cfg["days"] + SPINNING))
        for s, ex, ey, r2, near in self.near(lon, lat, t):
            ring = (1 if s["kind"] == "great" else begun) * s["v"] * self.per * r2 * np.exp(1.5 * (1 - r2)) * s["spin"] * (1 if s["lat"] < 0 else -1)
            calm = 1 - np.exp(-r2 * r2 * 0.35)  # the inside keeps together
            zonal[near] = zonal[near] * calm + (1 - calm) * s["turn"] * cos[near]
            east[near] = east[near] * calm - ring * ey
            north[near] = north[near] * calm + ring * ex * (s["b"] / s["a"])

        east = (east + zonal) / cos
        return np.stack([-y * east - z * x / cos * north, x * east - z * y / cos * north, cos * north], -1)

    def near(self, lon, lat, t, reach=9.0):
        """The storms that touch these points, with the place inside them. r2 = 1 is the ring of the strongest wind."""
        low, high, west, east = lat.min(), lat.max(), lon.min(), lon.max()
        for s in self.storms:
            b = s["b"] * RAD
            if s["lat"] * RAD + 3 * b < low or s["lat"] * RAD - 3 * b > high:
                continue
            middle, wide = s["lon"] * RAD + s["turn"] * t, 3 * s["a"] * RAD / np.cos(s["lat"] * RAD)
            if (middle + wide - west) % (2 * np.pi) > east - west + 2 * wide:
                continue
            ey = (lat - np.float32(s["lat"] * RAD)) / np.float32(b)
            away = (lon - np.float32(middle % (2 * np.pi)) + np.float32(np.pi)) % np.float32(2 * np.pi) - np.float32(np.pi)
            ex = away * np.float32(np.cos(s["lat"] * RAD) / (s["a"] * RAD))
            r2 = ex * ex + ey * ey
            near = np.nonzero(r2 < reach)
            if len(near[0]):
                yield s, ex[near], ey[near], r2[near], near


def liveliness(cfg):
    """How strong the swirls are at each latitude. Jets keep the bands apart: few swirls cross them, most stay between two of them."""
    lat = np.linspace(-90, 90, 721)
    strength = np.interp(lat, *cfg["lively"])
    for at, speed in cfg["jets"]:
        if 0 < abs(at) < 62:
            strength *= 1 - cfg.get("barrier", 0.75) * min(1, abs(speed) / 30) * np.exp(-((lat - at) / 1.6) ** 2)
    return lat, strength


def make_field(path, cfg, seed):
    """One set of swirls: speed to the east (real) and north (imaginary) on a grid, from the slope of a noise. Such a wind has no sources."""
    rows, lively = [], liveliness(cfg)
    for first in range(0, FIELD_H, 32):
        p = points(FIELD_W, FIELD_H, first, min(first + 32, FIELD_H))
        lat = np.degrees(np.arcsin(p[..., 2]))
        total = sum(gradient_noise(p * np.float32(f), seed + 31 * k) * f ** -cfg.get("slope", 1.35) for k, f in enumerate((3.5, 7.0, 14.0, 26.0, 42.0)))
        rows.append(total * np.interp(lat, *lively).astype(np.float32))
    stream = np.concatenate(rows).astype(np.float64)
    beyond = np.concatenate([np.roll(stream[:1], FIELD_W // 2, 1), stream, np.roll(stream[-1:], FIELD_W // 2, 1)])  # over the poles
    out = np.zeros((FIELD_H, FIELD_W), np.complex64)
    out.real = (beyond[2:] - beyond[:-2]) / (2 * np.pi / FIELD_H)  # rows run south
    cell = 2 * np.pi / FIELD_W
    for j in range(FIELD_H):
        cos = np.sin((j + 0.5) / FIELD_H * np.pi)
        k = int(np.clip(round(0.004 / (cos * cell)), 1, FIELD_W // 4))  # neighbours are too close for float near the poles
        out.imag[j] = (np.roll(stream[j], -k) - np.roll(stream[j], k)) / (2 * cos * np.sin(k * cell))
    np.save(path, out.ravel())
    weight = np.sin((np.arange(FIELD_H) + 0.5) / FIELD_H * np.pi)
    return float(((np.abs(out) ** 2).mean(1) * weight).sum() / weight.sum())


# ---------------------------------------------------------------- picture

def colour(cfg, wind, now):
    """Linear colour of the air that is at these places now."""
    late, p = trace(cfg, wind, now)
    lon, lat = np.arctan2(p[..., 1], p[..., 0]), np.arcsin(np.clip(p[..., 2], -1, 1))
    deg = lat / RAD
    s = cfg["seed"] * 1000
    v = np.interp(deg, *profile(cfg)).astype(np.float32)

    pole = smoothstep(50, 68, np.abs(deg))
    patches = fractal(p * np.float32(1.1), s + 1, 3)
    mottle = fractal(p * np.float32(8.0), s + 2, 4, 0.7)
    streaks = fractal(p * np.array([2.2, 2.2, 26.0], np.float32), s + 4, 4, 0.7)
    v += cfg.get("patches", 1.0) * (0.085 * patches + (0.065 + 0.055 * pole) * mottle) + cfg.get("streaks", 1.0) * (0.085 - 0.06 * pole) * streaks
    red = 0.6 * fractal(p * np.float32(1.7), s + 3, 3) + 0.25 * mottle

    if "banks" in cfg:  # loose banks of cloud with large holes, not rings around the planet
        large, middle, flat = cfg["banks"]
        rough = 0.35 + smoothstep(-0.5, 0.7, fractal(p * np.array([1.5, 1.5, 4.0], np.float32), s + 9, 2))  # smooth banks beside torn ones
        v += large * fractal(p * np.array([1.0, 1.0, flat], np.float32), s + 5, 2, 0.55)
        v += middle * rough * fractal(p * np.array([3.4, 3.4, 3.4 * flat], np.float32), s + 6, 4, 0.55)
        v += 0.11 * (rough - 1) * streaks
        v -= 0.21 * smoothstep(48, 80, np.abs(deg))  # thin at the poles, but not bare
        relief = 0.76 + 0.24 * smoothstep(-0.9, 0.9, rough * (0.9 * streaks + 0.7 * mottle) + 1.8 * (v - 0.6))  # high tops are brighter
        return np.stack([0.90 * smoothstep(*cfg["veil"], v), relief, relief], -1)
    if cfg.get("veil"):
        thin = 0.6 * fractal(p * np.array([1.6, 1.6, 9.0], np.float32), s + 5, 5, 0.6) + 0.5 * patches
        return np.repeat(np.clip(0.065 + 0.075 * thin, 0, 0.35)[..., None], 3, -1)

    ramp = cfg["ramp"]
    stops = np.array([k for k, _ in ramp], np.float32)
    table = np.array([c for _, c in ramp], np.float32)

    for st, ex, ey, r2, near in wind.near(lon, lat, 0.0, 4.0):
        core, ring = np.exp(-(r2 / 0.75) ** 2), np.exp(-((r2 - 1.35) / 0.55) ** 2)
        kind = st["kind"]
        if kind == "white":
            v[near] += core * (0.90 - v[near]) * 0.75 - 0.07 * ring
        elif kind == "pale":
            v[near] += 0.13 * core - 0.05 * ring
        elif kind == "barge":
            v[near] += core * (0.06 - v[near]) * 0.7
        elif kind == "dark":
            v[near] += -0.13 * core + 0.05 * ring
        elif kind == "great":
            inside = smoothstep(-1.45, -0.85, -r2)
            grain = fractal(np.stack([ex, ey, r2 * 2.5], -1).astype(np.float32) * 1.3, s + 8, 4, 0.6)
            v[near] += inside * (0.36 + 0.11 * grain + 0.10 * smoothstep(-0.35, 0, -r2) - v[near]) + 0.55 * np.exp(-((r2 - 1.9) / 0.40) ** 2) * (0.90 - v[near])
            red[near] += inside * (1.5 - 0.7 * smoothstep(0.5, 1.2, r2) - red[near])

    v = np.clip(v, 0, 1)
    rgb = np.stack([np.interp(v, stops, table[:, c]) for c in range(3)], -1).astype(np.float32)
    if "tones" in cfg:
        at, tones = zip(*cfg["tones"])
        rgb *= np.stack([np.interp(deg, at, np.array(tones)[:, c]) for c in range(3)], -1).astype(np.float32)
    lean = np.array(cfg["blush"], np.float32)
    rgb *= 1 + (lean - 1) * np.clip(red, -1.5, 3)[..., None]
    haze = np.array(cfg["haze"], np.float32)
    today = np.degrees(np.arcsin(np.clip(np.abs(now[..., 2]), 0, 1)))
    amount = (cfg.get("hood", 0.55) * smoothstep(48, 80, today))[..., None]
    grey = rgb.mean(-1, keepdims=True) / haze.mean()
    rgb += amount * (haze * grey - rgb)

    if "cirrus" in cfg:
        high = np.degrees(np.arcsin(np.clip(late[..., 2], -1, 1)))
        wisps = fractal(late * np.array([2.6, 2.6, 24.0], np.float32), s + 6, 5, 0.62)
        fields = fractal(late * np.float32(1.5), s + 7, 3)
        cover = sum(much * np.exp(-((high - at) / wide) ** 2) for at, wide, much in cfg["cirrus"])
        cloud = smoothstep(0, 1.1, 0.55 * wisps + 0.75 * fields - 1.25 + 2.6 * cover)[..., None]
        rgb += 0.9 * cloud * (np.array(cfg.get("cirrus_colour", (240, 247, 252)), np.float32) - rgb)
    return np.clip(rgb / 255, 0, 1) ** 2.2


@lru_cache
def profile_of(bands, seed, strength, soft):
    lat = np.linspace(-90, 90, 1441)
    kernel = np.exp(-0.5 * (np.arange(-40, 41) * 0.125 / soft) ** 2)
    level = np.interp(lat, *np.array(bands).T)
    level = np.convolve(np.pad(level, 40, "edge"), kernel / kernel.sum(), "valid")
    return lat, level + strength * (1 - 0.8 * smoothstep(50, 66, np.abs(lat))) * np.interp(lat, *thin_lines(seed))


def profile(cfg):
    """Brightness of the bands, with fine stripes in them."""
    return profile_of(tuple(cfg["bands"]), cfg["seed"], cfg.get("lines", 1.0), cfg.get("soft", 0.9))


def thin_lines(seed):
    rng = np.random.default_rng(seed + 77)
    lat = [-90.0]
    while lat[-1] < 90:
        lat.append(lat[-1] + rng.uniform(0.35, 1.8))
    lat = np.array(lat)
    return lat, rng.normal(0, 0.10, len(lat))


def trace(cfg, wind, p):
    """Where the air was a short while ago (for clouds high up) and at the beginning."""
    t, late, short = float(cfg["days"]), None, cfg["days"] - cfg.get("cirrus_days", 1.6)
    while t > 1e-6:
        if late is None and t <= short + 1e-6:
            late = p
        dt = min(STEP, t)
        half = p - np.float32(dt / 2) * wind.at(p, t)
        half /= np.linalg.norm(half, axis=-1, keepdims=True)
        p = p - np.float32(dt) * wind.at(half, t - dt / 2)
        p /= np.linalg.norm(p, axis=-1, keepdims=True)
        t -= dt
    return late, p


def config(name):
    cfg = dict(GIANTS[name])
    cfg.setdefault("lively", ([-90, -60, -30, -15, -5, 0, 5, 15, 30, 60, 90], [1.2, 1.2, 0.9, 1.2, 0.7, 0.4, 0.7, 1.2, 0.9, 1.2, 1.2]))
    return cfg


def field_jobs(cfg):
    lives = int(np.ceil(cfg["days"] / LIFE)) + 1
    return [(layer * 8 + n, cfg["seed"] * 100 + layer * 50 + n * 7) for layer in (0, 1) for n in range(lives)]


@lru_cache(1)
def load_wind(name, folder, power):
    cfg = config(name)
    scale = np.float32(cfg["eddies"] * cfg.get("per", PER_MS) / power ** 0.5)
    return cfg, Wind(cfg, {k: np.load(f"{folder}/{name}{k}.npy") * scale for k, _ in field_jobs(cfg)})


def rows(name, folder, power, w, h, supersample, first):
    cfg, wind = load_wind(name, folder, power)
    now = points(w, h, first, min(first + BAND_ROWS, h))
    linear = np.concatenate([colour(cfg, wind, block) for block in np.split(now, w // BLOCK, 1)], 1)
    s = supersample
    return linear.reshape(linear.shape[0] // s, s, w // s, s, 3).mean((1, 3)).astype(np.float32)


def flow(name, folder, power, w, h, first):
    """The wind at the end, to the east and north in radians a day. The planet's own turning is left out."""
    cfg, wind = load_wind(name, folder, power)
    p = points(w, h, first, min(first + BAND_ROWS, h))
    v = wind.at(p, float(cfg["days"]))
    x, y, z = p[..., 0], p[..., 1], p[..., 2]
    cos = np.sqrt(1 - z * z)
    return np.stack([(x * v[..., 1] - y * v[..., 0]) / cos, v[..., 2] / cos], -1)


def wind_map(speeds):
    """Red = to the east, green = to the north, grey = calm. The root leaves more steps for slow winds. The fastest one is at the end of the scale."""
    share = speeds / np.abs(speeds).max()
    rgb = np.concatenate([np.sign(share) * np.sqrt(np.abs(share)) * 127 + 128, np.full_like(share[..., :1], 128)], -1)
    return (rgb + 0.5).astype(np.uint8)


def stands_still(name):
    """The haze is too thin to see it move."""
    return GIANTS[name].get("veil") is True


def build(names, width, supersample, pictures=True):
    """Yields name, picture (or None) and wind map (or None), one after the other."""
    folder = tempfile.mkdtemp(prefix="svfx_giant_")
    try:
        with ProcessPoolExecutor(max(1, (os.cpu_count() or 2) * 3 // 4)) as pool:
            powers = {name: [pool.submit(make_field, f"{folder}/{name}{k}.npy", config(name), seed) for k, seed in field_jobs(config(name))] for name in names}
            w, h = width * supersample, width // 2 * supersample
            for name in names:
                power = float(np.mean([f.result() for f in powers[name]]))
                veil, still = GIANTS[name].get("veil"), stands_still(name)
                speeds = None if still else np.concatenate(list(pool.map(partial(flow, name, folder, power, WIND_W, WIND_W // 2), range(0, WIND_W // 2, BAND_ROWS))))
                rgb = None
                if pictures:
                    linear = np.concatenate(list(pool.map(partial(rows, name, folder, power, w, h, supersample), range(0, h, BAND_ROWS))))
                    rgb = linear if veil else np.clip(linear, 0, 1) ** (1 / 2.2)
                yield name, rgb, None if still else wind_map(speeds)
    finally:
        shutil.rmtree(folder)


# ---------------------------------------------------------------- checks

def octaves(rgb):
    """Contrast along the bands in percent of the brightness, for waves 1, 2-3, 4-7, 8-15 ... around the planet, within 40 degrees."""
    h, w = rgb.shape[:2]
    grey = rgb.mean(-1)[int(h * 50 / 180):int(h * 130 / 180)]
    grey = grey / grey.mean(1, keepdims=True) - 1
    power = 2 * np.abs(np.fft.rfft(grey, axis=1) / w) ** 2
    power = power.mean(0)
    return [100 * power[2 ** k:2 ** (k + 1)].sum() ** 0.5 for k in range(int(np.log2(w)) - 1)]


def seam(rgb):
    """Step between last and first column, compared with the usual step between the 8x8 blocks of a jpg, which is a bit larger than inside them."""
    step = np.abs(np.diff(rgb, axis=1))[:, 7::8].mean()
    return float(np.abs(rgb[:, 0] - rgb[:, -1]).mean() / step)


def picture(name, folder):
    return folder / f"svfx_giant_{name}.{'png' if GIANTS[name].get('veil') else 'jpg'}"


def load(name, folder):
    rgb = np.asarray(Image.open(picture(name, folder)), np.float32) / 255
    return np.repeat(rgb[..., 3:], 3, -1) if GIANTS[name].get("veil") else rgb


def average(rgb):
    """As seen on the sphere, where the poles are small. 0 to 255"""
    h, w = rgb.shape[:2]
    area = np.sin((np.arange(h) + 0.5) / h * np.pi)[:, None, None]
    return (rgb * area).sum((0, 1)) / area.sum() / w * 255


def known_averages():
    """GiantLooks.java counts on these colours: it works out edge, haze and the tint of the hand-made giants from them."""
    code = (ROOT / "src" / "stellarvisuals" / "GiantLooks.java").read_text(encoding="utf-8")
    return {m[0]: tuple(map(int, m[1:])) for m in re.findall(r'[A-Z]+\("([a-z]+)", (\d+), (\d+), (\d+)\)', code)}


def faults(name, rgb, out):
    """What is wrong with a finished picture. The detail was chosen by eye beside the giants of the game and of Unknown Skies."""
    found = []
    if rgb.shape[:2] != (H, W):
        found.append(f"{rgb.shape[1]}x{rgb.shape[0]} instead of {W}x{H}, a draft?")
    if not stands_still(name):
        wind = out / f"svfx_giant_{name}_wind.png"
        if not wind.exists() or Image.open(wind).size != (WIND_W, WIND_W // 2):  # the game would not start without it
            found.append("the wind map is missing or has the wrong size")
    if not 0.8 < seam(rgb) < 1.25:
        found.append(f"the seam shows ({seam(rgb):.2f})")
    if GIANTS[name].get("veil"):
        cover = average(rgb)[0] / 255
        low, high = (0.04, 0.09) if GIANTS[name]["veil"] is True else (0.395, 0.435)  # GiantLooks.java counts on 0.415
        if not low < cover < high:
            found.append(f"covers {cover:.3f} of the planet")
        return found
    known = known_averages().get(name)
    if known is None or np.abs(average(rgb) - known).max() > 3:
        found.append(f"average colour {np.round(average(rgb)).astype(int)}, but GiantLooks.java says {known}")
    coarse, fine = DETAIL[name]
    waves = octaves(rgb)
    for what, now, wanted in (("coarse", np.hypot.reduce(waves[1:5]), coarse), ("fine", np.hypot.reduce(waves[5:9]), fine)):
        if abs(now / wanted - 1) > 0.2:
            found.append(f"{what} detail {now:.2f} instead of {wanted}")
    return found


def main():
    args = sys.argv[1:]
    width, supersample = (W // 2, 1) if "--draft" in args else (W, SUPERSAMPLE)
    out = next((Path(a[6:]) for a in args if a.startswith("--out=")), OUT)
    width = next((int(a[7:]) for a in args if a.startswith("--size=")), width)
    names = [a for a in args if not a.startswith("--")] or list(GIANTS)
    out.mkdir(parents=True, exist_ok=True)
    begin = time.time()
    bad = 0
    if "--check" in args:
        done = ((name, load(name, out), None) for name in names)
    else:
        done = build(names, width, supersample, "--wind" not in args)
    for name, rgb, wind in done:
        if wind is not None:
            Image.fromarray(wind, "RGB").save(out / f"svfx_giant_{name}_wind.png", optimize=True)
        if rgb is None:
            print(f"wind of {name} after {time.time() - begin:.0f} s", flush=True)
            continue
        path = picture(name, out)
        if "--check" not in args:
            eight = (np.clip(rgb, 0, 1) * 255 + 0.5).astype(np.uint8)
            if GIANTS[name].get("veil"):
                light = eight[..., 1:2] if "banks" in GIANTS[name] else np.full_like(eight[..., :1], 255)
                Image.fromarray(np.concatenate([light, light, light, eight[..., :1]], -1), "RGBA").save(path)
            else:
                Image.fromarray(eight, "RGB").save(path, quality=94, subsampling=0)
        waves = octaves(rgb)
        print(f"{path.name}  {path.stat().st_size // 1024} KiB  after {time.time() - begin:.0f} s  average {np.round(average(rgb)).astype(int)}  seam {seam(rgb):.2f}  "
              f"detail {np.hypot.reduce(waves[1:5]):.2f} {np.hypot.reduce(waves[5:9]):.2f}", flush=True)
        for fault in faults(name, rgb, out) if "--check" in args or (width == W and supersample == SUPERSAMPLE) else []:
            bad += 1
            print("  WRONG:", fault, flush=True)
    if bad:
        sys.exit(f"{bad} faults")


if __name__ == "__main__":
    main()
