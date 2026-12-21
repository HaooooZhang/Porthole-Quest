package ink.myumoon.portholequest.client.sync;

import dev.ftb.mods.ftbquests.client.ClientQuestFile;
import ink.myumoon.portholequest.client.screen.QuestOrderScreen;
import ink.myumoon.portholequest.order.OrderPacket;
import java.util.*;
import net.minecraft.client.Minecraft;

public final class ClientOrders {
    private ClientOrders() {}
    private static OrderPacket.Receiver receiver = new OrderPacket.Receiver();
    private static Map<Long, List<Long>> orders = Map.of();
    private static long revision = -1;

    public static boolean canEdit() {
        return revision >= 0 && ClientQuestFile.exists() && ClientQuestFile.INSTANCE.canEdit();
    }

    public static long revision() { return revision; }
    public static List<Long> get(long chapter) { return orders.get(chapter); }

    public static void receive(OrderPacket packet) {
        var snapshot = receiver.accept(packet);
        if (snapshot == null) return;
        if (packet.status().equals("sync") || packet.status().equals("saved")) {
            var next = new HashMap<Long, List<Long>>();
            snapshot.forEach((key, value) -> next.put(key, value.entries()));
            orders = Map.copyOf(next);
            revision = packet.revision();
            QuestLogController.onFtbqClientStateChanged();
        }
        if (Minecraft.getInstance().screen instanceof QuestOrderScreen editor) editor.receive(packet);
    }

    static void clear() {
        revision = -1;
        orders = Map.of();
        receiver = new OrderPacket.Receiver();
    }
}
