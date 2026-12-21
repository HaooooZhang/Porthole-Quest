from argparse import ArgumentParser
from pathlib import Path
import shutil
import subprocess
import sys
root = Path(__file__).resolve().parent
build = root.parents[1] / "build/flowchart-diff"
source = root.parents[1] / "src/main/java/ink/myumoon/portholequest/model"

parser = ArgumentParser(description="Replay A2 prechecks and compare accepted moves.")
parser.add_argument("--a1", action="store_true", help="Use the archived A1 source instead of the original baseline.")
args = parser.parse_args()
reference = build / "a1-source" if args.a1 else root / "baseline"
commit = "61dbe1c443d0dadf483c2d1609c13236d8dfbfca"
model = "src/main/java/ink/myumoon/portholequest/model/"
build.mkdir(parents=True, exist_ok=True)

def patch_once(text, old, new):
    assert text.count(old) == 1, old
    return text.replace(old, new)

for stage, folder in [("reference", reference), ("a2", source)]:
    dst = build / ("trace-" + stage)
    dst.mkdir(exist_ok=True)
    for name in ["QuestFlowchartLayout.java", "QuestFlowchartRouting.java", "QuestLogSnapshot.java"]:
        if stage == "reference" and not args.a1:
            (dst / name).write_bytes(subprocess.check_output(["git", "show", commit + ":" + model + name], cwd=root))
        else:
            shutil.copyfile(folder / name, dst / name)
    path = dst / "QuestFlowchartLayout.java"
    text = path.read_text(encoding="utf-8")
    if stage == "reference":
        text = patch_once(text, "            rows = best;", '            rows = best;\n            System.out.println("branch " + Arrays.toString(rows.values) + " " + bestScore);')
    else:
        text = patch_once(text, "            rows.swap(best);", '            rows.swap(best);\n            System.out.println("branch " + Arrays.toString(rows.values) + " " + bestScore);')
        text = patch_once(text, "            if (insertionOrder.equals(branches) || (insertionOrder != largestFirst && insertionOrder.equals(largestFirst))) continue;", "")
        for condition, moves in [
            ("bestScore != null && bestScore.overlaps() == 0 && occupied.blocks(lanes, side, offset)",
             "for (int lane = 0; lane < lanes.length; lane++) candidate.set(lanes[lane], side * (offset + lane + 1));"),
            ("bestScore.overlaps() == 0 && occupied.blocksFlip(branch, rows, side, offset)",
             "for (int[] path : branch) for (int id : path) candidate.values[id] = -side * (Math.abs(rows.values[id]) + offset);"),
            ("insert == 0 && bestScore.overlaps() == 0 && occupied.blocks(path, target)",
             "candidate.set(path, target);"),
        ]:
            text = patch_once(text, f"if ({condition}) continue;", f"""if ({condition}) {{
                    candidate.copyFrom(rows);
                    {moves}
                    if (scoring.score(candidate, bestScore).compareTo(bestScore) < 0) {{
                        throw new AssertionError("A2 rejected a winning candidate");
                    }}
                    continue;
                }}""")
    text = patch_once(text, "            if (!improved) break;", '            System.out.println("pass " + Arrays.toString(rows.values) + " " + bestScore);\n            if (!improved) break;')
    assert text.count("bestScore = candidateScore;") == 3
    text = text.replace("bestScore = candidateScore;", 'bestScore = candidateScore;\n                    System.out.println("accept " + Arrays.toString(rows.values) + " " + bestScore);')
    path.write_text(text, encoding="utf-8")

subprocess.run([sys.executable, str(root / "compare.py"), "trace",
                "--source", str(build / "trace-a2"), "--baseline", str(build / "trace-reference")], check=True)
