package com.scriptcraft.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Сервер -> клиент: точная синхронизация поворота головы, взгляда и ТЕЛА (yBodyRot / yHeadRot)
 * игрока или сущности (v1.5.8).
 * Решает ванильный баг «перекрученного» тела после телепортации к локации с yaw/pitch и
 * перед запуском анимаций, а также поддерживает set yaw/pitch/body yaw/head yaw и lock/unlock body.
 */
public record BodyRotationPacket(
        UUID entityId,
        byte mode,
        float yaw,
        float pitch,
        float bodyYaw,
        float headYaw,
        byte flags
) {
    public static final byte MODE_SNAP_BODY = 0;
    public static final byte MODE_LOCK_BODY = 1;
    public static final byte MODE_UNLOCK_BODY = 2;
    public static final byte MODE_SET_ROT = 3;

    public static final byte FLAG_YAW = 1;
    public static final byte FLAG_PITCH = 2;
    public static final byte FLAG_BODY = 4;
    public static final byte FLAG_HEAD = 8;
    public static final byte FLAG_FOLLOW_LOOK = 16;

    public static BodyRotationPacket snapBody(UUID entityId, float bodyYaw) {
        return new BodyRotationPacket(entityId, MODE_SNAP_BODY, bodyYaw, 0f, bodyYaw, bodyYaw, (byte) (FLAG_BODY | FLAG_HEAD));
    }

    public static BodyRotationPacket lockBody(UUID entityId, float bodyYaw, boolean followLook) {
        byte f = followLook ? FLAG_FOLLOW_LOOK : FLAG_BODY;
        return new BodyRotationPacket(entityId, MODE_LOCK_BODY, 0f, 0f, bodyYaw, 0f, f);
    }

    public static BodyRotationPacket unlockBody(UUID entityId) {
        return new BodyRotationPacket(entityId, MODE_UNLOCK_BODY, 0f, 0f, 0f, 0f, (byte) 0);
    }

    public static BodyRotationPacket setRot(UUID entityId, float yaw, float pitch, float bodyYaw, float headYaw, byte flags) {
        return new BodyRotationPacket(entityId, MODE_SET_ROT, yaw, pitch, bodyYaw, headYaw, flags);
    }

    public static void sendToTrackingAndSelf(Entity entity, BodyRotationPacket packet) {
        if (entity == null || entity.level().isClientSide) return;
        ModNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> entity), packet);
    }

    public static void sendToPlayer(ServerPlayer player, BodyRotationPacket packet) {
        if (player == null) return;
        ModNetwork.sendTo(player, packet);
    }

    public static void encode(BodyRotationPacket p, FriendlyByteBuf buf) {
        buf.writeUUID(p.entityId);
        buf.writeByte(p.mode);
        buf.writeFloat(p.yaw);
        buf.writeFloat(p.pitch);
        buf.writeFloat(p.bodyYaw);
        buf.writeFloat(p.headYaw);
        buf.writeByte(p.flags);
    }

    public static BodyRotationPacket decode(FriendlyByteBuf buf) {
        return new BodyRotationPacket(
                buf.readUUID(),
                buf.readByte(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readByte()
        );
    }

    public static void handle(BodyRotationPacket packet, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() ->
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                        com.scriptcraft.client.ClientBodyRotationTracker.handlePacket(packet)));
        ctx.get().setPacketHandled(true);
    }
}
