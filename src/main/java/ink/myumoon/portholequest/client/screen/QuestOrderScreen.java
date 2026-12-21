package ink.myumoon.portholequest.client.screen;

import com.sighs.apricityui.event.MouseEvent;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.screen.ApricityScreen;
import com.sighs.apricityui.resource.Font;
import ink.myumoon.portholequest.PortholeQuest;
import net.minecraft.resources.ResourceLocation;
import dev.ftb.mods.ftblibrary.icon.Icon;
import dev.ftb.mods.ftbquests.client.ClientQuestFile;
import ink.myumoon.portholequest.client.sync.ClientOrders;
import ink.myumoon.portholequest.ftbq.OrderDefinitions;
import ink.myumoon.portholequest.model.ChapterEntryOrder;
import ink.myumoon.portholequest.order.OrderPacket;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import ink.myumoon.portholequest.order.OrderServer;
import org.lwjgl.glfw.GLFW;

public final class QuestOrderScreen extends ApricityScreen {
    private record Row(String title, Icon icon) {}
    private record Section(String group, String title, List<Long> automatic, Map<Long, Row> rows) {}
    private final Map<Long, Section> chapters = new LinkedHashMap<>();
    private final Map<Long, OrderPacket.Change> changes = new HashMap<>();
    private final List<Element> rows = new ArrayList<>();
    private final List<Long> ids = new ArrayList<>();
    private final long revision = ClientOrders.revision();
    private long selected, generation, pending;
    private Document doc;
    private int source = -1, target;
    private double startY;
    private boolean dragging, discard, conflict, editable;
    private String message = "hint";

    public QuestOrderScreen(long chapterId) {
        super("screens/quest_order.html");
        setPauseGame(false);
        setShowDefaultBackground(false);
        for (var group : ClientQuestFile.INSTANCE.getChapterGroups()) {
            if (!group.isValid()) continue;
            for (var chapter : group.getChapters()) {
                if (!chapter.isValid()) continue;
                var rows = new HashMap<Long, Row>();
                var automatic = OrderDefinitions.read(chapter, (id, quest) -> rows.put(id,
                        new Row((id == quest.id ? "" : tr("link") + "  ") + quest.getTitle().getString(), quest.getIcon())));
                chapters.put(chapter.id, new Section(group.getTitle().getString(), chapter.getTitle().getString(),
                        automatic, rows));
            }
        }
        selected = chapters.containsKey(chapterId) ? chapterId : chapters.keySet().stream().findFirst().orElse(0L);
    }

    private static String tr(String key) {
        return Component.translatable("order.portholequest." + key).getString();
    }

    private Element el(String id) { return doc.querySelector("#" + id); }

    private Element add(Element parent, String css, String text) {
        var child = doc.createElement("div");
        child.setClassName(css);
        child.setTextContent(text);
        return parent.appendChild(child);
    }

    @Override protected void init() {
        // Load Ten before the first layout. AUI can resolve its theme @font-face too late.
        if (!Font.isRegistered("PortholeTen")) {
            var ten = ResourceLocation.fromNamespaceAndPath("apricityui",
                    "apricity/apricityui/theme/t01-ore/fonts/minecraft-ten.ttf");
            try (var stream = minecraft.getResourceManager().open(ten)) {
                Font.registerFont("PortholeTen", stream);
            } catch (java.io.IOException ex) {
                PortholeQuest.LOGGER.warn("Could not load Minecraft Ten for the order editor", ex);
            }
        }
        super.init();
        bind();
    }

    private void bind() {
        source = -1;
        dragging = false;
        var current = doc = getLinkedDocument();
        long gen = generation = doc.getRefreshGeneration();
        el("title").setTextContent(tr("title"));
        for (var key : List.of("back", "auto", "cancel", "save")) {
            var button = el(key);
            if (!key.equals("back")) button.setTextContent(tr(key));
            button.addEventListener("click", e -> {
                if (e instanceof MouseEvent mouse && mouse.button == 0 && current == doc
                        && current.isCurrentGeneration(gen) && minecraft.screen == this && pending == 0)
                    minecraft.tell(() -> { if (minecraft.screen == this && pending == 0) action(key); });
            });
        }
        doc.addEventListener("mouseup", e -> {
            if (minecraft.screen == this && current == doc && current.isCurrentGeneration(gen) && e instanceof MouseEvent mouse && mouse.button == 0)
                release(new Position(mouse.clientX, mouse.clientY));
        }, true);
        sidebar();
        renderRows(0);
    }

    private void sidebar() {
        var side = el("side");
        double scroll = side.getScrollTop();
        side.replaceChildren();
        String previous = null;
        for (var entry : chapters.entrySet()) {
            long id = entry.getKey();
            var section = entry.getValue();
            if (!section.group.equals(previous) && !section.group.isBlank()) add(side, "group", section.group);
            previous = section.group;
            var item = add(side, id == selected ? "choice-entry current" : "choice-entry",
                    (changes.containsKey(id) ? "* " : "") + section.title);
            item.addEventListener("click", event -> {
                if (!(event instanceof MouseEvent mouse) || mouse.button != 0 || pending != 0 || source >= 0 || minecraft.screen != this || selected == id) return;
                selected = id;
                discard = false;
                sidebar();
                renderRows(0);
            });
        }
        restore(side, scroll);
    }

    private static void restore(Element element, double scroll) {
        element.setScrollTop(scroll);
        element.scrollTop = scroll;
        element.targetScrollTop = scroll;
    }

    private void renderRows(double scroll) {
        var list = el("rows");
        list.replaceChildren();
        rows.clear();
        ids.clear();
        var chapter = chapters.get(selected);
        if (chapter == null) {
            el("message").setTextContent(tr("empty"));
            return;
        }
        var change = changes.get(selected);
        var override = change == null ? ClientOrders.get(selected) : change.entries();
        ids.addAll(ChapterEntryOrder.resolve(chapter.automatic, override));
        el("chapter").setTextContent(chapter.title + "  (" + ids.size() + ")");
        el("mode").setTextContent(tr(override == null || override.isEmpty() ? "automatic" : "manual"));
        for (long id : ids) {
            int index = rows.size();
            var row = add(list, "task", "");
            add(row, "grip", "≡");
            add(row, "task-name", chapter.rows.get(id).title);
            rows.add(row);
            row.addEventListener("mousedown", event -> {
                if (pending != 0 || source >= 0 || !ClientOrders.canEdit() || minecraft.screen != this
                        || !(event instanceof MouseEvent mouse) || mouse.button != 0) return;
                startY = mouse.clientY;
                source = index;
                discard = false;
                event.preventDefault();
            });
        }
        restore(list, scroll);
        status();
    }

    private void status() {
        editable = ClientOrders.canEdit();
        el("message").setTextContent(tr(discard ? "discard" : conflict ? "conflict" :
                !editable ? "denied" : message));
        el("save").setTextContent(tr(conflict ? "reload" : "save"));
    }

    private void action(String key) {
        switch (key) {
            case "auto" -> {
                if (chapters.containsKey(selected) && ClientOrders.canEdit()) update(List.of());
            }
            case "save" -> {
                if (conflict) {
                    if (!discard && !changes.isEmpty()) { discard = true; status(); return; }
                    if (ClientOrders.canEdit()) minecraft.setScreen(new QuestOrderScreen(selected));
                } else if (changes.isEmpty()) {
                    minecraft.setScreen(null);
                } else if (ClientOrders.canEdit()) {
                    pending = UUID.randomUUID().getLeastSignificantBits() | 1;
                    discard = false;
                    message = "saving";
                    try {
                        OrderPacket.send(revision, pending, "save", changes, OrderServer::sendToServer);
                    } catch (RuntimeException ex) {
                        PortholeQuest.LOGGER.warn("Could not send order changes", ex);
                        pending = 0;
                        message = "failed";
                    }
                    status();
                }
            }
            default -> onClose();
        }
    }

    private void update(List<Long> sequence) {
        var original = ClientOrders.get(selected);
        var auto = chapters.get(selected).automatic;
        if (sequence.isEmpty() ? original == null : original != null && sequence.equals(ChapterEntryOrder.resolve(auto, original)))
            changes.remove(selected);
        else changes.put(selected, new OrderPacket.Change(auto.hashCode(), List.copyOf(sequence)));
        discard = false;
        message = changes.isEmpty() ? "hint" : "dirty";
        sidebar();
        renderRows(el("rows").getScrollTop());
    }

    public void receive(OrderPacket packet) {
        if (pending != 0 && pending == packet.request()) {
            pending = 0;
            if (packet.status().equals("saved")) {
                minecraft.setScreen(null);
                return;
            }
            message = packet.status();
            conflict |= message.equals("conflict");
        }
        conflict |= ClientOrders.revision() != revision;
        status();
    }

    @Override public void onClose() {
        if (pending != 0) return;
        if (source >= 0) { cancelDrag(); return; }
        if (!changes.isEmpty() && !discard) {
            discard = true;
            status();
            return;
        }
        minecraft.setScreen(null);
    }

    private void cancelDrag() {
        if (source >= 0) rows.get(source).setClassName("task");
        source = -1;
        dragging = false;
        el("line").setInlineStyleProperty("display", "none");
    }

    private static void place(Element element, double x, double y) {
        element.setInlineStyleProperty("left", Math.round(x) + "px");
        element.setInlineStyleProperty("top", Math.round(y) + "px");
        element.setInlineStyleProperty("display", "block");
    }

    private boolean drag(Position mouse) {
        if (!dragging && Math.abs(mouse.y - startY) < 4) return false;
        if (!dragging) {
            dragging = true;
            rows.get(source).setClassName("task dragging");
        }
        var area = el("rows").getBoundingClientRect();
        if (mouse.x < area.left || mouse.x > area.right || mouse.y < area.top || mouse.y > area.bottom) {
            el("line").setInlineStyleProperty("display", "none");
            return false;
        }
        int low = 0, high = rows.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            var rect = rows.get(mid).getBoundingClientRect();
            if (mouse.y < (rect.top + rect.bottom) / 2) high = mid;
            else low = mid + 1;
        }
        target = low;
        double y = low == rows.size() ? rows.get(rows.size() - 1).getBoundingClientRect().bottom
                : rows.get(low).getBoundingClientRect().top;
        el("line").setInlineStyleProperty("width", Math.round(area.width) + "px");
        place(el("line"), area.left, net.minecraft.util.Mth.clamp(y - 2, area.top, area.bottom - 4));
        return true;
    }

    private void release(Position mouse) {
        if (source < 0) return;
        int from = source;
        boolean valid = minecraft.isWindowActive() && drag(mouse);
        int to = target > from ? target - 1 : target;
        cancelDrag();
        if (valid && from != to) {
            ids.add(to, ids.remove(from));
            update(ids);
        }
    }

    @Override public void tick() {
        super.tick();
        if (doc != getLinkedDocument() || !doc.isCurrentGeneration(generation)) bind();
        if (editable != ClientOrders.canEdit() && !chapters.isEmpty()) status();
        if (source >= 0) {
            if (!minecraft.isWindowActive() || !ClientOrders.canEdit()) cancelDrag();
            else if (GLFW.glfwGetMouseButton(minecraft.getWindow().getWindow(), 0) == GLFW.GLFW_RELEASE)
                release(doc.getMouseDocumentPosition());
            else if (dragging) {
                var mouse = doc.getMouseDocumentPosition();
                var list = el("rows");
                var rect = list.getBoundingClientRect();
                if (mouse.x >= rect.left && mouse.x <= rect.right && mouse.y >= rect.top && mouse.y <= rect.bottom) {
                    int step = mouse.y < rect.top + 32 ? -18 : mouse.y > rect.bottom - 32 ? 18 : 0;
                    if (step != 0) list.setScrollTop(Math.max(0, list.getScrollTop() + step));
                }
            }
        }
    }

    // FTB icons are drawn after the AUI document, so the floating row must be a final native pass.
    private void drawDraggedRow(GuiGraphics graphics, Position mouse, double scale) {
        var row = chapters.get(selected).rows.get(ids.get(source));
        int w = (int) Math.min(width / scale - 8, Math.max(240, font.width(row.title) * 2 + 76));
        int left = (int) net.minecraft.util.Mth.clamp(mouse.x + 12, 0, Math.max(0, width / scale - w));
        int top = (int) net.minecraft.util.Mth.clamp(mouse.y + 8, 0, Math.max(0, height / scale - 52));
        graphics.flush();
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(left * scale, top * scale, 400);
        pose.scale((float) scale, (float) scale, 1);
        graphics.fill(0, 0, w, 52, 0xffa0e080);
        graphics.fill(2, 2, w - 2, 50, 0xff48673c);
        graphics.flush();
        row.icon.draw(graphics, 10, 10, 32, 32);
        pose.translate(54, 17, 1);
        pose.scale(2, 2, 1);
        graphics.drawString(font, font.plainSubstrByWidth(row.title, (w - 64) / 2), 0, 0, 0xffffffff, false);
        graphics.flush();
        pose.popPose();
    }

    @Override public void render(GuiGraphics graphics, int x, int y, float partialTick) {
        graphics.fill(0, 0, width, height, 0xff202124);
        super.render(graphics, x, y, partialTick);
        if (doc == null || !doc.isCurrentGeneration(generation) || rows.isEmpty()) return;
        var mouse = doc.getMouseDocumentPosition();
        if (source >= 0 && !minecraft.isWindowActive()) cancelDrag();
        if (source >= 0) drag(mouse);
        var area = el("rows").getBoundingClientRect();
        double scale = doc.getViewport().renderScale();
        if (area.height < 8 || scale <= 0) return;
        graphics.enableScissor((int)(area.left * scale), (int)(area.top * scale),
                (int)(area.right * scale), (int)(area.bottom * scale));
        graphics.pose().pushPose();
        graphics.pose().scale((float)scale, (float)scale, 1);
        String tooltip = null;
        for (int i = 0; i < rows.size(); i++) {
            var rect = rows.get(i).getBoundingClientRect();
            if (rect.bottom <= area.top) continue;
            if (rect.top >= area.bottom) break;
            var row = chapters.get(selected).rows.get(ids.get(i));
            row.icon.draw(graphics, (int)rect.left + 42, (int)rect.top + 9, 32, 32);
            if (source < 0 && mouse.x > rect.left && mouse.x < rect.right && mouse.y > rect.top
                    && mouse.y < rect.bottom && mouse.y > area.top && mouse.y < area.bottom
                    && font.width(row.title) * 2 > rect.width - 88) tooltip = row.title;
        }
        graphics.pose().popPose();
        graphics.disableScissor();
        if (dragging) drawDraggedRow(graphics, mouse, scale);
        if (tooltip != null) graphics.renderTooltip(font, Component.literal(tooltip), x, y);
    }
}
