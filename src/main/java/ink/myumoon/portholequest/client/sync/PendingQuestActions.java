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
        return begin(action, snapshot.fileGeneration(), snapshot.teamId(), fingerprint(action, snapshot), nowNanos);
    }

    public boolean begin(QuestAction action, long generation, UUID team, QuestAction.State before, long nowNanos) {
        if (pending.containsKey(action)) return false;
        if (before == null) return false;
        pending.put(action, new Pending(nowNanos + TIMEOUT_NANOS, generation, team,
                before));
        return true;
    }

    public boolean isPending(QuestAction action) { return pending.containsKey(action); }
    public Set<QuestAction> actions() { return Set.copyOf(pending.keySet()); }

    public Confirmation confirmation(QuestAction action, QuestLogSnapshot snapshot) {
        return confirmation(action, snapshot.fileGeneration(), snapshot.teamId(), fingerprint(action, snapshot));
    }

    public Confirmation confirmation(QuestAction action, long generation, UUID team, QuestAction.State current) {
        Pending state = pending.get(action);
        if (state == null || state.fileGeneration != generation || !state.teamId.equals(team)
                || current == null || state.fingerprint.getClass() != current.getClass()) return Confirmation.UNCONFIRMED;
        boolean reached;
        if (current instanceof QuestAction.Progress progress) {
            var before = (QuestAction.Progress) state.fingerprint;
            reached = progress.value() > before.value() || progress.completed() && !before.completed();
        } else if (current instanceof QuestAction.Claimed claimed) {
            reached = claimed.value() && !current.equals(state.fingerprint);
        } else {
            reached = !current.equals(state.fingerprint);
        }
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

    private static QuestAction.State fingerprint(QuestAction action, QuestLogSnapshot snapshot) {
        return switch (action.type()) {
            case SUBMIT_TASK -> snapshot.questDetails().values().stream().flatMap(q -> q.tasks().stream())
                    .filter(task -> task.id() == action.targetId()).findFirst()
                    .map(task -> new QuestAction.Progress(task.progress(), task.completed())).orElse(null);
            case CLAIM_REWARD -> snapshot.questDetails().values().stream().flatMap(q -> q.rewards().stream())
                    .filter(reward -> reward.id() == action.targetId()).findFirst()
                    .map(reward -> new QuestAction.Claimed(reward.state() == QuestLogSnapshot.RewardState.CLAIMED)).orElse(null);
            case TOGGLE_TRACKING -> snapshot.questHeaders().containsKey(action.targetId())
                    ? new QuestAction.Pinned(snapshot.isPinned(action.targetId())) : null;
        };
    }

    private record Pending(long deadlineNanos, long fileGeneration, UUID teamId, QuestAction.State fingerprint) {}
}
