package ink.myumoon.portholequest;

import com.mojang.logging.LogUtils;
import ink.myumoon.portholequest.registry.PQItems;
import ink.myumoon.portholequest.registry.PQRegistries;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

@Mod(PortholeQuest.MODID)
public final class PortholeQuest {
    public static final String MODID = "portholequest";
    public static final Logger LOGGER = LogUtils.getLogger();

    public PortholeQuest(FMLJavaModLoadingContext context) {
        IEventBus modEventBus = context.getModEventBus();
        context.registerConfig(net.minecraftforge.fml.config.ModConfig.Type.CLIENT, Config.SPEC);
        PQRegistries.register(modEventBus);
        modEventBus.addListener(PortholeQuest::buildCreativeTabContents);
    }

    private static void buildCreativeTabContents(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(PQItems.QUEST_JOURNAL);
        }
    }
}
