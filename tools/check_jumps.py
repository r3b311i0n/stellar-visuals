"""Checks our jump effects. Build first, takes about 5 seconds.
Usage: python tools/check_jumps.py     Run it after each game update too.
JumpTest.java lets the game's own script for jumps move fleets that only pretend to be some, while JumpWatch looks on: through jump points and gates,
transverse jumps with the game's own ability, by the player and by others, sped up, broken off, paused and unseen.
How much jumps flash: python tools/check_flash.py jump:transverse:ours:huge:from4 jump:screen:ours:huge:from1.5"""
import csv, os, sys
from java_tests import CORE, run_test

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


if __name__ == "__main__":
    fine, text = run_test("JumpTest", ability(), oO0O=SOUND)
    print(text)
    sys.exit(not fine)
