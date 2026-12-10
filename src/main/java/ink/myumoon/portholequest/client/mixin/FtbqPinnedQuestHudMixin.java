package ink.myumoon.portholequest.client.mixin;

import dev.ftb.mods.ftbquests.client.ClientQuestFile;
import dev.ftb.mods.ftbquests.client.FTBQuestsClientConfig;
import dev.ftb.mods.ftbquests.client.FTBQuestsClientEventHandler;
import dev.ftb.mods.ftbquests.quest.Quest;
import dev.ftb.mods.ftbquests.quest.TeamData;
import dev.ftb.mods.ftbquests.quest.theme.property.ThemeProperties;
import ink.myumoon.portholequest.client.ui.PinnedQuestHud;
import ink.myumoon.portholequest.client.ui.PinnedQuestHud.ConditionBranch;
import ink.myumoon.portholequest.client.ui.PinnedQuestHud.Row;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

import java.util.ArrayList;
import java.util.List;

@Mixin(value = FTBQuestsClientEventHandler.class, remap = false)
public abstract class FtbqPinnedQuestHudMixin {
    @Unique private final List<Row> portholequest$pinnedRows = new ArrayList<>();

    // FTBQ has resolved both manual and automatic pins when it clears its native text list.
    @Inject(method = "collectPinnedQuests", at = @At(value = "INVOKE", target = "Ljava/util/List;clear()V"),
            locals = LocalCapture.CAPTURE_FAILHARD)
    private void portholequest$collectRows(ClientQuestFile file, CallbackInfo callback, TeamData data,
                                         List<Quest> pinnedQuests, LongSet pinnedIds, Minecraft minecraft) {
        var rows = portholequest$pinnedRows;
        rows.clear();
        if (!PinnedQuestHud.enabled()) return;

        var font = minecraft.font;
        for (Quest quest : pinnedQuests) {
            if (!rows.isEmpty()) rows.add(Row.SPACER);
            var title = font.getSplitter().headByWidth(quest.getTitle(), 160, Style.EMPTY.withBold(true));
            var progress = Component.literal(" " + data.getRelativeProgress(quest) + "%")
                    .withStyle(style -> style.withColor(0xE0B477));
            var questLines = font.split(FormattedText.composite(title, progress), 500);
            for (int line = 0; line < questLines.size(); line++) {
                rows.add(new Row(questLines.get(line), line == 0, null));
            }

            var conditions = quest.getTasks().stream().filter(task -> !data.isCompleted(task)).toList();
            for (int condition = 0; condition < conditions.size(); condition++) {
                var taskTitle = font.getSplitter().headByWidth(conditions.get(condition).getTitle(), 160, Style.EMPTY);
                var lines = font.split(taskTitle, 500);
                boolean last = condition == conditions.size() - 1;
                for (int line = 0; line < lines.size(); line++) {
                    var text = lines.get(line);
                    ConditionBranch branch = line == 0
                            ? (last ? ConditionBranch.END : ConditionBranch.CONTINUES)
                            : (last ? ConditionBranch.NONE : ConditionBranch.STEM);
                    rows.add(new Row(sink -> text.accept((index, style, codePoint) ->
                            sink.accept(index, style.withColor(0xFFFFFF), codePoint)), false, branch));
                }
            }
        }
    }

    // The first read of pinnedQuestText follows the separate observation-task HUD.
    @Inject(method = "onScreenRender", at = @At(value = "FIELD", ordinal = 0,
            target = "Ldev/ftb/mods/ftbquests/client/FTBQuestsClientEventHandler;pinnedQuestText:Ljava/util/List;"),
            cancellable = true)
    private void portholequest$renderPinnedHud(GuiGraphics graphics, float tickDelta, CallbackInfo callback) {
        if (!PinnedQuestHud.enabled() || portholequest$pinnedRows.isEmpty()) return;

        float scale = ThemeProperties.PINNED_QUEST_SIZE.get(ClientQuestFile.INSTANCE).floatValue();
        if (PinnedQuestHud.render(graphics, portholequest$pinnedRows, FTBQuestsClientConfig.PINNED_QUESTS_POS.get(),
                scale, FTBQuestsClientConfig.PINNED_QUESTS_INSET_X.get(),
                FTBQuestsClientConfig.PINNED_QUESTS_INSET_Y.get())) {
            callback.cancel();
        }
    }
}
