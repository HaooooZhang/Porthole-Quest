package ink.myumoon.portholequest.client.screen;

import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.client.Client;
import com.sighs.apricityui.dev.resource.ResourcePreviewDialog;
import com.sighs.apricityui.event.MouseEvent;
import com.sighs.apricityui.layout.Box;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.loader.ClientLoader;
import com.sighs.apricityui.render.Base;
import com.sighs.apricityui.render.Drawer;
import com.sighs.apricityui.render.FrameTimingHud;
import com.sighs.apricityui.render.Mask;
import com.sighs.apricityui.resource.Font;
import com.sighs.apricityui.screen.ApricityScreen;
import com.sighs.apricityui.style.Cursor;
import com.mojang.blaze3d.platform.InputConstants;
import ink.myumoon.portholequest.PortholeQuest;
import ink.myumoon.portholequest.client.ui.QuestLogView;
import ink.myumoon.portholequest.client.ui.JournalSounds;
import ink.myumoon.portholequest.client.ui.ChapterGroupTabView;
import ink.myumoon.portholequest.client.ui.DetailHeaderView;
import ink.myumoon.portholequest.client.ui.ChapterDetailView;
import ink.myumoon.portholequest.client.ui.QuestDetailView;
import ink.myumoon.portholequest.client.ui.DescriptionDialog;
import ink.myumoon.portholequest.client.ui.JournalDialogSurface;
import ink.myumoon.portholequest.client.ui.QuestFlowchartDialog;
import ink.myumoon.portholequest.client.ui.QuestFlowchartDebug;
import ink.myumoon.portholequest.client.input.ChapterClickSequence;
import ink.myumoon.portholequest.client.input.PortholeKeyMappings;
import ink.myumoon.portholequest.client.sync.QuestAction;
import ink.myumoon.portholequest.model.QuestFlowchartLayout;
import ink.myumoon.portholequest.model.ChapterGroupTabs;
import ink.myumoon.portholequest.model.GroupSelection;
import ink.myumoon.portholequest.client.session.GuiSessionCache.ListState;
import ink.myumoon.portholequest.Config;
import ink.myumoon.portholequest.client.sync.FlowchartLayouts;
import ink.myumoon.portholequest.model.ListFilter;
import ink.myumoon.portholequest.model.QuestLogSnapshot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import org.lwjgl.glfw.GLFW;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.settings.KeyModifier;

import java.net.URISyntaxException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

public final class PortholeQuestScreen extends ApricityScreen {
    private static final ResourceLocation MAIN_BACKGROUND = ResourceLocation.fromNamespaceAndPath(
            PortholeQuest.MODID, "textures/gui/main/porthole_main_normal.png");
    private static final int BACKGROUND_WIDTH = 360;
    private static final int BACKGROUND_HEIGHT = 208;
    private static final int BACKGROUND_LEFT = -12;
    private static final ResourceLocation DETAIL_CLIP = ResourceLocation.fromNamespaceAndPath(
            PortholeQuest.MODID, "textures/gui/main/clip_normal.png");
    private static final int CLIP_WIDTH = 58;
    private static final int CLIP_HEIGHT = 21;
    private static final int CLIP_BOTTOM = 12;
    private static final ResourceLocation BACK_NORMAL = ResourceLocation.fromNamespaceAndPath(
            PortholeQuest.MODID, "textures/gui/main/metal_trim_normal.png");
    private static final ResourceLocation BACK_HOVER = ResourceLocation.fromNamespaceAndPath(
            PortholeQuest.MODID, "textures/gui/main/metal_trim_hover.png");
    private static final int BACK_SIZE = 28;
    private static final int BACK_LEFT = 336 - BACK_SIZE + 1;
    private static final int BACK_TOP = 208 - BACK_SIZE + 1;
    private static final int JOURNAL_WHEEL_STEP = 50;
    private static Boolean lastUnicodeFont;

    private QuestLogSnapshot snapshot;
    private final ScreenRefreshGuard refreshGuard = new ScreenRefreshGuard();
    private Document boundDocument;
    private long boundGeneration = -1;
    private long boundFontMetricsRevision = -1;
    private int frameLeft;
    private int frameTop;
    private Position previousMouse;
    private ListFilter filter;
    private final boolean defaultExpanded;
    private final Map<Long, Boolean> expanded;
    private final Consumer<ListState> saveState;
    private java.util.concurrent.CompletableFuture<Void> resourceReload;
    private final Consumer<LinkReturn> resumeAfterLink;
    private final Consumer<QuestAction> actionHandler;
    @FunctionalInterface
    public interface PageReader {
        QuestLogSnapshot read(QuestLogSnapshot list, long id);
    }

    private final PageReader pageReader;
    private final PageReader graphReader;
    private final FlowchartLayouts layouts;
    private FlowchartLayouts.Request layoutRequest;
    private long layoutStarted;
    private ScreenViewState layoutSource;
    private QuestLogSnapshot listSnapshot;
    private Set<QuestAction> pendingActions = Set.of();

    private double listScroll;
    private double detailScroll;
    private boolean listDirty;
    private boolean detailDirty;
    private boolean chapterDetailDirty;
    private long bindingVersion;
    private long listVersion;
    private GroupSelection requestedGroup;
    private GroupSelection effectiveGroup = GroupSelection.ALL;
    private List<ChapterGroupTabs.Slot> tabs = List.of();
    private QuestLogSnapshot projectedSnapshot;
    private ListFilter projectedFilter;
    private int projectedWidth = -1;
    private int projectedHeight = -1;
    private double projectedScale = Double.NaN;
    private List<QuestLogSnapshot.Group> visibleGroups = List.of();
    private ChapterGroupTabs.Slot pressedTab;
    private ScreenViewState detail = ScreenViewState.BLANK;
    private final ScreenStateHistory detailHistory;
    private DetailHeaderView detailHeader;
    private boolean boundFlowchartEnabled;
    private boolean boundChapterDetailProgress;
    private Config.DetailHeaderLayout boundDetailHeaderLayout;
    private InputConstants.Key boundFlowchartKey;
    private KeyModifier boundFlowchartModifier;
    private InputConstants.Key boundTrackKey;
    private KeyModifier boundTrackModifier;
    private InputConstants.Key heldFlowchartInput;
    private InputConstants.Key heldTrackInput;
    private QuestDetailView questDetail;
    private DescriptionDialog descriptionDialog;
    private QuestFlowchartDialog flowchartDialog;
    private long flowchartLoadSequence;
    private FlowchartLoad pendingFlowchartLoad;

    private QuestLogView.Window listWindow;
    private List<QuestLogView.HoverTarget> hoverTargets = List.of();
    private final ChapterClickSequence chapterClicks = new ChapterClickSequence();
    private boolean chapterClickedThisRelease;
    private boolean pressedFrameBack;
    private long detailOpenedAt;
    private boolean descriptionExpanded;
    private QuestDetailView.HitResult questDetailHover = QuestDetailView.HitResult.EMPTY;
    private double questDetailHoverX = Double.NaN;
    private double questDetailHoverY = Double.NaN;
    private long questDetailHoverBindingVersion = -1;
    private long questDetailHoverGeneration = -1;
    private double questDetailHoverScroll = Double.NaN;

    public PortholeQuestScreen(QuestLogSnapshot snapshot, ListState state, Consumer<ListState> saveState,
                               Consumer<QuestAction> actionHandler, Consumer<LinkReturn> resumeAfterLink,
                               PageReader pageReader, PageReader graphReader, FlowchartLayouts layouts) {

        super("screens/quest_log.html");
        this.pageReader = pageReader;
        this.graphReader = graphReader;
        this.layouts = layouts;
        this.listSnapshot = snapshot;
        this.snapshot = snapshot;
        this.detailHistory = new ScreenStateHistory(Config.MAX_DETAIL_HISTORY.get());
        this.filter = state.filter();
        this.defaultExpanded = state.defaultExpanded();
        this.expanded = new HashMap<>(state.expanded());
        this.listScroll = state.scrollTop();
        this.detailScroll = state.detailScroll();
        this.descriptionExpanded = state.descriptionExpanded();
        this.detail = ScreenViewState.fromSession(state.detail()).retainValid(snapshot);
        if (!loadPage(detail)) this.detail = ScreenViewState.BLANK;
        this.saveState = saveState;
        this.actionHandler = actionHandler;
        this.resumeAfterLink = resumeAfterLink;
        this.requestedGroup = state.group().retainValid(snapshot);
        this.effectiveGroup = this.requestedGroup;
        pruneChapterState();
        setPauseGame(snapshot.pauseGame());
        setShowDefaultBackground(true);
    }

    @Override
    protected void init() {
        refreshGuard.initializeView();
        captureListScroll();
        captureDetailScroll();
        resetPressedInputs();
        refreshVanillaFontOptions();
        super.init();
        bindCurrentDocument();
    }

    private static void refreshVanillaFontOptions() {
        var options = Minecraft.getInstance().options;
        boolean unicodeFont = options.forceUnicodeFont().get();
        if (lastUnicodeFont == null || lastUnicodeFont != unicodeFont) {
            // Vanilla updates these font filters in place. Its resource reload listener does not run.
            Font.prepareReload();
            lastUnicodeFont = unicodeFont;
        }
    }

    @Override
    public void resize(Minecraft minecraft, int width, int height) {
        captureDetailScroll();
        chapterClicks.reset();
        super.resize(minecraft, width, height);
        // ApricityScreen reapplies the viewport after init, resetting its input offsets.
        updateFrameTransform();
    }

    private void updateFrameTransform() {
        Document document = getLinkedDocument();
        if (document == null) return;
        var viewport = document.getViewport();
        double scale = viewport.renderScale();
        // Integer MC GUI origins keep texture pixels crisp, including odd-sized windows.
        frameLeft = (int) Math.floor((width - viewport.layoutWidth() * scale) / 2);
        frameTop = (int) Math.floor((height - viewport.layoutHeight() * scale) / 2);
        document.setViewportTransform(scale, scale, frameLeft, frameTop);
    }

    private boolean isFrameBack(double mouseX, double mouseY) {
        Document document = getLinkedDocument();
        if (document == null || document.isDisposed()) return false;
        updateFrameTransform();
        double scale = document.getViewport().renderScale();
        double x = (mouseX - frameLeft) / scale - BACK_LEFT;
        double y = (mouseY - frameTop) / scale - BACK_TOP;
        // The metal occupies the lower-right triangle; its diagonal starts at pixel 24.
        return x >= 0 && x < BACK_SIZE && y >= 0 && y < BACK_SIZE
                && Math.floor(x) + Math.floor(y) >= BACK_SIZE - 4;
    }

    private MouseEvent pointerEvent(String type, double mouseX, double mouseY, int button) {
        MouseEvent event = new MouseEvent(type, new Position(mouseX, mouseY), button);
        event.setTrusted(true);
        return event;
    }

    private boolean dispatchPointer(MouseEvent event) {
        Document document = getLinkedDocument();
        if (document == null || document.isDisposed()) return false;
        updateFrameTransform();
        JournalDialogSurface.dispatch(document, event, document.getViewport().renderScale(), frameLeft, frameTop);
        return true;
    }

    private void dispatchDescriptionPointer(MouseEvent event) {
        descriptionDialog.dispatch(event, width, height, this::closeDescription, this::handleDescriptionClick);
    }

    private void dispatchFlowchartPointer(MouseEvent event) {
        flowchartDialog.dispatch(event, width, height, this::closeFlowchart, this::openFlowchartQuest);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
        if (preparingGraph()) return true;
        if (flowchartDialog != null) {
            MouseEvent event = pointerEvent("wheel", mouseX, mouseY, -1);
            event.deltaY = -scrollY;
            event.shiftKey = hasShiftDown();
            event.cancelable = true;
            dispatchFlowchartPointer(event);
            return true;
        }
        MouseEvent event = pointerEvent("wheel", mouseX, mouseY, -1);
        // Each document converts the wheel delta for its own surface.
        event.deltaY = event.scrollDelta = -scrollY * JOURNAL_WHEEL_STEP;
        event.cancelable = true;
        if (descriptionDialog != null) {
            dispatchDescriptionPointer(event);
            return true;
        }
        chapterClicks.reset();
        if (tabAt(mouseX, mouseY) != null) return true;
        return dispatchPointer(event);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (preparingGraph()) return true;
        if (flowchartDialog != null) {
            dispatchFlowchartPointer(pointerEvent("mousedown", mouseX, mouseY, button));
            return true;
        }
        if (descriptionDialog != null) {
            dispatchDescriptionPointer(pointerEvent("mousedown", mouseX, mouseY, button));
            return true;
        }
        InputConstants.Key input = InputConstants.Type.MOUSE.getOrCreate(button);
        if (tryTrackQuest(input) || tryOpenFlowchart(input)) return true;
        pressedFrameBack = false;
        if (button == 0 && isFrameBack(mouseX, mouseY)) {
            chapterClicks.reset();
            pressedTab = null;
            pressedFrameBack = true;
            return true;
        }
        if (button == 0 && questDetail != null && detail.kind() == ScreenViewState.Kind.QUEST) {
            Document document = getLinkedDocument();
            if (document != null && !document.isDisposed()) {
                Position local = document.guiToDocumentPosition(new Position(mouseX, mouseY));
                Style style = questDetail.styleAt(local.x, local.y);
                if (style != null && style.getClickEvent() != null) {
                    handleDescriptionClick(style);
                    return true;
                }
            }
        }
        var tab = tabAt(mouseX, mouseY);
        if (tab != null) {
            chapterClicks.reset();
            if (button == 0) pressedTab = tab;
            return true;
        }
        return dispatchPointer(pointerEvent("mousedown", mouseX, mouseY, button));
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        InputConstants.Key input = InputConstants.Type.MOUSE.getOrCreate(button);
        boolean trackRelease = input.equals(heldTrackInput);
        if (trackRelease) heldTrackInput = null;
        boolean shortcutRelease = input.equals(heldFlowchartInput);
        if (shortcutRelease) heldFlowchartInput = null;
        if (preparingGraph()) return true;
        if (flowchartDialog != null) {
            QuestFlowchartDialog dialog = flowchartDialog;
            dispatchFlowchartPointer(pointerEvent("mouseup", mouseX, mouseY, button));
            if (button == 0) dialog.mouseReleased();
            return true;
        }
        if (descriptionDialog != null) {
            dispatchDescriptionPointer(pointerEvent("mouseup", mouseX, mouseY, button));
            return true;
        }
        if (trackRelease || shortcutRelease) return true;
        if (button == 0 && pressedFrameBack) {
            pressedFrameBack = false;
            if (isFrameBack(mouseX, mouseY)) returnFromHistory();
            return true;
        }
        if (button == 0 && pressedTab != null) {
            var pressed = pressedTab;
            pressedTab = null;
            var tab = tabAt(mouseX, mouseY);
            if (pressed.equals(tab)) changeGroup(tab.selection());
            return true;
        }
        if (tabAt(mouseX, mouseY) != null) return true;
        chapterClickedThisRelease = false;
        boolean handled = dispatchPointer(pointerEvent("mouseup", mouseX, mouseY, button));
        if (!chapterClickedThisRelease) chapterClicks.reset();
        return handled;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (preparingGraph()) return true;
        if (flowchartDialog != null) {
            flowchartDialog.mouseDragged(mouseX, mouseY, button);
            return true;
        }
        if (descriptionDialog != null) return true; // Mouse movement already goes to the AUI scrollbar.
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        if (preparingGraph()) return;
        if (descriptionDialog == null && flowchartDialog == null) {
            QuestDetailView.HitResult detailHover = resolveQuestDetailHover(mouseX, mouseY);
            if (questDetail != null) questDetail.setHoveredDescriptionStyle(detailHover.style());
        }
        MouseEvent event = pointerEvent("mousemove", mouseX, mouseY, -1);
        if (previousMouse != null) {
            event.movementX = mouseX - previousMouse.x;
            event.movementY = mouseY - previousMouse.y;
        }
        previousMouse = new Position(mouseX, mouseY);
        if (flowchartDialog != null) dispatchFlowchartPointer(event);
        else if (descriptionDialog != null) dispatchDescriptionPointer(event);
        else dispatchPointer(event);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        refreshGuard.beginFrame(System.nanoTime());
        Document renderingDocument = getLinkedDocument();
        long renderingGeneration = renderingDocument == null ? -1 : renderingDocument.getRefreshGeneration();
        long renderingBinding = bindingVersion;
        boolean completed = false;
        updateFrameTransform();
        // ApricityScreen 1.2.7 draws at (0,0). Apply our offset only to this document;
        // persistent documents, the cursor, and development overlays stay in screen space.
        FrameTimingHud.beginFrame();
        try {
            // Match vanilla container screens: dim the world without applying menu blur.
            if (isShowDefaultBackground()) graphics.fillGradient(0, 0, width, height, 0xC0101010, 0xD0101010);
            Document document = getLinkedDocument();
            if (listWindow != null && !listDirty && document != null && document == boundDocument
                    && document.isCurrentGeneration(boundGeneration)) listWindow.sync();
            float tabScale = document == null ? 1 : document.getViewport().renderScale();
            for (var tab : tabs) if (!tab.selection().equals(effectiveGroup)) {
                ChapterGroupTabView.draw(graphics, tab, false, frameLeft, frameTop, tabScale);
            }
            drawJournalBackground(graphics, tabScale);
            graphics.flush();
            if (document != null) {
                var viewport = document.getViewport();
                // drawScreenDocument resets Mask and discards surface offsets. The embedded
                // draw path preserves this explicit local-to-GUI clipping transform.
                Mask.resetDepth(viewport.layoutWidth(), viewport.layoutHeight());
                Mask.pushSurfaceClip(graphics.pose(), viewport.layoutWidth(), viewport.layoutHeight(),
                        frameLeft, frameTop, viewport.renderScale(), viewport.renderScale());
                graphics.pose().pushPose();
                graphics.pose().translate(frameLeft, frameTop, 0);
                graphics.pose().scale(viewport.renderScale(), viewport.renderScale(), 1);
                Mask.pushScissorScale(viewport.scissorScale(), graphics.pose());
                try {
                    Base.drawEmbeddedDocument(graphics.pose(), document, document);
                } finally {
                    Mask.popScissorScale();
                    graphics.pose().popPose();
                    Mask.popSurfaceClip();
                }
                Minecraft.getInstance().renderBuffers().bufferSource().endBatch();
                if (document == boundDocument && document.isCurrentGeneration(boundGeneration)) {
                    QuestLogView.drawScrollbar(graphics, document, "#list-entries", frameLeft, frameTop);
                }
                // Tab/chapter-list refreshes set listDirty, but they do not replace
                // the native detail header. Keep drawing the current header until
                // the detail itself is dirty; otherwise the title flashes for the
                // frame(s) between the click and the list-only rebind.
                if (document == boundDocument && document.isCurrentGeneration(boundGeneration) && !detailDirty
                        && detailHeader != null) {
                    detailHeader.draw(graphics, font, frameLeft, frameTop, viewport.renderScale(), Util.getMillis());
                }
                if (document == boundDocument && document.isCurrentGeneration(boundGeneration) && !detailDirty
                        && detail.kind() != ScreenViewState.Kind.BLANK) {
                    if (questDetail != null) {
                        QuestDetailView.HitResult detailHover = resolveQuestDetailHover(mouseX, mouseY);
                        questDetail.setHoveredDescriptionStyle(detailHover.style());
                        questDetail.draw(graphics, frameLeft, frameTop, viewport.renderScale());
                    }
                    QuestLogView.drawScrollbar(graphics, document, "#detail-content", frameLeft, frameTop);
                }
            }
            ResourcePreviewDialog.draw(graphics.pose(), document);
            Base.drawPersistentScreenDocuments(graphics.pose(), document);
            graphics.flush();
            drawFrameBack(graphics, mouseX, mouseY, tabScale);
            for (var tab : tabs) if (tab.selection().equals(effectiveGroup)) {
                ChapterGroupTabView.draw(graphics, tab, true, frameLeft, frameTop, tabScale);
            }
            drawDetailClip(graphics, document, tabScale);
            if (descriptionDialog != null) {
                graphics.flush();
                descriptionDialog.draw(graphics, width, height, mouseX, mouseY,
                        this::closeDescription, this::handleDescriptionClick);
                graphics.flush();
            }
            if (flowchartDialog != null) {
                graphics.flush();
                FlowchartLoad load = pendingFlowchartLoad;
                long drawStarted = load == null ? 0 : System.nanoTime();
                flowchartDialog.draw(graphics, width, height, mouseX, mouseY,
                        this::closeFlowchart, this::openFlowchartQuest);
                graphics.flush();
                if (load != null) {
                    long drawFinished = System.nanoTime();
                    pendingFlowchartLoad = null;
                    // CPU draw submission, including flush; this does not wait for GPU completion.
                    PortholeQuest.LOGGER.info(
                            "[PortholeQuest Flowchart] first-frame load={} operation={} drawCpuMs={} untilFirstDrawMs={} thread={}",
                            load.id(), load.operation(), millis(drawFinished - drawStarted),
                            millis(drawFinished - load.started()), Thread.currentThread().getName());
                }
            }
            var hovered = tabAt(mouseX, mouseY);
            graphics.pose().pushPose();
            graphics.pose().translate(0, 0, descriptionDialog == null && flowchartDialog == null
                    ? 500 : JournalDialogSurface.TOOLTIP_Z);
            try {
                if (descriptionDialog != null) {
                    Style style = descriptionDialog.hoveredStyle();
                    if (style != null) graphics.renderComponentHoverEffect(font, style, mouseX, mouseY);
                } else if (flowchartDialog != null) {
                    List<Component> tooltip = flowchartDialog.tooltip();
                    if (!tooltip.isEmpty()) graphics.renderComponentTooltip(font, tooltip, mouseX, mouseY);
                } else if (preparingGraph()) {
                    graphics.fill(0, 0, width, height, 0x88000000);
                    graphics.drawCenteredString(font, Component.translatable("ui.portholequest.flowchart.loading"),
                            width / 2, height / 2 - 4, 0xffffffff);
                } else if (hovered != null) graphics.renderTooltip(font, Component.literal(hovered.title()), mouseX, mouseY);
                else {
                    drawQuestTooltip(graphics, mouseX, mouseY);
                    if (questDetail != null) {
                        Style style = resolveQuestDetailHover(mouseX, mouseY).style();
                        if (style != null) graphics.renderComponentHoverEffect(font, style, mouseX, mouseY);
                    }
                    drawQuestDetailTooltip(graphics, mouseX, mouseY);
                }
            } finally {
                graphics.pose().popPose();
            }
            graphics.flush();
            Cursor.drawPseudoCursor(graphics.pose());
            graphics.flush();
            completed = true;
        } finally {
            try {
                FrameTimingHud.endFrame();
                Client.drawFrameTimingHud(graphics);
            } finally {
                refreshGuard.finishFrame(System.nanoTime(), completed && renderingDocument == getLinkedDocument()
                        && renderingDocument != null && renderingDocument.isCurrentGeneration(renderingGeneration)
                        && renderingBinding == bindingVersion && isViewReadyForRefresh());
            }
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_T && InputConstants.isKeyDown(minecraft.getWindow().getWindow(), GLFW.GLFW_KEY_F3)) {
            if (resourceReload == null || resourceReload.isDone()) {
                Document document = boundDocument;
                long generation = boundGeneration;
                resourceReload = minecraft.reloadResourcePacks().thenRunAsync(() -> {
                    if (minecraft.screen == this && getLinkedDocument() == document
                            && document != null && document.isCurrentGeneration(generation)) ClientLoader.reload();
                }, minecraft);
            }
            return true;
        }
        if (flowchartDialog != null || descriptionDialog != null) return true;
        // Forge has already delivered KeyPressed.Pre (including AUI's focused DOM handler).
        // The parent still owns Escape and AUI's reload/viewport controls.
        if (super.keyPressed(keyCode, scanCode, modifiers)) return true;
        InputConstants.Key input = InputConstants.getKey(keyCode, scanCode);
        return tryTrackQuest(input) || tryOpenFlowchart(input);
    }

    public static void onDialogKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        if (!(event.getScreen() instanceof PortholeQuestScreen journal)) return;
        // Reserve modal shortcuts before AUI's global keyboard handler can consume them.
        if (journal.preparingGraph()) {
            if (event.getKeyCode() == GLFW.GLFW_KEY_ESCAPE) journal.closeFlowchart();
        } else if (journal.descriptionDialog != null) {
            switch (event.getKeyCode()) {
                case GLFW.GLFW_KEY_ESCAPE -> journal.closeDescription();
                case GLFW.GLFW_KEY_PAGE_UP -> journal.descriptionDialog.page(-1);
                case GLFW.GLFW_KEY_PAGE_DOWN -> journal.descriptionDialog.page(1);
                default -> { return; }
            }
        } else if (journal.flowchartDialog != null) {
            switch (event.getKeyCode()) {
                case GLFW.GLFW_KEY_ESCAPE -> journal.closeFlowchart();
                case GLFW.GLFW_KEY_LEFT -> journal.flowchartDialog.move(-1, 0);
                case GLFW.GLFW_KEY_RIGHT -> journal.flowchartDialog.move(1, 0);
                case GLFW.GLFW_KEY_UP -> journal.flowchartDialog.move(0, -1);
                case GLFW.GLFW_KEY_DOWN -> journal.flowchartDialog.move(0, 1);
                default -> { return; }
            }
        } else {
            return;
        }
        event.setCanceled(true);
    }

    private boolean tryTrackQuest(InputConstants.Key input) {
        if (detail.kind() != ScreenViewState.Kind.QUEST || !PortholeKeyMappings.TRACK.isActiveAndMatches(input)) return false;
        if (heldTrackInput == null) {
            heldTrackInput = input;
            QuestAction action = new QuestAction(QuestAction.Type.TOGGLE_TRACKING, detail.questId());
            if (!pendingActions.contains(action)) actionHandler.accept(action);
        }
        return true;
    }

    private boolean canOpenFlowchart() {
        return Config.FLOWCHART_ENABLED.get()
                && (detail.kind() == ScreenViewState.Kind.CHAPTER || detail.kind() == ScreenViewState.Kind.QUEST);
    }

    private boolean tryOpenFlowchart(InputConstants.Key input) {
        if (!canOpenFlowchart() || !PortholeKeyMappings.FLOWCHART.isActiveAndMatches(input)) return false;
        if (heldFlowchartInput == null) {
            heldFlowchartInput = input;
            pressedTab = null;
            pressedFrameBack = false;
            chapterClicks.reset();
            openFlowchart();
        }
        return true;
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        if (InputConstants.getKey(keyCode, scanCode).equals(heldTrackInput)) {
            heldTrackInput = null;
            return true;
        }
        if (InputConstants.getKey(keyCode, scanCode).equals(heldFlowchartInput)) {
            heldFlowchartInput = null;
            return true;
        }
        return flowchartDialog != null || descriptionDialog != null || super.keyReleased(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        return flowchartDialog != null || descriptionDialog != null || super.charTyped(codePoint, modifiers);
    }

    private void resetPressedInputs() {
        heldTrackInput = null;
        heldFlowchartInput = null;
        pressedTab = null;
        pressedFrameBack = false;
        previousMouse = null;
        if (flowchartDialog != null) flowchartDialog.mouseReleased();
        if (descriptionDialog != null) descriptionDialog.resetInput();
    }

    private boolean isViewReadyForRefresh() {
        Document document = getLinkedDocument();
        return document != null && document == boundDocument && document.isCurrentGeneration(boundGeneration)
                && !listDirty && !detailDirty && !chapterDetailDirty
                && Font.getMetricsRevision() == boundFontMetricsRevision
                // AUI 1.2.9 reports pending layout/render commits through this single check.
                && !document.hasPendingRenderState()
                && (descriptionDialog == null || !descriptionDialog.isScrolling())
                && (flowchartDialog == null || !flowchartDialog.isDragging());
    }

    public boolean beginSnapshotRefresh() {
        return refreshGuard.tryBeginRefresh(System.nanoTime(), isViewReadyForRefresh());
    }

    public boolean beginImmediateSnapshotRefresh() {
        return refreshGuard.tryBeginImmediateRefresh(System.nanoTime(), isViewReadyForRefresh());
    }

    public void finishSnapshotRefresh() { refreshGuard.finishRefresh(System.nanoTime()); }

    private void drawJournalBackground(GuiGraphics graphics, float scale) {
        var pose = graphics.pose();
        pose.pushPose();
        try {
            pose.translate(frameLeft, frameTop, 0);
            pose.scale(scale, scale, 1);
            // The authored 360px canvas has 12 transparent pixels on either side
            // of the 336px body. Keep its paper aligned with the existing DOM.
            graphics.blit(MAIN_BACKGROUND, BACKGROUND_LEFT, 0, 0, 0,
                    BACKGROUND_WIDTH, BACKGROUND_HEIGHT, BACKGROUND_WIDTH, BACKGROUND_HEIGHT);
        } finally {
            pose.popPose();
        }
    }

    private void drawDetailClip(GuiGraphics graphics, Document document, float scale) {
        if (document == null || document.isDisposed()) return;
        Element panel = document.querySelector("#detail-panel");
        if (panel == null) return;
        var bounds = panel.getBoundingClientRect();
        if (bounds.width <= 0) return;
        int left = (int) Math.floor(bounds.left + (bounds.width - CLIP_WIDTH) / 2);
        var pose = graphics.pose();
        pose.pushPose();
        try {
            // Outside the document clip: the decoration extends 9px above the book.
            // Follow Detail's actual center without adding a DOM box or input target.
            pose.translate(frameLeft, frameTop, 325);
            pose.scale(scale, scale, 1);
            graphics.blit(DETAIL_CLIP, left, CLIP_BOTTOM - CLIP_HEIGHT, 0, 0,
                    CLIP_WIDTH, CLIP_HEIGHT, CLIP_WIDTH, CLIP_HEIGHT);
        } finally {
            pose.popPose();
        }
        graphics.flush();
    }

    private void drawFrameBack(GuiGraphics graphics, double mouseX, double mouseY, float scale) {
        ResourceLocation texture = isFrameBack(mouseX, mouseY) ? BACK_HOVER : BACK_NORMAL;
        var pose = graphics.pose();
        pose.pushPose();
        try {
            // Above native detail text and selected tabs, below tooltips and modals.
            pose.translate(frameLeft, frameTop, 350);
            pose.scale(scale, scale, 1);
            graphics.blit(texture, BACK_LEFT, BACK_TOP, 0, 0, BACK_SIZE, BACK_SIZE, BACK_SIZE, BACK_SIZE);
        } finally {
            pose.popPose();
        }
        graphics.flush();
    }

    @Override
    public void tick() {
        refreshVanillaFontOptions();
        super.tick();
        if (!Minecraft.getInstance().isWindowActive()) resetPressedInputs();
        detailHistory.setLimit(Config.MAX_DETAIL_HISTORY.get());
        boolean flowchartEnabled = Config.FLOWCHART_ENABLED.get();
        if (!flowchartEnabled) setFlowchartDialog(null);
        else finishLayout();
        if (flowchartEnabled != boundFlowchartEnabled) detailDirty = true;
        if (detail.kind() == ScreenViewState.Kind.CHAPTER
                && Config.SHOW_CHAPTER_DETAIL_PROGRESS.get() != boundChapterDetailProgress) chapterDetailDirty = true;
        if (canOpenFlowchart()
                && (!PortholeKeyMappings.FLOWCHART.getKey().equals(boundFlowchartKey)
                || PortholeKeyMappings.FLOWCHART.getKeyModifier() != boundFlowchartModifier)) detailDirty = true;
        if (detail.kind() == ScreenViewState.Kind.QUEST
                && (!PortholeKeyMappings.TRACK.getKey().equals(boundTrackKey)
                || PortholeKeyMappings.TRACK.getKeyModifier() != boundTrackModifier)) detailDirty = true;
        if (detailHeaderLayout() != boundDetailHeaderLayout) detailDirty = true;
        captureListScroll();
        captureDetailScroll();
        refreshTabs();
        Document document = getLinkedDocument();
        if (listDirty || detailDirty || chapterDetailDirty || document != boundDocument
                || document != null && (document.getRefreshGeneration() != boundGeneration
                || Font.getMetricsRevision() != boundFontMetricsRevision)) {
            try {
                bindCurrentDocument();
            } catch (RuntimeException exception) {
                PortholeQuest.LOGGER.error("[PortholeQuest R1] Document rebuild failed", exception);
                onClose();
                var player = Minecraft.getInstance().player;
                if (player != null) player.displayClientMessage(Component.translatable("message.portholequest.open_failed"), true);
            }
        }
        updateFrameTransform();
    }

    private QuestLogSnapshot page(QuestLogSnapshot list, ScreenViewState state) {
        return switch (state.kind()) {
            case QUEST, LOCKED_QUEST -> pageReader.read(list, state.questId());
            default -> list;
        };
    }

    private boolean loadPage(ScreenViewState state) {
        QuestLogSnapshot next = page(listSnapshot, state);
        if (next == null) return false;
        snapshot = next;
        return true;
    }

    public void updateSnapshot(QuestLogSnapshot list) {
        var retained = detail.retainValid(list);
        QuestLogSnapshot updated = page(list, retained);
        if (updated == null) return;
        if (snapshot.equals(updated)) {
            if (flowchartDialog != null && Config.FLOWCHART_ENABLED.get()) {
                var next = refreshGraph(updated);
                if (next != null && !next.equals(flowchartDialog.graph())) {
                    flowchartDialog.updateGraph(next, chapterQuestIds(updated, detail.chapterId()));
                }
            }
            return;
        }
        listSnapshot = list;
        if (flowchartDialog == null && sameExceptPinned(snapshot, updated)) {
            snapshot = updated;
            Document document = getLinkedDocument();
            if (!listDirty && listWindow != null && document != null && document == boundDocument
                    && !document.isDisposed() && document.isCurrentGeneration(boundGeneration)) {
                listWindow.updatePins(updated);
                document.commitRenderState();
            } else {
                listDirty = true;
            }
            refreshTrackActionState();
            return;
        }
        QuestLogSnapshot previous = snapshot;
        long refreshStarted = flowchartDialog == null ? 0 : System.nanoTime();
        captureListScroll();
        captureDetailScroll();
        boolean detailStillValid = detail.equals(detail.retainValid(updated));
        // Prepare replacements before publishing them. No live FTBQ state or DOM work runs off-thread.
        long graphStarted = refreshStarted == 0 ? 0 : System.nanoTime();
        if (!detailStillValid) setFlowchartDialog(null);
        QuestFlowchartLayout.Graph preparedGraph = flowchartDialog != null && Config.FLOWCHART_ENABLED.get()
                ? refreshGraph(updated) : null;
        long graphNanos = graphStarted == 0 ? 0 : System.nanoTime() - graphStarted;
        DescriptionDialog preparedDescription = null;
        if (descriptionDialog != null && detailStillValid) {
            QuestLogSnapshot.QuestDetail current = updated.questDetails().get(descriptionDialog.questId());
            if (current != null && !current.descriptionHidden()) {
                QuestLogSnapshot.Entry entry = findQuestEntry(updated, descriptionDialog.questId());
                String title = entry == null ? "" : entry.title();
                preparedDescription = descriptionDialog.matches(title, current.description()) ? descriptionDialog
                        : new DescriptionDialog(descriptionDialog.questId(), title, current.description(), descriptionDialog.state());
            }
        }
        boolean selectedQuestChanged = (detail.kind() == ScreenViewState.Kind.QUEST
                || detail.kind() == ScreenViewState.Kind.LOCKED_QUEST)
                && (!previous.selectedIconJson().equals(updated.selectedIconJson())
                || !java.util.Objects.equals(previous.questDetails().get(detail.questId()), updated.questDetails().get(detail.questId()))
                || !java.util.Objects.equals(previous.questHeaders().get(detail.questId()), updated.questHeaders().get(detail.questId()))
                || !java.util.Objects.equals(findQuestEntry(previous, detail.questId()),
                        findQuestEntry(updated, detail.questId())));
        boolean selectedChapterChanged = detail.kind() == ScreenViewState.Kind.CHAPTER
                && (!java.util.Objects.equals(chapter(previous, detail.chapterId()), chapter(updated, detail.chapterId()))
                || !java.util.Objects.equals(previous.chapterHeaders().get(detail.chapterId()),
                updated.chapterHeaders().get(detail.chapterId())));
        snapshot = updated;
        setDescriptionDialog(preparedDescription);
        if (preparedGraph != null) flowchartDialog.updateGraph(preparedGraph, chapterQuestIds(updated, detail.chapterId()));
        pruneDetailHistory();
        detailDirty = !detailStillValid || selectedQuestChanged || selectedChapterChanged;
        chapterDetailDirty = detail.kind() == ScreenViewState.Kind.CHAPTER && selectedChapterChanged;
        chapterClicks.reset();
        pruneChapterState();
        requestedGroup = requestedGroup.retainValid(updated);
        listDirty |= !previous.groups().equals(updated.groups());
        setPauseGame(updated.pauseGame());
        bindCurrentDocument();
        if (preparedGraph != null) recordFlowchartLoad("refresh", refreshStarted, graphNanos, 0);
    }

    public boolean hasFileGeneration(long generation) {
        return snapshot.fileGeneration() == generation;
    }

    public QuestLogSnapshot snapshot() { return snapshot; }

    public void setPendingActions(Set<QuestAction> actions) {
        Set<QuestAction> next = Set.copyOf(actions);
        if (pendingActions.equals(next)) return;
        pendingActions = next;
        if (questDetail != null) questDetail.updatePendingActions(next);
        refreshTrackActionState();
    }

    private void refreshTrackActionState() {
        Document document = getLinkedDocument();
        if (document == null || document.isDisposed() || detail.kind() != ScreenViewState.Kind.QUEST) return;
        Element track = document.querySelector(".detail-action-track");
        if (track == null) return;
        QuestAction trackAction = new QuestAction(QuestAction.Type.TOGGLE_TRACKING, detail.questId());
        boolean waiting = pendingActions.contains(trackAction);
        boolean tracked = snapshot.isPinned(detail.questId());
        track.setAttribute("aria-disabled", Boolean.toString(waiting));
        Element label = track.querySelector(".detail-action-label");
        if (label != null) label.setTextContent(PortholeKeyMappings.trackLabel(tracked, false).getString());
        document.commitRenderState();
    }

    private static QuestLogSnapshot.Chapter chapter(QuestLogSnapshot source, long chapterId) {
        return source.groups().stream().flatMap(group -> group.chapters().stream())
                .filter(chapter -> chapter.id() == chapterId)
                .findFirst().orElse(null);
    }

    private static boolean sameExceptPinned(QuestLogSnapshot left, QuestLogSnapshot right) {
        return left.fileGeneration() == right.fileGeneration()
                && left.teamId().equals(right.teamId())
                && left.pauseGame() == right.pauseGame()
                && left.chapterHeaders().equals(right.chapterHeaders())
                && left.questHeaders().equals(right.questHeaders())
                && left.questDetails().equals(right.questDetails())
                && left.bookTitle().equals(right.bookTitle())
                && left.bookIconJson().equals(right.bookIconJson())
                && left.selectedIconJson().equals(right.selectedIconJson())
                && sameGroupsExceptPinned(left.groups(), right.groups());
    }

    private static boolean sameGroupsExceptPinned(List<QuestLogSnapshot.Group> left,
                                                   List<QuestLogSnapshot.Group> right) {
        if (left.size() != right.size()) return false;
        for (int groupIndex = 0; groupIndex < left.size(); groupIndex++) {
            var a = left.get(groupIndex);
            var b = right.get(groupIndex);
            if (a.id() != b.id() || a.fileOrder() != b.fileOrder() || !a.title().equals(b.title())
                    || a.chapters().size() != b.chapters().size()) return false;
            for (int chapterIndex = 0; chapterIndex < a.chapters().size(); chapterIndex++) {
                var leftChapter = a.chapters().get(chapterIndex);
                var rightChapter = b.chapters().get(chapterIndex);
                if (leftChapter.id() != rightChapter.id() || leftChapter.groupId() != rightChapter.groupId()
                        || !leftChapter.title().equals(rightChapter.title())
                        || !sameEntriesExceptPinned(leftChapter.entries(), rightChapter.entries())) return false;
            }
        }
        return true;
    }

    private static boolean sameEntriesExceptPinned(List<QuestLogSnapshot.Entry> left,
                                                    List<QuestLogSnapshot.Entry> right) {
        if (left.size() != right.size()) return false;
        for (int index = 0; index < left.size(); index++) {
            var a = left.get(index);
            var b = right.get(index);
            if (a.entryId() != b.entryId() || a.questId() != b.questId() || a.chapterId() != b.chapterId()
                    || !a.title().equals(b.title()) || a.link() != b.link() || a.started() != b.started()
                    || a.completed() != b.completed() || a.canStart() != b.canStart()
                    || a.progressPercent() != b.progressPercent() || a.unclaimedRewards() != b.unclaimedRewards()
                    || a.state() != b.state()) return false;
        }
        return true;
    }

    private Config.DetailHeaderLayout detailHeaderLayout() {
        return switch (detail.kind()) {
            case QUEST, LOCKED_QUEST -> Config.QUEST_DETAIL_HEADER_LAYOUT.get();
            case CHAPTER -> Config.CHAPTER_DETAIL_HEADER_LAYOUT.get();
            case BLANK -> null;
        };
    }

    private void bindCurrentDocument() {
        Document document = getLinkedDocument();
        if (document == null || document.isDisposed()) throw new IllegalStateException("Journal document is unavailable");
        // Our centered host renders and routes pointer input itself. Exclude this
        // document from AUI's global pointer route so events cannot be sent twice.
        document.setManuallyRendered(true);
        previousMouse = null;
        long generation = document.getRefreshGeneration();
        boolean documentChanged = document != boundDocument || generation != boundGeneration;
        long fontMetricsRevision = Font.getMetricsRevision();
        boolean fontMetricsChanged = fontMetricsRevision != boundFontMetricsRevision;
        if (fontMetricsChanged) document.invalidateFontMetrics();
        if (documentChanged || fontMetricsChanged) {
            chapterClicks.reset();
            resetPressedInputs();
            if (descriptionDialog != null) descriptionDialog.refreshResources();
            if (flowchartDialog != null) flowchartDialog.refreshResources();
        }
        bindingVersion++;
        ScreenViewState previousDetail = detail;
        pruneDetailHistory();
        ScreenViewState retained = detail.retainValid(snapshot);
        if (!detail.equals(retained)) {
            if (retained.kind() == ScreenViewState.Kind.BLANK) restorePreviousDetail();
            else detail = retained;
        }
        if (!previousDetail.equals(detail)) {
            detailDirty = true;
        }
        boolean rebindDetail = detailDirty || documentChanged || fontMetricsChanged;
        refreshTabs();
        var listGroups = ChapterGroupTabs.select(visibleGroups, effectiveGroup);
        String groupTitle = effectiveGroup.all() ? allGroupTitle() : listGroups.get(0).title();
        boolean rebuildList = listWindow == null || listDirty || documentChanged || fontMetricsChanged;
        if (rebuildList) {
            long version = ++listVersion;
            listWindow = QuestLogView.render(document, listScroll, listGroups, snapshot, groupTitle, filter,
                    expanded, defaultExpanded, () -> getLinkedDocument() == document
                            && document.isCurrentGeneration(generation) && listVersion == version,
                    this::changeFilter, this::clickChapter, this::openQuest, detail);
            hoverTargets = listWindow.targets();
        } else {
            listWindow.updateSelection(detail);
        }
        if (rebindDetail) {
            boundFlowchartEnabled = Config.FLOWCHART_ENABLED.get();
            boundDetailHeaderLayout = detailHeaderLayout();
            boundFlowchartKey = PortholeKeyMappings.FLOWCHART.getKey();
            boundFlowchartModifier = PortholeKeyMappings.FLOWCHART.getKeyModifier();
            boundTrackKey = PortholeKeyMappings.TRACK.getKey();
            boundTrackModifier = PortholeKeyMappings.TRACK.getKeyModifier();
            detailHeader = DetailHeaderView.bind(document, snapshot, detail, detailOpenedAt, boundDetailHeaderLayout,
                    () -> getLinkedDocument() == document && document.isCurrentGeneration(generation)
                            && detail.kind() != ScreenViewState.Kind.BLANK,
                    this::openFlowchart, actionHandler, action -> pendingActions.contains(action));
            questDetail = null;
        }
        if (detail.kind() == ScreenViewState.Kind.QUEST && rebindDetail) {
            questDetail = QuestDetailView.bind(document, snapshot, detail,
                    () -> getLinkedDocument() == document && document.isCurrentGeneration(generation),
                    this::openQuest, this::openDescription, this::setDescriptionExpanded,
                    actionHandler, action -> pendingActions.contains(action),
                    descriptionExpanded);
        } else if (detail.kind() == ScreenViewState.Kind.CHAPTER && (rebindDetail || chapterDetailDirty)) {
            boundChapterDetailProgress = Config.SHOW_CHAPTER_DETAIL_PROGRESS.get();
            ChapterDetailView.bind(document, snapshot, filter, detail, boundChapterDetailProgress,
                    () -> getLinkedDocument() == document && document.isCurrentGeneration(generation),
                    this::openQuest);
        }
        document.commitRenderState();
        if (rebuildList) listScroll = restoreScrollTop(document, "#list-entries", listScroll);
        detailScroll = restoreScrollTop(document, "#detail-content", detailScroll);
        document.commitRenderState();
        listDirty = false;
        detailDirty = false;
        chapterDetailDirty = false;
        document.clearAllTextSelections();
        updateFrameTransform();
        boundDocument = document;
        boundGeneration = document.getRefreshGeneration();
        boundFontMetricsRevision = fontMetricsRevision;
        refreshGuard.viewChanged();
        PortholeQuest.LOGGER.info("[PortholeQuest R1] Bound documentGeneration={} fileGeneration={} groups={} chapters={} entries={} viewport={}x{} renderScale={} frameOrigin={}x{} gui={}x{}",
                boundGeneration, snapshot.fileGeneration(), snapshot.groups().size(), snapshot.chapterCount(),
                snapshot.entryCount(), document.getViewport().layoutWidth(), document.getViewport().layoutHeight(),
                document.getViewport().renderScale(), frameLeft, frameTop, width, height);
        int visibleChapters = listGroups.stream().mapToInt(group -> group.chapters().size()).sum();
        int visibleEntries = listGroups.stream().flatMap(group -> group.chapters().stream())
                .mapToInt(chapter -> chapter.entries().size()).sum();
        PortholeQuest.LOGGER.info("[PortholeQuest R2] List filter={} groups={} chapters={} entries={} scroll={}",
                filter, visibleGroups.size(), visibleChapters, visibleEntries, listScroll);
        PortholeQuest.LOGGER.info("[PortholeQuest R2] Tabs candidates={} placed={} requested={} effective={}",
                visibleGroups.size() + 1, tabs.size(), requestedGroup, effectiveGroup);
        PortholeQuest.LOGGER.info("[PortholeQuest D1] Detail kind={} chapter={} entry={} quest={}",
                detail.kind(), Long.toUnsignedString(detail.chapterId(), 16),
                Long.toUnsignedString(detail.entryId(), 16), Long.toUnsignedString(detail.questId(), 16));
        var detailContentForLog = document.querySelector("#detail-content");
        PortholeQuest.LOGGER.info("[PortholeQuest D2] Chapter detail rebound={} scroll={} content={} rows={}", rebindDetail, detailScroll,
                detailContentForLog != null,
                detailContentForLog == null ? 0 : detailContentForLog.getChildElementCount());
    }

    private static String allGroupTitle() {
        return Component.translatable("ui.portholequest.group.all").getString();
    }

    private void refreshTabs() {
        Document document = getLinkedDocument();
        if (document == null || document.isDisposed()) return;
        double scale = document.getViewport().renderScale();
        boolean projectionChanged = projectedSnapshot != listSnapshot || projectedFilter != filter
                || projectedWidth != width || projectedHeight != height
                || Double.compare(projectedScale, scale) != 0;
        if (projectionChanged) {
            visibleGroups = filter.project(snapshot);
            projectedSnapshot = listSnapshot;
            projectedFilter = filter;
            projectedWidth = width;
            projectedHeight = height;
            projectedScale = scale;
        }
        var next = projectionChanged
                ? ChapterGroupTabs.layout(visibleGroups, allGroupTitle(), width, height, scale)
                : tabs;
        var selected = ChapterGroupTabs.resolve(requestedGroup, next);
        if (!tabs.equals(next)) {
            tabs = next;
            pressedTab = null;
            listDirty = true;
        }
        if (!effectiveGroup.equals(selected)) {
            effectiveGroup = selected;
            listScroll = 0;
            listDirty = true;
        }
    }

    private ChapterGroupTabs.Slot tabAt(double mouseX, double mouseY) {
        Document document = getLinkedDocument();
        if (document == null || document.isDisposed()) return null;
        if (isFrameBack(mouseX, mouseY)) return null;
        updateFrameTransform();
        double scale = document.getViewport().renderScale();
        double x = (mouseX - frameLeft) / scale;
        double y = (mouseY - frameTop) / scale;
        for (var tab : tabs) if (tab.contains(x, y)) return tab;
        return null;
    }

    private void changeGroup(GroupSelection group) {
        chapterClicks.reset();
        captureDetailScroll();
        // Clicking ALL during fallback intentionally replaces the remembered preference.
        if (requestedGroup.equals(group)) return;
        requestedGroup = group;
        if (!effectiveGroup.equals(group)) {
            listScroll = 0;
            JournalSounds.tab();
        }
        listDirty = true;
    }

    private void changeFilter(ListFilter mode) {
        chapterClicks.reset();
        if (filter == mode) return;
        captureDetailScroll();
        filter = mode;
        JournalSounds.click();
        pruneDetailHistory();
        chapterDetailDirty = detail.kind() == ScreenViewState.Kind.CHAPTER;
        listScroll = 0;
        listDirty = true;
    }

    private void toggleChapter(long chapterId) {
        captureListScroll();
        captureDetailScroll();
        expanded.put(chapterId, !expanded.getOrDefault(chapterId, defaultExpanded));
        JournalSounds.click();
        // Rebuild next tick, after AUI has finished the click event and its followups.
        listDirty = true;
    }

    private void clickChapter(long chapterId) {
        chapterClickedThisRelease = true;
        if (chapterClicks.click(chapterId, Util.getMillis())) {
            selectDetail(ScreenViewState.chapter(chapterId));
        } else {
            toggleChapter(chapterId);
        }
    }

    private void openQuest(QuestLogSnapshot.Entry entry) {
        chapterClicks.reset();
        selectDetail(ScreenViewState.quest(entry));
    }

    public long browsingChapter() {
        return detail.kind() == ScreenViewState.Kind.BLANK ? 0 : detail.chapterId();
    }

    private boolean preparingGraph() {
        return layoutRequest != null && flowchartDialog == null;
    }

    private void openFlowchart() {
        if (!canOpenFlowchart() || layoutRequest != null) return;
        JournalSounds.click();
        clearJournalFocus();
        beginLayout(snapshot);
    }

    private void beginLayout(QuestLogSnapshot source) {
        layoutStarted = System.nanoTime();
        layoutSource = detail;
        layoutRequest = layouts.request(source, detail.chapterId());
        if (layoutRequest == null) return;
        if (source == snapshot) finishLayout();
    }

    private QuestFlowchartLayout.Graph refreshGraph(QuestLogSnapshot source) {
        if (!layouts.current(source, layoutRequest)) {
            setFlowchartDialog(null);
            beginLayout(source);
            return null;
        }
        var input = graphReader.read(source, detail.chapterId());
        if (input == null) {
            setFlowchartDialog(null);
            return null;
        }
        return project(input);
    }

    private QuestFlowchartLayout.Graph project(QuestLogSnapshot input) {
        return layoutRequest.result().getNow(null).project(input, detail.chapterId(),
                detail.kind() == ScreenViewState.Kind.QUEST ? detail.questId() : null);
    }

    private void finishLayout() {
        if (!preparingGraph() || !layoutRequest.result().isDone()) return;
        if (!detail.equals(layoutSource) || Minecraft.getInstance().screen != this
                || !Config.FLOWCHART_ENABLED.get() || layoutRequest.result().isCancelled()) {
            setFlowchartDialog(null);
            return;
        }
        if (layoutRequest.result().isCompletedExceptionally()) {
            setFlowchartDialog(null);
            Minecraft.getInstance().gui.setOverlayMessage(Component.translatable("ui.portholequest.flowchart.failed"), false);
            return;
        }
        if (!layouts.current(snapshot, layoutRequest)) {
            setFlowchartDialog(null);
            return;
        }
        var input = graphReader.read(snapshot, detail.chapterId());
        if (input == null) {
            setFlowchartDialog(null);
            return;
        }
        var graph = project(input);
        long elapsed = System.nanoTime() - layoutStarted;
        setFlowchartDialog(new QuestFlowchartDialog(graph, chapterQuestIds(snapshot, detail.chapterId())));
        long replayStarted = System.nanoTime();
        QuestFlowchartDebug.capture(input, detail.chapterId(), graph);
        recordFlowchartLoad("open-" + detail.kind().name().toLowerCase(java.util.Locale.ROOT),
                layoutStarted, elapsed, System.nanoTime() - replayStarted);
    }

    private void closeFlowchart() {
        setFlowchartDialog(null);
        JournalSounds.click();
    }

    private void openFlowchartQuest(long questId) {
        QuestLogSnapshot.Entry entry = findQuestEntry(questId);
        setFlowchartDialog(null);
        if (entry != null) openQuest(entry);
    }

    private void setFlowchartDialog(QuestFlowchartDialog next) {
        if (next == null) {
            layoutRequest = null;
            layoutSource = null;
        }
        if (flowchartDialog == next) return;
        if (flowchartDialog != null) flowchartDialog.close();
        flowchartDialog = next;
        pendingFlowchartLoad = null;
        if (next != null) clearJournalFocus();
        refreshGuard.viewChanged();
    }

    private void recordFlowchartLoad(String operation, long started, long graphNanos, long replayNanos) {
        long prepared = System.nanoTime();
        FlowchartLoad load = new FlowchartLoad(++flowchartLoadSequence, operation, started);
        pendingFlowchartLoad = load;
        var graph = flowchartDialog.graph();
        PortholeQuest.LOGGER.info(
                "[PortholeQuest Flowchart] prepared load={} operation={} chapter={} nodes={} edges={} graphMs={} replayMs={} prepareMs={} thread={}",
                load.id(), operation, Long.toUnsignedString(detail.chapterId(), 16),
                graph.nodes().size(), graph.edges().size(), millis(graphNanos), millis(replayNanos),
                millis(prepared - started), Thread.currentThread().getName());
    }

    private static double millis(long nanos) { return Math.round(nanos / 1_000d) / 1_000d; }

    private record FlowchartLoad(long id, String operation, long started) {}

    private static Set<Long> chapterQuestIds(QuestLogSnapshot snapshot, long chapterId) {
        var ids = new HashSet<Long>();
        for (var group : snapshot.groups()) for (var chapter : group.chapters()) {
            if (chapter.id() == chapterId) chapter.entries().forEach(entry -> ids.add(entry.questId()));
        }
        return ids;
    }

    private void openDescription(long questId) {
        QuestLogSnapshot.QuestDetail quest = snapshot.questDetails().get(questId);
        if (quest != null && !quest.descriptionHidden()) {
            QuestLogSnapshot.Entry entry = findQuestEntry(questId);
            setDescriptionDialog(new DescriptionDialog(questId, entry == null ? "" : entry.title(), quest.description()));
            JournalSounds.paper();
        }
    }

    private void closeDescription() {
        setDescriptionDialog(null);
        JournalSounds.click();
    }

    private void setDescriptionDialog(DescriptionDialog next) {
        if (descriptionDialog == next) return;
        if (descriptionDialog != null) descriptionDialog.close();
        descriptionDialog = next;
        if (next != null) clearJournalFocus();
        refreshGuard.viewChanged();
    }

    private void clearJournalFocus() {
        Document document = getLinkedDocument();
        if (document != null) document.clearFocus();
    }

    private void setDescriptionExpanded(long questId, boolean value) {
        if (detail.kind() != ScreenViewState.Kind.QUEST || detail.questId() != questId || questDetail == null) return;
        if (descriptionExpanded == value) return;
        descriptionExpanded = value;
        questDetail.setDescriptionExpanded(value);
        JournalSounds.click();
        invalidateQuestDetailHover();
        Document document = getLinkedDocument();
        if (document == null || document.isDisposed()) return;
        captureDetailScroll();
        document.commitRenderState();
        detailScroll = restoreScrollTop(document, "#detail-content", detailScroll);
        document.commitRenderState();
    }

    private void handleDescriptionClick(Style style) {
        ClickEvent click = style.getClickEvent();
        if (click != null && click.getAction() == ClickEvent.Action.CHANGE_PAGE) {
            followQuestLink(click.getValue());
        } else if (click != null && click.getAction() == ClickEvent.Action.OPEN_URL && !hasShiftDown()
                && minecraft.options.chatLinks().get() && minecraft.options.chatLinksPrompt().get()) {
            confirmDescriptionLink(click.getValue());
        } else {
            handleComponentClicked(style);
        }
    }

    private void followQuestLink(String value) {
        String[] parts = value.split("/", -1);
        long questId;
        int page;
        try {
            questId = Long.parseUnsignedLong(parts[0], 16);
            page = parts.length == 1 ? 0 : Integer.parseInt(parts[1]);
            if (parts.length > 2 || (parts.length == 2 && page < 1)) throw new NumberFormatException(value);
        } catch (NumberFormatException exception) {
            reportUnavailableQuestLink();
            PortholeQuest.LOGGER.warn("Ignoring invalid FTBQ description link: {}", value);
            return;
        }
        if (descriptionDialog != null && questId == descriptionDialog.questId()) {
            if (page > 0) descriptionDialog.pageTo(page - 1);
            return;
        }

        QuestLogSnapshot.Entry entry = findQuestEntry(questId);
        ScreenViewState target = entry == null ? ScreenViewState.BLANK : ScreenViewState.linkedQuest(entry, snapshot);
        if (target.kind() == ScreenViewState.Kind.BLANK) {
            reportUnavailableQuestLink();
            return;
        }

        // Both the entry and its available view are known before closing the source description.
        selectDetail(target, descriptionDialog == null ? null : descriptionDialog.state());
        if (page > 0 && target.kind() == ScreenViewState.Kind.QUEST) {
            openDescription(questId);
            if (descriptionDialog != null) descriptionDialog.pageTo(page - 1);
        }
    }

    private void reportUnavailableQuestLink() {
        if (descriptionDialog != null) descriptionDialog.showUnavailableLink();
        else if (minecraft.player != null) {
            minecraft.player.displayClientMessage(Component.translatable("message.portholequest.quest_link_unavailable"), true);
        }
        JournalSounds.error();
    }

    private void confirmDescriptionLink(String value) {
        try {
            var uri = new java.net.URI(value);
            String scheme = uri.getScheme();
            if ((!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) || uri.getHost() == null) {
                throw new URISyntaxException(value, "Expected an HTTP or HTTPS URL with a host");
            }
            var saved = new LinkReturn(minecraft.getConnection(), snapshot.fileGeneration(), snapshot.teamId(),
                    captureListState(), detailHistory.snapshot(), descriptionDialog == null ? null : descriptionDialog.state());
            Consumer<LinkReturn> resume = resumeAfterLink;
            minecraft.setScreen(new ConfirmLinkScreen(accepted -> {
                try {
                    if (accepted) Util.getPlatform().openUri(uri);
                } finally {
                    resume.accept(saved);
                }
            }, value, false));
        } catch (URISyntaxException exception) {
            PortholeQuest.LOGGER.warn("Can't open description link {}", value, exception);
        }
    }

    public void restoreLinkReturn(LinkReturn saved) {
        detailHistory.restore(saved.history());
        pruneDetailHistory();
        restoreDescription(saved.description(), detail);
    }

    public record LinkReturn(ClientPacketListener connection, long fileGeneration, UUID teamId, ListState list,
                             List<ScreenStateHistory.Frame> history, DescriptionDialog.State description) {}

    private QuestLogSnapshot.Entry findQuestEntry(long questId) {
        return findQuestEntry(snapshot, questId);
    }

    private static QuestLogSnapshot.Entry findQuestEntry(QuestLogSnapshot snapshot, long questId) {
        QuestLogSnapshot.Entry linkedFallback = null;
        for (var group : snapshot.groups()) for (var chapter : group.chapters()) {
            for (var entry : chapter.entries()) {
                if (entry.questId() != questId) continue;
                if (!entry.link()) return entry;
                if (linkedFallback == null) linkedFallback = entry;
            }
        }
        return linkedFallback;
    }

    private void selectDetail(ScreenViewState requested) {
        selectDetail(requested, null);
    }

    private void selectDetail(ScreenViewState requested, DescriptionDialog.State descriptionReturn) {
        ScreenViewState next = requested.retainValid(snapshot);
        // Native FTBQ blocks clicks on quests whose details are hidden until startable.
        if (!requested.equals(next) || next.equals(detail) || !loadPage(next)) return;
        captureListScroll();
        captureDetailScroll();
        detailHistory.push(detail, detailScroll, descriptionExpanded, descriptionReturn);
        setDescriptionDialog(null);
        detail = next;
        JournalSounds.paper();
        detailScroll = 0;
        descriptionExpanded = false;
        detailDirty = true;
        detailOpenedAt = Util.getMillis();
    }

    private void pruneDetailHistory() {
        detailHistory.retainValid(this::canRestoreDetail);
    }

    private boolean canRestoreDetail(ScreenViewState state) {
        return state.kind() == ScreenViewState.Kind.BLANK
                || state.retainValid(snapshot).kind() != ScreenViewState.Kind.BLANK;
    }

    private void returnFromHistory() {
        chapterClicks.reset();
        captureListScroll();
        captureDetailScroll();
        ScreenViewState previousDetail = detail;
        double previousScroll = detailScroll;
        boolean previousExpanded = descriptionExpanded;
        restorePreviousDetail();
        if (!detail.equals(previousDetail) || Double.compare(detailScroll, previousScroll) != 0
                || descriptionExpanded != previousExpanded || descriptionDialog != null) {
            JournalSounds.paper();
        }
    }

    private void restorePreviousDetail() {
        setDescriptionDialog(null);
        setFlowchartDialog(null);
        ScreenStateHistory.Frame previous = detailHistory.popValid(this::canRestoreDetail);
        ScreenViewState next = previous == null ? ScreenViewState.BLANK : previous.state().retainValid(snapshot);
        if (!loadPage(next)) {
            previous = null;
            next = ScreenViewState.BLANK;
            snapshot = listSnapshot;
        }
        double nextScroll = previous == null ? 0 : previous.detailScroll();
        boolean nextDescriptionExpanded = previous != null && previous.descriptionExpanded();
        if (previous != null) restoreDescription(previous.descriptionReturn().orElse(null), next);
        if (detail.equals(next) && Double.compare(detailScroll, nextScroll) == 0
                && descriptionExpanded == nextDescriptionExpanded) return;
        detail = next;
        detailScroll = nextScroll;
        descriptionExpanded = nextDescriptionExpanded;
        detailDirty = true;
        detailOpenedAt = Util.getMillis();
    }

    private void restoreDescription(DescriptionDialog.State state, ScreenViewState source) {
        if (state == null || source.kind() != ScreenViewState.Kind.QUEST || state.questId() != source.questId()) return;
        QuestLogSnapshot.QuestDetail quest = snapshot.questDetails().get(state.questId());
        if (quest == null || quest.descriptionHidden()) return;
        QuestLogSnapshot.Entry entry = findQuestEntry(state.questId());
        setDescriptionDialog(new DescriptionDialog(state.questId(), entry == null ? "" : entry.title(),
                quest.description(), state));
    }

    private void drawQuestTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        Document document = getLinkedDocument();
        if (listDirty || document == null || document != boundDocument || !document.isCurrentGeneration(boundGeneration)) return;
        Position local = document.guiToDocumentPosition(new Position(mouseX, mouseY));
        var target = QuestLogView.tooltipAt(document, hoverTargets, local.x, local.y);
        if (target == null) return;
        var entry = target.entry();
        if (entry == null) {
            graphics.renderTooltip(font, Component.literal(target.fullTitle()), mouseX, mouseY);
            return;
        }
        var header = snapshot.questHeaders().get(entry.questId());
        var lines = new ArrayList<Component>();
        lines.add(Component.literal(target.fullTitle()));
        if (header != null && !header.subtitle().isBlank()) {
            lines.add(Component.literal(header.subtitle()).withStyle(ChatFormatting.GRAY));
        }
        if (header != null && header.showProgress()) {
            lines.add(Component.translatable("ui.portholequest.progress", entry.progressPercent()).withStyle(ChatFormatting.GRAY));
        }
        if (entry.unclaimedRewards()) {
            lines.add(Component.translatable("ui.portholequest.unclaimed_rewards").withStyle(ChatFormatting.YELLOW));
        }
        graphics.renderComponentTooltip(font, lines, mouseX, mouseY);
    }

    private void drawQuestDetailTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        Document document = getLinkedDocument();
        if (listDirty || detailDirty || questDetail == null || document == null || document != boundDocument
                || !document.isCurrentGeneration(boundGeneration)) return;
        var lines = resolveQuestDetailHover(mouseX, mouseY).tooltip();
        if (!lines.isEmpty()) graphics.renderComponentTooltip(font, lines, mouseX, mouseY);
    }

    private QuestDetailView.HitResult resolveQuestDetailHover(double mouseX, double mouseY) {
        Document document = getLinkedDocument();
        if (questDetail == null || detail.kind() != ScreenViewState.Kind.QUEST
                || listDirty || detailDirty || document == null || document.isDisposed()
                || document != boundDocument || !document.isCurrentGeneration(boundGeneration)) {
            questDetailHover = QuestDetailView.HitResult.EMPTY;
            questDetailHoverBindingVersion = -1;
            questDetailHoverGeneration = -1;
            return questDetailHover;
        }
        Position local = document.guiToDocumentPosition(new Position(mouseX, mouseY));
        long generation = document.getRefreshGeneration();
        if (questDetailHoverBindingVersion == bindingVersion
                && questDetailHoverGeneration == generation
                && Double.compare(questDetailHoverX, local.x) == 0
                && Double.compare(questDetailHoverY, local.y) == 0
                && Double.compare(questDetailHoverScroll, detailScroll) == 0) return questDetailHover;
        questDetailHover = questDetail.hitAt(local.x, local.y);
        questDetailHoverX = local.x;
        questDetailHoverY = local.y;
        questDetailHoverBindingVersion = bindingVersion;
        questDetailHoverGeneration = generation;
        questDetailHoverScroll = detailScroll;
        return questDetailHover;
    }

    private void invalidateQuestDetailHover() {
        questDetailHover = QuestDetailView.HitResult.EMPTY;
        questDetailHoverBindingVersion = -1;
        questDetailHoverGeneration = -1;
        questDetailHoverX = Double.NaN;
        questDetailHoverY = Double.NaN;
        questDetailHoverScroll = Double.NaN;
    }

    private void pruneChapterState() {
        var valid = new HashSet<Long>();
        for (var group : snapshot.groups()) for (var chapter : group.chapters()) valid.add(chapter.id());
        expanded.keySet().retainAll(valid);
    }

    private static double restoreScrollTop(Document document, String selector, double savedTop) {
        Element element = document.querySelector(selector);
        if (element == null) return 0;
        double scrollLimit = Math.max(0, element.scrollHeight - Box.of(element).innerSize().height());
        double top = net.minecraft.util.Mth.clamp(savedTop, 0, scrollLimit);
        // setScrollTop only updates AUI's animation target. Restore the visible offset too
        // so a newly bound element does not animate from the top after synchronization.
        if (Double.compare(element.getScrollTop(), top) != 0) {
            element.scrollTop = top;
            element.getLayout().invalidateScrollVersion();
            document.markDirty(element, Drawer.REPAINT | Drawer.HITTEST);
        }
        element.setScrollTop(top);
        return top;
    }

    private void captureListScroll() {
        Document document = getLinkedDocument();
        // A refreshed DOM has lost its old scroll; preserve the Java copy instead.
        if (listDirty || document == null || document != boundDocument || document.isDisposed()
                || document.getRefreshGeneration() != boundGeneration) return;
        var entries = document.querySelector("#list-entries");
        if (entries != null) listScroll = entries.getTargetScrollTop();
    }

    private void captureDetailScroll() {
        Document document = getLinkedDocument();
        if (listDirty || document == null || document != boundDocument || document.isDisposed()
                || document.getRefreshGeneration() != boundGeneration) return;
        var content = document.querySelector("#detail-content");
        if (content != null) detailScroll = content.getTargetScrollTop();
    }

    public ListState captureListState() {
        captureListScroll();
        captureDetailScroll();
        ScreenViewState validDetail = detail.retainValid(snapshot);
        return new ListState(filter, defaultExpanded, expanded, listScroll, requestedGroup,
                validDetail.toSession(), detailScroll,
                validDetail.kind() == ScreenViewState.Kind.QUEST && descriptionExpanded);
    }

    @Override
    public void removed() {
        refreshGuard.close();
        saveState.accept(captureListState());
        bindingVersion++;
        boundDocument = null;
        boundGeneration = -1;
        previousMouse = null;
        pressedTab = null;
        pressedFrameBack = false;
        tabs = List.of();
        listVersion++;
        listWindow = null;
        hoverTargets = List.of();
        detailHeader = null;
        questDetail = null;
        detailHistory.clear();
        setDescriptionDialog(null);
        setFlowchartDialog(null);
        chapterClicks.reset();
        super.removed();
    }

}
