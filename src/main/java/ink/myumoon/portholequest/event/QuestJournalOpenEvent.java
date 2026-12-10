package ink.myumoon.portholequest.event;

import net.minecraft.world.entity.player.Player;
import net.minecraftforge.eventbus.api.Event;

/** Posted on the logical client when a player uses the quest journal. */
public final class QuestJournalOpenEvent extends Event {
    private final Player player;

    public QuestJournalOpenEvent(Player player) {
        this.player = player;
    }

    public Player player() {
        return player;
    }
}
