package ink.myumoon.portholequest.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.ftb.mods.ftblibrary.icon.Color4I;
import dev.ftb.mods.ftblibrary.icon.Icon;
import dev.ftb.mods.ftblibrary.util.PanelPositioning;
import dev.ftb.mods.ftbquests.client.FTBQuestsClientConfig;
import dev.ftb.mods.ftbquests.client.PinnedQuestsTracker;
import dev.ftb.mods.ftbquests.quest.Quest;
import dev.ftb.mods.ftbquests.quest.TeamData;
import ink.myumoon.portholequest.client.ui.PinnedQuestHud;
import ink.myumoon.portholequest.client.ui.PinnedQuestHud.ConditionBranch;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Mixin(value = PinnedQuestsTracker.class, remap = false)
public abstract class PinnedQuestsTrackerMixin {
    @Unique private static final int portholequest$rowInset = 4;
    @Unique private final Set<FormattedCharSequence> portholequest$questStarts =
            Collections.newSetFromMap(new IdentityHashMap<>());
    @Unique private final Map<FormattedCharSequence, ConditionBranch> portholequest$branches = new IdentityHashMap<>();
    @Unique private final Map<FormattedCharSequence, FormattedCharSequence> portholequest$styledRows = new IdentityHashMap<>();
    @Unique private List<FormattedCharSequence> portholequest$lastCondition = List.of();
    @Unique private boolean portholequest$styleHud;

    @Inject(method = "rebuildPinnedText", at = @At("HEAD"))
    private void portholequest$beginRows(List<Quest> quests, Minecraft minecraft, TeamData data, CallbackInfo callback) {
        portholequest$questStarts.clear();
        portholequest$branches.clear();
        portholequest$styledRows.clear();
        portholequest$lastCondition = List.of();
    }

    @WrapOperation(method = "rebuildPinnedText", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/chat/FormattedText;composite([Lnet/minecraft/network/chat/FormattedText;)Lnet/minecraft/network/chat/FormattedText;"))
    private FormattedText portholequest$extractRowParts(FormattedText[] parts, Operation<FormattedText> original,
            @Share("portholequest$styledText") LocalRef<FormattedText> styledText) {
        // FTBQ assembles quest rows as title + percentage, and condition rows as branch + title + progress.
        if (parts.length == 3) {
            styledText.set(parts[1]);
        } else if (parts.length == 2 && parts[1] instanceof Component progress) {
            styledText.set(FormattedText.composite(parts[0],
                    progress.copy().setStyle(progress.getStyle().withColor(0xE0B477))));
        } else {
            styledText.set(null);
        }
        return original.call((Object) parts);
    }

    @WrapOperation(method = "rebuildPinnedText", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/gui/Font;split(Lnet/minecraft/network/chat/FormattedText;I)Ljava/util/List;"))
    private List<FormattedCharSequence> portholequest$questRows(Font font, FormattedText text, int width,
            Operation<List<FormattedCharSequence>> original,
            @Share("portholequest$styledText") LocalRef<FormattedText> styledText) {
        var lines = original.call(font, text, width);
        portholequest$lastCondition = List.of();
        if (!lines.isEmpty()) portholequest$questStarts.add(lines.getFirst());
        portholequest$saveStyledRows(font, width, lines, styledText.get(), false);
        return lines;
    }

    @WrapOperation(method = "rebuildPinnedText", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/client/gui/Font;split(Lnet/minecraft/network/chat/FormattedText;I)Ljava/util/List;"))
    private List<FormattedCharSequence> portholequest$conditionRows(Font font, FormattedText text, int width,
            Operation<List<FormattedCharSequence>> original,
            @Share("portholequest$styledText") LocalRef<FormattedText> styledText) {
        var lines = original.call(font, text, width);
        if (lines.isEmpty()) return lines;
        var previous = portholequest$lastCondition;
        if (!previous.isEmpty()) {
            portholequest$branches.put(previous.getFirst(), ConditionBranch.CONTINUES);
            for (int i = 1; i < previous.size(); i++) portholequest$branches.put(previous.get(i), ConditionBranch.STEM);
        }
        portholequest$branches.put(lines.getFirst(), ConditionBranch.END);
        for (int i = 1; i < lines.size(); i++) portholequest$branches.put(lines.get(i), ConditionBranch.NONE);
        portholequest$lastCondition = lines;
        portholequest$saveStyledRows(font, width, lines, styledText.get(), true);
        return lines;
    }

    @Unique
    private void portholequest$saveStyledRows(Font font, int width, List<FormattedCharSequence> nativeRows,
                                              FormattedText text, boolean condition) {
        if (text == null) return;
        var styledRows = font.split(text, width);
        for (int i = 0; i < nativeRows.size(); i++) {
            FormattedCharSequence line = i < styledRows.size() ? styledRows.get(i) : FormattedCharSequence.EMPTY;
            portholequest$styledRows.put(nativeRows.get(i), condition
                    ? sink -> line.accept((index, style, codePoint) -> sink.accept(index, style.withColor(0xFFFFFF), codePoint))
                    : line);
        }
    }

    @WrapOperation(method = "render", at = @At(value = "INVOKE",
            target = "Ldev/ftb/mods/ftblibrary/util/PanelPositioning;getPanelPos(IIIIII)Ldev/ftb/mods/ftblibrary/util/PanelPositioning$PanelPos;"))
    private PanelPositioning.PanelPos portholequest$position(PanelPositioning anchor, int screenWidth, int screenHeight,
            int scaledWidth, int scaledHeight, int insetX, int insetY, Operation<PanelPositioning.PanelPos> original,
            @Local(name = "width") int width, @Local float scale,
            @Share("portholequest$panelReady") LocalBooleanRef panelReady) {
        panelReady.set(PinnedQuestHud.prepare());
        int adjustedWidth = panelReady.get() ? (int) ((width + PinnedQuestHud.ICON_GUTTER) * scale) : scaledWidth;
        return original.call(anchor, screenWidth, screenHeight, adjustedWidth, scaledHeight, insetX, insetY);
    }

    @WrapOperation(method = "render", at = @At(value = "INVOKE",
            target = "Ldev/ftb/mods/ftbquests/client/PinnedQuestsTracker;drawContent(Lnet/minecraft/client/Minecraft;Lnet/minecraft/client/gui/GuiGraphics;I)V"))
    private void portholequest$drawHud(PinnedQuestsTracker tracker, Minecraft minecraft, GuiGraphics graphics,
                                       int hoveredRow, Operation<Void> original,
                                       @Share("portholequest$panelReady") LocalBooleanRef panelReady) {
        // FTBQ's draggable quest-screen widget calls drawContent directly.
        portholequest$styleHud = panelReady.get();
        try {
            original.call(tracker, minecraft, graphics, hoveredRow);
        } finally {
            portholequest$styleHud = false;
        }
    }

    @WrapOperation(method = "drawContent", at = @At(value = "INVOKE",
            target = "Ldev/ftb/mods/ftblibrary/ui/GuiHelper;drawHollowRect(Lnet/minecraft/client/gui/GuiGraphics;IIIILdev/ftb/mods/ftblibrary/icon/Color4I;Z)V"))
    private void portholequest$drawPanel(GuiGraphics graphics, int x, int y, int width, int height,
                                        Color4I color, boolean mode, Operation<Void> original,
                                        @Share("portholequest$panelWidth") LocalIntRef panelWidth,
                                        @Share("portholequest$panelHeight") LocalIntRef panelHeight) {
        panelWidth.set(width + PinnedQuestHud.ICON_GUTTER);
        panelHeight.set(height);
        if (!portholequest$styleHud) original.call(graphics, x, y, width, height, color, mode);
    }

    @WrapOperation(method = "drawContent", at = @At(value = "INVOKE",
            target = "Ldev/ftb/mods/ftblibrary/icon/Color4I;draw(Lnet/minecraft/client/gui/GuiGraphics;IIII)V"))
    private void portholequest$drawNativeBackground(Color4I color, GuiGraphics graphics,
                                                    int x, int y, int width, int height, Operation<Void> original) {
        if (!portholequest$styleHud) original.call(color, graphics, x, y, width, height);
    }

    @WrapOperation(method = "drawContent", at = @At(value = "INVOKE",
            target = "Ldev/ftb/mods/ftblibrary/icon/Icon;draw(Lnet/minecraft/client/gui/GuiGraphics;IIII)V"))
    private void portholequest$drawNativeIcon(Icon icon, GuiGraphics graphics,
                                              int x, int y, int width, int height, Operation<Void> original) {
        if (!portholequest$styleHud) original.call(icon, graphics, x, y, width, height);
    }

    @WrapOperation(method = "drawContent", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)I"))
    private int portholequest$drawTitle(GuiGraphics graphics, Font font, Component title, int x, int y,
            int color, Operation<Integer> original, @Share("portholequest$panelWidth") LocalIntRef panelWidth,
            @Share("portholequest$panelHeight") LocalIntRef panelHeight) {
        if (!portholequest$styleHud) return original.call(graphics, font, title, x, y, color);
        int titleWidth = font.width(title);
        int alignedX = PinnedQuestHud.alignedX(panelWidth.get(), titleWidth, FTBQuestsClientConfig.PINNED_QUESTS_POS.get());
        PinnedQuestHud.drawArtwork(graphics, alignedX, titleWidth, panelWidth.get(), panelHeight.get());
        return original.call(graphics, font, title, alignedX, y, 0xFFFFFFFF);
    }

    @WrapOperation(method = "drawContent", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;III)I"))
    private int portholequest$drawRow(GuiGraphics graphics, Font font, FormattedCharSequence text, int x, int y,
            int color, Operation<Integer> original) {
        if (!portholequest$styleHud) return original.call(graphics, font, text, x, y, color);
        ConditionBranch branch = portholequest$branches.get(text);
        PinnedQuestHud.drawRowMarker(graphics, portholequest$rowInset, y,
                portholequest$questStarts.contains(text), branch, font.lineHeight);
        int textX = portholequest$rowInset + PinnedQuestHud.ICON_GUTTER
                + (branch == null ? 0 : PinnedQuestHud.CONDITION_INDENT);
        return original.call(graphics, font, portholequest$styledRows.getOrDefault(text, text), textX, y, color);
    }
}
