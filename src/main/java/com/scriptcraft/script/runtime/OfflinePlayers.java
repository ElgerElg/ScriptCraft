package com.scriptcraft.script.runtime;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Кэш известных профилей игроков сервера (usercache.json + заходившие за сессию + бан-лист)
 * для аргумента {@code <offline player>}, таб-комплита оффлайн-ников и {@code parsed as offline player}.
 */
public final class OfflinePlayers {
    private static final Pattern VALID_NICK = Pattern.compile("^[A-Za-z0-9_]{3,16}$");
    private static final Map<String, Ref> KNOWN = new ConcurrentHashMap<>();
    private static volatile long lastCacheMtime = -1L;
    private static volatile Path lastCachePath;

    public record Ref(UUID uuid, String name) {
        @Override
        public String toString() {
            return name;
        }
    }

    private OfflinePlayers() {
    }

    /** Запоминает профиль игрока при входе/выходе, не дожидаясь сброса usercache.json на диск. */
    public static void remember(@Nullable ServerPlayer player) {
        if (player == null) {
            return;
        }
        String name = player.getGameProfile().getName();
        UUID uuid = player.getUUID();
        if (name != null && !name.isBlank() && uuid != null) {
            KNOWN.put(name.toLowerCase(Locale.ROOT), new Ref(uuid, name));
        }
    }

    /** Синхронизирует память с usercache.json (перечитывает файл только при изменении mtime). */
    public static void refresh(@Nullable MinecraftServer server) {
        if (server == null) {
            return;
        }
        for (ServerPlayer online : server.getPlayerList().getPlayers()) {
            remember(online);
        }
        try {
            for (String bannedName : server.getPlayerList().getBans().getUserList()) {
                if (bannedName != null && !bannedName.isBlank()) {
                    KNOWN.putIfAbsent(bannedName.toLowerCase(Locale.ROOT), new Ref(offlineUuid(bannedName), bannedName));
                }
            }
        } catch (RuntimeException ignored) {
        }
        try {
            Path cacheFile = server.getServerDirectory().toPath().resolve("usercache.json");
            if (!Files.isRegularFile(cacheFile)) {
                return;
            }
            long mtime = Files.getLastModifiedTime(cacheFile).toMillis();
            if (mtime == lastCacheMtime && cacheFile.equals(lastCachePath)) {
                return;
            }
            String json = Files.readString(cacheFile, StandardCharsets.UTF_8);
            JsonElement root = JsonParser.parseString(json);
            if (root.isJsonArray()) {
                JsonArray arr = root.getAsJsonArray();
                for (JsonElement el : arr) {
                    if (!el.isJsonObject()) continue;
                    JsonObject obj = el.getAsJsonObject();
                    JsonElement nEl = obj.get("name");
                    JsonElement uEl = obj.get("uuid");
                    if (nEl == null || !nEl.isJsonPrimitive()) continue;
                    String name = nEl.getAsString().strip();
                    if (name.isEmpty()) continue;
                    UUID uuid = null;
                    if (uEl != null && uEl.isJsonPrimitive()) {
                        try {
                            uuid = UUID.fromString(uEl.getAsString().strip());
                        } catch (IllegalArgumentException ignored) {
                        }
                    }
                    if (uuid == null) {
                        uuid = offlineUuid(name);
                    }
                    KNOWN.put(name.toLowerCase(Locale.ROOT), new Ref(uuid, name));
                }
            }
            lastCacheMtime = mtime;
            lastCachePath = cacheFile;
        } catch (Exception ignored) {
        }
    }

    /** Возвращает список ников известных игроков, которые сейчас ОФФЛАЙН (не в сети). */
    public static List<String> offlineNames(@Nullable MinecraftServer server) {
        if (server == null) {
            return List.of();
        }
        refresh(server);
        List<String> out = new ArrayList<>();
        for (Ref ref : KNOWN.values()) {
            if (server.getPlayerList().getPlayerByName(ref.name()) == null) {
                out.add(ref.name());
            }
        }
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    /**
     * Возвращает список всех известных ников (сначала онлайн-игроки, затем оффлайн из кэша/usercache/банов)
     * для Tab-подсказок аргумента {@code <offline player>}.
     */
    public static List<String> allKnownNames(@Nullable MinecraftServer server) {
        if (server == null) {
            return List.of();
        }
        refresh(server);
        List<String> online = new ArrayList<>();
        List<String> offline = new ArrayList<>();
        for (Ref ref : KNOWN.values()) {
            if (server.getPlayerList().getPlayerByName(ref.name()) != null) {
                online.add(ref.name());
            } else {
                offline.add(ref.name());
            }
        }
        online.sort(String.CASE_INSENSITIVE_ORDER);
        offline.sort(String.CASE_INSENSITIVE_ORDER);
        List<String> out = new ArrayList<>(online.size() + offline.size());
        out.addAll(online);
        out.addAll(offline);
        return out;
    }

    /** Проверяет, находится ли игрок с таким ником сейчас онлайн. */
    public static boolean isOnline(@Nullable MinecraftServer server, @Nullable String rawName) {
        if (server == null || rawName == null || rawName.isBlank()) {
            return false;
        }
        return server.getPlayerList().getPlayerByName(rawName.strip()) != null;
    }

    /**
     * Разбор значения для {@code <expr> parsed as offline player}:
     * возвращает профиль с реальным UUID (если игрок онлайн или есть в usercache.json),
     * либо стандартный OfflinePlayer-профиль для корректного ника Minecraft (3..16 символов a-zA-Z0-9_).
     * Для некорректных строк, пробелов или {@code <none>} возвращает {@code null}.
     */
    @Nullable
    public static Ref parseOfflinePlayer(@Nullable MinecraftServer server, @Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String clean = raw.strip();
        if (clean.isEmpty() || clean.equals("<none>")) {
            return null;
        }
        if (server != null) {
            refresh(server);
            ServerPlayer online = server.getPlayerList().getPlayerByName(clean);
            if (online != null) {
                return new Ref(online.getUUID(), online.getGameProfile().getName());
            }
            try {
                UUID byId = UUID.fromString(clean);
                ServerPlayer onlineId = server.getPlayerList().getPlayer(byId);
                if (onlineId != null) {
                    return new Ref(onlineId.getUUID(), onlineId.getGameProfile().getName());
                }
                for (Ref r : KNOWN.values()) {
                    if (r.uuid().equals(byId)) {
                        return r;
                    }
                }
            } catch (IllegalArgumentException ignored) {
            }
            Ref cached = KNOWN.get(clean.toLowerCase(Locale.ROOT));
            if (cached != null) {
                return cached;
            }
        }
        if (VALID_NICK.matcher(clean).matches()) {
            return new Ref(offlineUuid(clean), clean);
        }
        return null;
    }

    /**
     * Разбор строго оффлайн-игрока для аргумента команды {@code <offline player>}:
     * если игрок сейчас в сети — возвращает {@code null}.
     */
    @Nullable
    public static Ref resolveStrictlyOffline(@Nullable MinecraftServer server, @Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String clean = raw.strip();
        if (clean.isEmpty() || clean.equals("<none>")) {
            return null;
        }
        if (isOnline(server, clean)) {
            return null;
        }
        return parseOfflinePlayer(server, clean);
    }

    public static UUID offlineUuid(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }
}
