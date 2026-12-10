package ink.myumoon.portholequest.client.screen;

import com.mojang.blaze3d.platform.InputConstants;
import com.sighs.apricityui.event.MouseEvent;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.Box;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.loader.ClientLoader;
import com.sighs.apricityui.render.Base;
import com.sighs.apricityui.render.Drawer;
import com.sighs.apricityui.render.Mask;
import com.sighs.apricityui.screen.ApricityScreen;
import ink.myumoon.portholequest.PortholeQuest;
import ink.myumoon.portholequest.client.session.GuiSessionCache.ListState;
import ink.myumoon.portholequest.client.ui.PreparedIcon;
import ink.myumoon.portholequest.ftbq.FtbqBridge;
import ink.myumoon.portholequest.model.QuestLogSnapshot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Centers the authored AUI document and binds the current read-only FTBQ snapshot. */
public final class PortholeQuestScreen extends ApricityScreen {
    private static final ResourceLocation BACKGROUND = ResourceLocation.fromNamespaceAndPath(
            PortholeQuest.MODID, "textures/gui/main/porthole_main_normal.png");
    private static final int WHEEL_STEP = 50;

    private final QuestLogSnapshot snapshot;
    private final ListState initialState;
    private final Consumer<ListState> saveState;
    private ScreenViewState detail;
    private Document boundDocument;
    private long boundGeneration = -1;
    private Element entries;
    private PreparedIcon drawnIcon;
    private CompletableFuture<Void> resourceReload;
    private double listScroll;
    private int frameLeft;
    private int frameTop;

    public PortholeQuestScreen(QuestLogSnapshot snapshot, ListState state, Consumer<ListState> saveState) {
        super("screens/quest_log.html");
        this.snapshot = snapshot;
        this.initialState = state;
        this.saveState = saveState;
        detail = ScreenViewState.fromSession(state.detail()).retainValid(snapshot);
        listScroll = state.scrollTop();
        setPauseGame(snapshot.pauseGame());
        setShowDefaultBackground(true);
    }

    public boolean hasCurrentContext(FtbqBridge bridge) {
        return bridge.hasCurrentContext(snapshot);
    }

    @Override
    protected void init() {
        super.init();
        bindCurrentDocument();
    }

    @Override
    public void resize(Minecraft minecraft, int width, int height) {
        super.resize(minecraft, width, height);
        bindCurrentDocument();
    }

    private Document bindCurrentDocument() {
        Document document = getLinkedDocument();
        if (document == null || document.isDisposed()) return null;
        var viewport = document.getViewport();
        float scale = viewport.renderScale();
        frameLeft = (int) Math.floor((width - viewport.layoutWidth() * scale) / 2);
        frameTop = (int) Math.floor((height - viewport.layoutHeight() * scale) / 2);
        document.setViewportTransform(scale, scale, frameLeft, frameTop);
        long generation = document.getRefreshGeneration();
        if (document == boundDocument && generation == boundGeneration) return document;

        // AUI must not route the same pointer input to the centered document globally.
        document.setManuallyRendered(true);
        entries = require(document, "#list-entries");
        require(document, "#list-heading").setTextContent(Component.translatable("ui.portholequest.group.all").getString());
        entries.replaceChildren();
        for (var group : snapshot.groups()) for (var chapter : group.chapters()) {
            Element block = append(document, entries, "chapter-block", "");
            Element chapterRow = append(document, block, "chapter-row", "");
            append(document, chapterRow, "list-sprite chapter-open", "");
            append(document, chapterRow, "left-chapter-title list-title-text", chapter.title());
            bindSelection(document, generation, chapterRow, ScreenViewState.chapter(chapter.id()));
            for (var entry : chapter.entries()) {
                Element row = append(document, block, "quest-row", "");
                String status = switch (entry.state()) {
                    case REWARD -> "reward";
                    case COMPLETED -> "complete";
                    case STARTED, AVAILABLE -> "available";
                    case LOCKED -> "locked";
                };
                row.setAttribute("data-state", status);
                append(document, row, "list-sprite quest-status status-" + status, "");
                append(document, row, "left-quest-title list-title-text", entry.title());
                var header = snapshot.questHeaders().get(entry.questId());
                if (header == null) continue;
                ScreenViewState selection = header.detailsAvailable() ? ScreenViewState.quest(entry)
                        : new ScreenViewState(ScreenViewState.Kind.LOCKED_QUEST,
                                entry.chapterId(), entry.entryId(), entry.questId());
                bindSelection(document, generation, row, selection);
            }
        }
        if (snapshot.entryCount() == 0) {
            append(document, entries, "empty-row", Component.translatable("ui.portholequest.list_no_quests").getString());
        }
        bindDetail(document);
        document.commitRenderState();
        double limit = Math.max(0, entries.scrollHeight - Box.of(entries).innerSize().height());
        listScroll = Math.min(listScroll, limit);
        // Restore both the visible offset and animation target after the new DOM has been laid out.
        entries.scrollTop = listScroll;
        entries.setScrollTop(listScroll);
        entries.getLayout().invalidateScrollVersion();
        document.markDirty(entries, Drawer.REPAINT | Drawer.HITTEST);
        document.commitRenderState();
        boundDocument = document;
        boundGeneration = generation;
        PortholeQuest.LOGGER.info("[PortholeQuest] Bound documentGeneration={} chapters={} entries={} frame={}x{} gui={}x{}",
                generation, snapshot.chapterCount(), snapshot.entryCount(), frameLeft, frameTop, width, height);
        return document;
    }

    private void bindSelection(Document document, long generation, Element row, ScreenViewState selection) {
        row.addEventListener("click", event -> {
            if (document != getLinkedDocument() || !document.isCurrentGeneration(generation)
                    || !(event instanceof MouseEvent mouse) || mouse.button != 0) return;
            detail = selection;
            bindDetail(document);
            PortholeQuest.LOGGER.debug("[PortholeQuest] Selected kind={} chapter={} entry={}",
                    detail.kind(), detail.chapterId(), detail.entryId());
        });
    }

    private void bindDetail(Document document) {
        Element panel = require(document, "#detail-panel");
        panel.replaceChildren();
        drawnIcon = null;
        if (detail.kind() == ScreenViewState.Kind.BLANK) {
            appendId(document, panel, "blank-title", snapshot.bookTitle());
            return;
        }
        var chapter = snapshot.groups().stream().flatMap(group -> group.chapters().stream())
                .filter(entry -> entry.id() == detail.chapterId()).findFirst().orElseThrow();
        String title = chapter.title();
        var chapterHeader = snapshot.chapterHeaders().get(chapter.id());
        String iconJson = chapterHeader.iconJson();
        String subtitle = chapterHeader.subtitle();
        if (detail.kind() != ScreenViewState.Kind.CHAPTER) {
            var entry = chapter.entries().stream().filter(candidate -> candidate.entryId() == detail.entryId())
                    .findFirst().orElseThrow();
            var header = snapshot.questHeaders().get(entry.questId());
            title = entry.title();
            iconJson = header.iconJson();
            subtitle = detail.kind() == ScreenViewState.Kind.LOCKED_QUEST ? "" : header.subtitle();
        }
        Element header = appendId(document, panel, "detail-header", "");
        append(document, header, "list-sprite detail-icon-frame", "");
        var icon = PreparedIcon.parse(iconJson);
        Element iconElement = icon.createElement(document);
        if (iconElement != null) {
            iconElement.setAttribute("id", "detail-icon");
            header.appendChild(iconElement);
        } else {
            drawnIcon = icon;
        }
        Element titleElement = appendId(document, header, "detail-title", title);
        titleElement.setInlineStyleProperty("text-align", "center");
        append(document, header, "list-sprite detail-title-divider", "");
        appendId(document, header, "detail-subtitle", subtitle);

        Element content = appendId(document, panel, "detail-content", "");
        if (detail.kind() == ScreenViewState.Kind.LOCKED_QUEST) {
            append(document, content, "detail-note", Component.translatable("ui.portholequest.detail_unavailable").getString());
        } else if (detail.kind() == ScreenViewState.Kind.QUEST) {
            var quest = snapshot.questDetails().get(detail.questId());
            if (quest == null) return;
            if (!quest.descriptionHidden()) for (String line : quest.descriptionLines()) {
                append(document, content, "quest-description", line);
            }
            for (var task : quest.tasks()) append(document, content, "quest-description", task.title());
        }
    }

    private static Element append(Document document, Element parent, String classes, String text) {
        Element element = document.createElement("div");
        element.setAttribute("class", classes);
        element.setTextContent(text);
        // AUI can replace a plain div with its registered implementation on attach.
        return parent.appendChild(element);
    }

    private static Element appendId(Document document, Element parent, String id, String text) {
        Element element = document.createElement("div");
        element.setAttribute("id", id);
        element.setTextContent(text);
        return parent.appendChild(element);
    }

    private static Element require(Document document, String selector) {
        Element element = document.querySelector(selector);
        if (element == null) throw new IllegalStateException("Missing journal node " + selector);
        return element;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (isShowDefaultBackground()) renderBackground(graphics);
        Document document = bindCurrentDocument();
        if (document == null) return;
        var viewport = document.getViewport();
        float scale = viewport.renderScale();
        var pose = graphics.pose();
        pose.pushPose();
        try {
            pose.translate(frameLeft, frameTop, 0);
            pose.scale(scale, scale, 1);
            // The authored art includes 12 transparent pixels on either side of the DOM.
            graphics.blit(BACKGROUND, -12, 0, 0, 0, 360, 208, 360, 208);
        } finally {
            pose.popPose();
        }
        graphics.flush();

        // Set the clip before translating the pose. Mask applies the frame offset itself.
        Mask.resetDepth(viewport.layoutWidth(), viewport.layoutHeight());
        Mask.pushSurfaceClip(pose, viewport.layoutWidth(), viewport.layoutHeight(), frameLeft, frameTop, scale, scale);
        pose.pushPose();
        pose.translate(frameLeft, frameTop, 0);
        pose.scale(scale, scale, 1);
        Mask.pushScissorScale(viewport.scissorScale(), pose);
        try {
            Base.drawEmbeddedDocument(pose, document, document);
            Minecraft.getInstance().renderBuffers().bufferSource().endBatch();
            if (drawnIcon != null) drawnIcon.draw(graphics, 224, 23, 16, 16);
        } finally {
            Mask.popScissorScale();
            pose.popPose();
            Mask.popSurfaceClip();
        }
        listScroll = entries.getTargetScrollTop();
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        // Vanilla handles F3+T in-world. The journal must handle the chord while it owns input.
        if (key == GLFW.GLFW_KEY_T && InputConstants.isKeyDown(minecraft.getWindow().getWindow(), GLFW.GLFW_KEY_F3)) {
            if (resourceReload == null || resourceReload.isDone()) {
                Document document = boundDocument;
                long generation = boundGeneration;
                resourceReload = minecraft.reloadResourcePacks().thenRunAsync(() -> {
                    if (minecraft.screen == this && getLinkedDocument() == document
                            && document != null && document.isCurrentGeneration(generation)) {
                        ClientLoader.reload();
                    }
                }, minecraft);
            }
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        return dispatch("mousedown", mouseX, mouseY, button, 0);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return dispatch("mouseup", mouseX, mouseY, button, 0);
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        dispatch("mousemove", mouseX, mouseY, -1, 0);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        return dispatch("wheel", mouseX, mouseY, -1, -delta * WHEEL_STEP);
    }

    private boolean dispatch(String type, double mouseX, double mouseY, int button, double wheelDelta) {
        Document document = bindCurrentDocument();
        if (document == null) return false;
        double scale = document.getViewport().renderScale();
        Position local = document.guiToDocumentPosition(new Position(mouseX, mouseY));
        MouseEvent event = new MouseEvent(type, local, button);
        event.setTrusted(true);
        event.deltaY = event.scrollDelta = wheelDelta / scale;
        event.shiftKey = hasShiftDown();
        event.cancelable = wheelDelta != 0;
        // AUI's pointer dispatch expects local coordinates at a unit viewport transform.
        document.setViewportTransform(1, 1, 0, 0);
        try {
            MouseEvent.tiggerEvent(event, document);
        } finally {
            document.setViewportTransform(scale, scale, frameLeft, frameTop);
        }
        return true;
    }

    @Override
    public void removed() {
        saveState.accept(new ListState(initialState.filter(), initialState.defaultExpanded(), initialState.expanded(),
                listScroll, initialState.group(), detail.toSession(), 0));
        boundDocument = null;
        entries = null;
        drawnIcon = null;
        super.removed();
    }
}
