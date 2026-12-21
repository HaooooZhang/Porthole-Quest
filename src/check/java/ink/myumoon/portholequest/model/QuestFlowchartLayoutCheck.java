package ink.myumoon.portholequest.model;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class QuestFlowchartLayoutCheck {
    private static void checkCrossingIndex() {
        var adjacent = QuestFlowchartRouting.CrossingIndex.build(
                new int[]{0, 1, 2}, new int[]{0, 1}, new int[]{1, 2});
        require(adjacent == QuestFlowchartRouting.CrossingIndex.EMPTY,
                "Adjacent-column edges cannot cross strictly");

        int[] columns = {0, 1, 2, 3, 4, 2, 1};
        int[] from = {0, 4, 1, 2, 2, 5, 6};
        int[] to = {4, 1, 0, 2, 5, 3, 1};
        var index = QuestFlowchartRouting.CrossingIndex.build(columns, from, to);
        require(index != null && index != QuestFlowchartRouting.CrossingIndex.EMPTY,
                "Small mixed-width graph uses a crossing index");
        for (int edge = 0; edge < from.length; edge++) {
            int position = index.offsets()[edge];
            int a = columns[from[edge]], b = columns[to[edge]];
            for (int other = 0; other < from.length; other++) {
                if (other == edge) continue;
                int c = columns[from[other]], d = columns[to[other]];
                if (strictlyInside(a, c, d) || strictlyInside(b, c, d)
                        || strictlyInside(c, a, b) || strictlyInside(d, a, b)) {
                    require(position < index.offsets()[edge + 1] && index.neighbors()[position++] == other,
                            "Indexed neighbours contain each potentially intersecting edge once in original order");
                }
            }
            require(position == index.offsets()[edge + 1],
                    "Index excludes edge pairs with no possible strict crossing");
        }

        int[] manyFrom = new int[2400], manyTo = new int[2400];
        for (int edge = 0; edge < manyFrom.length; edge++) {
            manyFrom[edge] = edge % 2;
            manyTo[edge] = 2 + edge % 2;
        }
        require(QuestFlowchartRouting.CrossingIndex.build(new int[]{0, 1, 2, 3}, manyFrom, manyTo) == null,
                "Large overlapping intervals fall back without allocating an unbounded pair table");
    }

    private static boolean strictlyInside(int x, int a, int b) {
        return Math.min(a, b) < x && x < Math.max(a, b);
    }

    private static void checkRoutingGrid() {
        var grid = new QuestFlowchartRouting.Grid();
        require(grid.reset(129, -65, 64), "Grid supports signed rows across word boundaries");
        require(!grid.add(129, -65), "First placement occupies the cell");
        for (int count = 2; count <= 4; count++) {
            require(grid.add(129, -65), "Each additional node in one cell adds an overlap");
        }
        require(grid.reset(129, -65, 64) && !grid.add(129, -65), "Reset clears occupied cells");

        int[] columns = {0, 129, 63, 64, 65, 127, 128, 129, 0, 129, 64, 64, 63, 65, 0};
        int[] rows = {-65, 64, -65, -65, -65, -65, -65, -65, 64, -1, -2, 64, 64, 64, -1};
        int[] from = {0, 1, 8, 7, 3, 11, 10, 14, 14, 6, 0, 4};
        int[] to = {1, 0, 7, 8, 11, 3, 9, 9, 14, 7, 7, 13};
        for (int phase = 0; phase < 4; phase++) {
            final int omitted = phase == 0 ? -1 : phase == 1 ? 7 : phase == 2 ? 8 : 3;
            require(grid.reset(129, -65, 64), "Grid resets between candidates");
            var routing = new QuestFlowchartRouting.Workspace(columns.length, from, to);
            for (int node = 0; node < columns.length; node++) {
                routing.x[node] = 12 + 64 * columns[node];
                routing.y[node] = 912 + 42 * rows[node];
                routing.active[node] = node != omitted;
                if (routing.active[node]) {
                    require(!grid.add(columns[node], rows[node]), "Routing fixture uses distinct cells");
                }
            }
            for (int threshold : new int[]{0, 1, 5, Integer.MAX_VALUE}) {
                boolean complete = routing.evaluate(threshold);
                int hits = routing.nodeHits;
                int crossings = routing.crossingCount;
                require(routing.evaluate(threshold, grid, columns, rows) == complete,
                        "Grid matches pixel routing's early rejection at threshold " + threshold);
                require(routing.nodeHits == hits && routing.crossingCount == crossings,
                        "Grid matches pixel routing across signed rows, word boundaries and reversed edges");
            }
        }
    }

    private static void checkHitIndex() {
        int unset = Integer.MIN_VALUE;
        int[] columns = {0, 2, 1, 1};
        int[] from = {0, 1, 0, 2}, to = {1, 0, 2, 3};
        int[][] incident = {{0, 1, 2}, {0, 1}, {2, 3}, {3}};
        var grid = new QuestFlowchartRouting.Grid();
        var index = new QuestFlowchartRouting.HitIndex(from, to, columns, incident, 3);
        int[] choices = {unset, -1, 0, 1};
        for (int a : choices) for (int b : choices) for (int c : choices) for (int d : choices) {
            int[] base = {a, b, c, d};
            if (!fillHitGrid(grid, columns, base)) continue;
            require(index.rebuild(grid, base, 3), "Small baseline index builds");
            int[] old = hitCounts(grid, columns, base, from, to);
            for (int edge = 0; edge < from.length; edge++) {
                if (old[edge * 2] >= 0) {
                    require(index.hits[edge * 2] == old[edge * 2], "Baseline horizontal hits match independently");
                    if (columns[from[edge]] != columns[to[edge]] && base[from[edge]] != base[to[edge]])
                        require(index.hits[edge * 2 + 1] == old[edge * 2 + 1], "Baseline vertical hits match independently");
                }
            }
            for (int n = 0; n < base.length; n++) for (int value : choices) {
                int[] candidate = base.clone(); candidate[n] = value;
                if (value == base[n] || !fillHitGrid(grid, columns, candidate)) continue;
                require(index.prepare(base, candidate, new int[]{n}, 1), "One changed node is indexed");
                int[] actual = hitCounts(grid, columns, candidate, from, to);
                for (int edge = 0; edge < from.length; edge++) {
                    if (old[edge * 2] != actual[edge * 2] || old[edge * 2 + 1] != actual[edge * 2 + 1]
                            || from[edge] == n || to[edge] == n)
                        require(index.affected(edge), "Changed route must never be missed");
                }
            }
            if (base[2] != unset && base[3] != unset && base[2] != base[3]) {
                int[] swapped = base.clone(); swapped[2] = base[3]; swapped[3] = base[2];
                require(fillHitGrid(grid, columns, swapped), "Swap retains distinct cells");
                require(index.prepare(base, swapped, new int[]{2, 3}, 2), "Swap is indexed");
                int[] actual = hitCounts(grid, columns, swapped, from, to);
                for (int edge = 0; edge < from.length; edge++)
                    if (old[2 * edge] != actual[2 * edge] || old[2 * edge + 1] != actual[2 * edge + 1]
                            || from[edge] >= 2 || to[edge] >= 2)
                        require(index.affected(edge), "Swap must not miss changed routes");
            }
        }
    }

    private static boolean fillHitGrid(QuestFlowchartRouting.Grid grid, int[] columns, int[] rows) {
        require(grid.reset(2, -1, 1), "Small grid resets");
        for (int i = 0; i < rows.length; i++)
            if (rows[i] != Integer.MIN_VALUE && grid.add(columns[i], rows[i])) return false;
        return true;
    }

    private static int[] hitCounts(QuestFlowchartRouting.Grid grid, int[] columns, int[] rows, int[] from, int[] to) {
        int[] result = new int[from.length * 2];
        java.util.Arrays.fill(result, -1);
        for (int e = 0; e < from.length; e++) {
            int a = from[e], b = to[e];
            if (rows[a] == Integer.MIN_VALUE || rows[b] == Integer.MIN_VALUE) continue;
            result[2 * e] = grid.hits(columns[a], rows[a], columns[b], rows[b], columns[b], rows[a]);
            result[2 * e + 1] = grid.hits(columns[a], rows[a], columns[b], rows[b], columns[a], rows[b]);
        }
        return result;
    }

    private static void checkRouteCache() {
        var cache = new QuestFlowchartLayout.RouteCache(4);
        int[] rows = {-4, -2, 0, 2};
        require(cache.lookup(rows) == -1L, "First lookup misses");
        cache.store(3, 7);
        rows[0] = 4;
        require(cache.lookup(new int[]{-3, -1, 0, 4}) == ((3L << 32) | 7),
                "Order-preserving stretch hits and stored key is independent");
        require(cache.lookup(new int[]{-3, -1, 0, -1}) == -1L, "Equality differences miss");
        var boundary = new QuestFlowchartLayout.RouteCache(4);
        require(boundary.lookup(new int[]{-64, -1, 1, 64}) == -1L, "Bitmap boundary starts empty");
        boundary.store(12, 13);
        require(boundary.lookup(new int[]{-65, -2, 2, 65}) == ((12L << 32) | 13),
                "Sorted fallback matches bitmap normalization across the boundary");
        require(boundary.lookup(new int[]{-63, -1, 1, 63}) == ((12L << 32) | 13),
                "Alternating back to bitmap preserves the key");
        require(boundary.lookup(new int[]{Integer.MIN_VALUE, -65, 0, 65}) == -1L,
                "Fallback distinguishes unassigned and zero");
        // Exhaustive five-node inputs, compare each key to an independently sorted rank encoding.
        int[] choices = {Integer.MIN_VALUE, -2, -1, 0, 1, 2};
        for (int code = 0; code < 7776; code++) {
            int value = code; int[] original = new int[5], stretched = new int[5], reference = new int[5];
            var distinct = new java.util.TreeSet<Integer>(); distinct.add(0);
            for (int j = 0; j < 5; j++) { original[j] = choices[value % 6]; value /= 6;
                if (original[j] != Integer.MIN_VALUE) distinct.add(original[j]); }
            var ordered = new java.util.ArrayList<>(distinct); int origin = ordered.indexOf(0);
            for (int j = 0; j < 5; j++) {
                reference[j] = original[j] == Integer.MIN_VALUE ? Integer.MIN_VALUE : ordered.indexOf(original[j]) - origin;
                stretched[j] = original[j] == Integer.MIN_VALUE ? Integer.MIN_VALUE : original[j] * 100;
            }
            var exhaustive = new QuestFlowchartLayout.RouteCache(5);
            require(exhaustive.lookup(original) == -1L, "Exhaustive fresh cache misses"); exhaustive.store(4, 2);
            require(exhaustive.lookup(reference) == ((4L << 32) | 2), "Reference ranks agree");
            require(exhaustive.lookup(stretched) == ((4L << 32) | 2), "Sorted fallback agrees after stretch");
        }
        var sentinel = new QuestFlowchartLayout.RouteCache(4);
        require(sentinel.lookup(new int[]{Integer.MIN_VALUE, 1, 2, 4}) == -1L, "Unassigned first misses");
        sentinel.store(5, 6);
        require(sentinel.lookup(new int[]{Integer.MIN_VALUE, 1, 3, 4}) == ((5L << 32) | 6),
                "Positive-only rows normalize with an unassigned node and no zero");
        require(sentinel.lookup(new int[]{-4, 1, 3, 4}) == -1L, "Unassigned differs from any valid row");
        int[] a = new int[33], b = new int[33];
        a[0] = 1; b[1] = 31;
        for (int i = 2; i < 33; i++) a[i] = b[i] = i - 1;
        require(java.util.Arrays.hashCode(a) == java.util.Arrays.hashCode(b), "Fixture has a real hash collision");
        var collision = new QuestFlowchartLayout.RouteCache(33);
        require(collision.lookup(a) == -1L, "Collision fixture starts empty"); collision.store(8, 9);
        require(collision.lookup(b) == -1L, "Hash collision requires full key equality");
        collision.store(10, 11);
        require(collision.lookup(a) == ((8L << 32) | 9) && collision.lookup(b) == ((10L << 32) | 11),
                "Colliding entries retain distinct values");
        var lru = new QuestFlowchartLayout.RouteCache(33);
        for (int i = 0; i < 32; i++) {
            int[] k = new int[33]; k[i] = 1;
            require(lru.lookup(k) == -1L, "Distinct key misses"); lru.store(i, i);
        }
        int[] first = new int[33]; first[0] = 1;
        require(lru.lookup(first) == 0L, "Oldest entry can be promoted");
        int[] extra = new int[33]; extra[32] = 1;
        require(lru.lookup(extra) == -1L, "New key misses"); lru.store(32, 32);
        int[] second = new int[33]; second[1] = 1;
        require(lru.lookup(second) == -1L && lru.lookup(first) == 0L, "LRU evicts second after promotion");
        require(new QuestFlowchartLayout.RouteCache(4).lookup(new int[]{-3, -1, 0, 4}) == -1L,
                "Contexts do not share entries");
    }

    public static void main(String[] args) {
        checkRouteCache();
        checkQuestStates();
        checkRoutingGrid();
        checkHitIndex();
        checkCrossingIndex();
        var chapter = new QuestLogSnapshot.Chapter(100, 10, "Chapter", List.of(
                entry(1, 100), linkedEntry(1, 100), entry(2, 100), entry(3, 100), entry(4, 100)));
        var group = new QuestLogSnapshot.Group(10, "Group", 0, List.of(chapter));
        var snapshot = new QuestLogSnapshot(1, UUID.randomUUID(), false, List.of(group),
                Map.of(), Map.of(), Map.of(), "Book", "{}", List.of(
                quest(1, 100, List.of(10L), List.of(), 1),
                quest(2, 100, List.of(1L), List.of(), 2),
                quest(3, 100, List.of(), List.of(20L), 3),
                quest(4, 100, List.of(), List.of(), 4),
                quest(10, 200, List.of(30L), List.of(1L), 5),
                quest(20, 300, List.of(3L), List.of(40L), 6),
                quest(30, 400, List.of(), List.of(10L), 7),
                quest(40, 500, List.of(20L), List.of(), 8)));

        var chapterGraph = QuestFlowchartLayout.forChapter(snapshot, 100);
        var shape = new QuestFlowchartLayout.Shape(100, snapshot.graphQuests().stream()
                .filter(q -> q.questId() <= 20)
                .map(q -> new QuestFlowchartLayout.Vertex(q.questId(), q.chapterId() == 100,
                        q.dependencyQuestIds(), q.dependantQuestIds())).toList());
        var geometry = QuestFlowchartLayout.compute(shape);
        require(geometry.project(snapshot, 100, null).equals(chapterGraph),
                "Full projection retains every legacy coordinate and route");
        var partialChapter = new QuestLogSnapshot.Chapter(100, 10, "Chapter", List.of(
                entry(1, 100), entry(2, 100), entry(4, 100)));
        var partial = new QuestLogSnapshot(1, snapshot.teamId(), false,
                List.of(new QuestLogSnapshot.Group(10, "Group", 0, List.of(partialChapter))),
                Map.of(), Map.of(), Map.of(), "Book", "{}", snapshot.graphQuests());
        var projected = geometry.project(partial, 100, 2L);
        require(projected.node(3) == null && projected.node(20) == null,
                "Hidden member and its exclusively connected external neighbour are absent");
        require(projected.anchorQuestId() == 2L && projected.verticalAnchorQuestId() == 2L, "Focus is per opening");
        require(projected.nodes().stream().allMatch(n -> n.equals(chapterGraph.node(n.quest().questId()))),
                "Unlocking a hidden branch cannot move visible nodes");
        require(projected.edges().size() == 2 && projected.edges().stream().allMatch(e ->
                projected.route(e).equals(chapterGraph.route(e))), "Visible paths remain identical");
        require(ids(chapterGraph).equals(List.of(1L, 2L, 3L, 4L, 10L, 20L)),
                "Chapter graph contains its quests and one-hop adjacent quests only: " + ids(chapterGraph));
        require(chapterGraph.nodes().stream().filter(node -> node.quest().questId() == 1).count() == 1,
                "Quest IDs are deduplicated across linked entries");
        require(chapterGraph.edges().stream().anyMatch(edge -> edge.from().quest().questId() == 10
                        && edge.to().quest().questId() == 1),
                "Dependencies point from prerequisite to dependant");
        require(chapterGraph.node(2).x() - chapterGraph.node(1).x() == 64
                        && chapterGraph.node(2).x() - chapterGraph.node(1).right() == 36,
                "Column stride combines the 28px node and 36px route gap");
        require(chapterGraph.node(10).x() < chapterGraph.node(1).x()
                        && chapterGraph.node(1).x() < chapterGraph.node(2).x(),
                "Acyclic dependencies lay out from left to right");
        require(chapterGraph.anchorQuestId() == 3L,
                "Chapter entry focuses the leftmost prerequisite root");
        require(chapterGraph.verticalAnchorQuestId() == null, "Chapter entry has no explicit task focus");
        for (long questId : List.of(10L, 1L, 2L)) {
            require(chapterGraph.node(questId).y() + QuestFlowchartLayout.NODE_HEIGHT / 2 == chapterGraph.height() / 2,
                    "Longest dependency path stays on the vertical canvas centerline");
        }
        require(chapterGraph.node(3).y() < chapterGraph.node(10).y()
                        && chapterGraph.node(4).y() > chapterGraph.node(10).y(),
                "Sibling branches occupy separate sides of the centered trunk");
        require(chapterGraph.node(3).row() < 0 && chapterGraph.node(20).row() < 0
                        && chapterGraph.node(4).row() > 0,
                "A branch keeps its side as it continues through later layers");
        var laneGraph = QuestFlowchartLayout.forChapter(snapshot, 100);
        require(laneGraph.node(3).row() == laneGraph.node(20).row(),
                "A simple branch remains on one horizontal lane through later layers");
        var laneFixture = laneFixture();
        var laneFixtureGraph = QuestFlowchartLayout.forChapter(laneFixture, 100);
        require(laneFixtureGraph.node(7).row() == laneFixtureGraph.node(8).row()
                        && laneFixtureGraph.node(8).row() == laneFixtureGraph.node(9).row(),
                "A -> U1 -> U2 -> U3 stays in one horizontal lane");
        require(laneFixtureGraph.node(7).row() < laneFixtureGraph.node(10).row(),
                "The longer U branch is raised above shorter branches on the upper side");
        for (var edge : laneFixtureGraph.edges()) {
            var route = laneFixtureGraph.route(edge);
            require(route.size() <= 3,
                    "Each dependency route has at most one elbow: " + edge.from().quest().questId()
                            + " -> " + edge.to().quest().questId());
            var visible = route;
            require(isBorderCenter(visible.get(0), edge.from())
                            && isBorderCenter(visible.get(visible.size() - 1), edge.to()),
                    "Rendered dependency meets each task at the center of its border");
        }
        require(chapterGraph.edges().stream().filter(edge -> edge.from().row() != 0 && edge.to().row() != 0)
                        .allMatch(edge -> Integer.signum(edge.from().row()) == Integer.signum(edge.to().row())),
                "Branch edges stay on one side of the main trunk");
        require(QuestFlowchartLayout.NODE_WIDTH == 28 && QuestFlowchartLayout.NODE_HEIGHT == 28,
                "Node routing and viewport use the 28px square slot");
        var trunk = chapterGraph.node(10);
        require(chapterGraph.nodes().stream().allMatch(node -> node.y() - trunk.y() == node.row() * 42),
                "Row stride combines the 28px node and 14px row gap");

        var questGraph = QuestFlowchartLayout.forQuest(snapshot, 100, 2);
        require(questGraph.anchorQuestId() == 2L && questGraph.verticalAnchorQuestId() == 2L,
                "Quest entry focuses the requested quest on both axes");
        var repeated = QuestFlowchartLayout.forChapter(snapshot, 100);
        require(QuestFlowchartLayout.refresh(chapterGraph, snapshot, 100, null) == chapterGraph,
                "Unchanged graph data reuses the complete graph");
        var oldQuest = snapshot.graphQuests().get(0);
        var completedQuest = new QuestLogSnapshot.GraphQuest(oldQuest.questId(), oldQuest.chapterId(), oldQuest.groupId(),
                oldQuest.title(), oldQuest.iconJson(), false, true, true, oldQuest.canStart(),
                100, true, true, oldQuest.stableOrder(), oldQuest.dependencyQuestIds(), oldQuest.dependantQuestIds());
        var changedQuests = new java.util.ArrayList<>(snapshot.graphQuests());
        changedQuests.set(0, completedQuest);
        var updated = new QuestLogSnapshot(snapshot.fileGeneration(), snapshot.teamId(), snapshot.pauseGame(),
                snapshot.groups(), snapshot.chapterHeaders(), snapshot.questHeaders(), snapshot.questDetails(),
                snapshot.bookTitle(), snapshot.bookIconJson(), changedQuests);
        var refreshed = QuestFlowchartLayout.refresh(chapterGraph, updated, 100, null);
        require(refreshed.node(1).quest().completed() && refreshed.node(1).quest().unclaimedRewards()
                        && !refreshed.node(1).quest().detailsAvailable(),
                "Refresh publishes progress, rewards and access restrictions together");
        require(refreshed.width() == chapterGraph.width() && refreshed.height() == chapterGraph.height(),
                "State-only refresh preserves canvas dimensions");
        for (var node : chapterGraph.nodes()) {
            var next = refreshed.node(node.quest().questId());
            require(next.x() == node.x() && next.y() == node.y(), "State refresh preserves every node position");
        }
        for (int i = 0; i < chapterGraph.edges().size(); i++) {
            require(chapterGraph.route(chapterGraph.edges().get(i)) == refreshed.route(refreshed.edges().get(i)),
                    "State refresh reuses planned route points without rerouting");
        }
        changedQuests.removeIf(quest -> quest.questId() == 10);
        var hidden = new QuestLogSnapshot(snapshot.fileGeneration(), snapshot.teamId(), snapshot.pauseGame(),
                snapshot.groups(), snapshot.chapterHeaders(), snapshot.questHeaders(), snapshot.questDetails(),
                snapshot.bookTitle(), snapshot.bookIconJson(), changedQuests);
        var reduced = QuestFlowchartLayout.refresh(refreshed, hidden, 100, null);
        require(reduced.node(10) == null && reduced.edges().stream().noneMatch(edge ->
                        edge.from().quest().questId() == 10 || edge.to().quest().questId() == 10),
                "Visibility changes rebuild scope without retaining hidden endpoints");
        require(chapterGraph.nodes().stream().map(node -> List.of(node.quest().questId(), node.x(), node.y())).toList()
                        .equals(repeated.nodes().stream()
                                .map(node -> List.of(node.quest().questId(), node.x(), node.y())).toList()),
                "Layout is deterministic");

        var cyclic = new QuestLogSnapshot.GraphQuest(1, 100, 10, "Cycle A", "{}", true,
                false, false, false, 0, false, false, 0, List.of(2L), List.of(2L));
        var cyclicOther = new QuestLogSnapshot.GraphQuest(2, 100, 10, "Cycle B", "{}", true,
                false, false, false, 0, false, false, 1, List.of(1L), List.of(1L));
        var cyclicSnapshot = new QuestLogSnapshot(2, UUID.randomUUID(), false,
                List.of(new QuestLogSnapshot.Group(10, "Cycle", 0, List.of(
                        new QuestLogSnapshot.Chapter(100, 10, "Cycle", List.of(entry(1, 100), entry(2, 100)))))),
                Map.of(), Map.of(), Map.of(), "Book", "{}", List.of(cyclic, cyclicOther));
        var cyclicGraph = QuestFlowchartLayout.forChapter(cyclicSnapshot, 100);
        require(cyclicGraph.nodes().size() == 2 && cyclicGraph.edges().size() == 2,
                "Cycles remain finite and preserve each dependency edge");
        require(cyclicGraph.height() == QuestFlowchartLayout.VIEWPORT_HEIGHT
                        && cyclicGraph.initialScrollY() == 0,
                "A compact graph does not expose unnecessary vertical scrolling");
        require(cyclicGraph.verticalViewport().contentHeight() == QuestFlowchartLayout.VIEWPORT_HEIGHT
                        && cyclicGraph.contentWidth() == QuestFlowchartLayout.VIEWPORT_WIDTH,
                "Compact content uses the actual viewport without blank scroll ranges");

        var starIds = List.of(1L, 2L, 3L, 4L, 5L);
        var starQuests = starIds.stream().map(id -> quest(id, 100,
                id == 1 ? List.of() : List.of(1L), id == 1 ? starIds.subList(1, 5) : List.of(), id.intValue())).toList();
        var starSnapshot = new QuestLogSnapshot(1, UUID.randomUUID(), false,
                List.of(new QuestLogSnapshot.Group(10, "Star", 0, List.of(new QuestLogSnapshot.Chapter(
                        100, 10, "Star", starIds.stream().map(id -> entry(id, 100)).toList())))),
                Map.of(), Map.of(), Map.of(), "Book", "{}", starQuests);
        var star = QuestFlowchartLayout.forChapter(starSnapshot, 100);
        require(star.nodes().stream().mapToInt(QuestFlowchartLayout.Node::row).min().orElseThrow() == -2
                        && star.nodes().stream().mapToInt(QuestFlowchartLayout.Node::row).max().orElseThrow() == 1,
                "Regression fixture has more branches above the trunk than below");
        int starTop = star.nodes().stream().mapToInt(QuestFlowchartLayout.Node::y).min().orElseThrow();
        int starBottom = star.nodes().stream().mapToInt(QuestFlowchartLayout.Node::bottom).max().orElseThrow();
        require(star.initialScrollY() == 2
                        && starTop - star.initialScrollY() == star.initialScrollY() + QuestFlowchartLayout.VIEWPORT_HEIGHT - starBottom,
                "A fitting asymmetric chapter graph centers the overall visible bounds");
        require(star.verticalViewport().contentHeight() == QuestFlowchartLayout.VIEWPORT_HEIGHT,
                "A fitting graph does not expose a vertical scrollbar");

        var source = new QuestFlowchartLayout.Node(starQuests.get(0), 12, 12, 0, 0);
        var nearBranch = new QuestFlowchartLayout.Node(starQuests.get(1), 76, 54, 1, 1);
        var farBranch = new QuestFlowchartLayout.Node(starQuests.get(2), 140, 96, 2, 2);
        var shortEdge = new QuestFlowchartLayout.PositionedEdge(source, nearBranch);
        var longEdge = new QuestFlowchartLayout.PositionedEdge(source, farBranch);
        var forks = List.of(shortEdge, longEdge);
        var split = QuestFlowchartRouting.plan(List.of(source, nearBranch, farBranch), forks);
        require(!split.get(shortEdge).get(0).equals(split.get(longEdge).get(0)),
                "Equal-cost elbows leave by different sides to avoid a shared segment");
        var blocker = new QuestFlowchartLayout.Node(starQuests.get(3), 12, 54, 0, 1);
        var blocked = QuestFlowchartRouting.plan(List.of(source, nearBranch, farBranch, blocker), forks);
        require(blocked.get(shortEdge).get(0).equals(blocked.get(longEdge).get(0)),
                "A shared segment is preferable to routing through a node");

        // The reported quest opening has a 112px span, with both branches above the focused trunk.
        var reportedTrunk = new QuestFlowchartLayout.Node(starQuests.get(0), 76, 96, 1, 0);
        var reportedUpper = new QuestFlowchartLayout.Node(starQuests.get(1), 140, 12, 2, -2);
        var reported = new QuestFlowchartLayout.Graph(List.of(reportedTrunk, reportedUpper), List.of(),
                436, 220, 1L, 1L);
        require(reported.verticalViewport().equals(new QuestFlowchartLayout.VerticalViewport(-19, 174, -19))
                        && reported.initialScrollX() == 0,
                "Compact quest opening keeps 31px above and below the nodes without shifting the horizontal viewport");

        var focus = new QuestFlowchartLayout.Node(starQuests.get(0), 400, 71, 0, 0);
        var far = new QuestFlowchartLayout.Node(starQuests.get(starQuests.size() - 1), 800, 71, 1, 0);
        var focused = new QuestFlowchartLayout.Graph(List.of(focus, far), List.of(), 844, 174, 1L, 1L);
        require(focus.x() + QuestFlowchartLayout.NODE_WIDTH / 2d - focused.initialScrollX()
                        == QuestFlowchartLayout.VIEWPORT_WIDTH / 2d,
                "Quest focus uses the same viewport width as the dialog");

        var upper = new QuestFlowchartLayout.Node(starQuests.get(0), 12, 12, 0, -10);
        var outside = new QuestFlowchartLayout.Node(starQuests.get(starQuests.size() - 1), 400, 432, 1, 0);
        var hiddenTrunk = new QuestFlowchartLayout.Graph(List.of(upper, outside), List.of(), 440, 892, 1L, null);
        require(hiddenTrunk.initialScrollY() == 0, "An empty chapter viewport falls back to its visible anchor");
        var partialNode = new QuestFlowchartLayout.Node(starQuests.get(starQuests.size() - 1), 291, 432, 1, 0);
        var visibleTrunk = new QuestFlowchartLayout.Graph(List.of(upper, partialNode), List.of(), 440, 892, 1L, null);
        require(visibleTrunk.initialScrollY() == 298,
                "A tall chapter opening clamps trunk centering to the bottom visible margin");
        var upperFocus = new QuestFlowchartLayout.Graph(List.of(upper, partialNode), List.of(), 440, 892, 1L, 1L);
        require(upperFocus.initialScrollY() == 0, "Explicit quest focus still takes precedence");
        var lowerFocus = new QuestFlowchartLayout.Graph(List.of(upper, partialNode), List.of(), 440, 892, 5L, 5L);
        require(lowerFocus.initialScrollY() == 298 && lowerFocus.verticalViewport().contentHeight() == 472,
                "A focused task near the bottom cannot scroll beyond the visible bounds plus padding");

        var tallTop = new QuestFlowchartLayout.Node(starQuests.get(1), 140, 684, 2, -1);
        var tallFocus = new QuestFlowchartLayout.Node(starQuests.get(0), 12, 726, 0, 0);
        var tallBottom = new QuestFlowchartLayout.Node(starQuests.get(starQuests.size() - 1), 268, 1440, 4, 17);
        var tall = new QuestFlowchartLayout.Graph(List.of(tallTop, tallFocus, tallBottom), List.of(),
                628, 1480, 1L, 1L);
        var tallViewport = tall.verticalViewport();
        require(tallViewport.equals(new QuestFlowchartLayout.VerticalViewport(672, 808, 672))
                        && tallViewport.origin() + tallViewport.contentHeight() - QuestFlowchartLayout.VIEWPORT_HEIGHT == 1306,
                "A one-sided tall graph leaves 12px at both ends and clamps the opening to the top");

        var crossingGraph = QuestFlowchartLayout.forChapter(crossingSnapshot(), 100);
        require(adjacentLayerCrossings(crossingGraph) == 0,
                "Median sweeps remove crossings in an ordered branch graph");

        System.out.println("Quest flowchart layout checks PASS: scope, deduplication, edge direction, anchors, one-elbow routes, stability, cycles");
    }

    private static void checkQuestStates() {
        var cases = List.of(
                new StateCase(false, false, false, false, QuestLogSnapshot.QuestState.LOCKED),
                new StateCase(false, false, true, false, QuestLogSnapshot.QuestState.AVAILABLE),
                new StateCase(true, false, true, false, QuestLogSnapshot.QuestState.STARTED),
                new StateCase(false, true, false, false, QuestLogSnapshot.QuestState.COMPLETED),
                new StateCase(false, true, false, true, QuestLogSnapshot.QuestState.REWARD),
                new StateCase(true, true, true, true, QuestLogSnapshot.QuestState.REWARD));
        for (var test : cases) {
            var entry = new QuestLogSnapshot.Entry(1, 1, 100, "State", false, test.started(), test.completed(),
                    test.canStart(), 0, test.unclaimedRewards(), false, test.expected());
            var graphQuest = new QuestLogSnapshot.GraphQuest(1, 100, 10, "State", "{}", true,
                    test.started(), test.completed(), test.canStart(), 0, test.unclaimedRewards(), false,
                    0, List.of(), List.of(), test.expected());
            require(entry.state() == test.expected() && graphQuest.state() == test.expected(),
                    "Entry and graph snapshots share canonical QuestState " + test.expected());
        }
        boolean mismatchRejected = false;
        try {
            new QuestLogSnapshot.Entry(1, 1, 100, "Mismatch", false, false, false,
                    true, 0, false, false, QuestLogSnapshot.QuestState.LOCKED);
        } catch (IllegalArgumentException expected) {
            mismatchRejected = true;
        }
        require(mismatchRejected, "Snapshots reject a QuestState inconsistent with authoritative facts");
    }

    private record StateCase(boolean started, boolean completed, boolean canStart,
                             boolean unclaimedRewards, QuestLogSnapshot.QuestState expected) {}

    private static QuestLogSnapshot.Entry entry(long questId, long chapterId) {
        return new QuestLogSnapshot.Entry(questId, questId, chapterId, "Quest " + questId, false,
                false, false, true, 0, false, false);
    }

    private static QuestLogSnapshot.Entry linkedEntry(long questId, long chapterId) {
        return new QuestLogSnapshot.Entry(questId + 1000, questId, chapterId, "Quest " + questId, true,
                false, false, true, 0, false, false);
    }

    private static QuestLogSnapshot.GraphQuest quest(long id, long chapterId,
                                                       List<Long> dependencies, List<Long> dependants,
                                                       int order) {
        return new QuestLogSnapshot.GraphQuest(id, chapterId, 10, "Quest " + id, "{}", true,
                false, false, true, 0, false, false, order, dependencies, dependants);
    }

    private static List<Long> ids(QuestFlowchartLayout.Graph graph) {
        return graph.nodes().stream().map(node -> node.quest().questId()).sorted().toList();
    }

    private static QuestLogSnapshot crossingSnapshot() {
        List<Long> ids = List.of(1L, 2L, 3L, 4L, 5L, 10L, 11L, 12L, 13L, 14L, 15L, 16L, 17L);
        Map<Long, List<Long>> dependencies = Map.ofEntries(
                Map.entry(2L, List.of(1L)), Map.entry(3L, List.of(2L)),
                Map.entry(4L, List.of(3L)), Map.entry(5L, List.of(4L)),
                Map.entry(10L, List.of(1L)), Map.entry(11L, List.of(10L)),
                Map.entry(12L, List.of(2L)), Map.entry(13L, List.of(12L)),
                Map.entry(14L, List.of(3L)), Map.entry(15L, List.of(14L)),
                Map.entry(16L, List.of(2L)), Map.entry(17L, List.of(16L)));
        List<QuestLogSnapshot.Entry> entries = ids.stream().map(id -> entry(id, 100)).toList();
        List<QuestLogSnapshot.GraphQuest> quests = ids.stream().map(id -> new QuestLogSnapshot.GraphQuest(
                id, 100, 10, "Quest " + id, "{}", true, false, false, true, 0, false, false,
                ids.indexOf(id), dependencies.getOrDefault(id, List.of()),
                ids.stream().filter(target -> dependencies.getOrDefault(target, List.of()).contains(id)).toList())).toList();
        return new QuestLogSnapshot(3, UUID.randomUUID(), false,
                List.of(new QuestLogSnapshot.Group(10, "Graph", 0, List.of(
                        new QuestLogSnapshot.Chapter(100, 10, "Graph", entries)))),
                Map.of(), Map.of(), Map.of(), "Book", "{}", quests);
    }

    private static QuestLogSnapshot laneFixture() {
        List<Long> ids = List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L, 11L, 12L, 13L);
        Map<Long, List<Long>> dependencies = Map.ofEntries(
                Map.entry(2L, List.of(1L)), Map.entry(3L, List.of(2L)), Map.entry(4L, List.of(3L)),
                Map.entry(5L, List.of(4L)), Map.entry(6L, List.of(5L)),
                Map.entry(7L, List.of(1L)), Map.entry(8L, List.of(7L)), Map.entry(9L, List.of(8L)),
                Map.entry(10L, List.of(2L)), Map.entry(11L, List.of(10L)),
                Map.entry(12L, List.of(2L)), Map.entry(13L, List.of(12L)));
        var entries = ids.stream().map(id -> entry(id, 100)).toList();
        var quests = ids.stream().map(id -> new QuestLogSnapshot.GraphQuest(id, 100, 10,
                "Quest " + id, "{}", true, false, false, true, 0, false, false, ids.indexOf(id),
                dependencies.getOrDefault(id, List.of()), ids.stream()
                .filter(target -> dependencies.getOrDefault(target, List.of()).contains(id)).toList())).toList();
        return new QuestLogSnapshot(4, UUID.randomUUID(), false,
                List.of(new QuestLogSnapshot.Group(10, "Lanes", 0, List.of(
                        new QuestLogSnapshot.Chapter(100, 10, "Lanes", entries)))),
                Map.of(), Map.of(), Map.of(), "Book", "{}", quests);
    }

    private static long adjacentLayerCrossings(QuestFlowchartLayout.Graph graph) {
        long crossings = 0;
        for (int first = 0; first < graph.edges().size(); first++) {
            var a = graph.edges().get(first);
            for (int second = first + 1; second < graph.edges().size(); second++) {
                var b = graph.edges().get(second);
                if (a.from().layer() != b.from().layer() || a.to().layer() != b.to().layer()) continue;
                int fromOrder = Integer.compare(a.from().row(), b.from().row());
                int toOrder = Integer.compare(a.to().row(), b.to().row());
                if (fromOrder != 0 && toOrder != 0 && fromOrder != toOrder) crossings++;
            }
        }
        return crossings;
    }

    private static boolean isBorderCenter(QuestFlowchartRouting.Point point, QuestFlowchartLayout.Node node) {
        int centerX = node.x() + QuestFlowchartLayout.NODE_WIDTH / 2;
        int centerY = node.y() + QuestFlowchartLayout.NODE_HEIGHT / 2;
        return (point.x() == node.x() || point.x() == node.right()) && point.y() == centerY
                || (point.y() == node.y() || point.y() == node.bottom()) && point.x() == centerX;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
