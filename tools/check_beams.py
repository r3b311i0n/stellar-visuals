"""Checks which beams get light at the muzzle, and that it stays at its barrel and ends. Build first, takes 3 seconds.
Usage: python tools/check_beams.py     Run it after each game update too.
1. The game's own code still numbers the beams of a weapon like its barrels, which BeamWatch relies on.
2. BeamTest.java: BeamWatch and BeamGlow with ships, weapons and beams that only pretend to be some.
How much beams flash: python tools/check_flash.py beam:guardian:ours:target beam:many:ours"""
import sys
from concurrent.futures import ThreadPoolExecutor
from check_missiles import method, run_test

WEAPON = "com.fs.starfarer.combat.entities.ship.oOOO.void"


def order():
    """Both work out the place of a barrel with the same method, and beams are counted in the order of the list that getBeams copies."""
    moved = [a for a, _ in method(WEAPON, "updateBeamFromPoints(") if a]
    point = [a for a, _ in method(WEAPON, "getFirePoint(") if a]
    fine = len(point) == 2 and moved[:1] == ["iterator"] and all(p in moved for p in point) and "getFrom" in moved
    return fine, "The game's barrels: " + ("as expected" if fine else f"CHANGED, look at {WEAPON} again: {moved}, {point}")


if __name__ == "__main__":
    with ThreadPoolExecutor(2) as pool:
        results = [job.result() for job in (pool.submit(order), pool.submit(run_test, "BeamTest"))]
    for _, text in results:
        print(text)
    sys.exit(not all(fine for fine, _ in results))
