package ink.myumoon.portholequest.model;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Plans single-elbow, center-aligned routes once, shared by layout, game and simulator. */
public final class QuestFlowchartRouting {
    private QuestFlowchartRouting() {}

    public static Map<QuestFlowchartLayout.PositionedEdge, List<Point>> plan(
            List<QuestFlowchartLayout.Node> nodes, List<QuestFlowchartLayout.PositionedEdge> edges) {
        return plan(nodes, edges, Integer.MAX_VALUE);
    }

    /** Reject losing layout candidates before optimizing their elbow crossings. */
    static Map<QuestFlowchartLayout.PositionedEdge, List<Point>> plan(
            List<QuestFlowchartLayout.Node> nodes, List<QuestFlowchartLayout.PositionedEdge> edges, int maxNodeHits) {
        var indices = new IdentityHashMap<QuestFlowchartLayout.Node, Integer>();
        for (int index = 0; index < nodes.size(); index++) indices.put(nodes.get(index), index);
        int[] from = new int[edges.size()], to = new int[edges.size()];
        for (int index = 0; index < edges.size(); index++) {
            from[index] = indices.get(edges.get(index).from());
            to[index] = indices.get(edges.get(index).to());
        }
        var workspace = new Workspace(nodes.size(), from, to);
        for (int index = 0; index < nodes.size(); index++) {
            workspace.x[index] = nodes.get(index).x();
            workspace.y[index] = nodes.get(index).y();
            workspace.active[index] = true;
        }
        if (!workspace.evaluate(maxNodeHits)) return null;
        workspace.reduceOverlap();
        var result = new LinkedHashMap<QuestFlowchartLayout.PositionedEdge, List<Point>>();
        for (int index = 0; index < edges.size(); index++) result.put(edges.get(index), workspace.points(index));
        return java.util.Collections.unmodifiableMap(result);
    }

    /** Only for non-overlapping candidates on the fixed layout lattice. */
    static final class Grid {
        private static final int MAX_WORDS = 1 << 19;
        private long[] horizontal = new long[0], vertical = new long[0];
        private int origin, height, rowStride, columnStride;

        boolean reset(int maxColumn, int minRow, int maxRow) {
            long width = (long) maxColumn + 1, height = (long) maxRow - minRow + 1;
            if (width <= 0 || height <= 0 || width > MAX_WORDS || height > MAX_WORDS) return false;
            origin = minRow;
            this.height = (int) height;
            rowStride = (int) ((width + 63) >>> 6);
            columnStride = (int) ((height + 63) >>> 6);
            long h = height * rowStride, v = width * columnStride;
            if (h + v > MAX_WORDS) return false;
            horizontal = clear(horizontal, (int) h);
            vertical = clear(vertical, (int) v);
            return true;
        }

        private static long[] clear(long[] bits, int size) {
            if (bits.length < size) return new long[Math.max(size, bits.length * 2)];
            java.util.Arrays.fill(bits, 0, size, 0L);
            return bits;
        }

        boolean contains(int col, int row) {
            int y = row - origin;
            return y >= 0 && y < height && (horizontal[y * rowStride + (col >>> 6)] & (1L << col)) != 0;
        }

        void remove(int col, int row) {
            int y = row - origin;
            horizontal[y * rowStride + (col >>> 6)] &= ~(1L << col);
            vertical[col * columnStride + (y >>> 6)] &= ~(1L << y);
        }

        boolean add(int col, int row) {
            int y = row - origin;
            int index = y * rowStride + (col >>> 6);
            long mask = 1L << col;
            if ((horizontal[index] & mask) != 0) return true;
            horizontal[index] |= mask;
            vertical[col * columnStride + (y >>> 6)] |= 1L << y;
            return false;
        }

        // Count strictly interior cells. Java masks long shift distances modulo 64.
        private static int between(long[] bits, int base, int a, int b) {
            int lo = Math.min(a, b) + 1, hi = Math.max(a, b) - 1;
            if (lo > hi) return 0;
            int first = base + (lo >>> 6), last = base + (hi >>> 6);
            long left = -1L << lo, right = -1L >>> (63 - (hi & 63));
            if (first == last) return Long.bitCount(bits[first] & left & right);
            int count = Long.bitCount(bits[first] & left) + Long.bitCount(bits[last] & right);
            for (int i = first + 1; i < last; i++) count += Long.bitCount(bits[i]);
            return count;
        }

        int hits(int sx, int sy, int ex, int ey, int cornerX, int cornerY) {
            int base = (cornerY - origin) * rowStride;
            int count = between(horizontal, base, sx, ex)
                    + between(vertical, cornerX * columnStride, sy - origin, ey - origin);
            // A node at the elbow intersects both segments but counts just once.
            if (sx != ex && sy != ey && (horizontal[base + (cornerX >>> 6)] & (1L << cornerX)) != 0) count++;
            return count;
        }
    }

    /** A vertical segment can only lie on an endpoint column. An intersection
     * requires that column to be strictly inside the other edge's interval.
     * Null selects the original dense scan; EMPTY proves no pair can cross. */
    record CrossingIndex(int[] offsets, int[] neighbors) {
        static final CrossingIndex EMPTY = new CrossingIndex(new int[0], new int[0]);
        private static final int MAX_BYTES = 4 * 1024 * 1024;

        static CrossingIndex build(int[] columns, int[] from, int[] to) {
            int n = from.length;
            boolean adjacent = true;
            for (int e = 0; e < n; e++) {
                if (Math.abs((long) columns[from[e]] - columns[to[e]]) > 1) {
                    adjacent = false;
                    break;
                }
            }
            if (adjacent || n < 2) return EMPTY;
            // Sorted endpoints avoid allocating a table proportional to the column range.
            long scratch = 28L * n + 128;
            if (scratch > MAX_BYTES) return null;
            long[] endpoints = new long[2 * n];
            for (int e = 0; e < n; e++) {
                endpoints[2 * e] = ((long) columns[from[e]] << 32) | e;
                endpoints[2 * e + 1] = ((long) columns[to[e]] << 32) | e;
            }
            Arrays.sort(endpoints);
            int[] offsets = new int[n + 1], cursor = new int[n], seen = new int[n];
            int[] neighbors = null;
            for (int pass = 0; pass < 2; pass++) {
                Arrays.fill(seen, -1);
                int pairs = 0;
                for (int e = 0; e < n; e++) {
                    int x = columns[from[e]], y = columns[to[e]];
                    int lo = Math.min(x, y), hi = Math.max(x, y);
                    if ((long) hi - lo <= 1) continue;
                    int start = ~Arrays.binarySearch(endpoints, ((long) lo << 32) | 0xffffffffL);
                    for (int p = start; p < endpoints.length && (endpoints[p] >> 32) < hi; p++) {
                        int other = (int) endpoints[p];
                        if (seen[other] == e) continue;
                        seen[other] = e;
                        // For interleaved intervals, the lower edge index owns the pair.
                        int a = columns[from[other]], b = columns[to[other]];
                        if (other < e && (inside(lo, a, b) || inside(hi, a, b))) continue;
                        if (pass == 0) {
                            if (scratch + 8L * ++pairs > MAX_BYTES) return null;
                            offsets[e + 1]++;
                            offsets[other + 1]++;
                        } else {
                            neighbors[cursor[e]++] = other;
                            neighbors[cursor[other]++] = e;
                        }
                    }
                }
                if (pass == 0) {
                    if (pairs == 0) return EMPTY;
                    for (int i = 1; i <= n; i++) offsets[i] += offsets[i - 1];
                    System.arraycopy(offsets, 0, cursor, 0, n);
                    neighbors = new int[2 * pairs];
                }
            }
            for (int i = 0; i < n; i++) Arrays.sort(neighbors, offsets[i], offsets[i + 1]);
            return new CrossingIndex(offsets, neighbors);
        }

        private static boolean inside(int x, int a, int b) {
            return Math.min(a, b) < x && x < Math.max(a, b);
        }
    }

    /** Per-layout scratch space. Candidate scoring creates no Point lists or route maps. */
    /** Both elbows of each committed edge, indexed by their horizontal row and vertical column. */
    static final class HitIndex {
        static final int MAX_MOVED = 4;
        private static final int NONE = Integer.MIN_VALUE;
        private final int[] from, to, columns;
        private final int[][] incident;
        private final int width;
        private final int[] heads, next, stamps;
        final int[] hits;
        private int generation, origin, height;

        HitIndex(int[] from, int[] to, int[] columns, int[][] incident, int width) {
            this.from = from;
            this.to = to;
            this.columns = columns;
            this.incident = incident;
            // Bound extra array payload to 1 MiB. One link per endpoint per axis.
            long available = 262144L - 7L * from.length - width;
            int n = available > 0 ? from.length : 0;
            heads = new int[available > 0 ? width + (int) Math.min(available, 32L * columns.length + 1) : 0];
            hits = new int[2 * n];
            next = new int[4 * n];
            stamps = new int[n];
            this.width = width;
        }

        boolean rebuild(Grid grid, int[] rows, int span) {
            height = 0;
            if (span < 0 || 2L * span + 1 > heads.length - width) return false;
            origin = -span;
            height = 2 * span + 1;
            Arrays.fill(heads, 0, width + height, -1);
            for (int e = 0; e < from.length; e++) {
                int a = from[e], b = to[e], sy = rows[a], ey = rows[b];
                int first = 2 * e;
                if (sy == NONE || ey == NONE) {
                    hits[first] = -1;
                    continue;
                }
                int sx = columns[a], ex = columns[b];
                hits[first] = grid.hits(sx, sy, ex, ey, ex, sy);
                if (sx != ex && sy != ey) hits[first + 1] = grid.hits(sx, sy, ex, ey, sx, ey);
                if (sx != ex) {
                    link(width + sy - origin, 4 * e);
                    if (sy != ey) link(width + ey - origin, 4 * e + 1);
                }
                if (sy != ey) {
                    link(sx, 4 * e + 2);
                    if (sx != ex) link(ex, 4 * e + 3);
                }
            }
            return true;
        }

        private void link(int bucket, int slot) {
            next[slot] = heads[bucket];
            heads[bucket] = slot;
        }

        boolean prepare(int[] base, int[] rows, int[] changed, int size) {
            if (height == 0) return false;
            int moved = 0;
            for (int i = 0; i < size; i++) {
                int id = changed[i];
                if (base[id] != rows[id] && ++moved > MAX_MOVED) return false;
            }
            if (moved == 0) return false;
            if (++generation == 0) {
                Arrays.fill(stamps, 0);
                generation = 1;
            }
            for (int i = 0; i < size; i++) {
                int id = changed[i];
                if (base[id] == rows[id]) continue;
                for (int e : incident[id]) stamps[e] = generation;
                mark(columns[id], base[id], base);
                mark(columns[id], rows[id], base);
            }
            return true;
        }

        // Closed intervals include both elbows. Visiting both cells of a swap is conservative.
        private void mark(int x, int y, int[] base) {
            if (y == NONE || y < origin || y > -origin) return;
            for (int p = heads[width + y - origin]; p >= 0; p = next[p]) {
                int e = p >>> 2, a = columns[from[e]], b = columns[to[e]];
                if (x >= Math.min(a, b) && x <= Math.max(a, b)) stamps[e] = generation;
            }
            for (int p = heads[x]; p >= 0; p = next[p]) {
                int e = p >>> 2, a = base[from[e]], b = base[to[e]];
                if (y >= Math.min(a, b) && y <= Math.max(a, b)) stamps[e] = generation;
            }
        }

        boolean affected(int edge) {
            return stamps[edge] == generation;
        }
    }

    static final class Workspace {
        final int[] x, y;
        final boolean[] active;
        private final int[] from, to, coordinates, sizes, hitCounts, selected;
        private final int[] horizontalMin, horizontalMax, horizontalY, verticalMin, verticalMax, verticalX;
        private final boolean[] horizontal, vertical;
        private final boolean[] present, diagonal;
        int nodeHits, crossingCount;
        private CrossingIndex crossings;

        void indexColumns(int[] columns) {
            crossings = CrossingIndex.build(columns, from, to);
        }

        Workspace(int nodeCount, int[] from, int[] to) {
            x = new int[nodeCount];
            y = new int[nodeCount];
            active = new boolean[nodeCount];
            this.from = from;
            this.to = to;
            coordinates = new int[from.length * 12];
            sizes = new int[from.length * 2];
            hitCounts = new int[from.length * 2];
            selected = new int[from.length];
            present = new boolean[from.length];
            diagonal = new boolean[from.length];
            horizontalMin = new int[from.length * 2];
            horizontalMax = new int[from.length * 2];
            horizontalY = new int[from.length * 2];
            verticalMin = new int[from.length * 2];
            verticalMax = new int[from.length * 2];
            verticalX = new int[from.length * 2];
            horizontal = new boolean[from.length * 2];
            vertical = new boolean[from.length * 2];
        }

        boolean evaluate(int maxNodeHits) {
            return evaluate(maxNodeHits, null, x, y);
        }

        boolean evaluate(int maxNodeHits, Grid grid, int[] columns, int[] rows) {
            return evaluate(maxNodeHits, grid, columns, rows, null);
        }

        boolean evaluate(int maxNodeHits, Grid grid, int[] columns, int[] rows, HitIndex reuse) {
            nodeHits = crossingCount = 0;
            for (int edge = 0; edge < from.length; edge++) {
                present[edge] = active[from[edge]] && active[to[edge]];
                if (!present[edge]) continue;
                int sx = columns[from[edge]], sy = rows[from[edge]];
                int ex = columns[to[edge]], ey = rows[to[edge]];
                int first = edge * 2;
                diagonal[edge] = sx != ex && sy != ey;
                boolean cached = reuse != null && !reuse.affected(edge);
                hitCounts[first] = cached ? reuse.hits[first] : measure(grid, first, edge, sx, sy, ex, ey, true);
                selected[edge] = first;
                if (diagonal[edge]) {
                    hitCounts[first + 1] = cached ? reuse.hits[first + 1]
                            : measure(grid, first + 1, edge, sx, sy, ex, ey, false);
                    if (hitCounts[first + 1] < hitCounts[first]) selected[edge]++;
                }
                nodeHits += hitCounts[selected[edge]];
                if (nodeHits > maxNodeHits) return false;
            }
            var index = grid == null ? null : crossings;
            if (index == CrossingIndex.EMPTY) return true;
            // Early exits need no segment coordinates. Never use geometry from an earlier trial.
            if (grid != null) {
                for (int edge = 0; edge < from.length; edge++) {
                    if (!present[edge]) continue;
                    int a = from[edge], b = to[edge];
                    describe(2 * edge, columns[a], rows[a], columns[b], rows[b], true);
                    if (diagonal[edge]) describe(2 * edge + 1, columns[a], rows[a], columns[b], rows[b], false);
                }
            }
            // Preserve the original forward/backward passes and strict tie handling.
            for (int pass = 0; pass < 2; pass++) for (int step = 0; step < from.length; step++) {
                int edge = pass == 0 ? step : from.length - step - 1;
                if (!present[edge] || !diagonal[edge] || hitCounts[edge * 2] != hitCounts[edge * 2 + 1]) continue;
                int current = selected[edge], alternate = current ^ 1;
                int currentCrosses = 0, alternateCrosses = 0;
                int start = index == null ? 0 : index.offsets[edge];
                int end = index == null ? from.length : index.offsets[edge + 1];
                for (int i = start; i < end; i++) {
                    int other = index == null ? i : index.neighbors[i];
                    if (other == edge || !present[other]) continue;
                    currentCrosses += crosses(current, selected[other]);
                    alternateCrosses += crosses(alternate, selected[other]);
                }
                if (alternateCrosses < currentCrosses) selected[edge] = alternate;
            }
            for (int edge = 0; edge < from.length; edge++) if (present[edge]) {
                int start = index == null ? 0 : index.offsets[edge];
                int end = index == null ? edge : index.offsets[edge + 1];
                for (int i = start; i < end; i++) {
                    int other = index == null ? i : index.neighbors[i];
                    if (other >= edge) break;
                    if (present[other]) crossingCount += crosses(selected[edge], selected[other]);
                }
            }
            return true;
        }

        private int measure(Grid grid, int index, int edge, int sx, int sy, int ex, int ey, boolean horizontalFirst) {
            if (grid == null) {
                int dx = QuestFlowchartLayout.NODE_WIDTH / 2, dy = QuestFlowchartLayout.NODE_HEIGHT / 2;
                route(index, sx + dx, sy + dy, ex + dx, ey + dy, horizontalFirst, diagonal[edge]);
                return hits(index, edge);
            }
            return grid.hits(sx, sy, ex, ey, horizontalFirst ? ex : sx, horizontalFirst ? sy : ey);
        }

        private void describe(int index, int sx, int sy, int ex, int ey, boolean horizontalFirst) {
            // Border clipping never passes another row or column center. Strict
            // intersections therefore have the same ordering on the lattice.
            horizontal[index] = sx != ex;
            vertical[index] = sy != ey;
            horizontalMin[index] = Math.min(sx, ex);
            horizontalMax[index] = Math.max(sx, ex);
            verticalMin[index] = Math.min(sy, ey);
            verticalMax[index] = Math.max(sy, ey);
            horizontalY[index] = horizontalFirst ? sy : ey;
            verticalX[index] = horizontalFirst ? ex : sx;
        }

        private void route(int route, int sx, int sy, int ex, int ey, boolean horizontalFirst, boolean elbow) {
            int base = route * 6;
            sizes[route] = elbow ? 3 : 2;
            coordinates[base] = sx;
            coordinates[base + 1] = sy;
            if (elbow) {
                coordinates[base + 2] = horizontalFirst ? ex : sx;
                coordinates[base + 3] = horizontalFirst ? sy : ey;
            }
            int end = base + (sizes[route] - 1) * 2;
            coordinates[end] = ex;
            coordinates[end + 1] = ey;
            // Clip center-to-center geometry to each endpoint's border center.
            if (sx != ex || sy != ey) {
                int endTowardX = coordinates[end - 2], endTowardY = coordinates[end - 1];
                clip(base, coordinates[base + 2], coordinates[base + 3]);
                clip(end, endTowardX, endTowardY);
            }
            horizontal[route] = vertical[route] = false;
            for (int segment = 1; segment < sizes[route]; segment++) {
                int p = base + (segment - 1) * 2, q = p + 2;
                if (coordinates[p + 1] == coordinates[q + 1]) {
                    int min = Math.min(coordinates[p], coordinates[q]), max = Math.max(coordinates[p], coordinates[q]);
                    horizontalMin[route] = horizontal[route] ? Math.min(horizontalMin[route], min) : min;
                    horizontalMax[route] = horizontal[route] ? Math.max(horizontalMax[route], max) : max;
                    horizontal[route] = true;
                    horizontalY[route] = coordinates[p + 1];
                } else {
                    vertical[route] = true;
                    verticalMin[route] = Math.min(coordinates[p + 1], coordinates[q + 1]);
                    verticalMax[route] = Math.max(coordinates[p + 1], coordinates[q + 1]);
                    verticalX[route] = coordinates[p];
                }
            }
        }

        private void clip(int endpoint, int towardX, int towardY) {
            if (coordinates[endpoint] != towardX) {
                coordinates[endpoint] += Integer.signum(towardX - coordinates[endpoint]) * QuestFlowchartLayout.NODE_WIDTH / 2;
            } else {
                coordinates[endpoint + 1] += Integer.signum(towardY - coordinates[endpoint + 1]) * QuestFlowchartLayout.NODE_HEIGHT / 2;
            }
        }

        private int hits(int route, int edge) {
            int count = 0;
            for (int node = 0; node < x.length; node++) {
                if (!active[node] || node == from[edge] || node == to[edge]) continue;
                if (horizontal[route] && horizontalY[route] > y[node]
                        && horizontalY[route] < y[node] + QuestFlowchartLayout.NODE_HEIGHT
                        && horizontalMax[route] > x[node]
                        && horizontalMin[route] < x[node] + QuestFlowchartLayout.NODE_WIDTH
                        || vertical[route] && verticalX[route] > x[node]
                        && verticalX[route] < x[node] + QuestFlowchartLayout.NODE_WIDTH
                        && verticalMax[route] > y[node]
                        && verticalMin[route] < y[node] + QuestFlowchartLayout.NODE_HEIGHT) count++;
            }
            return count;
        }

        long sharedLength() {
            long sum = 0;
            for (int a = 0; a < selected.length; a++) {
                for (int b = 0; b < a; b++) sum += overlap(selected[a], selected[b]);
            }
            return sum;
        }

        boolean sharesVerticalPort(int incoming, int outgoing) {
            int a = selected[incoming], b = selected[outgoing];
            int end = a * 6 + (sizes[a] - 1) * 2, start = b * 6;
            return coordinates[end] == coordinates[end - 2] && coordinates[start] == coordinates[start + 2]
                    && coordinates[end] == coordinates[start] && coordinates[end + 1] == coordinates[start + 1];
        }

        // Final pixel routes only. Each flip strictly reduces pairwise shared length
        // while preserving both node hits and strict crossings with the rest of the graph.
        void reduceOverlap() {
            for (int edge = 0; edge < selected.length; edge++) {
                int current = selected[edge], alternate = current ^ 1;
                if (!diagonal[edge] || hitCounts[current] != hitCounts[alternate]) continue;
                long saved = 0;
                for (int other : selected) {
                    if (other != current) saved += overlap(current, other) - overlap(alternate, other);
                }
                if (saved <= 0) continue;
                int delta = 0;
                for (int other : selected) {
                    if (other != current) delta += crosses(alternate, other) - crosses(current, other);
                }
                if (delta == 0) selected[edge] = alternate;
            }
        }

        private int overlap(int a, int b) {
            int length = 0;
            if (horizontal[a] && horizontal[b] && horizontalY[a] == horizontalY[b]) {
                length += Math.max(0, Math.min(horizontalMax[a], horizontalMax[b])
                        - Math.max(horizontalMin[a], horizontalMin[b]));
            }
            if (vertical[a] && vertical[b] && verticalX[a] == verticalX[b]) {
                length += Math.max(0, Math.min(verticalMax[a], verticalMax[b])
                        - Math.max(verticalMin[a], verticalMin[b]));
            }
            return length;
        }

        private int crosses(int a, int b) {
            int count = 0;
            if (vertical[a] && horizontal[b] && verticalX[a] > horizontalMin[b] && verticalX[a] < horizontalMax[b]
                    && horizontalY[b] > verticalMin[a] && horizontalY[b] < verticalMax[a]) count++;
            if (horizontal[a] && vertical[b] && verticalX[b] > horizontalMin[a] && verticalX[b] < horizontalMax[a]
                    && horizontalY[a] > verticalMin[b] && horizontalY[a] < verticalMax[b]) count++;
            return count;
        }

        private List<Point> points(int edge) {
            int route = selected[edge], base = route * 6;
            var first = new Point(coordinates[base], coordinates[base + 1]);
            var second = new Point(coordinates[base + 2], coordinates[base + 3]);
            return sizes[route] == 2 ? List.of(first, second)
                    : List.of(first, second, new Point(coordinates[base + 4], coordinates[base + 5]));
        }
    }

    public record Point(int x, int y) {}
}
