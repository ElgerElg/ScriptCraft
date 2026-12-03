package com.scriptcraft.network;

import com.scriptcraft.resources.ResourceSync;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Клиент -> сервер: "пришли мне эти файлы" (автоматически режется на части <= 16 КБ под лимит C2S 32767 байт). */
public record ResourceRequestPacket(List<String> paths) {
    /** Безопасный потолок одного пакета клиент->сервер (ванильный лимит ServerboundCustomPayloadPacket = 32767 байт). */
    public static final int MAX_C2S_BYTES = 16_000;

    public static void sendChunkedToServer(List<String> allPaths) {
        if (allPaths == null || allPaths.isEmpty()) {
            return;
        }
        List<String> batch = new ArrayList<>();
        int currentBytes = 8;
        for (String p : allPaths) {
            if (p == null || p.isEmpty()) continue;
            int entryBytes = p.getBytes(StandardCharsets.UTF_8).length + 4;
            if (!batch.isEmpty() && currentBytes + entryBytes > MAX_C2S_BYTES) {
                ModNetwork.sendToServer(new ResourceRequestPacket(List.copyOf(batch)));
                batch.clear();
                currentBytes = 8;
            }
            batch.add(p);
            currentBytes += entryBytes;
        }
        if (!batch.isEmpty()) {
            ModNetwork.sendToServer(new ResourceRequestPacket(List.copyOf(batch)));
        }
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(paths.size());
        for (String p : paths) {
            buf.writeUtf(p, ResourceManifestPacket.MAX_PATH);
        }
    }

    public static ResourceRequestPacket decode(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > ResourceManifestPacket.MAX_ENTRIES) {
            throw new IllegalArgumentException("Too many requested resources: " + count);
        }
        List<String> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(buf.readUtf(ResourceManifestPacket.MAX_PATH));
        }
        return new ResourceRequestPacket(list);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player != null) {
            ResourceSync.handleRequest(player, paths);
        }
        ctx.get().setPacketHandled(true);
    }
}
