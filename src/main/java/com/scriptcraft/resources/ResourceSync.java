package com.scriptcraft.resources;

import com.scriptcraft.ScriptCraft;
import com.scriptcraft.config.ScriptCraftConfig;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.ResourceChunkPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Раздача ресурсов клиентам по сетевому каналу мода (без ванильного серверного ресурспака и без запроса):
 * 1) при входе сервер шлёт манифест (путь + SHA-1);
 * 2) клиент просит только недостающие/изменённые файлы;
 * 3) сервер отправляет их кусками — несколько кусков за тик на игрока, чтобы не забивать соединение.
 * Все методы вызываются в главном потоке сервера.
 */
public final class ResourceSync {
    /** Сколько байт максимум отправлять одному игроку за тик (~5 МБ/с при 20 TPS, с учётом Netty backpressure). */
    private static final int BYTES_PER_TICK = 256 * 1024;
    /** Пауза после входа игрока (в тиках), чтобы ванильные чанки спавна и пакеты игроков ушли первыми без очереди. */
    private static final int LOGIN_MANIFEST_DELAY_TICKS = 20;

    private static final Map<UUID, ArrayDeque<ResourceChunkPacket>> QUEUES = new HashMap<>();
    private static final Map<UUID, Integer> PENDING_LOGIN_MANIFEST = new HashMap<>();

    private ResourceSync() {
    }

    /** Старт сервера: строим индекс и при необходимости подавляем лишний запрос ванильного resource-pack. */
    public static void onServerStarting(MinecraftServer server) {
        QUEUES.clear();
        PENDING_LOGIN_MANIFEST.clear();
        ResourceIndex.rescan();
        com.scriptcraft.registry.GeoHitboxExtractor.invalidateCache();
        if (ScriptCraftConfig.syncResourcesToClients()
                && ClientResourceVault.MODE_ENCRYPTED.equals(ScriptCraftConfig.resourceCacheMode())) {
            ClientResourceVault.serverVaultKey();
        }
        if (ScriptCraftConfig.syncResourcesToClients() && ScriptCraftConfig.disableVanillaResourcePackPrompt()) {
            suppressVanillaServerResourcePack(server);
        }
    }

    private static void suppressVanillaServerResourcePack(MinecraftServer server) {
        if (!(server instanceof net.minecraft.server.dedicated.DedicatedServer dedicated)) {
            return;
        }
        if (dedicated.getServerResourcePack().isEmpty()) {
            return;
        }
        try {
            for (java.lang.reflect.Field f : net.minecraft.server.dedicated.DedicatedServer.class.getDeclaredFields()) {
                if (f.getType() == net.minecraft.server.dedicated.DedicatedServerSettings.class) {
                    f.setAccessible(true);
                    var settings = (net.minecraft.server.dedicated.DedicatedServerSettings) f.get(dedicated);
                    var curProps = settings.getProperties();
                    for (java.lang.reflect.Field pf : net.minecraft.server.dedicated.Settings.class.getDeclaredFields()) {
                        if (pf.getType() == java.util.Properties.class) {
                            pf.setAccessible(true);
                            var rawCopy = new java.util.Properties();
                            rawCopy.putAll((java.util.Properties) pf.get(curProps));
                            rawCopy.setProperty("resource-pack", "");
                            rawCopy.setProperty("resource-pack-sha1", "");
                            rawCopy.setProperty("require-resource-pack", "false");
                            var cleaned = new net.minecraft.server.dedicated.DedicatedServerProperties(rawCopy);
                            for (java.lang.reflect.Field sf : net.minecraft.server.dedicated.DedicatedServerSettings.class.getDeclaredFields()) {
                                if (sf.getType() == net.minecraft.server.dedicated.DedicatedServerProperties.class) {
                                    sf.setAccessible(true);
                                    sf.set(settings, cleaned);
                                    ScriptCraft.LOGGER.info("[ScriptCraft] Отключён лишний ванильный запрос серверного ресурспака (ресурсы синхронизируются через кэш ScriptCraft)");
                                    return;
                                }
                            }
                        }
                    }
                }
            }
        } catch (Throwable t) {
            ScriptCraft.LOGGER.debug("[ScriptCraft] Не удалось очистить serverResourcePackInfo: {}", t.toString());
        }
    }

    public static void onServerStopped() {
        QUEUES.clear();
        PENDING_LOGIN_MANIFEST.clear();
        com.scriptcraft.script.runtime.ResourceStateTracker.clear();
    }

    /**
     * Вход игрока: откладываем отправку манифеста на 20 тиков (~1 сек), чтобы пакеты чанков вокруг спавна
     * и пакеты видимости других игроков ушли мгновенно и не ждали в очереди за мегабайтами ресурсов.
     */
    public static void onLogin(ServerPlayer player) {
        if (ScriptCraftConfig.syncResourcesToClients()) {
            MinecraftServer srv = player.getServer();
            if (srv != null && !srv.isSingleplayerOwner(player.getGameProfile())) {
                int delay = ResourcePriorities.hasAnyPriority() ? 4 : LOGIN_MANIFEST_DELAY_TICKS;
                PENDING_LOGIN_MANIFEST.put(player.getUUID(), srv.getTickCount() + delay);
            } else {
                com.scriptcraft.network.ResourceManifestPacket.sendChunkedToClient(player, ResourceIndex.manifestEntries());
            }
        }
    }

    public static void onLogout(ServerPlayer player) {
        QUEUES.remove(player.getUUID());
        PENDING_LOGIN_MANIFEST.remove(player.getUUID());
        com.scriptcraft.script.runtime.ResourceStateTracker.remove(player.getUUID());
    }

    /**
     * /sc reload resources: перечитать папку и разослать новый манифест всем онлайн-игрокам
     * (каждый клиент докачает только изменённое).
     * @return null при успехе или текст ошибки
     */
    public static String reloadAndPush(MinecraftServer server) {
        String error = ResourceIndex.rescan();
        com.scriptcraft.registry.GeoHitboxExtractor.invalidateCache();
        QUEUES.clear(); // старые куски могли устареть
        if (ScriptCraftConfig.syncResourcesToClients()) {
            var all = ResourceIndex.manifestEntries();
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                com.scriptcraft.network.ResourceManifestPacket.sendChunkedToClient(p, all);
            }
        }
        return error;
    }

    /** Запрос файлов от клиента: ставим их куски в очередь. Неизвестные пути молча игнорируются. */
    public static void handleRequest(ServerPlayer player, List<String> paths) {
        if (!ScriptCraftConfig.syncResourcesToClients()) {
            return;
        }
        int chunkSize = Math.min(ResourceChunkPacket.MAX_CHUNK, ScriptCraftConfig.resourceChunkSizeKb() * 1024);
        ArrayDeque<ResourceChunkPacket> queue = QUEUES.computeIfAbsent(player.getUUID(), u -> new ArrayDeque<>());
        Map<String, ResourceIndex.Entry> index = ResourceIndex.entries();
        int files = 0;
        long totalReqBytes = 0L;
        String firstFile = "";
        java.util.List<ResourceIndex.Entry> ordered = new java.util.ArrayList<>();
        for (String path : new LinkedHashSet<>(paths)) {
            ResourceIndex.Entry e = index.get(path);
            if (e != null) {
                ordered.add(e);
            }
        }
        // Гарантируем отправку приоритетных файлов (экраны загрузки, иконки, шрифты) строго первыми!
        ordered.sort((a, b) -> Integer.compare(b.priority(), a.priority()));
        for (ResourceIndex.Entry e : ordered) {
            files++;
            byte[] data = e.data();
            totalReqBytes += data.length;
            if (firstFile.isEmpty()) {
                firstFile = e.path();
            }
            if (data.length == 0) {
                queue.add(new ResourceChunkPacket(e.path(), e.sha1(), 0, 0, new byte[0]));
                continue;
            }
            for (int off = 0; off < data.length; off += chunkSize) {
                int len = Math.min(chunkSize, data.length - off);
                byte[] part = new byte[len];
                System.arraycopy(data, off, part, 0, len);
                queue.add(new ResourceChunkPacket(e.path(), e.sha1(), data.length, off, part));
            }
        }
        if (files > 0) {
            com.scriptcraft.script.runtime.ResourceStateTracker.onServerRequestStarted(player, files, totalReqBytes, firstFile);
            ScriptCraft.LOGGER.info("[ScriptCraft] {} получает ресурсов: {} файлов", player.getGameProfile().getName(), files);
        }
    }

    /** Каждый тик сервера: отправляем отложенные манифесты входа и следующую порцию кусков с контролем буфера Netty. */
    public static void tick(MinecraftServer server) {
        if (!PENDING_LOGIN_MANIFEST.isEmpty()) {
            int nowTick = server.getTickCount();
            Iterator<Map.Entry<UUID, Integer>> mit = PENDING_LOGIN_MANIFEST.entrySet().iterator();
            List<com.scriptcraft.network.ResourceManifestPacket.Entry> manifest = null;
            while (mit.hasNext()) {
                Map.Entry<UUID, Integer> me = mit.next();
                ServerPlayer mp = server.getPlayerList().getPlayer(me.getKey());
                if (mp == null) {
                    mit.remove();
                    continue;
                }
                if (nowTick >= me.getValue() && isChannelWritable(mp)) {
                    mit.remove();
                    if (ScriptCraftConfig.syncResourcesToClients()) {
                        if (manifest == null) {
                            manifest = ResourceIndex.manifestEntries();
                        }
                        com.scriptcraft.network.ResourceManifestPacket.sendChunkedToClient(mp, manifest);
                    }
                }
            }
        }
        if (QUEUES.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<UUID, ArrayDeque<ResourceChunkPacket>>> it = QUEUES.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, ArrayDeque<ResourceChunkPacket>> entry = it.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            ArrayDeque<ResourceChunkPacket> queue = entry.getValue();
            if (player == null || queue.isEmpty()) {
                it.remove();
                continue;
            }
            // Если сетевой буфер игрока переполнен (медленный интернет), ждём освобождения сокета,
            // чтобы никогда не блокировать загрузку чанков мира, видимость игроков и KeepAlive!
            if (!isChannelWritable(player)) {
                continue;
            }
            int sent = 0;
            while (!queue.isEmpty() && (sent == 0 || sent + queue.peek().data().length <= BYTES_PER_TICK)) {
                ResourceChunkPacket packet = queue.poll();
                sent += Math.max(1, packet.data().length);
                ModNetwork.sendTo(player, packet);
                if (!isChannelWritable(player)) {
                    break;
                }
            }
        }
    }

    private static boolean isChannelWritable(ServerPlayer player) {
        if (player == null || player.connection == null || player.connection.connection == null) {
            return false;
        }
        if (!player.connection.connection.isConnected()) {
            return false;
        }
        io.netty.channel.Channel ch = player.connection.connection.channel();
        return ch == null || ch.isWritable();
    }
}
