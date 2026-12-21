package ink.myumoon.portholequest.client.sync;

import ink.myumoon.portholequest.Config;
import ink.myumoon.portholequest.PortholeQuest;
import ink.myumoon.portholequest.client.screen.PortholeQuestScreen;
import ink.myumoon.portholequest.client.ui.JournalSounds;
import ink.myumoon.portholequest.client.session.GuiSessionCache;
import ink.myumoon.portholequest.ftbq.FtbqBridge;
import ink.myumoon.portholequest.model.QuestLogReadResult;
import ink.myumoon.portholequest.model.QuestLogSnapshot;
import ink.myumoon.portholequest.ftbq.FtbqActionDispatcher;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Coordinates authoritative FTBQ snapshot refresh and Screen replacement. */
public final class QuestLogRefreshCoordinator {
    private static final int REFRESH_INTERVAL_TICKS = 20;
    private static final int PENDING_REFRESH_INTERVAL_TICKS = 5;

    private final FtbqBridge bridge;
    private final FlowchartLayouts layouts;
    private final GuiSessionCache session = new GuiSessionCache();
    private final PendingQuestActions pendingActions = new PendingQuestActions();
    private final FtbqActionDispatcher actionDispatcher = new FtbqActionDispatcher();
    private int refreshTicks;
    private long awaitingFileGeneration = -1;
    private boolean ftbqStateDirty;

    public QuestLogRefreshCoordinator(FtbqBridge bridge) {
        this.bridge = bridge;
        this.layouts = new FlowchartLayouts(bridge);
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
        clearPendingActions();
        unavailable(state, source);
    }

    public PortholeQuestScreen createScreen(QuestLogSnapshot snapshot, GuiSessionCache.ListState state) {
        settlePending();
        var screen = new PortholeQuestScreen(snapshot, state, this::saveSession,
                this::dispatch,
                this::resumeAfterLink, bridge::readPage, bridge::readGraph, layouts);
        screen.setPendingActions(pendingActions.actions());
        return screen;
    }

    public void onClientTick(Minecraft minecraft) {
        var active = minecraft.screen instanceof PortholeQuestScreen open ? open : null;
        layouts.tick(active != null, active == null ? 0 : active.browsingChapter());
        if (minecraft.level == null || minecraft.player == null || minecraft.getConnection() == null) {
            reset(minecraft);
            return;
        }
        if (isAwaitingTeamData()) {
            ftbqStateDirty = false;
            pollForReplacementData(minecraft);
            return;
        }
        boolean waiting = !pendingActions.actions().isEmpty();
        PortholeQuestScreen screen = minecraft.screen instanceof PortholeQuestScreen journal ? journal : null;
        if (screen == null && !waiting) {
            ftbqStateDirty = false;
            refreshTicks = 0;
            return;
        }

        boolean immediate = ftbqStateDirty || pendingActions.hasExpired(System.nanoTime())
                || (screen != null && !bridge.hasCurrentContext(screen.snapshot()));
        int refreshInterval = waiting ? PENDING_REFRESH_INTERVAL_TICKS : REFRESH_INTERVAL_TICKS;
        refreshTicks = Math.min(refreshInterval, refreshTicks + 1);
        if (!immediate && refreshTicks < refreshInterval) return;
        if (screen != null && !(immediate ? screen.beginImmediateSnapshotRefresh() : screen.beginSnapshotRefresh())) return;
        ftbqStateDirty = false;
        refreshTicks = 0;
        refresh(minecraft, screen);
    }

    public void onFtbqClientStateChanged() {
        ftbqStateDirty = true;
    }

    private void refresh(Minecraft minecraft, PortholeQuestScreen screen) {
        try {
            if (screen == null) {
                settlePending();
                return;
            }
            QuestLogReadResult result = bridge.capture();
            if (result.snapshot().isEmpty()) {
                clearPendingActions();
                if (screen != null) handleUnavailable(minecraft, screen, result.state());
                return;
            }
            QuestLogSnapshot snapshot = result.snapshot().orElseThrow();
            replaceOrUpdate(minecraft, screen, snapshot);
        } catch (RuntimeException exception) {
            clearPendingActions();
            fail(minecraft, screen, exception);
        } finally {
            if (screen != null) screen.finishSnapshotRefresh();
        }
    }

    private void dispatch(QuestAction action) {
        if (Minecraft.getInstance().screen instanceof PortholeQuestScreen screen) dispatch(screen, action);
    }

    public void dispatch(PortholeQuestScreen screen, QuestAction action) {
        if (screen == null || Minecraft.getInstance().screen != screen) return;
        if (!bridge.hasCurrentContext(screen.snapshot())) {
            clearPendingActions();
            screen.setPendingActions(pendingActions.actions());
            ftbqStateDirty = true;
            return;
        }
        if (!pendingActions.begin(action, screen.snapshot().fileGeneration(), screen.snapshot().teamId(),
                bridge.readAction(action), System.nanoTime())) return;
        refreshTicks = Math.min(refreshTicks, PENDING_REFRESH_INTERVAL_TICKS - 1);
        try {
            actionDispatcher.send(action);
            screen.setPendingActions(pendingActions.actions());
            JournalSounds.click();
        } catch (RuntimeException exception) {
            pendingActions.remove(action);
            screen.setPendingActions(pendingActions.actions());
            PortholeQuest.LOGGER.error("[PortholeQuest R4] Action send failed action={}", action, exception);
            feedback("message.portholequest.action_failed");
        }
    }

    private void settlePending() {
        long now = System.nanoTime();
        boolean unconfirmed = false;
        boolean failed = false;
        for (QuestAction action : pendingActions.actions()) {
            var result = pendingActions.confirmation(action, bridge.fileGeneration(), bridge.currentTeam(), bridge.readAction(action));
            if (result == PendingQuestActions.Confirmation.WAITING && !pendingActions.isExpired(action, now)) continue;
            pendingActions.remove(action);
            unconfirmed |= result == PendingQuestActions.Confirmation.UNCONFIRMED;
            failed |= result == PendingQuestActions.Confirmation.WAITING;
        }
        if (unconfirmed) feedback("message.portholequest.action_unconfirmed");
        else if (failed) feedback("message.portholequest.action_failed");
    }

    public void onLogout(Minecraft minecraft) {
        layouts.reset();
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
            settlePending();
            screen.updateSnapshot(snapshot);
            screen.setPendingActions(pendingActions.actions());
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

    private void clearPendingActions() {
        if (pendingActions.actions().isEmpty()) return;
        pendingActions.clear();
        feedback("message.portholequest.action_unconfirmed");
    }

    private void reset(Minecraft minecraft) {
        bridge.reset();
        refreshTicks = 0;
        awaitingFileGeneration = -1;
        ftbqStateDirty = false;
        pendingActions.clear();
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
