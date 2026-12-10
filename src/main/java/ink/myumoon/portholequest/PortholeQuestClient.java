package ink.myumoon.portholequest;

import com.sighs.apricityui.resource.Font;
import ink.myumoon.portholequest.client.sync.QuestLogController;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

@Mod.EventBusSubscriber(modid = PortholeQuest.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class PortholeQuestClient {
    private static final QuestLogController JOURNAL = new QuestLogController();

    private PortholeQuestClient() {}

    @SubscribeEvent
    public static void registerKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(QuestLogController.OPEN);
    }

    @SubscribeEvent
    public static void setupClient(FMLClientSetupEvent event) {
        MinecraftForge.EVENT_BUS.addListener(JOURNAL::onClientTick);
        MinecraftForge.EVENT_BUS.addListener(JOURNAL::onJournalUse);
        MinecraftForge.EVENT_BUS.addListener(JOURNAL::onLogout);
    }

    @SubscribeEvent
    public static void registerReloadListeners(RegisterClientReloadListenersEvent event) {
        ResourceManagerReloadListener fonts = resources -> Font.prepareReload();
        event.registerReloadListener(fonts);
    }
}
