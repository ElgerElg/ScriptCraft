package com.scriptcraft.network;

import com.scriptcraft.screen.WorldScreenEntry;
import com.scriptcraft.screen.WorldScreenManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Сетевые пакеты мировых интерактивных 3D-экранов (синхронизация S->C и клик по элементу C->S). */
public final class WorldScreenPacket {
    private WorldScreenPacket() {
    }

    public record Sync(byte mode, List<WorldScreenEntry> entries, String targetId) {
        public static final byte REPLACE_ALL = 0;
        public static final byte UPSERT = 1;
        public static final byte REMOVE = 2;
        public static final byte CLEAR_ALL = 3;

        public static void encode(Sync pkt, FriendlyByteBuf buf) {
            buf.writeByte(pkt.mode);
            buf.writeUtf(pkt.targetId, 128);
            buf.writeVarInt(pkt.entries.size());
            for (WorldScreenEntry e : pkt.entries) {
                e.write(buf);
            }
        }

        public static Sync decode(FriendlyByteBuf buf) {
            byte mode = buf.readByte();
            String tid = buf.readUtf(128);
            int n = Math.max(0, Math.min(512, buf.readVarInt()));
            List<WorldScreenEntry> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                list.add(WorldScreenEntry.read(buf));
            }
            return new Sync(mode, list, tid);
        }

        public static void handle(Sync pkt, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() ->
                    DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.scriptcraft.client.ClientWorldScreens.applySync(pkt)));
            ctx.get().setPacketHandled(true);
        }
    }

    public record Interact(String screenId, int elementIndex, String newValue) {
        public static void encode(Interact pkt, FriendlyByteBuf buf) {
            buf.writeUtf(pkt.screenId, 128);
            buf.writeVarInt(pkt.elementIndex);
            buf.writeUtf(pkt.newValue == null ? "" : pkt.newValue, 128);
        }

        public static Interact decode(FriendlyByteBuf buf) {
            return new Interact(buf.readUtf(128), buf.readVarInt(), buf.readUtf(128));
        }

        public static void handle(Interact pkt, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer sender = ctx.get().getSender();
            ctx.get().enqueueWork(() -> {
                if (sender != null) {
                    WorldScreenManager.handleInteraction(sender, pkt.screenId, pkt.elementIndex, pkt.newValue);
                }
            });
            ctx.get().setPacketHandled(true);
        }
    }
}
