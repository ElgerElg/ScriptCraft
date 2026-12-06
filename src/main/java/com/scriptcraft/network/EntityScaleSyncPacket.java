package com.scriptcraft.network;

import com.scriptcraft.script.runtime.EntityScaleData;
import com.scriptcraft.script.runtime.EntityScaleManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/** Синхронизация масштаба, визуала и кастомного хитбокса сущностей/игроков с сервера на клиентов. */
public record EntityScaleSyncPacket(byte mode, Map<UUID, EntityScaleData> entries, UUID targetUuid) {
    public static final byte REPLACE_ALL = 0;
    public static final byte UPSERT = 1;
    public static final byte REMOVE = 2;

    public static void encode(EntityScaleSyncPacket pkt, FriendlyByteBuf buf) {
        buf.writeByte(pkt.mode);
        buf.writeUUID(pkt.targetUuid);
        buf.writeVarInt(pkt.entries.size());
        for (Map.Entry<UUID, EntityScaleData> e : pkt.entries.entrySet()) {
            buf.writeUUID(e.getKey());
            e.getValue().write(buf);
        }
    }

    public static EntityScaleSyncPacket decode(FriendlyByteBuf buf) {
        byte mode = buf.readByte();
        UUID target = buf.readUUID();
        int n = Math.max(0, Math.min(4096, buf.readVarInt()));
        Map<UUID, EntityScaleData> map = new LinkedHashMap<>(n);
        for (int i = 0; i < n; i++) {
            map.put(buf.readUUID(), EntityScaleData.read(buf));
        }
        return new EntityScaleSyncPacket(mode, map, target);
    }

    public static void handle(EntityScaleSyncPacket pkt, Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> EntityScaleManager.applyClientSync(pkt));
        ctx.get().setPacketHandled(true);
    }
}
