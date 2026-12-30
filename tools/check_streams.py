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


def stars_of(save, kinds="star_|black_hole", ids=False):
    """The stars of each system in a save, as above. With kinds="" its planets too, with ids the ID at the end of each."""
    path, begun, systems = [], [], collections.defaultdict(list)

    def start(tag, attributes):
        path.append(tag)
        if tag == "Plnt" and "z" in attributes:
            begun.append((len(path), {}))
        elif begun and len(path) == begun[-1][0] + 1:
            star = begun[-1][1]
            if tag == "cL":
                star["system"] = attributes.get("ref") or attributes.get("z")
            if tag == "orbit" and attributes.get("op"):
                star["turn"] = -1 if float(attributes["op"]) > 0 else 1  # CircularOrbit takes the angle away

    def end(tag):
        if tag == "Plnt" and begun and begun[-1][0] == len(path):
            star = begun.pop()[1]
            if "type" in star and re.match(kinds, star["type"]):
                x, y = map(float, star["loc"].split("|"))
                name = re.search(r'"f4":"([^"]+)"', star.get("j0", ""))
                systems[star.get("system")].append((star["type"], float(star["radius"]), x, y, star.get("turn", 0)) + ((name[1] if name else "",) if ids else ()))
        path.pop()

    def data(text):
        if begun and len(path) == begun[-1][0] + 1 and path[-1] in ("type", "radius", "loc", "j0"):
            begun[-1][1][path[-1]] = begun[-1][1].get(path[-1], "") + text

    parser = xml.parsers.expat.ParserCreate()
    parser.buffer_text = True
    parser.StartElementHandler, parser.EndElementHandler, parser.CharacterDataHandler = start, end, data
    with open(save, "rb") as file:
        parser.ParseFile(file)
    return [stars for stars in systems.values()]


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
