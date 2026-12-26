"""Measures how much solar flares flicker, on films of the preview at real speed, with the rules of check_flash.py (WCAG 2.3.1).
Usage: python tools/check_flicker.py [scene ...]     FLARE=file in front tests another shader
Scenes are flare: scenes with a film, without a zoom: flare:yellow:film14:ours:large:at200:seed0.9:life30. All are measured at zoom 2, the closest
the game allows, where flares flicker most. Without scenes it measures the worst ones found so far, which takes about 40 seconds.
While the campaign is sped up, the gas keeps its speed and only the life of the flare gets shorter. So halve "life" to measure that, "x2" would
speed up the gas as well."""
import os, subprocess, sys, tempfile
from concurrent.futures import ThreadPoolExecutor
import numpy as np
import check_flash as flash

SIZE, STRETCH = flash.SCREEN * 2, 75  # pictures that are measured together, 2.5 seconds
LIMIT = 0.25
WORST = {"normal speed": ("flare:yellow:film14:ours:large:at200:seed0.9:life30", "flare:blue:film10:ours:small:at130:seed0.6:life10:look0.8",
                          "flare:yellow:film10:ours:small:at30:seed0.7:life10:look0.8"),
         "sped up": ("flare:yellow:film15:ours:large:at130:seed0.6:life15", "flare:blue:film8:ours:small:at130:seed0.6:life5:look0.8")}


def measure(scene):
    """The share of the worst window with more than three flashes a second, for each stretch of the film."""
    with tempfile.TemporaryDirectory() as folder:
        out = os.path.join(folder, "f.raw")
        run = subprocess.run(["sh", "tools/preview.sh", out.replace("\\", "/"), scene + ":0.5"], cwd=flash.MOD, env=dict(os.environ, TILE=str(SIZE)),
                             capture_output=True, text=True)
        if run.returncode:
            sys.exit(run.stdout + run.stderr)
        film = np.memmap(out, np.uint8, "r").reshape(-1, SIZE, SIZE, 3)
        shares = [flash.worst_window(flash.count(iter(film[i:i + STRETCH]))[0] > 3) for i in range(0, len(film) - STRETCH + 1, STRETCH)]
        del film  # or Windows can't delete the file
    return shares


if __name__ == "__main__":
    scenes = [("", s) for s in sys.argv[1:]] or [(speed, s) for speed, some in WORST.items() for s in some]
    bad = False
    with ThreadPoolExecutor(3) as pool:
        for (speed, scene), shares in zip(scenes, pool.map(measure, [s for _, s in scenes])):
            bad |= bool(max(shares) > LIMIT)
            print(f"{speed:13}{scene:62} worst {max(shares):4.0%}, over time {' '.join(f'{s:.0%}' for s in shares)}"
                  f"{'  <-- too much' if max(shares) > LIMIT else ''}", flush=True)
    print("Too much flicker" if bad else f"All good, the limit is {LIMIT:.0%}")
    sys.exit(bad)
