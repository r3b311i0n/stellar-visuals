"""Checks our jump effects. Build first, takes about 5 seconds.
Usage: python tools/check_jumps.py     Run it after each game update too.
JumpTest.java lets the game's own script for jumps move fleets that only pretend to be some, while JumpWatch looks on: through jump points and gates,
transverse jumps with the game's own ability, by the player and by others, sped up, broken off, paused and unseen.
How much jumps flash: python tools/check_flash.py jump:transverse:ours:huge:from4 jump:screen:ours:huge:from1.5"""
import csv, os, subprocess, sys, tempfile
from check_missiles import JAVA, MOD
from check_saves import CORE, class_path

SOUND = """package com.fs.starfarer.String;
/** Takes the place of the game's class, which needs loaded sounds. */
public class oO0O {
    public static sound.Sound o00000(java.lang.String id, float pitch, float volume, org.lwjgl.util.vector.Vector2f at, org.lwjgl.util.vector.Vector2f speed) {
        return null;
    }
}
"""


def ability():
    """How many days the game's transverse jump winds up, stays and winds down."""
    with open(os.path.join(CORE, "data/campaign/abilities.csv"), encoding="utf-8", errors="replace") as file:
        line = next(line for line in csv.DictReader(file) if line["id"] == "fracture_jump")
    return ",".join(line[name] or "0" for name in ("activationDays", "durationDays", "deactivationDays"))


def run():
    with tempfile.TemporaryDirectory() as folder:
        jars = os.pathsep.join([*class_path(), os.path.join(CORE, "fs.sound_obf.jar")])
        with open(os.path.join(folder, "oO0O.java"), "w") as file:
            file.write(SOUND)
        for source in (os.path.join(MOD, "tools", "JumpTest.java"), os.path.join(folder, "oO0O.java")):
            built = subprocess.run([os.path.join(JAVA, "javac"), "-nowarn", "-encoding", "UTF-8", "-cp", jars, "-d", folder, source], capture_output=True, text=True, errors="replace")
            if built.returncode:
                sys.exit(built.stdout + built.stderr)
        test = subprocess.run([os.path.join(JAVA, "java"), "-Xmx256m", "-Dcom.fs.starfarer.settings.paths.logs=" + folder, "-XX:+UnlockDiagnosticVMOptions",
                               "-XX:-BytecodeVerificationRemote", "-Djava.library.path=" + os.path.join(CORE, "native", "windows"), "-cp", os.pathsep.join([folder, jars]), "stellarvisuals.JumpTest", ability()],
                              cwd=folder, capture_output=True, text=True, errors="replace")
    lines = [line[2:] for line in test.stdout.splitlines() if line.startswith("> ")]  # all others are the log
    if test.returncode or not lines or not lines[-1].endswith(" 0 wrong"):
        sys.exit("\n".join(lines) + "\n" + test.stdout[-1500:] + test.stderr[-3000:])
    print("JumpTest: " + lines[-1])


if __name__ == "__main__":
    run()
