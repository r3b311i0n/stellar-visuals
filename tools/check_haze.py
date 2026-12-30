"""Checks the haze around neutron stars and the ion storms of planets like Aka Mainyu: that it is as wide as the game's corona and gets weaker as the harm does, and that the game's rays are
there whenever the haze isn't. Build first, takes 3 seconds. Run it after each game update too.
Usage: python tools/check_haze.py
HazeTest.java lets FlareRenderer draw for real, with the game's own class for coronas and stars that only pretend to be some."""
import sys
from check_missiles import run_test

if __name__ == "__main__":
    fine, text = run_test("HazeTest")
    print(text)
    sys.exit(not fine)
