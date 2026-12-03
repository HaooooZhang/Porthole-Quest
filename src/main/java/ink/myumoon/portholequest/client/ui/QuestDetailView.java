package ink.myumoon.portholequest.client.ui;

import com.sighs.apricityui.event.MouseEvent;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import ink.myumoon.portholequest.Config;
import ink.myumoon.portholequest.client.screen.ScreenViewState;
import ink.myumoon.portholequest.client.sync.QuestAction;
import ink.myumoon.portholequest.model.QuestLogSnapshot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Scrollable quest description, conditions and reward slots. */
public final class QuestDetailView {
    private static final int DESCRIPTION_WIDTH = 166;
    private static final int DESCRIPTION_VERTICAL_PADDING = 4;

    public record HitResult(Style style, List<Component> tooltip) {
        public static final HitResult EMPTY = new HitResult(null, List.of());

        public HitResult {
            tooltip = List.copyOf(tooltip);
        }
    }

    private final List<IconPlacement> icons;
    private final Element content;
    private final List<TooltipTarget> tooltipTargets;
    private final Map<QuestAction, Element> actionPlacements;
    private final List<TextPlacement> descriptionText;
    private final Element descriptionContainer;
    private final Element expandButton;
    private final TextPlacement descriptionPlacement;
    private final int previewRows;
    private boolean descriptionExpanded;
    private Style hoveredDescriptionStyle;

    private QuestDetailView(List<IconPlacement> icons, Element content, List<TooltipTarget> tooltipTargets,
                            Map<QuestAction, Element> actionPlacements,
                            List<TextPlacement> descriptionText, Element descriptionContainer,
                            Element expandButton, TextPlacement descriptionPlacement,
                            int previewRows, boolean descriptionExpanded) {
        this.icons = List.copyOf(icons);
        this.content = content;
        this.tooltipTargets = List.copyOf(tooltipTargets);
        this.actionPlacements = Map.copyOf(actionPlacements);
        this.descriptionText = List.copyOf(descriptionText);
        this.descriptionContainer = descriptionContainer;
        this.expandButton = expandButton;
        this.descriptionPlacement = descriptionPlacement;
        this.previewRows = previewRows;
        this.descriptionExpanded = descriptionExpanded;
    }

    public static QuestDetailView bind(Document document, QuestLogSnapshot snapshot, ScreenViewState state,
                                       BooleanSupplier currentBinding,
                                       Consumer<QuestLogSnapshot.Entry> openQuest,
                                       Consumer<Long> openDescription,
                                       BiConsumer<Long, Boolean> setDescriptionExpanded,
                                       Consumer<QuestAction> actionHandler,
                                       java.util.function.Predicate<QuestAction> isPending,
                                       boolean descriptionExpanded) {
        Element panel = require(document, "#detail-panel");
        if (state.kind() != ScreenViewState.Kind.QUEST) return emptyView();
        Element content = document.createElement("div");
        content.setAttribute("id", "detail-content");
        content.setAttribute("class", "quest-detail-content");
        content.setAttribute("aria-label", "quest-detail");
        int headerHeight = headerHeight(panel);
        content.setInlineStyleProperty("top", headerHeight + "px");
        content.setInlineStyleProperty("height", Math.max(0, 176 - headerHeight) + "px");
        content = panel.appendChild(content);

        QuestLogSnapshot.QuestDetail detail = snapshot.questDetails().get(state.questId());
        if (detail == null) {
            append(document, content, "detail-empty", Component.translatable("ui.portholequest.detail_unavailable").getString(), 0);
            return new QuestDetailView(List.of(), content, List.of(), Map.of(), List.of(), null, null, null, 0, false);
        }

        var icons = new ArrayList<IconPlacement>();
        var tooltipTargets = new ArrayList<TooltipTarget>();
        var actionPlacements = new HashMap<QuestAction, Element>();
        var descriptionText = new ArrayList<TextPlacement>();
        Font font = Minecraft.getInstance().font;
        Element descriptionContainer = null;
        Element expandButton = null;
        TextPlacement descriptionPlacement = null;
        int descriptionRows = 0;
        if (detail.descriptionHidden()) {
            append(document, content, "detail-note", Component.translatable("ui.portholequest.description_hidden").getString(), 0);
        } else if (!detail.description().overviewParts().isEmpty() || detail.description().hasImages() || detail.paginated()) {
            Element description = append(document, content, "quest-description", "", 0);
            descriptionContainer = description;
            int previewLimit = Config.DESCRIPTION_PREVIEW_LINES.get();
            Component component = DescriptionTextLayout.compose(detail.description().overviewParts());
            List<FormattedCharSequence> wrapped = DescriptionTextLayout.wrap(component, font, DESCRIPTION_WIDTH);
            descriptionRows = wrapped.size();
            int visible = descriptionExpanded ? descriptionRows : Math.min(descriptionRows, previewLimit);
            if (visible > 0) {
                Element anchor = append(document, description, "quest-description-line", "", 0);
                anchor.setInlineStyleProperty("height", (visible * 9) + "px");
                descriptionPlacement = new TextPlacement(component, wrapped, visible, anchor);
                descriptionText.add(descriptionPlacement);
            }
            description.setInlineStyleProperty("height", (visible * 9 + DESCRIPTION_VERTICAL_PADDING) + "px");
            boolean mediaOrPages = detail.description().hasImages() || detail.paginated();
            int dialogLimit = Math.max(previewLimit + 1, Config.DESCRIPTION_DIALOG_LINES.get());
            boolean openDialog = QuestLogSnapshot.descriptionNeedsDialog(
                    detail.description().hasImages(), detail.paginated(), descriptionRows, dialogLimit);
            if (mediaOrPages || descriptionRows > previewLimit) {
                Component label = openDialog ? Component.translatable("ui.portholequest.read_description")
                        : descriptionToggleLabel(descriptionExpanded);
                int labelWidth = openDialog ? font.width(label) : Math.max(
                        font.width(descriptionToggleLabel(false)), font.width(descriptionToggleLabel(true)));
                Element actions = append(document, content, "detail-description-actions", "", 0);
                Element expand = append(document, actions, "detail-expand-button", "", state.questId());
                QuestLogView.appendButtonPlates(document, expand, Math.clamp(labelWidth + 8, 24, DESCRIPTION_WIDTH), 27, 3);
                append(document, expand, "quest-button-label", label.getString(), 0);
                expandButton = expand;
                expand.setAttribute("aria-disabled", "false");
                expand.setAttribute("aria-expanded", Boolean.toString(descriptionExpanded));
                expand.setAttribute("role", "button");
                expand.addEventListener("click", event -> {
                    if (!currentBinding.getAsBoolean() || !(event instanceof MouseEvent mouse) || mouse.button != 0) return;
                    if (openDialog) openDescription.accept(state.questId());
                    else setDescriptionExpanded.accept(state.questId(),
                            !Boolean.parseBoolean(expand.getAttribute("aria-expanded")));
                });
            }
        }

        if (!detail.tasks().isEmpty()) {
            long completed = detail.tasks().stream().filter(QuestLogSnapshot.TaskDetail::completed).count();
            appendSectionHeading(document, content, "tasks", completed + "/" + detail.tasks().size());
            for (int index = 0; index < detail.tasks().size(); index++) {
                if (index > 0) append(document, content, "quest-task-divider list-dots", "", 0);
                var task = detail.tasks().get(index);
                Element row = append(document, content, "quest-task-row", "", task.id());
                row.setAttribute("data-task-id", Long.toUnsignedString(task.id(), 16));
                row.setAttribute("data-task-type", task.typeId());
                Element slot = append(document, row, "list-sprite quest-item-slot", "", 0);
                Element icon = append(document, slot, "detail-inline-icon", "", 0);
                icons.add(new IconPlacement(task.iconJson(), icon, task.completed() ? 14 : -1, ""));
                append(document, row, "quest-task-title", task.title(), 0);
                boolean showNumbers = !task.progressHidden() && task.maxProgress() > 1;
                String progress = !showNumbers
                        ? (task.completed() ? Component.translatable("ui.portholequest.complete").getString()
                        : Component.translatable("ui.portholequest.incomplete").getString())
                        : task.progress() + "/" + task.maxProgress();
                Element progressLine = append(document, row, "quest-task-progress", "", 0);
                if (task.completed()) progressLine.setAttribute("class", "quest-task-progress quest-task-complete");
                append(document, progressLine, "quest-task-progress-text", progress, 0);
                if (showNumbers) {
                    appendProgressBar(document, progressLine, task.progress(), task.maxProgress());
                }
                QuestAction submit = new QuestAction(QuestAction.Type.SUBMIT_TASK, task.id());
                boolean submitAllowed = task.action() == QuestLogSnapshot.TaskAction.SUBMIT && task.canSubmit();
                String action = switch (task.action()) {
                    case AUTOMATIC -> Component.translatable("ui.portholequest.task_automatic").getString();
                    case PASSIVE -> Component.translatable("ui.portholequest.task_passive").getString();
                    case SUBMIT -> Component.translatable(submitAllowed
                            ? "ui.portholequest.task_submit" : "ui.portholequest.task_manual").getString();
                };
                int actionWidth = Math.clamp(font.width(action) + 8, 24, 62);
                row.setInlineStyleProperty("padding-right", (actionWidth + 5) + "px");
                Element actionElement = append(document, row, "quest-task-action", "", 0);
                QuestLogView.appendButtonPlates(document, actionElement, actionWidth, 27, 3);
                append(document, actionElement, "quest-button-label", action, 0);
                boolean waiting = submitAllowed && isPending.test(submit);
                actionElement.setAttribute("aria-disabled", Boolean.toString(!submitAllowed || waiting));
                actionElement.setAttribute("data-action", task.action().name().toLowerCase());
                if (submitAllowed) actionPlacements.put(submit,
                        actionElement);
                if (submitAllowed) actionElement.addEventListener("click", event -> {
                    if (!currentBinding.getAsBoolean() || !(event instanceof MouseEvent mouse) || mouse.button != 0) return;
                    if (!isPending.test(submit)) actionHandler.accept(submit);
                });
                tooltipTargets.add(new TooltipTarget(row, List.of(
                        Component.literal(task.title()),
                        Component.literal(task.typeTitle()).withStyle(net.minecraft.ChatFormatting.GRAY),
                        Component.literal(progress).withStyle(net.minecraft.ChatFormatting.GRAY))));
            }
        }

        if (!detail.rewards().isEmpty()) {
            appendSectionHeading(document, content, "rewards", Integer.toString(detail.rewards().size()));
            Element grid = append(document, content, "quest-reward-grid", "", 0);
            for (var reward : detail.rewards()) {
                Element card = append(document, grid, "quest-reward-card reward-" + reward.state().name().toLowerCase(), "", reward.id());
                card.setAttribute("data-reward-id", Long.toUnsignedString(reward.id(), 16));
                card.setAttribute("data-reward-type", reward.typeId());
                QuestAction claim = new QuestAction(QuestAction.Type.CLAIM_REWARD, reward.id());
                boolean claimAllowed = reward.state() == QuestLogSnapshot.RewardState.CAN_CLAIM && !reward.automatic();
                Element slot = append(document, card, "list-sprite quest-item-slot", "", 0);
                Element icon = append(document, slot, "detail-inline-icon", "", 0);
                int badge = reward.state() == QuestLogSnapshot.RewardState.CLAIMED ? 14 : claimAllowed ? 27 : -1;
                icons.add(new IconPlacement(reward.iconJson(), icon, badge, reward.buttonText()));
                boolean waiting = claimAllowed && isPending.test(claim);
                String rewardState = switch (reward.state()) {
                    case CAN_CLAIM -> Component.translatable("ui.portholequest.reward_can_claim").getString();
                    case CLAIMED -> Component.translatable("ui.portholequest.reward_claimed").getString();
                    case CANT_CLAIM -> Component.translatable("ui.portholequest.reward_locked").getString();
                };
                card.setAttribute("aria-disabled", Boolean.toString(!claimAllowed || waiting));
                if (claimAllowed) actionPlacements.put(claim,
                        card);
                if (claimAllowed) card.addEventListener("click", event -> {
                    if (currentBinding.getAsBoolean() && !isPending.test(claim)
                            && event instanceof MouseEvent mouse && mouse.button == 0) actionHandler.accept(claim);
                });
                tooltipTargets.add(new TooltipTarget(card, List.of(
                        Component.literal(reward.title()),
                        Component.literal(reward.typeTitle()).withStyle(net.minecraft.ChatFormatting.GRAY),
                        Component.literal(reward.automatic()
                                ? Component.translatable("ui.portholequest.reward_automatic").getString() : rewardState)
                                .withStyle(net.minecraft.ChatFormatting.GRAY))));
            }
        }
        return new QuestDetailView(icons, content, tooltipTargets, actionPlacements, descriptionText, descriptionContainer,
                expandButton, descriptionPlacement, Config.DESCRIPTION_PREVIEW_LINES.get(), descriptionExpanded);
    }

    private static void appendSectionHeading(Document document, Element content, String key, String count) {
        Element heading = append(document, content, "quest-section-heading", "", 0);
        append(document, heading, "quest-section-name", Component.translatable("ui.portholequest." + key).getString(), 0);
        append(document, heading, "quest-section-dots list-dots", "", 0);
        append(document, heading, "quest-section-count", count, 0);
    }

    private static Component descriptionToggleLabel(boolean expanded) {
        return Component.translatable(expanded
                ? "ui.portholequest.collapse_description" : "ui.portholequest.expand_description");
    }

    private static void appendProgressBar(Document document, Element progressLine, long progress, long maximum) {
        int barWidth = 48;
        Element track = append(document, progressLine, "quest-progress-track", "", 0);
        QuestLogView.tileStrip(document, track, barWidth, 1, 42, 8, 1);
        int fillWidth = (int) Math.round(Math.clamp((double) progress / maximum, 0, 1) * barWidth);
        if (fillWidth > 0) {
            Element fill = append(document, track, "quest-progress-fill", "", 0);
            QuestLogView.tileStrip(document, fill, fillWidth, 15, 42, 8, 1);
        }
    }

    private static QuestDetailView emptyView() {
        return new QuestDetailView(List.of(), null, List.of(), Map.of(), List.of(), null, null, null, 0, false);
    }

    public void updatePendingActions(Set<QuestAction> pending) {
        for (var entry : actionPlacements.entrySet()) {
            boolean waiting = pending.contains(entry.getKey());
            entry.getValue().setAttribute("aria-disabled", Boolean.toString(waiting));
        }
    }

    public void setDescriptionExpanded(boolean expanded) {
        if (descriptionContainer == null || descriptionPlacement == null || expandButton == null
                || descriptionExpanded == expanded) return;
        descriptionExpanded = expanded;
        int rows = expanded ? descriptionPlacement.allLines().size()
                : Math.min(previewRows, descriptionPlacement.allLines().size());
        descriptionPlacement.setVisibleRows(rows);
        descriptionPlacement.anchor().setInlineStyleProperty("height", (rows * 9) + "px");
        descriptionContainer.setInlineStyleProperty("height", (rows * 9 + DESCRIPTION_VERTICAL_PADDING) + "px");
        expandButton.querySelector(".quest-button-label").setTextContent(descriptionToggleLabel(expanded).getString());
        expandButton.setAttribute("aria-expanded", Boolean.toString(expanded));
    }

    public void draw(GuiGraphics graphics, int left, int top, float scale) {
        if (content == null || icons.isEmpty() && descriptionText.isEmpty()) return;
        var pose = graphics.pose();
        pose.pushPose();
        try {
            var clip = content.getBoundingClientRect();
            graphics.enableScissor((int) Math.floor(left + clip.left * scale),
                    (int) Math.floor(top + clip.top * scale),
                    (int) Math.ceil(left + clip.right * scale),
                    (int) Math.ceil(top + clip.bottom * scale));
            try {
                pose.translate(left, top, 300);
                pose.scale(scale, scale, 1);
                Font font = Minecraft.getInstance().font;
                for (var placement : icons) {
                    var rect = placement.anchor().getBoundingClientRect();
                    pose.pushPose();
                    pose.translate((float) rect.x, (float) rect.y, 0);
                    pose.pushPose();
                    // Keep item-model depth between the paper and the corner return button.
                    pose.scale(1, 1, 0.2F);
                    placement.icon().draw(graphics, 0, 0, 16, 16);
                    pose.popPose();
                    pose.translate(0, 0, 40);
                    if (placement.badgeU() >= 0) {
                        int badgeY = placement.rewardText().isEmpty() ? 10 : -2;
                        graphics.blit(QuestLogView.ATLAS, 10, badgeY, placement.badgeU(), 23, 8, 8,
                                QuestLogView.ATLAS_WIDTH, QuestLogView.ATLAS_HEIGHT);
                    }
                    if (!placement.rewardText().isEmpty()) {
                        int textWidth = font.width(placement.rewardText());
                        float textScale = Math.min(1.0F, 17.0F / Math.max(1, textWidth));
                        pose.translate(17 - textWidth * textScale, 17 - 8 * textScale, 0);
                        pose.scale(textScale, textScale, 1);
                        graphics.drawString(font, placement.rewardText(), 0, 0, 0xfffcf7e8, true);
                    }
                    pose.popPose();
                }
                for (var placement : descriptionText) {
                    var rect = placement.anchor().getBoundingClientRect();
                    for (int lineIndex = 0; lineIndex < placement.visibleRows(); lineIndex++) {
                        FormattedCharSequence line = placement.allLines().get(lineIndex);
                        ClickEvent hoveredClick = hoveredDescriptionStyle == null
                                ? null : hoveredDescriptionStyle.getClickEvent();
                        line = DescriptionTextLayout.highlightLink(line, hoveredClick);
                        pose.pushPose();
                        pose.translate((float) rect.x, (float) rect.y + lineIndex * 9, 0);
                        graphics.drawString(font, line, 0, 0, 0xff807460, false);
                        pose.popPose();
                    }
                }
            } finally {
                graphics.disableScissor();
            }
            graphics.flush();
        } finally {
            pose.popPose();
        }
    }

    public List<Component> tooltipAt(double x, double y) {
        return hitAt(x, y).tooltip();
    }

    public Style styleAt(double x, double y) {
        return hitAt(x, y).style();
    }

    /** Resolves the detail hover state once so style effects and tooltips share the same DOM hit test. */
    public HitResult hitAt(double x, double y) {
        if (!insideContent(x, y)) return HitResult.EMPTY;
        Style style = null;
        for (var placement : descriptionText) {
            var rect = placement.anchor().getBoundingClientRect();
            if (contains(rect, x, y)) {
                int row = Math.max(0, (int) ((y - rect.top) / 9));
                if (row < placement.visibleRows()) {
                    style = DescriptionTextLayout.styleAtWidth(placement.allLines().get(row),
                            Math.max(0, x - rect.left), Minecraft.getInstance().font);
                }
                break;
            }
        }
        for (var target : tooltipTargets) {
            if (contains(target.element().getBoundingClientRect(), x, y)) {
                return new HitResult(style, target.lines());
            }
        }
        return new HitResult(style, List.of());
    }

    public void setHoveredDescriptionStyle(Style style) {
        hoveredDescriptionStyle = style != null && style.getClickEvent() != null ? style : null;
    }

    public boolean isDescriptionAt(double x, double y) {
        if (!insideContent(x, y)) return false;
        for (var placement : descriptionText) {
            if (contains(placement.anchor().getBoundingClientRect(), x, y)) return true;
        }
        return false;
    }

    private boolean insideContent(double x, double y) {
        return content != null && contains(content.getBoundingClientRect(), x, y);
    }

    private static final class TextPlacement {
        private final Component component;
        private final List<FormattedCharSequence> allLines;
        private final Element anchor;
        private int visibleRows;

        private TextPlacement(Component component, List<FormattedCharSequence> allLines, int visibleRows, Element anchor) {
            this.component = component;
            this.allLines = List.copyOf(allLines);
            this.visibleRows = visibleRows;
            this.anchor = anchor;
        }

        private List<FormattedCharSequence> allLines() { return allLines; }
        private Element anchor() { return anchor; }
        private int visibleRows() { return visibleRows; }
        private void setVisibleRows(int visibleRows) { this.visibleRows = visibleRows; }
        private Component component() { return component; }
    }

    private record IconPlacement(PreparedIcon icon, Element anchor, int badgeU, String rewardText) {
        private IconPlacement(String json, Element anchor, int badgeU, String rewardText) {
            this(PreparedIcon.parse(json), anchor, badgeU, rewardText);
        }
    }

    private record TooltipTarget(Element element, List<Component> lines) {
        private TooltipTarget {
            lines = List.copyOf(lines);
        }
    }


    private static boolean contains(Element.DOMRect rect, double x, double y) {
        return x >= rect.left && x < rect.right && y >= rect.top && y < rect.bottom;
    }

    private static int headerHeight(Element panel) {
        try {
            return Integer.parseInt(panel.getAttribute("data-detail-header-height"));
        } catch (NumberFormatException ignored) {
            return 64;
        }
    }

    private static Element append(Document document, Element parent, String cssClass, String text, long id) {
        Element element = document.createElement("div");
        element.setAttribute("class", cssClass);
        element.setAttribute("data-entry-id", Long.toUnsignedString(id, 16));
        element.setTextContent(text);
        return parent.appendChild(element);
    }

    private static Element require(Document document, String selector) {
        Element element = document.querySelector(selector);
        if (element == null) throw new IllegalStateException("Missing journal element: " + selector);
        return element;
    }
}
