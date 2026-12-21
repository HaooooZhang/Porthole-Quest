package ink.myumoon.portholequest;

import ink.myumoon.portholequest.client.sync.ClientOrders;
import ink.myumoon.portholequest.order.OrderServer;
import com.sighs.apricityui.resource.Font;
import ink.myumoon.portholequest.client.input.PortholeKeyMappings;
import ink.myumoon.portholequest.client.screen.PortholeQuestScreen;
import ink.myumoon.portholequest.client.sync.QuestLogController;
import ink.myumoon.portholequest.client.ui.PinnedQuestHud;
import ink.myumoon.portholequest.ftbq.FtbqBridge;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = PortholeQuest.MODID, dist = Dist.CLIENT)
public final class PortholeQuestClient {
    public PortholeQuestClient(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.CLIENT, Config.SPEC);
        modContainer.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
        modEventBus.addListener(PortholeKeyMappings::register);
        modEventBus.addListener(PortholeQuestClient::registerClientReloadListeners);
        OrderServer.client = ClientOrders::receive;
        var controller = new QuestLogController(new FtbqBridge());
        NeoForge.EVENT_BUS.addListener(controller::registerCommands);
        NeoForge.EVENT_BUS.addListener(controller::onClientTick);
        NeoForge.EVENT_BUS.addListener(PinnedQuestHud::onClientTick);
        NeoForge.EVENT_BUS.addListener(controller::onJournalUse);
        NeoForge.EVENT_BUS.addListener(controller::onLogout);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, PortholeQuestScreen::onDialogKeyPressed);
    }

    private static void registerClientReloadListeners(RegisterClientReloadListenersEvent event) {
        ResourceManagerReloadListener fonts = resources -> Font.prepareReload();
        event.registerReloadListener(fonts);
    }
}
