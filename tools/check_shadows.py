"""Checks shadows of planets and moons: their length and direction, that shader and Java agree, and that nothing else changes. Build first, takes
10 seconds. Run it after each game update too.
Usage: python tools/check_shadows.py [folder of a save]     the families of the newest save, each also with other places for its moons
       python tools/check_shadows.py scenes 6     prints six families of the newest save as scenes for tools/preview.sh: planets with rings, and
                                                  moons that are in the shadow of their planet at that moment
ShadowTest.java asks Shadow about each family, and lets ShadowRenderer draw for real on the game's own rings.
How much they flicker: tools/check_flash.py with a shade: scene"""
import collections, glob, json, math, os, re, sys, tempfile
from java_tests import run_test
from check_saves import GAME, MOD
from check_streams import entities

LIGHTS = ("star_", "black_hole")
# One of the worlds is as far from its planet as the star and stands right beside the middle of the star. A mod made such a family (found on 2027-01-01)
FAR_COMPANION = "sun -2486 -7604 400\tworld 0 0 290\tworld 346 181 30\tworld -2296 -7666 80"


def families(save):
    """Every planet that orbits a star or the middle of a system, with all that orbits it. Places are relative to that planet."""
    found = entities(save, ("Plnt", "RingBand"))
    planets, rings, suns = {}, collections.defaultdict(list), collections.defaultdict(list)
    for number, e in found.items():
        if e["kind"] == "Plnt" and "text type" in e and "text loc" in e:
            x, y = map(float, e["text loc"].split("|"))
            name = re.search(r'"f0":"([^"]+)"', e.get("text j0", ""))
            orbit = e["orbit"] if isinstance(e.get("orbit"), dict) else {}
            p = dict(type=e["text type"], radius=float(e["text radius"]), x=x, y=y, name=name[1] if name else "?", system=e.get("cL"), light=e.get("ls"),
                     around=e.get("around"), days=float(orbit.get("op") or 0))
            planets[number] = p
            if p["type"].startswith(LIGHTS):
                suns[p["system"]].append(p)
        elif e["kind"] == "RingBand" and "text j1" in e:
            band = json.loads(e["text j1"])
            rings[e.get("focus")].append(dict(kind=re.sub(r"rings_|\d+$", "", band["f8"]), index=band.get("f1", 0), radius=band["f5"], spiral=band.get("f9", False)))
    members = collections.defaultdict(list)
    for number, p in planets.items():
        if p["type"].startswith(LIGHTS):
            continue
        root, steps = number, 0
        while planets[root]["around"] in planets and not planets[planets[root]["around"]]["type"].startswith(LIGHTS) and steps < 9:
            root, steps = planets[root]["around"], steps + 1
        members[root].append(number)
    result = []
    for root, numbers in members.items():
        first, light = planets[root], planets.get(planets[root]["light"])
        if not light or not light["type"].startswith(LIGHTS):
            continue  # light from everywhere
        def at(p):
            return dict(p, x=p["x"] - first["x"], y=p["y"] - first["y"])
        result.append(dict(name=first["name"], suns=[at(s) for s in suns[first["system"]]], worlds=[at(planets[n]) for n in sorted(numbers, key=lambda n: n != root)],
                           rings=[r for n in numbers for r in rings[n]] if len(numbers) == 1 else [dict(r, of=numbers.index(n)) for n in numbers for r in rings[n]]))
    return result


def in_shadow(family):
    """Moons that are behind their planet, with how close they are to the middle of its shadow, from 0 to 1."""
    host, sun = family["worlds"][0], max(family["suns"], key=lambda s: s["radius"] ** 2 / (s["x"] ** 2 + s["y"] ** 2))
    far, moons = math.hypot(sun["x"], sun["y"]), []
    for m in family["worlds"][1:]:
        behind, beside = -(m["x"] * sun["x"] + m["y"] * sun["y"]) / far, abs(m["x"] * sun["y"] - m["y"] * sun["x"]) / far
        if behind > 0 and beside < host["radius"]:
            moons.append((beside / host["radius"], m["name"]))
    return sorted(moons)


def scene(family):
    """See Shades in ShaderPreview.java."""
    body = lambda p: "%s-%.0f@%.0f,%.0f" % (re.sub("^star_", "", p["type"]), p["radius"], p["x"], p["y"])
    parts = ["+".join(body(s) for s in family["suns"])] + [body(w) + (",%.0f" % w["days"] if w["days"] and i else "") for i, w in enumerate(family["worlds"])]
    bands = "+".join("%s%d@%.0f" % (r["kind"], r["index"], r["radius"]) for r in family["rings"] if not r["spiral"])
    return "shade:" + "/".join(parts + (["rings=" + bands] if bands else [])) + ":0:ours"


def order():
    """The game calls our renderers one after the other. Shadows have to come before auroras and asteroids, and the copy of the sky after all others."""
    with open(os.path.join(MOD, "src", "stellarvisuals", "StellarVisualsPlugin.java"), encoding="utf-8") as file:
        added = re.findall(r"\b(?:add|tryToAdd)\((\w+(?:\.\w+)?)\.class,", file.read())
    first, last = added.index("ShadowRenderer"), added.index("ShadowRenderer.Before")
    fine = added.index("StarRenderer") < first < min(added.index("CampaignAsteroidRenderer"), added.index("PolarRenderer")) and last == len(added) - 1
    return fine, "Order of the renderers: " + ("as it has to be" if fine else f"WRONG: {added}")


if __name__ == "__main__":
    only = len(sys.argv) > 1 and sys.argv[1] == "scenes"
    save = os.path.join(sys.argv[1], "campaign.xml") if len(sys.argv) > 1 and not only else max(
        glob.glob(os.path.join(GAME, "saves", "save_*", "campaign.xml")), key=os.path.getmtime)
    known = families(save)
    if len(known) < 20:
        sys.exit("Hardly any planets found, the format of saves may have changed")
    ringed = [f for f in known if f["rings"]]
    dark = sorted((f for f in known if in_shadow(f)), key=lambda f: in_shadow(f)[0])
    print(f"{len(known)} families, {len(ringed)} with rings, {len(dark)} with a moon in shadow")
    if only:
        number = int(sys.argv[2]) if len(sys.argv) > 2 else 6
        for f in ringed[:number]:
            print(f["name"] + "\n  " + scene(f))
        for f in dark[:number]:
            print(f["name"] + ", in shadow: " + ", ".join(m for _, m in in_shadow(f)) + "\n  " + scene(f))
        sys.exit()
    with tempfile.TemporaryDirectory() as folder:
        os.environ["FAMILIES"] = os.path.join(folder, "families.txt")
        with open(os.environ["FAMILIES"], "w", encoding="utf-8") as file:
            for f in known:
                suns = [f"sun {s['x']} {s['y']} {s['radius'] * (2.5 if s['type'] == 'black_hole' else 1)}" for s in f["suns"]]
                file.write("\t".join(suns + [f"world {w['x']} {w['y']} {w['radius']}" for w in f["worlds"]]) + "\n")
            file.write(FAR_COMPANION + "\n")
        fine, text = run_test("ShadowTest")
    also, more = order()
    print(text + "\n" + more)
    sys.exit(not (fine and also))
