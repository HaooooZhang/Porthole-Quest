package ink.myumoon.portholequest.client.ui;

import com.sighs.apricityui.event.MouseEvent;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.render.Drawer;
import ink.myumoon.portholequest.model.QuestLogSnapshot;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/** AUI owns the reader surface; the quest data and navigation state stay with the journal. */
public final class DescriptionDialog {
    private static final String PAGE_PATH = "screens/quest_description.html";
    private static final int TITLE_WIDTH = 170;
    private static final int TEXT_WIDTH = 181;
    private static final int LINE_HEIGHT = 9;
    private static final int TEXT_COLOR = 0xff423027;

    private final long questId;
    private final String questTitle;
    private final QuestLogSnapshot.Description description;
    private final long openedAt = System.currentTimeMillis();
    private final Map<Element, Style> styles = new HashMap<>();
    private final List<NativeMedia> nativeMedia = new ArrayList<>();
    private JournalDialogSurface surface;
    private long generation = -1;
    private Element title;
    private Element content;
    private Element pageElement;
    private Element previous;
    private Element next;
    private Element pageNumber;
    private long linkNoticeUntil;
    private int titleOverflow;
    private int titleOffset;
    private int page;
    private double scroll;
    private boolean pageDirty = true;
    private Style hoveredStyle;
    private ClickEvent hoveredLink;
    private Runnable pendingAction;

    public DescriptionDialog(long questId, String questTitle, QuestLogSnapshot.Description description) {
        this(questId, questTitle, description, null);
    }

    public DescriptionDialog(long questId, String questTitle, QuestLogSnapshot.Description description, State state) {
        this.questId = questId;
        this.questTitle = questTitle;
        this.description = description;
        if (state != null && state.questId() == questId) {
            page = Mth.clamp(state.page(), 0, pageCount() - 1);
            scroll = state.scroll();
        }
    }

    public long questId() { return questId; }

    public boolean matches(String title, QuestLogSnapshot.Description updated) {
        return questTitle.equals(title) && description.equals(updated);
    }

    public State state() {
        captureScroll();
        return new State(questId, page, scroll);
    }

    public void page(int delta) {
        pageTo(page + delta);
    }

    public void pageTo(int pageIndex) {
        int nextPage = Mth.clamp(pageIndex, 0, pageCount() - 1);
        if (nextPage == page) return;
        page = nextPage;
        scroll = 0;
        pageDirty = true;
        linkNoticeUntil = 0;
        resetInput();
        JournalSounds.paper();
    }

    public void refreshResources() {
        captureScroll();
        pageDirty = true;
        resetInput();
        if (surface != null) surface.document().invalidateFontMetrics();
    }

    public void close() {
        if (surface != null) surface.close();
        surface = null;
    }

    public void resetInput() {
        pendingAction = null;
        if (!isBound()) return;
        content.handleScrollbarMouseUp(null);
        surface.document().setPressedElement(null);
        setHoveredStyle(null);
    }

    public boolean isScrolling() {
        if (surface == null) return false;
        return !isBound() || pageDirty || surface.document().hasPendingRenderState()
                || content.isScrollbarInteractionActive()
                || Math.abs(content.getScrollTop() - content.getTargetScrollTop()) > 0.01;
    }

    public void dispatch(MouseEvent event, int width, int height, Runnable close, Consumer<Style> openLink) {
        prepare(width, height, close, openLink);
        surface.dispatch(event);
        Runnable action = pendingAction;
        pendingAction = null;
        if (action != null) action.run();
    }

    public void draw(GuiGraphics graphics, int width, int height, int mouseX, int mouseY,
                     Runnable close, Consumer<Style> openLink) {
        prepare(width, height, close, openLink);
        if (linkNoticeUntil != 0 && Util.getMillis() >= linkNoticeUntil) {
            linkNoticeUntil = 0;
            updatePageNumber();
        }
        int offset = DetailHeaderView.marqueeOffset(titleOverflow, Math.max(0, System.currentTimeMillis() - openedAt));
        if (offset != titleOffset) {
            titleOffset = offset;
            title.setInlineStyleProperty("left", -offset + "px");
        }
        surface.draw(graphics);
        captureScroll();
        setHoveredStyle(styleAt(mouseX, mouseY));
        if (!nativeMedia.isEmpty()) drawNativeMedia(graphics);
        if (page > 0) drawPageButton(graphics, previous, mouseX, mouseY, false);
        if (page + 1 < pageCount()) drawPageButton(graphics, next, mouseX, mouseY, true);
        QuestLogView.drawScrollbar(graphics, content, surface.document().getViewport(),
                surface.x(0), surface.y(0), JournalDialogSurface.SCROLLBAR_Z);
    }

    public Style hoveredStyle() { return hoveredStyle; }

    public void showUnavailableLink() {
        linkNoticeUntil = Util.getMillis() + 2_500;
        if (isBound()) updatePageNumber();
    }

    private void updatePageNumber() {
        Component label = linkNoticeUntil != 0 ? Component.translatable("message.portholequest.quest_link_unavailable")
                : Component.translatable("ui.portholequest.description_page", page + 1, pageCount());
        pageNumber.setTextContent(label.getString());
    }

    private void prepare(int width, int height, Runnable close, Consumer<Style> openLink) {
        if (surface == null) surface = new JournalDialogSurface(PAGE_PATH);
        surface.updateTransform(width, height);
        Document document = surface.document();
        if (!isBound()) {
            title = document.querySelector("#description-title");
            content = document.querySelector("#description-content");
            pageElement = document.querySelector("#description-page");
            previous = document.querySelector("#description-previous");
            next = document.querySelector("#description-next");
            pageNumber = document.querySelector("#description-page-number");
            title.setTextContent(questTitle);
            titleOffset = 0;
            onClick(document.querySelector("#description-close"), close);
            onClick(previous, () -> page(-1));
            onClick(next, () -> page(1));
            generation = document.getRefreshGeneration();
            pageDirty = true;
        }
        if (pageDirty) {
            Font font = Minecraft.getInstance().font;
            titleOverflow = Math.max(0, font.width(questTitle) - TITLE_WIDTH);
            rebuildPage(document, font, openLink);
            pageDirty = false;
            restoreScroll(document);
        }
    }

    private boolean isBound() {
        return surface != null && surface.document().isCurrentGeneration(generation);
    }

    private void onClick(Element element, Runnable action) {
        element.addEventListener("click", event -> {
            if (event instanceof MouseEvent mouse && mouse.button == 0) pendingAction = action;
        });
    }

    private void rebuildPage(Document document, Font font, Consumer<Style> openLink) {
        styles.clear();
        nativeMedia.clear();
        hoveredStyle = null;
        hoveredLink = null;
        pageElement.replaceChildren();
        var text = new ArrayList<QuestLogSnapshot.DescriptionPart>();
        int y = 0;
        if (!description.pages().isEmpty()) {
            for (var part : description.pages().get(page).parts()) {
                if (part.kind() == QuestLogSnapshot.DescriptionPart.Kind.TEXT) {
                    text.add(part);
                } else {
                    y = appendText(document, font, text, y, openLink);
                    y = appendImage(document, part, y);
                }
            }
        }
        y = appendText(document, font, text, y, openLink);
        pageElement.setInlineStyleProperty("height", y + "px");
        previous.setInlineStyleProperty("display", page > 0 ? "block" : "none");
        next.setInlineStyleProperty("display", page + 1 < pageCount() ? "block" : "none");
        updatePageNumber();
        previous.setAttribute("aria-label", Component.translatable("ui.portholequest.description_previous_page").getString());
        next.setAttribute("aria-label", Component.translatable("ui.portholequest.description_next_page").getString());
        document.querySelector("#description-close").setAttribute("aria-label",
                Component.translatable("ui.portholequest.description_close").getString());
    }

    private int appendText(Document document, Font font, List<QuestLogSnapshot.DescriptionPart> parts,
                           int y, Consumer<Style> openLink) {
        if (parts.isEmpty()) return y;
        Component component = DescriptionTextLayout.compose(parts);
        parts.clear();
        for (var line : DescriptionTextLayout.wrap(component, font, TEXT_WIDTH)) {
            appendLine(document, font, line, y, openLink);
            y += LINE_HEIGHT;
        }
        return y;
    }

    private void appendLine(Document document, Font font, FormattedCharSequence line, int y, Consumer<Style> openLink) {
        Element row = append(pageElement, document.createElement("div"), "description-line");
        row.setInlineStyleProperty("top", y + "px");
        var runs = new ArrayList<TextRun>();
        line.accept((index, style, codePoint) -> {
            if (runs.isEmpty() || !runs.get(runs.size() - 1).style().equals(style)) {
                runs.add(new TextRun(style, new StringBuilder()));
            }
            runs.get(runs.size() - 1).text().appendCodePoint(codePoint);
            return true;
        });
        // Minecraft keeps control of glyph effects and custom font providers that CSS cannot reproduce.
        boolean nativeLine = font.isBidirectional() || runs.stream().anyMatch(run -> run.style().isObfuscated()
                || !Style.DEFAULT_FONT.equals(run.style().getFont())
                || java.text.Bidi.requiresBidi(run.text().toString().toCharArray(), 0, run.text().length()));
        if (nativeLine) {
            nativeMedia.add(new NativeMedia(row, graphics -> graphics.drawString(font,
                    DescriptionTextLayout.highlightLink(line, hoveredLink), 0, 0, TEXT_COLOR, false)));
        }
        int x = 0;
        for (var run : runs) {
            Style style = run.style();
            String text = run.text().toString();
            int runWidth = font.width(Component.literal(text).withStyle(style));
            Element span = append(row, document.createElement("span"), "description-run");
            place(span, x, 0, runWidth, LINE_HEIGHT);
            if (!nativeLine) {
                span.setTextContent(text);
                applyTextStyle(span, style, false);
            }
            if (style.getHoverEvent() != null || style.getClickEvent() != null) styles.put(span, style);
            if (style.getClickEvent() != null) {
                span.getClassList().add("description-link");
                onClick(span, () -> openLink.accept(style));
            }
            x += runWidth;
        }
    }

    private static void applyTextStyle(Element span, Style style, boolean highlighted) {
        if (style.getColor() != null || highlighted) {
            int color = highlighted ? 0xffff55 : style.getColor().getValue();
            span.setInlineStyleProperty("color", String.format(Locale.ROOT, "#%06x", color));
        } else {
            span.setInlineStyleProperty("color", "inherit");
        }
        if (style.isBold()) span.setInlineStyleProperty("font-weight", "700");
        // ApricityUI maps oblique to Minecraft's italic glyphs.
        if (style.isItalic()) span.setInlineStyleProperty("font-style", "oblique");
        String decoration = highlighted || style.isUnderlined() ? "underline" : "none";
        if (style.isStrikethrough()) decoration = decoration.equals("none") ? "line-through" : decoration + " line-through";
        span.setInlineStyleProperty("text-decoration", decoration);
    }

    private int appendImage(Document document, QuestLogSnapshot.DescriptionPart part, int y) {
        int width = Math.max(1, part.imageWidth());
        int height = Math.max(1, part.imageHeight());
        int x = 0;
        if (part.imageFit()) {
            height = Math.max(1, (int) (height * ((double) TEXT_WIDTH / width)));
            width = TEXT_WIDTH;
        } else {
            x = switch (part.imageAlign()) {
                case "LEFT" -> 0;
                case "RIGHT" -> TEXT_WIDTH - width;
                default -> (TEXT_WIDTH - width) / 2;
            };
        }
        PreparedIcon icon = PreparedIcon.parse(part.imageIconJson());
        Element image = icon.createElement(document);
        boolean nativeImage = image == null;
        Element attached = append(pageElement, nativeImage ? document.createElement("div") : image, "description-image");
        place(attached, x, y, width, height);
        if (nativeImage) {
            int drawWidth = width;
            int drawHeight = height;
            nativeMedia.add(new NativeMedia(attached, graphics -> icon.draw(graphics, 0, 0, drawWidth, drawHeight)));
        }
        return y + height + 3;
    }

    private static Element append(Element parent, Element element, String cssClass) {
        element.setAttribute("class", cssClass);
        return parent.appendChild(element);
    }

    private static void place(Element element, int x, int y, int width, int height) {
        element.setInlineStyleProperty("left", x + "px");
        element.setInlineStyleProperty("top", y + "px");
        element.setInlineStyleProperty("width", width + "px");
        element.setInlineStyleProperty("height", height + "px");
    }

    private int pageCount() { return Math.max(1, description.pages().size()); }

    private void captureScroll() {
        if (isBound() && !pageDirty) scroll = Math.max(0, content.getScrollTop());
    }

    private void restoreScroll(Document document) {
        document.commitRenderState();
        double limit = Math.max(0, content.scrollHeight - content.getClientHeight());
        scroll = Mth.clamp(scroll, 0, limit);
        content.scrollTop = scroll;
        content.getLayout().invalidateScrollVersion();
        document.markDirty(content, Drawer.REPAINT | Drawer.HITTEST);
        content.setScrollTop(scroll);
    }

    private Style styleAt(int mouseX, int mouseY) {
        if (content.isScrollbarInteractionActive()) return null;
        Document document = surface.document();
        var local = document.guiToDocumentPosition(new Position(mouseX, mouseY));
        return styles.get(document.hitTest(local));
    }

    private void setHoveredStyle(Style style) {
        hoveredStyle = style;
        ClickEvent link = style == null ? null : style.getClickEvent();
        if (Objects.equals(hoveredLink, link)) return;
        ClickEvent previousLink = hoveredLink;
        hoveredLink = link;
        styles.forEach((element, runStyle) -> {
            ClickEvent click = runStyle.getClickEvent();
            if (click != null && (click.equals(previousLink) || click.equals(link))) {
                applyTextStyle(element, runStyle, click.equals(link));
            }
        });
    }

    private void drawPageButton(GuiGraphics graphics, Element button, int mouseX, int mouseY, boolean forward) {
        var bounds = button.getBoundingClientRect();
        int left = surface.x(bounds.left);
        int top = surface.y(bounds.top);
        boolean hovered = mouseX >= left && mouseX < surface.x(bounds.right)
                && mouseY >= top && mouseY < surface.y(bounds.bottom);
        var pose = graphics.pose();
        pose.pushPose();
        try {
            pose.translate(left, top, JournalDialogSurface.NATIVE_MEDIA_Z);
            pose.scale(surface.scale(), surface.scale(), 1);
            // Forge 1.20.1 stores both PageButton directions and hover states in book.png.
            graphics.blit(BookViewScreen.BOOK_LOCATION, 0, 0, hovered ? 23 : 0, forward ? 192 : 205, 23, 13);
        } finally {
            pose.popPose();
        }
    }

    private void drawNativeMedia(GuiGraphics graphics) {
        var clip = content.getBoundingClientRect();
        graphics.enableScissor(surface.x(clip.left), surface.y(clip.top),
                surface.x(clip.left + TEXT_WIDTH), surface.y(clip.bottom));
        try {
            for (var part : nativeMedia) {
                var bounds = part.element().getBoundingClientRect();
                if (bounds.bottom <= clip.top || bounds.top >= clip.bottom) continue;
                graphics.pose().pushPose();
                try {
                    graphics.pose().translate(surface.x(bounds.left), surface.y(bounds.top), JournalDialogSurface.NATIVE_MEDIA_Z);
                    graphics.pose().scale(surface.scale(), surface.scale(), 1);
                    part.draw().accept(graphics);
                } finally {
                    graphics.pose().popPose();
                }
            }
        } finally {
            graphics.disableScissor();
        }
    }

    private record TextRun(Style style, StringBuilder text) {}

    private record NativeMedia(Element element, Consumer<GuiGraphics> draw) {}

    public record State(long questId, int page, double scroll) {
        public State {
            page = Math.max(0, page);
            scroll = Double.isFinite(scroll) ? Math.max(0, scroll) : 0;
        }
    }
}
