package com.scriptcraft.network;

import com.scriptcraft.skin.PlayerSkinData;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Сервер -> клиент: синхронизация кастомных скинов игроков (полный снимок при входе + мгновенные дельты в онлайне).
 */
public record SkinSyncPacket(boolean fullSnapshot, Map<UUID, PlayerSkinData> updated, List<UUID> removed) {
    private static final int MAX_ENTRIES = 16384;

    public static SkinSyncPacket fullSnapshot(Map<UUID, PlayerSkinData> all) {
        return new SkinSyncPacket(true, all, List.of());
    }

    public static SkinSyncPacket update(Map<UUID, PlayerSkinData> updated, List<UUID> removed) {
        return new SkinSyncPacket(false, updated, removed);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(fullSnapshot);
        buf.writeVarInt(updated.size());
        for (Map.Entry<UUID, PlayerSkinData> e : updated.entrySet()) {
            buf.writeUUID(e.getKey());
            e.getValue().encode(buf);
        }
        buf.writeVarInt(removed.size());
        for (UUID id : removed) {
            buf.writeUUID(id);
        }
    }

    public static SkinSyncPacket decode(FriendlyByteBuf buf) {
        boolean full = buf.readBoolean();
        int uCount = Math.max(0, Math.min(MAX_ENTRIES, buf.readVarInt()));
        Map<UUID, PlayerSkinData> upd = new LinkedHashMap<>(uCount);
        for (int i = 0; i < uCount; i++) {
            UUID id = buf.readUUID();
            PlayerSkinData data = PlayerSkinData.decode(buf);
            upd.put(id, data);
        }
        int rCount = Math.max(0, Math.min(MAX_ENTRIES, buf.readVarInt()));
        List<UUID> rem = new ArrayList<>(rCount);
        for (int i = 0; i < rCount; i++) {
            rem.add(buf.readUUID());
        }
        return new SkinSyncPacket(full, upd, rem);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.scriptcraft.client.ClientSkinManager.onSyncPacket(fullSnapshot, updated, removed));
        ctx.get().setPacketHandled(true);
    }
}
