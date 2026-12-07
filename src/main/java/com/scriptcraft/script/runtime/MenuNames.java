package com.scriptcraft.script.runtime;

import java.util.Locale;
import java.util.Set;

/**
 * Имена ванильных экранов для "on open <меню>:".
 * {@code any} — любой контейнерный/инвентарный экран из {@link #CONTAINER_NAMES} (без паузы/чата/таба,
 * чтобы "on open any: cancel event" не блокировал ESC и чат).
 * {@code pause}/{@code esc}, {@code chat}, {@code tab}/{@code player_list}, {@code advancements},
 * {@code options}, {@code book}, {@code sign} перехватываются при явном указании имени.
 */
public final class MenuNames {
    /** Контейнерные и инвентарные экраны (покрываются фильтром "any"). */
    public static final Set<String> CONTAINER_NAMES = Set.of(
            "inventory", "chest", "shulker", "barrel", "crafting", "furnace", "anvil", "enchanting",
            "brewing", "villager", "hopper", "horse", "beacon", "smithing", "grindstone", "loom",
            "cartography", "stonecutter");

    /** Все поддерживаемые имена меню (включая заменяемые системные экраны и TAB-лист). */
    public static final Set<String> NAMES = Set.of(
            "inventory", "chest", "shulker", "barrel", "crafting", "furnace", "anvil", "enchanting",
            "brewing", "villager", "hopper", "horse", "beacon", "smithing", "grindstone", "loom",
            "cartography", "stonecutter",
            "chat", "pause", "advancements", "book", "sign", "options", "tab",
            "any");

    private MenuNames() {
    }

    /** Нормализует синонимы: esc -> pause, player_list/tab_list -> tab и т.д. */
    public static String normalize(String raw) {
        if (raw == null) return "";
        String n = raw.strip().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        return switch (n) {
            case "esc", "escape", "pause_menu", "pause_screen", "esc_menu" -> "pause";
            case "player_list", "tab_list", "tablist", "players_list" -> "tab";
            case "chat_screen", "chat_menu" -> "chat";
            case "settings", "options_screen" -> "options";
            case "advancement", "advancements_screen" -> "advancements";
            default -> n;
        };
    }

    public static boolean known(String name) {
        return NAMES.contains(normalize(name));
    }
}
