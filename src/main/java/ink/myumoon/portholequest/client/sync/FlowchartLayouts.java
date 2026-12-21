package ink.myumoon.portholequest.client.sync;

import ink.myumoon.portholequest.Config;
import ink.myumoon.portholequest.Config.FlowchartComputeTiming;
import ink.myumoon.portholequest.PortholeQuest;
import ink.myumoon.portholequest.ftbq.FtbqBridge;
import ink.myumoon.portholequest.model.QuestFlowchartLayout;
import ink.myumoon.portholequest.model.QuestFlowchartLayout.Geometry;
import ink.myumoon.portholequest.model.QuestFlowchartLayout.Shape;
import ink.myumoon.portholequest.model.QuestLogSnapshot;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Main-thread scheduler. Only the immutable shape and its calculation leave the client thread. */
public final class FlowchartLayouts {
    private static final int MAX_WEIGHT = 32_768;
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(0, 1, 10, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), task -> {
                Thread thread = new Thread(task, "Porthole layout");
                thread.setDaemon(true);
                return thread;
            });

    public record Request(Shape shape, CompletableFuture<Geometry> result) {}
    private record Cached(Shape shape, Geometry geometry, int weight) {}

    private final FtbqBridge bridge;
    private final LinkedHashMap<Long, Cached> cache = new LinkedHashMap<>(16, .75f, true);
    private final ArrayDeque<Long> queue = new ArrayDeque<>();
    private FtbqBridge.LayoutSession session;
    private FlowchartComputeTiming mode;
    private Request running, priority;
    private int weight;
    private boolean journalOpened, scheduled;
    private long browsing, due;

    public FlowchartLayouts(FtbqBridge bridge) { this.bridge = bridge; }

    private boolean ready() {
        var next = Config.FLOWCHART_ENABLED.get() ? bridge.layoutSession() : null;
        if (!Objects.equals(next, session)) {
            reset();
            session = next;
        }
        return session != null;
    }

    public void reset() {
        queue.clear();
        cache.clear();
        weight = 0;
        if (running != null) running.result().cancel(false);
        if (priority != null) priority.result().cancel(false);
        running = priority = null;
        session = null;
        journalOpened = scheduled = false;
        browsing = due = 0;
    }

    public void tick(boolean journal, long chapter) {
        if (!ready()) return;
        if (journal) journalOpened = true;
        var timing = Config.FLOWCHART_COMPUTE_TIMING.get();
        if (mode != timing) {
            mode = timing;
            queue.clear();
            browsing = due = 0;
            scheduled = false;
        }
        if (!scheduled && (mode == FlowchartComputeTiming.WORLD
                || mode == FlowchartComputeTiming.JOURNAL && journalOpened)) {
            scheduled = true;
            if (chapter != 0) queue.add(chapter);
            for (long id : bridge.layoutChapters()) if (id != chapter) queue.add(id);
        }
        if (mode == FlowchartComputeTiming.CHAPTER && browsing != chapter) {
            queue.clear();
            browsing = chapter;
            due = System.nanoTime() + 400_000_000L;
        }
        if (browsing != 0 && due != 0 && System.nanoTime() >= due) {
            queue.add(browsing);
            due = 0;
        }
        if (running != null && running.result().isDone()) {
            var done = running;
            running = null;
            if (!done.result().isCompletedExceptionally()) {
                Geometry geometry = done.result().getNow(null);
                int cost = Math.max(1, geometry.weight());
                Cached replaced = cache.remove(done.shape().chapter());
                if (replaced != null) weight -= replaced.weight();
                if (cost <= MAX_WEIGHT) {
                    while (weight + cost > MAX_WEIGHT) {
                        var oldest = cache.values().iterator();
                        weight -= oldest.next().weight();
                        oldest.remove();
                    }
                    cache.put(done.shape().chapter(), new Cached(done.shape(), geometry, cost));
                    weight += cost;
                }
                if (weight + cost > MAX_WEIGHT && mode != FlowchartComputeTiming.CHAPTER) queue.clear();
            }
        }
        if (running != null) return;
        if (priority != null) {
            start(priority);
            priority = null;
        } else if (!queue.isEmpty()) {
            long id = queue.removeFirst();
            if (cache.containsKey(id)) return;
            try {
                Shape shape = bridge.layoutShape(id);
                if (!shape.vertices().isEmpty()) start(new Request(shape, new CompletableFuture<>()));
            } catch (RuntimeException error) {
                PortholeQuest.LOGGER.warn("Skipping flowchart precomputation", error);
            }
        }
    }

    public Request request(QuestLogSnapshot snapshot, long chapter) {
        if (!ready() || !bridge.hasCurrentContext(snapshot)) return null;
        Shape shape = bridge.layoutShape(chapter);
        if (shape.vertices().isEmpty()) return null;
        Cached cached = cache.get(chapter);
        if (cached != null) {
            if (cached.shape().equals(shape)) return new Request(shape, CompletableFuture.completedFuture(cached.geometry()));
            weight -= cache.remove(chapter).weight();
        }
        if (running != null && running.shape().equals(shape)) return running;
        if (priority != null && priority.shape().equals(shape)) return priority;
        if (priority != null) priority.result().cancel(false);
        var request = new Request(shape, new CompletableFuture<>());
        if (running == null) start(request);
        else priority = request;
        return request;
    }

    public boolean current(QuestLogSnapshot snapshot, Request request) {
        return ready() && bridge.hasCurrentContext(snapshot) && !request.result().isCancelled()
                && request.shape().equals(bridge.layoutShape(request.shape().chapter()));
    }

    private void start(Request request) {
        running = request;
        PortholeQuest.LOGGER.debug("Starting background layout mode={} nodes={}", mode, request.shape().vertices().size());
        WORKER.execute(() -> {
            if (request.result().isCancelled()) return;
            try {
                long started = System.nanoTime();
                request.result().complete(QuestFlowchartLayout.compute(request.shape()));
                PortholeQuest.LOGGER.debug("Finished background layout elapsedMs={}", (System.nanoTime() - started) / 1e6);
            } catch (Throwable error) {
                request.result().completeExceptionally(error);
                PortholeQuest.LOGGER.error("Flowchart layout failed", error);
            }
        });
    }
}
