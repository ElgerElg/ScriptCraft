package com.scriptcraft.client;

import com.scriptcraft.ScriptCraft;
import com.scriptcraft.network.BodyRotationPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Клиентский трекер выравнивания и блокировки поворота тела ({@code yBodyRot / yHeadRot})
 * после телепортации, {@code set yaw / pitch / body yaw} и команд {@code lock/unlock body} (v1.5.8).
 *
 * После ванильного телепорта пакет {@code ClientboundPlayerPositionPacket} меняет {@code yRot},
 * оставляя {@code yBodyRot} на старом угле (тело игрока перекручивается на 45–75°, ломая анимации).
 * Короткая фиксация на 4 тика гарантирует мгновенное и ровное выравнивание тела без дёрганий.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = ScriptCraft.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ClientBodyRotationTracker {
    private static final class SnapEntry {
        float bodyYaw;
        int ticksLeft;

        SnapEntry(float bodyYaw, int ticksLeft) {
            this.bodyYaw = bodyYaw;
            this.ticksLeft = ticksLeft;
        }
    }

    private static final class LockEntry {
        final boolean followLook;
        final float fixedYaw;

        LockEntry(boolean followLook, float fixedYaw) {
            this.followLook = followLook;
            this.fixedYaw = fixedYaw;
        }
    }

    private static final Map<UUID, SnapEntry> SNAPS = new ConcurrentHashMap<>();
    private static final Map<UUID, LockEntry> LOCKS = new ConcurrentHashMap<>();

    private ClientBodyRotationTracker() {
    }

    public static void clear() {
        SNAPS.clear();
        LOCKS.clear();
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }

    public static void handlePacket(BodyRotationPacket p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) return;

        UUID id = p.entityId();
        Entity ent = findEntity(mc, id);

        switch (p.mode()) {
            case BodyRotationPacket.MODE_SNAP_BODY -> {
                SNAPS.put(id, new SnapEntry(p.bodyYaw(), 4));
                if (ent != null) {
                    applyBodySnap(ent, p.bodyYaw(), true);
                }
            }
            case BodyRotationPacket.MODE_LOCK_BODY -> {
                boolean follow = (p.flags() & BodyRotationPacket.FLAG_FOLLOW_LOOK) != 0;
                LOCKS.put(id, new LockEntry(follow, p.bodyYaw()));
                if (ent != null) {
                    float yaw = follow ? ent.getYRot() : p.bodyYaw();
                    applyBodySnap(ent, yaw, false);
                }
            }
            case BodyRotationPacket.MODE_UNLOCK_BODY -> {
                LOCKS.remove(id);
            }
            case BodyRotationPacket.MODE_SET_ROT -> {
                byte f = p.flags();
                if (ent != null) {
                    if ((f & BodyRotationPacket.FLAG_YAW) != 0) {
                        ent.setYRot(p.yaw());
                        ent.yRotO = p.yaw();
                    }
                    if ((f & BodyRotationPacket.FLAG_PITCH) != 0) {
                        ent.setXRot(p.pitch());
                        ent.xRotO = p.pitch();
                    }
                    if ((f & BodyRotationPacket.FLAG_HEAD) != 0) {
                        ent.setYHeadRot(p.headYaw());
                        if (ent instanceof LivingEntity le) {
                            le.yHeadRotO = p.headYaw();
                        }
                    }
                    if ((f & BodyRotationPacket.FLAG_BODY) != 0) {
                        applyBodySnap(ent, p.bodyYaw(), false);
                        SNAPS.put(id, new SnapEntry(p.bodyYaw(), 4));
                    }
                } else if ((f & BodyRotationPacket.FLAG_BODY) != 0) {
                    SNAPS.put(id, new SnapEntry(p.bodyYaw(), 4));
                }
            }
            default -> {
            }
        }
    }

    /** Вызывается из ClientEvents.onClientTick (END) каждый тик. */
    public static void tick(Minecraft mc) {
        if (mc == null || mc.level == null) return;
        if (!SNAPS.isEmpty()) {
            Iterator<Map.Entry<UUID, SnapEntry>> it = SNAPS.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<UUID, SnapEntry> e = it.next();
                SnapEntry sn = e.getValue();
                Entity ent = findEntity(mc, e.getKey());
                if (ent != null) {
                    applyBodySnap(ent, sn.bodyYaw, false);
                }
                if (--sn.ticksLeft <= 0) {
                    it.remove();
                }
            }
        }
        applyLocks(mc);
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (LOCKS.isEmpty() && SNAPS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) return;
        if (!SNAPS.isEmpty()) {
            for (Map.Entry<UUID, SnapEntry> e : SNAPS.entrySet()) {
                Entity ent = findEntity(mc, e.getKey());
                if (ent != null) {
                    applyBodySnap(ent, e.getValue().bodyYaw, false);
                }
            }
        }
        applyLocks(mc);
    }

    private static void applyLocks(Minecraft mc) {
        if (LOCKS.isEmpty()) return;
        for (Map.Entry<UUID, LockEntry> e : LOCKS.entrySet()) {
            Entity ent = findEntity(mc, e.getKey());
            if (ent == null) continue;
            LockEntry lk = e.getValue();
            float yaw = lk.followLook ? ent.getYRot() : lk.fixedYaw;
            applyBodySnap(ent, yaw, false);
        }
    }

    private static void applyBodySnap(Entity ent, float bodyYaw, boolean alsoHead) {
        ent.setYBodyRot(bodyYaw);
        if (ent instanceof LivingEntity le) {
            le.yBodyRot = bodyYaw;
            le.yBodyRotO = bodyYaw;
            if (alsoHead) {
                le.yHeadRot = bodyYaw;
                le.yHeadRotO = bodyYaw;
            }
        } else if (alsoHead) {
            ent.setYHeadRot(bodyYaw);
        }
    }

    private static Entity findEntity(Minecraft mc, UUID uuid) {
        if (mc.player != null && mc.player.getUUID().equals(uuid)) {
            return mc.player;
        }
        if (mc.level == null) return null;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e.getUUID().equals(uuid)) {
                return e;
            }
        }
        return null;
    }
}
