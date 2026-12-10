package ink.myumoon.portholequest.client.ui;

import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.render.Base;
import dev.ftb.mods.ftblibrary.util.PanelPositioning;
import ink.myumoon.portholequest.Config;
import ink.myumoon.portholequest.PortholeQuest;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.event.TickEvent;

import java.util.List;

/** Draws the journal's pinned quest panel at FTBQ's configured position and scale. */
public final class PinnedQuestHud {
    private static final int ICON_GUTTER = 10;
    private static final int CONDITION_BRANCH_INSET = 2;
    private static final int CONDITION_BRANCH_WIDTH = 3;
    private static final int CONDITION_INDENT = CONDITION_BRANCH_INSET + CONDITION_BRANCH_WIDTH + 4;
    private static final int QUEST_SPACING = 3;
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

    public record Row(FormattedCharSequence text, boolean questStart, ConditionBranch branch) {
        public static final Row SPACER = new Row(FormattedCharSequence.EMPTY, false, null);

        private int indent() {
            return ICON_GUTTER + (branch == null ? 0 : CONDITION_INDENT);
        }
    }

    private PinnedQuestHud() {}

    public static boolean render(GuiGraphics graphics, List<Row> rows, PanelPositioning anchor,
                                 float scale, int insetX, int insetY) {
        if (rows.isEmpty() || !prepare()) return false;

        Font font = Minecraft.getInstance().font;
        Component title = Component.translatable("ui.portholequest.hud.pinned");
        int titleWidth = font.width(title);
        int width = titleWidth + 5;
        int height = font.lineHeight + 10;
        for (Row row : rows) {
            if (row == Row.SPACER) {
                height += QUEST_SPACING;
            } else {
                width = Math.max(width, font.width(row.text()) + row.indent());
                height += font.lineHeight;
            }
        }
        width += SIDE_PADDING * 2;

        int titleX = alignedX(width, titleWidth, anchor);
        var position = anchor.getPanelPos(graphics.guiWidth(), graphics.guiHeight(),
                (int) (width * scale), (int) (height * scale), insetX, insetY);
        var pose = graphics.pose();
        pose.pushPose();
        try {
            pose.translate(position.x(), position.y(), 100);
            pose.scale(scale, scale, 1);
            if (!drawArtwork(graphics, titleX, titleWidth, width, height)) return false;

            graphics.drawString(font, title, titleX, 4, 0xFFFFFFFF);
            int y = font.lineHeight + 8;
            for (Row row : rows) {
                if (row == Row.SPACER) {
                    y += QUEST_SPACING;
                } else {
                    drawRowMarker(graphics, SIDE_PADDING, y, row.questStart(), row.branch(), font.lineHeight);
                    graphics.drawString(font, row.text(), SIDE_PADDING + row.indent(), y, 0xFFFFFFFF);
                    y += font.lineHeight;
                }
            }
            return true;
        } finally {
            pose.popPose();
        }
    }

    private static boolean prepare() {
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

    private static boolean drawArtwork(GuiGraphics graphics, int titleX, int titleWidth, int panelWidth, int panelHeight) {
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
            return true;
        } catch (RuntimeException exception) {
            return fallBack(exception);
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

    private static int alignedX(int panelWidth, int contentWidth, PanelPositioning anchor) {
        return switch (anchor) {
            case TOP_LEFT, LEFT, BOTTOM_LEFT -> SIDE_PADDING;
            case TOP_RIGHT, RIGHT, BOTTOM_RIGHT -> panelWidth - SIDE_PADDING - contentWidth;
            case TOP, BOTTOM -> (panelWidth - contentWidth) / 2;
        };
    }

    private static void drawRowMarker(GuiGraphics graphics, int x, int y, boolean questStart,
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

    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END && (Minecraft.getInstance().level == null || !enabled())) {
            clear();
            failed = false;
        }
    }

    public static boolean enabled() {
        return Config.SPEC.isLoaded() && Config.REPLACE_PINNED_QUEST_HUD.get();
    }

    private static void clear() {
        if (document != null) document.remove();
        document = null;
        shadow = null;
        divider = null;
    }
}
