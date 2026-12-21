package ink.myumoon.portholequest.client.sync;

import ink.myumoon.portholequest.model.QuestLogSnapshot;
import ink.myumoon.portholequest.model.QuestLogSnapshot.RewardState;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static ink.myumoon.portholequest.client.sync.PendingQuestActions.Confirmation.CONFIRMED;
import static ink.myumoon.portholequest.client.sync.PendingQuestActions.Confirmation.UNCONFIRMED;
import static ink.myumoon.portholequest.client.sync.PendingQuestActions.Confirmation.WAITING;

public final class PendingQuestActionsCheck {
    public static void main(String[] args) {
        PendingQuestActions pending = new PendingQuestActions();
        QuestAction first = new QuestAction(QuestAction.Type.SUBMIT_TASK, 11);
        QuestAction second = new QuestAction(QuestAction.Type.SUBMIT_TASK, 12);
        UUID team = UUID.randomUUID();
        QuestLogSnapshot before = snapshot(1, team, 3, false, RewardState.CAN_CLAIM);
        require(pending.begin(first, before, 100), "first target starts");
        require(!pending.begin(first, before, 200), "same target is deduplicated");
        require(pending.begin(second, before, 200), "different target runs concurrently");
        require(pending.confirmation(first, before) == WAITING, "unchanged progress keeps waiting");
        require(pending.confirmation(first, snapshot(1, team, 4, false, RewardState.CAN_CLAIM)) == CONFIRMED,
                "higher progress confirms");
        require(pending.confirmation(first, snapshot(1, team, 3, true, RewardState.CAN_CLAIM)) == CONFIRMED,
                "completion confirms even if progress does not change");
        require(pending.confirmation(first, snapshot(1, team, 2, false, RewardState.CAN_CLAIM)) == WAITING,
                "a progress reset does not confirm submission");
        require(pending.confirmation(first, snapshot(2, team, 4, true, RewardState.CAN_CLAIM)) == UNCONFIRMED,
                "progress in another file does not confirm even with the same IDs");
        require(pending.confirmation(first, snapshot(1, UUID.randomUUID(), 4, true, RewardState.CAN_CLAIM)) == UNCONFIRMED,
                "progress from another team does not confirm even with the same IDs");
        QuestLogSnapshot missing = new QuestLogSnapshot(1, team, false, List.of());
        require(pending.confirmation(first, missing) == UNCONFIRMED, "disappearing target is unconfirmed");
        require(!pending.begin(new QuestAction(QuestAction.Type.SUBMIT_TASK, 99), before, 200),
                "missing action target cannot enter pending");
        require(!pending.isExpired(first, 100 + PendingQuestActions.TIMEOUT_NANOS - 1), "waits until deadline");
        require(pending.isExpired(first, 100 + PendingQuestActions.TIMEOUT_NANOS), "expires at deadline");
        require(pending.hasExpired(100 + PendingQuestActions.TIMEOUT_NANOS), "deadline schedules a refresh");
        pending.remove(first);
        require(pending.begin(first, before, 300), "expired action can be retried");

        QuestAction claim = new QuestAction(QuestAction.Type.CLAIM_REWARD, 13);
        require(pending.begin(claim, before, 300), "reward claim starts");
        require(pending.confirmation(claim, snapshot(1, team, 3, false, RewardState.CANT_CLAIM)) == WAITING,
                "a blocked reward is not a claimed reward");
        require(pending.confirmation(claim, snapshot(1, team, 3, false, RewardState.CLAIMED)) == CONFIRMED,
                "only claimed status confirms the claim");
        var pin = new QuestAction(QuestAction.Type.TOGGLE_TRACKING, 21);
        require(pending.begin(pin, 1, team, new QuestAction.Pinned(false), 400), "pin without graph");
        require(pending.confirmation(pin, 1, team, new QuestAction.Pinned(false)) == WAITING, "unchanged pin");
        require(pending.confirmation(pin, 1, team, new QuestAction.Pinned(true)) == CONFIRMED, "pin confirmed");
        require(pending.confirmation(pin, 1, team, null) == UNCONFIRMED, "missing pin target");
        require(pending.confirmation(first, 1, team, new QuestAction.Progress(5, false)) == CONFIRMED,
                "progress after closing detail");
        System.out.println("Pending quest action checks PASS: context, missing targets, progress, claims, deadlines, retries");
    }

    private static QuestLogSnapshot snapshot(long fileGeneration, UUID team, long progress, boolean completed,
                                             RewardState rewardState) {
        var task = new QuestLogSnapshot.TaskDetail(11, "ftbquests:checkmark", "Checkmark", "Task", "{}",
                progress, 10, completed, false, false, false, false,
                QuestLogSnapshot.TaskAction.SUBMIT, true);
        var secondTask = new QuestLogSnapshot.TaskDetail(12, "ftbquests:checkmark", "Checkmark", "Other task", "{}",
                0, 1, false, false, false, false, false, QuestLogSnapshot.TaskAction.SUBMIT, true);
        var reward = new QuestLogSnapshot.RewardDetail(13, "ftbquests:item", "Item", "Reward", "{}",
                rewardState, "", "");
        var detail = new QuestLogSnapshot.QuestDetail(List.of(), false, false, false,
                List.of(task, secondTask), List.of(reward));
        return new QuestLogSnapshot(fileGeneration, team, false,
                List.of(), Map.of(), Map.of(), Map.of(21L, detail));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
