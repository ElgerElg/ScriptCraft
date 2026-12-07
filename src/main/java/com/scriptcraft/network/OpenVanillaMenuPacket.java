package com.scriptcraft.network;

import com.scriptcraft.client.ClientMenus;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Сервер -> клиент: открыть ванильный экран напрямую (с обходом одноразового перехвата on open). */
public record OpenVanillaMenuPacket(String menu) {
    public static void encode(OpenVanillaMenuPacket packet, FriendlyByteBuf buf) {
        buf.writeUtf(packet.menu == null ? "" : packet.menu, 64);
    }

    public static OpenVanillaMenuPacket decode(FriendlyByteBuf buf) {
        return new OpenVanillaMenuPacket(buf.readUtf(64));
    }

    public static void handle(OpenVanillaMenuPacket packet, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() ->
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientMenus.openVanilla(packet.menu)));
        ctx.get().setPacketHandled(true);
    }
}
