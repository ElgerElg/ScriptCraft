package com.scriptcraft.network;

import com.scriptcraft.config.ScriptCraftConfig;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Сервер -> клиент: список ресурсов сервера (путь + SHA-1 + размер) + серверный лимит maxResourceSizeMb.
 * Автоматически разбивается на части по <= 3000 записей (~330 КБ), чтобы никогда не превысить S2C лимит 1 МБ.
 */
public record ResourceManifestPacket(int partIndex, int partTotal, List<Entry> entries, int maxResourceSizeMb) {
    /** Максимум файлов в общем индексе ресурсов сервера. */
    public static final int MAX_ENTRIES = 100_000;
    /** Максимум записей в одной сетевой пачке манифеста (~330 КБ << 1 МБ). */
    public static final int ENTRIES_PER_PART = 3000;
    public static final int MAX_PATH = 256;

    public ResourceManifestPacket(List<Entry> entries) {
        this(0, 1, entries, ScriptCraftConfig.maxResourceSizeMb());
    }

    public ResourceManifestPacket(int partIndex, int partTotal, List<Entry> entries) {
        this(partIndex, partTotal, entries, ScriptCraftConfig.maxResourceSizeMb());
    }

    /** @param path путь от корня ресурсов: assets/<ns>/... */
    public record Entry(String path, String sha1, int size) {
    }

    public static void sendChunkedToClient(ServerPlayer player, List<Entry> allEntries) {
        if (player == null) return;
        int serverMaxMb = ScriptCraftConfig.maxResourceSizeMb();
        if (allEntries == null || allEntries.isEmpty()) {
            ModNetwork.sendTo(player, new ResourceManifestPacket(0, 1, List.of(), serverMaxMb));
            return;
        }
        int total = (allEntries.size() + ENTRIES_PER_PART - 1) / ENTRIES_PER_PART;
        for (int i = 0; i < total; i++) {
            int from = i * ENTRIES_PER_PART;
            int to = Math.min(allEntries.size(), from + ENTRIES_PER_PART);
            ModNetwork.sendTo(player, new ResourceManifestPacket(i, total, allEntries.subList(from, to), serverMaxMb));
        }
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(partIndex);
        buf.writeVarInt(partTotal);
        buf.writeVarInt(entries.size());
        for (Entry e : entries) {
            buf.writeUtf(e.path(), MAX_PATH);
            buf.writeUtf(e.sha1(), 40);
            buf.writeVarInt(e.size());
        }
        buf.writeVarInt(maxResourceSizeMb);
    }

    public static ResourceManifestPacket decode(FriendlyByteBuf buf) {
        int partIdx = Math.max(0, buf.readVarInt());
        int partTot = Math.max(1, buf.readVarInt());
        int count = buf.readVarInt();
        if (count < 0 || count > ENTRIES_PER_PART + 64) {
            throw new IllegalArgumentException("Too many resource entries in manifest part: " + count);
        }
        List<Entry> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(new Entry(buf.readUtf(MAX_PATH), buf.readUtf(40), buf.readVarInt()));
        }
        int serverMaxMb = buf.isReadable() ? Math.max(1, Math.min(2048, buf.readVarInt())) : 0;
        return new ResourceManifestPacket(partIdx, partTot, list, serverMaxMb);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.scriptcraft.client.ClientResources.onManifestPart(partIndex, partTotal, entries, maxResourceSizeMb));
        ctx.get().setPacketHandled(true);
    }
}
