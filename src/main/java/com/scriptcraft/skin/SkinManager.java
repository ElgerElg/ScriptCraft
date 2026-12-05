package com.scriptcraft.skin;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.SkinSyncPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

/**
 * Серверный менеджер скинов игроков:
 * <ul>
 *     <li>сохраняет скины между перезаходами и рестартами сервера в {@code scriptcraft/skins.json};</li>
 *     <li>при входе нового игрока отправляет ему полный снимок скинов всех игроков (чтобы он сразу видел чужие скины корректно)
 *     и рассылает его сохранённый скин остальным онлайн-игрокам;</li>
 *     <li>при любом изменении скина/модели/слоёв/свечения/плаща мгновенно синхронизирует дельту всем онлайн-игрокам.</li>
 * </ul>
 */
public final class SkinManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Map<UUID, PlayerSkinData> SKINS = new ConcurrentHashMap<>();
    private static volatile boolean dirty = false;

    private SkinManager() {
    }

    private static Path skinsFile() {
        return ModPaths.root().resolve("skins.json");
    }

    public static void onServerStarting(MinecraftServer server) {
        SKINS.clear();
        dirty = false;
        Path file = skinsFile();
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            JsonElement parsed = JsonParser.parseString(raw);
            if (parsed.isJsonObject()) {
                JsonObject root = parsed.getAsJsonObject();
                JsonObject playersObj = root.has("players") && root.get("players").isJsonObject()
                        ? root.getAsJsonObject("players")
                        : root;
                for (Map.Entry<String, JsonElement> e : playersObj.entrySet()) {
                    try {
                        UUID uuid = UUID.fromString(e.getKey());
                        if (e.getValue().isJsonObject()) {
                            PlayerSkinData data = PlayerSkinData.fromJson(e.getValue().getAsJsonObject());
                            if (!data.isEmpty()) {
                                SKINS.put(uuid, data);
                            }
                        }
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
            ScriptCraft.LOGGER.info("[ScriptCraft] Загружено сохранённых скинов игроков: {}", SKINS.size());
        } catch (Exception e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось прочитать skins.json: {}", e.toString());
        }
    }

    public static void onServerStopping() {
        saveNow();
    }

    public static void onServerStopped() {
        saveNow();
        SKINS.clear();
        dirty = false;
    }

    public static void onLogin(ServerPlayer joining) {
        if (joining == null || joining.getServer() == null) return;
        // 1. Отправляем новичку все сохранённые/активные скины, чтобы он видел всех игроков корректно с первой секунды
        ModNetwork.sendTo(joining, SkinSyncPacket.fullSnapshot(new LinkedHashMap<>(SKINS)));
        // 2. Если у вошедшего игрока есть свой сохранённый скин — рассылаем его всем остальным онлайн-игрокам
        PlayerSkinData own = SKINS.get(joining.getUUID());
        if (own != null && !own.isEmpty()) {
            SkinSyncPacket delta = SkinSyncPacket.update(Map.of(joining.getUUID(), own), List.of());
            for (ServerPlayer other : joining.getServer().getPlayerList().getPlayers()) {
                if (other != joining) {
                    ModNetwork.sendTo(other, delta);
                }
            }
        }
    }

    public static PlayerSkinData get(UUID uuid) {
        if (uuid == null) return PlayerSkinData.EMPTY;
        return SKINS.getOrDefault(uuid, PlayerSkinData.EMPTY);
    }

    public static void set(@Nullable MinecraftServer server, UUID uuid, @Nullable PlayerSkinData data) {
        if (uuid == null) return;
        if (data == null || data.isEmpty()) {
            reset(server, uuid);
            return;
        }
        PlayerSkinData prev = SKINS.put(uuid, data);
        if (data.equals(prev)) {
            return;
        }
        dirty = true;
        saveNow();
        if (server != null) {
            SkinSyncPacket pkt = SkinSyncPacket.update(Map.of(uuid, data), List.of());
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                ModNetwork.sendTo(p, pkt);
            }
        }
    }

    public static void update(@Nullable MinecraftServer server, UUID uuid, UnaryOperator<PlayerSkinData> mutator) {
        if (uuid == null || mutator == null) return;
        PlayerSkinData cur = get(uuid);
        PlayerSkinData next = mutator.apply(cur);
        set(server, uuid, next);
    }

    public static void reset(@Nullable MinecraftServer server, UUID uuid) {
        if (uuid == null) return;
        PlayerSkinData removed = SKINS.remove(uuid);
        if (removed == null) {
            return;
        }
        dirty = true;
        saveNow();
        if (server != null) {
            SkinSyncPacket pkt = SkinSyncPacket.update(Map.of(), List.of(uuid));
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                ModNetwork.sendTo(p, pkt);
            }
        }
    }

    public static synchronized void saveNow() {
        if (!dirty) return;
        dirty = false;
        try {
            Path file = skinsFile();
            Files.createDirectories(file.getParent());
            JsonObject root = new JsonObject();
            JsonObject players = new JsonObject();
            for (Map.Entry<UUID, PlayerSkinData> e : SKINS.entrySet()) {
                if (!e.getValue().isEmpty()) {
                    players.add(e.getKey().toString(), e.getValue().toJson());
                }
            }
            root.add("players", players);
            Path tmp = file.resolveSibling("skins.json.tmp");
            Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось сохранить skins.json: {}", e.toString());
        }
    }
}
