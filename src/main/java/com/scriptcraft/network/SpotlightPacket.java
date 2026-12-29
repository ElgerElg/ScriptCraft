package com.scriptcraft.network;

import com.scriptcraft.client.ClientSpotlights;
import com.scriptcraft.script.runtime.SpotlightManager.SpotlightEntry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Сервер -> клиент: синхронизация направленных источников света (фонарики, прожекторы, фары). */
public record SpotlightPacket(Op op, String id, List<SpotlightEntry> entries) {
    public enum Op {
        UPSERT, REMOVE, CLEAR_ALL, SYNC_ALL
    }

    public static SpotlightPacket upsert(SpotlightEntry entry) {
        return new SpotlightPacket(Op.UPSERT, entry.id(), List.of(entry));
    }

    public static SpotlightPacket remove(String id) {
        return new SpotlightPacket(Op.REMOVE, id, List.of());
    }

    public static SpotlightPacket clearAll() {
        return new SpotlightPacket(Op.CLEAR_ALL, "", List.of());
    }

    public static SpotlightPacket syncAll(List<SpotlightEntry> all) {
        return new SpotlightPacket(Op.SYNC_ALL, "", all);
    }

    public static void encode(SpotlightPacket msg, FriendlyByteBuf buf) {
        buf.writeEnum(msg.op);
        buf.writeUtf(msg.id == null ? "" : msg.id);
        buf.writeVarInt(msg.entries.size());
        for (SpotlightEntry e : msg.entries) {
            buf.writeUtf(e.id());
            buf.writeUtf(e.worldKey());
            buf.writeDouble(e.x());
            buf.writeDouble(e.y());
            buf.writeDouble(e.z());
            buf.writeVarInt(e.entityId());
            buf.writeByte(e.attachMode());
            buf.writeFloat(e.yaw());
            buf.writeFloat(e.pitch());
            buf.writeInt(e.colorRgb());
            buf.writeFloat(e.range());
            buf.writeFloat(e.angleDeg());
            buf.writeFloat(e.innerAngleDeg());
            buf.writeFloat(e.intensity());
            buf.writeFloat(e.spinSpeed());
            buf.writeFloat(e.flicker());
            buf.writeBoolean(e.beam());
            buf.writeFloat(e.beamAlpha());
            buf.writeUtf(e.viewerUuid() == null ? "" : e.viewerUuid());
        }
    }

    public static SpotlightPacket decode(FriendlyByteBuf buf) {
        Op op = buf.readEnum(Op.class);
        String id = buf.readUtf();
        int n = Math.max(0, Math.min(1024, buf.readVarInt()));
        List<SpotlightEntry> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new SpotlightEntry(
                    buf.readUtf(),
                    buf.readUtf(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readVarInt(),
                    buf.readByte(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readInt(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readBoolean(),
                    buf.readFloat(),
                    buf.readUtf()
            ));
        }
        return new SpotlightPacket(op, id, list);
    }

    public static void handle(SpotlightPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientSpotlights.handlePacket(msg));
        ctx.get().setPacketHandled(true);
    }
}
