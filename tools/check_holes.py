"""Checks which black holes bend the sky, when and how far, when gas flows between stars, and that nothing else changes. Build first, takes 3 seconds.
Usage: python tools/check_holes.py
HoleTest.java lets StarRenderer draw for real, around stars that only pretend to be some.
How much it flickers in flight: tools/check_flash.py with hole: scenes, straight beside ours (see CLAUDE.md)"""
import sys
from check_missiles import run_test

if __name__ == "__main__":
    fine, text = run_test("HoleTest")
    print(text)
    sys.exit(not fine)
