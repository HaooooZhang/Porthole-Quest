package ink.myumoon.portholequest.registry;

import ink.myumoon.portholequest.PortholeQuest;
import ink.myumoon.portholequest.item.QuestJournalItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class PQItems {
    static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, PortholeQuest.MODID);

    public static final RegistryObject<QuestJournalItem> QUEST_JOURNAL = ITEMS.register("quest_journal",
            () -> new QuestJournalItem(new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON)));

    private PQItems() {}
}
