package com.scriptcraft.script.runtime;

import com.scriptcraft.util.TextFormat;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Перехват и подмена ванильных сообщений входа/выхода игрока ({@code set join message} / {@code set quit message}).
 * Если скрипт задал пустую строку {@code ""}, сообщение подавляется полностью.
 */
public final class JoinQuitMessages {
    private static final Map<UUID, Component> PENDING_JOIN = new ConcurrentHashMap<>();
    private static final Map<UUID, String> JOIN_OVERRIDE = new ConcurrentHashMap<>();
    private static final Map<UUID, Component> PENDING_QUIT = new ConcurrentHashMap<>();
    private static final Map<UUID, String> QUIT_OVERRIDE = new ConcurrentHashMap<>();

    private JoinQuitMessages() {
    }

    public static void captureVanillaJoin(ServerPlayer player, Component vanillaMessage) {
        if (player == null || vanillaMessage == null) return;
        PENDING_JOIN.put(player.getUUID(), vanillaMessage);
    }

    public static void setJoinMessage(ServerPlayer player, String message) {
        if (player == null) return;
        JOIN_OVERRIDE.put(player.getUUID(), message == null ? "" : message);
    }

    public static void flushJoin(ServerPlayer player) {
        if (player == null) return;
        UUID id = player.getUUID();
        Component vanilla = PENDING_JOIN.remove(id);
        String override = JOIN_OVERRIDE.remove(id);
        MinecraftServer server = player.getServer();
        if (server == null) return;
        if (override != null) {
            if (!override.isEmpty()) {
                server.getPlayerList().broadcastSystemMessage(TextFormat.format(override), false);
            }
        } else if (vanilla != null) {
            server.getPlayerList().broadcastSystemMessage(vanilla, false);
        }
    }

    public static void captureVanillaQuit(ServerPlayer player, Component vanillaMessage) {
        if (player == null || vanillaMessage == null) return;
        PENDING_QUIT.put(player.getUUID(), vanillaMessage);
    }

    public static void setQuitMessage(ServerPlayer player, String message) {
        if (player == null) return;
        QUIT_OVERRIDE.put(player.getUUID(), message == null ? "" : message);
    }

    public static void flushQuit(ServerPlayer player) {
        if (player == null) return;
        UUID id = player.getUUID();
        Component vanilla = PENDING_QUIT.remove(id);
        String override = QUIT_OVERRIDE.remove(id);
        MinecraftServer server = player.getServer();
        if (server == null) return;
        if (override != null) {
            if (!override.isEmpty()) {
                server.getPlayerList().broadcastSystemMessage(TextFormat.format(override), false);
            }
        } else if (vanilla != null) {
            server.getPlayerList().broadcastSystemMessage(vanilla, false);
        }
    }
}
