"""Measures how much light hits of guns give, compared with the game without our mod, on pictures of the preview. Build first, takes 20 seconds.
Usage: python tools/check_light.py [size of the old hit glow ...]     (default: the one in LunaSettings.csv, and 1)
Run it after changing HitGlow, its setting or the look of hits. Only the light that a hit adds is counted, not the ship or the shield.
    centre = the brightest moment within 16 units of the hit, where the player looks
    all    = the light of the whole hit, everywhere and until it is over (2 s, glowing metal lasts longer)"""
import os, re, subprocess, sys, tempfile
from concurrent.futures import ThreadPoolExecutor
import numpy as np
from check_flash import luminance

MOD = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
GUNS = ["vulcan", "lightmg", "lightneedler", "arbalest", "heavymauler", "hellbore", "gauss", "irpulse", "heavyblaster", "plasma"]
SURFACES = ["armour", "hull", "shield"]
TIMES = [0.02, 0.05, 0.1, 0.15, 0.2, 0.3, 0.4, 0.55, 0.7, 0.9, 1.2, 1.6, 2.0]
SIZE, ZOOM = 512, 0.8


def pictures(look, glow, scenes):
    """The light of each picture: scenes x times x height x width would be too large, so one scene at a time."""
    with tempfile.TemporaryDirectory() as folder:
        out = os.path.join(folder, "f.raw").replace("\\", "/")
        args = [f"hit:{surface}:{gun}:{time}:{look}:{ZOOM}" for surface, gun in scenes for time in TIMES]
        run = subprocess.run(["sh", "tools/preview.sh", out, *args], cwd=MOD, env=dict(os.environ, TILE=str(SIZE), GLOW=str(glow)), capture_output=True, text=True)
        if run.returncode:
            sys.exit(run.stdout + run.stderr)
        with open(out, "rb") as file:
            for _ in scenes:
                yield [luminance(np.frombuffer(file.read(SIZE * SIZE * 3), np.uint8).reshape(SIZE, SIZE, 3)) for _ in TIMES]


def measure(job):
    look, glow, scenes, empty = job
    found = {}
    yy, xx = np.mgrid[:SIZE, :SIZE]
    for scene, tiles in zip(scenes, pictures(look, glow, scenes)):
        # Where the hit is, see GL11.glTranslatef in Weapons.hit and shield
        x = SIZE / 2 + ZOOM * (30 if scene[0] == "shield" else -20)
        near = np.hypot(xx - x, yy - SIZE / 2) < 16 * ZOOM
        added = [np.maximum(0, tile - none) for tile, none in zip(tiles, empty[scene[0] == "shield"])]
        found[scene] = max(a[near].mean() for a in added), np.trapz([a.sum() for a in added], TIMES)
    return found


if __name__ == "__main__":
    with open(os.path.join(MOD, "data/config/LunaSettings.csv"), encoding="utf8") as file:
        ours = float(re.search(r"svfx_hitGlowSize,[^,]*,Double,([0-9.]+)", file.read()).group(1))
    glows = [float(a) for a in sys.argv[1:]] or [ours, 1.0]
    empty = list(pictures("none", 1, [("armour", "vulcan"), ("shield", "vulcan")]))
    looks = [("vanilla", 1.0)] + [("ours", glow) for glow in glows]
    halves = [[(surface, gun) for surface in SURFACES for gun in GUNS[i::2]] for i in range(2)]
    with ThreadPoolExecutor(6) as pool:
        results = list(pool.map(measure, [(*look, half, empty) for look in looks for half in halves]))
    game, *others = [{**results[2 * i], **results[2 * i + 1]} for i in range(len(looks))]
    print("Light compared with the game without our mod, centre / all")
    print(f"{'':22}" + "".join(f"{'glow ' + format(glow, 'g'):>16}" for glow in glows))
    for surface in SURFACES:
        shares = np.array([[[o[surface, gun][k] / game[surface, gun][k] for k in (0, 1)] for o in others] for gun in GUNS])
        for gun, row in zip(GUNS, shares):
            print(f"{surface + ' ' + gun:22}" + "".join(f"{f'{c:.0%} / {a:.0%}':>16}" for c, a in row))
        print(f"{surface + ', middle':22}" + "".join(f"{f'{c:.0%} / {a:.0%}':>16}" for c, a in np.median(shares, 0)) + "\n")
