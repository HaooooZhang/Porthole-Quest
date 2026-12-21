package ink.myumoon.portholequest.model;

import java.util.*;
import static ink.myumoon.portholequest.model.QuestFlowchartLayout.*;

public final class GeometryDiff {
    private static boolean mutate;

    public static void main(String[] args) {
        mutate = args.length > 0;
        scenario("empty", List.of());
        scenario("single", List.of(new Vertex(1, true, List.of(), List.of())));
        scenario("cycle-link-external", List.of(
                new Vertex(1, true, List.of(3L, 3L, 4L), List.of(2L)),
                new Vertex(2, true, List.of(1L), List.of(3L)),
                new Vertex(3, true, List.of(2L), List.of(1L)),
                new Vertex(4, false, List.of(), List.of(1L))));
        for (int size : new int[]{8, 16, 24}) for (int density : new int[]{1, 4}) {
            for (int seed = 0; seed < (System.getenv("FLOWCHART_DIFF_QUICK") == null ? 100 : 2); seed++) {
                var random = new Random(seed);
                var vertices = new ArrayList<Vertex>();
                for (long id = 1; id <= size; id++) {
                    var parents = new LinkedHashSet<Long>();
                    int count = id == 1 ? 0 : random.nextInt(density + 1);
                    while (parents.size() < Math.min(id - 1, count)) {
                        parents.add(1 + random.nextLong(id - 1));
                    }
                    vertices.add(new Vertex(id, true, List.copyOf(parents), List.of()));
                }
                String label = size + "/" + density + "/" + seed;
                var shape = new Shape(1, vertices);
                System.out.println("CASE " + label);
                geometry(label, compute(shape));
                Collections.shuffle(vertices, new Random(seed));
                System.out.println("CASE " + label + "/shuffled");
                geometry(label + "/shuffled", compute(new Shape(1, vertices)));
            }
        }
    }

    private static void scenario(String label, List<Vertex> vertices) {
        System.out.println("CASE " + label);
        var geometry = compute(new Shape(1, vertices));
        geometry(label, geometry);
        var full = snapshot(vertices, 0, false);
        var updated = snapshot(vertices, 0, true);
        var hidden = snapshot(vertices, 2, true);
        graph(label + "/project", geometry.project(full, 1, 2L));
        graph(label + "/hidden", geometry.project(hidden, 1, 2L));
        graph(label + "/chapter", forChapter(full, 1));
        var focused = forQuest(full, 1, 2);
        graph(label + "/quest", focused);
        graph(label + "/refresh", refresh(focused, updated, 1, 2L));
        graph(label + "/refresh-hidden", refresh(focused, hidden, 1, 2L));
    }

    private static QuestLogSnapshot snapshot(List<Vertex> vertices, long hidden, boolean started) {
        var quests = new ArrayList<QuestLogSnapshot.GraphQuest>();
        var entries = new ArrayList<QuestLogSnapshot.Entry>();
        for (Vertex v : vertices) {
            if (v.id() == hidden) continue;
            quests.add(new QuestLogSnapshot.GraphQuest(v.id(), v.member() ? 1 : 2, 1, "quest", "",
                    false, started, false, true, started ? 50 : 0, false, false, quests.size(),
                    v.parents(), v.children()));
            if (v.member()) entries.add(new QuestLogSnapshot.Entry(v.id(), v.id(), 1, "entry", false,
                    started, false, true, started ? 50 : 0, false, false));
        }
        if (!entries.isEmpty()) {
            long id = entries.getFirst().questId();
            entries.add(new QuestLogSnapshot.Entry(100, id, 1, "link", true,
                    started, false, true, started ? 50 : 0, false, false));
        }
        var chapter = new QuestLogSnapshot.Chapter(1, 1, "chapter", entries);
        var groups = List.of(new QuestLogSnapshot.Group(1, "group", 0, List.of(chapter)));
        return new QuestLogSnapshot(1, new UUID(0, 1), false, groups, Map.of(), Map.of(), Map.of(),
                "book", "", quests);
    }

    private static void geometry(String label, Geometry g) {
        System.out.printf("%s %d %d %s%n", label, g.width(), g.height(), g.anchor());
        for (var node : g.positions()) System.out.println(node);
        for (var line : g.lines()) {
            if (mutate && line.points().size() == 3) {
                var points = new ArrayList<>(line.points());
                var elbow = points.get(1);
                points.set(1, new QuestFlowchartRouting.Point(elbow.x() + 1, elbow.y()));
                line = new Line(line.from(), line.to(), points);
                mutate = false;
            }
            System.out.println(line);
        }
    }

    private static void graph(String label, Graph g) {
        System.out.printf("%s %d %d %s %s %s %s %d %d%n", label, g.width(), g.height(),
                g.anchorQuestId(), g.verticalAnchorQuestId(), g.initialScrollX(), g.initialScrollY(),
                g.contentWidth(), g.contentHeight());
        for (var node : g.nodes()) System.out.println(node);
        for (var edge : g.edges()) System.out.println(new Line(edge.from().quest().questId(),
                edge.to().quest().questId(), g.route(edge)));
    }
}
