package ink.myumoon.portholequest.model;

import java.util.*;
import static ink.myumoon.portholequest.model.QuestFlowchartRouting.*;

public final class GridDiff {
    public static void main(String[] args) {
        var grid = new Grid();
        for (int seed = 0; seed < 512; seed++) {
            var random = new Random(seed);
            int[] col = {0, 129, 63, 64, 65, 127, 128, 129, 0, 63, 65, 65, 64, 128};
            int[] row = {-65, 64, -2, -1, 0, 62, 63, -65, 64, -65, -65, 64, 64, -65};
            int count = 24;
            int[] columns = Arrays.copyOf(col, count), rows = Arrays.copyOf(row, count);
            var seen = new HashSet<Integer>();
            for (int i = 0; i < col.length; i++) seen.add(col[i] * 130 + row[i] + 65);
            for (int i = col.length; i < count; i++) {
                int cell;
                do { cell = random.nextInt(130 * 130); } while (!seen.add(cell));
                columns[i] = cell / 130;
                rows[i] = cell % 130 - 65;
            }
            int[] from = new int[64], to = new int[64];
            from[0] = 0; to[0] = 1;
            from[1] = 1; to[1] = 0;
            from[2] = 0; to[2] = 7;
            from[3] = 0; to[3] = 8;
            for (int edge = 4; edge < from.length; edge++) {
                from[edge] = random.nextInt(count);
                to[edge] = random.nextInt(count);
            }
            var pixels = new Workspace(count, from, to);
            var lattice = new Workspace(count, from, to);
            if (args.length > 0) index(lattice, columns);
            if (!grid.reset(129, -65, 64)) throw new AssertionError("supported dimensions rejected");
            for (int i = 0; i < count; i++) {
                pixels.active[i] = lattice.active[i] = i < col.length || random.nextBoolean();
                pixels.x[i] = columns[i] * 64 + 12;
                pixels.y[i] = rows[i] * 42 + 100;
                if (pixels.active[i] && grid.add(columns[i], rows[i])) throw new AssertionError("unexpected overlap");
            }
            if (!grid.add(0, -65) || !grid.add(0, -65)) throw new AssertionError("duplicate missed");
            int upperBound = seed % 3 == 0 ? seed % 23 : Integer.MAX_VALUE;
            boolean a = pixels.evaluate(upperBound);
            boolean b = lattice.evaluate(upperBound, grid, columns, rows);
            if (a != b || pixels.nodeHits != lattice.nodeHits || pixels.crossingCount != lattice.crossingCount) {
                throw new AssertionError("routing mismatch at seed " + seed);
            }
        }
        if (grid.reset(524288, -65, 64)) throw new AssertionError("oversized grid accepted");
        if (args.length > 0) checkIndexFallbacks();
        System.out.println("512 logical/pixel routing comparisons passed");
    }

    private static void index(Workspace workspace, int[] columns) {
        try {
            Workspace.class.getDeclaredMethod("indexColumns", int[].class).invoke(workspace, (Object) columns);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void checkIndexFallbacks() {
        try {
            Class<?> type = Class.forName("ink.myumoon.portholequest.model.QuestFlowchartRouting$CrossingIndex");
            var build = type.getDeclaredMethod("build", int[].class, int[].class, int[].class);
            Object empty = type.getDeclaredField("EMPTY").get(null);
            if (build.invoke(null, new int[]{0, 1}, new int[]{0}, new int[]{1}) != empty) {
                throw new AssertionError("adjacent edges must yield empty crossing comparisons");
            }
            int[] from = new int[160_000];
            int[] to = new int[from.length];
            Arrays.fill(to, 1);
            if (build.invoke(null, new int[]{0, 2}, from, to) != null) {
                throw new AssertionError("oversized index did not fall back");
            }
            System.out.println("Empty index and capacity fallback passed");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
