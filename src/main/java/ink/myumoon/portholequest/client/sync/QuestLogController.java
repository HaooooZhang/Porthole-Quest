package ink.myumoon.portholequest.client.sync;

import com.mojang.blaze3d.platform.InputConstants;
import ink.myumoon.portholequest.PortholeQuest;
import ink.myumoon.portholequest.client.screen.PortholeQuestScreen;
import ink.myumoon.portholequest.client.session.GuiSessionCache;
import ink.myumoon.portholequest.client.ui.JournalSounds;
import ink.myumoon.portholequest.event.QuestJournalOpenEvent;
import ink.myumoon.portholequest.ftbq.FtbqBridge;
import ink.myumoon.portholequest.model.ListFilter;
import ink.myumoon.portholequest.model.QuestLogReadResult;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import org.lwjgl.glfw.GLFW;

import java.util.UUID;

/** Opens the journal only for the current connection's registered and unlocked FTBQ team. */
public final class QuestLogController {
    public static final KeyMapping OPEN = new KeyMapping("key.portholequest.open", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, "key.categories.portholequest");

    private final FtbqBridge bridge = new FtbqBridge();
    private final GuiSessionCache session = new GuiSessionCache();
    private long sessionGeneration = -1;
    private UUID sessionTeam;

    public void onJournalUse(QuestJournalOpenEvent event) {
        if (event.player() == Minecraft.getInstance().player) open("item");
    }

    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        while (OPEN.consumeClick()) open("key");
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof PortholeQuestScreen screen && !screen.hasCurrentContext(bridge)) {
            minecraft.setScreen(null);
            session.clear();
        }
    }

    public void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof PortholeQuestScreen) minecraft.setScreen(null);
        bridge.reset();
        session.clear();
    }

    private void open(String source) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen != null) return;
        PortholeQuestScreen screen = null;
        try {
            var result = bridge.capture();
            if (result.state() != QuestLogReadResult.State.READY) {
                reportUnavailable(minecraft, result.state(), source);
                return;
            }
            var snapshot = result.snapshot().orElseThrow();
            if (sessionGeneration != snapshot.fileGeneration() || !snapshot.teamId().equals(sessionTeam)) {
                session.clear();
                sessionGeneration = snapshot.fileGeneration();
                sessionTeam = snapshot.teamId();
            }
            screen = new PortholeQuestScreen(snapshot, session.restore(ListFilter.ALL, true), session::save);
            minecraft.setScreen(screen);
            PortholeQuest.LOGGER.info("[PortholeQuest] Open source={} fileGeneration={} team={} chapters={} entries={}",
                    source, snapshot.fileGeneration(), snapshot.teamId(), snapshot.chapterCount(), snapshot.entryCount());
        } catch (RuntimeException exception) {
            PortholeQuest.LOGGER.error("[PortholeQuest] Journal open failed", exception);
            if (screen != null && minecraft.screen == screen) minecraft.setScreen(null);
            feedback(minecraft, "message.portholequest.open_failed");
        }
    }

    private static void reportUnavailable(Minecraft minecraft, QuestLogReadResult.State state, String source) {
        PortholeQuest.LOGGER.info("[PortholeQuest] Unavailable source={} state={}", source, state);
        switch (state) {
            case MISSING_QUESTS -> feedback(minecraft, "message.portholequest.missing_quests");
            case LOADING_TEAM -> feedback(minecraft, "message.portholequest.loading_team");
            case LOCKED -> feedback(minecraft, "message.portholequest.locked");
            case NO_WORLD -> { }
            case READY -> throw new IllegalArgumentException("Expected unavailable quests");
        }
    }

    private static void feedback(Minecraft minecraft, String key) {
        if (minecraft.player == null) return;
        minecraft.player.displayClientMessage(Component.translatable(key), true);
        JournalSounds.error();
    }
}
