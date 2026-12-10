package ink.myumoon.portholequest.ftbq;

import dev.ftb.mods.ftbquests.net.ClaimRewardMessage;
import dev.ftb.mods.ftbquests.net.SubmitTaskMessage;
import dev.ftb.mods.ftbquests.net.TogglePinnedMessage;
import ink.myumoon.portholequest.client.sync.QuestAction;

/** Sends player intent through FTBQ's own client messages. */
public final class FtbqActionDispatcher {
    public void send(QuestAction action) {
        switch (action.type()) {
            case SUBMIT_TASK -> new SubmitTaskMessage(action.targetId()).sendToServer();
            case CLAIM_REWARD -> new ClaimRewardMessage(action.targetId(), true).sendToServer();
            case TOGGLE_TRACKING -> new TogglePinnedMessage(action.targetId()).sendToServer();
        }
    }
}
