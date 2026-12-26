"""Measures coronas and solar flares against the game's own, with the preview. A flare damages fleets in its whole arc from the first moment on, so our
light has to fill all that the game's fills on average, and be at least as bright, while the flare rises and while it goes away again.
Build first. Usage: python tools/check_flares.py [star ...]     FLARE=file tests another shader
The game's own light never changes, so it is only measured the first time and then kept in build/. Delete that file after a game update."""
import os, subprocess, sys, tempfile
from concurrent.futures import ThreadPoolExecutor
import numpy as np

MOD = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
T = 520
STARS = {"yellow": (850, 850, (255, 196, 96)), "askonia": (1000, 1500, (255, 72, 36)), "dwarf": (550, 550, (255, 72, 36)), "blue": (1350, 1500, (120, 180, 255)), "white": (550, 550, (225, 236, 255))}
FLARES = {"small": (15, 1.025, 75), "large": (45, 1.25, 350), "largest": (60, 1.5, 500)}
TIMES = [i * 20 / 12 for i in range(12)]  # one pulse of the game's strip
faults = 0


def render(scenes):
    """The brightness of each picture, red, green and blue together."""
    if len(scenes) > 300:  # Windows allows no longer command
        return np.concatenate([render(scenes[:300]), render(scenes[300:])])
    out = os.path.join(tempfile.mkdtemp(), "f.raw")
    run = subprocess.run(["sh", "tools/preview.sh", out.replace("\\", "/"), *scenes], cwd=MOD, env=dict(os.environ, TILE=str(T)), capture_output=True, text=True)
    if run.returncode:
        sys.exit(run.stdout + run.stderr)
    light = np.fromfile(out, np.uint8).reshape(len(scenes), T, T, 3)[:, ::-1].sum(-1, dtype=np.uint16)
    os.remove(out)
    return light


def by_game(name, scenes):
    """Average of so many pictures at a time, by the game's own class. Kept, because it never changes."""
    kept = os.path.join(MOD, "build", f"flares_{name}_{T}.npz")
    if os.path.exists(kept):
        with np.load(kept) as file:
            if list(file["scenes"]) == scenes:
                return file["light"]
    light = render(scenes).reshape(-1, len(TIMES), T, T).mean(1, dtype=np.float32)
    np.savez_compressed(kept, scenes=scenes, light=light)
    return light


def check(name, value, low, high):
    global faults
    good = low <= value <= high
    faults += not good
    return f"  {name} {value:.2f}{'' if good else f'  <-- should be {low} to {high}'}\n"


def star(name):
    radius, size, tint = STARS[name]
    inner, end, full = radius + 50, radius + size, sum(tint)
    far = max(inner + (end - inner) * m + f for a, m, f in FLARES.values())
    zoom = T / 2 / (1.03 * far)
    y, x = np.mgrid[0:T, 0:T]
    X, Y = (x + 0.5 - T / 2) / zoom, (T / 2 - y - 0.5) / zoom
    r, angle = np.hypot(X, Y), np.degrees(np.arctan2(Y, X))
    rest = f"black:look0:{zoom:.4f}"
    text = f"{name}\n"

    # Everything in one go, starting the preview takes seconds
    cases = [("calm", 0, 0)] + [(kind, d, s) for kind in FLARES for s in (1, 0.3, 0.05) for d in ([30, 110, 200, 290] if kind == "small" else [30, 200])]
    scene = lambda look, kind, d, s, i, t: f"flare:{name}:{t:.2f}:{look}:{kind}:at{d}:s{s}:seed{(0.13 + 0.17 * i) % 1:.2f}:{rest}"
    game = by_game(name, [scene("vanilla", *case, i, t) for case in cases for i, t in enumerate(TIMES)])
    fading = [k for k, case in enumerate(cases) if 0 < case[2] < 1]  # these look different when the flare goes away. Not in the game
    all_ours = render([scene("ours", *cases[k], i, t * 7) + way for way, some in (("", range(len(cases))), (":falling", fading)) for k in some
                       for i, t in enumerate(TIMES)]).reshape(-1, len(TIMES), T, T)
    ours, brightest = all_ours.mean(1, dtype=np.float32), all_ours.max(1)

    # The calm corona
    ring = (r > radius) & (r < far)
    text += check("calm: light, compared with the game's", ours[0][ring].sum() / game[0][ring].sum(), 0.9, 1.25)
    edges = np.linspace(radius, end, 9)
    share = [ours[0][(r >= a) & (r < b)].mean() / max(game[0][(r >= a) & (r < b)].mean(), 0.5) for a, b in zip(edges[1:], edges[2:])]
    text += "  calm: ours / game's from the star outwards " + " ".join(f"{s:.2f}" for s in share) + "\n"
    text += check("calm: light beyond the zone that damages", brightest[0][(r > radius + 1.15 * size)].max(), 0, 1)

    for kind, (arc, longer, flat) in FLARES.items():
        reach = max(end, min(inner + (end - inner) * longer + flat, 0.75 * (end + 1000)))  # FlareRing.shown
        v = (r - radius) / (reach - radius)
        for strength, falling in ((1, False), (0.3, False), (0.05, False), (0.3, True), (0.05, True)):
            which = [k for k, case in enumerate(cases) if case[0] == kind and case[2] == strength]
            mine = [len(cases) + fading.index(k) if falling else k for k in which]
            sides = [((angle - cases[k][1] + 180) % 360 - 180) / (arc / 2) for k in which]
            across = lambda light, some, a, b: np.mean([light[k][(v >= a) & (v < b) & (np.abs(side) < 0.7)].mean() for k, side in zip(some, sides)])
            steps = [(k / 20, (k + 1) / 20) for k in range(1, 19)]
            ratios = [across(ours, mine, a, b) / max(across(game, which, a, b), 1) for a, b in steps]
            label = f"{kind}, strength {strength}{' and falling' if falling else ''}: "
            text += "  " + label + "ours / game's from the star outwards " + " ".join(f"{q:.2f}" for q in ratios) + "\n"
            text += check(label + "the weakest of these", min(ratios[:-2]), 0.95, 99)
            text += check(label + "the last tenth", min(ratios[-2:]), 0.4, 99)  # our gas ends there, the end of the game's strip swings out and in
            # Every part of the zone, averaged over time and patterns. The outermost 4% may fade. A natural outline doesn't fill the edge evenly, but
            # bright gas has to come by there now and then
            inside, edge, visits = [], [], []
            for a in np.linspace(0.02, 0.86, 8):
                for lane in np.linspace(-0.96, 0.72, 8):
                    masks = [(k, (v >= a) & (v < a + 0.10) & (side >= lane) & (side < lane + 0.24)) for k, side in zip(mine, sides)]
                    light = 100 * np.mean([ours[k][mask].mean() for k, mask in masks]) / full
                    if a < 0.7 and abs(lane + 0.12) < 0.7:
                        inside.append(light)
                    else:
                        edge.append(light)
                        visits.append(100 * max(all_ours[k][:, mask].mean(1).max() for k, mask in masks) / full)
            text += check(label + "darkest part of the zone, in % of its colour", min(inside), {1: 9, 0.3: 3.5, 0.05: 1.6}[strength], 99)
            text += check(label + "darkest part of its edge", min(edge), {1: 3, 0.3: 1.2, 0.05: 0.5}[strength], 99)
            text += check(label + "brightest moment of the darkest part of its edge", min(visits), {1: 7, 0.3: 2.8, 0.05: 1.2}[strength], 99)
            outside = [brightest[k][((v > 1.01) | (np.abs(side) > 1 + 1.2 / (arc / 2))) & (r > radius + 1.15 * size)].max() for k, side in zip(mine, sides)]
            text += check(label + "light outside the zone", max(outside), 0, 1)
            if strength == 1:
                hot = np.mean([(all_ours[k][:, (v > 0.03) & (v < 1) & (np.abs(side) < 1)] >= 0.985 * full).mean() for k, side in zip(mine, sides)])
                text += check(label + "flat areas at full brightness, in %", 100 * hot, 0, 12)

    # Planets
    distance, size_of = radius + 0.75 * size, 120
    shaded = render([f"flare:{name}:5:ours:large:at30:planet-30-{distance:.0f}-{size_of}:{rest}", f"flare:{name}:5:ours:large:at30:{rest}"]).astype(float)
    near = np.abs((angle - 30 + 180) % 360 - 180) < 1.5
    text += check("light behind a planet", shaded[0][near & (r > distance)].max(), 0, 1)
    before = near & (r > radius) & (r < distance - size_of - 100)
    text += check("light in front of a planet, compared with none", shaded[0][before].mean() / shaded[1][before].mean(), 0.93, 1.07)

    # The animation begins again after 11560 seconds, twice StarShader.TIME_PERIOD
    kinds = ("small", "large:s0.15", "large", "largest")
    loop = render([f"flare:{name}:{t}:ours:{kind}:at180:{rest}" for kind in kinds for t in (11559.95, 0.05, 5, 5.1)]
                  + [f"flare:{name}:5:vanilla:hidden:{rest}"]).astype(float)
    for i, kind in enumerate(kinds):
        before, after, *others = loop[4 * i:4 * i + 4]
        text += check(f"{kind}: a step over the end of the loop, compared with others",
                      np.abs(before - after).mean() / np.abs(others[0] - others[1]).mean(), 0.5, 2)
    text += check("the game's strip while it is hidden, brightest pixel", loop[-1].max(), 0, 2)
    return text


if __name__ == "__main__":
    with ThreadPoolExecutor(2) as pool:
        for text in pool.map(star, sys.argv[1:] or STARS):
            print(text)
    print("All good" if not faults else f"{faults} faults")
    sys.exit(faults > 0)
