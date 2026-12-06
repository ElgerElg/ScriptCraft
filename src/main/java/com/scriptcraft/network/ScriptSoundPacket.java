package com.scriptcraft.network;

import com.scriptcraft.client.ClientScriptSound;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Сервер -> клиент: воспроизведение звука с плавным затуханием, {@code minVolume} и опциональной
 * привязкой к движущемуся игроку/энтити ({@code entityId >= 0}).
 */
public record ScriptSoundPacket(
        ResourceLocation soundId,
        double x,
        double y,
        double z,
        int entityId,
        float volume,
        float pitch,
        float minVolume,
        boolean positional
) {
    public static void encode(ScriptSoundPacket msg, FriendlyByteBuf buf) {
        buf.writeResourceLocation(msg.soundId);
        buf.writeDouble(msg.x);
        buf.writeDouble(msg.y);
        buf.writeDouble(msg.z);
        buf.writeVarInt(msg.entityId);
        buf.writeFloat(msg.volume);
        buf.writeFloat(msg.pitch);
        buf.writeFloat(msg.minVolume);
        buf.writeBoolean(msg.positional);
    }

    public static ScriptSoundPacket decode(FriendlyByteBuf buf) {
        return new ScriptSoundPacket(
                buf.readResourceLocation(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readVarInt(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readBoolean()
        );
    }

    public static void handle(ScriptSoundPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                ClientScriptSound.play(msg.soundId, msg.x, msg.y, msg.z,
                        msg.entityId, msg.volume, msg.pitch, msg.minVolume, msg.positional));
        ctx.get().setPacketHandled(true);
    }
}
