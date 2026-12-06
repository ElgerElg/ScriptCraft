package com.scriptcraft.network;

import com.scriptcraft.script.runtime.VehicleManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Клиент -> сервер: оси управления транспортом (WASD + Space), пока игрок сидит верхом на сущности. */
public record SteerPacket(float forward, float sideways, boolean jumping) {
    public static void encode(SteerPacket pkt, FriendlyByteBuf buf) {
        buf.writeFloat(pkt.forward);
        buf.writeFloat(pkt.sideways);
        buf.writeBoolean(pkt.jumping);
    }

    public static SteerPacket decode(FriendlyByteBuf buf) {
        return new SteerPacket(buf.readFloat(), buf.readFloat(), buf.readBoolean());
    }

    public static void handle(SteerPacket pkt, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer sender = ctx.get().getSender();
        ctx.get().enqueueWork(() -> {
            if (sender != null) {
                VehicleManager.handleSteerPacket(sender, pkt.forward, pkt.sideways, pkt.jumping);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
