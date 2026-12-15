package com.scriptcraft.script.runtime;

import com.scriptcraft.util.TextFormat;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Перехват и подмена ванильных и Bukkit/Mohist сообщений входа/выхода игрока ({@code set join message} / {@code set quit message}).
 * Если скрипт задал пустую строку {@code ""}, сообщение подавляется полностью.
 */
public final class JoinQuitMessages {
    private static final Map<UUID, List<Component>> PENDING_JOIN = new ConcurrentHashMap<>();
    private static final Map<UUID, String> JOIN_OVERRIDE = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> JOIN_DEPTH = new ConcurrentHashMap<>();
    private static final Map<UUID, List<Component>> PENDING_QUIT = new ConcurrentHashMap<>();
    private static final Map<UUID, String> QUIT_OVERRIDE = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> DISCONNECT_DEPTH = new ConcurrentHashMap<>();

    private JoinQuitMessages() {
    }

    public static void beginJoin(ServerPlayer player) {
        if (player == null) return;
        UUID id = player.getUUID();
        int depth = JOIN_DEPTH.merge(id, 1, Integer::sum);
        if (depth == 1) {
            PENDING_JOIN.remove(id);
            JOIN_OVERRIDE.remove(id);
        }
    }

    public static void endJoin(ServerPlayer player) {
        if (player == null) return;
        UUID id = player.getUUID();
        Integer rem = JOIN_DEPTH.compute(id, (k, v) -> (v == null || v <= 1) ? null : v - 1);
        if (rem == null) {
            flushJoin(player);
        }
    }

    public static void captureVanillaJoin(ServerPlayer player, Component vanillaMessage) {
        if (player == null || vanillaMessage == null) return;
        PENDING_JOIN.computeIfAbsent(player.getUUID(), k -> new ArrayList<>()).add(vanillaMessage);
    }

    public static void captureVanillaJoin(ServerPlayer player, Component[] vanillaMessages) {
        if (player == null || vanillaMessages == null) return;
        for (Component msg : vanillaMessages) {
            if (msg != null) {
                captureVanillaJoin(player, msg);
            }
        }
    }

    public static void setJoinMessage(ServerPlayer player, String message) {
        if (player == null) return;
        JOIN_OVERRIDE.put(player.getUUID(), message == null ? "" : message);
    }

    public static void flushJoinAfterEvent(ServerPlayer player) {
        if (player == null) return;
        if (!JOIN_DEPTH.containsKey(player.getUUID())) {
            flushJoin(player);
        }
    }

    public static void flushJoin(ServerPlayer player) {
        if (player == null) return;
        UUID id = player.getUUID();
        List<Component> vanilla = PENDING_JOIN.remove(id);
        String override = JOIN_OVERRIDE.remove(id);
        MinecraftServer server = player.getServer();
        if (server == null) return;
        if (override != null) {
            if (!override.isEmpty()) {
                server.getPlayerList().broadcastSystemMessage(TextFormat.format(override), false);
            }
        } else if (vanilla != null) {
            for (Component line : vanilla) {
                server.getPlayerList().broadcastSystemMessage(line, false);
            }
        }
    }

    public static void beginDisconnect(ServerPlayer player) {
        if (player == null) return;
        UUID id = player.getUUID();
        int depth = DISCONNECT_DEPTH.merge(id, 1, Integer::sum);
        if (depth == 1) {
            PENDING_QUIT.remove(id);
            QUIT_OVERRIDE.remove(id);
        }
    }

    public static void endDisconnect(ServerPlayer player) {
        if (player == null) return;
        UUID id = player.getUUID();
        Integer rem = DISCONNECT_DEPTH.compute(id, (k, v) -> (v == null || v <= 1) ? null : v - 1);
        if (rem == null) {
            flushQuit(player);
        }
    }

    public static void captureVanillaQuit(ServerPlayer player, Component vanillaMessage) {
        if (player == null || vanillaMessage == null) return;
        PENDING_QUIT.computeIfAbsent(player.getUUID(), k -> new ArrayList<>()).add(vanillaMessage);
    }

    public static void captureVanillaQuit(ServerPlayer player, Component[] vanillaMessages) {
        if (player == null || vanillaMessages == null) return;
        for (Component msg : vanillaMessages) {
            if (msg != null) {
                captureVanillaQuit(player, msg);
            }
        }
    }

    public static void setQuitMessage(ServerPlayer player, String message) {
        if (player == null) return;
        QUIT_OVERRIDE.put(player.getUUID(), message == null ? "" : message);
    }

    public static void flushQuitAfterEvent(ServerPlayer player) {
        if (player == null) return;
        if (!DISCONNECT_DEPTH.containsKey(player.getUUID())) {
            flushQuit(player);
        }
    }

    public static void flushQuit(ServerPlayer player) {
        if (player == null) return;
        UUID id = player.getUUID();
        List<Component> vanilla = PENDING_QUIT.remove(id);
        String override = QUIT_OVERRIDE.remove(id);
        MinecraftServer server = player.getServer();
        if (server == null) return;
        if (override != null) {
            if (!override.isEmpty()) {
                server.getPlayerList().broadcastSystemMessage(TextFormat.format(override), false);
            }
        } else if (vanilla != null) {
            for (Component line : vanilla) {
                server.getPlayerList().broadcastSystemMessage(line, false);
            }
        }
    }

    public static void onServerStopped() {
        PENDING_JOIN.clear();
        JOIN_OVERRIDE.clear();
        JOIN_DEPTH.clear();
        PENDING_QUIT.clear();
        QUIT_OVERRIDE.clear();
        DISCONNECT_DEPTH.clear();
    }
}
