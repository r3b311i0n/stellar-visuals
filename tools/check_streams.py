"""Checks the gas between close stars: who gives, who receives, and that its curve fits every pair. Build first, takes 10 seconds.
Usage: python tools/check_streams.py [folder of a save]     the stars of the newest save, and 5000 systems made up with the formulas of the game's
                                                             generator (StarSystemGenerator.addStars), without starting the game
       python tools/check_streams.py scenes 6     only prints scenes for tools/preview.sh: those of the save, and 6 made up ones
Knows no system by name. StreamTest.java asks GasStream about each of them."""
import collections, csv, glob, math, os, random, re, sys, tempfile, xml.parsers.expat
from check_missiles import run_test
from check_saves import CORE, GAME

SYSTEMS = 5000


def star_types():
    with open(os.path.join(CORE, "data/campaign/procgen/star_gen_data.csv"), encoding="utf-8") as file:
        return {row["id"]: row for row in csv.DictReader(file) if row["id"].startswith(("star_", "black_hole"))}


def made_up(types, chance):
    """Two or three stars close to each other, as (type, radius, x, y, turn). Far ones have no stream unless they happen to be close."""
    age = chance.choice(["YOUNG", "AVERAGE", "OLD"])
    count = chance.choice([2, 3])
    stars = [[kind, chance.uniform(float(types[kind]["minRadius"]), float(types[kind]["maxRadius"]))]
             for kind in chance.choices(list(types), [float(row["freq" + age]) for row in types.values()], k=count)]
    for i in range(1, count):  # the largest one comes first and makes the others smaller
        if stars[0][1] < stars[i][1]:
            stars[0], stars[i] = stars[i], stars[0]
            stars[i][1] = min(stars[i][1], stars[0][1] * 0.67)
    apart, angle = 750 + 500 * chance.random(), chance.random() * 2 * math.pi
    if count == 2:
        sizes = [radius * (5 if kind == "black_hole" else 1) for kind, radius in stars]
        apart += sum(sizes)
        ways = [apart * sizes[1] / sum(sizes), apart * sizes[0] / sum(sizes)]
        angles = [angle, angle + math.pi]
    else:
        ways = [apart + stars[0][1] + more for more in (-10, -5, 0)]
        angles = [angle + i * 2 * math.pi / 3 for i in range(3)]
    return [(kind, radius, way * math.cos(a), way * math.sin(a), -1) for (kind, radius), way, a in zip(stars, ways, angles)]


def entities(save, kinds=("Plnt",)):
    """All objects of these kinds in a save, by their number in it, with their own texts and what they point to. The save stores each object in full
    where it comes up first, which can be as the light or the middle of something else. There, cl names its kind instead of the tag."""
    tags, begun, found = [], [], {}

    def start(tag, attributes):
        kind, number = attributes.get("cl", tag), attributes.get("z")
        tags.append(tag)
        if begun and len(tags) == begun[-1][0] + 1:
            begun[-1][1][tag] = attributes.get("ref") or number
            if tag == "orbit":
                begun[-1][1]["orbit"] = dict(attributes)
        elif begun and len(tags) == begun[-1][0] + 2 and tags[-2] == "orbit" and tag == "f":
            begun[-1][1]["around"] = attributes.get("ref") or number
        if kind in kinds and number:
            begun.append((len(tags), {"kind": kind}, number))

    def end(tag):
        if begun and begun[-1][0] == len(tags):
            _, body, number = begun.pop()
            found[number] = body
        tags.pop()

    def data(text):
        if begun and len(tags) == begun[-1][0] + 1 and tags[-1] in ("type", "radius", "loc", "j0", "j1"):
            begun[-1][1]["text " + tags[-1]] = begun[-1][1].get("text " + tags[-1], "") + text

    parser = xml.parsers.expat.ParserCreate()
    parser.buffer_text = True
    parser.StartElementHandler, parser.EndElementHandler, parser.CharacterDataHandler = start, end, data
    with open(save, "rb") as file:
        parser.ParseFile(file)
    return found


def stars_of(save, kinds="star_|black_hole", ids=False):
    """The stars of each system in a save, as above. With kinds="" its planets too, with ids the ID at the end of each."""
    systems = collections.defaultdict(list)
    for body in entities(save).values():
        if "text type" in body and "text loc" in body and re.match(kinds, body["text type"]):
            x, y = map(float, body["text loc"].split("|"))
            period = body.get("orbit", {}).get("op") if isinstance(body.get("orbit"), dict) else None
            turn = 0 if not period else -1 if float(period) > 0 else 1  # CircularOrbit takes the angle away
            name = re.search(r'"f4":"([^"]+)"', body.get("text j0", ""))
            systems[body.get("cL")].append((body["text type"], float(body["text radius"]), x, y, turn) + ((name[1] if name else "",) if ids else ()))
    return list(systems.values())


def scene(stars):
    """For tools/preview.sh, turned so that the two that are closest to each other lie side by side."""
    a, b = min(((a, b) for a in stars for b in stars if a is not b), key=lambda p: math.dist(p[0][2:4], p[1][2:4]) - p[0][1] - p[1][1])
    if a[1] < b[1]:
        a, b = b, a
    way = math.atan2(b[3] - a[3], b[2] - a[2])
    places = []
    for kind, radius, x, y, _ in stars:
        x, y = x - a[2], y - a[3]
        places.append("%s-%.0f@%d,%d" % (kind, radius, round(x * math.cos(way) + y * math.sin(way)), round(y * math.cos(way) - x * math.sin(way))))
    return "gas:" + "+".join(places) + ":5:ours"


def gap(stars):
    return min((math.dist(a[2:4], b[2:4]) - a[1] - b[1] for i, a in enumerate(stars) for b in stars[:i]), default=math.inf)


if __name__ == "__main__":
    only = len(sys.argv) > 1 and sys.argv[1] == "scenes"
    save = os.path.join(sys.argv[1], "campaign.xml") if len(sys.argv) > 1 and not only else max(
        glob.glob(os.path.join(GAME, "saves", "save_*", "campaign.xml")), key=os.path.getmtime)
    known = [stars for stars in stars_of(save) if len(stars) > 1]
    if not known:
        sys.exit("No double stars found, the format of saves may have changed")
    types, chance = star_types(), random.Random(7)
    if only:
        for stars in [stars for stars in known if gap(stars) < 2400] + [made_up(types, chance) for _ in range(int(sys.argv[2]) if len(sys.argv) > 2 else 0)]:
            print(scene(stars))
        sys.exit()
    with tempfile.TemporaryDirectory() as folder:
        os.environ["SYSTEMS"] = os.path.join(folder, "systems.txt")
        with open(os.environ["SYSTEMS"], "w") as file:
            for name, systems in (("save", known), ("made up", [made_up(types, chance) for _ in range(SYSTEMS)])):
                for stars in systems:
                    file.write(name + "\t" + "\t".join(" ".join(map(str, star)) for star in stars) + "\n")
        fine, text = run_test("StreamTest")
    print(text)
    sys.exit(not fine)
