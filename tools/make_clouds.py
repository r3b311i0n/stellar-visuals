"""Makes the clouds of nebulas and hyperspace in graphics/svfx/clouds/.

Usage: python tools/make_clouds.py [--out folder] [nebula] [nebula_blue] [nebula_amber] [hyperspace]     (no names = all)
Look at the result with tools/preview.sh (clouds:...), CLOUDS=folder shows drafts.

Each sheet holds 16 clouds. The game's own small picture of each cloud gives its outline, opacity, colours and brightness, all fine
structure is new. For every cloud: stir the plane with eddies, fill a bank of gas whose top is made of round folds (each size of
fold is the higher of two smooth random hills, so creases run where hills meet), look down through it slice by slice while light
falls in at a slant and casts soft shadows, sharpen and fray the edges of the folds, add fine threads in some places and leave
others calm, add lanes of dust and wisps at the edges. Then give it the values of the game's cloud, read through the same stirring.

What the game asks for: about six clouds lie on top of each other everywhere, which hides most detail in opacity but only a third of
that in colour. So the sharp detail is in the colour. Clouds are turned at random on the map, but never in battle, so no two may
share a direction or a mark in the same place. The corners of hyperspace clouds wobble, which would put a kink into straight lines.
"""
import io
import sys
import time
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
GAME = ROOT.parent.parent / "starsector-core" / "graphics" / "terrain"
OUT = ROOT / "graphics" / "svfx" / "clouds"

# our sheet: the game's sheet, pixels per cloud, empty border around each cloud
SHEETS = {
    "nebula": ("nebula", 512, 16),
    "nebula_blue": ("nebula512_blue", 512, 16),
    "nebula_amber": ("nebula_amber", 512, 16),
    "hyperspace": ("deep_hyperspace2", 256, 8),
    "hyperspace_glow": ("deep_hyperspace_blue_glow", 256, 8),  # made together with hyperspace: storms flash with the same clouds
}
CRACKED = (10, 11, 13, 14, 15)  # nebulas whose jagged cracks become natural gaps, counted from the top left
SOFT = 1.1  # pixels of the game's sheet by which the white glints of hyperspace are blurred, or they look like stars that sway with the gas
LUMA = np.array([0.2126, 0.7152, 0.0722], np.float32)


# ---------------------------------------------------------------- the game's clouds

def split(picture):
    n = picture.shape[0] // 4
    return np.stack([picture[r * n:(r + 1) * n, c * n:(c + 1) * n] for r in range(4) for c in range(4)])


def blur(field, sigma):
    """Gaussian blur of [..., h, w], the outside counts as 0."""
    if sigma <= 0:
        return field
    h, w = field.shape[-2:]
    pad = int(np.ceil(3 * sigma))
    H, W = h + 2 * pad, w + 2 * pad
    fy, fx = np.fft.fftfreq(H)[:, None], np.fft.rfftfreq(W)[None]
    k = np.exp(-2 * (np.pi * sigma) ** 2 * (fx ** 2 + fy ** 2))
    big = np.zeros(field.shape[:-2] + (H, W), np.float32)
    big[..., pad:pad + h, pad:pad + w] = field
    return np.fft.irfft2(np.fft.rfft2(big) * k, s=(H, W))[..., pad:pad + h, pad:pad + w].astype(np.float32)


def game_cells(name):
    """The game's 16 clouds, 128 px each: alpha and rgb. Where a cloud is clear, rgb carries on the colour of its surroundings."""
    p = np.asarray(Image.open(GAME / (SHEETS[name][0] + ".png")).convert("RGBA")).astype(np.float32) / 255
    cells = split(p)
    alpha, rgb = cells[..., 3], cells[..., :3]
    weight = blur(alpha, 5) + 1e-5
    around = np.stack([blur(rgb[..., i] * alpha, 5) / weight for i in range(3)], -1)
    mix = np.clip(alpha / 0.15, 0, 1)[..., None]
    return alpha, np.clip(rgb * mix + around * (1 - mix), 0, 1)


def extreme(field, radius, largest):
    """Largest or smallest value in a disc around each pixel."""
    pick, fill = (np.maximum, 0.0) if largest else (np.minimum, 1.0)
    h, w = field.shape
    big = np.full((h + 2 * radius, w + 2 * radius), fill if largest else 0.0, np.float32)
    big[radius:-radius, radius:-radius] = field
    out = field.copy()
    for dy in range(-radius, radius + 1):
        for dx in range(-radius, radius + 1):
            if dx * dx + dy * dy <= radius * radius:
                out = pick(out, big[radius + dy:radius + dy + h, radius + dx:radius + dx + w])
    return out


def fill_cracks(alpha, radius=9):
    """One 128 px cell with its narrow gaps closed (they are up to about 16 px wide)."""
    big = np.pad(alpha, radius)
    closed = extreme(extreme(big, radius, True), radius, False)[radius:-radius, radius:-radius]
    return np.maximum(alpha, blur(closed, 1.5))


# ---------------------------------------------------------------- random fields

class Fields:
    """Smooth random fields that repeat after n pixels, with a mean of 0 and a spread of 1."""

    def __init__(self, n, seed):
        self.n, self.rng = n, np.random.default_rng(seed)

    def make(self, wave, count=1, fine=None, width=0.75):
        """count fields with bumps of about `wave` pixels from hill to hill. fine=2 stores them at double resolution."""
        fine = fine or (0.5 if wave > 40 else 1)  # broad hills need fewer points
        m = int(self.n * fine)
        fy, fx = np.fft.fftfreq(m)[:, None] * fine, np.fft.fftfreq(m)[None] * fine
        f = np.sqrt(fx * fx + fy * fy) * wave + 1e-6
        band = np.exp(-0.5 * (np.log(f) / width) ** 2) / f  # /f: equal weight for every direction ring
        band[0, 0] = 0
        out = []
        for _ in range((count + 1) // 2):  # one complex transform gives two fields
            noise = self.rng.standard_normal((m, 2 * m), np.float32).view(np.complex64)
            g = np.fft.ifft2(noise * band)
            out += [g.real, g.imag]
        return [(g / g.std()).astype(np.float32) for g in out[:count]]


def look_up(field, x, y, wrap=True):
    """Reads a field at positions in cell pixels, whatever its own resolution is. Several at once: a list or [h, w, count]."""
    if isinstance(field, list):
        return np.moveaxis(look_up(np.stack(field, -1), x, y, wrap), -1, 0)
    n, m = x.shape[0], field.shape[0]
    x, y = ((x + 0.5) * (m / n) - 0.5).astype(np.float32), ((y + 0.5) * (m / n) - 0.5).astype(np.float32)
    if not wrap:
        x, y = np.clip(x, 0, m - 1.001), np.clip(y, 0, m - 1.001)
    ix, iy = np.floor(x).astype(np.int32), np.floor(y).astype(np.int32)
    tx, ty = x - ix, y - iy
    ix, iy = ix % m, iy % m
    jx, jy = (ix + 1) % m, (iy + 1) % m
    flat = field.astype(np.float32).reshape((m * m,) + field.shape[2:])
    if field.ndim == 3:
        tx, ty = tx[..., None], ty[..., None]
    iy, jy = iy * m, jy * m
    top = flat.take(iy + ix, 0) * (1 - tx) + flat.take(iy + jx, 0) * tx
    low = flat.take(jy + ix, 0) * (1 - tx) + flat.take(jy + jx, 0) * tx
    return top * (1 - ty) + low * ty


def slope(f):
    """Rise per pixel to the right and downwards."""
    return (np.roll(f, -1, 1) - np.roll(f, 1, 1)) / 2, (np.roll(f, -1, 0) - np.roll(f, 1, 0)) / 2


def soft(f, sigma):
    """Blur that wraps around."""
    n = f.shape[0]
    fy, fx = np.fft.fftfreq(n)[:, None], np.fft.rfftfreq(n)[None]
    return np.fft.irfft2(np.fft.rfft2(f) * np.exp(-2 * (np.pi * sigma) ** 2 * (fx ** 2 + fy ** 2)), s=(n, n)).astype(np.float32)


def step(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


# ---------------------------------------------------------------- one cloud

def stir(fields, x, y, eddies, steps=6):
    """Follows the gas back in time through eddies: (wave, reach in pixels). Stretches detail into wisps where it shears."""
    n = fields.n
    vx, vy = 0, 0
    calm = 0.35 + 0.95 * step(-0.9, 1.4, fields.make(n / 2.2, 1, 1)[0])  # some parts are stirred more than others
    for wave, reach in eddies:
        dx, dy = slope(fields.make(wave, 1, 1, 0.4)[0])
        s = reach / np.sqrt((dx * dx + dy * dy).mean())
        vx, vy = vx + dy * s, vy - dx * s
    vx, vy = (vx * calm / steps).astype(np.float32), (vy * calm / steps).astype(np.float32)
    for _ in range(steps):
        x, y = x - look_up(vx, x, y), y - look_up(vy, x, y)
    return x, y


def bank(fields, x, y, waves, depth):
    """The random hills of every size, already stirred: per size two rows of fields that follow each other through depth.

    A new field takes over after every bump's depth. Turning only two fields into each other would draw spokes around the
    points where both are 0.
    """
    out = []
    for wave in waves:
        rows = min(int(np.ceil(depth / wave * 3.2)), 6 if wave > 60 else 4) + 1
        hills = [np.ascontiguousarray(f) for f in look_up(fields.make(wave, 2 * rows), x, y)]
        out.append((wave, hills[:rows], hills[rows:], look_up(fields.make(min(wave * 3.5, fields.n / 1.7))[0], x, y)))
    return out


def ripples(fields, x, y, waves):
    """Small folds on top of the large ones, in pixels of height. Busy in some places, nearly absent in others."""
    share = np.clip(0.45 + 0.75 * look_up(fields.make(fields.n / 5)[0], x, y), 0.06, 1.25)
    height = 0
    for k, wave in enumerate(waves):
        p, q = look_up(fields.make(wave, 2, 2 if wave < 6 else 1), x, y)
        gap = p - q
        top = 0.5 * (p + q + np.sqrt(gap * gap + 0.3)) - 0.62
        height = height + share * wave * 0.74 ** k * top
        share = share * np.clip(0.8 + 0.55 * look_up(fields.make(wave * 4)[0], x, y) + 0.4 * top, 0.05, 1.7)
    return height


def threads(fields, x, y, waves):
    """Fine structure of the gas: small round folds in some places, thin bright threads in others, calm in between.

    Both are the higher of two hills, once upside down. Lines where a field is 0 would be simpler, but draw agate.
    """
    n = fields.n
    share = step(-0.9, 1.8, look_up(fields.make(n / 4.5)[0], x, y)) + 0.10
    kind = np.tanh(1.5 * look_up(fields.make(n / 5)[0], x, y))  # 1: folds, -1: threads
    height = 0
    for k, wave in enumerate(waves):
        p, q = look_up(fields.make(wave, 2, 2 if wave < 6 else 1, 0.6), x, y)
        gap, middle = 0.5 * np.sqrt((p - q) ** 2 + 0.15) - 0.60, 0.5 * (p + q)
        shape = middle + kind * gap * 1.3
        height = height + share * 0.74 ** k * shape
        share = np.minimum(share * np.clip(0.80 + 0.30 * shape + 0.40 * look_up(fields.make(wave * 5)[0], x, y), 0.05, 1.5), 1.15)
    return np.where(height > 0, 1.1 * np.tanh(height / 1.1), 2.0 * np.tanh(height / 2.0))  # no glittering spots


def tear(fields, f, reach):
    """Frays the smooth outlines of the folds, here strongly, there hardly. Calm areas have no outlines and stay calm."""
    gy, gx = np.mgrid[0:fields.n, 0:fields.n].astype(np.float32)
    much = reach * (0.25 + 0.95 * step(-1.0, 1.2, fields.make(fields.n / 6, 1, 1)[0]))
    for wave, share in ((19, 1.7), (8, 0.65), (4.5, 0.25)):
        wx, wy = fields.make(wave, 2, 1, 0.5)
        gx, gy = gx + much * share * wx, gy + much * share * wy
    return look_up(f, gx, gy)


def crisp(f, reach):
    """Pulls soft slopes together towards their steepest line. Sharpens edges without making grain stronger."""
    dx, dy = slope(soft(f, 1.0))
    steep = soft(np.sqrt(dx * dx + dy * dy), 1.2)
    ex, ey = slope(steep)
    big = np.sqrt(ex * ex + ey * ey).mean() * 2.5 + 1e-9
    ex, ey = reach * np.tanh(ex / big), reach * np.tanh(ey / big)
    gy, gx = np.mgrid[0:f.shape[0], 0:f.shape[0]].astype(np.float32)
    return look_up(f, gx - ex, gy - ey)


ROWS = 16  # rows at a time: small pieces stay in the processor's cache


def fill(sizes, small, body, r):
    """How dense the bank is in every slice, from the top."""
    slices, depth = r["slices"], r["depth"]
    out = np.empty((slices,) + body.shape, np.float32)
    for y in range(0, body.shape[0], ROWS):
        part = slice(y, y + ROWS)
        base = (body[part] - 0.5) * depth * 0.55 - 0.5 * depth + small[part] * r["steep"] * r["fine"]
        hills = [(wave, [h[part] for h in one], [h[part] for h in two], 0.75 + 0.45 * uneven[part]) for wave, one, two, uneven in sizes]
        for s in range(slices):
            z = (s + 0.5) / slices  # 0 at the top
            rise, share = 0, 1
            for k, (wave, one, two, uneven) in enumerate(hills):
                at = z * (len(one) - 1)
                j, turn = int(at), (at - int(at)) * np.pi / 2
                co, si = np.float32(np.cos(turn)), np.float32(np.sin(turn))
                p, q = one[j] * co + one[j + 1] * si, two[j] * co + two[j + 1] * si
                gap = p - q
                top = 0.5 * (p + q + np.sqrt(gap * gap + 0.05)) - 0.56  # the higher of two hills, with a soft crease between
                rise = rise + share * (wave * r["rough"] ** k * top)
                share = share * np.clip(uneven + 0.35 * top, 0.05, 1.6)
            # the bank is full at the bottom and only its hills reach the top
            f = np.maximum(rise * r["steep"] + (base + z * depth), 0)
            out[s, part] = (1 - np.exp(-f / (r["haze"] * depth))) * (r["solid"] * depth / slices / 10)
    return out


def billows(dense, r, light):
    """Looks down through the bank, slice by slice, while light falls in at a slant.

    Returns how bright the visible gas is and how much of the view it blocks.
    """
    slices, thick = r["slices"], r["depth"] / r["slices"]
    through = np.ones_like(dense[0])
    shadow, glow, total = np.zeros_like(through), np.zeros_like(through), np.zeros_like(through)
    for s in range(slices):
        z = (s + 0.5) / slices
        blocked = through * (1 - np.exp(-dense[s]))
        glow += blocked * (r["ambient"] * (1 - 0.7 * z) * np.exp(-shadow * 0.12) + np.exp(-shadow * 0.55))
        total += blocked
        through -= blocked
        shadow = shift(shadow + dense[s], light[0] * thick, light[1] * thick)
        if s % 2:
            shadow = soften(shadow)
    return glow / np.maximum(total, 1e-3), total


def shift(f, dx, dy):
    """Moves a field by a fraction of a pixel or more, wraps around."""
    ix, iy = int(np.floor(dx)), int(np.floor(dy))
    tx, ty = np.float32(dx - ix), np.float32(dy - iy)
    f = np.roll(f, (iy, ix), (0, 1))
    f = f * (1 - tx) + np.roll(f, 1, 1) * tx
    return f * (1 - ty) + np.roll(f, 1, 0) * ty


def soften(f):
    f = 0.5 * f + 0.25 * (np.roll(f, 1, 0) + np.roll(f, -1, 0))
    return 0.5 * f + 0.25 * (np.roll(f, 1, 1) + np.roll(f, -1, 1))


# waves:    sizes of the large folds, in pixels from hill to hill      small: sizes of the bumps on their surface
# eddies:   the stirring: size of the eddies and how far they carry    rough: how much each smaller size of large folds counts
# fine:     height of the bumps                                        steep: height of all folds
# depth:    thickness of the bank in pixels, cut into slices           haze:  how gradually the gas gets dense at its surface
# solid:    how quickly the view gets blocked                          ambient: light from everywhere
# contrast, darkest: strength of the light and shade, limit of the shade
# skin, thin, along: strength and sizes of the fine threads, how far they follow the stirring (1: fully, looks like agate)
# crisp, tear: how far the slopes at the edges of folds are pulled together, how far these edges are frayed, in pixels
# calm:     what is left of the fine structure in the calmest places   sharp: sharpening at the very end
# dust, wide: darkness and width of the lanes                          wisps: how much the edges fray
# keep:     how much of the light and shade larger than a seventh of the cloud stays
RECIPES = {
    "nebula": dict(waves=(190, 96, 48, 25), small=(15, 8, 4.6, 2.9), eddies=((210, 11), (90, 4.5), (36, 1.8), (14, 0.6)),
                   rough=0.85, fine=0.75, steep=0.30, depth=200, slices=28, haze=0.08, solid=0.7, ambient=0.5,
                   contrast=0.39, darkest=3.5, skin=0.5, thin=(30, 16, 8.5, 4.5, 2.8), along=0.8, crisp=0.9, tear=0.9,
                   calm=0.45, sharp=0.6, dust=1.6, wide=1.1, keep=0.35, wisps=0.20),
    "hyperspace": dict(waves=(140, 68, 32), small=(15, 8, 4.4, 2.8), eddies=((120, 7), (52, 3), (22, 1.2), (10, 0.5)),
                       rough=0.72, fine=0.45, steep=0.30, depth=120, slices=24, haze=0.10, solid=0.6, ambient=0.5,
                       contrast=0.31, darkest=2.4, skin=0.4, thin=(24, 13, 7, 4, 2.6), along=0.8, crisp=0.5, tear=0.5,
                       calm=0.12, sharp=0.35, dust=0.8, wide=2.0, keep=0.60, wisps=0.10),
}
# The game's blue and amber clouds have less contrast than the violet ones
CALMER = {"nebula_blue": 0.9, "nebula_amber": 0.9}
# Which throw of the dice each cloud uses. Chosen by eye, on the map at zoom 0.4 and in battle at 0.5: no figure or mark that would
# be recognised again. The colours need their own, because the same folds look different where a cloud is thinner.
AGAIN = {
    "nebula": (0, 0, 5, 3, 4, 3, 1, 2, 1, 5, 1, 0, 7, 0, 2, 3),
    "nebula_blue": (0, 0, 8, 3, 4, 3, 1, 2, 1, 5, 3, 0, 4, 0, 0, 3),
    "nebula_amber": (0, 0, 8, 3, 4, 3, 1, 2, 1, 5, 3, 0, 4, 0, 0, 3),
    "hyperspace": (0, 1, 3, 1, 1, 4, 2, 4, 1, 2, 2, 4, 3, 1, 3, 0),
}


def even(f, inside, n, keep):
    """Takes out most of the differences between the parts of a cloud, those are up to the game, and scales the rest."""
    f = f - (1 - keep) * blur(f * inside, n / 7) / blur(inside, n / 7)
    middle = (f * inside).sum() / inside.sum()
    return (f - middle) / np.sqrt(((f - middle) ** 2 * inside).sum() / inside.sum())


def specks(rgb0, wide=0):
    """The game's cloud without its bright grains. They are single pixels, which the game stretches into a soft glimmer.

    wide: how far the colours of the cloud get blurred later. The soft light around the brightest grains goes too then, or it would
    be lost.
    """
    white = np.ones(rgb0.shape[:2], np.float32)
    calm = np.stack([blur(rgb0[..., c], 2.5) / blur(white, 2.5) for c in range(3)], -1)
    base = np.minimum(rgb0, calm + 0.01)
    if wide:
        far = np.stack([blur(rgb0[..., c], wide) / blur(white, wide) for c in range(3)], -1)
        near = np.clip(blur(((rgb0 - base) @ LUMA > 0.06).astype(np.float32), 3) * 25, 0, 1)[..., None]
        base = base - np.maximum(base - far, 0) * near
    return base


def cloud(job):
    name, i, alpha0, rgb0, glow0 = job
    n = SHEETS[name][1]
    kind = "hyperspace" if name == "hyperspace" else "nebula"  # the three colours share their folds
    r = RECIPES[kind]
    fields = Fields(n, (2000 if kind == "hyperspace" else 1000) + i + 100 * AGAIN[name][i])
    gy, gx = np.mgrid[0:n, 0:n].astype(np.float32)
    x, y = stir(fields, gx, gy, r["eddies"])

    def along(share):  # positions that follow the stirring only in part, or further
        return gx + share * (x - gx), gy + share * (y - gy)

    # ---- the game's cloud, read through the stirring
    spread = 2.0 if kind == "nebula" else 6.0  # the colours of hyperspace hold small lens rings that must go
    glimmer = np.zeros_like(rgb0)
    if name == "hyperspace":
        calm = specks(rgb0, spread)
        glimmer = np.stack([blur(rgb0[..., c] - calm[..., c], SOFT) for c in range(3)], -1)  # the same light, only spread out
        rgb0 = calm
    elif name == "nebula_amber":
        calm = specks(rgb0)
        glimmer = (rgb0 - calm) / (1 - 64 / n) ** 1.5  # enlarging flattens single pixels, this gives them their brightness back
        rgb0 = calm
    glimmer = look_up(glimmer, gx, gy, False)  # not stirred, that would draw scratches
    cracked = kind == "nebula" and i in CRACKED
    body0 = fill_cracks(alpha0) if cracked else alpha0
    weight = blur(alpha0 ** 1.5, spread) + 1e-4
    tint = np.stack([blur(rgb0[..., c] * alpha0 ** 1.5, spread) / weight for c in range(3)], -1)
    tint = np.clip(look_up(tint, x, y, False), 0, 1)
    body = look_up(body0, *along(0.75), False)
    inside = body + 0.02

    # ---- the bank of cloud and its light. Every cloud is lit from another side
    turn = fields.rng.random() * 2 * np.pi
    lx, ly = np.cos(turn), np.sin(turn)
    small = ripples(fields, *along(0.5), r["small"])  # fully stirred they turn into agate
    glow, total = billows(fill(bank(fields, x, y, r["waves"], r["depth"]), small, body, r), r, (1.1 * lx, 1.1 * ly))
    light = even(np.log(glow + 0.05), inside, n, r["keep"])
    light = np.maximum(light, soft(light, n / 64) - 0.45)  # no crevices as thin as a line
    light = tear(fields, crisp(light, r["crisp"]), r["tear"])
    busy = r["calm"] + (1 - r["calm"]) * step(-0.9, 0.7, look_up(fields.make(n / 2.3)[0], x, y))
    light = busy * light + (1 - busy) * soft(light, n / 80)  # calm, hazy areas beside busy ones
    fine = threads(fields, *along(r["along"]), r["thin"])
    middle = step(-2.0, -0.2, light) * (1 - 0.6 * step(0.5, 1.6, light))  # shadows and bright tops stay calm
    light = light + r["skin"] * fine * busy * middle

    # ---- lanes of dust: broad and soft, wide here, thin there, torn by the folds
    way = look_up(fields.make(n / 2.4, width=0.35)[0], *along(1.3)) + 0.20 * look_up(fields.make(n / 9)[0], x, y) + 0.10 * light
    width = r["wide"] * (0.30 + 0.30 * step(-1.0, 1.6, look_up(fields.make(n / 4)[0], x, y)))
    lane = np.exp(-np.abs(way / width) ** 1.6) * step(-0.2, 1.5, look_up(fields.make(n / 3)[0], x, y))
    light = light - r["dust"] * lane

    # ---- opacity follows softly, edges fray into wisps
    # Blue and amber clouds are thin everywhere. Taken as they are, all of them would count as edge and be covered in threads
    whole = np.clip(body * 0.85 / np.percentile(body0, 97), 0, 1) if name in CALMER else body
    edge = np.clip(4 * whole * (1 - whole), 0, 1)
    p, q = look_up(fields.make(n / 9, 2), *along(1.1))
    torn = look_up(fields.make(n / 24)[0], *along(1.1))
    wisp = np.exp(-((p + 0.35 * torn) / 0.6) ** 2) + 0.5 * np.tanh(0.8 * torn + 0.5 * q) - 0.5
    more = edge * (0.10 * light + 0.35 * (total - 0.8) + r["wisps"] * wisp)
    a = np.where(more > 0, body + more, body * np.exp(np.minimum(more, 0) / (body + 0.02)))  # gas gets thin, but never ends in a hard line
    light = light + 1.75 * r["wisps"] * wisp * edge * (1 - whole)
    if cracked:
        gap0 = np.clip(body0 - alpha0, 0, 1)
        wx, wy = fields.make(n / 5, 2, 1)
        gap = look_up(blur(gap0, 0.8), gx + 1.1 * (x - gx) + 9 * wx, gy + 1.1 * (y - gy) + 9 * wy, False)
        gap = tear(fields, gap, 1.3) + 0.05 * np.clip(gap * 6, 0, 1) * np.tanh(torn - 0.8 * fine)
        gap = soft(step(0.02, 0.70, gap * (1.0 - 0.25 * light)), 1.6)  # soft and frayed, wisps of the edges reach into it
        a = a * (1 - 0.93 * gap)
        light = light - 0.4 * gap
    a *= step(0, 0.12, body)

    # a little crisper, the closest zoom shows every pixel four times
    light = light + r["sharp"] * np.tanh(light - soft(light, 1.4)) + 0.6 * r["sharp"] * np.tanh(light - soft(light, 3.5))
    light = np.where(light > 0, 1.4 * np.tanh(light / 1.4), r["darkest"] * np.tanh(light / r["darkest"]))
    a, rgb = finish(alpha0, rgb0, a, tint, np.exp(r["contrast"] * CALMER.get(name, 1) * light))
    if glow0 is None:
        return a, np.clip(rgb + glimmer, 0, 1)
    # ---- the same cloud while a storm flashes: denser and in the colours of the game's flash
    ga, gc = glow0
    mild = np.clip(0.2 * a + 0.8 * blur(a, 6), 0, 1)
    power = 1.0
    for _ in range(12):
        power *= np.log(ga.mean()) / np.log((mild ** power).mean())
    mild = 0.45 * mild ** power + 0.55 * look_up(ga, *along(0.75), False)
    flash = np.broadcast_to((ga[..., None] * gc).sum((0, 1)) / ga.sum(), rgb.shape)
    ga2, gc2 = finish(ga, gc, mild, flash, np.exp(0.3 * r["contrast"] * light), top=0.93)
    return a, np.clip(rgb + glimmer, 0, 1), ga2, gc2


def finish(alpha0, rgb0, a, tint, bright, top=0.7):
    """Colours the light and brings opacity, brightness and colour of the whole cloud to the game's values."""
    for _ in range(4):
        a = np.clip(a * (alpha0.mean() / a.mean()), 0, 1)
    dark, pale = np.minimum(bright, 1)[..., None], np.maximum(bright - 1, 0)[..., None]
    # shadows sink towards blue and violet, bright folds get a little paler
    rgb = tint * dark ** np.array([1.12, 1.10, 0.88], np.float32) * (1 + pale) + 0.05 * pale * tint.mean(-1, keepdims=True)
    want = (alpha0[..., None] * rgb0).sum((0, 1)) / alpha0.sum()
    for _ in range(6):
        have = (a[..., None] * rgb).sum((0, 1)) / a.sum()
        rgb = rgb * (want / have)
        most = np.maximum(rgb.max(-1, keepdims=True), 1e-6)  # all three channels together, or bright amber turns green
        rgb = rgb * np.where(most > top, top + (1 - top) * np.tanh((most - top) / (1 - top)), most) / most
    return a.astype(np.float32), rgb.astype(np.float32)


# ---------------------------------------------------------------- the sheets

def sheet(name, alpha, rgb):
    """Puts 16 clouds together. Soft edges end in an opacity of 1 of 255: the game turns the colour of fully clear pixels black."""
    _, n, margin = SHEETS[name]
    ramp = step(margin, 2 * margin, np.minimum(np.arange(n), np.arange(n)[::-1])).astype(np.float32)  # only a safety net
    a = np.rint(np.clip(alpha * ramp[:, None] * ramp, 0, 1) * 255)
    near = blur((a > 0).astype(np.float32), 2.0) > 0.02
    near[:, :margin // 2] = near[:, -margin // 2:] = near[..., :margin // 2] = near[..., -margin // 2:] = False
    a = np.where((a == 0) & near, 1, a)
    cells = np.concatenate([np.rint(np.clip(rgb, 0, 1) * 255), a[..., None]], -1).astype(np.uint8)
    cells[a == 0] = 0
    return cells


def check(name, cells):
    """Compares with the game's clouds: opacity, brightness, colour and rough outline decide where players see clouds."""
    _, n, margin = SHEETS[name]
    alpha0, rgb0 = game_cells(name)
    cells = cells.astype(np.float32) / 255
    faults = []
    for i, (a0, c0, a1, c1) in enumerate(zip(alpha0, rgb0, cells[..., 3], cells[..., :3])):
        most, least = (0.16, 0.90) if "nebula" in name and i in CRACKED else (0.07, 0.965)
        small = a1.reshape(128, n // 128, 128, n // 128).mean((1, 3))
        colours = [(a[..., None] * c).sum((0, 1)) / a.sum() for a, c in ((a0, c0), (a1, c1))]
        edge = margin // 2
        white = c1.min(-1) * a1  # gas is blue, only the glints raise all three channels
        points = (white - blur(white, 8)).max() if name == "hyperspace" else 0
        rim = max(a1[:edge].max(), a1[-edge:].max(), a1[:, :edge].max(), a1[:, -edge:].max())
        for what, off, limit in (
                ("opacity", abs(a1.mean() / a0.mean() - 1), most),
                ("brightness", abs((a1 * (c1 @ LUMA)).mean() / (a0 * (c0 @ LUMA)).mean() - 1), most),
                ("colour", np.abs(colours[0] - colours[1]).max() * 255, 7),
                ("outline", 1 - np.corrcoef(blur(a0, 4).ravel(), blur(small, 4).ravel())[0, 1], 1 - least),
                ("white points", points, 0.13),
                ("border", rim, 0)):
            if off > limit:
                faults.append(f"{name}, cloud {i}: {what} off by {off:.3f}, allowed {limit:.3f}")
    return faults


def finished(job):
    """One sheet as the bytes of a picture, and what is wrong with it."""
    name, clouds = job
    cells = sheet(name, *(np.stack(part) for part in zip(*clouds)))
    picture = np.concatenate([np.concatenate(list(cells[r:r + 4]), 1) for r in range(0, 16, 4)], 0)
    file = io.BytesIO()
    Image.fromarray(picture, "RGBA").save(file, "PNG")
    return name, file.getvalue(), check(name, cells)


def main():
    start, args, out = time.time(), sys.argv[1:], OUT
    if "--out" in args:
        k = args.index("--out")
        out = Path(args[k + 1])
        del args[k:k + 2]
    jobs = []
    for name in args or [s for s in SHEETS if s != "hyperspace_glow"]:
        alpha, rgb = game_cells(name)
        flash = zip(*game_cells("hyperspace_glow")) if name == "hyperspace" else [None] * 16
        jobs += [(name, i, *parts) for i, parts in enumerate(zip(alpha, rgb, flash))]
    clouds = {}
    with ProcessPoolExecutor(12) as pool:
        for job, parts in zip(jobs, pool.map(cloud, jobs)):
            for name, *one in zip((job[0], "hyperspace_glow"), parts[0::2], parts[1::2]):
                clouds.setdefault(name, []).append(one)
        sheets = list(pool.map(finished, clouds.items()))
    faults = [fault for *_, some in sheets for fault in some]
    if faults:
        sys.exit("Nothing saved.\n" + "\n".join(faults))
    out.mkdir(parents=True, exist_ok=True)
    for name, picture, _ in sheets:
        (out / f"svfx_{name}.png").write_bytes(picture)
    print(f"{', '.join(clouds)}: {time.time() - start:.0f} s")


if __name__ == "__main__":
    main()
