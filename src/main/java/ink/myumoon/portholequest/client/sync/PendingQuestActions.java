package ink.myumoon.portholequest.client.sync;

import ink.myumoon.portholequest.model.QuestLogSnapshot;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Client-only action confirmation state; snapshots remain authoritative. */
public final class PendingQuestActions {
    public static final long TIMEOUT_NANOS = 5_000_000_000L;
    public enum Confirmation { WAITING, CONFIRMED, UNCONFIRMED }

    private final Map<QuestAction, Pending> pending = new HashMap<>();

    public boolean begin(QuestAction action, QuestLogSnapshot snapshot, long nowNanos) {
        if (pending.containsKey(action)) return false;
        Object before = fingerprint(action, snapshot);
        if (before == null) return false;
        pending.put(action, new Pending(nowNanos + TIMEOUT_NANOS, snapshot.fileGeneration(), snapshot.teamId(),
                before));
        return true;
    }

    public boolean isPending(QuestAction action) { return pending.containsKey(action); }
    public Set<QuestAction> actions() { return Set.copyOf(pending.keySet()); }

    public Confirmation confirmation(QuestAction action, QuestLogSnapshot snapshot) {
        Pending state = pending.get(action);
        if (state == null || state.fileGeneration != snapshot.fileGeneration()
                || !state.teamId.equals(snapshot.teamId())) return Confirmation.UNCONFIRMED;
        Object current = fingerprint(action, snapshot);
        if (current == null) return Confirmation.UNCONFIRMED;
        boolean reached = switch (action.type()) {
            case SUBMIT_TASK -> ((TaskState) current).advancedFrom((TaskState) state.fingerprint);
            case CLAIM_REWARD -> current == QuestLogSnapshot.RewardState.CLAIMED
                    && state.fingerprint != QuestLogSnapshot.RewardState.CLAIMED;
            case TOGGLE_TRACKING -> !current.equals(state.fingerprint);
        };
        return reached ? Confirmation.CONFIRMED : Confirmation.WAITING;
    }

    public boolean remove(QuestAction action) { return pending.remove(action) != null; }
    public boolean isExpired(QuestAction action, long nowNanos) {
        Pending state = pending.get(action);
        return state != null && nowNanos >= state.deadlineNanos;
    }

    public boolean hasExpired(long nowNanos) {
        return pending.values().stream().anyMatch(state -> nowNanos >= state.deadlineNanos);
    }

    public void clear() { pending.clear(); }

    private static Object fingerprint(QuestAction action, QuestLogSnapshot snapshot) {
        return switch (action.type()) {
            case SUBMIT_TASK -> snapshot.questDetails().values().stream().flatMap(q -> q.tasks().stream())
                    .filter(task -> task.id() == action.targetId()).findFirst()
                    .map(task -> new TaskState(task.progress(), task.completed())).orElse(null);
            case CLAIM_REWARD -> snapshot.questDetails().values().stream().flatMap(q -> q.rewards().stream())
                    .filter(reward -> reward.id() == action.targetId()).findFirst()
                    .map(QuestLogSnapshot.RewardDetail::state).orElse(null);
            case TOGGLE_TRACKING -> snapshot.graphQuests().stream()
                    .filter(quest -> quest.questId() == action.targetId()).findFirst()
                    .map(QuestLogSnapshot.GraphQuest::pinned).orElse(null);
        };
    }

    private record Pending(long deadlineNanos, long fileGeneration, UUID teamId, Object fingerprint) {}

    private record TaskState(long progress, boolean completed) {
        boolean advancedFrom(TaskState before) {
            return progress > before.progress || (completed && !before.completed);
        }
    }
}
