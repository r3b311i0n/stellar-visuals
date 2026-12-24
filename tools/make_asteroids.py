"""Generates the asteroid art in graphics/svfx/asteroids/.

Usage: python tools/make_asteroids.py [--draft] [name ...]     (no names = everything; "belt" = belt sheet, "dust" = dust puff)
Rocks are built in parallel. --draft skips supersampling, for tuning only. The belt sheet is put together from the finished rocks.

Every rock is a 3D shape seen from straight above. Two files each:
  svfx_<name>.png    colour without any light direction, only hollows are darker. The shader adds the light.
  svfx_<name>_n.png  normal map. Red = right, green = DOWN in the image, as GraphicsLib expects.

The picture spans EXTENT mean radii to each side. Combat hitboxes are circles, so outlines must stay close to round.
The script stops with an error if a rock or the belt sheet breaks one of the limits below.
"""
import os
import sys
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

os.environ.setdefault("OPENBLAS_NUM_THREADS", "1")  # before numpy: the workers would fight over the cores otherwise

import numpy as np
from PIL import Image

from make_star_surfaces import fbm, hash01, ridged, smoothstep, value_noise

OUT = Path(__file__).resolve().parent.parent / "graphics" / "svfx" / "asteroids"

EXTENT = 1.3  # RockArt.EXTENT in the Java code must match
OUTLINE = (0.80, 1.22)  # allowed distance of the outline from the centre, in mean radii
LARGE, SMALL = 256, 64
CHUNK = 1 << 15  # points per step, small enough for the CPU cache
OFFSET = 40  # keeps noise lattice coordinates positive
LUMA = np.array([0.2126, 0.7152, 0.0722], np.float32)

# mean:  brightness of the finished colour picture, 0..255
# ramp:  colours from hollows to exposed edges. Only their relation counts, the picture is then scaled to `mean`.
# patch: colour and strength of large stains
MATERIALS = {
    "stony": dict(mean=(95, 110), ramp=[(52, 46, 40), (112, 103, 92), (176, 163, 146)], patch=((134, 108, 84), 0.35)),
    "dark": dict(mean=(55, 70), ramp=[(28, 27, 28), (66, 63, 61), (112, 107, 102)], patch=((84, 72, 62), 0.30)),
    "metal": dict(mean=(80, 95), ramp=[(38, 33, 30), (100, 91, 82), (182, 168, 150)], patch=((126, 82, 54), 0.60)),
    "ice": dict(mean=(125, 145), ramp=[(66, 80, 94), (134, 147, 157), (196, 206, 212)], patch=((104, 100, 96), 0.45)),
}

# kind, seed. The seed moves on by itself until the outline is within OUTLINE.
ROCKS = {
    "rock_stony_01": ("boulder", 101), "rock_stony_02": ("boulder", 102), "rock_stony_03": ("boulder", 103),
    "rock_stony_04": ("boulder", 104), "rock_stony_05": ("boulder", 105), "rock_stony_06": ("rubble", 106),
    "rock_stony_07": ("rubble", 107), "rock_stony_08": ("rubble", 108), "rock_stony_09": ("rubble", 109),
    "rock_stony_10": ("shard", 110), "rock_stony_11": ("shard", 111), "rock_stony_12": ("peanut", 112),
    "rock_dark_01": ("rubble", 201), "rock_dark_02": ("boulder", 202), "rock_dark_03": ("rubble", 203),
    "rock_metal_01": ("shard", 301), "rock_metal_02": ("boulder", 302),
    "rock_ice_01": ("shard", 401), "rock_ice_02": ("boulder", 402), "rock_ice_03": ("shard", 403),
    "pebble_stony_01": ("shard", 501), "pebble_stony_02": ("boulder", 502), "pebble_stony_03": ("shard", 503),
    "pebble_stony_04": ("rubble", 504), "pebble_stony_05": ("shard", 505), "pebble_stony_06": ("boulder", 506),
    "pebble_dark_01": ("shard", 601), "pebble_dark_02": ("boulder", 602),
    "pebble_metal_01": ("shard", 701), "pebble_metal_02": ("shard", 702),
    "pebble_ice_01": ("shard", 801), "pebble_ice_02": ("shard", 802),
}


GOLDEN = (1 + 5 ** 0.5) / 2
ICOSAHEDRON = np.array([v for a in (-1, 1) for b in (-GOLDEN, GOLDEN) for v in ((0, a, b), (a, b, 0), (b, 0, a))])


def unit(v):
    return v / np.maximum(np.linalg.norm(v, axis=-1, keepdims=True), 1e-6)


def smin(a, b, k):
    h = np.clip(0.5 + 0.5 * (b - a) / k, 0, 1)
    return b + (a - b) * h - k * h * (1 - h)


def chunked(f, p):
    """Runs f on an (n, 3) array in cache-sized pieces."""
    return np.concatenate([f(p[i:i + CHUNK]) for i in range(0, len(p), CHUNK)]) if len(p) else np.zeros(0, np.float32)


# ---------------------------------------------------------------- shape

class Shape:
    """A rock as a distance field: negative inside, roughly the distance to the surface outside."""

    def __init__(self, kind, seed, small):
        self.kind, self.seed = kind, seed
        r = np.random.default_rng(seed)
        self.balls, self.join = [], 0.05
        self.blocks, self.planes = [], []
        self.rough = 0.30
        axes = np.array([1.0, r.uniform(0.84, 0.95), r.uniform(0.80, 0.95)])
        if kind == "peanut":
            a = r.uniform(0.30, 0.36)
            self.balls = [((-a, 0.02, 0), (0.80, 0.80, 0.78)), ((a + 0.10, -0.03, 0.02), (0.66, 0.70, 0.68))]
            self.join = 0.30
        else:
            self.balls = [((0, 0, 0), axes)]
        if kind == "rubble":
            # A smaller core buried under angular blocks.
            self.rough = 0.24
            self.balls = [((0, 0, 0), axes * 0.88)]
            for _ in range(9 if small else 30):
                d = unit(r.normal(size=3))
                size = r.uniform(0.20, 0.36) if small else 0.08 + 0.34 * r.random() ** 2.2
                faces = unit(ICOSAHEDRON + r.normal(size=(12, 3)) * 0.24)  # evenly spread, so no spikes
                turn = np.linalg.qr(r.normal(size=(3, 3)))[0]
                self.blocks.append((d * axes * (0.95 - size * r.uniform(0.60, 0.95)), (faces @ turn).T.astype(np.float32),
                                    (size * r.uniform(0.66, 0.96, 12)).astype(np.float32), size))
        if kind == "shard":
            self.rough = 0.10
            for _ in range(20):
                self.planes.append((unit(r.normal(size=3)), r.uniform(0.70, 0.93)))

        # Craters: many small ones, few large ones. Only the large ones change the outline.
        n = {"boulder": 26, "peanut": 22, "rubble": 6, "shard": 4}[kind]
        largest = {"boulder": 0.55, "peanut": 0.42, "rubble": 0.30, "shard": 0.26}[kind]
        if small:
            n = {"boulder": 5, "peanut": 4, "rubble": 0, "shard": 0}[kind]
        self.craters = []
        for i in range(n):
            size = max(0.07, largest * (i + 1.0) ** -0.62 * r.uniform(0.8, 1.15))
            for _ in range(30):  # keep them apart
                c = unit(r.normal(size=3) + (0, 0, 0.55))
                if all(np.linalg.norm(c - o) > 0.72 * (size + s) for o, s, _ in self.craters):
                    break
            self.craters.append((c, size, r.uniform(0.45, 1.0)))

    def distance(self, p):
        p = p.astype(np.float32)
        d = None
        for centre, axes in self.balls:
            axes = np.asarray(axes, np.float32)
            b = (np.linalg.norm((p - np.asarray(centre, np.float32)) / axes, axis=-1) - 1) * axes.min()
            d = b if d is None else smin(d, b, self.join)
        for centre, faces, reach, size in self.blocks:
            q = p - centre.astype(np.float32)
            near = (q * q).sum(-1) < (size * 1.7 + 0.15) ** 2  # further away it can't be the closest part
            if near.any():
                q = q[near]
                block = np.maximum((q @ faces - reach).max(-1), np.sqrt((q * q).sum(-1)) - 0.93 * size)
                d[near] = smin(d[near], block, 0.03)
        for normal, h in self.planes:
            d = -smin(-d, -(p @ normal.astype(np.float32) - h), 0.018)
        d = d - self.rough * 2 * (fbm(p * 1.3 + OFFSET, self.seed, 3, 0.45) - 0.5)
        u = unit(p)
        for centre, size, depth in self.craters:
            t = np.linalg.norm(u - centre.astype(np.float32), axis=-1) / size
            near = t < 1.7
            if near.any():
                t = t[near]
                d[near] += size * depth * (0.34 * np.clip(1 - t * t, 0, 1) ** 0.8 - 0.075 * np.exp(-((t - 1.02) / 0.20) ** 2))
        return d

    def gradient(self, p):
        e = 0.004
        return unit(np.stack([self.distance(p + o) - self.distance(p - o) for o in np.eye(3, dtype=np.float32) * e], -1))


def surface(shape, n, centre, scale, start=None):
    """Height of the top surface over an n x n grid spanning EXTENT * scale around `centre`. nan = no rock."""
    c = (np.arange(n, dtype=np.float32) + 0.5) / n * 2 - 1
    x, y = np.meshgrid(c * EXTENT * scale + centre[0], -c * EXTENT * scale + centre[1])
    x, y = x.ravel(), y.ravel()
    z = np.full(n * n, 1.6, np.float32) if start is None else start.ravel().copy()
    steps = 70 if start is None else 40
    close = 0.0025 if start is None else 0.0004  # a coarser stop leaves a visible grid in the shading

    def march(k):
        zz, xx, yy = z[k], x[k], y[k]
        live, hit = np.arange(len(k)), np.zeros(len(k), bool)
        for _ in range(steps):
            d = shape.distance(np.stack([xx[live], yy[live], zz[live]], -1))
            zz[live] -= np.maximum(d, -0.05) * 0.75
            done = np.abs(d) < close
            hit[live[done]] = True
            live = live[~done & (zz[live] > -1.6)]
            if not len(live):
                break
        hit[live[np.abs(shape.distance(np.stack([xx[live], yy[live], zz[live]], -1))) < 0.02]] = True if len(live) else False
        return np.where(hit, zz, np.nan)

    todo = np.flatnonzero(z > -1.5)
    out = np.full(n * n, np.nan, np.float32)
    out[todo] = chunked(march, todo)
    return x.reshape(n, n), y.reshape(n, n), out.reshape(n, n)


def outline(mask, centre=None):
    """Centre of a silhouette and its radius in 180 directions, in pixels."""
    n = len(mask)
    yy, xx = np.nonzero(mask)
    cx, cy = (xx.mean(), yy.mean()) if centre is None else centre
    r = np.arange(0, n * 0.75, 0.25)
    radii = []
    for a in np.arange(180) / 180 * 2 * np.pi:
        ix, iy = np.rint(cx + r * np.cos(a)).astype(int), np.rint(cy + r * np.sin(a)).astype(int)
        ok = (ix >= 0) & (iy >= 0) & (ix < n) & (iy < n)
        inside = np.zeros(len(r), bool)
        inside[ok] = mask[iy[ok], ix[ok]]
        radii.append(r[inside].max() if inside.any() else 0)
    return cx, cy, np.array(radii)


def find_shape(kind, seed, small):
    """The first seed whose outline is round enough, with the frame that gives it a mean radius of 1."""
    for attempt in range(60):
        shape = Shape(kind, seed + attempt * 1000, small)
        n = 128
        _, _, z = surface(shape, n, (0, 0), 1.25)
        cx, cy, radii = outline(~np.isnan(z))
        mean = radii.mean()
        if OUTLINE[0] + 0.02 < radii.min() / mean and radii.max() / mean < OUTLINE[1] - 0.02:
            unit_px = n / (2 * EXTENT * 1.25)
            centre = ((cx + 0.5 - n / 2) / unit_px, -(cy + 0.5 - n / 2) / unit_px)
            return shape, centre, mean / unit_px, z
    raise SystemExit(f"{kind} {seed}: no outline within {OUTLINE} of the mean radius")


# ---------------------------------------------------------------- surface detail

def cells(p, seed):
    """Nearest cell of a jittered grid: distance, offset from its centre, and three random numbers per cell."""
    i = np.floor(p).astype(np.int32)
    f = (p - i).astype(np.float32)
    best = np.full(len(p), 9.0, np.float32)
    second = best.copy()
    offset = np.zeros((len(p), 3), np.float32)
    rnd = np.zeros((len(p), 3), np.float32)
    for dx in (-1, 0, 1):
        for dy in (-1, 0, 1):
            for dz in (-1, 0, 1):
                c = (i[:, 0] + dx, i[:, 1] + dy, i[:, 2] + dz)
                o = np.stack([dx + hash01(*c, seed), dy + hash01(*c, seed + 101), dz + hash01(*c, seed + 202)], -1) - f
                d = (o * o).sum(-1)
                closer = d < best
                second = np.where(closer, best, np.minimum(second, d))
                best = np.where(closer, d, best)
                offset[closer] = -o[closer]
                k = tuple(a[closer] for a in c)
                rnd[closer] = np.stack([hash01(*k, seed + 303), hash01(*k, seed + 404), hash01(*k, seed + 505)], -1)
    return np.sqrt(best), np.sqrt(second), offset, rnd


def boulders(p, freq, seed, share):
    """Loose stones lying on the surface: height, and a random tone per stone (0 where there is none)."""
    q = p * freq + OFFSET
    q = q + 0.7 * (np.stack([value_noise(q * 1.9 + 7 * k, seed + 40 + k) for k in range(3)], -1) - 0.5)
    f1, _, offset, rnd = cells(q, seed)
    size = 0.20 + 0.26 * rnd[:, 1]
    dome = np.sqrt(np.clip(1 - (f1 / size) ** 2, 0, 1)) * (rnd[:, 0] < share)
    tilt = (offset * (rnd - 0.5)).sum(-1) / size * 0.5
    return np.clip(dome * (0.85 + tilt), 0, 1.3) * size / freq, dome > 0.02, rnd[:, 2]


def detail(shape, material, small, p):
    """Height of fine relief at surface points, and a tone offset."""
    s = shape.seed
    grain = fbm(p * 9 + OFFSET, s + 10, 2 if small else 5, 0.55) - 0.5
    h = grain * (0.050 if material in ("stony", "dark") else 0.030)
    tone = 0.30 * (fbm(p * 3.1 + OFFSET, s + 20, 4) - 0.5) + 0.26 * grain

    if shape.kind == "shard" or material in ("metal", "ice"):
        # Broken faces: every cell is a small plane tilted its own way.
        for freq, amount in ((2.4, 0.16),) if small else ((2.6, 0.13), (6.5, 0.09)):
            q = p * freq + OFFSET + 0.25 * (fbm(p * freq * 1.6 + OFFSET, s + 31, 2)[:, None] - 0.5)
            f1, f2, offset, rnd = cells(q, s + 30)
            inner = smoothstep(0.0, 0.22, f2 - f1)  # flat steps between faces instead of sharp seams
            h = h + amount / freq * (offset * (rnd * 2 - 1)).sum(-1) * inner
            tone = tone + 0.12 * (rnd[:, 2] - 0.5) * inner

    if shape.kind != "shard" and not small:
        dense = shape.kind == "rubble"
        for k, (freq, share) in enumerate(((4.5, 0.34), (8.5, 0.40), (16.0, 0.42)) if dense else ((8.0, 0.09), (15.0, 0.16))):
            bump, there, rnd = boulders(p, freq, s + 60 + k * 10, share)
            h = h + bump * (0.80 if dense else 0.55)
            tone = tone + there * 0.30 * (rnd - 0.45)

    if not small:
        # Small pits, everywhere but on ice.
        for freq, share in ((9.0, 0.30), (19.0, 0.35)):
            f1, _, _, rnd = cells(p * freq + OFFSET, s + 90 + int(freq))
            t = f1 / (0.18 + 0.26 * rnd[:, 1])
            pit = np.clip(1 - t * t, 0, 1) - 0.12 * np.exp(-((t - 1.05) / 0.22) ** 2)
            h = h - pit * (rnd[:, 0] < (share * 0.4 if shape.kind == "shard" else share)) * (0.10 if material != "ice" else 0.04) / freq

    if material == "ice" or shape.kind == "shard":
        cracks = smoothstep(0.80, 0.97, ridged(p * (1.5 if small else 2.1) + OFFSET, s + 50, 2))
        depth = 1.0 if material == "ice" else 0.35
        h = h - 0.012 * depth * cracks
        tone = tone - 0.24 * depth * cracks
    return h, tone


def blur(a, sigma):
    """Gaussian blur of an image, not wrapping at the borders."""
    pad = int(sigma * 3) + 1
    a = np.pad(a, pad)
    fy, fx = np.fft.fftfreq(a.shape[0])[:, None], np.fft.rfftfreq(a.shape[1])[None, :]
    out = np.fft.irfft2(np.fft.rfft2(a) * np.exp(-2 * (np.pi * sigma) ** 2 * (fx * fx + fy * fy)), a.shape)
    return out[pad:-pad, pad:-pad]


def occlusion(height, mask, normal):
    """How much of its sky each point loses to its surroundings, and how exposed (+) or sunken (-) it is close up."""
    n = len(height)
    px = 2 * EXTENT / n
    iy, ix = np.nonzero(mask)
    z = height[mask]
    shadow, wear = np.zeros(len(z)), np.zeros(len(z))
    for radius, weight, near in ((0.02, 0, True), (0.04, 0.6, True), (0.09, 1.0, False), (0.18, 1.0, False), (0.34, 0.7, False)):
        for a in (np.arange(12) + radius * 7) / 12 * 2 * np.pi:
            dx, dy = int(round(radius * np.cos(a) / px)), int(round(radius * np.sin(a) / px))
            jy, jx = iy + dy, ix + dx
            ok = (jx >= 0) & (jy >= 0) & (jx < n) & (jy < n)
            other = np.full(len(z), np.nan)
            other[ok] = height[jy[ok], jx[ok]]
            to = np.stack([np.full(len(z), dx * px), np.full(len(z), -dy * px), other - z], -1)
            rise = np.nan_to_num((unit(to) * normal).sum(-1))
            shadow += weight * np.clip(rise - 0.12, 0, 1) / 12
            if near:
                wear -= (np.clip(rise, -0.5, 0.5) + radius / 2) / 24
    return shadow, np.clip(wear, -0.35, 0.35)


def shrink(a, n):
    k = len(a) // n
    return a.reshape(n, k, n, k, -1).mean((1, 3))


def spread(rgb, alpha, steps):
    """Continues the colours of an image into its transparent surroundings, so smaller mipmaps get no dark fringe."""
    rgb, known = rgb.copy(), alpha > 0.5 / 255
    for _ in range(steps):
        total, count = np.zeros_like(rgb), np.zeros(known.shape)
        for dy, dx in ((0, 1), (0, -1), (1, 0), (-1, 0), (1, 1), (1, -1), (-1, 1), (-1, -1)):
            total += np.roll(rgb * known[..., None], (dy, dx), (0, 1))
            count += np.roll(known, (dy, dx), (0, 1))
        new = ~known & (count > 0)
        rgb[new] = total[new] / count[new][:, None]
        known |= new
    return rgb, known


def build(name, supersample):
    kind, seed = ROCKS[name]
    small, material = name.startswith("pebble"), name.split("_")[1]
    look = MATERIALS[material]
    size = SMALL if small else LARGE
    n = size * supersample * (2 if small else 1)

    shape, centre, scale, _ = find_shape(kind, seed, small)
    # A coarse pass finds the height, the fine pass starts just above it.
    k = max(n // 4, 64)
    _, _, coarse = surface(shape, k, centre, scale)
    top = np.nan_to_num(coarse, nan=-9)
    for axis in (0, 1):
        top = np.maximum(top, np.maximum(np.roll(top, 1, axis), np.roll(top, -1, axis)))
    start = np.where(top > -5, top + 0.12, -9).astype(np.float32).repeat(n // k, 0).repeat(n // k, 1)
    x, y, z = surface(shape, n, centre, scale, start)
    mask = ~np.isnan(z)

    p = np.stack([x[mask], y[mask], z[mask]], -1).astype(np.float32)
    normal = np.concatenate([shape.gradient(p[i:i + CHUNK]) for i in range(0, len(p), CHUNK)])
    parts = [detail(shape, material, small, p[i:i + CHUNK]) for i in range(0, len(p), CHUNK)]
    h, tone = np.zeros((n, n), np.float32), np.zeros((n, n), np.float32)
    h[mask], tone[mask] = np.concatenate([a for a, _ in parts]), np.concatenate([b for _, b in parts])

    # Add the relief to the normals (Mikkelsen's surface gradient).
    px = 2 * EXTENT * scale / n
    filled = h.copy()
    edge = blur(mask.astype(np.float32), 2)
    filled[~mask] = (blur(h, 2) / np.maximum(edge, 1e-3))[~mask]
    hx = (np.roll(filled, -1, 1) - np.roll(filled, 1, 1))[mask] / (2 * px)
    hy = (np.roll(filled, 1, 0) - np.roll(filled, -1, 0))[mask] / (2 * px)
    normal[:, 2] = np.maximum(normal[:, 2], 0.02)
    normal = unit(normal)
    nz = np.maximum(normal[:, 2], 0.25)
    t1 = np.stack([np.ones_like(nz), np.zeros_like(nz), -normal[:, 0] / nz], -1)
    t2 = np.stack([np.zeros_like(nz), np.ones_like(nz), -normal[:, 1] / nz], -1)
    slope = nz[:, None] * (hx[:, None] * np.cross(t2, normal) + hy[:, None] * np.cross(normal, t1))
    bumpy = normal - np.clip(slope, -1.6, 1.6)
    bumpy[:, 2] = np.maximum(bumpy[:, 2], 0.03)
    bumpy = unit(bumpy)

    shadow, wear = occlusion(np.where(mask, np.nan_to_num(z) + h * scale, np.nan) / scale, mask, bumpy)
    v = 0.50 + 1.15 * tone[mask] + wear - 0.9 * shadow
    v = np.where(v < 0.2, 0.2 * np.exp(v / 0.2 - 1), v)  # deep hollows keep some structure

    ramp = np.array(look["ramp"], np.float32)
    v = np.clip(v, 0, 1)
    rgb = np.stack([np.interp(v, (0, 0.5, 1), ramp[:, c]) for c in range(3)], -1)
    colour, strength = look["patch"]
    stain = strength * smoothstep(0.52, 0.72, fbm(p * 1.9 + OFFSET, seed + 700, 4))[:, None]
    rgb = rgb * (1 - stain) + np.array(colour, np.float32) * (rgb @ LUMA / (np.array(colour) @ LUMA))[:, None] * stain
    rgb = rgb * (0.70 + 0.30 * smoothstep(0.0, 0.65, normal[:, 2]))[:, None]  # soft dark rim, as on vanilla rocks

    target = sum(look["mean"]) / 2
    for _ in range(4):
        rgb = np.clip(rgb * target / (rgb @ LUMA).mean(), 0, 235)

    image = np.zeros((n, n, 7), np.float32)
    image[mask] = np.concatenate([rgb, bumpy * (1, -1, 1), np.ones((len(p), 1))], -1)
    image = shrink(image, size)
    alpha = image[..., 6]
    solid = np.maximum(alpha, 1e-4)[..., None]
    save(f"svfx_{name}.png", image[..., :3] / solid, alpha, 6)
    save(f"svfx_{name}_n.png", unit(image[..., 3:6]) * 127.5 + 127.5, alpha, size)
    return check(name, image[..., :3] / solid, alpha, look)


def save(name, rgb, alpha, margin):
    """The game blackens fully transparent pixels when loading, so the margin gets an invisible alpha of 1 of 255."""
    rgb, known = spread(rgb, alpha, margin)
    a = np.where(known, np.maximum(alpha * 255, 1), 0)
    Image.fromarray(np.clip(np.dstack([rgb, a]) + 0.5, 0, 255).astype(np.uint8), "RGBA").save(OUT / name, optimize=True)


def check(name, rgb, alpha, look):
    n = len(alpha)
    _, _, radii = outline(alpha > 0.5, ((n - 1) / 2, (n - 1) / 2))
    radii = radii / (n / (2 * EXTENT))
    solid = rgb[alpha > 0.9]
    luma = solid @ LUMA
    saturation = 1 - solid.min(-1).mean() / solid.max(-1).mean()
    problems = []
    if abs(radii.mean() - 1) > 0.04:
        problems.append("mean radius")
    if radii.min() < OUTLINE[0] or radii.max() > OUTLINE[1]:
        problems.append("outline")
    if not look["mean"][0] <= luma.mean() <= look["mean"][1]:
        problems.append("brightness")
    if saturation > 0.26:
        problems.append("saturation")
    line = (f"{name:16} outline {radii.min():.2f}-{radii.max():.2f} (mean {radii.mean():.2f})  brightness {luma.mean():.0f}, "
            f"spread {luma.std():.0f}, brightest 2% {np.percentile(luma, 98):.0f}, saturation {saturation:.2f}")
    return line, problems


# ---------------------------------------------------------------- dust and belts

def make_dust():
    n = 128
    c = (np.arange(n) + 0.5) / n * 2 - 1
    x, y = np.meshgrid(c, c)
    r = np.hypot(x, y)
    q = np.dstack([x * 2.3, y * 2.3, 0 * x]).astype(np.float32) + OFFSET
    q = q + 0.8 * (np.dstack([fbm(q * 1.3 + 9 * k, 900 + k, 3) for k in range(3)]) - 0.5)
    cloud = smoothstep(0.25, 0.75, fbm(q, 910, 5))
    alpha = np.clip((1 - smoothstep(0.15, 0.98, r + 0.5 * (0.5 - cloud))) * (0.35 + 0.65 * cloud), 0, 1)
    alpha *= 1 - smoothstep(0.85, 0.99, r)
    shade = 215 + 40 * cloud
    save("svfx_dust.png", np.dstack([shade] * 3), alpha, 4)
    return "dust", []


BELT, COLUMN, EDGE = 1024, 256, 8
BELT_LIGHT = unit(np.array([-1.0, 0.0, 0.55]))  # from the inner side
BELT_DARK_SIDE = 0.45
BELT_HUE = np.array([148, 135, 120.0])
BELT_MEAN, BELT_GLOW = (88, 104), (0.065, 0.11)  # a little above the loose rocks, which the game shades

# rocks:  (number, smallest and largest diameter in px, how strongly small ones dominate)
# centre, width: where in the column the rocks lie, as a share of its width
# dust:   opacity of the dust between the rocks
COLUMNS = [
    dict(seed=1, rocks=[(130, 9, 26, 1.8), (560, 4, 10, 1.4), (1300, 1.8, 4, 1.0)], centre=0.45, width=0.17, dust=0.20),
    dict(seed=2, rocks=[(70, 8, 18, 1.8), (800, 4, 9, 1.4), (1700, 1.6, 4, 1.0)], centre=0.50, width=0.18, dust=0.22),
    dict(seed=3, rocks=[(24, 8, 16, 1.6), (380, 3.5, 8, 1.6), (2300, 1.5, 3.6, 1.0)], centre=0.50, width=0.20, dust=0.27),
    dict(seed=4, rocks=[(60, 10, 26, 1.5), (340, 4, 11, 1.4), (1400, 1.6, 4, 1.0)], centre=0.50, width=0.19, dust=0.24),
]


def load_levels(name):
    """Colour and normals of a finished rock as premultiplied mipmaps."""
    colour = np.asarray(Image.open(OUT / f"svfx_{name}.png").convert("RGBA")).astype(np.float32) / 255
    normal = np.asarray(Image.open(OUT / f"svfx_{name}_n.png").convert("RGBA")).astype(np.float32)[..., :3] / 127.5 - 1
    a = np.where(colour[..., 3:] > 0.02, colour[..., 3:], 0)
    level = np.dstack([colour[..., :3] * a, normal * (1, -1, 1) * a, a])
    levels = [level]
    while len(level) > 4:
        level = shrink(level, len(level) // 2)
        levels.append(level)
    return levels


def stamp(sheet, levels, cx, cy, diameter, angle, tone, squash):
    """Draws one lit rock onto a column, squashed along one side. The sheet wraps vertically."""
    half = diameter / 2 * EXTENT
    level = next((l for l in reversed(levels) if len(l) >= half * 2), levels[0])
    n = len(level)
    xs = np.arange(int(np.floor(cx - half)), int(np.ceil(cx + half)) + 1)
    ys = np.arange(int(np.floor(cy - half)), int(np.ceil(cy + half)) + 1)
    xs = xs[(xs >= 0) & (xs < COLUMN)]
    sub = (np.arange(3) + 0.5) / 3
    gx, gy = np.meshgrid((xs[:, None] + sub).ravel() - cx, (ys[:, None] + sub).ravel() - cy)
    ca, sa = np.cos(angle), np.sin(angle)
    u = ((gx * ca + gy * sa) / half * 0.5 + 0.5) * n - 0.5
    v = ((-gx * sa + gy * ca) / (half * squash) * 0.5 + 0.5) * n - 0.5
    iu, iv = np.floor(u).astype(int), np.floor(v).astype(int)
    fu, fv = (u - iu)[..., None], (v - iv)[..., None]

    def at(i, j):
        ok = (i >= 0) & (j >= 0) & (i < n) & (j < n)
        return np.where(ok[..., None], level[np.clip(j, 0, n - 1), np.clip(i, 0, n - 1)], 0)

    t = ((at(iu, iv) * (1 - fu) + at(iu + 1, iv) * fu) * (1 - fv) + (at(iu, iv + 1) * (1 - fu) + at(iu + 1, iv + 1) * fu) * fv)
    a = np.maximum(t[..., 6:], 1e-4)
    normal = unit(t[..., 3:6] / a * (1, 1 / squash, 1))
    # Image rows go down, normals point up; turn them with the picture.
    nx, ny = normal[..., 0] * ca + normal[..., 1] * sa, -normal[..., 0] * sa + normal[..., 1] * ca
    lit = np.clip((nx * BELT_LIGHT[0] + ny * BELT_LIGHT[1] + normal[..., 2] * BELT_LIGHT[2] + 0.2) / 1.2, 0, 1)
    rgb = t[..., :3] / a * tone * (BELT_DARK_SIDE + (1 - BELT_DARK_SIDE) * 1.5 * lit ** 1.4)[..., None]
    out = np.dstack([rgb * t[..., 6:], t[..., 6:]]).reshape(len(ys), 3, len(xs), 3, 4).mean((1, 3))
    rows = ys % BELT
    sheet[np.ix_(rows, xs)] = out + sheet[np.ix_(rows, xs)] * (1 - out[..., 3:])


def build_column(index):
    cfg = COLUMNS[index]
    r = np.random.default_rng(4000 + cfg["seed"])
    names = [k for k in ROCKS if "_stony_" in k] + ["pebble_dark_01", "pebble_dark_02"]
    rocks = {k: load_levels(k) for k in names}
    big, little = [k for k in names if k.startswith("rock")], [k for k in names if k.startswith("pebble")]

    # Dust first. Its noise lies on a cylinder, so it tiles vertically.
    turn = (np.arange(BELT) + 0.5) / BELT * 2 * np.pi
    x, a = np.meshgrid((np.arange(COLUMN) + 0.5) / COLUMN, turn)
    radius = BELT / COLUMN / (2 * np.pi)
    q = np.dstack([x, radius * np.cos(a), radius * np.sin(a)]).astype(np.float32)
    clumps = fbm(q * 5 + OFFSET, 50 + cfg["seed"], 5, 0.55)
    drift = (fbm(q * 1.6 + OFFSET, 60 + cfg["seed"], 2) - 0.5) * 0.30
    across = (x - cfg["centre"] + drift) / cfg["width"]
    dust = cfg["dust"] * np.exp(-0.5 * (across / 1.1) ** 2) * (0.60 + 0.8 * smoothstep(0.25, 0.75, clumps))
    sheet = np.dstack([np.tile(BELT_HUE / 255 * 0.86, (BELT, COLUMN, 1)) * dust[..., None], dust])

    for count, low, high, bias in reversed(cfg["rocks"]):
        for _ in range(count):
            for _ in range(40):  # rocks gather where the dust is dense
                cx, cy = r.uniform(EDGE + high, COLUMN - EDGE - high), r.uniform(0, BELT)
                if r.random() < dust[int(cy), int(cx)] / (cfg["dust"] * 1.4):
                    break
            d = low + (high - low) * r.random() ** bias
            stamp(sheet, rocks[(big if d > 11 else little)[r.integers(len(big if d > 11 else little))]],
                  cx, cy, d, r.uniform(0, 2 * np.pi), r.uniform(0.72, 1.22), r.uniform(0.58, 1.0))

    fade = smoothstep(EDGE, EDGE + 40, np.arange(COLUMN) + 0.5) * smoothstep(EDGE, EDGE + 40, COLUMN - np.arange(COLUMN) - 0.5)
    sheet *= fade[None, :, None]

    # Bring solid rock to the wanted brightness, without changing the dust much.
    rgb, alpha = sheet[..., :3] / np.maximum(sheet[..., 3:], 1e-4) * 255, sheet[..., 3]
    solid = alpha > 0.9
    weight = smoothstep(0.35, 0.9, alpha)[..., None]
    for _ in range(4):
        gain = sum(BELT_MEAN) / 2 / (rgb[solid] @ LUMA).mean()
        rgb = rgb * (1 + (gain - 1) * weight)
        rgb = np.where(rgb > 120, 120 + 45 * (1 - np.exp(-(rgb - 120) / 45)), rgb)  # no glaring highlights
    return rgb, alpha


def make_belt():
    with ProcessPoolExecutor(len(COLUMNS)) as pool:
        columns = list(pool.map(build_column, range(len(COLUMNS))))
    problems = []
    for i, (rgb, alpha) in enumerate(columns):
        solid, luma = alpha > 0.9, rgb @ LUMA
        glow = (luma / 255 * alpha).mean()
        border = max(alpha[:, :EDGE].max(), alpha[:, -EDGE:].max())
        # A seam would make the step from the last to the first row larger than steps elsewhere.
        steps = np.abs(np.diff(np.concatenate([alpha, alpha[:1]]), axis=0)).mean(1)
        print(f"belt column {i}   rock {solid.mean():.3f}, brightness {luma[solid].mean():.0f}, brightest 2% "
              f"{np.percentile(luma[solid], 98):.0f}, light {glow:.3f}, edge {border:.3f}, seam {steps[-1] / np.median(steps):.2f}")
        if not BELT_GLOW[0] <= glow <= BELT_GLOW[1]:
            problems.append(f"column {i} light")
        if not BELT_MEAN[0] <= luma[solid].mean() <= BELT_MEAN[1]:
            problems.append(f"column {i} brightness")
        if border > 0.01:
            problems.append(f"column {i} edge")
        if steps[-1] > np.percentile(steps[:-1], 99.5) * 1.2:
            problems.append(f"column {i} seam")
    save("svfx_rings_asteroids.png", np.concatenate([c[0] for c in columns], 1), np.concatenate([c[1] for c in columns], 1), 3)
    return "belt", problems


# ---------------------------------------------------------------- main

def main():
    args = sys.argv[1:]
    supersample = 1 if "--draft" in args else 2
    names = [a for a in args if a != "--draft"] or [*ROCKS, "dust", "belt"]
    OUT.mkdir(parents=True, exist_ok=True)
    failed = []
    rocks = [k for k in names if k in ROCKS]
    if rocks:
        workers = min(len(rocks), max(1, (os.cpu_count() or 2) // 2))  # leave half the machine free
        with ProcessPoolExecutor(workers) as pool:
            for line, problems in pool.map(build, rocks, [supersample] * len(rocks)):
                print(line, *("<-- " + p for p in problems), flush=True)
                failed += [line.split()[0]] * bool(problems)
    for name, make in (("dust", make_dust), ("belt", make_belt)):
        if name in names:
            _, problems = make()
            failed += problems
    if failed:
        raise SystemExit("Outside the limits: " + ", ".join(failed))
    print("All within the limits")


if __name__ == "__main__":
    main()
