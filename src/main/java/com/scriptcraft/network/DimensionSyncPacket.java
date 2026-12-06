package com.scriptcraft.network;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Добавляет или удаляет динамическое измерение в клиентском списке ClientPacketListener.levels() без перезахода. */
public record DimensionSyncPacket(ResourceLocation dimensionId, boolean added) {
    public static void encode(DimensionSyncPacket pkt, FriendlyByteBuf buf) {
        buf.writeResourceLocation(pkt.dimensionId);
        buf.writeBoolean(pkt.added);
    }

    public static DimensionSyncPacket decode(FriendlyByteBuf buf) {
        return new DimensionSyncPacket(buf.readResourceLocation(), buf.readBoolean());
    }

    public static void handle(DimensionSyncPacket pkt, Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> applyOnClient(pkt));
        ctx.get().setPacketHandled(true);
    }

    private static void applyOnClient(DimensionSyncPacket pkt) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.getConnection() == null) {
            return;
        }
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, pkt.dimensionId);
        if (pkt.added) {
            mc.getConnection().levels().add(key);
        } else {
            mc.getConnection().levels().remove(key);
        }
    }
}
