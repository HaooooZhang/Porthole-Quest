package ink.myumoon.portholequest.order;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

final class OrderStore {
    private final Path path;

    OrderStore(Path path) {
        this.path = path;
    }

    private static long id(String value) {
        if (!value.matches("[0-9a-fA-F]{16}")) throw new IllegalArgumentException("Invalid order ID");
        return Long.parseUnsignedLong(value, 16);
    }

    Map<Long, List<Long>> load() throws IOException {
        if (Files.notExists(path)) return Map.of();
        var root = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
        if (!"1".equals(root.get("version").toString())) throw new IOException("Unsupported order version");
        var result = new HashMap<Long, List<Long>>();
        for (var chapter : root.getAsJsonObject("chapters").entrySet()) {
            var ids = new LinkedHashSet<Long>();
            for (var entry : chapter.getValue().getAsJsonArray()) {
                if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString()
                        || !ids.add(id(entry.getAsString()))) throw new IOException("Invalid order entry");
            }
            if (result.put(id(chapter.getKey()), List.copyOf(ids)) != null) throw new IOException("Duplicate chapter");
        }
        return Map.copyOf(result);
    }

    void save(Map<Long, List<Long>> orders) throws IOException {
        var root = new JsonObject();
        root.addProperty("version", 1);
        var chapters = new JsonObject();
        root.add("chapters", chapters);
        var hex = HexFormat.of().withUpperCase();
        new TreeMap<>(orders).forEach((key, list) -> {
            var ids = new JsonArray();
            list.forEach(entry -> ids.add(hex.toHexDigits(entry)));
            chapters.add(hex.toHexDigits(key), ids);
        });
        Files.createDirectories(path.getParent());
        var tmp = Files.createTempFile(path.getParent(), "order-", ".tmp");
        try {
            Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(root));
            Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
