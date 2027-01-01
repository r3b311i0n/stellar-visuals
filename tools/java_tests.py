"""What the checks that run Java share: reading the game's own code, and running the tests in tools/*Test.java."""
import os, re, subprocess, tempfile
from check_saves import CORE, GAME, MOD, class_path

JAVA = os.path.join(GAME, "jre", "bin")


def method(name, start):
    """The names of all methods it calls and of all jumps out of it, in this order."""
    jars = os.pathsep.join(os.path.join(CORE, jar) for jar in ("starfarer_obf.jar", "starfarer.api.jar", "fs.common_obf.jar"))
    text = subprocess.run([os.path.join(JAVA, "javap"), "-p", "-c", "-cp", jars, name], capture_output=True, text=True, errors="replace").stdout
    body = re.search(r"^  [^\n]*\b" + re.escape(start) + r"[^\n]*\n    Code:\n(.*?)(?:\n\n|\Z)", text, re.S | re.M)
    return re.findall(r"(?:Method \S*?(\w+):\(|\b([a-z]*return)\b)", body.group(1)) if body else []


def run_test(name, *arguments, **stand_ins):
    """Compiles a test in tools/ and runs it with the classes of the game and the jar of the mod.
    stand_ins: the sources of classes that take the place of the game's, each under its name."""
    with tempfile.TemporaryDirectory() as folder:
        jars, sources = os.pathsep.join(class_path()), [os.path.join(MOD, "tools", name + ".java")]
        for other, source in stand_ins.items():
            sources.append(os.path.join(folder, other + ".java"))
            with open(sources[-1], "w") as file:
                file.write(source)
        run = subprocess.run([os.path.join(JAVA, "javac"), "-nowarn", "-encoding", "UTF-8", "-cp", jars, "-d", folder, *sources],
                             capture_output=True, text=True)
        if run.returncode:
            return False, run.stdout + run.stderr
        run = subprocess.run([os.path.join(JAVA, "java"), "-Xmx256m", "-Dcom.fs.starfarer.settings.paths.logs=" + folder, "-XX:+UnlockDiagnosticVMOptions",
                              "-XX:-BytecodeVerificationRemote", "-Dmod=" + MOD, "-Djava.library.path=" + os.path.join(CORE, "native", "windows"),
                              "-cp", os.pathsep.join([folder, jars]), "stellarvisuals." + name, *arguments],
                             cwd=folder, capture_output=True, text=True, errors="replace")
    lines = [line[2:] for line in run.stdout.splitlines() if line.startswith("> ")]  # all others are the log
    fine = not run.returncode and bool(lines) and lines[-1].endswith(" 0 wrong")
    return fine, name + ": " + (lines[-1] if fine else "\n".join(lines) + "\n" + run.stdout[-1500:] + run.stderr[-3000:])
