"""Checks our shields. Build first, takes about 40 seconds.
Usage: python tools/check_shields.py     SHIELD=file in front tests another shader (not in the first part)
1. ShieldTest.java: ShieldRenderer with ships that only pretend to be some, and the game's own class for shields. Run it after each game update.
2. Light compared with the game's shield, for the middle, the body and the edge. Ships have to stay as easy to see.
3. Both ends of the arc: that is where a ship is protected, so our light has to end where the game's does, also while the shield opens.
4. Flicker at zoom 2, with the rules of check_flash.py (WCAG 2.3.1): high flux, and two fast guns at one place, also compared with the game."""
import glob, os, subprocess, sys, tempfile
from concurrent.futures import ThreadPoolExecutor
import numpy as np
from PIL import Image
import check_flash as flash
from check_saves import CORE, GAME, MOD, class_path

TILE = 480
RADIUS = TILE / 2.25  # of a shield without a zoom, in pixels
SHIPS = ("lasher", "eagle", "onslaught", "paragon")
LIMITS = {"middle": (0, 1.08), "body": (0.8, 1.1), "edge": (0.9, 1.4)}  # times the game's light
BANDS = {"middle": (0.3, 0.6), "body": (0.6, 0.93), "edge": (0.93, 1.03)}
OPENINGS = ("open0.2", "open0.5", "open1", "opens@1", "opens@2")
OFF_BY = 1.5  # degrees
FLICKER = 0.25
FILMS = ("shield:eagle:film3:ours:flux0.95", "shield:lasher:film3:ours:flux0.95", "shield:eagle:film3:ours:flux0.95:rapid", "shield:lasher:film3:ours:flux0.95:rapid",
         "shield:eagle:film3:vanilla:rapid")


def run_test():
    java = os.path.join(GAME, "jre", "bin")
    with tempfile.TemporaryDirectory() as folder:
        jars = os.pathsep.join([*class_path(), os.path.join(CORE, "fs.sound_obf.jar")])  # the class for shields names one of its classes
        run = subprocess.run([os.path.join(java, "javac"), "-nowarn", "-encoding", "UTF-8", "-cp", jars, "-d", folder, os.path.join(MOD, "tools", "ShieldTest.java")],
                             capture_output=True, text=True)
        if run.returncode:
            sys.exit(run.stdout + run.stderr)
        run = subprocess.run([os.path.join(java, "java"), "-Xmx512m", "-Dcom.fs.starfarer.settings.paths.logs=" + folder, "-XX:+UnlockDiagnosticVMOptions",
                              "-XX:-BytecodeVerificationRemote", "-Djava.library.path=" + os.path.join(CORE, "native", "windows"), "-cp", os.pathsep.join([folder, jars]),
                              "stellarvisuals.ShieldTest", os.path.join(MOD, "jars", "StellarVisuals.jar"), MOD], cwd=folder, capture_output=True, text=True, errors="replace")
    lines = [line[2:] for line in run.stdout.splitlines() if line.startswith("> ")]  # all others are the log
    if run.returncode or not lines or not lines[-1].endswith(" 0 wrong"):
        return False, "\n".join(lines or [run.stdout[-3000:] + run.stderr[-3000:]])
    return True, "ShieldTest: " + lines[-1]


def pictures(*scenes):
    with tempfile.TemporaryDirectory() as folder:
        out = os.path.join(folder, "p.raw")
        flash.preview(TILE, out, *scenes)
        return np.fromfile(out, np.uint8).reshape(-1, TILE, TILE, 3)[:, ::-1].sum(-1).astype(float)  # the lowest row comes first


Y, X = np.mgrid[0:TILE, 0:TILE] - (TILE - 1) / 2
AWAY, ANGLE = np.hypot(X, Y) / RADIUS, np.degrees(np.arctan2(X, -Y))  # from the bow, to the right


def light():
    """Averaged over several moments, because the edge moves."""
    fine, lines = True, []
    moments = (0, 0.35, 0.7, 1.05)
    films = pictures(*(f"shield:{ship}:{t}:{look}:bare:black" for ship in SHIPS for look in ("vanilla", "ours") for t in moments))
    for ship, (game, ours) in zip(SHIPS, films.reshape(len(SHIPS), 2, len(moments), TILE, TILE).mean(2)):
        parts = []
        for name, (low, high) in BANDS.items():
            ring = (AWAY >= low) & (AWAY < high) & (np.abs(ANGLE) < 60)
            share, (least, most) = ours[ring].mean() / game[ring].mean(), LIMITS[name]
            wrong = not least <= share <= most
            fine &= not wrong
            parts.append(f"{name} {share:.2f}{'  <-- wrong' if wrong else ''}")
        lines.append(f"Light of the {ship}'s shield, times the game's: {', '.join(parts)}")
    return fine, "\n".join(lines)


def end(picture):
    """The angle where the light of the edge has fallen to a tenth of what it is further in, on the right side."""
    ring = (AWAY > 0.93) & (AWAY < 1.03) & (ANGLE >= 0)
    steps = np.arange(0, 180.5, 0.5)
    which = np.digitize(ANGLE[ring], steps) - 1
    profile = np.bincount(which, picture[ring], len(steps)) / np.maximum(1, np.bincount(which, minlength=len(steps)))
    level = np.median(profile[profile > 0.5 * profile[4:].max()])
    return steps[np.nonzero(profile > 0.1 * level)[0].max()]


def ends():
    fine, lines = True, []
    ships = [ship for ship in SHIPS if ship != "paragon"]  # its shield has no ends when it is open
    for ship in ships:
        scenes = [f"shield:{ship}:{option.split('@')[1] if '@' in option else 0}:{look}:{option.split('@')[0]}:bare:black" for option in OPENINGS for look in ("vanilla", "ours")]
        found = np.array([end(p) for p in pictures(*scenes)]).reshape(-1, 2)
        off = found[:, 1] - found[:, 0]
        fine &= bool((np.abs(off) <= OFF_BY).all())
        lines.append(f"Ends of the {ship}'s shield: " + ", ".join(f"{game:.1f} -> {ours:.1f} degrees{'  <-- wrong' if abs(o) > OFF_BY else ''}" for (game, ours), o in zip(found, off)))
    return fine, "\n".join(lines)


def flicker(scene):
    size = flash.SCREEN * 2
    with tempfile.TemporaryDirectory() as folder:
        out = os.path.join(folder, "f.raw")
        flash.preview(size, out, scene + ":0.5")
        film = np.memmap(out, np.uint8, "r").reshape(-1, size, size, 3)
        most, _ = flash.count(iter(film))
        del film  # or Windows can't delete the file
    worst, some = flash.worst_window(most > 3), flash.worst_window(most > 2)
    wrong = worst > FLICKER and "ours" in scene
    return not wrong, f"{scene:45} more than 3 flashes a second on {worst:4.0%} of the worst window, 3 on {some:4.0%}{'  <-- too much' if wrong else ''}"


if __name__ == "__main__":
    good = True
    with ThreadPoolExecutor(6) as pool:
        for done in [pool.submit(run_test), pool.submit(light), pool.submit(ends), *(pool.submit(flicker, film) for film in FILMS)]:
            fine, text = done.result()
            good &= fine
            print(text, flush=True)
    print("All good" if good else "WRONG")
    sys.exit(not good)
