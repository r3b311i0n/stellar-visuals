"""Measures the magnetic fields against the game's own, with the preview: light across the ring, visible edge, hidden strip, seams, end of the loop.
Build first. Needs about 15 seconds. Usage: python tools/check_fields.py [world ...]"""
import os, subprocess, sys, tempfile
from concurrent.futures import ThreadPoolExecutor
import numpy as np
from PIL import Image

MOD = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
T = 640
# inner and outer radius, zoom, x of the middle of the picture
WORLDS = {"rock": (60, 310, 1, 0), "air": (110, 360, 0.85, 0), "us": (150, 260, 1.2, 0), "barad": (350, 600, 0.52, 0), "star": (1406, 1806, 1, 1606)}
CALM = {"us": 1}  # FieldRing.boost, 1.5 for all others
BINS = np.linspace(0, 1, 11)
faults = 0


def render(scenes):
    out = os.path.join(tempfile.mkdtemp(), "f.png")
    env = dict(os.environ, TILE=str(T), COLS="8")
    run = subprocess.run(["sh", "tools/preview.sh", out.replace("\\", "/"), *scenes], cwd=MOD, env=env, capture_output=True, text=True)
    if run.returncode:
        sys.exit(run.stdout + run.stderr)
    sheet = np.asarray(Image.open(out).convert("RGB")).astype(float)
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
    full = "storm0-359.9-1"
    game = [f"field:{name}:{t}:vanilla:{rest}" for t in times]
    ours = [f"field:{name}:{t * 9}:ours:seed{(0.13 + 0.17 * i) % 1:.2f}:turn{70 * i}:{rest}" for i, t in enumerate(times)]
    scenes = game + ours + [s + ":" + full for s in game + ours]
    scenes += [f"field:{name}:5:vanilla:hidden:{rest}", f"field:{name}:5:vanilla:hidden:{full}:{rest}"]
    scenes += [f"field:{name}:{t}:ours:{rest}" for t in (0, 240, 239.93, 0.07)]
    im = render(scenes)
    across = lambda tiles: np.array([np.mean([t.sum(-1)[(u >= a) & (u < b)].mean() for t in tiles]) for a, b in zip(BINS, BINS[1:])])
    area = lambda v: (v * (inner + (BINS[:-1] + BINS[1:]) / 2 * (outer - inner))).sum()
    text = name + "\n"
    for what, k, gain in (("calm", 0, CALM.get(name, 1.5)), ("storm", 12, 1)):
        a, b = across(im[k:k + 6]) * gain, across(im[k + 6:k + 12])
        text += f"  {what}: game x{gain} " + " ".join(f"{v:5.1f}" for v in a) + f"\n  {what}: ours      " + " ".join(f"{v:5.1f}" for v in b) + "\n"
        text += check("light of the whole ring", area(b) / area(a), 0.9, 1.1)
        level = 0.12 * a.max()
        edge = lambda v: np.interp(-level, -v[int(v.argmax()):], ((BINS[:-1] + BINS[1:]) / 2)[int(v.argmax()):])
        text += check("visible edge, compared with the game's", edge(b) - edge(a), -0.06, 0.06)
    text += check("hidden strip, brightest pixel", max(im[24].max(), im[25].max()), 0, 2)
    text += check("end of the loop, largest difference", np.abs(im[26] - im[27]).max(), 0, 1)
    text += check("two steps over the end of the loop", np.abs(im[28] - im[29]).max(), 0, 6)
    if name != "star":  # the ring's noise begins and ends at 180 degrees
        row = im[6][T // 2 - 3:T // 2 + 3, :int((middle - inner) * zoom + T / 2)]
        text += check("seam on the left", np.abs(np.diff(row, axis=0)).mean(axis=(1, 2)).max() / max(0.05, np.abs(np.diff(im[6][:, :row.shape[1]], axis=0)).mean()), 0, 4)
    return text


if __name__ == "__main__":
    with ThreadPoolExecutor(3) as pool:
        for text in pool.map(world, sys.argv[1:] or WORLDS):
            print(text)
    print("All good" if not faults else f"{faults} faults")
    sys.exit(faults > 0)
