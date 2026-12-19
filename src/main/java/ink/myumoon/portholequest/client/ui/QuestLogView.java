package ink.myumoon.portholequest.client.ui;

import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.viewport.ApricityViewport;
import com.sighs.apricityui.event.MouseEvent;
import ink.myumoon.portholequest.Config;
import ink.myumoon.portholequest.PortholeQuest;
import ink.myumoon.portholequest.model.ListFilter;
import ink.myumoon.portholequest.model.ListWindow;
import ink.myumoon.portholequest.model.QuestLogSnapshot;
import ink.myumoon.portholequest.client.screen.ScreenViewState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

import java.util.Map;
import java.util.List;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/** Left journal page. The snapshot owns quest state and AUI owns layout and scrolling. */
public final class QuestLogView {
    private static final int CHAPTER_TITLE_LEFT = 9;
    private static final int CHAPTER_TITLE_MAX_LINES = 3;
    private static final int CHAPTER_LEADER_TOP = 9;
    private static final int CHAPTER_CENTERED_LEADER_TOP = 6;
    private static final int COUNT_RIGHT = 108;
    private static final int QUEST_TITLE_WIDTH = 84;
    private static final int QUEST_TITLE_MAX_LINES = 4;
    private static final int TITLE_LINE_HEIGHT = 11;
    private static final String ELLIPSIS = "...";
    private static final int HIGHLIGHT_WIDTH = 24;
    private static final int HIGHLIGHT_CAP_WIDTH = 3;
    private static final int FILTER_BUTTON_WIDTH = 37;
    private static final int FILTER_STAMP_WIDTH = 27;
    private static final int FILTER_STAMP_CAP_WIDTH = 11;
    static final int ATLAS_WIDTH = 150;
    static final int ATLAS_HEIGHT = 130;
    static final ResourceLocation ATLAS = ResourceLocation.fromNamespaceAndPath(
            PortholeQuest.MODID, "textures/gui/icon/gui.png");
    private static final int SCROLLBAR_WIDTH = 2;

    private QuestLogView() {}

    public static Window render(Document document, double scroll, List<QuestLogSnapshot.Group> groups,
                              QuestLogSnapshot snapshot, String groupTitle, ListFilter filter,
                              Map<Long, Boolean> expanded, boolean defaultExpanded,
                              BooleanSupplier currentBinding, Consumer<ListFilter> changeFilter,
                              LongConsumer clickChapter, Consumer<QuestLogSnapshot.Entry> openQuest, ScreenViewState detail) {
        var rows = new ArrayList<Row>();
        Font font = Minecraft.getInstance().font;
        Element list = require(document, "#list-entries");
        Element switches = require(document, "#list-switches");
        list.replaceChildren();
        // Replacing controls also discards their old listeners on snapshot/DOM rebuild.
        switches.replaceChildren();
        require(document, "#list-heading").setTextContent(shorten(font, groupTitle, 110, Style.EMPTY.withBold(true)));

        for (ListFilter mode : ListFilter.values()) {
            boolean selected = filter == mode;
            String modeName = mode.name().toLowerCase(java.util.Locale.ROOT);
            String label = Component.translatable("ui.portholequest.filter." + modeName).getString();
            Element button = append(document, switches, selected ? "filter-button selected" : "filter-button", "", 0);
            if (selected) {
                Element stamp = append(document, button, "filter-stamp", "", 0);
                int stampWidth = Mth.clamp(font.width(label) + 10, FILTER_STAMP_WIDTH, FILTER_BUTTON_WIDTH);
                stamp.setInlineStyleProperty("left", ((FILTER_BUTTON_WIDTH - stampWidth) / 2) + "px");
                tileStrip(document, stamp, stampWidth, 52, 41, FILTER_STAMP_WIDTH, FILTER_STAMP_CAP_WIDTH);
            }
            append(document, button, "filter-label", label, 0);
            button.setAttribute("id", "filter-" + modeName);
            button.setAttribute("role", "button");
            button.setAttribute("aria-pressed", Boolean.toString(selected));
            button.addEventListener("click", event -> {
                if (currentBinding.getAsBoolean() && event instanceof MouseEvent mouse && mouse.button == 0) changeFilter.accept(mode);
            });
        }

        if (groups.isEmpty()) {
            Element empty = append(document, list, "empty-row", "", 0);
            append(document, empty, "empty-row-label", Component.translatable("ui.portholequest.list_no_quests").getString(), 0);
            return new Window(document, list, rows, scroll, detail);
        }
        Map<Long, String> chapterCounts = Config.SHOW_CHAPTER_PROGRESS.get() ? chapterCounts(snapshot) : Map.of();
        for (var group : groups) {
            for (var chapter : group.chapters()) {
                boolean open = expanded.getOrDefault(chapter.id(), defaultExpanded);
                String count = chapterCounts.get(chapter.id());
                int countWidth = count == null ? 0 : font.width(count);
                int countLeft = COUNT_RIGHT - countWidth;
                int chapterTitleWidth = countLeft - CHAPTER_TITLE_LEFT - (count == null ? 0 : 3);
                var chapterTitle = wrapTitle(font, chapter.title(), chapterTitleWidth, CHAPTER_TITLE_MAX_LINES);
                boolean hasEntries = open && !chapter.entries().isEmpty();
                rows.add(new Row(chapterTitle.height() + 2, !hasEntries, chapter.id(), null, (block, hoverTargets, selectedChapter, pinned) -> {
                    Element chapterRow = append(document, block, "chapter-row", "", chapter.id());
                    chapterRow.setAttribute("data-chapter-id", Long.toUnsignedString(chapter.id(), 16));
                    chapterRow.setAttribute("aria-expanded", Boolean.toString(open));
                    append(document, chapterRow, "list-sprite " + (open ? "chapter-open" : "chapter-closed"), "", 0);
                    height(chapterRow, chapterTitle.height() + 2);
                    Element title = appendTitle(document, chapterRow, "left-chapter-title", font, chapterTitle, selectedChapter, false);
                    int leaderLine = count == null ? chapterTitle.lines().size() - 1 : 0;
                    int leaderLeft = CHAPTER_TITLE_LEFT + font.width(chapterTitle.lines().get(leaderLine)) + 3;
                    int leaderWidth = countLeft - leaderLeft - (count == null ? 0 : 3);
                    if (leaderWidth > 0) {
                        Element leader = append(document, chapterRow, "chapter-leader list-dots", "", 0);
                        leader.setInlineStyleProperty("left", leaderLeft + "px");
                        int leaderTop = count == null ? CHAPTER_CENTERED_LEADER_TOP : CHAPTER_LEADER_TOP;
                        leader.setInlineStyleProperty("top", (leaderTop + leaderLine * TITLE_LINE_HEIGHT) + "px");
                        width(leader, leaderWidth);
                    }
                    if (count != null) {
                        width(append(document, chapterRow, "chapter-count", count, 0), countWidth);
                    }
                    if (chapterTitle.clipped()) hoverTargets.add(new HoverTarget(null, chapter.title(), title));
                    chapterRow.addEventListener("click", event -> {
                        if (currentBinding.getAsBoolean() && event instanceof MouseEvent mouse && mouse.button == 0) clickChapter.accept(chapter.id());
                    });
                }));
                if (!open) continue;
                for (int index = 0; index < chapter.entries().size(); index++) {
                    var entry = chapter.entries().get(index);
                    var questTitle = wrapTitle(font, entry.title(), QUEST_TITLE_WIDTH, QUEST_TITLE_MAX_LINES);
                    int rowHeight = questTitle.height();
                    boolean last = index + 1 == chapter.entries().size();
                    rows.add(new Row(rowHeight, last, chapter.id(), entry, (block, hoverTargets, selected, pinned) -> {
                        Element row = append(document, block, "quest-row", "", entry.entryId());
                        row.setAttribute("data-quest-id", Long.toUnsignedString(entry.questId(), 16));
                        row.setAttribute("data-chapter-id", Long.toUnsignedString(entry.chapterId(), 16));
                        String state = statusClass(entry.state());
                        row.setAttribute("data-state", state);
                        height(row, rowHeight);
                        append(document, row, "list-sprite " + (last ? "quest-branch-end" : "quest-branch"), "", 0);
                        if (!last && rowHeight > TITLE_LINE_HEIGHT) {
                            height(append(document, row, "quest-branch-stem", "", 0), rowHeight - TITLE_LINE_HEIGHT);
                        }
                        append(document, row, "list-sprite quest-status status-" + state, "", 0);
                        Element questLabel = appendTitle(document, row, "left-quest-title", font, questTitle,
                                pinned || selected, pinned && !selected);
                        hoverTargets.add(new HoverTarget(entry, entry.title(), questLabel));
                        if (selected) append(document, row, "list-sprite current-entry", "", 0);
                        row.addEventListener("click", event -> {
                            if (currentBinding.getAsBoolean() && event instanceof MouseEvent mouse && mouse.button == 0) openQuest.accept(entry);
                        });
                    }));
                }
            }
        }
        return new Window(document, list, rows, scroll, detail);
    }

    @FunctionalInterface
    private interface Binder {
        void bind(Element parent, List<HoverTarget> targets, boolean selected, boolean pinned);
    }

    private record Row(int height, boolean chapterEnd, long chapterId,
                       QuestLogSnapshot.Entry entry, Binder binder) {
        boolean selected(ScreenViewState detail) {
            return entry == null ? detail.kind() == ScreenViewState.Kind.CHAPTER && detail.chapterId() == chapterId
                    : detail.marks(entry);
        }

        int extent() { return height + (chapterEnd ? 5 : 0); }
    }

    /** Keep the scroll host alive so AUI retains wheel animation and drag ownership. */
    public static final class Window {
        private final Document document;
        private final Element list;
        private final List<Row> rows;
        private final ListWindow range;
        private ScreenViewState detail;
        // A pin-only refresh preserves ordering, visibility and every other entry field.
        private java.util.Set<Long> pinnedIds;
        private record Mounted(Element host, HoverTarget target, boolean selected, boolean pinned) {}

        private final Map<Integer, Mounted> mounted = new HashMap<>();
        private Element above, below;
        private final List<HoverTarget> targets = new ArrayList<>();

        private Window(Document document, Element list, List<Row> rows, double top, ScreenViewState detail) {
            this.detail = detail;
            this.document = document;
            this.list = list;
            this.rows = rows;
            range = new ListWindow(rows.stream().mapToInt(Row::extent).toArray());
            // The host has no measured height before the first commit (#list-entries).
            if (range.move(top, 151)) mount();
        }

        public List<HoverTarget> targets() { return targets; }

        public void updateSelection(ScreenViewState next) {
            if (detail.equals(next)) return;
            detail = next;
            refreshMarkers();
        }

        public void updatePins(QuestLogSnapshot snapshot) {
            pinnedIds = new java.util.HashSet<>();
            for (var group : snapshot.groups()) for (var chapter : group.chapters()) {
                for (var entry : chapter.entries()) if (entry.pinned()) pinnedIds.add(entry.questId());
            }
            refreshMarkers();
        }

        private boolean pinned(Row row) {
            var entry = row.entry();
            return entry != null && (pinnedIds == null ? entry.pinned() : pinnedIds.contains(entry.questId()));
        }

        private Mounted bind(Row row, Element host) {
            boolean selected = row.selected(detail);
            boolean pinned = pinned(row);
            var bound = new ArrayList<HoverTarget>(1);
            row.binder().bind(host, bound, selected, pinned);
            return new Mounted(host, bound.isEmpty() ? null : bound.getFirst(), selected, pinned);
        }

        private void refreshMarkers() {
            mounted.replaceAll((index, current) -> {
                Row row = rows.get(index);
                if (row.selected(detail) == current.selected() && pinned(row) == current.pinned()) return current;
                current.host().replaceChildren();
                return bind(row, current.host());
            });
            refreshTargets();
        }

        public void sync() {
            double height = list.getClientHeight();
            if (height > 0 && range.move(list.getScrollTop(), height)) {
                mount();
                document.commitRenderState();
            }
        }

        private void mount() {
            if (above == null) {
                above = append(document, list, "list-gap", "", 0);
                below = append(document, list, "list-gap", "", 0);
            }
            height(above, range.above());
            height(below, range.below());
            mounted.entrySet().removeIf(item -> {
                if (item.getKey() >= range.first() && item.getKey() < range.end()) return false;
                list.removeChild(item.getValue().host());
                return true;
            });

            // Insert only newly visible rows, keeping the overlap and its listeners in place.
            Element next = below;
            for (int i = range.end() - 1; i >= range.first(); i--) {
                Mounted existing = mounted.get(i);
                if (existing == null) {
                    Row row = rows.get(i);
                    Element host = list.insertBefore(document.createElement("div"), next);
                    height(host, row.extent());
                    existing = bind(row, host);
                    mounted.put(i, existing);
                }
                next = existing.host();
            }
            refreshTargets();
        }

        private void refreshTargets() {
            targets.clear();
            for (int i = range.first(); i < range.end(); i++) {
                HoverTarget target = mounted.get(i).target();
                if (target != null) targets.add(target);
            }
        }
    }

    static String statusClass(QuestLogSnapshot.QuestState state) {
        return switch (state) {
            case REWARD -> "reward";
            case COMPLETED -> "complete";
            case STARTED, AVAILABLE -> "available";
            case LOCKED -> "locked";
        };
    }

    private static Map<Long, String> chapterCounts(QuestLogSnapshot snapshot) {
        var counts = new HashMap<Long, String>();
        for (var group : snapshot.groups()) {
            for (var chapter : group.chapters()) {
                counts.put(chapter.id(), chapterProgress(chapter));
            }
        }
        return counts;
    }

    static String chapterProgress(QuestLogSnapshot.Chapter chapter) {
        long completed = chapter.entries().stream().filter(QuestLogSnapshot.Entry::completed).count();
        return completed + "/" + chapter.entries().size();
    }

    private static WrappedTitle wrapTitle(Font font, String text, int maxWidth, int maxLines) {
        int lineWidth = Math.max(1, maxWidth);
        var split = font.getSplitter().splitLines(FormattedText.of(text), lineWidth, Style.EMPTY);
        if (split.isEmpty()) return new WrappedTitle(List.of(""), false);

        int visibleLines = Math.min(maxLines, split.size());
        var lines = new ArrayList<String>(visibleLines);
        for (int index = 0; index < visibleLines; index++) lines.add(split.get(index).getString());
        boolean clipped = visibleLines < split.size();
        if (clipped) {
            int widthBeforeEllipsis = Math.max(0, lineWidth - font.width(ELLIPSIS));
            lines.set(visibleLines - 1, font.plainSubstrByWidth(lines.getLast(), widthBeforeEllipsis).stripTrailing() + ELLIPSIS);
        }
        return new WrappedTitle(lines, clipped);
    }

    private static Element appendTitle(Document document, Element row, String cssClass, Font font, WrappedTitle title,
                                       boolean highlighted, boolean trackedOnly) {
        Element label = append(document, row, cssClass, "", 0);
        int labelWidth = 0;
        for (String line : title.lines()) {
            int lineWidth = font.width(line);
            labelWidth = Math.max(labelWidth, lineWidth);
            Element lineBox = append(document, label, "list-title-line", "", 0);
            if (lineWidth > 0 && highlighted) {
                Element marker = append(document, lineBox, "list-title-highlight", "", 0);
                tileStrip(document, marker, lineWidth + 4, trackedOnly ? 122 : 92, 0, HIGHLIGHT_WIDTH, HIGHLIGHT_CAP_WIDTH);
            }
            append(document, lineBox, "list-title-text", line, 0);
        }
        width(label, labelWidth);
        height(label, title.height());
        return label;
    }

    private record WrappedTitle(List<String> lines, boolean clipped) {
        int height() {
            return lines.size() * TITLE_LINE_HEIGHT;
        }
    }

    static void appendButtonPlates(Document document, Element button, int width, int sourceX, int capWidth) {
        width(button, width);
        Element normal = append(document, button, "quest-button-plate quest-button-normal", "", 0);
        tileStrip(document, normal, width, sourceX, 104, 20, capWidth);
        Element hover = append(document, button, "quest-button-plate quest-button-hover", "", 0);
        tileStrip(document, hover, width, sourceX, 117, 20, capWidth);
    }

    static void tileStrip(Document document, Element marker, int width, int sourceX, int sourceY,
                          int sourceWidth, int sourceCapWidth) {
        width(marker, width);
        int capWidth = Math.min(sourceCapWidth, width / 2);
        int middleEnd = width - capWidth;
        int middleTileWidth = sourceWidth - 2 * sourceCapWidth;
        // Use the atlas at 1x. Only the last middle tile may need cropping.
        stripFragment(document, marker, 0, sourceX, sourceY, capWidth);
        for (int x = capWidth; x < middleEnd; x += middleTileWidth) {
            stripFragment(document, marker, x, sourceX + sourceCapWidth, sourceY, Math.min(middleTileWidth, middleEnd - x));
        }
        stripFragment(document, marker, middleEnd, sourceX + sourceWidth - capWidth, sourceY, capWidth);
    }

    private static void stripFragment(Document document, Element marker, int left, int sourceX, int sourceY, int width) {
        Element fragment = append(document, marker, "list-sprite strip-fragment", "", 0);
        fragment.setInlineStyleProperty("left", left + "px");
        fragment.setInlineStyleProperty("background-position", -sourceX + "px " + -sourceY + "px");
        width(fragment, width);
    }

    private static String shorten(Font font, String title, int maxWidth, Style style) {
        var splitter = font.getSplitter();
        if (splitter.stringWidth(FormattedText.of(title, style)) <= maxWidth) return title;
        int budget = maxWidth - Mth.ceil(splitter.stringWidth(FormattedText.of(ELLIPSIS, style)));
        return budget <= 0 ? splitter.plainHeadByWidth(title, Math.max(0, maxWidth), style)
                : splitter.plainHeadByWidth(title, budget, style) + ELLIPSIS;
    }

    private static void width(Element element, int width) {
        element.setInlineStyleProperty("width", Math.max(0, width) + "px");
    }

    private static void height(Element element, int height) {
        element.setInlineStyleProperty("height", height + "px");
    }

    /** Paint the journal scrollbar above AUI, whose scroll model still handles wheel and drag input. */
    public static void drawScrollbar(GuiGraphics graphics, Document document, String selector, int frameLeft, int frameTop) {
        drawScrollbar(graphics, document.querySelector(selector), document.getViewport(), frameLeft, frameTop, 300);
    }

    static void drawScrollbar(GuiGraphics graphics, Element scrollable, ApricityViewport viewport,
                              int frameLeft, int frameTop, int z) {
        if (scrollable == null || !scrollable.hasVerticalScrollRange()) return;

        var bounds = scrollable.getBoundingClientRect();
        double viewHeight = scrollable.getClientHeight();
        double scrollRange = scrollable.scrollHeight - viewHeight;
        if (scrollRange <= 0) return;

        // Match AUI's inset and minimum thumb length, then snap the art to document pixels.
        double inset = SCROLLBAR_WIDTH / 6.0;
        int trackX = (int) Math.round(bounds.right - SCROLLBAR_WIDTH - inset);
        int trackTop = (int) Math.round(bounds.top + inset);
        int trackBottom = (int) Math.round(bounds.bottom - inset);
        int trackHeight = trackBottom - trackTop;
        if (trackHeight < 3) return;
        double trackLength = viewHeight - 2 * inset;
        double minThumbLength = 10 / viewport.scissorScale();
        double thumbLength = Math.min(trackLength, Math.max(minThumbLength, trackLength * viewHeight / scrollable.scrollHeight));
        int thumbHeight = Mth.clamp((int) Math.round(thumbLength), 3, trackHeight);
        double progress = Mth.clamp(scrollable.getScrollTop() / scrollRange, 0, 1);
        int thumbTop = trackTop + (int) Math.round(progress * (trackHeight - thumbHeight));

        var pose = graphics.pose();
        pose.pushPose();
        try {
            pose.translate(frameLeft, frameTop, z);
            pose.scale(viewport.renderScale(), viewport.renderScale(), 1);
            drawScrollbarTrack(graphics, trackX, trackTop, trackBottom, thumbTop, thumbHeight);
        } finally {
            pose.popPose();
        }
    }

    static void drawScrollbarTrack(GuiGraphics graphics, int trackX, int trackTop, int trackBottom, int thumbTop,
                                   int thumbHeight) {
        var matrix = graphics.pose().last().pose();
        var dots = graphics.bufferSource().getBuffer(RenderType.gui());
        int dotX = trackX + 1;
        int dotColor = 0xffc8b692;
        for (int y = trackTop; y < trackBottom; y += 2) {
            if (y >= thumbTop && y < thumbTop + thumbHeight) continue;
            dots.addVertex(matrix, dotX, y, 0).setColor(dotColor);
            dots.addVertex(matrix, dotX, y + 1, 0).setColor(dotColor);
            dots.addVertex(matrix, dotX + 1, y + 1, 0).setColor(dotColor);
            dots.addVertex(matrix, dotX + 1, y, 0).setColor(dotColor);
        }
        graphics.bufferSource().endBatch(RenderType.gui());
        // The middle atlas row repeats while the one-pixel caps keep their original size.
        graphics.blit(ATLAS, trackX, thumbTop, SCROLLBAR_WIDTH, 1, 36, 42, SCROLLBAR_WIDTH, 1, ATLAS_WIDTH, ATLAS_HEIGHT);
        graphics.blit(ATLAS, trackX, thumbTop + 1, SCROLLBAR_WIDTH, thumbHeight - 2,
                36, 43, SCROLLBAR_WIDTH, 1, ATLAS_WIDTH, ATLAS_HEIGHT);
        graphics.blit(ATLAS, trackX, thumbTop + thumbHeight - 1, SCROLLBAR_WIDTH, 1,
                36, 49, SCROLLBAR_WIDTH, 1, ATLAS_WIDTH, ATLAS_HEIGHT);
    }

    public record HoverTarget(QuestLogSnapshot.Entry entry, String fullTitle, Element title) {}

    /** Visual bounds include scroll offsets; intersect with the list viewport before showing native Tooltip. */
    public static HoverTarget tooltipAt(Document document, List<HoverTarget> targets, double x, double y) {
        if (!contains(require(document, "#list-entries").getBoundingClientRect(), x, y)) return null;
        for (var target : targets) if (contains(target.title().getBoundingClientRect(), x, y)) return target;
        return null;
    }

    private static boolean contains(Element.DOMRect rect, double x, double y) {
        return x >= rect.left && x < rect.right && y >= rect.top && y < rect.bottom;
    }

    private static Element append(Document document, Element parent, String cssClass, String text, long id) {
        Element row = document.createElement("div");
        row.setAttribute("class", cssClass);
        row.setAttribute("data-entry-id", Long.toUnsignedString(id, 16));
        // Plain text avoids interpreting quest titles as markup or script.
        row.setTextContent(text);
        // AUI may replace a generic Element with its registered DIV implementation.
        // Children, attributes and listeners must target the returned attached node.
        return parent.appendChild(row);
    }

    private static Element require(Document document, String selector) {
        Element element = document.querySelector(selector);
        if (element == null) throw new IllegalStateException("Missing journal element: " + selector);
        return element;
    }
}
