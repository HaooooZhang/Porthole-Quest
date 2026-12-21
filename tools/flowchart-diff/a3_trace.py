from argparse import ArgumentParser
from pathlib import Path
import os
import re
import subprocess
import sys
import zipfile

root = Path(__file__).resolve().parent
repo = root.parents[1]
model = repo / "src/main/java/ink/myumoon/portholequest/model"
build = repo / "build/flowchart-diff"
files = ("QuestFlowchartLayout.java", "QuestFlowchartRouting.java", "QuestLogSnapshot.java")
parser = ArgumentParser()
parser.add_argument("label")
parser.add_argument("--baseline", default="A2")
parser.add_argument("--source", type=Path, default=model)
parser.add_argument("--self-check", action="store_true")
parser.add_argument("--mode", choices=("mixed", "full", "incremental", "wrap", "exception", "bad-score", "bad-rollback"), default="mixed")
parser.add_argument("--audit-cache", action="store_true", help="Verify final A4 hits with an independent full routing pass")
parser.add_argument("--audit-hit-index", action="store_true")
args = parser.parse_args()

def replace(text, old, replacement, count=1):
    assert text.count(old) == count, (old, text.count(old), count)
    return text.replace(old, replacement)

def instrument(name, text, mode="mixed"):
    if name == files[0]:
        text = replace(text, "        LayoutScore score(RowAssignments assignment, LayoutScore incumbent) {", """
        LayoutScore score(RowAssignments assignment, LayoutScore incumbent) {
            var result = scoreCandidate(assignment, incumbent);
            System.out.println("score " + java.util.Arrays.toString(assignment.values) + " " + incumbent + " => " + result);
            return result;
        }

        private LayoutScore scoreCandidate(RowAssignments assignment, LayoutScore incumbent) {""")
        if "private static final class Trial" in text:
            text = replace(text, "        LayoutScore score(LayoutScore incumbent) {", """
        LayoutScore score(LayoutScore incumbent) {
            int[] oldCounts = counts == null ? null : counts.clone();
            int[] oldRadii = radii.clone();
            int[] oldBase = base.values.clone();
            int oldOverlaps = overlaps;
            suppressFullTrace = true;
            LayoutScore result;
            try {
                result = scoreTrial(incumbent);
            } finally {
                suppressFullTrace = false;
            }
            if (!Arrays.equals(counts, oldCounts) || !Arrays.equals(radii, oldRadii)
                    || !Arrays.equals(base.values, oldBase) || overlaps != oldOverlaps) {
                throw new AssertionError("trial occupancy rollback mismatch");
            }
            System.out.println("score " + Arrays.toString(candidate.values) + " " + incumbent + " => " + result);
            return result;
        }

        private LayoutScore scoreTrial(LayoutScore incumbent) {""")
            text = replace(text, "    private QuestFlowchartLayout() {}", """
    private static boolean suppressFullTrace;
    private QuestFlowchartLayout() {}""")
            text = replace(text, '            System.out.println("score " + java.util.Arrays.toString(assignment.values)', '            if (!suppressFullTrace) System.out.println("score " + java.util.Arrays.toString(assignment.values)')
        text = replace(text, "            if (!improved) break;",
                       '            System.out.println("pass " + Arrays.toString(rows.values) + " " + bestScore);\n            if (!improved) break;')
        if "trial.place(lanes, bestSide, bestOffset);" in text:
            marker = "            trial.place(lanes, bestSide, bestOffset);"
            check = 'if (!Arrays.equals(base.values, candidate.values)) throw new AssertionError("scratch rollback mismatch");'
            text = replace(text, marker, marker + '\n            System.out.println("branch " + Arrays.toString(rows.values) + " " + bestScore);')
            text = replace(text, "            size = 0;\n        }\n\n        void begin() {",
                           "            " + check + "\n            size = 0;\n        }\n\n        void begin() {")
            text = replace(text, "            rebuild();\n        }\n\n        void commit() {",
                           "            " + check + "\n            rebuild();\n        }\n\n        void commit() {")
        else:
            text = replace(text, "            rows.swap(best);",
                           '            rows.swap(best);\n            System.out.println("branch " + Arrays.toString(rows.values) + " " + bestScore);')
        text = replace(text, "bestScore = candidateScore;",
                       'bestScore = candidateScore;\n                        System.out.println("accept " + Arrays.toString(rows.values) + " " + bestScore);', 3)
        text, n = re.subn(r"(if \([^\n]*occupied\.blocks[^\n]*\)) continue;",
                         r'\1 { System.out.println("reject " + java.util.Arrays.toString(rows.values)); continue; }', text)
        assert n == 3, n
    elif name == files[1]:
        marker = "            for (int edge = 0; edge < from.length; edge++) if (present[edge]) {"
        trace = """
            var trace = new StringBuilder("direction");
            for (int edge = 0; edge < from.length; edge++) {
                trace.append(' ').append(present[edge] ? selected[edge] - edge * 2 : -1);
            }
            System.out.println(trace);
"""
        text = replace(text, marker, trace + marker)
        if "if (index == CrossingIndex.EMPTY) return true;" in text:
            text = replace(text, "if (index == CrossingIndex.EMPTY) return true;",
                           "if (index == CrossingIndex.EMPTY) {" + trace + "return true; }")
    if name == files[1] and args.audit_cache:
        text = text.replace("System.out.println(trace);", "if (!quiet) System.out.println(trace);")
        text = replace(text, "        int nodeHits, crossingCount;", """
        int nodeHits, crossingCount;
        boolean quiet;

        int[] signature() {
            int[] result = new int[3 * from.length];
            for (int e = 0; e < from.length; e++) {
                result[e * 3] = present[e] ? selected[e] : -1;
                if (!present[e]) continue;
                result[e * 3 + 1] = hitCounts[e * 2];
                result[e * 3 + 2] = diagonal[e] ? hitCounts[e * 2 + 1] : -1;
            }
            return result;
        }""")
        text = replace(text, "if (nodeHits > maxNodeHits) return false;",
                       'if (nodeHits > maxNodeHits) { System.out.println("early " + edge + " " + nodeHits); return false; }')
    if name == files[0] and "if (cached != -1L) {" in text:
        marker = "                if (cached != -1L) {"
        if args.audit_cache:
            text = replace(text, "        private RouteCache cache;", """
        private RouteCache cache;
        private QuestFlowchartRouting.Workspace audit;
        private final int[][] signatures = new int[RouteCache.CAPACITY][];
""")
            text = replace(text, "if (cache != null) cache.store(routing.nodeHits, routing.crossingCount);", """
            if (cache != null) {
                cache.store(routing.nodeHits, routing.crossingCount);
                signatures[cache.order[0]] = routing.signature();
            }""")
            shadow = """
                    if (audit == null) {
                        audit = new QuestFlowchartRouting.Workspace(rows.length, from, to);
                        audit.indexColumns(layers);
                    }
                    for (int i = 0; i < rows.length; i++) audit.active[i] = rows[i] != RowAssignments.UNASSIGNED;
                    audit.quiet = true;
                    if (!audit.evaluate(Integer.MAX_VALUE, occupancy, layers, rows)
                            || audit.nodeHits != (int) (cached >>> 32) || audit.crossingCount != (int) cached
                            || !Arrays.equals(signatures[cache.order[0]], audit.signature()))
                        throw new AssertionError("cache signature mismatch");
                    audit.quiet = false;
                    boolean shadowComplete = audit.evaluate(limit, occupancy, layers, rows);
"""
        else:
            shadow = """
                    boolean shadowComplete = routing.evaluate(limit, occupancy, layers, rows);
"""
        shadow += """
                    int shadowHits = (int) (cached >>> 32);
                    if (shadowComplete != (shadowHits <= limit)) throw new AssertionError("shadow early exit mismatch");
"""
        # A4.2 still evaluates over-limit hits, so only replay its complete hits.
        if "if (hits <= limit)" in text:
            shadow = "                    if ((cached >>> 32) <= limit) {" + shadow + "                    }\n"
        text = replace(text, marker, marker + shadow)

    if args.audit_hit_index and name == files[1]:
        text = replace(text, "        boolean affected(int edge) {", """
        void audit(int[] base, int[] rows) {
            int lo = 0, hi = 0;
            for (int r : base) if (r != NONE) { lo = Math.min(lo, r); hi = Math.max(hi, r); }
            for (int r : rows) if (r != NONE) { lo = Math.min(lo, r); hi = Math.max(hi, r); }
            Grid oldGrid = new Grid(), newGrid = new Grid();
            if (!oldGrid.reset(width - 1, lo, hi) || !newGrid.reset(width - 1, lo, hi))
                throw new AssertionError("audit grid capacity");
            for (int i = 0; i < rows.length; i++) {
                if (base[i] != NONE && oldGrid.add(columns[i], base[i])) throw new AssertionError("audit old overlap");
                if (rows[i] != NONE && newGrid.add(columns[i], rows[i])) throw new AssertionError("audit new overlap");
            }
            for (int e = 0; e < from.length; e++) {
                int a = from[e], b = to[e], sx = columns[a], ex = columns[b];
                boolean oldActive = base[a] != NONE && base[b] != NONE;
                boolean newActive = rows[a] != NONE && rows[b] != NONE;
                int oldH = oldActive ? oldGrid.hits(sx, base[a], ex, base[b], ex, base[a]) : -1;
                int oldV = oldActive && sx != ex && base[a] != base[b] ? oldGrid.hits(sx, base[a], ex, base[b], sx, base[b]) : -1;
                int newH = newActive ? newGrid.hits(sx, rows[a], ex, rows[b], ex, rows[a]) : -1;
                int newV = newActive && sx != ex && rows[a] != rows[b] ? newGrid.hits(sx, rows[a], ex, rows[b], sx, rows[b]) : -1;
                if (hits[2 * e] != oldH || (oldV != -1 && hits[2 * e + 1] != oldV)) throw new AssertionError("baseline hit mismatch edge " + e);
                if ((oldH != newH || oldV != newV || oldActive != newActive || base[a] != rows[a] || base[b] != rows[b]) && !affected(e))
                    throw new AssertionError("unmarked edge " + e + " base=" + Arrays.toString(base) + " rows=" + Arrays.toString(rows));
            }
            System.out.println("hit-index-audit");
        }

        boolean affected(int edge) {""")
    if args.audit_hit_index and name == files[0]:
        text = replace(text, "                reuse = trial.index;", "                reuse = trial.index;\n                reuse.audit(trial.base.values, rows);")
    if name == files[0]:
        if mode == "full":
            text = replace(text, "if (!inRange || size > radius / 4) return s.score(candidate, incumbent);",
                           "if (System.nanoTime() != Long.MIN_VALUE) return s.score(candidate, incumbent);")
        elif mode == "incremental":
            text = replace(text, "if (!inRange || size > radius / 4)", "if (!inRange)")
        elif mode == "wrap":
            text = replace(text, "            if (++generation == 0) {", "            generation = -1;\n            if (++generation == 0) {")
        elif mode in ("exception", "bad-rollback"):
            if mode == "bad-rollback":
                text = replace(text, '            if (!Arrays.equals(base.values, candidate.values)) throw new AssertionError("scratch rollback mismatch");\n            size = 0;',
                               '            if (size > 0) candidate.values[changed[0]]++;\n            if (!Arrays.equals(base.values, candidate.values)) throw new AssertionError("scratch rollback mismatch");\n            size = 0;')
            else:
                text = replace(text, "                while (extent > 0", '                if (size > 0) throw new IllegalStateException("intentional trial exception");\n                while (extent > 0')
                text = replace(text, '            if (!Arrays.equals(base.values, candidate.values)) throw new AssertionError("scratch rollback mismatch");\n            size = 0;',
                               '            if (!Arrays.equals(base.values, candidate.values)) throw new AssertionError("scratch rollback mismatch");\n            System.err.println("scratch restored");\n            size = 0;')
        elif mode == "bad-score":
            text = replace(text, '            System.out.println("score " + Arrays.toString(candidate.values)', '            result = new LayoutScore(result.overlaps(), result.nodeHits(), result.crossings(), result.span(), result.inward(), result.distance(), result.length() + 1);\n            System.out.println("score " + Arrays.toString(candidate.values)')
    return text

def freeze(directory, source, mode="mixed"):
    directory.mkdir(parents=True, exist_ok=True)
    archive = repo / "docs/implementation/flow-perf/flow-perf.zip"
    for name in files:
        if source == "A2":
            with zipfile.ZipFile(archive) as bundle:
                contents = bundle.read("a2/" + name).decode("utf-8")
        else:
            contents = (Path(source) / name).read_text(encoding="utf-8")
        (directory / name).write_text(instrument(name, contents, mode), encoding="utf-8")

base = build / (args.label + "-trace-baseline")
candidate = build / (args.label + "-trace-candidate")
freeze(base, args.baseline)
freeze(candidate, args.source, args.mode)
command = [sys.executable, str(root / "compare.py"), args.label, "--baseline", str(base), "--source", str(candidate)]
if args.self_check:
    command.append("--self-check")
if args.mode in ("bad-score", "bad-rollback", "exception"):
    environment = dict(os.environ, FLOWCHART_DIFF_QUICK="1")
    process = subprocess.run(command, env=environment, capture_output=True, text=True)
    output = process.stdout + process.stderr
    assert process.returncode != 0, output
    if args.mode == "bad-score":
        diff = (build / args.label / "difference.txt").read_text()
        assert "=> LayoutScore" in diff, output
    elif args.mode == "bad-rollback":
        assert "scratch rollback mismatch" in output, output
    else:
        assert "intentional trial exception" in output and "scratch restored" in output
        assert "scratch rollback mismatch" not in output and "trial occupancy rollback mismatch" not in output
    (build / args.label / "mutation-check.txt").write_text(output, encoding="utf-8")
    print(args.mode + " verified")
    raise SystemExit(0)
subprocess.run(command, check=True)
result = build / args.label / "candidate.txt"
events = dict.fromkeys(("score", "pass", "branch", "accept", "reject", "direction"), 0)
if args.audit_cache: events["early"] = 0
if args.audit_hit_index: events["hit-index-audit"] = 0
with result.open(encoding="utf-8") as stream:
    for line in stream:
        event = line.split(maxsplit=1)[0] if line.strip() else ""
        if event in events:
            events[event] += 1
assert all(events.values()), events
print(events)

