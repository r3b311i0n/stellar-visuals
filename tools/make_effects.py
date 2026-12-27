"""Generates the pictures for fire, smoke and light in combat, in graphics/svfx/fx/.

Usage: python tools/make_effects.py [--draft] [light] [smoke] [fire] [blaze] [pieces] [boil] [noise] [shield]     (no names = all)
--draft works at half the resolution: about 8x faster, for tuning only.

The first three are sheets of 1024x1024 px, the largest size the game makes mipmaps for. Smaller mipmaps mix neighbouring
tiles, so every tile keeps an empty margin. FxTiles.java knows where each tile is.
  svfx_fx_light  white, shape in alpha. For additive drawing
  svfx_fx_smoke  2x2 puffs, lit from above, thickness in alpha. For normal drawing
  svfx_fx_fire   4x4 puffs, white, heat in alpha. For the fire of blasts and fighters
  svfx_fx_blaze  2 large and 8 small puffs, heat in white, thickness in alpha. For exploding ships, with or without shader
  svfx_fx_pieces 4x4 torn pieces of hull in colour. For normal drawing
  svfx_fx_boil   512x512 px, repeats in both directions. Billows that roll over the fire of ships
  svfx_fx_noise  256x256 px, repeats in both directions. For engine flames and trails: red = fine, green and blue = coarse
  svfx_fx_shield 256x256 px, repeats in both directions. For shields: red = fine, green = broad and blue = narrower waves without any detail
"""
import os
import sys
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import numpy as np
from PIL import Image

from make_star_surfaces import fbm, smoothstep, value_noise, worley

OUT = Path(__file__).resolve().parent.parent / "graphics" / "svfx" / "fx"
SIZE = 1024
MARGIN = 1 / 16  # empty border of a tile, as a share of its width
EDGE = 1 - 2 * MARGIN  # how far a shape may reach, if the tile goes from -1 to 1
OFFSET = 40  # keeps noise lattice coordinates positive


def grid(size):
    c = (np.arange(size, dtype=np.float32) + 0.5) / size * 2 - 1
    x, y = np.meshgrid(c, -c)  # y points up, as in the game
    return x, y


# ---------------------------------------------------------------- puffs of fire and smoke

TURN = np.array([[0.36, 0.48, -0.80], [-0.80, 0.60, 0.0], [0.48, 0.64, 0.60]], np.float32)  # hides the noise grid


def billows(p, seed, octaves):
    """Round lumps on top of larger round lumps, with sharp creases between them, roughly 0..1."""
    total, amp, norm = 0.0, 1.0, 0.0
    for o in range(octaves):
        nearest, _ = worley(p, seed + 10 * o)
        total = total + amp * (1 - np.minimum(nearest, 1) ** 2)
        norm += amp
        amp *= 0.55
        p = (p @ TURN) * 2.1 + 5
    return np.clip((total / norm - 0.35) / 0.6, 0, 1)


def puff(size, seed, lumps, solid, soft):
    """Looks straight down through a ball of turbulent gas.

    lumps: how many bulges fit across the ball. solid: how quickly the gas gets opaque. soft: how blurred its surface is.
    Returns the thickness of the gas, the height of its surface and how far that bulges out.
    """
    x, y = grid(size)
    steps = max(24, size // 6)
    through = np.ones_like(x)  # share of light that still gets through
    height, bulging, total = np.zeros_like(x), np.zeros_like(x), np.zeros_like(x)
    for k in range(steps):
        z = 1 - (k + 0.5) / steps * 2
        r = np.sqrt(x * x + y * y + z * z)
        inside = (r < EDGE) & (through > 0.01)  # the rest can't be seen
        if not inside.any():
            continue
        r = r[inside]
        p = np.stack([x[inside], y[inside], np.full_like(r, z)], -1)
        q = (p @ TURN) * lumps * 0.5 + OFFSET
        warp = np.stack([fbm(q * 1.4, seed + 50 + 7 * i, 3) for i in range(3)], -1) - 0.5
        bulge = billows(q + warp * 0.9, seed, 4)
        uneven = fbm(q * 0.6 + 3, seed + 90, 2) - 0.5  # not every ball is round, or they look like stamps
        surface = np.minimum(EDGE * (0.60 + 0.34 * bulge + 0.75 * uneven), EDGE)
        rho = smoothstep(0.0, soft, surface - r) * (0.2 + 0.8 * bulge)
        absorbed = through[inside] * (1 - np.exp(-rho * solid * 2 / steps))
        height[inside] += absorbed * z
        bulging[inside] += absorbed * bulge
        total[inside] += absorbed
        through[inside] -= absorbed
    safe = np.maximum(total, 1e-4)
    return total, height / safe, bulging / safe


def fire_tile(job):
    size, seed = job
    thick, height, bulge = puff(size, seed, 4.2, 9.0, 0.22)
    # Hot where the gas bulges out towards the viewer, cool in the creases and at the rim. All puffs use the full range.
    heat = bulge + 0.30 * np.clip(height, 0, 1)
    low, high = np.quantile(heat[thick > 0.6], (0.02, 0.985))
    return thick * (0.10 + 0.90 * np.clip((heat - low) / (high - low), 0, 1))


def blaze_tile(job):
    """Fire of exploding ships. Heat and thickness are apart, so that creases can be dark without being transparent."""
    size, seed, lumps = job
    thick, height, bulge = puff(size, seed, lumps, 11.0, 0.16)
    heat = bulge + 0.35 * np.clip(height, 0, 1)
    low, high = np.quantile(heat[thick > 0.6], (0.02, 0.985))
    heat = np.clip((heat - low) / (high - low), 0, 1) * (0.3 + 0.7 * smoothstep(0.05, 0.6, thick))  # thin gas cools first
    return heat, np.clip(thick, 0, 1)


def smoke_tile(job):
    size, seed = job
    thick, height, bulge = puff(size, seed, 4.6, 5.0, 0.34)
    # Lit from above and slightly from the side, so that the lumps stand out
    shade = bulge + 0.45 * np.clip(height, 0, 1)
    low, high = np.quantile(shade[thick > 0.5], (0.02, 0.99))
    shade = 0.28 + 0.72 * np.clip((shade - low) / (high - low), 0, 1)
    gy, gx = np.gradient(height)
    shade += np.clip((-gx + gy) * size / 60, -0.2, 0.2) * thick
    return np.clip(shade, 0, 1), np.clip(thick, 0, 1)


# ---------------------------------------------------------------- light

def falloff(r):
    """1 in the centre, exactly 0 at the edge of the tile."""
    return smoothstep(0, 1, np.clip(1 - r / EDGE, 0, 1))


def glow(size):
    x, y = grid(size)
    r = np.hypot(x, y)
    return (0.55 * np.exp(-(r / 0.30) ** 2) + 0.45 * np.exp(-r / 0.24)) * falloff(r) ** 0.5


def halo(size):
    """The wide light around an exploding ship. Much broader than the glow, which is only bright in the middle."""
    x, y = grid(size)
    r = np.hypot(x, y) / EDGE
    return (0.72 * np.exp(-(r / 0.54) ** 2) + 0.28 * np.exp(-r / 0.34)) * falloff(r * EDGE) ** 0.4


def flare(size):
    """The thin line a camera would show across a very bright light. Drawn much wider than high."""
    x, y = grid(size)
    along = np.clip(1 - np.abs(x) / EDGE, 0, 1)
    width = 0.05 + 0.30 * along ** 3
    return along ** 1.8 * (0.75 * np.exp(-(y / (0.35 * width)) ** 2) + 0.25 * np.exp(-(y / width) ** 2)) * (1 - smoothstep(0.7, 1, np.abs(y) / EDGE))


def spark(size):
    """A streak that flies to the right: hot head, long tail."""
    x, y = grid(size)
    along = np.clip((x / EDGE + 1) / 2, 0, 1)
    width = 0.012 + 0.055 * along ** 1.5
    tail = along ** 2.2 * (1 - smoothstep(0.90, 1.0, along))
    core = np.exp(-(y / width) ** 2)
    halo = 0.22 * np.exp(-(y / (width * 3.4)) ** 2)
    return tail * (core + halo) * (1 - smoothstep(0.7, 1, np.abs(y) / EDGE))


def ember(size):
    x, y = grid(size)
    r = np.hypot(x, y)
    return (np.exp(-(r / 0.13) ** 2) + 0.30 * np.exp(-r / 0.16)) * falloff(r) ** 0.5


def embers(size, seed=5, count=11):
    """A handful of embers in one picture, so that one quad shows many."""
    x, y = grid(size)
    rng = np.random.default_rng(seed)
    out = np.zeros_like(x)
    spots = []
    while len(spots) < count:
        at = rng.uniform(-1, 1, 2) * EDGE * 0.92
        if np.hypot(*at) < EDGE * 0.92 and all(np.hypot(*(at - s)) > 0.16 for s in spots):
            spots.append(at)
    for at in spots:
        r = np.hypot(x - at[0], y - at[1])
        big = 0.012 + 0.022 * rng.random() ** 2
        out += rng.uniform(0.35, 1) * (np.exp(-(r / big) ** 2) + 0.20 * np.exp(-r / (big * 1.5)))
    return out * (1 - smoothstep(0.92, 1.0, np.hypot(x, y) / EDGE))


def flash(size):
    """A burst of light with many soft, uneven rays."""
    x, y = grid(size)
    r = np.hypot(x, y)
    a = np.arctan2(y, x)
    ring = np.stack([np.cos(a), np.sin(a), np.zeros_like(a)], -1) + OFFSET
    rays = 0.6 * value_noise(ring * 5.5, 3) + 0.4 * value_noise(ring * 15, 4)
    reach = 0.16 + 0.42 * rays ** 2.4
    return np.clip(0.95 * np.exp(-(r / 0.17) ** 2) + 0.75 * np.exp(-r / reach), 0, 1) * falloff(r) ** 0.6


def ring(size):
    """A thin shock front: sharp outside, trailing off towards the centre."""
    x, y = grid(size)
    r = np.hypot(x, y) / EDGE
    front = 0.955
    outside = np.exp(-np.clip(r - front, 0, None) / 0.008)
    inside = 0.72 * np.exp(-np.clip(front - r, 0, None) / 0.014) + 0.28 * np.exp(-np.clip(front - r, 0, None) / 0.085)
    return np.where(r > front, outside, inside) * (1 - smoothstep(0.985, 1.0, r))


def cone(size):
    """A muzzle flash that points to the right, starting at the left edge."""
    x, y = grid(size)
    along = np.clip((x / EDGE + 1) / 2, 0, 1)
    noise = value_noise(np.stack([x * 5, y * 9, np.zeros_like(x)], -1) + OFFSET, 8)
    width = (0.05 + 0.30 * np.sqrt(along) * (1 - along) ** 0.35) * (0.75 + 0.5 * noise)
    body = np.exp(-(y / width) ** 2) * (1 - along) ** 1.3 * smoothstep(0.0, 0.06, along)
    return np.clip(1.15 * body, 0, 1)


# name: (picture, column, row, width in cells of 256 px). Same as in FxTiles.java
LIGHT = {"glow": (glow, 0, 0, 1), "spark": (spark, 1, 0, 1), "ember": (ember, 2, 0, 1), "embers": (embers, 3, 0, 1),
         "cone": (cone, 0, 1, 1), "halo": (halo, 1, 1, 1), "flare": (flare, 2, 1, 1), "flash": (flash, 0, 2, 2), "ring": (ring, 2, 2, 2)}


# ---------------------------------------------------------------- sheets

def save(name, grey, alpha):
    small = np.stack([grey, grey, grey, alpha], -1)
    picture = Image.fromarray((np.clip(small, 0, 1) * 255 + 0.5).astype(np.uint8), "RGBA")
    path = OUT / f"svfx_fx_{name}.png"
    picture.resize((SIZE, SIZE), Image.LANCZOS).save(path, optimize=True)
    drawn = alpha[alpha > 0.02]
    print(f"{path.name}  {path.stat().st_size // 1024} KiB, mean alpha {alpha.mean():.2f}, where drawn {drawn.mean():.2f}")


def light(size, pool):
    sheet = np.zeros((size, size), np.float32)
    cell = size // 4
    for draw, column, row, width in LIGHT.values():
        w = cell * width
        sheet[row * cell:row * cell + w, column * cell:column * cell + w] = draw(w)
    save("light", np.ones_like(sheet), sheet)


def smoke(size, pool):
    tiles = list(pool.map(smoke_tile, [(size // 2, 400 + 100 * i) for i in range(4)]))
    shade, alpha = (np.block([[tiles[0][k], tiles[1][k]], [tiles[2][k], tiles[3][k]]]) for k in (0, 1))
    save("smoke", shade, alpha)


def fire(size, pool):
    tiles = list(pool.map(fire_tile, [(size // 4, 1000 + 100 * i) for i in range(16)]))
    alpha = np.block([tiles[i:i + 4] for i in range(0, 16, 4)])
    save("fire", np.ones_like(alpha), alpha)


def blaze(size, pool):
    """Two large puffs with many fine billows in the upper half, eight small ones below."""
    jobs = [(size // 2, 3000 + 100 * i, 8.0) for i in range(2)] + [(size // 4, 3500 + 100 * i, 4.6) for i in range(8)]
    tiles = list(pool.map(blaze_tile, jobs))
    grey, alpha = (np.block([[tiles[0][k], tiles[1][k]], [np.block([[t[k] for t in tiles[2:6]], [t[k] for t in tiles[6:10]]])]]) for k in (0, 1))
    save("blaze", grey, alpha)


def piece(size, seed, large):
    """A torn piece of hull, seen from above: plates, ribs that stick out of the torn side, glowing where it broke off."""
    rng = np.random.default_rng(seed)
    x, y = grid(size)
    turn, squeeze = rng.uniform(0, 2 * np.pi), rng.uniform(0.45, 0.80) if large else rng.uniform(0.25, 0.70)
    u, v = x * np.cos(turn) + y * np.sin(turn), (y * np.cos(turn) - x * np.sin(turn)) / squeeze
    p = np.stack([x, y, np.zeros_like(x)], -1) + OFFSET
    torn = rng.choice([-1, 1])  # the other end is still as it was built
    rough = (fbm(p * 6, seed, 4) - 0.5) * (0.10 + 0.55 * smoothstep(-0.1, 0.5, torn * u))
    inside = np.minimum(0.70 - np.abs(u), 0.62 - np.abs(v) - 0.20 * rng.random() * (torn * u + 1))
    for k in range(3 if large else 2):  # corners cut off, so that no two have the same outline
        a = rng.uniform(0, 2 * np.pi)
        inside = np.minimum(inside, rng.uniform(0.40, 0.72) - (u * np.cos(a) + v * np.sin(a)))
    if large:  # steps in the outline, as ships have them
        for k in range(3):
            cu, cv, w, h = rng.uniform(-0.6, 0.6), rng.choice([-1, 1]) * rng.uniform(0.45, 0.65), rng.uniform(0.10, 0.25), rng.uniform(0.10, 0.22)
            inside = np.minimum(inside, np.maximum(np.abs(u - cu) - w, np.abs(v - cv) - h))
    inside = inside + rough
    ribs = np.zeros_like(x)
    for k in range(5 if large else 2):
        at, reach = rng.uniform(-0.42, 0.42), rng.uniform(0.50, 0.76)
        ribs = np.maximum(ribs, (np.abs(v - at) < 0.016) & (torn * u > 0) & (torn * u < reach))
    alpha = np.maximum(smoothstep(0.0, 0.035, inside), 0.95 * ribs * (np.hypot(x, y) < EDGE))

    def plates(columns, rows, number):
        cell = np.stack([np.floor((u + 2) * columns), np.floor((v + 2) * rows), np.zeros_like(x)], -1)
        tone = value_noise(cell + 0.5 + OFFSET, number)
        return tone, np.abs((u + 2) * columns % 1 - 0.5) > 0.46, np.abs((v + 2) * rows % 1 - 0.5) > 0.46

    wide, seam_a, seam_b = plates(3.0, 2.6, seed + 3)
    fine, seam_c, seam_d = plates(9.0, 7.0, seed + 4)
    metal = 0.17 + 0.16 * wide + 0.10 * (fine - 0.5)
    metal = np.where(seam_c | seam_d, metal * 0.80, metal)
    metal = np.where(seam_a | seam_b, metal * 0.45, metal)
    for k in range(7 if large else 2):  # hatches, vents and turrets
        cu, cv, w, h, tone = rng.uniform(-0.5, 0.5), rng.uniform(-0.4, 0.4), rng.uniform(0.04, 0.12), rng.uniform(0.04, 0.10), rng.uniform(0.6, 1.7)
        box = np.maximum(np.abs(u - cu) / w, np.abs(v - cv) / h)
        metal = np.where(box < 1, metal * tone, metal)
        metal = np.where((box >= 1) & (box < 1.22), metal * 0.55, metal)
    metal *= 0.70 + 0.45 * smoothstep(0, 0.30, inside)
    metal = np.where(inside < 0.01, 0.10, metal)  # ribs
    rim = np.exp(-np.clip(inside, 0, None) / 0.045)
    hot = rim * (0.15 + 1.25 * smoothstep(-0.25, 0.45, torn * u)) * (0.45 + 0.9 * value_noise(p * 5, seed + 5))
    hot += 0.8 * smoothstep(0.62, 0.80, value_noise(p * 7, seed + 6)) * smoothstep(-0.1, 0.5, torn * u)  # burns through
    hot = np.where(inside < 0.01, 0.6 * hot, hot)
    colour = metal[..., None] * np.array([0.98, 0.98, 1.0]) + np.clip(hot, 0, 1.35)[..., None] * np.array([1.0, 0.56, 0.18])
    return np.clip(np.concatenate([colour, alpha[..., None]], -1), 0, 1)


def pieces(size, pool):
    """Eight large ones in the upper half, eight small ones below."""
    tiles = [piece(size // 2, 7000 + i, i < 8) for i in range(16)]
    sheet = np.concatenate([np.concatenate(tiles[i:i + 4], 1) for i in range(0, 16, 4)], 0)
    path = OUT / "svfx_fx_pieces.png"
    Image.fromarray((sheet * 255 + 0.5).astype(np.uint8), "RGBA").resize((SIZE, SIZE), Image.LANCZOS).save(path, optimize=True)
    print(f"{path.name}  {path.stat().st_size // 1024} KiB")


def cells(size, count, seed):
    """Distance to the nearest of count x count scattered points, counted in their spacing. Repeats at the edges."""
    spots = np.random.default_rng(seed).uniform(0.08, 0.92, (count, count, 2)).astype(np.float32)
    c = (np.arange(size, dtype=np.float32) + 0.5) / size * count
    x, y = np.meshgrid(c, c)
    return x, y, spots


def nearest(x, y, spots):
    count = spots.shape[0]
    column, row = np.floor(x).astype(int), np.floor(y).astype(int)
    best = np.full_like(x, 9.0)
    for i in (-1, 0, 1):
        for j in (-1, 0, 1):
            at = spots[(row + j) % count, (column + i) % count]
            best = np.minimum(best, np.hypot(column + i + at[..., 0] - x, row + j + at[..., 1] - y))
    return best


def boil(size, pool):
    """What rolls over the fire of ships: red = round lumps with creases between them, green and blue = coarse noise."""
    half = 512
    sway = [cloud(half, 31 + i, 2, 1.9) - 0.5 for i in range(2)]
    total, amp, norm = 0.0, 1.0, 0.0
    for octave, count in enumerate((5, 11, 23, 47)):
        x, y, spots = cells(half, count, 40 + octave)
        d = nearest(x + sway[0] * 0.06 * count, y + sway[1] * 0.06 * count, spots)
        total = total + amp * (1 - np.minimum(d, 1) ** 2)
        norm += amp
        amp *= 0.55
    lumps = total / norm
    low, high = np.quantile(lumps, (0.02, 0.985))
    channels = [np.clip((lumps - low) / (high - low), 0, 1), cloud(half, 51, 2, 2.2), cloud(half, 52, 2, 2.2)]
    path = OUT / "svfx_fx_boil.png"
    Image.fromarray((np.stack(channels, -1) * 255 + 0.5).astype(np.uint8), "RGB").save(path, optimize=True)
    print(f"{path.name}  {path.stat().st_size // 1024} KiB")


def cloud(size, seed, lowest, falloff, highest=None):
    """Noise that repeats at the edges, evenly spread over 0..1. lowest: how many of its largest lumps fit across. highest: of its smallest."""
    across = np.fft.fftfreq(size, 1 / size)
    f = np.hypot(*np.meshgrid(across, across))
    strength = np.where(f >= lowest, np.maximum(f, 1) ** -falloff, 0) * np.exp(-(f / (highest or size * 0.3)) ** 4)
    rng = np.random.default_rng(seed)
    waves = np.fft.ifft2(np.fft.fft2(rng.normal(size=(size, size))) * strength).real
    rank = np.empty(size * size, np.float32)
    rank[np.argsort(waves, axis=None)] = np.linspace(0, 1, size * size)
    return rank.reshape(size, size)


def noise(size, pool):
    channels = [cloud(256, 21, 5, 1.6), cloud(256, 22, 2, 2.2), cloud(256, 23, 2, 2.2)]
    path = OUT / "svfx_fx_noise.png"
    Image.fromarray((np.stack(channels, -1) * 255 + 0.5).astype(np.uint8), "RGB").save(path, optimize=True)
    print(f"{path.name}  {path.stat().st_size // 1024} KiB")


def shield(size, pool):
    # Lines along smooth waves stay smooth. Blurring the other sheet instead gives them kinks, and depends on the zoom
    channels = [cloud(256, 21, 5, 1.6), cloud(256, 61, 2, 1.0, 4), cloud(256, 62, 4, 1.0, 9)]
    path = OUT / "svfx_fx_shield.png"
    Image.fromarray((np.stack(channels, -1) * 255 + 0.5).astype(np.uint8), "RGB").save(path, optimize=True)
    print(f"{path.name}  {path.stat().st_size // 1024} KiB")


SHEETS = {"light": light, "smoke": smoke, "fire": fire, "blaze": blaze, "pieces": pieces, "boil": boil, "noise": noise,
          "shield": shield}


def main():
    args = sys.argv[1:]
    size = SIZE // 2 if "--draft" in args else SIZE
    OUT.mkdir(parents=True, exist_ok=True)
    with ProcessPoolExecutor(max(1, (os.cpu_count() or 2) // 2)) as pool:  # leave half the machine free
        for name in [a for a in args if a != "--draft"] or SHEETS:
            SHEETS[name](size, pool)


if __name__ == "__main__":
    main()
