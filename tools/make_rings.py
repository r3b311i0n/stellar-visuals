"""Generates the dust and ice rings of the campaign map in graphics/svfx/rings/.

Usage: python tools/make_rings.py [folder]     (another folder for trying things out)

Two sheets with four bands each, side by side. The game bends a band around its planet or star: left is inside, down is
along the ring, where the picture repeats. It often draws the same band several times on top of itself, turned.

A band is painted in layers: haze with ringlets and clouds, fine grain that gathers in the same places, a few solid pieces.
OPACITY and LIGHT say how much of both every ring has where. Players recognise a ring by that, so the haze always fills up
what grain and pieces leave open. Change the look in BANDS, not the tables.

The pieces are finished rocks of make_asteroids.py. Run this script again after changing those.
"""
import sys
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import numpy as np
from PIL import Image

from make_asteroids import EXTENT, load_levels, spread, unit
from make_star_surfaces import smoothstep

OUT = Path(__file__).resolve().parent.parent / "graphics" / "svfx" / "rings"

LENGTH, WIDTH = 1024, 256
EDGE = 6  # empty columns at both sides, or neighbouring bands bleed in when zoomed out
LUMA = np.array([0.2126, 0.7152, 0.0722])
LIGHT_FROM = unit(np.array([-0.42, 0.0, 1.0]))  # from above and a little from the inside: planets are lit from any side
BRIGHTEST_HAZE = 0.86  # above that it loses its colour
SLANT = np.radians(5)  # of the short wakes. More, or slanted clouds, and the discs of black holes look like twisted rope

# Average across each band in steps of 8 px, in thousandths. Light is brightness times opacity.
OPACITY = {
    "dust0": [0, 0, 1, 8, 12, 16, 24, 35, 46, 50, 73, 95, 141, 163, 166, 184, 103, 77, 76, 60, 50, 35, 19, 12, 7, 4, 2, 1, 0, 0, 0, 0],
    "dust1": [2, 5, 14, 44, 67, 91, 130, 133, 156, 192, 230, 254, 269, 254, 212, 185, 170, 164, 162, 154, 141, 122, 116, 113, 98, 78, 55, 34, 17, 6, 1, 0],
    "dust2": [2, 11, 24, 55, 165, 280, 300, 351, 295, 302, 346, 381, 465, 563, 558, 575, 557, 419, 269, 473, 479, 316, 376, 389, 393, 354, 295, 94, 36, 18, 5, 0],
    "dust3": [0, 0, 0, 0, 3, 17, 38, 56, 65, 71, 77, 119, 144, 150, 131, 113, 123, 109, 107, 101, 100, 92, 94, 111, 130, 132, 84, 53, 39, 13, 0, 0],
    "ice0": [0, 1, 2, 20, 31, 45, 96, 161, 198, 218, 294, 409, 284, 235, 192, 157, 102, 99, 112, 58, 45, 19, 6, 4, 1, 0, 0, 0, 0, 0, 0, 0],
    "ice1": [0, 6, 11, 27, 47, 79, 130, 209, 249, 221, 206, 209, 240, 260, 256, 245, 231, 214, 196, 171, 161, 134, 110, 101, 86, 68, 50, 25, 6, 1, 0, 0],
    "ice2": [0, 0, 1, 4, 12, 27, 53, 123, 179, 227, 280, 270, 294, 339, 410, 232, 215, 239, 271, 222, 194, 202, 201, 128, 90, 70, 48, 25, 10, 2, 0, 0],
    "ice3": [0, 0, 4, 29, 114, 210, 285, 342, 434, 466, 372, 344, 289, 348, 319, 322, 358, 526, 437, 379, 371, 479, 251, 284, 223, 98, 64, 58, 21, 5, 1, 0],
}
LIGHT = {
    "dust0": [0, 0, 0, 3, 4, 6, 8, 12, 16, 19, 28, 36, 55, 61, 63, 70, 39, 28, 27, 22, 18, 13, 8, 5, 3, 2, 1, 0, 0, 0, 0, 0],
    "dust1": [1, 3, 8, 20, 31, 43, 61, 63, 70, 82, 95, 102, 108, 102, 88, 79, 73, 70, 68, 63, 55, 47, 44, 43, 37, 29, 21, 13, 6, 2, 0, 0],
    "dust2": [0, 3, 7, 17, 60, 128, 140, 171, 107, 119, 158, 193, 252, 316, 311, 320, 273, 187, 97, 145, 147, 97, 116, 136, 182, 144, 89, 34, 16, 10, 2, 0],
    "dust3": [0, 0, 0, 0, 1, 6, 13, 20, 23, 25, 28, 43, 59, 66, 46, 41, 45, 39, 33, 32, 35, 30, 27, 31, 35, 36, 24, 15, 12, 4, 0, 0],
    "ice0": [0, 0, 1, 14, 20, 26, 56, 96, 120, 125, 163, 223, 157, 132, 109, 89, 57, 56, 62, 32, 25, 11, 3, 2, 1, 0, 0, 0, 0, 0, 0, 0],
    "ice1": [0, 3, 6, 18, 33, 58, 96, 151, 177, 170, 169, 179, 203, 220, 218, 210, 198, 181, 163, 138, 124, 103, 83, 68, 54, 42, 30, 14, 4, 0, 0, 0],
    "ice2": [0, 0, 0, 1, 7, 16, 34, 77, 111, 142, 176, 176, 196, 227, 273, 161, 151, 170, 194, 159, 140, 147, 156, 108, 82, 63, 42, 20, 7, 1, 0, 0],
    "ice3": [0, 0, 2, 16, 68, 130, 165, 183, 232, 243, 206, 207, 190, 234, 219, 202, 208, 300, 243, 213, 209, 266, 139, 160, 131, 62, 41, 37, 15, 3, 0, 0],
}

# tint:     red and blue of the whole band in relation to its brightness
# side:     how much more red and blue the outer side has than the inner
# drift:    how far the edges wander, in px
# clouds, ringlets, sand: contrast of each structure in the haze
# lines:    single ringlets (+) and gaps (-): column, half width in px, strength
# rows:     the same, but only for the grain
# grain:    number, smallest and largest diameter in px, brightness, share that is left on the outer side
# loose:    how much the grain gathers in looser and denser places along the ring
# pieces:   rocks, number, smallest and largest diameter, brightness, first and last column
# mix:      share of the grains with a stronger colour, and how much stronger
# warm:     a lane of another tint: column, half width, how much more red and less blue
BANDS = {
    "dust0": dict(tint=(1.086, 0.882), side=(0, 0.02), drift=2, clouds=0.16, ringlets=0.20, sand=0.16, lines=[(118, 4, 0.25)],
                  grain=(4600, 1.0, 2.9, 0.44, 1), loose=0.15, mix=(0.35, 0.10),
                  pieces=[("dark stony", 130, 3, 5.5, 0.36, 66, 165)]),
    "dust1": dict(tint=(1.093, 0.875), side=(0, 0.02), drift=1.2, clouds=0.12, ringlets=0.12, sand=0.10, lines=[],
                  grain=(5200, 0.9, 2.4, 0.31, 0.35), loose=0.22, mix=(0.3, 0.08), pieces=[]),
    "dust2": dict(tint=(1.043, 0.915), side=(-0.03, 0.05), drift=0.5, clouds=0.05, ringlets=0.38, sand=0.11,
                  lines=[(41, 1.5, 0.5), (51, 1.2, -0.5), (89, 3, -0.6), (98, 1.2, 0.3), (138, 1.5, -0.3), (149, 3, -0.9),
                         (172, 2.5, -0.8), (185, 1, -0.4), (197, 3, 0.4)],
                  grain=(11000, 0.9, 2.6, 0.52, 1), loose=0.18, mix=(0.4, 0.05),
                  pieces=[("stony", 130, 3, 6, 0.58, 96, 208)]),
    "dust3": dict(tint=(1.082, 0.853), side=(-0.02, 0.02), drift=2, clouds=0.20, ringlets=0.18, sand=0.16,
                  lines=[(105, 5, 0.3), (203, 4, 0.2)], rows=[(106, 7, 0.3)],
                  grain=(2900, 1.0, 2.9, 0.40, 0.3), loose=0.18, mix=(0.35, 0.22),
                  pieces=[("stony dark", 100, 3, 5.5, 0.36, 66, 150)]),
    "ice0": dict(tint=(0.946, 1.082), side=(0, 0.02), drift=2, clouds=0.16, ringlets=0.20, sand=0.14, lines=[(91, 4, 0.15)],
                 grain=(5200, 1.0, 3.5, 0.72, 1), loose=0.16, mix=(0.5, -0.05),
                 pieces=[("ice stony", 210, 3.2, 8, 0.62, 34, 165)]),
    "ice1": dict(tint=(0.934, 1.099), side=(-0.05, 0.08), drift=1.2, clouds=0.11, ringlets=0.12, sand=0.09, lines=[],
                 grain=(4200, 1.0, 3.3, 0.64, 0.25), loose=0.25, mix=(0.5, -0.05),
                 pieces=[("ice stony", 190, 3.2, 7.8, 0.62, 36, 112), ("ice stony", 40, 3, 5, 0.6, 108, 165)]),
    "ice2": dict(tint=(0.961, 1.049), side=(0.03, -0.04), drift=0.8, clouds=0.08, ringlets=0.28, sand=0.12,
                 rows=[(115, 1.5, 1.3)],
                 lines=[(115, 1.6, 0.3), (124, 2, -0.5), (147, 2, 0.4), (158, 1.5, -0.4), (184, 1.5, 0.4)],
                 grain=(5600, 1.0, 2.8, 0.56, 0.7), loose=0.22, mix=(0.5, -0.05),
                 pieces=[("ice stony", 250, 3.2, 7.8, 0.62, 48, 112), ("ice stony", 130, 3, 6, 0.6, 124, 180)]),
    "ice3": dict(tint=(0.916, 1.091), side=(0, 0), warm=(110, 9, 0.05), drift=0.5, clouds=0.05, ringlets=0.38, sand=0.10,
                 lines=[(57, 1, 0.4), (63, 1, 0.4), (77, 1.2, 0.5), (84, 2, -0.5), (107, 1, 0.7), (119, 1, 0.7), (126, 2, -0.6), (138, 2, 0.5),
                        (143, 1, -0.6), (162, 1.5, -0.4), (170, 1.5, 0.8), (178, 2.5, -0.8)],
                 grain=(8000, 0.9, 2.6, 0.54, 0.8), loose=0.30, mix=(0.5, -0.05),
                 pieces=[("ice stony", 250, 3.2, 7.8, 0.62, 32, 94), ("ice stony", 190, 3.2, 7.8, 0.62, 130, 172)]),
}
ROCKS = {
    "dark": ["rock_dark_01", "rock_dark_02", "rock_dark_03", "pebble_dark_01", "pebble_dark_02"],
    "stony": ["rock_stony_06", "rock_stony_07", "rock_stony_09", "pebble_stony_01", "pebble_stony_04"],
    "ice": ["rock_ice_01", "rock_ice_02", "rock_ice_03", "pebble_ice_01", "pebble_ice_02"],
}


# ---------------------------------------------------------------- noise and helpers

def smear(field, length, width, slant=0.0):
    """Gaussian blur drawn out along the ring. It is done with waves, so it wraps without a seam."""
    fy, fx = np.fft.fftfreq(LENGTH)[:, None], np.fft.rfftfreq(field.shape[1])[None, :]
    f_along, f_across = fx * np.sin(slant) + fy * np.cos(slant), fx * np.cos(slant) - fy * np.sin(slant)
    keep = np.exp(-2 * np.pi ** 2 * ((length * f_along) ** 2 + (width * f_across) ** 2))
    return np.fft.irfft2(np.fft.rfft2(field) * keep, field.shape)


def streaks(r, length, width, slant=0.0, octaves=3, gain=0.6, longest=400):
    """Noise drawn out along the ring, average 0 and spread 1, without rare peaks. Waves longer than the last number are left
    out: the eye finds them again at every repetition of the picture, and in discs of black holes they look like wool."""
    total = 0
    for k in range(octaves):
        layer = smear(r.standard_normal((LENGTH, 2 * WIDTH)), length / 2 ** k, width / 2 ** k, slant)
        total = total + gain ** k * layer / layer.std()
    waves = np.fft.rfft(total, axis=0) * (1 - np.exp(-(np.arange(LENGTH // 2 + 1) * longest / LENGTH) ** 2))[:, None]
    total = np.fft.irfft(waves, LENGTH, axis=0)[:, :WIDTH]
    return np.clip(total / total.std(), -1.9, 1.9)


def lanes(r):
    """Ringlets of uneven width and strength, average 0 and spread 1. They fade and return a little along the ring."""
    total = np.zeros(WIDTH)
    for size, weight in ((1.1, 0.4), (2.4, 0.6), (5.5, 0.8), (12, 0.6)):
        line = soften(r.standard_normal(3 * WIDTH), size)[WIDTH:2 * WIDTH]
        total += weight * line / line.std()
    total = np.tanh(1.2 * (total - total.mean()) / total.std())  # plateaus with clear edges
    return total / total.std() * (1 + 0.10 * streaks(r, 45, 5, 0, 2, longest=130))


def specks(r, share, size):
    """Dust too fine to draw grain by grain, average 0 and spread 1. Single dots: even noise looks like cloth when enlarged."""
    # A few strong dots among many weak ones, or the rows of the pixel grid show.
    layer = smear((r.random((LENGTH, 2 * WIDTH)) < share) * r.random((LENGTH, 2 * WIDTH)) ** 4, size, size)
    return ((layer - layer.mean()) / layer.std())[:, :WIDTH]


def soften(profile, sigma):
    """Gaussian blur of values across the band."""
    reach = np.arange(-int(4 * sigma + 1), int(4 * sigma + 1) + 1)
    kernel = np.exp(-0.5 * (reach / sigma) ** 2)
    return np.convolve(profile, kernel / kernel.sum(), "same")


def even_out(field, sigma=20):
    """Takes swells along the ring out of each lane, or the eye finds them again at every repetition of the picture."""
    return field * soften(field.mean(0), 6) / np.maximum(smear(field, sigma, 6), 1e-9)


def read_table(table, x):
    """Value of OPACITY or LIGHT at the columns x."""
    return np.interp(x, np.arange(len(table)) * 8 + 4, np.array(table) / 1000)


def scatter(r, density, count):
    """Random places that follow a density. Every piece gets its own share of the ring's length, so no clumps come up."""
    total = np.cumsum(density.ravel())
    place = np.searchsorted(total, (np.arange(count) + r.random(count)) / count * total[-1])
    return place % WIDTH + r.random(count), place // WIDTH + r.random(count)


# ---------------------------------------------------------------- grain and pieces

def draw_grain(r, density, count, low, high, mix):
    """Thousands of tiny rounded grains. Returns brightness (1 = facing the light), opacity and strength of the colour."""
    cx, cy = scatter(r, density, count)
    radius = (low + (high - low) * r.random(count) ** 1.8)[:, None] / 2
    turn, squash = r.uniform(0, np.pi, count)[:, None], r.uniform(0.62, 1.0, count)[:, None]
    tone, strength = r.uniform(0.70, 1.20, count)[:, None], r.uniform(0.35, 1.0, count)[:, None]
    reach = int(high / 2 + 2)
    dy, dx = (a.ravel()[None, :] for a in np.mgrid[-reach:reach + 1, -reach:reach + 1])
    column, row = np.floor(cx)[:, None] + dx, np.floor(cy)[:, None] + dy
    x, y = column + 0.5 - cx[:, None], row + 0.5 - cy[:, None]
    u, v = x * np.cos(turn) + y * np.sin(turn), (y * np.cos(turn) - x * np.sin(turn)) / squash
    out = np.hypot(u, v) / radius
    cover = np.clip((1 - out) * radius + 0.5, 0, 1) * np.minimum(1, strength * radius)
    up = np.sqrt(np.clip(1 - out ** 2, 0.08, 1))
    # Darker grains would need brighter haze around them, and the ring would light up when zoomed out.
    lit = (0.35 + 0.65 * np.clip(x / np.maximum(radius, 1) * LIGHT_FROM[0] * 0.8 + up * LIGHT_FROM[2], 0, 1)) * tone
    ok = (column >= 0) & (column < WIDTH) & (cover > 0)
    index = ((row % LENGTH) * WIDTH + column)[ok].astype(int)

    def add(values):
        return np.bincount(index, values, LENGTH * WIDTH).reshape(LENGTH, WIDTH)

    share, stronger = mix
    vivid = np.broadcast_to(np.where(r.random(count) < share, stronger, 0)[:, None], cover.shape)
    weight = add(cover[ok])
    opacity = 1 - np.exp(add(np.log1p(-0.97 * cover[ok])))
    return add((cover * lit)[ok]) / np.maximum(weight, 1e-6), opacity, add((cover * vivid)[ok]) / np.maximum(weight, 1e-6)


def draw_pieces(r, density, kinds, count, low, high):
    """Finished rocks from make_asteroids.py under our own light, kept apart from each other."""
    rocks = [load_levels(name) for kind in kinds.split() for name in ROCKS[kind]]
    light, opacity = np.zeros((LENGTH, WIDTH)), np.zeros((LENGTH, WIDTH))
    # Neighbours differ in size, or a chance group of large ones becomes a landmark.
    size = low + (high - low) * ((np.arange(count) * 0.618034 + 0.15 * r.random(count)) % 1) ** 2.4
    tries = 12
    xs, ys = scatter(r, density, count * tries)
    done = np.zeros((0, 3))
    for i, d in enumerate(size):
        for x, y in zip(xs[i * tries:(i + 1) * tries], ys[i * tries:(i + 1) * tries]):
            gap = np.hypot(done[:, 0] - x, (done[:, 1] - y + LENGTH / 2) % LENGTH - LENGTH / 2) - (done[:, 2] + d) / 2
            if EDGE + d < x < WIDTH - EDGE - d and (gap > 1).all():
                done = np.vstack([done, (x, y, d)])
                stamp(light, opacity, rocks[r.integers(len(rocks))], x, y, d, r.uniform(0, 2 * np.pi), r.uniform(0.5, 0.95), r.uniform(0.82, 1.1))
                break
    return light / np.maximum(opacity, 1e-6), opacity


def stamp(light, opacity, levels, cx, cy, diameter, turn, squash, tone):
    """Adds one rock, squashed along one side. The band wraps along the ring."""
    half, fine = diameter / 2 * EXTENT, 4
    level = next((l for l in reversed(levels) if len(l) >= half * 4), levels[0])
    n = len(level)
    columns, rows = (np.arange(int(c - half), int(c + half) + 2) for c in (cx, cy))
    sub = (np.arange(fine) + 0.5) / fine
    x, y = np.meshgrid((columns[:, None] + sub).ravel() - cx, (rows[:, None] + sub).ravel() - cy)
    c, s = np.cos(turn), np.sin(turn)
    i = np.floor(((x * c + y * s) / half * 0.5 + 0.5) * n).astype(int)
    j = np.floor(((y * c - x * s) / (half * squash) * 0.5 + 0.5) * n).astype(int)
    inside = (i >= 0) & (j >= 0) & (i < n) & (j < n)
    texel = level[np.clip(j, 0, n - 1), np.clip(i, 0, n - 1)] * inside[..., None]
    a = np.maximum(texel[..., 6], 1e-4)
    normal = unit(texel[..., 3:6] / a[..., None] * (1, 1 / squash, 1))
    facing = (normal[..., 0] * c + normal[..., 1] * s) * LIGHT_FROM[0] + normal[..., 2] * LIGHT_FROM[2]
    surface = texel[..., :3] @ LUMA / a
    surface = surface / (surface[a > 0.5].mean() if (a > 0.5).any() else 1)
    facing = np.clip(facing, 0, 1)
    lit = surface ** 1.3 * (0.46 + 0.50 * facing ** 1.8 + 0.14 * facing ** 14) * tone  # a darker rim looks like a drop of water
    shape = (len(rows), fine, len(columns), fine)
    cover, bright = a.reshape(shape).mean((1, 3)), (lit * a).reshape(shape).mean((1, 3))
    place = np.ix_(rows % LENGTH, columns)
    light[place] = bright + light[place] * (1 - cover)
    opacity[place] = cover + opacity[place] * (1 - cover)


# ---------------------------------------------------------------- bands

def build_band(name):
    look = BANDS[name]
    r = np.random.default_rng(7000 + list(BANDS).index(name))
    column = np.arange(WIDTH) + 0.5
    clouds = streaks(r, 24, 11, 0, 3, 0.5, 130)
    wakes = streaks(r, 6, 1.7, SLANT, 2) * smoothstep(-1.5, 1.5, clouds)  # in patches, not everywhere
    ringlets = lanes(r)
    sand = specks(r, 0.15, 0.6) + 0.5 * specks(r, 0.03, 0.85)
    # Everything below is laid out along x, a column that wanders a little on its way along the ring.
    x = column + look["drift"] * streaks(r, 60, 30, 0, 2)
    lines, rows = (sum((strength * np.exp(-0.5 * ((x - at) / half) ** 2) for at, half, strength in look.get(k, [])), np.zeros_like(x))
                   for k in ("lines", "rows"))
    fade = smoothstep(EDGE, EDGE + 16, np.minimum(column, WIDTH - column))
    layout = np.exp(look["clouds"] * clouds + look["ringlets"] * ringlets + lines) * fade
    wanted_light, wanted_opacity = read_table(LIGHT[name], column) * fade, read_table(OPACITY[name], column) * fade

    count, low, high, bright, outside = look["grain"]
    places = read_table(LIGHT[name], x) * np.interp(x, (60, 150), (1, outside)) * layout * np.exp(0.4 * lines + rows)
    places = places * np.exp(0.35 * wakes + look["loose"] * streaks(r, 16, 5, 0, 3, longest=130))
    value, opacity, vivid = draw_grain(r, even_out(places), count, low, high, look["mix"])
    light, vivid = value * opacity * bright, vivid * opacity
    solid = np.zeros_like(opacity)
    for kinds, count, low, high, bright, first, last in look["pieces"]:
        lane = smoothstep(first, first + 12, x) * smoothstep(-last, 12 - last, -x)
        gather = np.exp(1.5 * look["loose"] * streaks(r, 16, 9, 0, 2, longest=130))
        value, there = draw_pieces(r, even_out(lane * read_table(LIGHT[name], x) * gather), kinds, count, low, high)
        light = value * there * bright + light * (1 - there)
        opacity, vivid = there + opacity * (1 - there), vivid * (1 - there)
        solid = np.maximum(solid, there)

    # The haze fills what is missing of opacity and light, column by column. It rather gets denser than too bright.
    missing_light = soften(np.clip(wanted_light - light.mean(0), 0, 1), 5)
    missing = np.maximum(soften(np.clip(wanted_opacity - opacity.mean(0), 0, 1), 5), missing_light / BRIGHTEST_HAZE)
    depth = even_out(read_table(OPACITY[name], x) * layout * np.exp(0.08 * wakes + look["sand"] * sand))
    fill = np.ones(WIDTH)
    for _ in range(12):
        haze = (1 - np.exp(-depth * fill)) * (1 - opacity)
        fill = np.clip(fill * (missing + 1e-4) / (soften(haze.mean(0), 5) + 1e-4), 0.02, 20)
    haze_value = np.clip(missing_light / np.maximum(soften(haze.mean(0), 5), 1e-4), 0.18, BRIGHTEST_HAZE) * (1 + 0.05 * clouds + 0.03 * sand)
    haze_value *= 1 - 0.15 * smear(solid, 1.8, 1.8)  # pieces shade the dust around them a little, or they seem to float
    light, opacity = light + haze_value * haze, opacity + haze
    value = calm_edges(light, opacity)
    value *= wanted_light.sum() / (value * opacity).mean(0).sum()
    check(name, value * opacity, opacity)
    return colour(value, opacity, vivid / np.maximum(opacity, 1e-6), look, ringlets), opacity


def check(name, light, opacity):
    """Stops if a ring would no longer look like the one players know, or would show a seam or bleed into its neighbour."""
    for what, picture, table, limit in (("light", light, LIGHT, 0.1), ("opacity", opacity, OPACITY, 0.3)):  # haze may be denser
        wanted, there = soften(read_table(table[name], np.arange(WIDTH) + 0.5), 6), soften(picture.mean(0), 6)
        off = np.abs(there - wanted).max() / wanted.max()
        assert off < limit, f"{name}: {what} is off by {off:.2f}"
    steps = np.abs(light - np.roll(light, 1, 0)).mean(1)
    assert steps[0] < 1.5 * np.median(steps), f"{name}: seam"
    lane = soften(light.mean(0), 4)
    clump = (smear(light, 9, 4) / np.maximum(lane, 1e-6))[:, lane > 0.5 * lane.max()].max()
    assert clump < 1.65, f"{name}: a clump {clump:.2f} times as bright as its lane would show at every repetition"
    assert opacity[:, :EDGE].max() == 0 == opacity[:, -EDGE:].max(), f"{name}: the edges are not empty"


def calm_edges(light, opacity):
    """Brightness that suits both. The graphics card blends neighbouring colours without asking how opaque they are, so bright
    haze would draw a frame around every darker grain. Pixels fainter than their surroundings take over the brightness there."""
    around, dense = np.maximum(smear(light, 1.6, 1.6), 0), np.maximum(smear(opacity, 1.6, 1.6), 1e-6)
    own = np.clip(opacity / dense, 0, 1) ** 2
    return light / np.maximum(opacity, 1e-6) * own + around / dense * (1 - own)


def colour(value, opacity, vivid, look, ringlets):
    """Gives brightness a colour. It differs a little from ringlet to ringlet and from grain to grain."""
    outer = smoothstep(60, 200, np.arange(WIDTH)) - 0.5 + 0.15 * ringlets
    red, blue = (1 + (tint - 1) + side * outer for tint, side in zip(look["tint"], look["side"]))
    at, half, strength = look.get("warm", (0, 1, 0))
    warm = vivid + strength * np.exp(-0.5 * ((np.arange(WIDTH) - at) / half) ** 2)
    red, blue = red + warm, blue - 1.6 * warm
    for _ in range(2):  # the band as a whole keeps its tint
        red, blue = (c * tint / ((c * value * opacity).sum() / (value * opacity).sum()) for c, tint in ((red, look["tint"][0]), (blue, look["tint"][1])))
    green = (1 - LUMA[0] * red - LUMA[2] * blue) / LUMA[1]
    return np.clip(np.dstack([red, green, blue]) * value[..., None], 0, 1) * 255


def save(path, rgb, opacity):
    """The game blackens fully transparent pixels when loading, so those near visible ones get an invisible alpha of 1 of 255."""
    rgb, known = spread(rgb, opacity, 8)
    rounding = np.random.default_rng(1).random(opacity.shape)  # keeps faint haze from getting steps
    alpha = np.where(known, np.maximum(np.floor(opacity * 255 + rounding), 1), 0)
    Image.fromarray(np.dstack([np.clip(rgb + 0.5, 0, 255), alpha]).astype(np.uint8), "RGBA").save(path, optimize=True)


def main():
    folder = Path(sys.argv[1]) if len(sys.argv) > 1 else OUT
    folder.mkdir(parents=True, exist_ok=True)
    with ProcessPoolExecutor(4) as pool:
        bands = dict(zip(BANDS, pool.map(build_band, BANDS)))
    for sheet in ("dust", "ice"):
        rgb, opacity = zip(*(bands[f"{sheet}{i}"] for i in range(4)))
        save(folder / f"svfx_rings_{sheet}.png", np.concatenate(rgb, 1), np.concatenate(opacity, 1))


if __name__ == "__main__":
    main()
