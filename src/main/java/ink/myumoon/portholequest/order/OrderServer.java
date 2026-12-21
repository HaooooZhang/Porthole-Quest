package ink.myumoon.portholequest.order;

import dev.ftb.mods.ftbquests.integration.PermissionsHelper;
import dev.ftb.mods.ftbquests.quest.ServerQuestFile;
import ink.myumoon.portholequest.PortholeQuest;
import ink.myumoon.portholequest.ftbq.OrderDefinitions;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

public final class OrderServer {
    private OrderServer() {}
    private static final String PROTOCOL = "1";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(PortholeQuest.MODID, "chapter_order"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);
    private static volatile Consumer<OrderPacket> client = packet -> {};
    private static final Map<UUID, OrderPacket.Receiver> receivers = new HashMap<>();
    private static Map<Long, List<Long>> orders = Map.of();
    private static OrderStore store;
    private static long revision;
    private static boolean writable;

    public static void register() {
        CHANNEL.registerMessage(0, OrderPacket.class, OrderPacket::write, OrderPacket::read,
                (packet, supplier) -> {
                    var context = supplier.get();
                    context.enqueueWork(() -> {
                        if (context.getDirection() == NetworkDirection.PLAY_TO_SERVER) {
                            ServerPlayer player = context.getSender();
                            if (player != null) receive(player, packet);
                        } else if (context.getDirection() == NetworkDirection.PLAY_TO_CLIENT) {
                            client.accept(packet);
                        }
                    });
                    context.setPacketHandled(true);
                });
    }

    public static void setClientHandler(Consumer<OrderPacket> handler) {
        client = handler;
    }

    public static void sendToServer(OrderPacket packet) {
        CHANNEL.sendToServer(packet);
    }

    private static void sendToPlayer(ServerPlayer player, OrderPacket packet) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }

    public static void start(ServerAboutToStartEvent event) {
        receivers.clear();
        revision = 0;
        orders = Map.of();
        writable = false;
        var path = FMLPaths.CONFIGDIR.get().resolve("portholequest/quest_order.json");
        store = new OrderStore(path);
        try {
            var loaded = store.load();
            verifySize(loaded);
            orders = loaded;
            writable = true;
        } catch (Exception e) {
            PortholeQuest.LOGGER.error("Cannot read {}, disabling order writes", path, e);
        }
    }

    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sync(player, 0, "sync");
    }

    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        receivers.remove(event.getEntity().getUUID());
    }

    private static Map<Long, OrderPacket.Change> snapshot(Map<Long, List<Long>> values) {
        var changes = new HashMap<Long, OrderPacket.Change>();
        values.forEach((id, ids) -> changes.put(id, new OrderPacket.Change(0, ids)));
        return changes;
    }

    private static void verifySize(Map<Long, List<Long>> values) {
        if (values.size() > 16384) throw new IllegalArgumentException("Too many chapters");
        OrderPacket.encode(snapshot(values));
    }

    private static void sync(ServerPlayer player, long request, String status) {
        OrderPacket.send(revision, request, status, snapshot(orders), p -> sendToPlayer(player, p));
    }

    private static void receive(ServerPlayer player, OrderPacket packet) {
        UUID id = player.getUUID();
        var file = ServerQuestFile.INSTANCE;
        String error = null;
        // Use the same permission check as FTBQ's editing-mode handler.
        boolean editor = PermissionsHelper.hasEditorPermission(player, false);
        if (!packet.status().equals("save") || file == null || !editor
                || !file.getOrCreateTeamData(player).getCanEdit(player)) error = "denied";
        else if (!writable) error = "failed";
        else if (revision != packet.revision()) error = "conflict";
        if (error != null) {
            receivers.remove(id);
            if (packet.last()) reply(player, packet, error);
            return;
        }
        try {
            var changes = receivers.computeIfAbsent(id, ignored -> new OrderPacket.Receiver()).accept(packet);
            if (changes == null) return;
            receivers.remove(id);
            if (changes.isEmpty()) throw new IllegalArgumentException();
            var next = new HashMap<>(orders);
            for (var e : changes.entrySet()) {
                var chapter = file.getChapter(e.getKey());
                if (chapter == null || !chapter.isValid()) throw new IllegalArgumentException();
                var auto = OrderDefinitions.read(chapter, (key, quest) -> {});
                var ids = e.getValue().entries();
                if (auto.hashCode() != e.getValue().fingerprint()) throw new IllegalArgumentException();
                if (ids.isEmpty()) next.remove(e.getKey());
                else {
                    if (ids.size() != auto.size() || !new HashSet<>(auto).equals(new HashSet<>(ids)))
                        throw new IllegalArgumentException();
                    next.put(e.getKey(), ids);
                }
            }
            verifySize(next);
            store.save(next);
            orders = Map.copyOf(next);
            revision++;
        } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
            receivers.remove(id);
            reply(player, packet, "conflict");
            return;
        } catch (Exception e) {
            receivers.remove(id);
            PortholeQuest.LOGGER.error("Cannot save quest order", e);
            reply(player, packet, "failed");
            return;
        }
        for (var other : player.server.getPlayerList().getPlayers())
            sync(other, other == player ? packet.request() : 0, other == player ? "saved" : "sync");
    }

    private static void reply(ServerPlayer player, OrderPacket packet, String error) {
        OrderPacket.send(revision, packet.request(), error, Map.of(), p -> sendToPlayer(player, p));
    }
}
