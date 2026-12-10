package ink.myumoon.portholequest.registry;

import net.minecraftforge.eventbus.api.IEventBus;

public final class PQRegistries {
    private PQRegistries() {}

    public static void register(IEventBus modEventBus) {
        PQItems.ITEMS.register(modEventBus);
    }
}
