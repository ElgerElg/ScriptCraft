package com.scriptcraft.script.runtime;

import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.SpotlightPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Серверный менеджер направленных источников света (фонарики, прожекторы, фары транспорта, мигалки).
 * Работает без шейдеров и Embeddium, синхронизируется между всеми игроками (либо для конкретного игрока).
 */
public final class SpotlightManager {
    /** Фиксированный прожектор в точке мира (x, y, z) с направлением (yaw, pitch). */
    public static final byte MODE_WORLD = 0;
    /** Привязан к взгляду/руке игрока или сущности (фонарик): следует за камерой/головой в 1P и 3P. */
    public static final byte MODE_LOOK = 1;
    /** Привязан к корпусу сущности/транспорта (фары авто/прожектор дрона): следует за поворотом тела. */
    public static final byte MODE_BODY = 2;

    public record SpotlightEntry(
            String id,
            String worldKey,
            double x,
            double y,
            double z,
            int entityId,
            byte attachMode,
            float yaw,
            float pitch,
            int colorRgb,
            float range,
            float angleDeg,
            float innerAngleDeg,
            float intensity,
            float spinSpeed,
            float flicker,
            boolean beam,
            float beamAlpha,
            String viewerUuid
    ) {
        public SpotlightEntry withColor(int rgb) {
            return new SpotlightEntry(id, worldKey, x, y, z, entityId, attachMode, yaw, pitch,
                    rgb & 0x00FFFFFF, range, angleDeg, innerAngleDeg, intensity, spinSpeed, flicker, beam, beamAlpha, viewerUuid);
        }

        public SpotlightEntry withRange(float nextRange) {
            float r = clampRange(nextRange);
            return new SpotlightEntry(id, worldKey, x, y, z, entityId, attachMode, yaw, pitch,
                    colorRgb, r, angleDeg, innerAngleDeg, intensity, spinSpeed, flicker, beam, beamAlpha, viewerUuid);
        }

        public SpotlightEntry withAngle(float nextAngle) {
            float a = clampAngle(nextAngle);
            float inner = Math.min(a * 0.62f, Math.max(4f, innerAngleDeg));
            return new SpotlightEntry(id, worldKey, x, y, z, entityId, attachMode, yaw, pitch,
                    colorRgb, range, a, inner, intensity, spinSpeed, flicker, beam, beamAlpha, viewerUuid);
        }

        public SpotlightEntry withIntensity(float nextInt) {
            return new SpotlightEntry(id, worldKey, x, y, z, entityId, attachMode, yaw, pitch,
                    colorRgb, range, angleDeg, innerAngleDeg, clampIntensity(nextInt), spinSpeed, flicker, beam, beamAlpha, viewerUuid);
        }

        public SpotlightEntry withSpin(float nextSpin) {
            return new SpotlightEntry(id, worldKey, x, y, z, entityId, attachMode, yaw, pitch,
                    colorRgb, range, angleDeg, innerAngleDeg, intensity, clampSpin(nextSpin), flicker, beam, beamAlpha, viewerUuid);
        }

        public SpotlightEntry withFlicker(float nextFlick) {
            return new SpotlightEntry(id, worldKey, x, y, z, entityId, attachMode, yaw, pitch,
                    colorRgb, range, angleDeg, innerAngleDeg, intensity, spinSpeed, clampFlicker(nextFlick), beam, beamAlpha, viewerUuid);
        }

        public SpotlightEntry withBeam(boolean nextBeam, float nextAlpha) {
            return new SpotlightEntry(id, worldKey, x, y, z, entityId, attachMode, yaw, pitch,
                    colorRgb, range, angleDeg, innerAngleDeg, intensity, spinSpeed, flicker, nextBeam, clampBeamAlpha(nextAlpha), viewerUuid);
        }

        public SpotlightEntry withFacing(float nextYaw, float nextPitch) {
            return new SpotlightEntry(id, worldKey, x, y, z, entityId, attachMode, nextYaw, nextPitch,
                    colorRgb, range, angleDeg, innerAngleDeg, intensity, spinSpeed, flicker, beam, beamAlpha, viewerUuid);
        }

        public SpotlightEntry withWorldPos(String nextWorld, double nx, double ny, double nz) {
            return new SpotlightEntry(id, nextWorld, nx, ny, nz, -1, MODE_WORLD, yaw, pitch,
                    colorRgb, range, angleDeg, innerAngleDeg, intensity, spinSpeed, flicker, beam, beamAlpha, viewerUuid);
        }
    }

    private static final Map<String, SpotlightEntry> SPOTLIGHTS = new ConcurrentHashMap<>();
    private static int cleanupTick = 0;

    private SpotlightManager() {
    }

    public static float clampRange(float v) { return Math.max(1.5f, Math.min(48f, v)); }
    public static float clampAngle(float v) { return Math.max(8f, Math.min(140f, v)); }
    public static float clampIntensity(float v) { return Math.max(0.05f, Math.min(3.0f, v)); }
    public static float clampSpin(float v) { return Math.max(-720f, Math.min(720f, v)); }
    public static float clampFlicker(float v) { return Math.max(0f, Math.min(1f, v)); }
    public static float clampBeamAlpha(float v) { return Math.max(0.01f, Math.min(0.65f, v)); }

    public static String norm(String id) {
        return id == null ? "" : id.strip().toLowerCase(Locale.ROOT);
    }

    public static void spawn(MinecraftServer server, String id, ServerLevel level,
                             double x, double y, double z, int entityId, byte attachMode,
                             float yaw, float pitch, int colorRgb, float range, float angleDeg,
                             float intensity, float spinSpeed, float flicker,
                             boolean beam, float beamAlpha, @Nullable UUID viewer) {
        if (id == null || id.isBlank() || level == null) return;
        String key = norm(id);
        float a = clampAngle(angleDeg);
        float inner = Math.max(4f, a * 0.56f);
        SpotlightEntry entry = new SpotlightEntry(
                key,
                level.dimension().location().toString(),
                x, y, z,
                entityId,
                attachMode,
                yaw,
                pitch,
                colorRgb & 0x00FFFFFF,
                clampRange(range),
                a,
                inner,
                clampIntensity(intensity),
                clampSpin(spinSpeed),
                clampFlicker(flicker),
                beam,
                clampBeamAlpha(beamAlpha),
                viewer == null ? "" : viewer.toString()
        );
        SPOTLIGHTS.put(key, entry);
        send(server, entry.viewerUuid(), SpotlightPacket.upsert(entry));
    }

    public static boolean update(MinecraftServer server, String id, java.util.function.UnaryOperator<SpotlightEntry> mutator) {
        String key = norm(id);
        SpotlightEntry cur = SPOTLIGHTS.get(key);
        if (cur == null) return false;
        SpotlightEntry next = mutator.apply(cur);
        SPOTLIGHTS.put(key, next);
        send(server, next.viewerUuid(), SpotlightPacket.upsert(next));
        return true;
    }

    public static boolean remove(MinecraftServer server, String id) {
        String key = norm(id);
        SpotlightEntry removed = SPOTLIGHTS.remove(key);
        if (removed != null) {
            send(server, removed.viewerUuid(), SpotlightPacket.remove(key));
            return true;
        }
        return false;
    }

    public static void clearAll(MinecraftServer server) {
        SPOTLIGHTS.clear();
        broadcast(server, SpotlightPacket.clearAll());
    }

    public static boolean exists(String id) {
        return SPOTLIGHTS.containsKey(norm(id));
    }

    public static int count() {
        return SPOTLIGHTS.size();
    }

    public static List<String> allIds() {
        return new ArrayList<>(SPOTLIGHTS.keySet());
    }

    public static void onLogin(ServerPlayer player) {
        if (player == null || SPOTLIGHTS.isEmpty()) return;
        String pUuid = player.getUUID().toString();
        List<SpotlightEntry> visible = new ArrayList<>();
        for (SpotlightEntry e : SPOTLIGHTS.values()) {
            if (e.viewerUuid().isEmpty() || e.viewerUuid().equals(pUuid)) {
                visible.add(e);
            }
        }
        if (!visible.isEmpty()) {
            ModNetwork.sendTo(player, SpotlightPacket.syncAll(visible));
        }
    }

    /** Автоочистка фонарей, привязанных к удалённым/вышедшим сущностям, и синхронизация смены измерения. */
    public static void tick(MinecraftServer server) {
        if (server == null || SPOTLIGHTS.isEmpty()) return;
        if ((++cleanupTick % 20) != 0) return;
        List<String> toRemove = null;
        for (SpotlightEntry e : SPOTLIGHTS.values()) {
            if (e.entityId() < 0) continue;
            Entity found = null;
            ServerLevel foundLevel = null;
            for (ServerLevel lvl : server.getAllLevels()) {
                Entity cand = lvl.getEntity(e.entityId());
                if (cand != null && !cand.isRemoved()) {
                    found = cand;
                    foundLevel = lvl;
                    break;
                }
            }
            if (found == null) {
                if (toRemove == null) toRemove = new ArrayList<>();
                toRemove.add(e.id());
            } else {
                String dim = foundLevel.dimension().location().toString();
                if (!dim.equals(e.worldKey())) {
                    SpotlightEntry moved = new SpotlightEntry(
                            e.id(), dim, e.x(), e.y(), e.z(), e.entityId(), e.attachMode(),
                            e.yaw(), e.pitch(), e.colorRgb(), e.range(), e.angleDeg(), e.innerAngleDeg(),
                            e.intensity(), e.spinSpeed(), e.flicker(), e.beam(), e.beamAlpha(), e.viewerUuid());
                    SPOTLIGHTS.put(e.id(), moved);
                    send(server, moved.viewerUuid(), SpotlightPacket.upsert(moved));
                }
            }
        }
        if (toRemove != null) {
            for (String key : toRemove) {
                remove(server, key);
            }
        }
    }

    public static void reset() {
        SPOTLIGHTS.clear();
        cleanupTick = 0;
    }

    private static void send(MinecraftServer server, String viewerUuid, SpotlightPacket pkt) {
        if (server == null) return;
        if (viewerUuid != null && !viewerUuid.isEmpty()) {
            try {
                ServerPlayer target = server.getPlayerList().getPlayer(UUID.fromString(viewerUuid));
                if (target != null) {
                    ModNetwork.sendTo(target, pkt);
                }
            } catch (IllegalArgumentException ignored) {
            }
            return;
        }
        broadcast(server, pkt);
    }

    private static void broadcast(MinecraftServer server, SpotlightPacket pkt) {
        if (server == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            ModNetwork.sendTo(p, pkt);
        }
    }
}
