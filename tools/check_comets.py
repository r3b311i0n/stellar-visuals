"""Checks comets: how many systems show one, that they keep away from coronas, never jump, and that the console command works. Build first,
takes 10 seconds. Run it after each game update too.
Usage: python tools/check_comets.py [folder of a save]     the systems of the newest save, each also with 25 other IDs
       python tools/check_comets.py scenes 6               only prints six systems of the save as scenes for tools/preview.sh
CometTest.java asks CometRenderer about each system and lets it draw for real, around stars that only pretend to be some.
How much they flicker: tools/check_flash.py with a comet: scene"""
import csv, glob, os, random, sys, tempfile
from check_missiles import run_test
from check_saves import CORE, GAME, MOD
from check_streams import stars_of

COPIES = 25


def coronas():
    """How far coronas reach from the edge of a star, as numbers for StarSystemGenerator's formula."""
    with open(os.path.join(CORE, "data/campaign/procgen/star_gen_data.csv"), encoding="utf-8") as file:
        return {row["id"]: [float(row[key]) for key in ("coronaMin", "coronaMult", "coronaVar")] for row in csv.DictReader(file) if row["coronaMin"]}


def scene(system):
    suns = [b for b in system if b[0].startswith("star_")]
    planets = [b for b in system if not b[0].startswith(("star_", "black_hole", "nebula"))]
    x, y = suns[0][2:4]
    return "comet:" + "/".join([f"{suns[0][0][5:]}-{suns[0][1]:.0f}"] + [f"{b[0]}-{b[1]:.0f}@{b[2] - x:.0f},{b[3] - y:.0f}" for b in planets]) + ":0:ours"


def console():
    """The command must be in the jar, and only the mod Console Commands may ever need it."""
    with open(os.path.join(MOD, "data", "console", "commands.csv"), encoding="utf-8") as file:
        rows = list(csv.DictReader(file))
    with open(os.path.join(MOD, "mod_info.json"), encoding="utf-8") as file:
        needed = "lw_console" in file.read()
    users = [name for name in glob.glob(os.path.join(MOD, "src", "**", "*.java"), recursive=True)
             if "CometCommand" in open(name, encoding="utf-8").read() and not name.endswith("CometCommand.java")]
    fine = [row["class"] for row in rows] == ["stellarvisuals.CometCommand"] and not needed and not users
    return fine, "Console Commands: " + ("only its own class needs it" if fine else f"WRONG: {rows}, dependency: {needed}, used by {users}")


if __name__ == "__main__":
    only = len(sys.argv) > 1 and sys.argv[1] == "scenes"
    save = os.path.join(sys.argv[1], "campaign.xml") if len(sys.argv) > 1 and not only else max(
        glob.glob(os.path.join(GAME, "saves", "save_*", "campaign.xml")), key=os.path.getmtime)
    systems = [s for s in stars_of(save, "", ids=True) if any(b[0].startswith(("star_", "black_hole")) for b in s)]
    if len(systems) < 20:
        sys.exit("Hardly any stars found, the format of saves may have changed")
    if only:
        single = [s for s in systems if [b[0][:5] for b in s].count("star_") == 1 and "star_neutron" not in [b[0] for b in s] and len(s) > 2]
        print("\n".join(scene(s) for s in single[:int(sys.argv[2]) if len(sys.argv) > 2 else 6]))
        sys.exit()
    chance, reach = random.Random(7), coronas()
    with tempfile.TemporaryDirectory() as folder:
        os.environ["SYSTEMS"] = os.path.join(folder, "systems.txt")
        with open(os.environ["SYSTEMS"], "w", encoding="utf-8") as file:
            for copy in range(COPIES + 1):
                for system in systems:
                    parts = []
                    for kind, radius, x, y, _, name in system:
                        least, mult, var = reach.get(kind, (0, 0, 0))
                        corona = max(least, radius * (mult + var * (chance.random() - 0.5))) if kind.startswith(("star_", "black_hole")) else 0
                        parts.append(f"{kind} {radius} {x} {y} {radius + corona} {name.replace(' ', '_')}{'_' + str(copy) if copy else ''}")
                    file.write(("made up" if copy else "save") + "\t" + "\t".join(parts) + "\n")
        fine, text = run_test("CometTest")
    also, more = console()
    print(text + "\n" + more)
    sys.exit(not (fine and also))
