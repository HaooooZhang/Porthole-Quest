package ink.myumoon.portholequest;

import com.sighs.apricityui.resource.Font;
import ink.myumoon.portholequest.client.sync.QuestLogController;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import ink.myumoon.portholequest.client.input.PortholeKeyMappings;
import ink.myumoon.portholequest.client.screen.JournalConfigScreen;
import ink.myumoon.portholequest.client.screen.PortholeQuestScreen;
import ink.myumoon.portholequest.client.ui.PinnedQuestHud;
import ink.myumoon.portholequest.ftbq.FtbqBridge;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

@Mod.EventBusSubscriber(modid = PortholeQuest.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class PortholeQuestClient {
    private static final QuestLogController JOURNAL = new QuestLogController(new FtbqBridge());

    private PortholeQuestClient() {}

    @SubscribeEvent
    public static void registerKeyMappings(RegisterKeyMappingsEvent event) {
        PortholeKeyMappings.register(event);
    }

    @SubscribeEvent
    public static void setupClient(FMLClientSetupEvent event) {
        ModLoadingContext.get().registerExtensionPoint(ConfigScreenHandler.ConfigScreenFactory.class,
                () -> new ConfigScreenHandler.ConfigScreenFactory(JournalConfigScreen::new));
        ink.myumoon.portholequest.order.OrderServer.setClientHandler(
                ink.myumoon.portholequest.client.sync.ClientOrders::receive);
        MinecraftForge.EVENT_BUS.addListener(JOURNAL::registerCommands);
        MinecraftForge.EVENT_BUS.addListener(JOURNAL::onClientTick);
        MinecraftForge.EVENT_BUS.addListener(PinnedQuestHud::onClientTick);
        MinecraftForge.EVENT_BUS.addListener(JOURNAL::onJournalUse);
        MinecraftForge.EVENT_BUS.addListener(JOURNAL::onLogout);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH,
                PortholeQuestScreen::onDialogKeyPressed);
    }

    @SubscribeEvent
    public static void registerReloadListeners(RegisterClientReloadListenersEvent event) {
        ResourceManagerReloadListener fonts = resources -> Font.prepareReload();
        event.registerReloadListener(fonts);
    }
}
