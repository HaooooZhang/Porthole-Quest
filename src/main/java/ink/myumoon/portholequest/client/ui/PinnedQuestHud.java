package ink.myumoon.portholequest.client.ui;

import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.render.Base;
import dev.ftb.mods.ftblibrary.util.PanelPositioning;
import ink.myumoon.portholequest.Config;
import ink.myumoon.portholequest.PortholeQuest;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** The journal's artwork drawn inside FTBQ's existing HUD transform. */
public final class PinnedQuestHud {
    public static final int ICON_GUTTER = 10;
    private static final int CONDITION_BRANCH_INSET = 2;
    private static final int CONDITION_BRANCH_WIDTH = 3;
    public static final int CONDITION_INDENT = CONDITION_BRANCH_INSET + CONDITION_BRANCH_WIDTH + 4;
    private static final int DIVIDER_WIDTH = 39;
    private static final int SIDE_PADDING = 4;
    private static final int SHADOW_PADDING_X = 26;
    private static final int SHADOW_STOPS_PER_SIDE = 12;
    private static final double SHADOW_CORE_FRACTION = 0.325;
    private static final double SHADOW_CORE_OPACITY = 0.31;
    private static final double SHADOW_PEAK_OPACITY = 0.36;
    private static final double SHADOW_FALLOFF_EXPONENT = Math.log(SHADOW_CORE_OPACITY / SHADOW_PEAK_OPACITY)
            / Math.log1p(-Math.pow(SHADOW_CORE_FRACTION, 3));
    private static final String PATH = "overlays/pinned_quests.html";
    private static Document document;
    private static Element shadow;
    private static Element divider;
    private static long generation = -1;
    private static int dividerLeft;
    private static int shadowWidth;
    private static int shadowHeight;
    private static boolean failed;

    public enum ConditionBranch { END, CONTINUES, STEM, NONE }

    private PinnedQuestHud() {}

    public static boolean prepare() {
        if (!enabled() || failed) return false;
        try {
            if (document == null || document.isDisposed()) {
                document = Document.create(PATH);
                if (document == null) throw new IllegalStateException("Missing AUI HUD document");
                document.setManuallyRendered(true);
                generation = -1;
            }
            long currentGeneration = document.getRefreshGeneration();
            if (generation != currentGeneration) {
                shadow = document.querySelector("#pinned-shadow");
                divider = document.querySelector("#pinned-divider");
                if (shadow == null || divider == null) throw new IllegalStateException("Missing artwork in AUI HUD document");
                generation = currentGeneration;
                dividerLeft = Integer.MIN_VALUE;
                shadowWidth = -1;
                shadowHeight = -1;
            }
            return true;
        } catch (RuntimeException exception) {
            return fallBack(exception);
        }
    }

    public static void drawArtwork(GuiGraphics graphics, int titleX, int titleWidth, int panelWidth, int panelHeight) {
        try {
            int left = titleX + Math.floorDiv(titleWidth - DIVIDER_WIDTH, 2);
            if (dividerLeft != left || shadowWidth != panelWidth || shadowHeight != panelHeight) {
                divider.setInlineStyleProperty("left", left + "px");
                int width = panelWidth + 2 * SHADOW_PADDING_X;
                int center = SHADOW_PADDING_X + titleX + titleWidth / 2;
                shadow.setInlineStyleProperty("left", -SHADOW_PADDING_X + "px");
                shadow.setInlineStyleProperty("width", width + "px");
                shadow.setInlineStyleProperty("height", panelHeight + "px");
                shadow.setInlineStyleProperty("background-image", shadowGradient(width, center));
                document.commitRenderState();
                dividerLeft = left;
                shadowWidth = panelWidth;
                shadowHeight = panelHeight;
            }
            graphics.flush();
            var pose = graphics.pose();
            pose.pushPose();
            try {
                // Keep AUI's own depth offsets below the native text drawn immediately afterward.
                pose.translate(0, 0, -32);
                Base.drawEmbeddedDocument(pose, document, null);
                Minecraft.getInstance().renderBuffers().bufferSource().endBatch();
            } finally {
                pose.popPose();
            }
        } catch (RuntimeException exception) {
            fallBack(exception);
        }
    }

    private static String shadowGradient(int width, int center) {
        var gradient = new StringBuilder("linear-gradient(to right");
        for (int step = -SHADOW_STOPS_PER_SIDE; step <= SHADOW_STOPS_PER_SIDE; step++) {
            double offset = (double) step / SHADOW_STOPS_PER_SIDE;
            int span = step < 0 ? center : width - center;
            int position = center + (int) Math.round(span * offset);
            // Taper to a flat slope at the title and at the transparent ends.
            double strength = Math.pow(1 - Math.pow(Math.abs(offset), 3), SHADOW_FALLOFF_EXPONENT);
            double opacity = Math.round(1000 * SHADOW_PEAK_OPACITY * strength) / 1000.0;
            gradient.append(", rgba(12,16,25,").append(opacity).append(") ").append(position).append("px");
        }
        return gradient.append(')').toString();
    }

    public static int alignedX(int panelWidth, int contentWidth, PanelPositioning anchor) {
        return switch (anchor) {
            case TOP_LEFT, LEFT, BOTTOM_LEFT -> SIDE_PADDING;
            case TOP_RIGHT, RIGHT, BOTTOM_RIGHT -> panelWidth - SIDE_PADDING - contentWidth;
            case TOP, BOTTOM -> (panelWidth - contentWidth) / 2;
        };
    }

    public static void drawRowMarker(GuiGraphics graphics, int x, int y, boolean questStart,
                                     ConditionBranch branch, int lineHeight) {
        if (questStart) {
            drawSprite(graphics, x + 1, y + 1, 96, 104, 5, 7);
        } else if (branch != null) {
            int branchX = x + ICON_GUTTER + CONDITION_BRANCH_INSET;
            int branchY = y;
            switch (branch) {
                case CONTINUES -> drawSprite(graphics, branchX, branchY, 52, 0, CONDITION_BRANCH_WIDTH, lineHeight);
                case END -> drawSprite(graphics, branchX, branchY, 65, 0, CONDITION_BRANCH_WIDTH, 6);
                case STEM -> graphics.blit(QuestLogView.ATLAS, branchX, branchY, 1, lineHeight,
                        52, 0, 1, 1, QuestLogView.ATLAS_WIDTH, QuestLogView.ATLAS_HEIGHT);
                case NONE -> { }
            }
        }
    }

    private static void drawSprite(GuiGraphics graphics, int x, int y, int u, int v, int width, int height) {
        graphics.blit(QuestLogView.ATLAS, x, y, u, v, width, height, QuestLogView.ATLAS_WIDTH, QuestLogView.ATLAS_HEIGHT);
    }

    private static boolean fallBack(RuntimeException exception) {
        PortholeQuest.LOGGER.warn("Can't draw the Porthole pinned quest HUD; using FTB Quests' HUD", exception);
        clear();
        failed = true;
        return false;
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        if (Minecraft.getInstance().level == null || !enabled()) {
            clear();
            failed = false;
        }
    }

    private static boolean enabled() {
        return Config.SPEC.isLoaded() && Config.REPLACE_PINNED_QUEST_HUD.get();
    }

    private static void clear() {
        if (document != null) document.remove();
        document = null;
        shadow = null;
        divider = null;
    }
}
