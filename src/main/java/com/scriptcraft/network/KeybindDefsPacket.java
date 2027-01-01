package com.scriptcraft.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Сервер -> клиент: список пользовательских привязок из {@code define keybind} для регистрации в «Управлении». */
public record KeybindDefsPacket(List<Entry> entries) {
    public record Entry(
            String id,
            String name,
            String category,
            String defaultKey,
            boolean allowInGui,
            boolean watchPress,
            boolean watchRelease,
            boolean watchHold
    ) {}

    public static void encode(KeybindDefsPacket pkt, FriendlyByteBuf buf) {
        List<Entry> list = pkt.entries == null ? List.of() : pkt.entries;
        buf.writeVarInt(list.size());
        for (Entry e : list) {
            buf.writeUtf(e.id == null ? "" : e.id, 128);
            buf.writeUtf(e.name == null ? "" : e.name, 256);
            buf.writeUtf(e.category == null ? "ScriptCraft" : e.category, 256);
            buf.writeUtf(e.defaultKey == null ? "none" : e.defaultKey, 96);
            buf.writeBoolean(e.allowInGui);
            buf.writeBoolean(e.watchPress);
            buf.writeBoolean(e.watchRelease);
            buf.writeBoolean(e.watchHold);
        }
    }

    public static KeybindDefsPacket decode(FriendlyByteBuf buf) {
        int n = Math.min(512, Math.max(0, buf.readVarInt()));
        List<Entry> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new Entry(
                    buf.readUtf(128),
                    buf.readUtf(256),
                    buf.readUtf(256),
                    buf.readUtf(96),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readBoolean()
            ));
        }
        return new KeybindDefsPacket(list);
    }

    public static void handle(KeybindDefsPacket pkt, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> com.scriptcraft.client.ClientKeybinds.applyServerDefs(pkt.entries())));
        ctx.get().setPacketHandled(true);
    }
}
