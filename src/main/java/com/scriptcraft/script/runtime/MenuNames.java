package com.scriptcraft.script.runtime;

import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Set;

/**
 * Имена ванильных экранов для "on open <меню>:".
 * {@code any} — любой контейнерный/инвентарный экран из {@link #CONTAINER_NAMES} (без паузы/чата/таба/смерти,
 * чтобы "on open any: cancel event" не блокировал ESC, чат и экран смерти).
 * Системные и специальные экраны ({@code pause}/{@code esc}, {@code chat}, {@code tab}, {@code death},
 * {@code stats}, {@code social}, {@code advancements}, {@code options}, {@code controls}, {@code video},
 * {@code sound}, {@code language}, {@code resource_packs}, {@code skin_customization}, {@code chat_settings},
 * {@code book}, {@code sign}, {@code sleep}, {@code command_block}) перехватываются при явном указании имени.
 */
public final class MenuNames {
    /** Контейнерные и инвентарные экраны (покрываются фильтром "any"). */
    public static final Set<String> CONTAINER_NAMES = Set.of(
            "inventory", "creative_inventory", "chest", "ender_chest", "shulker", "barrel",
            "crafting", "furnace", "blast_furnace", "smoker", "anvil", "enchanting",
            "brewing", "villager", "hopper", "dispenser", "dropper", "horse", "beacon",
            "smithing", "grindstone", "loom", "cartography", "stonecutter", "lectern");

    /** Все поддерживаемые имена меню (включая заменяемые системные экраны и TAB-лист). */
    public static final Set<String> NAMES = Set.of(
            "inventory", "creative_inventory", "chest", "ender_chest", "shulker", "barrel",
            "crafting", "furnace", "blast_furnace", "smoker", "anvil", "enchanting",
            "brewing", "villager", "hopper", "dispenser", "dropper", "horse", "beacon",
            "smithing", "grindstone", "loom", "cartography", "stonecutter", "lectern",
            "chat", "pause", "death", "advancements", "stats", "social",
            "options", "controls", "video", "sound", "language", "resource_packs",
            "skin_customization", "chat_settings", "accessibility", "mouse_settings", "lan",
            "book", "sign", "sleep", "command_block", "tab",
            "any");

    private MenuNames() {
    }

    /** Нормализует синонимы: esc -> pause, player_list -> tab, respawn_screen -> death и т.д. */
    public static String normalize(String raw) {
        if (raw == null) return "";
        String n = raw.strip().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        return switch (n) {
            case "esc", "escape", "pause_menu", "pause_screen", "esc_menu" -> "pause";
            case "player_list", "tab_list", "tablist", "players_list" -> "tab";
            case "chat_screen", "chat_menu" -> "chat";
            case "inv", "player_inventory" -> "inventory";
            case "creative", "creative_inv" -> "creative_inventory";
            case "death_screen", "respawn_screen", "dead", "died" -> "death";
            case "statistics", "stats_screen", "statistics_screen" -> "stats";
            case "social_interactions", "social_screen" -> "social";
            case "settings", "options_screen" -> "options";
            case "keybinds", "keys", "controls_screen" -> "controls";
            case "video_settings", "graphics" -> "video";
            case "sound_settings", "sounds", "audio", "music_and_sounds" -> "sound";
            case "lang", "language_screen" -> "language";
            case "packs", "resourcepacks", "resource_pack", "resource_packs_screen" -> "resource_packs";
            case "skin", "skin_options", "skin_settings" -> "skin_customization";
            case "chat_options" -> "chat_settings";
            case "accessibility_settings", "accessibility_options" -> "accessibility";
            case "mouse", "mouse_options" -> "mouse_settings";
            case "share_to_lan", "open_to_lan" -> "lan";
            case "advancement", "advancements_screen" -> "advancements";
            case "bed", "in_bed", "sleep_screen" -> "sleep";
            case "commandblock", "cmd_block" -> "command_block";
            case "enderchest" -> "ender_chest";
            case "blastfurnace" -> "blast_furnace";
            case "merchant", "trade", "trading" -> "villager";
            case "workbench", "crafting_table" -> "crafting";
            default -> n;
        };
    }

    /** Родительская категория для узких экранов (чтобы on open inventory ловил и creative_inventory, а on open furnace — blast_furnace/smoker). */
    @Nullable
    public static String parentCategory(String normalized) {
        if (normalized == null) return null;
        return switch (normalized) {
            case "creative_inventory" -> "inventory";
            case "blast_furnace", "smoker" -> "furnace";
            case "ender_chest" -> "chest";
            case "dropper" -> "dispenser";
            default -> null;
        };
    }

    public static boolean known(String name) {
        return NAMES.contains(normalize(name));
    }
}
