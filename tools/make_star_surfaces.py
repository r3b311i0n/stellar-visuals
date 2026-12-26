"""Generates the star surface textures in graphics/svfx/stars/.

Usage: python tools/make_star_surfaces.py [--draft] [name ...]     (no names = all)
Textures are built in parallel. --draft skips supersampling: about 4x faster, for tuning only.

Every texture is an equirectangular map. Noise is sampled in 3D on the sphere, so
there is no seam where the map wraps and no pinching at the poles.
"""
import os
import sys
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import numpy as np
from PIL import Image

OUT = Path(__file__).resolve().parent.parent / "graphics" / "svfx" / "stars"
W, H = 1024, 512
SUPERSAMPLE = 2
BAND_ROWS = 16  # work in bands small enough for the CPU cache; whole-image arrays are several times slower
POLE_OFFSET = 40  # keeps noise lattice coordinates positive
LUMA = np.array([0.299, 0.587, 0.114])


# ---------------------------------------------------------------- noise

def hash01(ix, iy, iz, seed):
    """Integer lattice point -> float in [0, 1)."""
    h = (ix.astype(np.uint32) * np.uint32(0x8DA6B343)
         ^ iy.astype(np.uint32) * np.uint32(0xD8163841)
         ^ iz.astype(np.uint32) * np.uint32(0xCB1AB31F)
         ^ np.uint32(seed * 0x9E3779B1 & 0xFFFFFFFF))
    h ^= h >> np.uint32(15)
    h *= np.uint32(0x2C1B3C6D)
    h ^= h >> np.uint32(12)
    h *= np.uint32(0x297A2D39)
    h ^= h >> np.uint32(15)
    return (h >> np.uint32(8)).astype(np.float32) / np.float32(1 << 24)


def value_noise(p, seed):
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
                out += wx * wy * wz * hash01(i[..., 0] + dx, i[..., 1] + dy, i[..., 2] + dz, seed)
    return out


def fbm(p, seed, octaves=5, gain=0.5):
    """Fractal noise, roughly 0..1 centred on 0.5."""
    total, amp, norm = 0.0, 1.0, 0.0
    for o in range(octaves):
        total = total + amp * value_noise(p * (2.03 ** o) + 17.3 * o, seed + o)
        norm += amp
        amp *= gain
    return total / norm


def ridged(p, seed, octaves=4):
    """Thin bright filaments, 0..1."""
    total, amp, norm = 0.0, 1.0, 0.0
    for o in range(octaves):
        n = 1 - np.abs(2 * value_noise(p * (2.1 ** o) + 9.1 * o, seed + o) - 1)
        total = total + amp * n ** 3
        norm += amp
        amp *= 0.55
    return total / norm


def worley(p, seed):
    """Distance to the nearest and second nearest cell centre."""
    i = np.floor(p).astype(np.int32)
    f = (p - i).astype(np.float32)
    f1 = np.full(p.shape[:-1], 9.0, np.float32)
    f2 = f1.copy()
    for dx in (-1, 0, 1):
        for dy in (-1, 0, 1):
            for dz in (-1, 0, 1):
                c = (i[..., 0] + dx, i[..., 1] + dy, i[..., 2] + dz)
                d = ((dx + hash01(*c, seed) - f[..., 0]) ** 2
                     + (dy + hash01(*c, seed + 101) - f[..., 1]) ** 2
                     + (dz + hash01(*c, seed + 202) - f[..., 2]) ** 2)
                f2 = np.where(d < f1, f1, np.minimum(f2, d))
                f1 = np.minimum(f1, d)
    return np.sqrt(f1), np.sqrt(f2)


def smoothstep(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


# ---------------------------------------------------------------- stars

# ramp:      (brightness, rgb) stops, from spot centre to hottest plasma
# cells:     granule frequency; lower = bigger convection cells
# mottle:    strength of large light and dark regions
# spots:     fraction of the surface that may hold dark spots, 0 = none
# filaments: strength of bright threads
# like:      the first picture of the same type, which gives the ramp and the brightness, see check
# Everything in USUAL can be changed too.
STARS = {
    "yellow": dict(seed=11, cells=20, mottle=0.45, spots=0.07, filaments=0.32, ramp=[
        (0.00, (92, 34, 4)), (0.25, (214, 112, 12)), (0.50, (250, 178, 44)),
        (0.75, (255, 214, 104)), (1.00, (255, 248, 214))]),
    "orange": dict(seed=23, cells=17, mottle=0.55, spots=0.09, filaments=0.32, ramp=[
        (0.00, (70, 18, 4)), (0.25, (184, 62, 10)), (0.50, (243, 112, 28)),
        (0.75, (255, 160, 66)), (1.00, (255, 232, 176))]),
    "red": dict(seed=37, cells=11, mottle=0.75, spots=0.13, filaments=0.38, ramp=[
        (0.00, (44, 4, 2)), (0.25, (140, 20, 6)), (0.50, (222, 48, 14)),
        (0.75, (255, 98, 34)), (1.00, (255, 206, 128))]),
    "blue": dict(seed=53, cells=24, mottle=0.50, spots=0.0, filaments=0.45, ramp=[
        (0.00, (16, 66, 168)), (0.25, (44, 118, 226)), (0.50, (92, 172, 252)),
        (0.75, (158, 214, 255)), (1.00, (240, 251, 255))]),
    "white": dict(seed=71, cells=26, mottle=0.45, spots=0.0, filaments=0.35, ramp=[
        (0.00, (142, 160, 190)), (0.25, (186, 200, 222)), (0.50, (220, 229, 240)),
        (0.75, (243, 247, 251)), (1.00, (255, 255, 255))]),
    "brown": dict(seed=89, cells=9, mottle=0.95, spots=0.15, filaments=0.25, ramp=[
        (0.00, (22, 2, 2)), (0.25, (72, 12, 5)), (0.50, (128, 28, 10)),
        (0.75, (186, 58, 20)), (1.00, (246, 138, 62))]),
    # Not plasma but a solid, glowing crust, see shade_crust. No hot poles: the pulsar beam turns on its own.
    "neutron": dict(seed=113, cracks=5.0, ramp=[
        (0.00, (160, 186, 246)), (0.25, (186, 207, 252)), (0.50, (208, 224, 255)),
        (0.75, (226, 238, 255)), (1.00, (243, 249, 255))]),  # pure white would look yellow next to the blue

    # Further pictures, so that stars of one type don't look like twins.
    # One large group of spots, two small ones on the far side
    "yellow_2": dict(like="yellow", seed=211, cells=27, mottle=0.35, spots=1.0, filaments=0.36, thread_size=6.5, bend=0.05, spot_size=9.0,
                     groups=((92, 19, 0.11), (99, 15, 0.09), (108, 12, 0.05), (114, 8, 0.08), (111, 17, 0.035), (103, 23, 0.03),
                             (120, 12, 0.045), (250, -20, 0.09), (258, -15, 0.04), (300, 24, 0.06))),
    # Many small spots in two bright belts, darker poles
    "orange_2": dict(like="orange", seed=293, cells=22, mottle=0.40, spots=0.34, filaments=0.32, bend=0.05, spot_size=11.0,
                     belt=(0.04, 0.22, 0.36, 0.62), clusters=2.6,
                     zones=((-0.9, -0.14), (-0.55, -0.02), (-0.3, 0.07), (0.0, -0.03), (0.3, 0.07), (0.55, -0.02), (0.9, -0.14))),
    # Large cells, paler poles
    "orange_giant": dict(like="orange", seed=227, cells=8, mottle=0.85, spots=0.0, filaments=0.30, patch_size=1.8, thread_size=3.0, bend=0.06,
                         huge=2.8, fine=3.5, lanes=0.40, zones=((-0.9, 0.12), (-0.6, 0.0), (0.6, 0.0), (0.9, 0.12))),
    # Fine cells, spots up to high latitudes and dark poles, as on young red dwarfs that turn fast
    "red_dwarf_2": dict(like="red", seed=239, cells=22, mottle=0.45, spots=0.24, filaments=0.42, bend=0.04, spot_size=8.0,
                        belt=(0.02, 0.18, 0.70, 0.95), clusters=1.8, zones=((-0.95, -0.20), (-0.6, 0.03), (0.6, 0.03), (0.95, -0.20))),
    # Large cells between dark lanes
    "red_giant": dict(like="red", seed=245, cells=6, mottle=1.0, spots=0.0, filaments=0.16, patch_size=4.0, bend=0.10,
                      huge=2.3, fine=4.0, lanes=0.42),
    # A torn dark band around the equator and long threads
    "red_giant_2": dict(like="red", seed=254, cells=9, mottle=0.6, spots=0.0, filaments=0.36, thread_size=3.2, bend=0.07, stretch=2.2,
                        fine=3.0, zones=((-0.6, 0.06), (-0.2, -0.12), (0.2, -0.12), (0.6, 0.06))),
    # A handful of huge cells, as in simulations of Betelgeuse
    "red_supergiant": dict(like="red", seed=265, cells=5, mottle=1.25, spots=0.0, filaments=0.18, bend=0.12,
                           huge=1.15, fine=5.0, lanes=0.42),
    # Darker around the equator, as stars are that turn very fast
    "blue_2": dict(like="blue", seed=263, cells=30, mottle=0.5, spots=0.0, filaments=0.30, bend=0.04, stretch=2.5,
                   zones=((-0.8, 0.20), (-0.3, -0.05), (0.3, -0.05), (0.8, 0.20))),
    "blue_supergiant": dict(like="blue", seed=282, cells=6.5, mottle=0.85, spots=0.0, filaments=0.36, thread_size=2.8, bend=0.12,
                            huge=1.6, fine=4.0, lanes=0.45),
    # Coarser cells and wide pale and grey regions
    "white_2": dict(like="white", seed=272, cells=15, mottle=0.65, spots=0.0, filaments=0.38, patch_size=1.8, thread_size=3.5, bend=0.08,
                    stretch=2.0, zones=((-0.9, 0.12), (-0.5, -0.03), (0.5, -0.03), (0.9, 0.12))),
    # Torn bands of cloud with glowing gaps
    "brown_2": dict(like="brown", seed=277, cells=12, mottle=1.1, spots=0.0, filaments=0.35, bend=0.04, stretch=3.5, fine=2.5),
}

# What a star uses unless it says otherwise
USUAL = dict(
    lanes=0.30,       # how dark the lanes between the cells are
    fine=0.0,         # a third set of cells, so many times as fine as the first: keeps large cells from looking blurred
    huge=0.0,         # frequency of a few huge cells that decide where the light and dark regions are
    patch_size=2.6,   # frequency of the light and dark regions
    thread_size=5.0,  # frequency of the bright threads
    stretch=1.0,      # draws regions and threads out along the equator
    bend=0.0,         # small bends in regions and threads, without them large ones have straight pieces
    zones=(),         # brightness by latitude: (sine of the latitude, brightness added), from south to north
    spot_size=4.6,    # frequency of the spots
    belt=(0.02, 0.18, 0.55, 0.80),  # sine of the latitudes where spots begin, are usual, get fewer and end
    clusters=0.0,     # frequency of the places in the belt that have most of the spots, 0 = spots all along it
    groups=(),        # spots only here instead of in the belt: (longitude, latitude, size)
)
for name, star in STARS.items():
    first = STARS[star["like"]] if "like" in star else star
    STARS[name] = {**USUAL, "ramp": first["ramp"], **star}


def sphere_points(w, h, first=0, last=None):
    lon = (np.arange(w, dtype=np.float32) + 0.5) / w * 2 * np.pi
    lat = (0.5 - (np.arange(first, last or h, dtype=np.float32) + 0.5) / h) * np.pi
    lon, lat = np.meshgrid(lon, lat)
    return np.stack([np.cos(lat) * np.cos(lon), np.cos(lat) * np.sin(lon), np.sin(lat)], -1).astype(np.float32) + POLE_OFFSET


def large_warp(p, s):
    return np.stack([fbm(p * 3.0, s + k * 31, 4) for k in range(3)], -1) - 0.5


def spot_field(cfg, p, warp):
    return fbm(p * cfg["spot_size"] + warp * 0.8, cfg["seed"] + 800, 4)


def spot_places(cfg, p, warp):
    """Where spots can form: 1 in the belts on both sides of the equator, more in the middle of a cluster or group, less elsewhere."""
    if not cfg["groups"]:
        lat = np.abs(p[..., 2] - POLE_OFFSET)
        begin, usual, fewer, end = cfg["belt"]
        belt = smoothstep(begin, usual, lat) * (1 - smoothstep(fewer, end, lat))
        if cfg["clusters"]:
            belt = belt * (0.1 + 1.5 * smoothstep(0.40, 0.66, fbm(p * cfg["clusters"], cfg["seed"] + 1300, 3)))
        return belt
    p = p - POLE_OFFSET + warp * 0.25
    inside = np.zeros(p.shape[:-1], np.float32)
    for lon, lat, size in cfg["groups"]:
        lon, lat = np.radians(lon), np.radians(lat)
        middle = np.array([np.cos(lat) * np.cos(lon), np.cos(lat) * np.sin(lon), np.sin(lat)], np.float32)
        east = np.array([-np.sin(lon), np.cos(lon), 0], np.float32)
        r = np.sqrt((p @ east / 1.3) ** 2 + (p @ np.cross(middle, east)) ** 2) / size
        inside = np.maximum(inside, np.where(p @ middle > 0, 1 - smoothstep(0.0, 1.3, r), 0))
    return inside * 3.4 - 1


def brightness(cfg, p, spot_cut):
    """0 to 1 for an array of sphere points."""
    s = cfg["seed"]
    warp = large_warp(p, s)
    q = p + warp * 0.45
    if cfg["bend"]:
        q = q + cfg["bend"] * (np.stack([fbm(p * 13.0, s + 900 + k * 13, 3) for k in range(3)], -1) - 0.5)
    if cfg["stretch"] != 1:
        q = q * np.array([1, 1, cfg["stretch"]], np.float32)

    # Convection cells: bright centres, dark lanes. A second, finer set breaks up the regularity.
    fine_warp = np.stack([fbm(p * cfg["cells"] * 0.6, s + 7 + k * 13, 2) for k in range(3)], -1) - 0.5
    cell_p = (p + warp * 0.12) * cfg["cells"] + fine_warp * 1.1
    f1, f2 = worley(cell_p, s + 300)
    granules = smoothstep(0.0, 0.42, f2 - f1) * (1 - 0.45 * f1)
    f1b, f2b = worley(cell_p * 2.3 + 5, s + 400)
    granules = 0.68 * granules + 0.32 * smoothstep(0.0, 0.42, f2b - f1b)
    grain = fbm(p * cfg["cells"] * 2.2, s + 700, 3)
    if cfg["fine"]:
        f1c, f2c = worley(cell_p * cfg["fine"] + 11, s + 1400)
        granules = 0.64 * granules + 0.36 * smoothstep(0.0, 0.42, f2c - f1c)
        grain = fbm(p * cfg["cells"] * cfg["fine"] * 1.4, s + 1500, 3)

    regions = smoothstep(0.30, 0.70, fbm(q * cfg["patch_size"], s + 500, 5))
    if cfg["huge"]:
        h1, h2 = worley(q * cfg["huge"] + warp * 0.7, s + 1000)
        regions = smoothstep(0.0, 0.35, h2 - h1) * (1 - 0.4 * h1) * (0.6 + 0.6 * regions)
    threads = ridged(q * cfg["thread_size"], s + 600)

    v = 0.50
    v = v + cfg["lanes"] * (granules - 0.55)
    v = v + 0.34 * cfg["mottle"] * (regions - 0.5)
    if cfg["zones"]:
        v = v + np.interp(p[..., 2] - POLE_OFFSET + warp[..., 2] * 0.8, *zip(*cfg["zones"])).astype(np.float32)
    v = v + 0.22 * (grain - 0.5)
    v = v + cfg["filaments"] * smoothstep(0.42, 0.85, threads) * (0.35 + 0.65 * regions)

    if cfg["spots"] > 0:
        # Spots have a dark core, a softer rim and bright surroundings.
        places = spot_places(cfg, p, warp)
        d = (spot_field(cfg, p, warp) - spot_cut) + 0.16 * (places - 1)
        ragged = 0.018 * (grain - 0.5) + 0.012 * (granules - 0.5)
        v = v + 0.16 * smoothstep(-0.075, -0.02, d) * (1 - smoothstep(-0.01, 0.01, d)) * np.clip(places, 0, 1)
        soft = (cfg["spot_size"] / 4.6) ** 0.5
        v = v * (1 - 0.30 * smoothstep(-0.012 * soft, 0.016 * soft, d + ragged))
        v = v * (1 - 0.50 * smoothstep(0.026 * soft, 0.075 * soft, d + ragged))
    return v


def shade(cfg, p, prepared):
    """Colours for an array of sphere points."""
    spot_cut, level = prepared
    return colours(cfg, brightness(cfg, p, spot_cut) + level)


def prepare(cfg):
    """Where the spot field turns into spots, and what to add so that a further picture is as bright as the first of its type."""
    coarse = sphere_points(512, 256)
    spot_cut = np.quantile(spot_field(cfg, coarse, large_warp(coarse, cfg["seed"])), 1 - cfg["spots"] * 0.42)
    if "like" not in cfg:
        return spot_cut, 0
    first = STARS[cfg["like"]]
    goal, _ = measure(shade(first, coarse, prepare(first)))
    v = brightness(cfg, coarse, spot_cut)
    low, high = -0.5, 0.5
    for _ in range(10):
        level = (low + high) / 2
        if measure(colours(cfg, v + level))[0] @ LUMA < goal @ LUMA:
            low = level
        else:
            high = level
    return spot_cut, level


def shade_crust(cfg, p, _):
    """A neutron star: smooth patches of heat and hair-thin cracks where the crust has slipped."""
    s = cfg["seed"]
    warp = large_warp(p, s)
    q = p + warp * 0.55
    heat = smoothstep(0.25, 0.75, fbm(q * 4.0, s + 500, 3))
    grain = fbm(p * 30.0 + warp * 6.0, s + 700, 4)

    # Bends at two scales, so that the cells don't look like tiles.
    bend = np.stack([fbm(p * 14.0, s + 7 + k * 13, 3) for k in range(3)], -1) - 0.5
    crack_p = q * cfg["cracks"] + bend * 0.55
    f1, f2 = worley(crack_p, s + 300)
    f1b, f2b = worley(crack_p * 2.7 + 5, s + 400)
    # Most cracks fade out along their way. The fine ones only branch off where the crust is hot.
    active = smoothstep(0.40, 0.66, fbm(q * 3.4 + 7, s + 900, 3))
    wide = 1 - smoothstep(0.0, 0.16, f2 - f1)
    thin = 1 - smoothstep(0.0, 0.035, f2 - f1)
    branches = (1 - smoothstep(0.0, 0.07, f2b - f1b)) * active * heat

    v = 0.46 + 0.30 * (heat - 0.5) + 0.34 * (grain - 0.5)
    v = v + active * (0.12 * wide + 0.26 * thin) + 0.09 * branches
    return colours(cfg, v)


def colours(cfg, v):
    v = np.clip(v, 0, 1)
    stops = np.array([k for k, _ in cfg["ramp"]], np.float32)
    ramp = np.array([c for _, c in cfg["ramp"]], np.float32)
    rgb = np.stack([np.interp(v, stops, ramp[:, ch]) for ch in range(3)], -1)
    return np.clip(rgb + 0.5, 0, 255).astype(np.uint8)


def measure(rgb):
    """Average colour and spread of the brightness, weighted by the area on the sphere."""
    area = np.cos((0.5 - (np.arange(len(rgb)) + 0.5) / len(rgb)) * np.pi)
    area = np.repeat(area[:, None], rgb.shape[1], 1) / area.sum() / rgb.shape[1]
    light = rgb @ LUMA
    return np.tensordot(area, rgb, 2), np.sqrt(np.sum(area * (light - np.sum(area * light)) ** 2))


def check(names):
    """A star may look different from others of its type, but it must not change their colour or stand out more."""
    ok = True
    for name, star in STARS.items():
        first = star.get("like")
        if not first or name not in names and first not in names:
            continue
        colour, spread = measure(np.asarray(Image.open(path_of(name))))
        goal, usual = measure(np.asarray(Image.open(path_of(first))))
        good = np.abs(colour - goal).max() <= 4 and 0.8 <= spread / usual <= 1.3
        ok &= good
        print(f"{name:16} average {colour.round(1)}, {(colour - goal).round(1)} from {first}, "
              f"spread {spread:.1f}, {spread / usual:.2f} times  {'ok' if good else 'OFF'}")
    if not ok:
        sys.exit("The average colour may differ by 4, the spread has to be 0.8 to 1.3 times as large.")


def build(cfg, supersample):
    w, h = W * supersample, H * supersample
    look, prepared = (shade, prepare(cfg)) if "cells" in cfg else (shade_crust, None)
    bands = [look(cfg, sphere_points(w, h, y, min(y + BAND_ROWS, h)), prepared) for y in range(0, h, BAND_ROWS)]
    return Image.fromarray(np.concatenate(bands), "RGB").resize((W, H), Image.LANCZOS)


def path_of(name):
    return OUT / f"svfx_star_{name}.jpg"


def write(name, supersample):
    path = path_of(name)
    build(STARS[name], supersample).save(path, quality=93, subsampling=0)
    return f"{path.name}  {path.stat().st_size // 1024} KiB"


def main():
    args = sys.argv[1:]
    supersample = 1 if "--draft" in args else SUPERSAMPLE
    names = [a for a in args if a != "--draft"] or list(STARS)
    OUT.mkdir(parents=True, exist_ok=True)
    workers = min(len(names), max(1, (os.cpu_count() or 2) // 2))  # leave half the machine free
    with ProcessPoolExecutor(workers) as pool:
        for line in pool.map(write, names, [supersample] * len(names)):
            print(line)
    check(names)


if __name__ == "__main__":
    main()
