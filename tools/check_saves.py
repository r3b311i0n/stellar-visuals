"""Checks that the new looks of stars, giants and cities never get into a save. Build first, takes a few seconds.
Takes all stars and planets of the newest save (or of the one that is named), lets the mod paint them, and compares what the game's own code
would write about each before and after. See SaveTest.java. Only reads the save, and never starts the game.
Usage: python tools/check_saves.py [folder of a save]
Knows the types of the game, Unknown Skies and this mod. Planets of other types are counted and left out."""
import glob, json, os, re, subprocess, sys, tempfile, xml.parsers.expat

MOD = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MODS = os.path.dirname(MOD)
GAME = os.path.dirname(MODS)
CORE = os.path.join(GAME, "starsector-core")


def plain(path):
    """The text of one of the game's JSON files, which have comments, spare commas and numbers like 1f."""
    text = open(path, encoding="utf-8", errors="replace").read()
    text = re.sub(r'"(?:[^"\\]|\\.)*"|#[^\n]*', lambda m: m[0] if m[0][0] == '"' else "", text)
    text = re.sub(r",(\s*[}\]])", r"\1", text)
    return re.sub(r"(?<=[:,\[])(\s*-?\d+(?:\.\d+)?)f\b", r"\1", text)


def planet_types():
    types = {}
    for folder in (CORE, os.path.join(MODS, "Unknown Skies"), MOD):
        for name, values in json.loads(plain(os.path.join(folder, "data/config/planets.json"))).items():
            if isinstance(values, dict):
                types.setdefault(name, {}).update(values)
    return types


def planets_of(save):
    """Type, ID and the values of its own of every star and planet, as they are in the save."""
    path, text, begun, found = [], [], [], []

    def start(tag, attributes):
        path.append(tag)
        text.clear()
        if "Plnt" in (tag, attributes.get("cl")) and "ref" not in attributes:  # one that is first mentioned elsewhere has another tag
            begun.append((len(path), {}))

    def end(tag):
        if begun:
            depth, planet = begun[-1]
            inside = "/".join(path[depth:])
            if inside in ("type", "j0", "diff/j"):
                planet[inside] = "".join(text)
            elif not inside:
                begun.pop()
                name = re.search(r'"f4":"([^"]+)"', planet.get("j0", ""))
                if "type" in planet and name:
                    found.append((planet["type"], name[1], planet.get("diff/j", "{}")))
        path.pop()
        text.clear()

    parser = xml.parsers.expat.ParserCreate()
    parser.buffer_text = True
    parser.StartElementHandler, parser.EndElementHandler, parser.CharacterDataHandler = start, end, text.append
    with open(save, "rb") as file:
        parser.ParseFile(file)
    return found


def class_path():
    jars = [os.path.join(CORE, name) for name in ("starfarer.api.jar", "starfarer_obf.jar", "fs.common_obf.jar", "lwjgl.jar", "lwjgl_util.jar",
                                                  "log4j-1.2.9.jar", "json.jar", "xstream-1.4.10.jar", "fs.sound_obf.jar")]
    for name in ("LazyLib", "MagicLib", "Graphics", "LunaLib", "internal/Kotlin-Runtime"):
        jars.append(max(glob.glob(os.path.join(MODS, "*", "jars", name + ".jar")), key=os.path.getmtime))
    return [os.path.join(MOD, "jars", "StellarVisuals.jar"), *jars]


if __name__ == "__main__":
    save = os.path.join(sys.argv[1], "campaign.xml") if len(sys.argv) > 1 else max(glob.glob(os.path.join(GAME, "saves", "save_*", "campaign.xml")), key=os.path.getmtime)
    types, planets = planet_types(), planets_of(save)
    known = [p for p in planets if p[0] in types]
    print(f"{os.path.basename(os.path.dirname(save))}: {len(known)} stars and planets, {len(planets) - len(known)} of types from other mods left out")
    if not known:
        sys.exit("No planets found, the format of saves may have changed")
    java = os.path.join(GAME, "jre", "bin")
    with tempfile.TemporaryDirectory() as folder:
        for name, content in (("types.json", json.dumps(types)), ("settings.json", plain(os.path.join(CORE, "data/config/settings.json"))),
                              ("planets.txt", "\n".join("\t".join(p) for p in known))):
            with open(os.path.join(folder, name), "w", encoding="utf-8") as file:
                file.write(content)
        paths = []  # the game's classes write a log and look for mods, which must not happen in the real folders
        for name in ("mods", "logs", "saves", "screenshots"):
            os.mkdir(os.path.join(folder, name))
            paths.append(f"-Dcom.fs.starfarer.settings.paths.{name}={os.path.join(folder, name)}")
        with open(os.path.join(folder, "mods", "enabled_mods.json"), "w") as file:
            file.write('{"enabledMods":[]}')
        run = subprocess.run([os.path.join(java, "javac"), "-nowarn", "-encoding", "UTF-8", "-cp", os.pathsep.join(class_path()), "-d", folder,
                              os.path.join(MOD, "tools", "SaveTest.java")], capture_output=True, text=True)
        if run.returncode:
            sys.exit(run.stdout + run.stderr)
        run = subprocess.run([os.path.join(java, "java"), *paths, "-Djava.library.path=" + os.path.join(CORE, "native", "windows"),
                              "-XX:+UnlockDiagnosticVMOptions", "-XX:-BytecodeVerificationRemote", "-cp", os.pathsep.join([folder, *class_path()]),
                              "stellarvisuals.SaveTest", folder, MOD], cwd=folder, capture_output=True, text=True, errors="replace")
    lines = [line[2:] for line in run.stdout.splitlines() if line.startswith("> ")]  # all others are the game's log
    print("\n".join(lines))
    if run.returncode or not lines or not lines[-1].endswith(" 0 wrong"):
        errors = [line for line in (run.stdout + run.stderr).splitlines() if not line.startswith("> ") and re.search(r"ERROR|Exception|Error:|Caused by|at stellarvisuals", line)]
        print("\n".join(line for line in errors[:20] if "on purpose" not in line))
        sys.exit("FAILED" if lines and lines[-1].endswith("wrong") else run.stdout[-3000:] + run.stderr[-3000:])
