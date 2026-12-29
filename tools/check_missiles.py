"""Checks that the game's puff is hidden when a missile is shot down, and that nothing of ours stays behind. Build first, takes 2 seconds.
Usage: python tools/check_missiles.py     Run it after each game update too.
1. The game's own code still does things in the order that MissileWatch relies on.
2. MissileTest.java: MissileWatch with the game's own class for kinds of missiles, and missiles that only pretend to be some.
How much a volley flashes: python tools/check_flash.py pop:volley:ours"""
import os, re, subprocess, sys, tempfile
from concurrent.futures import ThreadPoolExecutor
from check_saves import CORE, GAME, MOD, class_path

JAVA = os.path.join(GAME, "jre", "bin")


def method(name, start):
    """The names of all methods it calls and of all jumps out of it, in this order."""
    jars = os.pathsep.join(os.path.join(CORE, jar) for jar in ("starfarer_obf.jar", "starfarer.api.jar", "fs.common_obf.jar"))
    text = subprocess.run([os.path.join(JAVA, "javap"), "-p", "-c", "-cp", jars, name], capture_output=True, text=True, errors="replace").stdout
    body = re.search(r"^  [^\n]*\b" + re.escape(start) + r"[^\n]*\n    Code:\n(.*?)(?:\n\n|\Z)", text, re.S | re.M)
    return re.findall(r"(?:Method \S*?(\w+):\(|\b([a-z]*return)\b)", body.group(1)) if body else []


def order():
    calls = [a or b for a, b in method("com.fs.starfarer.combat.entities.Missile", "applyDamage(")]
    wanted = ["modifyDamageTaken", "setHitpoints", "isUseHitGlowWhenDestroyed", "getExplosionRadius", "spawnExplosion", "removeObject", "reportDamageApplied", "areturn"]
    places = [calls.index(w) if calls.count(w) == 1 else -1 for w in wanted]
    fine = -1 not in places and places == sorted(places)
    return fine, "The game's order: " + ("as expected" if fine else f"CHANGED, look at Missile.applyDamage again: {dict(zip(wanted, places))}")


def run_test(name):
    """Compiles a test in tools/ and runs it with the classes of the game and the jar of the mod."""
    with tempfile.TemporaryDirectory() as folder:
        jars = os.pathsep.join(class_path())
        run = subprocess.run([os.path.join(JAVA, "javac"), "-nowarn", "-encoding", "UTF-8", "-cp", jars, "-d", folder, os.path.join(MOD, "tools", name + ".java")],
                             capture_output=True, text=True)
        if run.returncode:
            return False, run.stdout + run.stderr
        run = subprocess.run([os.path.join(JAVA, "java"), "-Xmx256m", "-Dcom.fs.starfarer.settings.paths.logs=" + folder, "-XX:+UnlockDiagnosticVMOptions",
                              "-XX:-BytecodeVerificationRemote", "-Dmod=" + MOD, "-Djava.library.path=" + os.path.join(CORE, "native", "windows"),
                              "-cp", os.pathsep.join([folder, jars]), "stellarvisuals." + name],
                             cwd=folder, capture_output=True, text=True, errors="replace")
    lines = [line[2:] for line in run.stdout.splitlines() if line.startswith("> ")]  # all others are the log
    fine = not run.returncode and bool(lines) and lines[-1].endswith(" 0 wrong")
    return fine, name + ": " + (lines[-1] if fine else "\n".join(lines) + "\n" + run.stdout[-1500:] + run.stderr[-3000:])


if __name__ == "__main__":
    with ThreadPoolExecutor(2) as pool:
        results = [job.result() for job in (pool.submit(order), pool.submit(run_test, "MissileTest"))]
    for _, text in results:
        print(text)
    sys.exit(not all(fine for fine, _ in results))
