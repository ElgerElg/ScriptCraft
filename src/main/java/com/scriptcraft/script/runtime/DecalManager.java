package com.scriptcraft.script.runtime;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.network.DecalPacket;
import com.scriptcraft.network.ModNetwork;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Серверный менеджер мировых декалей / наклеек на поверхности блоков ({@code place decal ...}).
 * Поддерживает прозрачные PNG (в т.ч. из зашифрованного кэша), поворот, размер, свечение,
 * авто-исчезновение (TTL) и опциональное сохранение между перезапусками мира ({@code persistent}).
 */
public final class DecalManager {
    public record DecalEntry(
            String id,
            String worldKey,
            double x,
            double y,
            double z,
            byte face, // Direction.ordinal(): 0=DOWN, 1=UP, 2=NORTH, 3=SOUTH, 4=WEST, 5=EAST
            String texture,
            float width,
            float height,
            float rotation,
            int colorRgb,
            float alpha,
            boolean emissive,
            long expireAtMs,
            boolean persistent,
            String viewerUuid
    ) {
        public boolean isExpired(long nowMs) {
            return expireAtMs > 0L && nowMs >= expireAtMs;
        }
    }

    private static final int MAX_DECALS = 4096;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Map<String, DecalEntry> DECALS = new ConcurrentHashMap<>();
    private static final AtomicInteger AUTO_SEQ = new AtomicInteger(1);
    private static int tickCounter = 0;
    private static boolean dirtyPersist = false;

    private DecalManager() {
    }

    public static String norm(String id) {
        return id == null ? "" : id.strip().toLowerCase(Locale.ROOT);
    }

    public static Direction parseFace(@Nullable String raw, Direction fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        return switch (raw.strip().toLowerCase(Locale.ROOT)) {
            case "down", "bottom", "d", "ceiling" -> Direction.DOWN;
            case "up", "top", "u", "floor" -> Direction.UP;
            case "north", "n" -> Direction.NORTH;
            case "south", "s" -> Direction.SOUTH;
            case "west", "w" -> Direction.WEST;
            case "east", "e" -> Direction.EAST;
            default -> fallback;
        };
    }

    public static String place(MinecraftServer server, @Nullable String id, ServerLevel level,
                               double x, double y, double z, Direction face,
                               String texture, float width, float height, float rotation,
                               int colorRgb, float alpha, boolean emissive,
                               long ttlMs, boolean persistent, @Nullable UUID viewer) {
        if (level == null || texture == null || texture.isBlank()) return "";
        String key = (id == null || id.isBlank())
                ? ("decal_" + AUTO_SEQ.getAndIncrement())
                : norm(id);
        if (!DECALS.containsKey(key) && DECALS.size() >= MAX_DECALS) {
            // Вытесняем самую старую временную декаль, чтобы не переполнить память
            String victim = null;
            for (DecalEntry cur : DECALS.values()) {
                if (!cur.persistent()) {
                    victim = cur.id();
                    break;
                }
            }
            if (victim != null) remove(server, victim);
        }
        long expireAt = ttlMs > 0L ? (System.currentTimeMillis() + ttlMs) : 0L;
        DecalEntry entry = new DecalEntry(
                key,
                level.dimension().location().toString(),
                x, y, z,
                (byte) (face == null ? Direction.UP.ordinal() : face.ordinal()),
                texture.strip(),
                Math.max(0.05f, Math.min(32f, width)),
                Math.max(0.05f, Math.min(32f, height)),
                rotation % 360f,
                colorRgb & 0x00FFFFFF,
                Math.max(0.01f, Math.min(1.0f, alpha)),
                emissive,
                expireAt,
                persistent && expireAt == 0L,
                viewer == null ? "" : viewer.toString()
        );
        DECALS.put(key, entry);
        if (entry.persistent()) dirtyPersist = true;
        send(server, entry.viewerUuid(), DecalPacket.upsert(entry));
        return key;
    }

    public static boolean remove(MinecraftServer server, String id) {
        String key = norm(id);
        DecalEntry prev = DECALS.remove(key);
        if (prev != null) {
            if (prev.persistent()) dirtyPersist = true;
            send(server, prev.viewerUuid(), DecalPacket.remove(key));
            return true;
        }
        return false;
    }

    public static int removeInRadius(MinecraftServer server, ServerLevel level, double x, double y, double z, double radius) {
        if (level == null || radius <= 0) return 0;
        String dim = level.dimension().location().toString();
        double r2 = radius * radius;
        List<String> keys = new ArrayList<>();
        for (DecalEntry e : DECALS.values()) {
            if (!dim.equals(e.worldKey())) continue;
            double dx = e.x() - x, dy = e.y() - y, dz = e.z() - z;
            if (dx * dx + dy * dy + dz * dz <= r2) {
                keys.add(e.id());
            }
        }
        for (String k : keys) {
            remove(server, k);
        }
        return keys.size();
    }

    public static void clearAll(MinecraftServer server) {
        DECALS.clear();
        dirtyPersist = true;
        broadcast(server, DecalPacket.clearAll());
    }

    public static boolean exists(String id) {
        DecalEntry e = DECALS.get(norm(id));
        return e != null && !e.isExpired(System.currentTimeMillis());
    }

    public static int count() {
        return DECALS.size();
    }

    public static List<String> allIds() {
        return new ArrayList<>(DECALS.keySet());
    }

    public static void onLogin(ServerPlayer player) {
        if (player == null || DECALS.isEmpty()) return;
        long now = System.currentTimeMillis();
        String pUuid = player.getUUID().toString();
        List<DecalEntry> visible = new ArrayList<>();
        for (DecalEntry e : DECALS.values()) {
            if (e.isExpired(now)) continue;
            if (e.viewerUuid().isEmpty() || e.viewerUuid().equals(pUuid)) {
                visible.add(e);
            }
        }
        if (!visible.isEmpty()) {
            ModNetwork.sendTo(player, DecalPacket.syncAll(visible));
        }
    }

    public static void tick(MinecraftServer server) {
        if (server == null) return;
        if ((++tickCounter % 10) != 0) return;
        long now = System.currentTimeMillis();
        List<String> expired = null;
        for (DecalEntry e : DECALS.values()) {
            if (e.isExpired(now)) {
                if (expired == null) expired = new ArrayList<>();
                expired.add(e.id());
            }
        }
        if (expired != null) {
            for (String k : expired) {
                remove(server, k);
            }
        }
        if (dirtyPersist && (tickCounter % 200) == 0) {
            savePersistent();
        }
    }

    private static Path persistFile() {
        return ModPaths.root().resolve("decals.json");
    }

    public static void loadPersistent() {
        Path f = persistFile();
        if (!Files.isRegularFile(f)) return;
        try {
            String raw = Files.readString(f, StandardCharsets.UTF_8);
            Type listType = new TypeToken<List<DecalEntry>>() {}.getType();
            List<DecalEntry> loaded = GSON.fromJson(raw, listType);
            if (loaded != null) {
                for (DecalEntry e : loaded) {
                    if (e != null && e.id() != null && !e.id().isBlank() && e.texture() != null && !e.texture().isBlank()) {
                        DECALS.put(norm(e.id()), e);
                    }
                }
            }
        } catch (Exception e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось загрузить decals.json: {}", e.toString());
        }
    }

    public static void savePersistent() {
        dirtyPersist = false;
        List<DecalEntry> keep = new ArrayList<>();
        for (DecalEntry e : DECALS.values()) {
            if (e.persistent()) keep.add(e);
        }
        Path f = persistFile();
        try {
            if (keep.isEmpty()) {
                Files.deleteIfExists(f);
                return;
            }
            Files.createDirectories(f.getParent());
            Files.writeString(f, GSON.toJson(keep), StandardCharsets.UTF_8);
        } catch (Exception e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось сохранить decals.json: {}", e.toString());
        }
    }

    public static void reset() {
        DECALS.clear();
        dirtyPersist = false;
        tickCounter = 0;
    }

    private static void send(MinecraftServer server, String viewerUuid, DecalPacket pkt) {
        if (server == null) return;
        if (viewerUuid != null && !viewerUuid.isEmpty()) {
            try {
                ServerPlayer p = server.getPlayerList().getPlayer(UUID.fromString(viewerUuid));
                if (p != null) ModNetwork.sendTo(p, pkt);
            } catch (IllegalArgumentException ignored) {
            }
            return;
        }
        broadcast(server, pkt);
    }

    private static void broadcast(MinecraftServer server, DecalPacket pkt) {
        if (server == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            ModNetwork.sendTo(p, pkt);
        }
    }
}
