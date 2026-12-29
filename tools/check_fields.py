"""Measures the magnetic fields against the game's own, with the preview: light across the ring, visible edge, hidden strip, seams, end of the loop.
Calm fields must not get brighter than 1.5 times the game's (the user, 2026-12-30). Storms hide fleets, so they have to reach as far as the game's
and stand out clearly, narrow ones too. The ropes around stars have less light than the game's strip, because they show a storm by their movement.
Build first. Needs about 30 seconds. Usage: python tools/check_fields.py [world ...]"""
import os, subprocess, sys, tempfile
from concurrent.futures import ThreadPoolExecutor
import numpy as np
from PIL import Image

MOD = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
T = 640
# inner and outer radius, zoom, x of the middle of the picture
WORLDS = {"rock": (60, 310, 1, 0), "air": (110, 360, 0.85, 0), "us": (150, 260, 1.2, 0), "barad": (350, 600, 0.52, 0), "star": (1406, 1806, 1, 1606)}
CALM = {"us": 1}  # FieldRing.boost, 1.5 for all others
# How much light the whole ring may have, in parts of that: calm, in a storm. The teal field is so bright that its storms need more to stand out
LIGHT = {"us": ((0.9, 1.1), (1.2, 1.6)), "star": ((0.7, 1.0), (0.7, 1.0))}
BINS = np.linspace(0, 1, 11)
faults = 0


def render(scenes):
    env = dict(os.environ, TILE=str(T), COLS="8")
    with tempfile.TemporaryDirectory() as folder:
        out = os.path.join(folder, "f.png")
        run = subprocess.run(["sh", "tools/preview.sh", out.replace("\\", "/"), *scenes], cwd=MOD, env=env, capture_output=True, text=True)
        if run.returncode:
            sys.exit(run.stdout + run.stderr)
        with Image.open(out) as picture:
            sheet = np.asarray(picture.convert("RGB")).astype(float)
    return [sheet[i // 8 * T:(i // 8 + 1) * T, i % 8 * T:(i % 8 + 1) * T] for i in range(len(scenes))]


def check(name, value, low, high):
    global faults
    good = low <= value <= high
    faults += not good
    return f"  {name} {value:.2f}{'' if good else f'  <-- should be {low} to {high}'}\n"


def world(name):
    inner, outer, zoom, middle = WORLDS[name]
    y, x = np.mgrid[0:T, 0:T]
    X, Y = (x + 0.5 - T / 2) / zoom + middle, (T / 2 - y - 0.5) / zoom
    u = (np.hypot(X, Y) - inner) / (outer - inner)
    rest = f"black:alone:{zoom}"
    times = [0, 3, 7, 11, 13, 17]
    # The largest storms of the game, all around the ring. Only their middle is measured, because their ends are soft
    toward = [0] * 6 if name == "star" else [60 * i for i in range(6)]
    full = [f"storm{d}-80-1" for d in toward]
    angle = np.degrees(np.arctan2(Y, X))
    middles = [np.abs((angle - d + 180) % 360 - 180) < 20 for d in toward]
    game = [f"field:{name}:{t}:vanilla:{rest}" for t in times]
    ours = [f"field:{name}:{t * 9}:ours:seed{(0.13 + 0.17 * i) % 1:.2f}:turn{70 * i}:{rest}" for i, t in enumerate(times)]
    scenes = game + ours + [f"{s}:{f}" for look in (game, ours) for s, f in zip(look, full)]
    scenes += [f"field:{name}:5:vanilla:hidden:{rest}", f"field:{name}:5:vanilla:hidden:{full[0]}:{rest}"]
    scenes += [f"field:{name}:{t}:ours:{rest}" for t in (0, 240, 239.93, 0.07, 100, 100.14)]
    narrow = [f"field:{name}:{t}:{look}:{rest}{storm}" for look in ("vanilla", "ours") for storm in ("", ":storm0-14-1") for t in (0, 40, 80)]
    scenes += narrow
    im = render(scenes)
    across = lambda tiles, where: np.array([np.mean([t.sum(-1)[(u >= a) & (u < b) & w].mean() for t, w in zip(tiles, where)]) for a, b in zip(BINS, BINS[1:])])
    area = lambda v: (v * (inner + (BINS[:-1] + BINS[1:]) / 2 * (outer - inner))).sum()
    text = name + "\n"
    for what, k, gain in (("calm", 0, CALM.get(name, 1.5)), ("storm", 12, 1)):
        where = middles if k else [u > 0] * 6
        a, b = across(im[k:k + 6], where) * gain, across(im[k + 6:k + 12], where)
        text += f"  {what}: game x{gain} " + " ".join(f"{v:5.1f}" for v in a) + f"\n  {what}: ours      " + " ".join(f"{v:5.1f}" for v in b) + "\n"
        text += check("light of the whole ring", area(b) / area(a), *LIGHT.get(name, ((0.9, 1.1), (0.9, 1.35)))[k > 0])
        level = 0.12 * a.max()
        edge = lambda v: np.interp(-level, -v[int(v.argmax()):], ((BINS[:-1] + BINS[1:]) / 2)[int(v.argmax()):])
        text += check("visible edge, compared with the game's", edge(b) - edge(a), -0.06, 0.06)
    text += check("hidden strip, brightest pixel", max(im[24].max(), im[25].max()), 0, 2)
    text += check("end of the loop, largest difference", np.abs(im[26] - im[27]).max(), 0, 1)
    text += check("two steps over the end of the loop, compared with others", np.abs(im[28] - im[29]).mean() / np.abs(im[30] - im[31]).mean(), 0, 2)
    small = (np.abs((angle + 180) % 360 - 180) < 4) & (u > 0.05) & (u < 0.6)
    game_calm, game_storm, calm, storm = (np.mean([t.sum(-1)[small].mean() for t in im[k:k + 3]]) for k in range(32, 44, 3))
    text += check(f"narrow storm, {storm / calm:.1f} times the calm field, the game's {game_storm / game_calm:.1f}. Compared", storm / calm / (game_storm / game_calm), 0.9, 99)
    if name == "star":  # the ring's noise begins and ends at 180 degrees. How many cells it has depends on the radius
        sizes = (1406, 1701, 2363, 5342)
        for size, tile in zip(sizes, render([f"field:star{s}:5:ours:storm180-60-1:black:left" for s in sizes])):
            steps = np.abs(np.diff(tile, axis=0)).mean(axis=(1, 2))
            text += check(f"seam on the left, inner radius {size}", steps[T // 2 - 2:T // 2 + 1].max() / np.median(steps[T // 4:-T // 4]), 0, 2)
    else:
        row = im[6][T // 2 - 3:T // 2 + 3, :int((middle - inner) * zoom + T / 2)]
        text += check("seam on the left", np.abs(np.diff(row, axis=0)).mean(axis=(1, 2)).max() / max(0.05, np.abs(np.diff(im[6][:, :row.shape[1]], axis=0)).mean()), 0, 4)
    return text


if __name__ == "__main__":
    with ThreadPoolExecutor(3) as pool:
        for text in pool.map(world, sys.argv[1:] or WORLDS):
            print(text)
    print("All good" if not faults else f"{faults} faults")
    sys.exit(faults > 0)
