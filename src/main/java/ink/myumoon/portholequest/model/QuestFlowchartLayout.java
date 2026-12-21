package ink.myumoon.portholequest.model;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Finite, stable left-to-right layout for the read-only quest dependency preview. */
public final class QuestFlowchartLayout {
    public static final String REVISION = "r34-branch-ports";
    public static final int VIEWPORT_WIDTH = 292;
    public static final int VIEWPORT_HEIGHT = 174;
    public static final int NODE_WIDTH = 28;
    public static final int NODE_HEIGHT = NODE_WIDTH;
    private static final int MARGIN = 12;
    private static final int COLUMN_GAP = 36;
    private static final int ROW_GAP = 14;
    private static final int COLUMN_STEP = NODE_WIDTH + COLUMN_GAP;
    private static final int ROW_STEP = NODE_HEIGHT + ROW_GAP;

    private QuestFlowchartLayout() {}

    public static Graph forChapter(QuestLogSnapshot snapshot, long chapterId) {
        return create(snapshot, chapterId, null);
    }

    public static Graph forQuest(QuestLogSnapshot snapshot, long chapterId, long questId) {
        return create(snapshot, chapterId, questId);
    }

    private static Graph create(QuestLogSnapshot snapshot, long chapterId, Long focusQuestId) {
        return create(select(snapshot, chapterId), focusQuestId);
    }

    /** Replace detached node state; keep positions and route point lists when topology is unchanged. */
    public static Graph refresh(Graph current, QuestLogSnapshot snapshot, long chapterId, Long focusQuestId) {
        Selection next = select(snapshot, chapterId);
        boolean sameTopology = current.nodes().size() == next.orderedIds().size()
                && current.edges().size() == next.edges().size();
        for (Node node : current.nodes()) {
            if (!next.selectedIds().contains(node.quest().questId())) sameTopology = false;
        }
        for (PositionedEdge edge : current.edges()) {
            if (!next.edges().contains(new Edge(edge.from().quest().questId(), edge.to().quest().questId()))) {
                sameTopology = false;
            }
        }
        if (!sameTopology) return create(next, focusQuestId);

        var nodes = new ArrayList<Node>(current.nodes().size());
        var nodeById = new HashMap<Long, Node>();
        boolean changed = false;
        for (Node node : current.nodes()) {
            QuestLogSnapshot.GraphQuest quest = next.available().get(node.quest().questId());
            Node updated = node.quest().equals(quest) ? node
                    : new Node(quest, node.x(), node.y(), node.layer(), node.row());
            nodes.add(updated);
            nodeById.put(quest.questId(), updated);
            changed |= updated != node;
        }
        if (!changed) return current;
        var edges = new ArrayList<PositionedEdge>(current.edges().size());
        var routes = new HashMap<PositionedEdge, List<QuestFlowchartRouting.Point>>();
        for (PositionedEdge edge : current.edges()) {
            var updated = new PositionedEdge(nodeById.get(edge.from().quest().questId()),
                    nodeById.get(edge.to().quest().questId()));
            edges.add(updated);
            routes.put(updated, current.route(edge));
        }
        return new Graph(nodes, edges, current.width(), current.height(), current.anchorQuestId(),
                current.verticalAnchorQuestId(), routes);
    }

    private record Selection(Map<Long, QuestLogSnapshot.GraphQuest> available, Set<Long> selectedIds,
                             List<Long> orderedIds, LinkedHashSet<Edge> edges) {}

    private static Selection select(QuestLogSnapshot snapshot, long chapterId) {
        Objects.requireNonNull(snapshot);
        Map<Long, QuestLogSnapshot.GraphQuest> available = new LinkedHashMap<>();
        snapshot.graphQuests().stream()
                .sorted(Comparator.comparingInt(QuestLogSnapshot.GraphQuest::stableOrder))
                .forEach(quest -> available.putIfAbsent(quest.questId(), quest));

        var chapterQuestIds = new LinkedHashSet<Long>();
        for (var group : snapshot.groups()) for (var chapter : group.chapters()) {
            if (chapter.id() == chapterId) {
                chapter.entries().forEach(entry -> chapterQuestIds.add(entry.questId()));
            }
        }

        var selected = new LinkedHashSet<Long>();
        for (long questId : chapterQuestIds) if (available.containsKey(questId)) selected.add(questId);
        for (long questId : List.copyOf(selected)) {
            QuestLogSnapshot.GraphQuest quest = available.get(questId);
            for (long dependency : quest.dependencyQuestIds()) {
                if (available.containsKey(dependency)) selected.add(dependency);
            }
            for (long dependant : quest.dependantQuestIds()) {
                if (available.containsKey(dependant)) selected.add(dependant);
            }
        }

        var orderedIds = selected.stream().sorted(Comparator
                .comparingInt((Long id) -> available.get(id).stableOrder())
                .thenComparingLong(Long::longValue)).toList();
        var edges = new LinkedHashSet<Edge>();
        for (long questId : orderedIds) {
            QuestLogSnapshot.GraphQuest quest = available.get(questId);
            for (long dependency : quest.dependencyQuestIds()) {
                if (selected.contains(dependency)) edges.add(new Edge(dependency, questId));
            }
            for (long dependant : quest.dependantQuestIds()) {
                if (selected.contains(dependant)) edges.add(new Edge(questId, dependant));
            }
        }

        return new Selection(available, selected, orderedIds, edges);
    }

    /** Only structural IDs cross the worker boundary. Members precede one-hop neighbours. */
    public record Shape(long chapter, List<Vertex> vertices) {
        public Shape { vertices = List.copyOf(vertices); }
    }

    public record Vertex(long id, boolean member, List<Long> parents, List<Long> children) {
        public Vertex {
            parents = List.copyOf(parents);
            children = List.copyOf(children);
        }
    }

    public record Position(long id, int x, int y, int layer, int row) {}
    public record Line(long from, long to, List<QuestFlowchartRouting.Point> points) {
        public Line { points = List.copyOf(points); }
    }

    public record Geometry(List<Position> positions, List<Line> lines, int width, int height, Long anchor) {
        public Geometry {
            positions = List.copyOf(positions);
            lines = List.copyOf(lines);
        }

        public int weight() {
            return positions.size() + lines.stream().mapToInt(line -> line.points().size()).sum();
        }

        /** Reuse routes verbatim. A visible neighbour of only a hidden member is excluded by select. */
        public Graph project(QuestLogSnapshot visible, long chapter, Long focus) {
            Selection view = select(visible, chapter);
            var nodes = new LinkedHashMap<Long, Node>();
            for (Position p : positions) {
                if (!view.selectedIds().contains(p.id())) continue;
                nodes.put(p.id(), new Node(view.available().get(p.id()), p.x(), p.y(), p.layer(), p.row()));
            }
            var edges = new ArrayList<PositionedEdge>();
            var routes = new HashMap<PositionedEdge, List<QuestFlowchartRouting.Point>>();
            for (Line line : lines) {
                if (!view.edges().contains(new Edge(line.from(), line.to()))) continue;
                var edge = new PositionedEdge(nodes.get(line.from()), nodes.get(line.to()));
                edges.add(edge);
                routes.put(edge, line.points());
            }
            Long active = nodes.containsKey(focus) ? focus : null;
            Long fallback = nodes.containsKey(anchor) ? anchor : visible.groups().stream()
                    .flatMap(group -> group.chapters().stream()).filter(c -> c.id() == chapter)
                    .flatMap(c -> c.entries().stream()).map(QuestLogSnapshot.Entry::questId)
                    .filter(nodes::containsKey).findFirst().orElse(null);
            return new Graph(List.copyOf(nodes.values()), edges, width, height,
                    active != null ? active : fallback, active, routes);
        }
    }

    public static Geometry compute(Shape shape) {
        var available = new LinkedHashMap<Long, QuestLogSnapshot.GraphQuest>();
        for (var v : shape.vertices()) {
            available.put(v.id(), new QuestLogSnapshot.GraphQuest(v.id(), shape.chapter(), 0, "", "",
                    false, false, false, false, 0, false, false, available.size(), v.parents(), v.children()));
        }
        var edges = new LinkedHashSet<Edge>();
        for (var v : shape.vertices()) {
            for (long id : v.parents()) if (available.containsKey(id)) edges.add(new Edge(id, v.id()));
            for (long id : v.children()) if (available.containsKey(id)) edges.add(new Edge(v.id(), id));
        }
        var graph = create(new Selection(available, available.keySet(), List.copyOf(available.keySet()), edges), null);
        return new Geometry(graph.nodes().stream().map(node -> new Position(node.quest().questId(),
                node.x(), node.y(), node.layer(), node.row())).toList(),
                graph.edges().stream().map(edge -> new Line(edge.from().quest().questId(),
                        edge.to().quest().questId(), graph.route(edge))).toList(),
                graph.width(), graph.height(), graph.anchorQuestId());
    }

    private static Graph create(Selection selection, Long focusQuestId) {
        var available = selection.available();
        var orderedIds = selection.orderedIds();
        var edges = selection.edges();
        var outgoing = new HashMap<Long, List<Long>>();
        var indegree = new HashMap<Long, Integer>();
        var layer = new HashMap<Long, Integer>();
        var stableOrder = new HashMap<Long, Integer>();
        var topoOrder = new ArrayList<Long>();
        for (int index = 0; index < orderedIds.size(); index++) {
            long id = orderedIds.get(index);
            indegree.put(id, 0);
            stableOrder.put(id, index);
        }
        edges = new LinkedHashSet<>(edges.stream().sorted(Comparator
                .comparingInt((Edge edge) -> stableOrder.get(edge.fromQuestId()))
                .thenComparingInt(edge -> stableOrder.get(edge.toQuestId()))).toList());
        for (Edge edge : edges) {
            outgoing.computeIfAbsent(edge.fromQuestId(), ignored -> new ArrayList<>()).add(edge.toQuestId());
            indegree.compute(edge.toQuestId(), (ignored, count) -> count + 1);
        }
        // FTBQ supplies both dependency and dependant lists; their traversal order must not
        // decide which equal-length path becomes the trunk. Use the declared task order.
        outgoing.values().forEach(children -> children.sort(Comparator.comparingInt(stableOrder::get)));

        var ready = new ArrayDeque<Long>();
        for (long id : orderedIds) {
            if (indegree.get(id) == 0) {
                layer.put(id, 0);
                ready.addLast(id);
            }
        }
        while (!ready.isEmpty()) {
            long parent = ready.removeFirst();
            topoOrder.add(parent);
            for (long child : outgoing.getOrDefault(parent, List.of())) {
                layer.merge(child, layer.get(parent) + 1, Math::max);
                int remaining = indegree.compute(child, (ignored, count) -> count - 1);
                if (remaining == 0) ready.addLast(child);
            }
        }

        int fallbackLayer = layer.values().stream().mapToInt(Integer::intValue).max().orElse(-1) + 1;
        var cyclicIds = new LinkedHashSet<Long>();
        for (long id : orderedIds) {
            if (!layer.containsKey(id)) {
                layer.put(id, fallbackLayer);
                cyclicIds.add(id);
            }
        }
        var mainTrunk = findMainTrunk(orderedIds, topoOrder, outgoing, cyclicIds);
        var incoming = new HashMap<Long, List<Long>>();
        for (Edge edge : edges) incoming.computeIfAbsent(edge.toQuestId(), ignored -> new ArrayList<>()).add(edge.fromQuestId());
        incoming.values().forEach(parents -> parents.sort(Comparator.comparingInt(stableOrder::get)));
        var rowById = assignRows(orderedIds, topoOrder, incoming, outgoing, mainTrunk,
                stableOrder, edges, layer);
        var columns = new HashMap<Integer, List<Long>>();
        for (long id : orderedIds) columns.computeIfAbsent(layer.get(id), ignored -> new ArrayList<>()).add(id);

        var nodes = new ArrayList<Node>();
        int canvasWidth = VIEWPORT_WIDTH;
        int canvasHeight = VIEWPORT_HEIGHT;
        int maxLayer = columns.keySet().stream().mapToInt(Integer::intValue).max().orElse(0);
        int maxSideCount = rowById.values().stream().mapToInt(row -> Math.abs(row)).max().orElse(0);
        canvasHeight = Math.max(canvasHeight, 2 * (MARGIN + NODE_HEIGHT / 2 + maxSideCount * ROW_STEP));
        for (int column = 0; column <= maxLayer; column++) {
            List<Long> rows = columns.getOrDefault(column, List.of());
            int x = MARGIN + column * COLUMN_STEP;
            int centerY = canvasHeight / 2 - NODE_HEIGHT / 2;
            for (long id : rows) {
                int row = rowById.get(id);
                int y = centerY + row * ROW_STEP;
                nodes.add(new Node(available.get(id), x, y, layer.get(id), row));
            }
            canvasWidth = Math.max(canvasWidth, x + NODE_WIDTH + MARGIN);
        }

        var nodeById = new HashMap<Long, Node>();
        nodes.forEach(node -> nodeById.put(node.quest().questId(), node));
        var graphEdges = edges.stream()
                .map(edge -> new PositionedEdge(nodeById.get(edge.fromQuestId()), nodeById.get(edge.toQuestId())))
                .filter(edge -> edge.from() != null && edge.to() != null)
                .toList();

        Long chapterAnchor = orderedIds.stream().filter(id -> layer.get(id) == 0).findFirst()
                .orElse(orderedIds.isEmpty() ? null : orderedIds.get(0));
        Long horizontalAnchor = focusQuestId != null && nodeById.containsKey(focusQuestId)
                ? focusQuestId : chapterAnchor;
        Long verticalAnchor = focusQuestId != null && nodeById.containsKey(focusQuestId) ? focusQuestId : null;
        return new Graph(nodes, graphEdges, canvasWidth, canvasHeight, horizontalAnchor, verticalAnchor);
    }

    private static Set<Long> findMainTrunk(List<Long> orderedIds, List<Long> topoOrder,
                                            Map<Long, List<Long>> outgoing, Set<Long> cyclicIds) {
        var longestFrom = new HashMap<Long, Integer>();
        var next = new HashMap<Long, Long>();
        for (int index = topoOrder.size() - 1; index >= 0; index--) {
            long id = topoOrder.get(index);
            int longest = 1;
            for (long child : outgoing.getOrDefault(id, List.of())) {
                if (!longestFrom.containsKey(child)) continue;
                int candidate = longestFrom.getOrDefault(child, 0) + 1;
                if (candidate > longest) {
                    longest = candidate;
                    next.put(id, child);
                }
            }
            longestFrom.put(id, longest);
        }

        Long start = orderedIds.stream().filter(id -> !cyclicIds.contains(id))
                .filter(id -> longestFrom.containsKey(id))
                .max(Comparator.<Long>comparingInt(longestFrom::get)
                        .thenComparing((left, right) -> Integer.compare(
                                orderedIds.indexOf(right), orderedIds.indexOf(left))))
                .orElse(null);
        var trunk = new LinkedHashSet<Long>();
        while (start != null && trunk.add(start)) start = next.get(start);
        return trunk;
    }

    /** A branch owns a side; its longest continuations own reusable horizontal lanes. */
    private static Map<Long, Integer> assignRows(List<Long> ids, List<Long> topoOrder,
            Map<Long, List<Long>> incoming, Map<Long, List<Long>> outgoing, Set<Long> trunk,
            Map<Long, Integer> order, Set<Edge> edges, Map<Long, Integer> layers) {
        var branches = branchPaths(ids, topoOrder, incoming, outgoing, trunk, order, layers);
        var scoring = new ScoringContext(ids, edges, layers);
        var rows = placeBranches(branches, incoming, outgoing, trunk, scoring);
        var currentScore = scoring.score(rows, null);
        if (currentScore.nodeHits() == 0 && currentScore.crossings() == 0) {
            return separateBranches(branches, rows, scoring);
        }
        // Two alternative insertion orders handle branches trapped on the wrong
        // sides. Ordinary trees take the first pass; this search stays bounded.
        var largestFirst = new ArrayList<>(branches);
        largestFirst.sort(Comparator.<List<List<Long>>>comparingInt(branch -> branch.stream().mapToInt(List::size).sum()).reversed());
        var smallestFirst = new ArrayList<>(largestFirst);
        java.util.Collections.reverse(smallestFirst);
        for (var insertionOrder : List.of(largestFirst, smallestFirst)) {
            // An identical ordered input starts from the same trunk and cannot win a strict tie.
            if (insertionOrder.equals(branches) || (insertionOrder != largestFirst && insertionOrder.equals(largestFirst))) continue;
            var candidate = placeBranches(insertionOrder, incoming, outgoing, trunk, scoring);
            var candidateScore = scoring.score(candidate, null);
            if (candidateScore.compareTo(currentScore) < 0) {
                rows = candidate;
                currentScore = candidateScore;
            }
        }
        return separateBranches(branches, rows, scoring);
    }

    // Only reconsider outgoing branches at a trunk merge. Mirroring preserves
    // the trunk, the canvas extent and all relative distances within the branch.
    private static Map<Long, Integer> separateBranches(List<List<List<Long>>> branches,
            RowAssignments rows, ScoringContext s) {
        var routes = s.routing;
        boolean ready = false;
        int attempts = 0;
        for (var branch : branches) {
            if (attempts >= 8) break;
            boolean conflict = false;
            search:
            for (var path : branch) for (long id : path) {
                int child = s.indices.get(id);
                for (int out : s.incident[child]) {
                    int joint = s.from[out];
                    if (s.to[out] != child || rows.values[joint] != 0) continue;
                    for (int in : s.incident[joint]) {
                        if (s.to[in] != joint || Integer.signum(rows.values[s.from[in]])
                                != Integer.signum(rows.values[child])) continue;
                        if (!ready) {
                            s.pixelRoutes(rows);
                            ready = true;
                        }
                        if (routes.sharesVerticalPort(in, out)) {
                            conflict = true;
                            break search;
                        }
                    }
                }
            }
            if (!conflict) continue;
            attempts++;
            var trial = new RowAssignments(s);
            trial.copyFrom(rows);
            for (var path : branch) for (long id : path) trial.values[s.indices.get(id)] *= -1;
            int hits = routes.nodeHits, crossings = routes.crossingCount;
            long shared = routes.sharedLength();
            ready = false;
            if (s.score(trial, null).overlaps() != 0) continue;
            s.pixelRoutes(trial);
            if (routes.nodeHits <= hits && routes.crossingCount <= crossings && routes.sharedLength() < shared) {
                rows = trial;
                ready = true;
            }
        }
        return rows.toMap();
    }

    private static RowAssignments placeBranches(List<List<List<Long>>> branches,
            Map<Long, List<Long>> incoming, Map<Long, List<Long>> outgoing, Set<Long> trunk,
            ScoringContext scoring) {
        var rows = new RowAssignments(scoring);
        for (long id : trunk) rows.put(id, 0);
        var candidate = new RowAssignments(scoring);
        var trial = new Trial(scoring, rows, candidate);
        var occupied = new CommittedGrid(scoring);
        var indexedBranches = new ArrayList<int[][]>(branches.size());
        for (var branch : branches) {
            int[][] lanes = new int[branch.size()][];
            for (int lane = 0; lane < lanes.length; lane++) lanes[lane] = scoring.indexPath(branch.get(lane));
            indexedBranches.add(lanes);
            LayoutScore bestScore = null;
            int bestSide = 0, bestOffset = 0;
            int span = span(rows);
            occupied.rebuild(rows, span);
            for (int side = -1; side <= 1; side += 2) for (int offset = 0; offset <= span; offset++) {
                // None of this branch's nodes have been placed yet.
                if (bestScore != null && bestScore.overlaps() == 0 && occupied.blocks(lanes, side, offset)) continue;
                trial.begin();
                try {
                    for (int lane = 0; lane < lanes.length; lane++) {
                        trial.set(lanes[lane], side * (offset + lane + 1));
                    }
                    var score = trial.score(bestScore);
                    if (bestScore == null || score.compareTo(bestScore) < 0) {
                        bestSide = side;
                        bestOffset = offset;
                        bestScore = score;
                    }
                } finally {
                    trial.rollback();
                }
            }
            trial.place(lanes, bestSide, bestOffset);
        }
        // Bounded local improvement: move or swap complete paths and flip whole
        // branches. Actual node/line geometry decides whether a lane can be reused.
        // No per-node crossing of the trunk, global rejection or permanent lane reservation.
        var paths = new ArrayList<List<Long>>();
        for (var branch : branches) for (var continuation : branch) {
            List<Long> path = null;
            Long previous = null;
            for (long id : continuation) {
                // Uninterrupted chains move together. At a real fork/merge the
                // continuation may change lanes if keeping it straight blocks a dependency.
                if (previous == null || outgoing.getOrDefault(previous, List.of()).size() != 1
                        || incoming.getOrDefault(id, List.of()).size() != 1
                        || incoming.getOrDefault(previous, List.of()).size() > 1
                        || outgoing.getOrDefault(id, List.of()).size() > 1) {
                    path = new ArrayList<>();
                    paths.add(path);
                }
                path.add(id);
                previous = id;
            }
        }
        int[][] segments = new int[paths.size()][];
        for (int i = 0; i < segments.length; i++) segments[i] = scoring.indexPath(paths.get(i));
        var bestScore = scoring.score(rows, null);
        occupied.rebuild(rows, span(rows));
        for (int pass = 0; pass < 4; pass++) {
            boolean improved = false;
            for (var branch : indexedBranches) {
                int side = Integer.signum(rows.values[branch[0][0]]);
                int inner = Integer.MAX_VALUE;
                for (int[] path : branch) for (int id : path) inner = Math.min(inner, Math.abs(rows.values[id]));
                int currentSpan = span(rows);
                for (int offset = 1 - inner; offset <= currentSpan; offset++) {
                    if (bestScore.overlaps() == 0 && occupied.blocksFlip(branch, rows, side, offset)) continue;
                    trial.begin();
                    try {
                        for (int[] path : branch) for (int id : path) {
                            trial.set(id, -side * (Math.abs(rows.values[id]) + offset));
                        }
                        var candidateScore = trial.score(bestScore);
                        if (candidateScore.compareTo(bestScore) < 0) {
                            trial.commit();
                            bestScore = candidateScore;
                            occupied.rebuild(rows, span(rows));
                            improved = true;
                            break;
                        }
                    } finally {
                        trial.rollback();
                    }
                }
            }
            for (int[] path : segments) {
                int current = rows.values[path[0]];
                int side = Integer.signum(current);
                int currentSpan = span(rows);
                for (int distance = 1; distance <= currentSpan + 1; distance++) {
                    int target = side * distance;
                    if (target == current) continue;
                    for (int insert = 0; insert <= 1; insert++) {
                        // Every segment moves as a unit. Insertion can free the target,
                        // so a blocked direct move must still try the second candidate.
                        if (insert == 0 && bestScore.overlaps() == 0 && occupied.blocks(path, target)) continue;
                        trial.begin();
                        try {
                            if (insert == 1) {
                                for (int[] other : segments) {
                                    int row = rows.values[other[0]];
                                    if (other != path && Integer.signum(row) == side && Math.abs(row) >= distance) {
                                        trial.set(other, row + side);
                                    }
                                }
                            }
                            trial.set(path, target);
                            var candidateScore = trial.score(bestScore);
                            if (candidateScore.compareTo(bestScore) < 0) {
                                trial.commit();
                                bestScore = candidateScore;
                                occupied.rebuild(rows, span(rows));
                                current = target;
                                improved = true;
                            }
                        } finally {
                            trial.rollback();
                        }
                    }
                }
            }
            for (int a = 0; a < segments.length; a++) for (int b = a + 1; b < segments.length; b++) {
                int[] first = segments[a], second = segments[b];
                int firstRow = rows.values[first[0]], secondRow = rows.values[second[0]];
                if (firstRow == secondRow || Integer.signum(firstRow) != Integer.signum(secondRow)) continue;
                trial.begin();
                try {
                    trial.set(first, secondRow);
                    trial.set(second, firstRow);
                    var candidateScore = trial.score(bestScore);
                    if (candidateScore.compareTo(bestScore) < 0) {
                        trial.commit();
                        bestScore = candidateScore;
                        occupied.rebuild(rows, span(rows));
                        improved = true;
                    }
                } finally {
                    trial.rollback();
                }
            }
            if (!improved) break;
        }
        compactRows(rows);
        return rows;
    }

    private static List<List<List<Long>>> branchPaths(List<Long> ids, List<Long> topoOrder,
            Map<Long, List<Long>> incoming, Map<Long, List<Long>> outgoing, Set<Long> trunk,
            Map<Long, Integer> order, Map<Long, Integer> layers) {
        var visited = new LinkedHashSet<>(trunk);
        var branches = new ArrayList<List<List<Long>>>();
        for (long start : ids) {
            if (!visited.add(start)) continue;
            var members = new LinkedHashSet<Long>();
            var pending = new ArrayDeque<Long>();
            pending.add(start);
            while (!pending.isEmpty()) {
                long id = pending.removeFirst();
                members.add(id);
                for (var neighbors : List.of(incoming.getOrDefault(id, List.of()), outgoing.getOrDefault(id, List.of()))) {
                    for (long neighbor : neighbors) {
                        // Same-column cyclic leftovers get a finite placement,
                        // without influencing the normal DAG's branch grouping.
                        if (!layers.get(id).equals(layers.get(neighbor)) && visited.add(neighbor)) pending.add(neighbor);
                    }
                }
            }
            var longest = new HashMap<Long, Integer>();
            for (int i = topoOrder.size() - 1; i >= 0; i--) {
                long id = topoOrder.get(i);
                if (!members.contains(id)) continue;
                longest.put(id, 1 + outgoing.getOrDefault(id, List.of()).stream().filter(members::contains)
                        .mapToInt(child -> longest.getOrDefault(child, 0)).max().orElse(0));
            }
            var starts = members.stream().sorted(Comparator.<Long>comparingInt(layers::get)
                    .thenComparing(Comparator.<Long>comparingInt(id -> longest.getOrDefault(id, 1)).reversed())
                    .thenComparingInt(order::get)).toList();
            var primaryParent = new HashMap<Long, Long>();
            for (long id : members) incoming.getOrDefault(id, List.of()).stream().filter(members::contains)
                    .min(Comparator.<Long>comparingInt(parent -> (int) outgoing.getOrDefault(parent, List.of())
                                    .stream().filter(members::contains).count()).thenComparingInt(order::get))
                    .ifPresent(parent -> primaryParent.put(id, parent));
            var assigned = new LinkedHashSet<Long>();
            var paths = new ArrayList<List<Long>>();
            for (long root : starts) {
                if (assigned.contains(root)) continue;
                var path = new ArrayList<Long>();
                Long current = root;
                while (current != null && assigned.add(current)) {
                    path.add(current);
                    final long parent = current;
                    current = outgoing.getOrDefault(current, List.of()).stream()
                            .filter(child -> members.contains(child) && !assigned.contains(child) && layers.get(child) > layers.get(parent)
                                    && primaryParent.getOrDefault(child, parent) == parent)
                            .min(Comparator.<Long>comparingInt(id -> longest.getOrDefault(id, 1)).reversed()
                                    .thenComparingInt(order::get)).orElse(null);
                }
                paths.add(path);
            }
            var backbone = new LinkedHashSet<>(trunk);
            var placedPaths = new ArrayList<List<Long>>();
            for (var path : paths) {
                var segment = new ArrayList<Long>();
                for (long id : path) {
                    segment.add(id);
                    if (outgoing.getOrDefault(id, List.of()).stream().anyMatch(backbone::contains)) {
                        placedPaths.add(segment);
                        segment = new ArrayList<>();
                    }
                }
                if (!segment.isEmpty()) placedPaths.add(segment);
                backbone.addAll(path);
            }
            paths = placedPaths;
            if (paths.size() > 1) paths.subList(1, paths.size()).sort(Comparator
                    .<List<Long>>comparingInt(path -> layers.get(path.get(0))).reversed()
                    .thenComparingInt(path -> order.get(path.get(0))));
            branches.add(paths);
        }
        return branches;
    }

    private static int span(RowAssignments rows) {
        int span = 0;
        for (int row : rows.values) if (row != RowAssignments.UNASSIGNED) span = Math.max(span, Math.abs(row));
        return span;
    }

    /** Close unused lanes without changing any node's side or vertical order. */
    private static void compactRows(RowAssignments rows) {
        var negative = Arrays.stream(rows.values).filter(row -> row != RowAssignments.UNASSIGNED && row < 0).boxed().distinct().sorted(Comparator.reverseOrder()).toList();
        var positive = Arrays.stream(rows.values).filter(row -> row > 0).boxed().distinct().sorted().toList();
        var packed = new HashMap<Integer, Integer>();
        packed.put(0, 0);
        for (int index = 0; index < negative.size(); index++) packed.put(negative.get(index), -index - 1);
        for (int index = 0; index < positive.size(); index++) packed.put(positive.get(index), index + 1);
        for (int index = 0; index < rows.values.length; index++) {
            if (rows.values[index] != RowAssignments.UNASSIGNED) rows.values[index] = packed.get(rows.values[index]);
        }
    }

    /** Only row numbers vary between candidates; topology and ID lookup are shared. */
    private static final class RowAssignments {
        static final int UNASSIGNED = Integer.MIN_VALUE;
        private final ScoringContext context;
        private int[] values;

        RowAssignments(ScoringContext context) {
            this.context = context;
            values = new int[context.ids.size()];
            Arrays.fill(values, UNASSIGNED);
        }

        void copyFrom(RowAssignments source) {
            System.arraycopy(source.values, 0, values, 0, values.length);
        }

        void swap(RowAssignments other) {
            int[] previous = values;
            values = other.values;
            other.values = previous;
        }

        void put(long id, int row) { values[context.indices.get(id)] = row; }

        Map<Long, Integer> toMap() {
            var result = new HashMap<Long, Integer>();
            for (int index = 0; index < values.length; index++) {
                if (values[index] != UNASSIGNED) result.put(context.ids.get(index), values[index]);
            }
            return result;
        }
    }

    /** Separate from trial scoring. Reject only collisions with stationary nodes. */
    private static final class CommittedGrid {
        private final ScoringContext scoring;
        private final QuestFlowchartRouting.Grid grid = new QuestFlowchartRouting.Grid();
        private boolean valid;

        CommittedGrid(ScoringContext scoring) { this.scoring = scoring; }

        void rebuild(RowAssignments rows, int span) {
            valid = grid.reset(scoring.maxColumn, -span, span);
            if (!valid) return;
            for (int i = 0; i < rows.values.length; i++) {
                int row = rows.values[i];
                if (row != RowAssignments.UNASSIGNED && grid.add(scoring.layers[i], row)) {
                    valid = false;
                    return;
                }
            }
        }

        boolean blocks(int[] path, int target) {
            if (!valid) return false;
            for (int id : path) if (grid.contains(scoring.layers[id], target)) return true;
            return false;
        }

        boolean blocks(int[][] lanes, int side, int offset) {
            for (int lane = 0; lane < lanes.length; lane++) {
                if (blocks(lanes[lane], side * (offset + lane + 1))) return true;
            }
            return false;
        }

        boolean blocksFlip(int[][] branch, RowAssignments rows, int side, int offset) {
            if (!valid) return false;
            // All paths in a branch stay on the same side until flipped together.
            for (int[] path : branch) for (int id : path) {
                int target = -side * (Math.abs(rows.values[id]) + offset);
                if (grid.contains(scoring.layers[id], target)) return true;
            }
            return false;
        }
    }

    /**
     * Trial deltas are relative to the last accepted layout, never to the
     * preceding trial. Rebuild only on acceptance; never seed from a short-
     * circuited LayoutScore, which need not contain the true secondary costs.
     */
    private static final class Trial {
        private static final int NONE = RowAssignments.UNASSIGNED;
        private final ScoringContext s;
        private final RowAssignments base, candidate;
        private final int[] changed, nodeStamp, edgeStamp, radii;
        private int[] counts;
        private int window;
        private final QuestFlowchartRouting.Grid grid = new QuestFlowchartRouting.Grid();
        private final int radius, width;
        private int generation, size, span, distance, length, inward, overlaps;
        private boolean enabled, inRange, indexed;
        private final QuestFlowchartRouting.HitIndex index;

        Trial(ScoringContext s, RowAssignments base, RowAssignments candidate) {
            this.s = s;
            this.base = base;
            this.candidate = candidate;
            int n = s.ids.size();
            changed = new int[n];
            nodeStamp = new int[n];
            edgeStamp = new int[s.from.length];
            width = s.maxColumn + 1;
            radius = n;
            index = new QuestFlowchartRouting.HitIndex(s.from, s.to, s.layers, s.incident, width);
            radii = new int[radius + 1];
            candidate.copyFrom(base);
            rebuild();
        }

        private void rebuild() {
            indexed = false;
            rebuildGrid();
            if (enabled) {
                if (overlaps == 0) indexed = index.rebuild(grid, base.values, span);
                return;
            }
            // Wide committed rows can exceed the delta window. Reuse the inactive trial
            // grid to seed the index; full scoring uses ScoringContext's separate grid.
            int extent = span(base);
            if (!grid.reset(s.maxColumn, -extent, extent)) return;
            for (int i = 0; i < base.values.length; i++) {
                int row = base.values[i];
                if (row != NONE && grid.add(s.layers[i], row)) return;
            }
            indexed = index.rebuild(grid, base.values, extent);
        }

        private void rebuildGrid() {
            // Long chains can have hundreds of columns but only one occupied
            // row. Grow with committed height, not with speculative outliers.
            int height = span(base);
            // In a narrow fan, trial rows often go beyond the current span.
            // Keeping the full height is cheap there and avoids dense rescoring.
            int needed = width <= 8 ? radius : (int) Math.min(radius, Math.max(8L, 2L * height + 1));
            if (counts == null || height >= window && needed > window) {
                long cells = (2L * needed + 1) * width;
                if (cells > 1_048_576) {
                    enabled = false;
                    return;
                }
                window = needed;
                counts = new int[(int) cells];
            } else {
                Arrays.fill(counts, 0);
            }
            enabled = height <= window && grid.reset(s.maxColumn, -window, window);
            if (!enabled) return;
            Arrays.fill(radii, 0);
            span = distance = length = inward = overlaps = 0;
            for (int i = 0; i < base.values.length; i++) {
                int row = base.values[i];
                if (row == NONE) continue;
                occupy(i, row, 1);
                span = Math.max(span, Math.abs(row));
                distance += Math.abs(row);
            }
            for (int e = 0; e < s.from.length; e++) {
                int a = base.values[s.from[e]], b = base.values[s.to[e]];
                if (a == NONE || b == NONE) continue;
                length += Math.abs(a - b);
                inward += bend(e, a, b);
            }
        }

        private int bend(int edge, int a, int b) {
            return b != 0 && s.parentCounts[s.to[edge]] == 1
                    ? Math.max(0, Math.abs(a) - Math.abs(b)) : 0;
        }

        private void occupy(int id, int row, int delta) {
            if (row == NONE) return;
            radii[Math.abs(row)] += delta;
            int col = s.layers[id], cell = (row + window) * width + col;
            if (delta > 0) {
                if (counts[cell]++ == 0) grid.add(col, row);
                else overlaps++;
            } else {
                if (--counts[cell] == 0) grid.remove(col, row);
                else overlaps--;
            }
        }

        // Branch placement evaluates every option against the same baseline.
        // The winning (side, offset) fully describes the change.
        void place(int[][] lanes, int side, int offset) {
            for (int lane = 0; lane < lanes.length; lane++) {
                int row = side * (offset + lane + 1);
                for (int id : lanes[lane]) base.values[id] = candidate.values[id] = row;
            }
            rebuild();
        }

        void commit() {
            base.swap(candidate);
            rebuild();
        }

        // After a swap the old base becomes scratch. In either case only
        // touched entries can differ from the newly committed layout.
        void rollback() {
            if (size > radius / 4) {
                candidate.copyFrom(base);
            } else {
                for (int i = 0; i < size; i++) {
                    int id = changed[i];
                    candidate.values[id] = base.values[id];
                }
            }
            size = 0;
        }

        void begin() {
            size = 0;
            inRange = enabled;
            if (++generation == 0) {
                Arrays.fill(nodeStamp, 0);
                Arrays.fill(edgeStamp, 0);
                generation = 1;
            }
        }

        void set(int[] path, int row) {
            for (int id : path) set(id, row);
        }

        void set(int id, int row) {
            if (candidate.values[id] == row) return;
            if (nodeStamp[id] != generation) {
                nodeStamp[id] = generation;
                changed[size++] = id;
            }
            candidate.values[id] = row;
            if (Math.abs(row) > window) inRange = false;
        }

        private void move(int[] before, int[] after) {
            for (int i = 0; i < size; i++) occupy(changed[i], before[changed[i]], -1);
            for (int i = 0; i < size; i++) occupy(changed[i], after[changed[i]], 1);
        }

        LayoutScore score(LayoutScore incumbent) {
            s.trial = this;
            try {
                return evaluateTrial(incumbent);
            } finally {
                s.trial = null;
            }
        }

        private LayoutScore evaluateTrial(LayoutScore incumbent) {
            if (!inRange || size > radius / 4) return s.score(candidate, incumbent);
            int[] old = base.values, rows = candidate.values;
            int d = distance, len = length, in = inward, extent = span;
            for (int i = 0; i < size; i++) {
                int id = changed[i];
                int next = Math.abs(rows[id]);
                d += next - (old[id] == NONE ? 0 : Math.abs(old[id]));
                extent = Math.max(extent, next);
                for (int e : s.incident[id]) {
                    if (edgeStamp[e] == generation) continue;
                    edgeStamp[e] = generation;
                    int a = s.from[e], b = s.to[e];
                    if (old[a] != NONE && old[b] != NONE) {
                        len -= Math.abs(old[a] - old[b]);
                        in -= bend(e, old[a], old[b]);
                    }
                    if (rows[a] != NONE && rows[b] != NONE) {
                        len += Math.abs(rows[a] - rows[b]);
                        in += bend(e, rows[a], rows[b]);
                    }
                }
            }
            move(old, rows);
            try {
                while (extent > 0 && radii[extent] == 0) extent--;
                var lower = new LayoutScore(0, 0, 0, extent, in, d, len);
                if (incumbent != null && lower.compareTo(incumbent) >= 0) return lower;
                if (overlaps > 0) return new LayoutScore(overlaps, 0, 0, 0, 0, 0, 0);
                // A dense fallback may have left arbitrary activity flags.
                for (int i = 0; i < rows.length; i++) s.routing.active[i] = rows[i] != NONE;
                return s.route(grid, rows, incumbent, extent, in, d, len);
            } finally {
                move(rows, old);
            }
        }
    }

    /** Local to one fixed topology. Only row order matters for grid hits and strict crossings. */
    static final class RouteCache {
        private static final int CAPACITY = 32;
        // Keys, masks, prefix counts and slot metadata together stay below 1 MiB.
        private static final int MAX_NODES = 7000;
        private final int[] key, keys, hashes = new int[CAPACITY];
        private final long[] values = new long[CAPACITY];
        private final int[] order = new int[CAPACITY];
        private int count, hash;
        private final int[] masks, prefix;

        RouteCache(int size) {
            key = new int[size];
            keys = new int[size * CAPACITY];
            masks = new int[size + 1];
            prefix = new int[size + 1];
        }

        // Count distinct rows below each coordinate. Include zero even if it is unoccupied.
        private void normalize(int[] rows) {
            int offset = key.length * 16;
            Arrays.fill(masks, 0);
            masks[offset >>> 5] = 1 << offset;
            for (int row : rows) {
                if (row == RowAssignments.UNASSIGNED) continue;
                if (row < -offset || row > offset) {
                    normalizeWide(rows);
                    return;
                }
                int bit = offset + row;
                masks[bit >>> 5] |= 1 << bit;
            }
            int total = 0;
            for (int word = 0; word < masks.length; word++) {
                prefix[word] = total;
                total += Integer.bitCount(masks[word]);
            }
            int zero = rank(offset);
            for (int i = 0; i < rows.length; i++) {
                int row = rows[i];
                key[i] = row == RowAssignments.UNASSIGNED ? row : rank(offset + row) - zero;
            }
        }

        private int rank(int bit) {
            int word = bit >>> 5;
            return prefix[word] + Integer.bitCount(masks[word] & ((1 << bit) - 1));
        }

        // Reuse prefix as sorting scratch for unusually large gaps.
        private void normalizeWide(int[] rows) {
            int n = 0;
            prefix[n++] = 0;
            for (int row : rows) if (row != RowAssignments.UNASSIGNED) prefix[n++] = row;
            Arrays.sort(prefix, 0, n);
            int unique = 1;
            for (int i = 1; i < n; i++) {
                if (prefix[i] != prefix[unique - 1]) prefix[unique++] = prefix[i];
            }
            int zero = Arrays.binarySearch(prefix, 0, unique, 0);
            for (int i = 0; i < rows.length; i++) {
                key[i] = rows[i] == RowAssignments.UNASSIGNED ? rows[i]
                        : Arrays.binarySearch(prefix, 0, unique, rows[i]) - zero;
            }
        }

        long lookup(int[] rows) {
            normalize(rows);
            hash = Arrays.hashCode(key);
            for (int i = 0; i < count; i++) {
                int slot = order[i];
                if (hashes[slot] != hash) continue;
                int start = slot * key.length;
                if (!Arrays.equals(key, 0, key.length, keys, start, start + key.length)) continue;
                promote(i, slot);
                return values[slot];
            }
            return -1L;
        }

        // Called only after a miss followed by a complete evaluation.
        void store(int hits, int crossings) {
            int slot = count < CAPACITY ? count++ : order[CAPACITY - 1];
            System.arraycopy(key, 0, keys, slot * key.length, key.length);
            hashes[slot] = hash;
            values[slot] = ((long) hits << 32) | (crossings & 0xffffffffL);
            promote(count - 1, slot);
        }

        private void promote(int index, int slot) {
            System.arraycopy(order, 0, order, 1, index);
            order[0] = slot;
        }
    }

    /** Shared immutable topology and reusable geometry for one layout search. */
    private static final class ScoringContext {
        private RouteCache cache;
        private Trial trial;
        private final List<Long> ids;
        private final Map<Long, Integer> indices = new HashMap<>();
        private final int[] layers, from, to, parentCounts;
        private final int[][] incident;
        private final long[] occupied;
        private final QuestFlowchartRouting.Grid grid = new QuestFlowchartRouting.Grid();
        private int maxColumn;
        private final QuestFlowchartRouting.Workspace routing;

        ScoringContext(List<Long> ids, Set<Edge> edges, Map<Long, Integer> layers) {
            this.ids = ids;
            this.layers = new int[ids.size()];
            parentCounts = new int[ids.size()];
            occupied = new long[ids.size()];
            for (int index = 0; index < ids.size(); index++) {
                indices.put(ids.get(index), index);
                this.layers[index] = layers.get(ids.get(index));
            }
            from = new int[edges.size()];
            to = new int[edges.size()];
            int index = 0;
            for (var edge : edges) {
                from[index] = indices.get(edge.fromQuestId());
                to[index] = indices.get(edge.toQuestId());
                parentCounts[to[index]]++;
                index++;
            }
            int[] degree = new int[ids.size()];
            for (int e = 0; e < from.length; e++) {
                degree[from[e]]++;
                degree[to[e]]++;
            }
            incident = new int[ids.size()][];
            for (int i = 0; i < degree.length; i++) incident[i] = new int[degree[i]];
            for (int e = 0; e < from.length; e++) {
                incident[from[e]][--degree[from[e]]] = e;
                incident[to[e]][--degree[to[e]]] = e;
            }
            routing = new QuestFlowchartRouting.Workspace(ids.size(), from, to);
            routing.indexColumns(this.layers);
            for (index = 0; index < ids.size(); index++) {
                maxColumn = Math.max(maxColumn, this.layers[index]);
                routing.x[index] = this.layers[index] * COLUMN_STEP;
            }
        }

        void pixelRoutes(RowAssignments rows) {
            Arrays.fill(routing.active, true);
            for (int i = 0; i < ids.size(); i++) routing.y[i] = rows.values[i] * ROW_STEP;
            routing.evaluate(Integer.MAX_VALUE);
            routing.reduceOverlap();
        }

        int[] indexPath(List<Long> path) {
            int[] result = new int[path.size()];
            for (int i = 0; i < result.length; i++) result[i] = indices.get(path.get(i));
            return result;
        }

        private LayoutScore route(QuestFlowchartRouting.Grid occupancy, int[] rows, LayoutScore incumbent,
                int span, int inward, int distance, int length) {
            int limit = incumbent == null || incumbent.overlaps() > 0 ? Integer.MAX_VALUE : incumbent.nodeHits();
            if (rows.length <= RouteCache.MAX_NODES) {
                if (cache == null) cache = new RouteCache(rows.length);
                long cached = cache.lookup(rows);
                if (cached != -1L) {
                    int hits = (int) (cached >>> 32);
                    if (hits > limit) return new LayoutScore(0, limit + 1, 0, span, inward, distance, length);
                    return new LayoutScore(0, hits, (int) cached, span, inward, distance, length);
                }
            }
            QuestFlowchartRouting.HitIndex reuse = null;
            if (trial != null && trial.indexed && rows.length <= RouteCache.MAX_NODES
                    && trial.index.prepare(trial.base.values, rows, trial.changed, trial.size)) {
                reuse = trial.index;
            }
            if (!routing.evaluate(limit, occupancy, layers, rows, reuse)) {
                return new LayoutScore(0, limit + 1, 0, span, inward, distance, length);
            }
            if (cache != null) cache.store(routing.nodeHits, routing.crossingCount);
            return new LayoutScore(0, routing.nodeHits, routing.crossingCount, span, inward, distance, length);
        }

        LayoutScore score(RowAssignments assignment, LayoutScore incumbent) {
            int[] rows = assignment.values;
            int span = 0, distance = 0, occupiedCount = 0;
            for (int index = 0; index < ids.size(); index++) {
                int row = assignment.values[index];
                routing.active[index] = row != RowAssignments.UNASSIGNED;
                if (!routing.active[index]) continue;
                routing.y[index] = row * ROW_STEP;
                span = Math.max(span, Math.abs(row));
                distance += Math.abs(row);
                occupied[occupiedCount++] = ((long) layers[index] << 32) | (row & 0xffffffffL);
            }
            int inward = 0, length = 0;
            for (int edge = 0; edge < from.length; edge++) {
                int a = from[edge], b = to[edge];
                if (!routing.active[a] || !routing.active[b]) continue;
                length += Math.abs(rows[a] - rows[b]);
                if (rows[b] != 0 && parentCounts[b] == 1) {
                    inward += Math.max(0, Math.abs(rows[a]) - Math.abs(rows[b]));
                }
            }
            var lowerBound = new LayoutScore(0, 0, 0, span, inward, distance, length);
            if (incumbent != null && lowerBound.compareTo(incumbent) >= 0) return lowerBound;
            if (grid.reset(maxColumn, -span, span)) {
                int overlaps = 0;
                for (int i = 0; i < rows.length; i++) {
                    if (routing.active[i] && grid.add(layers[i], rows[i])) overlaps++;
                }
                if (overlaps > 0) return new LayoutScore(overlaps, 0, 0, 0, 0, 0, 0);
                return route(grid, rows, incumbent, span, inward, distance, length);
            }
            // Bound scratch memory on unusually large, sparse grids.
            Arrays.sort(occupied, 0, occupiedCount);
            int overlaps = 0;
            for (int index = 1; index < occupiedCount; index++) {
                if (occupied[index] == occupied[index - 1]) overlaps++;
            }
            if (overlaps > 0) return new LayoutScore(overlaps, 0, 0, 0, 0, 0, 0);
            int maxHits = incumbent == null || incumbent.overlaps() > 0 ? Integer.MAX_VALUE : incumbent.nodeHits();
            if (!routing.evaluate(maxHits)) return new LayoutScore(0, maxHits + 1, 0, span, inward, distance, length);
            return new LayoutScore(0, routing.nodeHits, routing.crossingCount, span, inward, distance, length);
        }
    }

    private record LayoutScore(int overlaps, int nodeHits, int crossings, int span, int inward, int distance, int length)
            implements Comparable<LayoutScore> {
        @Override public int compareTo(LayoutScore other) {
            int result = Integer.compare(overlaps, other.overlaps);
            if (result == 0) result = Integer.compare(nodeHits, other.nodeHits);
            if (result == 0) result = Integer.compare(crossings, other.crossings);
            if (result == 0) result = Integer.compare(span, other.span);
            if (result == 0) result = Integer.compare(inward, other.inward);
            if (result == 0) result = Integer.compare(distance, other.distance);
            if (result == 0) result = Integer.compare(length, other.length);
            return result;
        }
    }

    public record Node(QuestLogSnapshot.GraphQuest quest, int x, int y, int layer, int row) {
        public int right() { return x + NODE_WIDTH; }
        public int bottom() { return y + NODE_HEIGHT; }
    }

    public record PositionedEdge(Node from, Node to) {}

    private record Edge(long fromQuestId, long toQuestId) {}

    public record VerticalViewport(int origin, int contentHeight, double initialScroll) {}

    public record Graph(List<Node> nodes, List<PositionedEdge> edges, int width, int height,
                        Long anchorQuestId, Long verticalAnchorQuestId,
                        Map<PositionedEdge, List<QuestFlowchartRouting.Point>> routes) {
        public Graph(List<Node> nodes, List<PositionedEdge> edges, int width, int height,
                     Long anchorQuestId, Long verticalAnchorQuestId) {
            this(nodes, edges, width, height, anchorQuestId, verticalAnchorQuestId, QuestFlowchartRouting.plan(nodes, edges));
        }
        public Graph {
            nodes = List.copyOf(nodes);
            edges = List.copyOf(edges);
            routes = Map.copyOf(routes);
        }

        public List<QuestFlowchartRouting.Point> route(PositionedEdge edge) {
            return routes.get(edge);
        }

        public Node node(long questId) {
            return nodes.stream().filter(node -> node.quest().questId() == questId).findFirst().orElse(null);
        }

        public double initialScrollX() {
            Node anchor = anchorQuestId == null ? null : node(anchorQuestId);
            if (anchor == null) return 0;
            return clamp(anchor.x() + NODE_WIDTH / 2d - VIEWPORT_WIDTH / 2d, 0, contentWidth() - VIEWPORT_WIDTH);
        }

        public double initialScrollY() {
            return verticalViewport().initialScroll();
        }

        public VerticalViewport verticalViewport() {
            if (nodes.isEmpty()) return new VerticalViewport(0, VIEWPORT_HEIGHT, 0);

            int top = Integer.MAX_VALUE;
            int bottom = Integer.MIN_VALUE;
            for (Node node : nodes) {
                top = Math.min(top, node.y());
                bottom = Math.max(bottom, node.bottom());
            }
            if (bottom - top <= VIEWPORT_HEIGHT) {
                // Keep graph coordinates intact, even when centering requires a negative viewport origin.
                int origin = Math.floorDiv(top + bottom - VIEWPORT_HEIGHT, 2);
                return new VerticalViewport(origin, VIEWPORT_HEIGHT, origin);
            }

            int origin = top - MARGIN;
            int contentHeight = bottom + MARGIN - origin;
            int maxScroll = bottom + MARGIN - VIEWPORT_HEIGHT;
            Long target = verticalAnchorQuestId;
            if (target == null) {
                double centered = clamp(height / 2d - VIEWPORT_HEIGHT / 2d, origin, maxScroll);
                if (anchorQuestId == null) return new VerticalViewport(origin, contentHeight, centered);
                // Keep the trunk centered unless filtering left the initial viewport empty.
                int x = (int) Math.round(initialScrollX());
                int y = (int) Math.round(centered);
                for (Node n : nodes) {
                    if (n.right() > x && n.x() < x + VIEWPORT_WIDTH
                            && n.bottom() > y && n.y() < y + VIEWPORT_HEIGHT) {
                        return new VerticalViewport(origin, contentHeight, centered);
                    }
                }
                target = anchorQuestId;
            }
            Node anchor = node(target);
            double scroll = anchor == null ? origin
                    : clamp(anchor.y() + NODE_HEIGHT / 2d - VIEWPORT_HEIGHT / 2d, origin, maxScroll);
            return new VerticalViewport(origin, contentHeight, scroll);
        }

        public int contentWidth() {
            return Math.max(VIEWPORT_WIDTH, nodes.stream().mapToInt(Node::right).max().orElse(0) + MARGIN);
        }

        private static double clamp(double value, double min, double max) {
            return Math.max(min, Math.min(max, value));
        }
    }
}
