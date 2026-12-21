package ink.myumoon.portholequest.client.ui;

import com.mojang.math.Axis;
import com.sighs.apricityui.element.Canvas;
import com.sighs.apricityui.event.MouseEvent;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.Position;
import ink.myumoon.portholequest.model.QuestFlowchartLayout;
import ink.myumoon.portholequest.model.QuestFlowchartRouting;
import ink.myumoon.portholequest.model.QuestLogSnapshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.LongConsumer;

/** AUI paints and clips the graph; the viewport belongs to this open dialog. */
public final class QuestFlowchartDialog {
    private static final String PAGE_PATH = "screens/quest_flowchart.html";
    private static final int VIEW_LEFT = 4;
    private static final int VIEW_TOP = 20;
    private static final int VIEW_WIDTH = QuestFlowchartLayout.VIEWPORT_WIDTH;
    private static final int VIEW_HEIGHT = QuestFlowchartLayout.VIEWPORT_HEIGHT;
    private static final int SCROLL_STEP = 24;
    private static final int ICON_SIZE = 16;
    private static final int ICON_INSET = (QuestFlowchartLayout.NODE_WIDTH - ICON_SIZE) / 2;
    private static final double SLOT_SCALE = QuestFlowchartLayout.NODE_WIDTH / 18d;
    private static final String SLOT_BACKGROUND_SIZE = String.format(Locale.ROOT, "%.4fpx %.4fpx",
            QuestLogView.ATLAS_WIDTH * SLOT_SCALE, QuestLogView.ATLAS_HEIGHT * SLOT_SCALE);
    private static final String SLOT_BACKGROUND_POSITION = String.format(Locale.ROOT, "%.4fpx %.4fpx",
            -31 * SLOT_SCALE, -68 * SLOT_SCALE);
    private static final int ARROW_PADDING = 5;

    private final Map<String, PreparedIcon> icons = new HashMap<>();
    private final Map<Long, NodeView> visibleNodes = new HashMap<>();
    private QuestFlowchartLayout.Graph graph;
    private Set<Long> chapterQuestIds;
    private Map<Long, QuestFlowchartLayout.Node> nodesById;
    private List<EdgePath> edges;
    private int contentWidth;
    private QuestFlowchartLayout.VerticalViewport verticalViewport;
    private double scrollX;
    private double scrollY;
    private DragTarget dragTarget = DragTarget.NONE;
    private double lastMouseX;
    private double lastMouseY;
    private JournalDialogSurface surface;
    private long generation = -1;
    private Element nodesElement;
    private Element horizontalBar;
    private Element verticalBar;
    private Canvas canvas;
    private FlowchartEdgeArt edgeArt;
    private boolean viewDirty = true;
    private int drawnScrollX = Integer.MIN_VALUE;
    private int drawnScrollY = Integer.MIN_VALUE;
    private Long drawnHover;
    private QuestFlowchartLayout.Node hovered;
    private Runnable pendingAction;

    public QuestFlowchartDialog(QuestFlowchartLayout.Graph graph, Set<Long> chapterQuestIds) {
        updateGraph(graph, chapterQuestIds);
        setScroll(graph.initialScrollX(), verticalViewport.initialScroll());
    }

    /** Replace quest state while keeping the viewport on the current part of the graph. */
    public void updateGraph(QuestFlowchartLayout.Graph next, Set<Long> chapterQuestIds) {
        this.chapterQuestIds = Set.copyOf(chapterQuestIds);
        if (graph == next) return;
        graph = next;
        var byId = new HashMap<Long, QuestFlowchartLayout.Node>();
        var iconKeys = new HashSet<String>();
        for (var node : graph.nodes()) {
            byId.put(node.quest().questId(), node);
            iconKeys.add(node.quest().iconJson());
        }
        icons.keySet().retainAll(iconKeys);
        nodesById = Map.copyOf(byId);
        edges = graph.edges().stream().map(edge -> EdgePath.of(edge, graph.route(edge))).toList();
        contentWidth = graph.contentWidth();
        verticalViewport = graph.verticalViewport();
        setScroll(scrollX, scrollY);
        invalidateView();
    }

    public QuestFlowchartLayout.Graph graph() { return graph; }

    public void refreshResources() {
        icons.clear();
        if (surface != null) edgeArt = FlowchartEdgeArt.load();
        if (surface != null && surface.document().isCurrentGeneration(generation)) {
            nodesElement.replaceChildren();
            surface.document().invalidateFontMetrics();
        }
        visibleNodes.clear();
        invalidateView();
        mouseReleased();
    }

    public void close() {
        if (surface != null) surface.close();
        surface = null;
        mouseReleased();
    }

    public boolean isDragging() { return dragTarget != DragTarget.NONE; }

    public void move(int horizontal, int vertical) {
        setScroll(scrollX + horizontal * SCROLL_STEP, scrollY + vertical * SCROLL_STEP);
    }

    public void mouseDragged(double mouseX, double mouseY, int button) {
        if (!isDragging() || button != 0) return;
        double scale = surface.scale();
        double deltaX = (mouseX - lastMouseX) / scale;
        double deltaY = (mouseY - lastMouseY) / scale;
        switch (dragTarget) {
            case CANVAS -> setScroll(scrollX - deltaX, scrollY - deltaY);
            case HORIZONTAL -> setScroll(scrollX + horizontalScrollbar().scrollDelta(deltaX), scrollY);
            case VERTICAL -> setScroll(scrollX, scrollY + verticalScrollbar().scrollDelta(deltaY));
            case NONE -> { }
        }
        lastMouseX = mouseX;
        lastMouseY = mouseY;
    }

    public void mouseReleased() {
        dragTarget = DragTarget.NONE;
    }

    public void dispatch(MouseEvent event, int width, int height, Runnable close, LongConsumer openQuest) {
        prepare(width, height, close, openQuest);
        surface.dispatch(event);
        Runnable action = pendingAction;
        pendingAction = null;
        if (action != null) action.run();
    }

    public void draw(GuiGraphics graphics, int width, int height, int mouseX, int mouseY,
                     Runnable close, LongConsumer openQuest) {
        prepare(width, height, close, openQuest);
        hovered = isDragging() ? null : nodeAt(mouseX, mouseY);
        redrawEdges(hovered == null ? null : hovered.quest().questId());
        surface.draw(graphics);
        drawNativeIcons(graphics);
        drawScrollbars(graphics);
    }

    public List<Component> tooltip() {
        if (hovered == null) return List.of();
        var quest = hovered.quest();
        var tooltip = new ArrayList<Component>();
        tooltip.add(Component.literal(quest.title()));
        tooltip.add(Component.translatable("ui.portholequest.flowchart.state." + stateName(quest.state())));
        if (!chapterQuestIds.contains(quest.questId())) {
            tooltip.add(Component.translatable("ui.portholequest.flowchart.external"));
        }
        if (quest.pinned()) tooltip.add(Component.translatable("ui.portholequest.flowchart.tracked"));
        if (!quest.detailsAvailable()) tooltip.add(Component.translatable("ui.portholequest.flowchart.details_hidden"));
        return tooltip;
    }

    private void prepare(int width, int height, Runnable close, LongConsumer openQuest) {
        if (surface == null) {
            surface = new JournalDialogSurface(PAGE_PATH);
            edgeArt = FlowchartEdgeArt.load();
        }
        surface.updateTransform(width, height);
        Document document = surface.document();
        if (!document.isCurrentGeneration(generation)) {
            Element viewport = document.querySelector("#flowchart-viewport");
            nodesElement = document.querySelector("#flowchart-nodes");
            horizontalBar = document.querySelector("#flowchart-horizontal-scroll");
            verticalBar = document.querySelector("#flowchart-vertical-scroll");
            canvas = (Canvas) document.querySelector("#flowchart-edges");
            document.querySelector("#flowchart-title").setTextContent(
                    Component.translatable("ui.portholequest.flowchart.title").getString());
            Element closeButton = document.querySelector("#flowchart-close");
            closeButton.setAttribute("aria-label", Component.translatable("ui.portholequest.flowchart.close").getString());
            closeButton.addEventListener("click", event -> {
                if (event instanceof MouseEvent mouse && mouse.button == 0) pendingAction = close;
            });
            viewport.addEventListener("mousedown", event -> {
                if (event instanceof MouseEvent mouse && mouse.button == 0 && nodeFor(mouse.target) == null) {
                    startDrag(DragTarget.CANVAS, mouse);
                }
            });
            viewport.addEventListener("wheel", event -> {
                if (!(event instanceof MouseEvent mouse)) return;
                double delta = mouse.deltaY * surface.scale() * SCROLL_STEP;
                if (mouse.shiftKey) setScroll(scrollX + delta, scrollY);
                else setScroll(scrollX, scrollY + delta);
                event.preventDefault();
            });
            horizontalBar.addEventListener("mousedown", event -> {
                if (event instanceof MouseEvent mouse && mouse.button == 0) startDrag(DragTarget.HORIZONTAL, mouse);
            });
            verticalBar.addEventListener("mousedown", event -> {
                if (event instanceof MouseEvent mouse && mouse.button == 0) startDrag(DragTarget.VERTICAL, mouse);
            });
            visibleNodes.clear();
            generation = document.getRefreshGeneration();
            invalidateView();
        }
        if (viewDirty) {
            syncNodes(document, openQuest);
            horizontalBar.setInlineStyleProperty("display", contentWidth > VIEW_WIDTH ? "block" : "none");
            verticalBar.setInlineStyleProperty("display", verticalViewport.contentHeight() > VIEW_HEIGHT ? "block" : "none");
            document.commitRenderState();
            viewDirty = false;
        }
    }

    private void invalidateView() {
        viewDirty = true;
        drawnScrollX = Integer.MIN_VALUE;
    }

    private void setScroll(double x, double y) {
        double nextX = net.minecraft.util.Mth.clamp(x, 0, contentWidth - VIEW_WIDTH);
        int origin = verticalViewport.origin();
        double nextY = net.minecraft.util.Mth.clamp(y, origin, origin + verticalViewport.contentHeight() - VIEW_HEIGHT);
        if (nextX == scrollX && nextY == scrollY) return;
        scrollX = nextX;
        scrollY = nextY;
        viewDirty = true;
    }

    private void syncNodes(Document document, LongConsumer openQuest) {
        int offsetX = (int) Math.round(scrollX);
        int offsetY = (int) Math.round(scrollY);
        for (Iterator<Map.Entry<Long, NodeView>> iterator = visibleNodes.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next();
            var node = nodesById.get(entry.getKey());
            if (node == null || !visible(node, offsetX, offsetY) || !entry.getValue().node().equals(node)) {
                entry.getValue().element().remove();
                iterator.remove();
            }
        }
        for (var node : graph.nodes()) {
            if (!visible(node, offsetX, offsetY)) continue;
            NodeView view = visibleNodes.computeIfAbsent(node.quest().questId(), id -> createNode(document, node, openQuest));
            position(view.element(), "left", node.x() - offsetX);
            position(view.element(), "top", node.y() - offsetY);
        }
    }

    private NodeView createNode(Document document, QuestFlowchartLayout.Node node, LongConsumer openQuest) {
        var quest = node.quest();
        Element element = append(document, nodesElement, "flowchart-node");
        position(element, "width", QuestFlowchartLayout.NODE_WIDTH);
        position(element, "height", QuestFlowchartLayout.NODE_HEIGHT);
        element.setAttribute("data-quest-id", Long.toUnsignedString(quest.questId()));
        element.setAttribute("data-state", stateName(quest.state()));
        element.setAttribute("aria-label", quest.title());
        element.setAttribute("role", "button");
        element.setAttribute("aria-disabled", Boolean.toString(!quest.detailsAvailable()));
        boolean cornerBadge = quest.state() == QuestLogSnapshot.QuestState.COMPLETED
                || quest.state() == QuestLogSnapshot.QuestState.LOCKED
                || quest.state() == QuestLogSnapshot.QuestState.REWARD;
        Element slot = append(document, element, "journal-sprite flowchart-slot");
        slot.setInlineStyleProperty("background-size", SLOT_BACKGROUND_SIZE);
        slot.setInlineStyleProperty("background-position", SLOT_BACKGROUND_POSITION);
        PreparedIcon prepared = icons.computeIfAbsent(quest.iconJson(), PreparedIcon::parse);
        Element icon = prepared.createElement(document);
        if (icon != null) {
            icon.setAttribute("class", "flowchart-icon");
            icon = element.appendChild(icon);
            position(icon, "left", ICON_INSET);
            position(icon, "top", ICON_INSET);
            position(icon, "width", ICON_SIZE);
            position(icon, "height", ICON_SIZE);
        }
        if (cornerBadge) append(document, element, "journal-sprite flowchart-badge");
        if (quest.detailsAvailable()) {
            element.addEventListener("click", event -> {
                if (event instanceof MouseEvent mouse && mouse.button == 0 && !isDragging()) {
                    pendingAction = () -> openQuest.accept(quest.questId());
                }
            });
        }
        return new NodeView(element, node, icon == null ? prepared : null);
    }

    private static Element append(Document document, Element parent, String cssClass) {
        Element child = document.createElement("div");
        child.setAttribute("class", cssClass);
        return parent.appendChild(child);
    }

    private QuestFlowchartLayout.Node nodeAt(int mouseX, int mouseY) {
        Document document = surface.document();
        var local = document.guiToDocumentPosition(new Position(mouseX, mouseY));
        return nodeFor(document.hitTest(local));
    }

    private QuestFlowchartLayout.Node nodeFor(Object target) {
        if (!(target instanceof Element element)) return null;
        Element node = element.closest(".flowchart-node");
        if (node == null) return null;
        return nodesById.get(Long.parseUnsignedLong(node.getAttribute("data-quest-id")));
    }

    private static boolean visible(QuestFlowchartLayout.Node node, int x, int y) {
        return node.right() > x && node.x() < x + VIEW_WIDTH && node.bottom() > y && node.y() < y + VIEW_HEIGHT;
    }

    private void startDrag(DragTarget target, MouseEvent mouse) {
        if (target != DragTarget.CANVAS) {
            boolean horizontal = target == DragTarget.HORIZONTAL;
            Scrollbar bar = horizontal ? horizontalScrollbar() : verticalScrollbar();
            double position = horizontal ? mouse.clientX - VIEW_LEFT : mouse.clientY - VIEW_TOP;
            if (position < bar.offset() || position >= bar.offset() + bar.thumbSize()) {
                double value = bar.scrollDelta(position - bar.thumbSize() / 2);
                if (horizontal) setScroll(value, scrollY);
                else setScroll(scrollX, verticalViewport.origin() + value);
            }
        }
        dragTarget = target;
        lastMouseX = surface.x(mouse.clientX);
        lastMouseY = surface.y(mouse.clientY);
    }

    private Scrollbar horizontalScrollbar() {
        return scrollbar(VIEW_WIDTH, contentWidth, scrollX, 18);
    }

    private Scrollbar verticalScrollbar() {
        return scrollbar(VIEW_HEIGHT, verticalViewport.contentHeight(), scrollY - verticalViewport.origin(), 14);
    }

    private static Scrollbar scrollbar(int length, int content, double scroll, int minimumThumb) {
        int maximumScroll = content - length;
        double thumbSize = Math.max(minimumThumb, (double) length * length / content);
        double travel = length - thumbSize;
        return new Scrollbar(thumbSize, maximumScroll == 0 ? 0 : travel * scroll / maximumScroll, travel, maximumScroll);
    }

    private static void position(Element element, String property, int value) {
        element.setInlineStyleProperty(property, value + "px");
    }

    private void redrawEdges(Long hover) {
        int x = (int) Math.round(scrollX);
        int y = (int) Math.round(scrollY);
        if (x == drawnScrollX && y == drawnScrollY && Objects.equals(hover, drawnHover)) return;
        drawnScrollX = x;
        drawnScrollY = y;
        drawnHover = hover;
        canvas.clearSurfaceRect(0, 0, VIEW_WIDTH, VIEW_HEIGHT);
        if (edgeArt == null) return;
        canvas.renderOperation(graphics -> {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            for (EdgePath edge : edges) {
                if (edge.visible(x, y)) edgeArt.draw(graphics, edge.points(), x, y, false);
            }
            if (hover == null) return;
            // Paint incident edges last so shared runs also show the highlight.
            for (EdgePath edge : edges) {
                if ((edge.from() == hover || edge.to() == hover) && edge.visible(x, y)) {
                    edgeArt.draw(graphics, edge.points(), x, y, true);
                }
            }
        });
    }

    private void drawScrollbars(GuiGraphics graphics) {
        int contentHeight = verticalViewport.contentHeight();
        if (contentWidth == VIEW_WIDTH && contentHeight == VIEW_HEIGHT) return;
        var pose = graphics.pose();
        pose.pushPose();
        try {
            pose.translate(surface.x(0), surface.y(0), JournalDialogSurface.SCROLLBAR_Z);
            pose.scale(surface.scale(), surface.scale(), 1);
            if (contentHeight > VIEW_HEIGHT) {
                Scrollbar bar = verticalScrollbar();
                QuestLogView.drawScrollbarTrack(graphics, VIEW_LEFT + VIEW_WIDTH, VIEW_TOP,
                        VIEW_TOP + VIEW_HEIGHT, VIEW_TOP + (int) Math.round(bar.offset()), (int) Math.round(bar.thumbSize()));
            }
            if (contentWidth > VIEW_WIDTH) {
                Scrollbar bar = horizontalScrollbar();
                pose.translate(VIEW_LEFT, VIEW_TOP + VIEW_HEIGHT + 2, 0);
                pose.mulPose(Axis.ZP.rotationDegrees(-90));
                QuestLogView.drawScrollbarTrack(graphics, 0, 0, VIEW_WIDTH,
                        (int) Math.round(bar.offset()), (int) Math.round(bar.thumbSize()));
            }
        } finally {
            pose.popPose();
        }
    }

    private void drawNativeIcons(GuiGraphics graphics) {
        if (visibleNodes.values().stream().noneMatch(view -> view.nativeIcon() != null)) return;
        graphics.enableScissor(surface.x(VIEW_LEFT), surface.y(VIEW_TOP),
                surface.x(VIEW_LEFT + VIEW_WIDTH), surface.y(VIEW_TOP + VIEW_HEIGHT));
        try {
            for (NodeView view : visibleNodes.values()) {
                if (view.nativeIcon() == null) continue;
                var node = view.node();
                graphics.pose().pushPose();
                try {
                    graphics.pose().translate(surface.x(VIEW_LEFT + node.x() - drawnScrollX + ICON_INSET),
                            surface.y(VIEW_TOP + node.y() - drawnScrollY + ICON_INSET), JournalDialogSurface.NATIVE_MEDIA_Z);
                    graphics.pose().scale(surface.scale(), surface.scale(), 1);
                    view.nativeIcon().draw(graphics, 0, 0, ICON_SIZE, ICON_SIZE);
                } finally {
                    graphics.pose().popPose();
                }
            }
            graphics.flush();
        } finally {
            graphics.disableScissor();
        }
    }

    private static String stateName(QuestLogSnapshot.QuestState state) {
        return state.name().toLowerCase(Locale.ROOT);
    }

    private record NodeView(Element element, QuestFlowchartLayout.Node node, PreparedIcon nativeIcon) {}

    private record Scrollbar(double thumbSize, double offset, double travel, int maximumScroll) {
        double scrollDelta(double distance) { return travel > 0 ? distance * maximumScroll / travel : 0; }
    }

    private record EdgePath(long from, long to, List<QuestFlowchartRouting.Point> points,
                            int left, int top, int right, int bottom) {
        static EdgePath of(QuestFlowchartLayout.PositionedEdge edge, List<QuestFlowchartRouting.Point> points) {
            int left = Integer.MAX_VALUE;
            int top = Integer.MAX_VALUE;
            int right = Integer.MIN_VALUE;
            int bottom = Integer.MIN_VALUE;
            for (var point : points) {
                left = Math.min(left, point.x());
                top = Math.min(top, point.y());
                right = Math.max(right, point.x());
                bottom = Math.max(bottom, point.y());
            }
            return new EdgePath(edge.from().quest().questId(), edge.to().quest().questId(),
                    points, left, top, right, bottom);
        }

        boolean visible(int x, int y) {
            return right + ARROW_PADDING >= x && left - ARROW_PADDING < x + VIEW_WIDTH
                    && bottom + ARROW_PADDING >= y && top - ARROW_PADDING < y + VIEW_HEIGHT;
        }
    }

    private enum DragTarget { NONE, CANVAS, HORIZONTAL, VERTICAL }
}
