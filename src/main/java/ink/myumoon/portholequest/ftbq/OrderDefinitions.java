package ink.myumoon.portholequest.ftbq;

import dev.ftb.mods.ftbquests.quest.Chapter;
import dev.ftb.mods.ftbquests.quest.Quest;
import ink.myumoon.portholequest.model.ChapterEntryOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

public final class OrderDefinitions {
    private OrderDefinitions() {}

    public static List<Long> read(Chapter chapter, BiConsumer<Long, Quest> visitor) {
        var definitions = new ArrayList<ChapterEntryOrder.Definition>();
        BiConsumer<Long, Quest> add = (id, quest) -> {
            visitor.accept(id, quest);
            definitions.add(new ChapterEntryOrder.Definition(id, quest.id, quest.streamDependencies()
                    .filter(Quest.class::isInstance).map(q -> q.id).toList()));
        };
        for (var quest : chapter.getQuests()) if (quest.isValid()) add.accept(quest.id, quest);
        for (var link : chapter.getQuestLinks()) {
            if (link.isValid()) link.getQuest().filter(Quest::isValid).ifPresent(q -> add.accept(link.id, q));
        }
        return ChapterEntryOrder.sort(definitions).stream().map(ChapterEntryOrder.Definition::entryId).toList();
    }
}
