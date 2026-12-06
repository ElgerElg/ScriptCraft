package com.scriptcraft.network;

import com.scriptcraft.client.ClientColoredLights;
import com.scriptcraft.script.runtime.ColoredLightManager.LightEntry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Сервер -> клиент: синхронизация скриптовых цветных источников света (RGB).
 */
public record ColoredLightPacket(Op op, String id, List<LightEntry> entries) {
    public enum Op {
        UPSERT, REMOVE, CLEAR_ALL, SYNC_ALL
    }

    public static ColoredLightPacket upsert(LightEntry entry) {
        return new ColoredLightPacket(Op.UPSERT, entry.id(), List.of(entry));
    }

    public static ColoredLightPacket remove(String id) {
        return new ColoredLightPacket(Op.REMOVE, id, List.of());
    }

    public static ColoredLightPacket clearAll() {
        return new ColoredLightPacket(Op.CLEAR_ALL, "", List.of());
    }

    public static ColoredLightPacket syncAll(List<LightEntry> all) {
        return new ColoredLightPacket(Op.SYNC_ALL, "", all);
    }

    public static void encode(ColoredLightPacket msg, FriendlyByteBuf buf) {
        buf.writeEnum(msg.op);
        buf.writeUtf(msg.id == null ? "" : msg.id);
        buf.writeVarInt(msg.entries.size());
        for (LightEntry e : msg.entries) {
            buf.writeUtf(e.id());
            buf.writeUtf(e.worldKey());
            buf.writeDouble(e.x());
            buf.writeDouble(e.y());
            buf.writeDouble(e.z());
            buf.writeVarInt(e.entityId());
            buf.writeInt(e.colorRgb());
            buf.writeFloat(e.radius());
            buf.writeFloat(e.intensity());
        }
    }

    public static ColoredLightPacket decode(FriendlyByteBuf buf) {
        Op op = buf.readEnum(Op.class);
        String id = buf.readUtf();
        int n = Math.max(0, Math.min(2048, buf.readVarInt()));
        List<LightEntry> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new LightEntry(
                    buf.readUtf(),
                    buf.readUtf(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readVarInt(),
                    buf.readInt(),
                    buf.readFloat(),
                    buf.readFloat()
            ));
        }
        return new ColoredLightPacket(op, id, list);
    }

    public static void handle(ColoredLightPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientColoredLights.handlePacket(msg));
        ctx.get().setPacketHandled(true);
    }
}
