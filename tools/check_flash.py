"""Measures how much exploding ships flash, on finished pictures of the preview. Build first. Takes about 20 seconds per scene.
Usage: python tools/check_flash.py onslaught:ours onslaught:today lasher:ours ...     (hull:look[:option...], as in boom: scenes)

A flash is a pair of changes of at least a tenth of the brightest white, up and down, where the darker side is below 0.8 (WCAG 2.3.1).
More than three within a second on more than a quarter of any window of 341x256 at 1024x768 is too much.
Each scene is measured as a screen of 1080 lines at zoom 1 and zoomed in to 2, with six different explosions. At zoom 2 the area is
larger than the screen, because ships don't always explode in the middle of it. Ships named whole/... burn much longer than others, so they
are measured for 8 seconds instead of 2 (a minute and a half per scene)."""
import os, subprocess, sys, tempfile
from concurrent.futures import ThreadPoolExecutor
import numpy as np
from PIL import Image

MOD = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SCREEN, FPS, COLS = 270, 30, 10  # a quarter of the screen's size, which only blurs single pixels


def frames(hull, look, options, zoom, seeds, seconds=2):
    """One film for each seed, all from one run, because starting Java takes long."""
    T = SCREEN * zoom
    out = os.path.join(tempfile.mkdtemp(), "f.png")
    scenes = [":".join([f"boom:{hull}:film{seconds}:{look}", *options, f"seed{seed}", str(zoom / 4)]) for seed in seeds]
    run = subprocess.run(["sh", "tools/preview.sh", out.replace("\\", "/"), *scenes], cwd=MOD, env=dict(os.environ, TILE=str(T), COLS=str(COLS)),
                         capture_output=True, text=True)
    if run.returncode:
        sys.exit(run.stdout + run.stderr)
    sheet = np.asarray(Image.open(out).convert("RGB"))
    os.remove(out)
    tiles = [sheet[i // COLS * T:(i // COLS + 1) * T, i % COLS * T:(i % COLS + 1) * T] for i in range(len(seeds) * seconds * FPS)]
    return [tiles[i:i + seconds * FPS] for i in range(0, len(tiles), seconds * FPS)]


def lasts(hull):
    return 8 if hull.startswith("whole/") else 2


def luminance(tile):
    c = tile.astype(np.float32) / 255
    c = np.where(c <= 0.04045, c / 12.92, ((c + 0.055) / 1.055) ** 2.4)
    return c @ np.array([0.2126, 0.7152, 0.0722], np.float32)


def count(light):
    """Largest number of flashes within one second, for every pixel. A change counts once it is a tenth away from the last extreme."""
    extreme, way, turns = light[0].copy(), np.zeros(light[0].shape, np.int8), []
    for now in light[1:]:
        darker = np.minimum(extreme, now)
        turned = (np.abs(now - extreme) >= 0.1) & (darker < 0.8) & (np.sign(now - extreme) != way)
        turns.append(turned)
        way = np.where(turned, np.sign(now - extreme), way).astype(np.int8)
        further = (way != 0) & (np.sign(now - extreme) == way)
        extreme = np.where(turned | further, now, extreme)
    turns = np.cumsum(np.array(turns, np.int16), 0)
    turns = np.concatenate([np.zeros_like(turns[:1]), turns])
    second = min(FPS, len(turns) - 1)
    return np.max([turns[i + second] - turns[i] for i in range(len(turns) - second)], 0) // 2


def worst_window(mask):
    h, w = round(SCREEN * 256 / 768), round(SCREEN * 341 / 768)
    s = np.pad(np.cumsum(np.cumsum(mask.astype(np.int64), 0), 1), ((1, 0), (1, 0)))
    return ((s[h:, w:] - s[:-h, w:] - s[h:, :-w] + s[:-h, :-w]) / (h * w)).max()


def measure(job):
    (hull, look, *options), zoom, seeds = job
    edge, found = SCREEN * (zoom - 1) // 2, []
    for tiles in frames(hull, look, options, zoom, seeds, lasts(hull)):
        most = count([luminance(t) for t in tiles])
        found.append((worst_window(most > 3), worst_window(most > 2), max((t[edge:edge + SCREEN, edge:edge + SCREEN].min(-1) > 235).mean() for t in tiles)))
    return np.max(found, 0)


def parts(hull):
    """The six explosions in portions, all at once need too much memory."""
    return [[seed] for seed in range(6)] if lasts(hull) > 2 else [range(3), range(3, 6)]


if __name__ == "__main__":
    scenes = [a.split(":") for a in sys.argv[1:]] or [["onslaught", "ours"]]
    jobs = [(s, zoom, seeds) for s in scenes for zoom in (1, 2) for seeds in parts(s[0])]
    bad = False
    with ThreadPoolExecutor(4 if any(lasts(s[0]) > 2 for s in scenes) else 6) as pool:
        results = list(pool.map(measure, jobs))
    for scene, zoom in [(s, zoom) for s in scenes for zoom in (1, 2)]:
        many, three, white = np.max([r for r, job in zip(results, jobs) if job[0] is scene and job[1] == zoom], 0)
        bad |= bool(many > 0.25)
        print(f"{':'.join(scene):28} zoom {zoom}: more than 3 flashes a second on {many:4.0%} of the worst window, 3 on {three:4.0%}, "
              f"at most {white:4.0%} of the screen white{'  <-- too much' if many > 0.25 else ''}")
    sys.exit(bad)
