package com.scriptcraft.network;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Сетевая синхронизация плавных движущихся конструкций ({@code MovingStructureManager}, v1.4.4 / v1.5.5).
 */
public record MovingStructurePacket(
        int action, // 0=CREATE, 1=UPDATE, 2=REMOVE, 3=REMOVE_PLACED
        String id,
        String dimension,
        double curX, double curY, double curZ,
        double targetX, double targetY, double targetZ,
        float curRotX, float curRotY, float curRotZ,
        float targetRotX, float targetRotY, float targetRotZ,
        int durationTicks,
        String easing,
        boolean moving,
        int[] relCoords,
        List<CompoundTag> blockStates
) {
    public static final int CREATE = 0;
    public static final int UPDATE = 1;
    public static final int REMOVE = 2;
    /** Удаление после постановки реальных блоков на место: клиент держит оверлей до прихода чанка (0 мерцания!). */
    public static final int REMOVE_PLACED = 3;
    /** Полная очистка всех виртуальных конструкций на клиенте (при входе/перезапуске сервера). */
    public static final int CLEAR_ALL = 4;

    public static MovingStructurePacket clearAll() {
        return new MovingStructurePacket(CLEAR_ALL, "", "", 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, "smooth", false, new int[0], List.of());
    }

    public static MovingStructurePacket remove(String id) {
        return new MovingStructurePacket(REMOVE, id, "", 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, "smooth", false, new int[0], List.of());
    }

    public static MovingStructurePacket removePlaced(String id, int baseX, int baseY, int baseZ) {
        return new MovingStructurePacket(REMOVE_PLACED, id, "", baseX, baseY, baseZ, baseX, baseY, baseZ,
                0, 0, 0, 0, 0, 0, 0, "smooth", false, new int[0], List.of());
    }

    public static void encode(MovingStructurePacket p, FriendlyByteBuf buf) {
        buf.writeByte(p.action);
        if (p.action == CLEAR_ALL) return;
        buf.writeUtf(p.id, 128);
        if (p.action == REMOVE) return;
        if (p.action == REMOVE_PLACED) {
            buf.writeVarInt((int) Math.round(p.targetX));
            buf.writeVarInt((int) Math.round(p.targetY));
            buf.writeVarInt((int) Math.round(p.targetZ));
            return;
        }
        buf.writeUtf(p.dimension, 128);
        buf.writeDouble(p.curX); buf.writeDouble(p.curY); buf.writeDouble(p.curZ);
        buf.writeDouble(p.targetX); buf.writeDouble(p.targetY); buf.writeDouble(p.targetZ);
        buf.writeFloat(p.curRotX); buf.writeFloat(p.curRotY); buf.writeFloat(p.curRotZ);
        buf.writeFloat(p.targetRotX); buf.writeFloat(p.targetRotY); buf.writeFloat(p.targetRotZ);
        buf.writeVarInt(p.durationTicks);
        buf.writeUtf(p.easing == null ? "smooth" : p.easing, 24);
        buf.writeBoolean(p.moving);
        if (p.action == CREATE) {
            int n = Math.min(p.blockStates.size(), 512);
            buf.writeVarInt(n);
            for (int i = 0; i < n; i++) {
                buf.writeVarInt(p.relCoords[i * 3]);
                buf.writeVarInt(p.relCoords[i * 3 + 1]);
                buf.writeVarInt(p.relCoords[i * 3 + 2]);
                buf.writeNbt(p.blockStates.get(i));
            }
        }
    }

    public static MovingStructurePacket decode(FriendlyByteBuf buf) {
        int action = buf.readByte();
        if (action == CLEAR_ALL) return clearAll();
        String id = buf.readUtf(128);
        if (action == REMOVE) return remove(id);
        if (action == REMOVE_PLACED) {
            return removePlaced(id, buf.readVarInt(), buf.readVarInt(), buf.readVarInt());
        }
        String dim = buf.readUtf(128);
        double cx = buf.readDouble(), cy = buf.readDouble(), cz = buf.readDouble();
        double tx = buf.readDouble(), ty = buf.readDouble(), tz = buf.readDouble();
        float crx = buf.readFloat(), cry = buf.readFloat(), crz = buf.readFloat();
        float trx = buf.readFloat(), try_ = buf.readFloat(), trz = buf.readFloat();
        int dur = buf.readVarInt();
        String eas = buf.readUtf(24);
        boolean mov = buf.readBoolean();
        int[] rels = new int[0];
        List<CompoundTag> tags = List.of();
        if (action == CREATE) {
            int n = Math.max(0, Math.min(buf.readVarInt(), 512));
            rels = new int[n * 3];
            tags = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                rels[i * 3] = buf.readVarInt();
                rels[i * 3 + 1] = buf.readVarInt();
                rels[i * 3 + 2] = buf.readVarInt();
                CompoundTag t = buf.readNbt();
                tags.add(t == null ? new CompoundTag() : t);
            }
        }
        return new MovingStructurePacket(action, id, dim, cx, cy, cz, tx, ty, tz,
                crx, cry, crz, trx, try_, trz, dur, eas, mov, rels, tags);
    }

    public static void handle(MovingStructurePacket p, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.scriptcraft.client.ClientMovingStructures.onPacket(p)));
        ctx.get().setPacketHandled(true);
    }
}
