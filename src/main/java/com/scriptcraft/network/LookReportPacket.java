package com.scriptcraft.network;

import com.scriptcraft.hud.LookManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Клиент -> сервер: лёгкий пакет, отправляемый ТОЛЬКО при смене цели под прицелом игрока (v1.5.4).
 * Пока игрок смотрит на один и тот же блок/сущность/игрока — 0 пакетов!
 */
public record LookReportPacket(
        byte targetKind,
        int bx,
        int by,
        int bz,
        int entityId,
        String npcId,
        String locKey,
        double hitX,
        double hitY,
        double hitZ,
        double distance
) {
    public static void encode(LookReportPacket msg, FriendlyByteBuf buf) {
        buf.writeByte(msg.targetKind);
        buf.writeVarInt(msg.bx);
        buf.writeVarInt(msg.by);
        buf.writeVarInt(msg.bz);
        buf.writeVarInt(msg.entityId);
        buf.writeUtf(msg.npcId == null ? "" : msg.npcId);
        buf.writeUtf(msg.locKey == null ? "" : msg.locKey);
        buf.writeDouble(msg.hitX);
        buf.writeDouble(msg.hitY);
        buf.writeDouble(msg.hitZ);
        buf.writeDouble(msg.distance);
    }

    public static LookReportPacket decode(FriendlyByteBuf buf) {
        return new LookReportPacket(
                buf.readByte(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readUtf(),
                buf.readUtf(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readDouble()
        );
    }

    public static void handle(LookReportPacket msg, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context c = ctx.get();
        c.enqueueWork(() -> {
            ServerPlayer player = c.getSender();
            if (player != null) {
                LookManager.onClientReport(player, msg);
            }
        });
        c.setPacketHandled(true);
    }
}
