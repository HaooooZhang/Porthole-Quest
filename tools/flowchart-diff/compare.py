from argparse import ArgumentParser
from pathlib import Path
from itertools import zip_longest
import os
import subprocess

parser = ArgumentParser(description="Compare flowchart layouts in separate Java 21 JVMs.")
parser.add_argument("label")
parser.add_argument("--source", type=Path)
parser.add_argument("--baseline", type=Path)
parser.add_argument("--self-check", action="store_true")
parser.add_argument("--grid-index", action="store_true")
parser.add_argument("--grid", action="store_true", help="Also compare candidate pixel and logical routing.")
args = parser.parse_args()
root = Path(__file__).resolve().parent
source = args.source or root.parents[1] / "src/main/java/ink/myumoon/portholequest/model"
jdk = Path(os.environ.get("JAVA_HOME", "C:/Program Files/Java/jdk-21")) / "bin"
gson = next((Path.home() / ".gradle/caches/modules-2/files-2.1/com.google.code.gson/gson/2.10").glob("*/gson-2.10.jar"))
files = ("QuestFlowchartLayout.java", "QuestFlowchartRouting.java", "QuestLogSnapshot.java")
run_dir = root.parents[1] / "build/flowchart-diff" / args.label
run_dir.mkdir(parents=True, exist_ok=True)

def run(directory, label, options=()):
    binary = run_dir / label
    binary.mkdir(exist_ok=True)
    subprocess.run([jdk / "javac.exe", "-encoding", "UTF-8", "-cp", gson, "-d", binary,
                    root / "GeometryDiff.java", *(directory / f for f in files)], check=True)
    output = run_dir / (label + ".txt")
    with output.open("wb") as stdout:
        subprocess.run([jdk / "java.exe", "-Xmx1g", "-cp", os.pathsep.join(map(str, (binary, gson))),
                        "ink.myumoon.portholequest.model.GeometryDiff", *options],
                       check=True, stdout=stdout, timeout=180)
    return output

def difference(left, right):
    scenario = ""
    with left.open(encoding="utf-8") as a, right.open(encoding="utf-8") as b:
        for line, (original, current) in enumerate(zip_longest(a, b), 1):
            if original != current:
                return line, scenario, original, current
            if original.startswith("CASE "):
                scenario = original.strip()
    return None

baseline_dir = args.baseline or root / "baseline"
if args.baseline is None:
    baseline_dir.mkdir(exist_ok=True)
    for filename in files:
        target = baseline_dir / filename
        if not target.exists():
            object_name = ("61dbe1c443d0dadf483c2d1609c13236d8dfbfca:"
                           "src/main/java/ink/myumoon/portholequest/model/" + filename)
            target.write_bytes(subprocess.check_output(["git", "show", object_name], cwd=root))
baseline = run(baseline_dir, "baseline")
if args.self_check:
    assert difference(baseline, run(baseline_dir, "repeat")) is None
    assert difference(baseline, run(baseline_dir, "mutated-elbow", ["mutate"])) is not None
    print("Repeat agrees and changed elbow is detected.")
result = run(source, "candidate")
diff = run_dir / "difference.txt"
mismatch = difference(baseline, result)
diff.write_text(repr(mismatch) if mismatch else "", encoding="utf-8")
if mismatch:
    raise SystemExit(f"Geometry mismatch. See {diff}")
with result.open(encoding="utf-8") as stream:
    line_count = sum(1 for _ in stream)
print(f"Identical geometry in {line_count} lines. Evidence at {run_dir}")

if args.grid or args.grid_index:
    binary = run_dir / "candidate"
    classpath = os.pathsep.join(map(str, (binary, gson)))
    subprocess.run([jdk / "javac.exe", "-encoding", "UTF-8", "-cp", classpath,
                    "-d", binary, root / "GridDiff.java"], check=True)
    grid = subprocess.run([jdk / "java.exe", "-cp", classpath,
                           "ink.myumoon.portholequest.model.GridDiff", * (["index"] if args.grid_index else [])],
                          check=True, capture_output=True, text=True)
    (run_dir / "grid.txt").write_text(grid.stdout, encoding="utf-8")
    print(grid.stdout, end="")
