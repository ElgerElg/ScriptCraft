package com.scriptcraft.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Сервер -> клиент: проиграть или остановить анимацию игрока (PlayerAnimator + Bendy-lib).
 * viewMode: 0 = только от 3-го лица (third_person), 1 = от 1-го и 3-го лица (all), 2 = только от 1-го лица (first_person).
 */
public record PlayerAnimPacket(boolean stop, UUID targetUuid, String animationId,
                               int viewMode, float speed, int fadeTicks) {
    public static final int VIEW_THIRD_PERSON = 0;
    public static final int VIEW_ALL = 1;
    public static final int VIEW_FIRST_PERSON = 2;

    public static PlayerAnimPacket play(UUID targetUuid, String animationId, boolean firstPerson, float speed, int fadeTicks) {
        return new PlayerAnimPacket(false, targetUuid, animationId == null ? "" : animationId,
                firstPerson ? VIEW_ALL : VIEW_THIRD_PERSON, speed, fadeTicks);
    }

    public static PlayerAnimPacket playWithMode(UUID targetUuid, String animationId, int viewMode, float speed, int fadeTicks) {
        return new PlayerAnimPacket(false, targetUuid, animationId == null ? "" : animationId,
                Math.max(0, Math.min(2, viewMode)), speed, fadeTicks);
    }

    public static PlayerAnimPacket stop(UUID targetUuid, int fadeTicks) {
        return new PlayerAnimPacket(true, targetUuid, "", VIEW_ALL, 1.0f, fadeTicks);
    }

    public boolean firstPerson() {
        return viewMode != VIEW_THIRD_PERSON;
    }

    public static void encode(PlayerAnimPacket p, FriendlyByteBuf buf) {
        buf.writeBoolean(p.stop);
        buf.writeUUID(p.targetUuid);
        buf.writeUtf(p.animationId, 256);
        buf.writeByte(p.viewMode);
        buf.writeFloat(p.speed);
        buf.writeVarInt(p.fadeTicks);
    }

    public static void decodeUnused() {
    }

    public static PlayerAnimPacket decode(FriendlyByteBuf buf) {
        return new PlayerAnimPacket(
                buf.readBoolean(),
                buf.readUUID(),
                buf.readUtf(256),
                buf.readByte(),
                buf.readFloat(),
                buf.readVarInt());
    }

    public static void handle(PlayerAnimPacket packet, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.scriptcraft.client.ClientPacketHandler.playerAnim(packet)));
        ctx.get().setPacketHandled(true);
    }
}
