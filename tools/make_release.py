"""Makes the zip for a release: build/release/Stellar-Visuals-<version>.zip

Usage: python tools/make_release.py     (build first and commit everything)

Takes the files of the last commit, except those that only the repository needs. The version file points to
exactly this file name in the release. Stops if version numbers differ, if the jar is older than its source, or if
something in the zip is wrong. Then prints what is left to do on GitHub.
"""
import json
import re
import subprocess
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
FOLDER = "Stellar Visuals/"
# Only what the game, update checkers and the licenses need goes in. LunaLib reads the changelog from GitHub, and NOTICE.txt says
# where the source is, as the MPL asks.
LEAVE_OUT = ("CLAUDE.md", "README.md", "build.ps1", ".gitattributes", ".gitignore", ".claude/", "changelog.txt", "docs/", "src/", "tools/")


def git(*args):
    return subprocess.run(["git", "-C", str(ROOT), *args], check=True, capture_output=True).stdout


def check(right, problem):
    if not right:
        sys.exit("No release: " + problem)


def main():
    check(not git("status", "--porcelain").strip(), "there are changes that are not committed")
    info = json.loads((ROOT / "mod_info.json").read_text("utf-8"))
    version = info["version"]
    remote = json.loads((ROOT / "stellar_visuals.version").read_text("utf-8"))
    parts = ".".join(str(remote["modVersion"][part]) for part in ("major", "minor", "patch"))
    check(parts == version, f"mod_info.json says {version}, stellar_visuals.version {parts}")
    out = ROOT / "build" / "release" / f"Stellar-Visuals-{version}.zip"
    check(remote["directDownloadURL"].endswith(f"/releases/download/v{version}/{out.name}"), "directDownloadURL names another version")
    check(remote["starsectorVersion"] == info["gameVersion"], "the two files name different versions of the game")
    check((ROOT / "changelog.txt").read_text("utf-8").startswith(f"Version {version}\n"), f"changelog.txt doesn't begin with Version {version}")
    newest = int(git("log", "-1", "--format=%ct", "--", "src"))
    check(int(git("log", "-1", "--format=%ct", "--", "jars")) >= newest, "src was committed after the jar, build again")
    check(set(git("log", "--format=%an <%ae>|%cn <%ce>").decode().replace("|", "\n").split("\n")) - {""} == {"r3b311i0n <10097295+r3b311i0n@users.noreply.github.com>"},
          "a commit has another name or email than r3b311i0n")

    files = [name for name in git("ls-files", "-z").decode().split("\0") if name and not name.startswith(LEAVE_OUT)]
    out.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as pack:
        for name in files:
            pack.write(ROOT / name, FOLDER + name)

    with zipfile.ZipFile(out) as pack:
        check(pack.testzip() is None, "the zip is damaged")
        inside = set(pack.namelist())
        for name in ("mod_info.json", "stellar_visuals.version", "data/config/version/version_files.csv", "LICENSE", "LICENSE-ART.txt", "NOTICE.txt", *info["jars"]):
            check(FOLDER + name in inside, name + " is missing")
        with pack.open(FOLDER + "jars/StellarVisuals.jar") as jar, zipfile.ZipFile(jar) as classes:
            check("stellarvisuals/CometCommand.class" in classes.namelist(), "the jar was built without Console Commands and lacks svfx_comet")
        for name in inside:
            if name.endswith((".json", ".csv", ".java", ".frag", ".vert")):  # everything they name has to be there too
                for used in re.findall(rb'(?:graphics|data)/svfx/[\w/.-]+\.(?:png|jpg)|graphics/svfx/[\w/.-]+\.(?:png|jpg)|data/shaders/svfx_\w+\.(?:frag|vert)', pack.read(name)):
                    check(FOLDER + used.decode() in inside, f"{name} uses {used.decode()}, which is missing")
        personal = [name for name in inside if re.search(rb"[A-Z]:[\\/]Users[\\/]", pack.read(name))]
        check(not personal, f"paths of this computer in {personal}")
    print(f"{out}: {version}, {len(files)} files, {out.stat().st_size / 2**20:.1f} MB")
    print(f"On GitHub: push master, then make a release with the tag v{version} and add this zip without renaming it.")


if __name__ == "__main__":
    main()
