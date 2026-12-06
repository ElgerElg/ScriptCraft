package com.scriptcraft.script.runtime;

import com.scriptcraft.network.ColoredLightPacket;
import com.scriptcraft.network.ModNetwork;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Серверный менеджер скриптовых цветных источников света ({@code spawn colored light ...}).
 * Хранит активные источники и синхронизирует их клиентам через {@link ColoredLightPacket}.
 */
public final class ColoredLightManager {
    public record LightEntry(
            String id,
            String worldKey,
            double x,
            double y,
            double z,
            int entityId,
            int colorRgb,
            float radius,
            float intensity
    ) {
    }

    private static final Map<String, LightEntry> LIGHTS = new ConcurrentHashMap<>();

    private ColoredLightManager() {
    }

    public static void spawn(MinecraftServer server, String id, ServerLevel level,
                             double x, double y, double z, int entityId,
                             int colorRgb, float radius, float intensity) {
        if (id == null || id.isBlank() || level == null) return;
        String key = id.strip().toLowerCase(java.util.Locale.ROOT);
        float r = Math.max(1f, Math.min(20f, radius));
        float inten = Math.max(0.05f, Math.min(2.0f, intensity));
        LightEntry entry = new LightEntry(key, level.dimension().location().toString(),
                x, y, z, entityId, colorRgb & 0x00FFFFFF, r, inten);
        LIGHTS.put(key, entry);
        broadcast(server, ColoredLightPacket.upsert(entry));
    }

    public static void updateColor(MinecraftServer server, String id, int colorRgb) {
        String key = norm(id);
        LightEntry cur = LIGHTS.get(key);
        if (cur == null) return;
        LightEntry next = new LightEntry(cur.id(), cur.worldKey(), cur.x(), cur.y(), cur.z(),
                cur.entityId(), colorRgb & 0x00FFFFFF, cur.radius(), cur.intensity());
        LIGHTS.put(key, next);
        broadcast(server, ColoredLightPacket.upsert(next));
    }

    public static void updateRadius(MinecraftServer server, String id, float radius) {
        String key = norm(id);
        LightEntry cur = LIGHTS.get(key);
        if (cur == null) return;
        LightEntry next = new LightEntry(cur.id(), cur.worldKey(), cur.x(), cur.y(), cur.z(),
                cur.entityId(), cur.colorRgb(), Math.max(1f, Math.min(20f, radius)), cur.intensity());
        LIGHTS.put(key, next);
        broadcast(server, ColoredLightPacket.upsert(next));
    }

    public static void updateIntensity(MinecraftServer server, String id, float intensity) {
        String key = norm(id);
        LightEntry cur = LIGHTS.get(key);
        if (cur == null) return;
        LightEntry next = new LightEntry(cur.id(), cur.worldKey(), cur.x(), cur.y(), cur.z(),
                cur.entityId(), cur.colorRgb(), cur.radius(), Math.max(0.05f, Math.min(2.0f, intensity)));
        LIGHTS.put(key, next);
        broadcast(server, ColoredLightPacket.upsert(next));
    }

    public static void move(MinecraftServer server, String id, ServerLevel level, double x, double y, double z) {
        String key = norm(id);
        LightEntry cur = LIGHTS.get(key);
        if (cur == null || level == null) return;
        LightEntry next = new LightEntry(cur.id(), level.dimension().location().toString(),
                x, y, z, -1, cur.colorRgb(), cur.radius(), cur.intensity());
        LIGHTS.put(key, next);
        broadcast(server, ColoredLightPacket.upsert(next));
    }

    public static void remove(MinecraftServer server, String id) {
        String key = norm(id);
        if (LIGHTS.remove(key) != null) {
            broadcast(server, ColoredLightPacket.remove(key));
        }
    }

    public static void clearAll(MinecraftServer server) {
        LIGHTS.clear();
        broadcast(server, ColoredLightPacket.clearAll());
    }

    public static void onLogin(ServerPlayer player) {
        if (player == null || LIGHTS.isEmpty()) return;
        ModNetwork.sendTo(player, ColoredLightPacket.syncAll(new ArrayList<>(LIGHTS.values())));
    }

    public static void reset() {
        LIGHTS.clear();
    }

    private static String norm(String id) {
        return id == null ? "" : id.strip().toLowerCase(java.util.Locale.ROOT);
    }

    private static void broadcast(MinecraftServer server, ColoredLightPacket pkt) {
        if (server == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            ModNetwork.sendTo(p, pkt);
        }
    }
}
