package com.scriptcraft.script.runtime;

import com.scriptcraft.network.EntityScaleSyncPacket;
import com.scriptcraft.network.ModNetwork;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

/**
 * Управляет масштабом (scale), независимым визуалом (visual scale) и независимым хитбоксом (hitbox WxH + eye_height)
 * игроков и любых сущностей на сервере и клиенте.
 */
public final class EntityScaleManager {
    private static final Map<UUID, EntityScaleData> SERVER_SCALES = new ConcurrentHashMap<>();
    private static final Map<UUID, EntityScaleData> CLIENT_SCALES = new ConcurrentHashMap<>();

    private EntityScaleManager() {
    }

    @Nullable
    public static EntityScaleData get(Entity entity) {
        if (entity == null) {
            return null;
        }
        Map<UUID, EntityScaleData> map = entity.level().isClientSide() ? CLIENT_SCALES : SERVER_SCALES;
        return map.get(entity.getUUID());
    }

    public static float visualScaleOf(Entity entity) {
        EntityScaleData d = get(entity);
        return d == null ? 1.0f : clampScale(d.effectiveVisualScale());
    }

    public static EntityDimensions computeDimensions(Entity entity, EntityDimensions orig) {
        EntityScaleData d = get(entity);
        if (d == null || d.isDefault()) {
            return orig;
        }
        float w;
        float h;
        if (d.hitboxWidth() > 0f && d.hitboxHeight() > 0f) {
            // При приседании или плавании сохраняем пропорцию позы относительно стоячего роста 1.8
            float poseRatioH = orig.height / 1.8f;
            boolean isPlayer = entity instanceof net.minecraft.world.entity.player.Player;
            w = clampDim(d.hitboxWidth());
            h = clampDim(isPlayer ? d.hitboxHeight() * poseRatioH : d.hitboxHeight());
        } else if (Math.abs(d.baseScale() - 1.0f) > 0.001f) {
            float s = clampScale(d.baseScale());
            w = clampDim(orig.width * s);
            h = clampDim(orig.height * s);
        } else {
            return orig;
        }
        return EntityDimensions.scalable(w, h);
    }

    public static float computeEyeHeight(Entity entity, float origEye, float standRatio) {
        EntityScaleData d = get(entity);
        if (d == null || d.isDefault()) {
            return origEye;
        }
        if (d.eyeHeight() > 0f) {
            return Math.max(0.12f, Math.min(32.0f, d.eyeHeight() * standRatio));
        }
        if (d.hitboxHeight() > 0f) {
            return Math.max(0.12f, Math.min(32.0f, d.hitboxHeight() * 0.88f * standRatio));
        }
        if (Math.abs(d.baseScale() - 1.0f) > 0.001f) {
            return Math.max(0.12f, Math.min(32.0f, origEye * clampScale(d.baseScale())));
        }
        return origEye;
    }

    public static void update(MinecraftServer server, Entity entity, UnaryOperator<EntityScaleData> mutator) {
        if (server == null || entity == null) {
            return;
        }
        UUID id = entity.getUUID();
        EntityScaleData prev = SERVER_SCALES.getOrDefault(id, EntityScaleData.DEFAULT);
        EntityScaleData next = mutator.apply(prev);
        if (next == null || next.isDefault()) {
            SERVER_SCALES.remove(id);
            entity.refreshDimensions();
            broadcast(server, new EntityScaleSyncPacket(EntityScaleSyncPacket.REMOVE, Map.of(), id));
        } else {
            EntityScaleData clean = sanitize(next);
            SERVER_SCALES.put(id, clean);
            entity.refreshDimensions();
            broadcast(server, new EntityScaleSyncPacket(EntityScaleSyncPacket.UPSERT, Map.of(id, clean), id));
        }
    }

    public static void reset(MinecraftServer server, Entity entity) {
        if (server == null || entity == null) {
            return;
        }
        UUID id = entity.getUUID();
        if (SERVER_SCALES.remove(id) != null) {
            entity.refreshDimensions();
            broadcast(server, new EntityScaleSyncPacket(EntityScaleSyncPacket.REMOVE, Map.of(), id));
        }
    }

    public static void onLogin(ServerPlayer player) {
        if (player == null || SERVER_SCALES.isEmpty()) {
            return;
        }
        ModNetwork.sendTo(player, new EntityScaleSyncPacket(
                EntityScaleSyncPacket.REPLACE_ALL, new LinkedHashMap<>(SERVER_SCALES), player.getUUID()));
        player.refreshDimensions();
    }

    public static void onRespawnOrClone(ServerPlayer player) {
        if (player != null && SERVER_SCALES.containsKey(player.getUUID())) {
            player.refreshDimensions();
            if (player.getServer() != null) {
                EntityScaleData d = SERVER_SCALES.get(player.getUUID());
                if (d != null) {
                    broadcast(player.getServer(), new EntityScaleSyncPacket(
                            EntityScaleSyncPacket.UPSERT, Map.of(player.getUUID(), d), player.getUUID()));
                }
            }
        }
    }

    public static void onServerStopped() {
        SERVER_SCALES.clear();
    }

    public static void resetClient() {
        CLIENT_SCALES.clear();
    }

    public static void applyClientSync(EntityScaleSyncPacket pkt) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        switch (pkt.mode()) {
            case EntityScaleSyncPacket.REPLACE_ALL -> {
                CLIENT_SCALES.clear();
                CLIENT_SCALES.putAll(pkt.entries());
                if (mc.level != null) {
                    for (Entity e : mc.level.entitiesForRendering()) {
                        if (CLIENT_SCALES.containsKey(e.getUUID())) {
                            e.refreshDimensions();
                        }
                    }
                }
            }
            case EntityScaleSyncPacket.UPSERT -> {
                CLIENT_SCALES.putAll(pkt.entries());
                if (mc.level != null) {
                    for (Entity e : mc.level.entitiesForRendering()) {
                        if (pkt.entries().containsKey(e.getUUID())) {
                            e.refreshDimensions();
                        }
                    }
                }
            }
            case EntityScaleSyncPacket.REMOVE -> {
                CLIENT_SCALES.remove(pkt.targetUuid());
                if (mc.level != null) {
                    for (Entity e : mc.level.entitiesForRendering()) {
                        if (e.getUUID().equals(pkt.targetUuid())) {
                            e.refreshDimensions();
                            break;
                        }
                    }
                }
            }
            default -> {
            }
        }
    }

    @Nullable
    public static Entity findEntityByUuid(MinecraftServer server, UUID uuid) {
        for (ServerLevel level : server.getAllLevels()) {
            Entity e = level.getEntity(uuid);
            if (e != null) {
                return e;
            }
        }
        return null;
    }

    private static EntityScaleData sanitize(EntityScaleData d) {
        float bs = d.baseScale() <= 0f ? 1.0f : clampScale(d.baseScale());
        float vs = d.visualScale() <= 0f ? -1.0f : clampScale(d.visualScale());
        float hw = d.hitboxWidth() <= 0f ? -1.0f : clampDim(d.hitboxWidth());
        float hh = d.hitboxHeight() <= 0f ? -1.0f : clampDim(d.hitboxHeight());
        float eh = d.eyeHeight() <= 0f ? -1.0f : Math.max(0.12f, Math.min(32.0f, d.eyeHeight()));
        return new EntityScaleData(bs, vs, hw, hh, eh);
    }

    private static float clampScale(float s) {
        return Math.max(0.1f, Math.min(16.0f, s));
    }

    private static float clampDim(float v) {
        return Math.max(0.12f, Math.min(24.0f, v));
    }

    private static void broadcast(MinecraftServer server, EntityScaleSyncPacket pkt) {
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            ModNetwork.sendTo(sp, pkt);
        }
    }
}
