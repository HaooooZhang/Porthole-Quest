package ink.myumoon.portholequest.order;

import java.util.*;
import java.util.function.Consumer;
import net.minecraft.network.FriendlyByteBuf;

/** A complete snapshot or atomic set of edits, split below the serverbound packet limit. */
public record OrderPacket(long revision, long request, String status, int index, boolean last,
                          byte[] bytes) {
    private static final int CHUNK = 24000;
    private static final int LIMIT = 2 * 1024 * 1024;
    static void write(OrderPacket packet, FriendlyByteBuf buffer) {
        buffer.writeLong(packet.revision);
        buffer.writeLong(packet.request);
        buffer.writeUtf(packet.status, 32);
        buffer.writeVarInt(packet.index);
        buffer.writeBoolean(packet.last);
        buffer.writeByteArray(packet.bytes);
    }

    static OrderPacket read(FriendlyByteBuf buffer) {
        return new OrderPacket(buffer.readLong(), buffer.readLong(), buffer.readUtf(32),
                buffer.readVarInt(), buffer.readBoolean(), buffer.readByteArray(CHUNK));
    }

    public record Change(int fingerprint, List<Long> entries) {}

    static byte[] encode(Map<Long, Change> changes) {
        var b = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            for (var e : changes.entrySet()) {
                b.writeLong(e.getKey());
                b.writeInt(e.getValue().fingerprint);
                b.writeCollection(e.getValue().entries, (buf, id) -> buf.writeLong(id));
                if (b.readableBytes() > LIMIT) throw new IllegalArgumentException("Order data too large");
            }
            var data = new byte[b.readableBytes()];
            b.readBytes(data);
            return data;
        } finally {
            b.release();
        }
    }

    public static void send(long revision, long request, String status, Map<Long, Change> changes,
                            Consumer<OrderPacket> send) {
        byte[] data = encode(changes);
        for (int offset = 0; ; offset += CHUNK) {
            int end = Math.min(data.length, offset + CHUNK);
            send.accept(new OrderPacket(revision, request, status, offset / CHUNK, end == data.length,
                    Arrays.copyOfRange(data, offset, end)));
            if (end == data.length) return;
        }
    }

    public static final class Receiver {
        private final java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
        private OrderPacket first;

        public Map<Long, Change> accept(OrderPacket p) {
            if (p.index == 0) {
                buffer.reset();
                first = p;
            }
            if (first == null || first.revision != p.revision || first.request != p.request
                    || !first.status.equals(p.status) || p.index != buffer.size() / CHUNK
                    || (!p.last && p.bytes.length != CHUNK) || buffer.size() + p.bytes.length > LIMIT)
                throw new IllegalArgumentException("Invalid order fragment");
            buffer.writeBytes(p.bytes);
            if (!p.last) return null;
            first = null;
            var b = new FriendlyByteBuf(io.netty.buffer.Unpooled.wrappedBuffer(buffer.toByteArray()));
            var result = new HashMap<Long, Change>();
            try {
                while (b.isReadable()) {
                    long id = b.readLong();
                    int fingerprint = b.readInt();
                    int count = b.readVarInt();
                    if (count < 0 || count > b.readableBytes() / 8 || result.size() >= 16384)
                        throw new IllegalArgumentException("Invalid order length");
                    var ids = new ArrayList<Long>(count);
                    for (int i = 0; i < count; i++) ids.add(b.readLong());
                    if (result.put(id, new Change(fingerprint, List.copyOf(ids))) != null)
                        throw new IllegalArgumentException("Duplicate chapter");
                }
                return result;
            } finally {
                b.release();
            }
        }
    }
}
