package com.scriptcraft.network;

import com.scriptcraft.client.ClientEntityVisibility;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Сервер -> клиент: снимок правил видимости неймтегов и теней сущностей/игроков (v1.5.9).
 */
public record EntityVisibilityPacket(
        boolean hideAllNametags,
        boolean hideAllPlayerNametags,
        boolean hideAllShadows,
        boolean hideAllPlayerShadows,
        Set<UUID> hiddenNametags,
        Set<UUID> shownNametags,
        Set<UUID> hiddenShadows,
        Set<UUID> shownShadows
) {
    public static void encode(EntityVisibilityPacket msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.hideAllNametags);
        buf.writeBoolean(msg.hideAllPlayerNametags);
        buf.writeBoolean(msg.hideAllShadows);
        buf.writeBoolean(msg.hideAllPlayerShadows);
        writeUuidSet(buf, msg.hiddenNametags);
        writeUuidSet(buf, msg.shownNametags);
        writeUuidSet(buf, msg.hiddenShadows);
        writeUuidSet(buf, msg.shownShadows);
    }

    public static EntityVisibilityPacket decode(FriendlyByteBuf buf) {
        boolean hideAllNt = buf.readBoolean();
        boolean hideAllPlNt = buf.readBoolean();
        boolean hideAllSh = buf.readBoolean();
        boolean hideAllPlSh = buf.readBoolean();
        Set<UUID> hidNt = readUuidSet(buf);
        Set<UUID> shwNt = readUuidSet(buf);
        Set<UUID> hidSh = readUuidSet(buf);
        Set<UUID> shwSh = readUuidSet(buf);
        return new EntityVisibilityPacket(hideAllNt, hideAllPlNt, hideAllSh, hideAllPlSh,
                hidNt, shwNt, hidSh, shwSh);
    }

    private static void writeUuidSet(FriendlyByteBuf buf, Set<UUID> set) {
        int n = Math.min(4096, set == null ? 0 : set.size());
        buf.writeVarInt(n);
        if (set == null || n == 0) return;
        int i = 0;
        for (UUID id : set) {
            if (i++ >= n) break;
            buf.writeUUID(id);
        }
    }

    private static Set<UUID> readUuidSet(FriendlyByteBuf buf) {
        int n = Math.max(0, Math.min(4096, buf.readVarInt()));
        Set<UUID> out = new HashSet<>(Math.max(4, n));
        for (int i = 0; i < n; i++) {
            out.add(buf.readUUID());
        }
        return out;
    }

    public static void handle(EntityVisibilityPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                ClientEntityVisibility.applySnapshot(msg)));
        ctx.setPacketHandled(true);
    }
}
