package ink.myumoon.portholequest.client.ui;

import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import ink.myumoon.portholequest.Config;
import ink.myumoon.portholequest.client.input.PortholeKeyMappings;
import ink.myumoon.portholequest.client.screen.ScreenViewState;
import ink.myumoon.portholequest.client.sync.QuestAction;
import ink.myumoon.portholequest.model.QuestLogSnapshot;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** AUI lays out the header. Minecraft measures text and draws the icons and title marquee. */
public final class DetailHeaderView {
    private static final int BOOK_TITLE_SCALE = 2;
    private static final int STACKED_SUBTITLE_TOP = 26;
    private static final int STACKED_SUBTITLE_WIDTH = 138;
    private static final int CENTERED_SUBTITLE_TOP = 51;
    private static final int CENTERED_SUBTITLE_WIDTH = 176;
    private static final int STAMP_RIGHT_INSET = 12;
    private static final int ACTION_WIDTH = 79;
    private static final int ACTION_LABEL_LEFT = 11;
    private static final int ACTION_KEY_RESERVATION = 4;
    private final String title;
    private final boolean leftAlignedTitle;
    private final PreparedIcon icon;
    private final Element iconAnchor;
    private final Element titleAnchor;
    private final long openedAt;
    private final Config.BlankDetailMode blankMode;
    private final ResourceLocation blankTexture;
    private final int blankWidth;
    private final int blankHeight;
    private final int textureWidth;
    private final int textureHeight;
    private final int bookTitleColor;

    private enum StatusStamp {
        LOCKED("flowchart.state.locked", "neutral", 138),
        NOT_STARTED("chapter_state.not_started", "neutral", 138),
        ACTIVE("chapter_state.started", "active", 102),
        COMPLETED("chapter_state.completed", "complete", 120);

        private final String translationKey;
        private final String style;
        private final int sourceX;

        StatusStamp(String translationKey, String style, int sourceX) {
            this.translationKey = translationKey;
            this.style = style;
            this.sourceX = sourceX;
        }
    }

    private DetailHeaderView(String title, String iconJson, Element iconAnchor, Element titleAnchor, long openedAt,
                             boolean leftAlignedTitle,
                             Config.BlankDetailMode blankMode, ResourceLocation blankTexture,
                             int blankWidth, int blankHeight, int textureWidth, int textureHeight) {
        this.title = title;
        this.leftAlignedTitle = leftAlignedTitle;
        this.icon = iconJson == null ? null : PreparedIcon.parse(iconJson);
        this.iconAnchor = iconAnchor;
        this.titleAnchor = titleAnchor;
        this.openedAt = openedAt;
        this.blankMode = blankMode;
        this.blankTexture = blankTexture;
        this.blankWidth = blankWidth;
        this.blankHeight = blankHeight;
        this.textureWidth = textureWidth;
        this.textureHeight = textureHeight;
        this.bookTitleColor = blankMode == Config.BlankDetailMode.BOOK
                ? 0xff000000 | Integer.parseInt(Config.BLANK_DETAIL_BOOK_TITLE_COLOR.get().substring(1), 16) : 0;
    }

    public static DetailHeaderView bind(Document document, QuestLogSnapshot snapshot, ScreenViewState state,
                                        long openedAt, Config.DetailHeaderLayout headerLayout,
                                        BooleanSupplier currentBinding, Runnable openFlowchart,
                                        Consumer<QuestAction> actionHandler, Predicate<QuestAction> isPending) {
        Element panel = document.querySelector("#detail-panel");
        panel.replaceChildren();
        if (state.kind() == ScreenViewState.Kind.BLANK) {
            Config.BlankDetailMode mode = Config.BLANK_DETAIL_MODE.get();
            Element image = null;
            if (mode == Config.BlankDetailMode.IMAGE) {
                image = append(document, panel, "blank-image", "");
                image.setInlineStyleProperty("width", Config.BLANK_DETAIL_IMAGE_WIDTH.get() + "px");
                image.setInlineStyleProperty("height", Config.BLANK_DETAIL_IMAGE_HEIGHT.get() + "px");
                image.setInlineStyleProperty("left", ((192 - Config.BLANK_DETAIL_IMAGE_WIDTH.get()) / 2) + "px");
                image.setInlineStyleProperty("top", ((192 - Config.BLANK_DETAIL_IMAGE_HEIGHT.get()) / 2) + "px");
            } else if (mode == Config.BlankDetailMode.BOOK) {
                Element header = append(document, panel, "blank-book", "");
                Element iconAnchor = append(document, header, "blank-book-icon", "");
                Element titleAnchor = append(document, header, "blank-book-title", "");
                titleAnchor.setAttribute("data-title", snapshot.bookTitle());
                return new DetailHeaderView(snapshot.bookTitle(), snapshot.bookIconJson(),
                        iconAnchor, titleAnchor, openedAt, false, mode, null, 0, 0, 0, 0);
            }
            return new DetailHeaderView("", null, image, null, openedAt, false, mode,
                    mode == Config.BlankDetailMode.IMAGE ? resource(Config.BLANK_DETAIL_IMAGE.get()) : null,
                    Config.BLANK_DETAIL_IMAGE_WIDTH.get(), Config.BLANK_DETAIL_IMAGE_HEIGHT.get(),
                    Config.BLANK_DETAIL_TEXTURE_WIDTH.get(), Config.BLANK_DETAIL_TEXTURE_HEIGHT.get());
        }
        String title = "";
        QuestLogSnapshot.QuestState questState = null;
        for (var group : snapshot.groups()) for (var chapter : group.chapters()) {
            if (chapter.id() != state.chapterId()) continue;
            if (state.kind() == ScreenViewState.Kind.CHAPTER) title = chapter.title();
            else for (var entry : chapter.entries()) {
                if (!state.marks(entry)) continue;
                title = entry.title();
                questState = entry.state();
            }
        }
        boolean leftStacked = headerLayout == Config.DetailHeaderLayout.LEFT_STACKED;
        String iconJson;
        String subtitle = "";
        StatusStamp status;
        if (state.kind() == ScreenViewState.Kind.CHAPTER) {
            var header = snapshot.chapterHeaders().get(state.chapterId());
            iconJson = header.iconJson();
            status = header.completed() ? StatusStamp.COMPLETED
                    : header.started() ? StatusStamp.ACTIVE : StatusStamp.NOT_STARTED;
        } else {
            var header = snapshot.questHeaders().get(state.questId());
            iconJson = header.iconJson();
            if (state.kind() == ScreenViewState.Kind.LOCKED_QUEST) {
                subtitle = Component.translatable("ui.portholequest.flowchart.details_hidden").getString();
                status = StatusStamp.LOCKED;
            } else {
                subtitle = header.subtitle();
                status = questState == null ? null : switch (questState) {
                    case LOCKED -> StatusStamp.LOCKED;
                    case AVAILABLE, STARTED -> StatusStamp.ACTIVE;
                    case COMPLETED, REWARD -> StatusStamp.COMPLETED;
                };
            }
        }
        Element header = append(document, panel, "detail-header", "");
        String cssClass = "detail-page-header";
        if (leftStacked) cssClass += subtitle.isBlank() ? " left-stacked without-subtitle" : " left-stacked";
        header.setAttribute("class", cssClass);
        appendClass(document, header, "list-sprite detail-icon-frame", "");
        Element iconAnchor = append(document, header, "detail-icon", "");
        Element titleAnchor = append(document, header, "detail-title", "");
        titleAnchor.setAttribute("data-title", title);
        appendClass(document, header, "list-sprite detail-title-divider", "");
        int titleRight = STAMP_RIGHT_INSET;
        if (status != null) titleRight += appendStatusStamp(document, header, status) + 6;
        if (leftStacked) titleAnchor.setInlineStyleProperty("right", titleRight + "px");
        int subtitleLines = 0;
        if (!subtitle.isBlank()) {
            // The line under the ornament displays the quest author's subtitle.
            Element subtitleElement = append(document, header, "detail-subtitle", "");
            int subtitleWidth = leftStacked ? STACKED_SUBTITLE_WIDTH : CENTERED_SUBTITLE_WIDTH;
            subtitleElement.setInlineStyleProperty("width", subtitleWidth + "px");
            var splitter = Minecraft.getInstance().font.getSplitter();
            for (String line : subtitle.split("\\R", -1)) {
                if (line.isEmpty()) {
                    appendClass(document, subtitleElement, "detail-subtitle-line", "");
                    subtitleLines++;
                    continue;
                }
                for (FormattedText wrapped : splitter.splitLines(Component.literal(line), subtitleWidth, Style.EMPTY)) {
                    appendClass(document, subtitleElement, "detail-subtitle-line", wrapped.getString());
                    subtitleLines++;
                }
            }
        }
        int headerHeight = leftStacked
                ? net.minecraft.util.Mth.clamp(STACKED_SUBTITLE_TOP + subtitleLines * 9 + 4, 40, 142)
                : Math.min(CENTERED_SUBTITLE_TOP + subtitleLines * 9, 142);
        header.setInlineStyleProperty("height", headerHeight + "px");
        panel.setAttribute("data-detail-header-height", Integer.toString(headerHeight));
        if (state.kind() != ScreenViewState.Kind.LOCKED_QUEST) {
            appendActionFooter(document, panel, snapshot, state, currentBinding, openFlowchart, actionHandler, isPending);
        }
        return new DetailHeaderView(title, iconJson, iconAnchor, titleAnchor, openedAt, leftStacked,
                null, null, 0, 0, 0, 0);
    }

    private static int appendStatusStamp(Document document, Element header, StatusStamp status) {
        String text = Component.translatable("ui.portholequest." + status.translationKey).getString();
        int width = net.minecraft.util.Mth.clamp(Minecraft.getInstance().font.width(text) + 8, 30, 76);
        Element stamp = appendClass(document, header, "detail-status-stamp detail-status-" + status.style, "");
        stamp.setInlineStyleProperty("right", STAMP_RIGHT_INSET + "px");
        QuestLogView.tileStrip(document, stamp, width, status.sourceX, 68, 12, 3);
        appendClass(document, stamp, "detail-status-stamp-text", text);
        return width;
    }

    private static void appendActionFooter(Document document, Element panel, QuestLogSnapshot snapshot,
                                           ScreenViewState state,
                                           BooleanSupplier currentBinding, Runnable openFlowchart,
                                           Consumer<QuestAction> actionHandler, Predicate<QuestAction> isPending) {
        boolean quest = state.kind() == ScreenViewState.Kind.QUEST;
        boolean flowchartEnabled = Config.FLOWCHART_ENABLED.get();
        if (!quest && !flowchartEnabled) return;
        Element footer = append(document, panel, "detail-footer", "");
        if (quest) {
            Element track = appendClass(document, footer, "detail-action-button detail-action-track", "");
            track.setAttribute("data-action", "track");
            QuestLogView.appendButtonPlates(document, track, ACTION_WIDTH, 1, 2);
            appendClass(document, track, "list-sprite quest-track-mark", "");
            QuestAction action = new QuestAction(QuestAction.Type.TOGGLE_TRACKING, state.questId());
            boolean waiting = isPending.test(action);
            boolean tracked = snapshot.graphQuests().stream()
                    .anyMatch(entry -> entry.questId() == state.questId() && entry.pinned());
            track.setAttribute("aria-disabled", Boolean.toString(actionHandler == null || waiting));
            appendActionText(document, track, PortholeKeyMappings.trackLabel(tracked, false),
                    actionHandler == null ? null : PortholeKeyMappings.TRACK);
            track.addEventListener("click", event -> {
                if (actionHandler != null && currentBinding.getAsBoolean() && !isPending.test(action)
                        && event instanceof com.sighs.apricityui.event.MouseEvent mouse && mouse.button == 0) {
                    actionHandler.accept(action);
                }
            });
        }
        if (!flowchartEnabled) return;
        Element flowchart = appendClass(document, footer, "detail-action-button detail-action-flowchart", "");
        QuestLogView.appendButtonPlates(document, flowchart, ACTION_WIDTH, 1, 2);
        appendClass(document, flowchart, "list-sprite detail-flowchart-mark", "");
        appendActionText(document, flowchart, PortholeKeyMappings.flowchartLabel(false), PortholeKeyMappings.FLOWCHART);
        flowchart.setAttribute("aria-disabled", "false");
        flowchart.setAttribute("data-action", "flowchart");
        flowchart.addEventListener("click", event -> {
            if (currentBinding.getAsBoolean()
                    && event instanceof com.sighs.apricityui.event.MouseEvent mouse && mouse.button == 0) {
                openFlowchart.run();
            }
        });
    }

    private static void appendActionText(Document document, Element button, Component label, KeyMapping mapping) {
        Element labelElement = appendClass(document, button, "detail-action-label", label.getString());
        if (mapping != null && !mapping.isUnbound()) {
            String binding = mapping.getTranslatedKeyMessage().getString();
            String key = "[" + binding + "]";
            Font font = Minecraft.getInstance().font;
            int labelWidth = Math.max(font.width(label), mapping == PortholeKeyMappings.TRACK
                    ? Math.max(font.width(PortholeKeyMappings.trackLabel(true, false)),
                               font.width(PortholeKeyMappings.trackLabel(false, false))) : 0);
            int keyWidth = ACTION_WIDTH - ACTION_LABEL_LEFT - ACTION_KEY_RESERVATION - labelWidth;
            if (font.width(key) > keyWidth) key = binding;
            if (font.width(key) > keyWidth) {
                int ellipsisWidth = font.width("…");
                if (ellipsisWidth > keyWidth) return;
                key = font.plainSubstrByWidth(binding, keyWidth - ellipsisWidth).stripTrailing() + "…";
            }
            int renderedKeyWidth = font.width(key);
            Element keyElement = appendClass(document, button, "detail-action-key", key);
            keyElement.setInlineStyleProperty("width", (renderedKeyWidth + 1) + "px");
            labelElement.setInlineStyleProperty("right", (renderedKeyWidth + ACTION_KEY_RESERVATION) + "px");
        }
    }

    private static Element append(Document document, Element parent, String id, String text) {
        Element element = document.createElement("div");
        element.setAttribute("id", id);
        element.setTextContent(text);
        return parent.appendChild(element);
    }

    private static Element appendClass(Document document, Element parent, String cssClass, String text) {
        Element element = document.createElement("div");
        element.setAttribute("class", cssClass);
        element.setTextContent(text);
        return parent.appendChild(element);
    }

    public void draw(GuiGraphics graphics, Font font, int left, int top, float scale, long now) {
        if (blankMode != null) {
            var pose = graphics.pose();
            pose.pushPose();
            try {
                pose.translate(left, top, 300);
                pose.scale(scale, scale, 1);
                if (blankMode == Config.BlankDetailMode.IMAGE && blankTexture != null) {
                    // DOM bounds include the frame border and Detail panel offset.
                    var imageRect = iconAnchor.getBoundingClientRect();
                    pose.translate(Math.round(imageRect.x), Math.round(imageRect.y), 0);
                    pose.scale((float) blankWidth / textureWidth, (float) blankHeight / textureHeight, 1);
                    graphics.blit(blankTexture, 0, 0, 0, 0,
                            textureWidth, textureHeight, textureWidth, textureHeight);
                } else if (blankMode == Config.BlankDetailMode.BOOK) {
                    drawBook(graphics, font, left, top, scale, now);
                }
            } finally {
                pose.popPose();
            }
            return;
        }
        if (iconAnchor == null || titleAnchor == null || icon == null) return;
        var pose = graphics.pose();
        var iconRect = iconAnchor.getBoundingClientRect();
        var titleRect = titleAnchor.getBoundingClientRect();
        pose.pushPose();
        try {
            pose.translate(left, top, 300);
            pose.scale(scale, scale, 1);
            icon.draw(graphics, (int) Math.round(iconRect.x), (int) Math.round(iconRect.y), 16, 16);
            graphics.flush();
            int x = (int) Math.round(titleRect.x);
            int y = (int) Math.round(titleRect.y);
            int width = (int) Math.round(titleRect.width);
            int textWidth = font.width(title);
            int overflow = Math.max(0, textWidth - width);
            int offset = -marqueeOffset(overflow, Math.max(0, now - openedAt));
            if (!leftAlignedTitle && overflow == 0) offset = (width - textWidth) / 2;
            graphics.enableScissor((int) Math.floor(left + x * scale), (int) Math.floor(top + y * scale),
                    (int) Math.ceil(left + (x + width) * scale), (int) Math.ceil(top + (y + 10) * scale));
            try {
                graphics.drawString(font, title, x + offset, y, 0xff423027, false);
                graphics.flush();
            } finally {
                graphics.disableScissor();
            }
        } finally {
            pose.popPose();
        }
    }

    private void drawBook(GuiGraphics graphics, Font font, int left, int top, float scale, long now) {
        var iconRect = iconAnchor.getBoundingClientRect();
        var titleRect = titleAnchor.getBoundingClientRect();
        icon.draw(graphics, (int) Math.round(iconRect.x), (int) Math.round(iconRect.y), 32, 32);
        graphics.flush();
        int x = (int) Math.round(titleRect.x);
        int y = (int) Math.round(titleRect.y);
        int width = (int) Math.round(titleRect.width);
        int textWidth = font.width(title) * BOOK_TITLE_SCALE;
        int overflow = Math.max(0, textWidth - width);
        int offset = overflow == 0 ? (width - textWidth) / 2
                : -marqueeOffset(overflow, Math.max(0, now - openedAt));
        graphics.enableScissor((int) Math.floor(left + x * scale), (int) Math.floor(top + y * scale),
                (int) Math.ceil(left + (x + width) * scale),
                (int) Math.ceil(top + (y + titleRect.height) * scale));
        var pose = graphics.pose();
        pose.pushPose();
        try {
            pose.translate(x + offset, y, 0);
            pose.scale(BOOK_TITLE_SCALE, BOOK_TITLE_SCALE, 1);
            graphics.drawString(font, title, 0, 0, bookTitleColor, false);
            graphics.flush();
        } finally {
            pose.popPose();
            graphics.disableScissor();
        }
    }

    /** Hold at each end, then move in integer logical pixels at 20 px/s. */
    static int marqueeOffset(int overflow, long elapsed) {
        if (overflow <= 0) return 0;
        long travel = overflow * 50L;
        long phase = elapsed % (travel * 2 + 2000);
        if (phase < 1000) return 0;
        if (phase < 1000 + travel) return (int) ((phase - 1000) / 50);
        if (phase < 2000 + travel) return overflow;
        return overflow - (int) ((phase - 2000 - travel) / 50);
    }

    private static ResourceLocation resource(String value) {
        try {
            return ResourceLocation.parse(value);
        } catch (RuntimeException ignored) {
            return ResourceLocation.fromNamespaceAndPath("portholequest",
                    "textures/gui/detail/blank_detail_logo.png");
        }
    }
}
