"""Measures how much effects flash, on finished pictures of the preview. Build first. Takes about 20 seconds per scene.
Usage: python tools/check_flash.py beam:guardian:ours:target beam:many:ours     (beam weapons, as in beam: scenes)
       python tools/check_flash.py jump:transverse:ours:huge:from4 jump:screen:ours:huge:from1.5     (jumps, as in jump: scenes)
       python tools/check_flash.py hole:purple:ours:flies40@1.5 hole:purple:straight:flies40@1.5     (the sky behind black holes, as in hole: scenes)
       python tools/check_flash.py pulsar:200:ours     (neutron stars of radius 200, as in pulsar: scenes)
       python tools/check_flash.py field:star:ours:storm0-30-1 field:air:ours:storm     (magnetic fields, as in field: scenes)
       python tools/check_flash.py gas:blue_giant-1188+black_hole-170@3170:ours     (gas between close stars, as in gas: scenes)
       python tools/check_flash.py orbit:duzahk1:ours:nomark orbit:yav:ours:nomark orbit:yod2b:ours:nomark     (ion storms, as in orbit: scenes)
       python tools/check_flash.py comet:yellow-827/US_jungle-140@3507,-3174:ours:head     (comets, as in comet: scenes)
       python tools/check_flash.py shade:orange-650@-6825,-1556/gas_giant-350@0,0/barren-60@616,67,16/rings=ice3@850:ours:look400,0     (shadows, as in shade: scenes)

A flash is a pair of changes of at least a tenth of the brightest white, up and down, where the darker side is below 0.8 (WCAG 2.3.1).
More than three within a second on more than a quarter of any window of 341x256 at 1024x768 is too much.
Each scene is measured at zoom 1 and at 2, the closest the game allows, with six different seeds. The window may lie
anywhere in the picture. STRENGTH=1.5 in front measures the player's setting."""
import os, subprocess, sys, tempfile
from collections import deque
from concurrent.futures import ThreadPoolExecutor
import numpy as np

MOD = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SCREEN, FPS = 270, 30  # a quarter of the screen's size, which only blurs single pixels


def preview(size, out, *scenes):
    run = subprocess.run(["sh", "tools/preview.sh", out.replace("\\", "/"), *scenes], cwd=MOD, env=dict(os.environ, TILE=str(size)),
                         capture_output=True, text=True)
    if run.returncode:
        sys.exit(run.stdout + run.stderr)
    return run.stdout


def films(scene, zoom, seeds):
    """One film for each seed, all from one run, because starting Java takes long. Yields the pictures of each."""
    kind, what, look, *options = scene
    size, seconds = SCREEN * zoom, 3
    if kind == "field":  # its pattern comes from the seed, 0 to 1
        seeds = [f"0.{seed}5" for seed in seeds]
    if kind == "hole":
        options.append("size0.25")  # the sky doesn't follow the zoom
    with tempfile.TemporaryDirectory() as folder:
        out = os.path.join(folder, "f.raw")
        preview(size, out, *(":".join([f"{kind}:{what}:film{seconds}:{look}", *options, f"seed{seed}", str(zoom / 4)]) for seed in seeds))
        with open(out, "rb") as file:
            for _ in seeds:
                yield (np.frombuffer(file.read(size * size * 3), np.uint8).reshape(size, size, 3) for _ in range(seconds * FPS))


VALUES = np.arange(256) / 255
LINEAR = np.where(VALUES <= 0.04045, VALUES / 12.92, ((VALUES + 0.055) / 1.055) ** 2.4)
RED, GREEN, BLUE = (np.float32(LINEAR * share) for share in (0.2126, 0.7152, 0.0722))


def luminance(tile):
    return RED[tile[..., 0]] + GREEN[tile[..., 1]] + BLUE[tile[..., 2]]


def count(tiles):
    """Largest number of flashes within one second, for every pixel, and the largest white share of the screen in the middle.
    A change counts once it is a tenth away from the last extreme."""
    extreme = None
    white, latest = 0.0, deque()
    for tile in tiles:
        edge = (len(tile) - SCREEN) // 2
        middle = tile[edge:edge + SCREEN, edge:edge + SCREEN] if edge > 0 else tile
        white = max(white, (middle.min(-1) > 235).mean())
        now = luminance(tile)
        if extreme is None:
            extreme, way = now, np.zeros(now.shape, np.int8)
            turns, most = np.zeros(now.shape, np.int8), np.zeros(now.shape, np.int8)
            continue
        change = now - extreme
        sign = (change > 0).astype(np.int8) - (change < 0)
        turned = (np.abs(change) >= 0.1) & (np.minimum(extreme, now) < 0.8) & (sign != way)
        way = np.where(turned, sign, way)
        further = (way != 0) & (sign == way)
        extreme = np.where(turned | further, now, extreme)
        latest.append(turned)
        turns += turned
        if len(latest) > FPS:
            turns -= latest.popleft()
        np.maximum(most, turns, out=most)
    return most // 2, white


def worst_window(mask):
    h, w = round(SCREEN * 256 / 768), round(SCREEN * 341 / 768)
    s = np.pad(np.cumsum(np.cumsum(mask.astype(np.int64), 0), 1), ((1, 0), (1, 0)))
    return ((s[h:, w:] - s[:-h, w:] - s[h:, :-w] + s[:-h, :-w]) / (h * w)).max()


def measure(job):
    scene, zoom, seeds = job
    found = []
    for film in films(scene, zoom, seeds):
        most, white = count(film)
        found.append((worst_window(most > 3), worst_window(most > 2), white))
    return np.max(found, 0)


if __name__ == "__main__":
    scenes = [tuple(a.split(":")) for a in sys.argv[1:]] or sys.exit(__doc__)
    jobs = [(s, zoom, seeds) for s in scenes for zoom in (1, 2) for seeds in ((0, 1, 2), (3, 4, 5))]
    bad = False
    with ThreadPoolExecutor(6) as pool:
        results = list(pool.map(measure, jobs))
    for scene, zoom in [(s, zoom) for s in scenes for zoom in (1, 2)]:
        many, three, white = np.max([r for r, job in zip(results, jobs) if job[0] == scene and job[1] == zoom], 0)
        bad |= bool(many > 0.25)
        print(f"{':'.join(scene):36} zoom {zoom}: more than 3 flashes a second on {many:4.0%} of the worst window, 3 on {three:4.0%}, "
              f"at most {white:4.0%} of the screen white{'  <-- too much' if many > 0.25 else ''}")
    sys.exit(bad)
