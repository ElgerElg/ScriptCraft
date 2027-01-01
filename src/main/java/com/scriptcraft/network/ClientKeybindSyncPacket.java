package com.scriptcraft.network;

import com.scriptcraft.script.runtime.KeybindManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Клиент -> сервер: живая синхронизация всех биндов игрока (ванильных, модовых и кастомных) при входе и при смене в «Управлении». */
public record ClientKeybindSyncPacket(List<Entry> entries) {
    public record Entry(String id, String display, String shortName, String code) {}

    public static void encode(ClientKeybindSyncPacket pkt, FriendlyByteBuf buf) {
        List<Entry> list = pkt.entries == null ? List.of() : pkt.entries;
        int n = Math.min(2048, list.size());
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            Entry e = list.get(i);
            buf.writeUtf(e.id == null ? "" : e.id, 160);
            buf.writeUtf(e.display == null ? "" : e.display, 128);
            buf.writeUtf(e.shortName == null ? "" : e.shortName, 64);
            buf.writeUtf(e.code == null ? "" : e.code, 128);
        }
    }

    public static ClientKeybindSyncPacket decode(FriendlyByteBuf buf) {
        int n = Math.min(2048, Math.max(0, buf.readVarInt()));
        List<Entry> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new Entry(
                    buf.readUtf(160),
                    buf.readUtf(128),
                    buf.readUtf(64),
                    buf.readUtf(128)
            ));
        }
        return new ClientKeybindSyncPacket(list);
    }

    public static void handle(ClientKeybindSyncPacket pkt, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer sender = ctx.get().getSender();
        ctx.get().enqueueWork(() -> {
            if (sender != null) {
                KeybindManager.updatePlayerKeybinds(sender, pkt.entries());
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
