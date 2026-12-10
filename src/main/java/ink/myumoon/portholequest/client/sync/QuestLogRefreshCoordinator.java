package ink.myumoon.portholequest.client.sync;

import ink.myumoon.portholequest.Config;
import ink.myumoon.portholequest.PortholeQuest;
import ink.myumoon.portholequest.client.screen.PortholeQuestScreen;
import ink.myumoon.portholequest.client.ui.JournalSounds;
import ink.myumoon.portholequest.client.session.GuiSessionCache;
import ink.myumoon.portholequest.ftbq.FtbqBridge;
import ink.myumoon.portholequest.model.QuestLogReadResult;
import ink.myumoon.portholequest.model.QuestLogSnapshot;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Coordinates authoritative FTBQ snapshot refresh and Screen replacement. */
public final class QuestLogRefreshCoordinator {
    private static final int REFRESH_INTERVAL_TICKS = 20;

    private final FtbqBridge bridge;
    private final GuiSessionCache session = new GuiSessionCache();
    private int refreshTicks;
    private long awaitingFileGeneration = -1;

    public QuestLogRefreshCoordinator(FtbqBridge bridge) {
        this.bridge = bridge;
    }

    public boolean isAwaitingTeamData() {
        return awaitingFileGeneration >= 0;
    }

    public GuiSessionCache.ListState restoreSession() {
        return session.restore(Config.DEFAULT_LIST_FILTER.get(), Config.DEFAULT_CHAPTER_EXPANDED.get());
    }

    public void saveSession(GuiSessionCache.ListState state) {
        session.save(state);
    }

    public void reportUnavailable(QuestLogReadResult.State state, String source) {
        unavailable(state, source);
    }

    public PortholeQuestScreen createScreen(QuestLogSnapshot snapshot, GuiSessionCache.ListState state) {
        return new PortholeQuestScreen(snapshot, state, this::saveSession, this::resumeAfterLink);
    }

    public void onClientTick(Minecraft minecraft) {
        if (minecraft.level == null || minecraft.player == null || minecraft.getConnection() == null) {
            reset(minecraft);
            return;
        }
        if (isAwaitingTeamData()) {
            pollForReplacementData(minecraft);
            return;
        }
        if (!(minecraft.screen instanceof PortholeQuestScreen screen)) {
            refreshTicks = 0;
            return;
        }
        if (!bridge.hasCurrentContext(screen.snapshot())) {
            refresh(minecraft, screen);
            return;
        }
        refreshTicks = Math.min(REFRESH_INTERVAL_TICKS, refreshTicks + 1);
        if (refreshTicks < REFRESH_INTERVAL_TICKS || !screen.beginSnapshotRefresh()) return;
        refreshTicks = 0;
        refresh(minecraft, screen);
    }

    private void refresh(Minecraft minecraft, PortholeQuestScreen screen) {
        try {
            QuestLogReadResult result = bridge.capture();
            if (result.snapshot().isEmpty()) handleUnavailable(minecraft, screen, result.state());
            else replaceOrUpdate(minecraft, screen, result.snapshot().orElseThrow());
        } catch (RuntimeException exception) {
            fail(minecraft, screen, exception);
        } finally {
            screen.finishSnapshotRefresh();
        }
    }

    public void onLogout(Minecraft minecraft) {
        reset(minecraft);
    }

    private void handleUnavailable(Minecraft minecraft, PortholeQuestScreen screen,
                                   QuestLogReadResult.State state) {
        if (state == QuestLogReadResult.State.LOADING_TEAM) {
            awaitingFileGeneration = bridge.fileGeneration();
            session.save(screen.captureListState());
            minecraft.setScreen(null);
            PortholeQuest.LOGGER.info("[PortholeQuest R4] Waiting for authoritative team data fileGeneration={}",
                    awaitingFileGeneration);
            return;
        }
        minecraft.setScreen(null);
        unavailable(state, "refresh");
    }

    private void pollForReplacementData(Minecraft minecraft) {
        if (minecraft.screen != null) return;
        refreshTicks = Math.min(REFRESH_INTERVAL_TICKS, refreshTicks + 1);
        if (refreshTicks < REFRESH_INTERVAL_TICKS) return;
        refreshTicks = 0;
        try {
            QuestLogReadResult result = bridge.capture();
            if (result.snapshot().isEmpty()) {
                if (result.state() == QuestLogReadResult.State.LOADING_TEAM) return;
                awaitingFileGeneration = -1;
                if (result.state() != QuestLogReadResult.State.NO_WORLD) unavailable(result.state(), "replacement");
                return;
            }
            QuestLogSnapshot snapshot = result.snapshot().orElseThrow();
            if (snapshot.fileGeneration() < awaitingFileGeneration) return;
            awaitingFileGeneration = -1;
            minecraft.setScreen(createScreen(snapshot, restoreSession()));
            PortholeQuest.LOGGER.info("[PortholeQuest R4] Rebuilt Screen after synchronization fileGeneration={} team={}",
                    snapshot.fileGeneration(), snapshot.teamId());
        } catch (RuntimeException exception) {
            awaitingFileGeneration = -1;
            fail(minecraft, null, exception);
        }
    }

    private void replaceOrUpdate(Minecraft minecraft, PortholeQuestScreen screen, QuestLogSnapshot snapshot) {
        if (!screen.hasFileGeneration(snapshot.fileGeneration())) {
            GuiSessionCache.ListState state = screen.captureListState();
            session.save(state);
            minecraft.setScreen(createScreen(snapshot, state));
            PortholeQuest.LOGGER.info("[PortholeQuest R4] Rebuilt Screen fileGeneration={} team={}",
                    snapshot.fileGeneration(), snapshot.teamId());
        } else {
            screen.updateSnapshot(snapshot);
        }
    }

    private void resumeAfterLink(PortholeQuestScreen.LinkReturn saved) {
        Minecraft minecraft = Minecraft.getInstance();
        try {
            if (minecraft.getConnection() != saved.connection()) {
                minecraft.setScreen(null);
                return;
            }
            QuestLogReadResult result = bridge.capture();
            if (result.snapshot().isEmpty()) {
                minecraft.setScreen(null);
                reportUnavailable(result.state(), "link");
                return;
            }
            QuestLogSnapshot snapshot = result.snapshot().orElseThrow();
            PortholeQuestScreen screen = createScreen(snapshot, saved.list());
            if (snapshot.fileGeneration() == saved.fileGeneration() && snapshot.teamId().equals(saved.teamId())) {
                screen.restoreLinkReturn(saved);
            }
            minecraft.setScreen(screen);
        } catch (RuntimeException exception) {
            minecraft.setScreen(null);
            fail(minecraft, null, exception);
        }
    }

    private void reset(Minecraft minecraft) {
        bridge.reset();
        refreshTicks = 0;
        awaitingFileGeneration = -1;
        if (minecraft.screen instanceof PortholeQuestScreen) minecraft.setScreen(null);
        session.clear();
    }

    private static void feedback(String key) {
        var player = Minecraft.getInstance().player;
        if (player != null) {
            player.displayClientMessage(Component.translatable(key), true);
            if (Minecraft.getInstance().screen instanceof PortholeQuestScreen) JournalSounds.error();
        }
    }

    private static void unavailable(QuestLogReadResult.State state, String source) {
        PortholeQuest.LOGGER.info("[PortholeQuest R4] Unavailable source={} state={}", source, state);
        if (state == QuestLogReadResult.State.NO_WORLD) return;
        String key = switch (state) {
            case MISSING_QUESTS -> "message.portholequest.missing_quests";
            case LOADING_TEAM -> "message.portholequest.loading_team";
            case LOCKED -> "message.portholequest.locked";
            default -> throw new IllegalArgumentException("Unexpected unavailable state: " + state);
        };
        var player = Minecraft.getInstance().player;
        if (player != null) {
            player.displayClientMessage(Component.translatable(key), true);
            if (source.equals("item") || source.equals("key")) JournalSounds.error();
        }
    }

    private static void fail(Minecraft minecraft, PortholeQuestScreen screen, RuntimeException exception) {
        PortholeQuest.LOGGER.error("[PortholeQuest R4] Snapshot refresh failed", exception);
        if (screen != null && minecraft.screen == screen) minecraft.setScreen(null);
        var player = minecraft.player;
        if (player != null) player.displayClientMessage(Component.translatable("message.portholequest.open_failed"), true);
    }
}
