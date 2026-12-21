# Flowchart layout differential tests

Run from the performance worktree using Java 21 and the locally cached Gradle Gson 2.10 JAR.

    python tools/flowchart-diff/compare.py a2 --self-check --grid

The baseline is restored from Git commit 61dbe1c443d0dadf483c2d1609c13236d8dfbfca if needed. Use --source to compare an archived stage. Results are in build/flowchart-diff.

GeometryDiff checks 600 seeded DAGs and those same DAGs with shuffled input ordering. The edge cases also exercise chapter and quest views, hidden focus, refresh and cross-chapter links. The self-check compares a repeated baseline and a test output with a deliberately changed elbow.

GridDiff compares logical and pixel routing on 512 seeded cases. The --grid option compiles and runs it automatically.

Run python tools/flowchart-diff/trace.py to instrument separate Git baseline and A2 copies. To use an archived A1 copy at build/flowchart-diff/a1-source, pass --a1. The A2 copy replays every candidate skipped by collision prechecks and asserts that the score cannot improve. It disables branch order deduplication for trace alignment and compares accepted moves and branch and pass results.

## A3

Use the A2 archive at docs/implementation/flow-perf/flow-perf.zip and Java 21.

    python tools/flowchart-diff/a3_trace.py a33
    python tools/flowchart-diff/a3_trace.py a33-full --mode full
    python tools/flowchart-diff/a3_trace.py a33-incremental --mode incremental
    python tools/flowchart-diff/a3_trace.py a33-wrap --mode wrap
    python tools/flowchart-diff/a3_trace.py a33-exception --mode exception
    python tools/flowchart-diff/a3_trace.py a33-bad-score --mode bad-score
    python tools/flowchart-diff/a3_trace.py a33-bad-rollback --mode bad-rollback

The default baseline is restored from the archived A2 sources. Use --baseline to supply a different source directory, or --source to select a frozen A3 stage. The trace retains normal branch-order deduplication. It includes candidate rows, returned scores, selected routing directions, precheck rejects, commits, passes and final geometry. The instrumented trial checks every occupancy rollback and verifies scratch equality after rollback and first placement. The three mutation modes use a small subset. Other modes use the complete 1,200-input DAG matrix and fixture cases.

Logs remain in ignored build/flowchart-diff. Full trace logs occupy about 541 MB per side. The comparator streams them and writes the first mismatch with its case label and line number. Do not include the trace logs in commits.

Use compare.py with --grid-index to run the 512 pixel versus indexed-grid routing comparisons, the empty-index check and the capacity fallback check. Pass --baseline with a source directory if comparing to the A2 archive rather than the original pre-A1 version.
