package com.scriptcraft.network;

import com.scriptcraft.config.ScriptCraftConfig;
import com.scriptcraft.resources.ClientResourceVault;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Сервер -> клиент: список ресурсов сервера (путь + SHA-1 + размер), серверный лимит maxResourceSizeMb,
 * режим защиты кэша ({@code encrypted | plain | memory}) и сессионный AES-256 ключ (в части 0 при {@code encrypted}).
 * Автоматически разбивается на части по <= 3000 записей (~330 КБ), чтобы никогда не превысить S2C лимит 1 МБ.
 */
public record ResourceManifestPacket(
        int partIndex, int partTotal, List<Entry> entries, int maxResourceSizeMb,
        String cacheMode, byte[] vaultKey
) {
    /** Максимум файлов в общем индексе ресурсов сервера. */
    public static final int MAX_ENTRIES = 100_000;
    /** Максимум записей в одной сетевой пачке манифеста (~330 КБ << 1 МБ). */
    public static final int ENTRIES_PER_PART = 3000;
    public static final int MAX_PATH = 256;

    public ResourceManifestPacket(List<Entry> entries) {
        this(0, 1, entries, ScriptCraftConfig.maxResourceSizeMb(), ScriptCraftConfig.resourceCacheMode(), new byte[0]);
    }

    public ResourceManifestPacket(int partIndex, int partTotal, List<Entry> entries) {
        this(partIndex, partTotal, entries, ScriptCraftConfig.maxResourceSizeMb(), ScriptCraftConfig.resourceCacheMode(), new byte[0]);
    }

    /** @param path путь от корня ресурсов: assets/<ns>/... */
    public record Entry(String path, String sha1, int size, int priority) {
        public Entry(String path, String sha1, int size) {
            this(path, sha1, size, 0);
        }
    }

    public static void sendChunkedToClient(ServerPlayer player, List<Entry> allEntries) {
        if (player == null) return;
        int serverMaxMb = ScriptCraftConfig.maxResourceSizeMb();
        String mode = ClientResourceVault.normalizeMode(ScriptCraftConfig.resourceCacheMode());
        byte[] key = ClientResourceVault.MODE_ENCRYPTED.equals(mode)
                ? ClientResourceVault.serverVaultKey()
                : new byte[0];
        if (allEntries == null || allEntries.isEmpty()) {
            ModNetwork.sendTo(player, new ResourceManifestPacket(0, 1, List.of(), serverMaxMb, mode, key));
            return;
        }
        int total = (allEntries.size() + ENTRIES_PER_PART - 1) / ENTRIES_PER_PART;
        for (int i = 0; i < total; i++) {
            int from = i * ENTRIES_PER_PART;
            int to = Math.min(allEntries.size(), from + ENTRIES_PER_PART);
            // Ключ отправляем только в части 0 — меньше трафика и лишних копий
            ModNetwork.sendTo(player, new ResourceManifestPacket(
                    i, total, allEntries.subList(from, to), serverMaxMb, mode, i == 0 ? key : new byte[0]));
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
            buf.writeVarInt(Math.max(0, e.priority()));
        }
        buf.writeVarInt(maxResourceSizeMb);
        buf.writeUtf(cacheMode == null ? ClientResourceVault.MODE_ENCRYPTED : cacheMode, 16);
        byte[] k = vaultKey == null ? new byte[0] : vaultKey;
        buf.writeByteArray(k);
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
            list.add(new Entry(buf.readUtf(MAX_PATH), buf.readUtf(40), buf.readVarInt(), buf.readVarInt()));
        }
        int serverMaxMb = buf.isReadable() ? Math.max(1, Math.min(2048, buf.readVarInt())) : 0;
        String mode = buf.isReadable() ? buf.readUtf(16) : ClientResourceVault.MODE_PLAIN;
        byte[] key = buf.isReadable() ? buf.readByteArray(64) : new byte[0];
        return new ResourceManifestPacket(partIdx, partTot, list, serverMaxMb, mode, key);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.scriptcraft.client.ClientResources.onManifestPart(
                        partIndex, partTotal, entries, maxResourceSizeMb, cacheMode, vaultKey));
        ctx.get().setPacketHandled(true);
    }
}
