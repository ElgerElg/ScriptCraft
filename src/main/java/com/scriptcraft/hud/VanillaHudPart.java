package com.scriptcraft.hud;

import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Части ванильного HUD, которые скрипт может спрятать (hide vanilla hotbar for player).
 * Только имена и биты — сопоставление с оверлеями Forge (VanillaGuiOverlay) живёт на клиенте,
 * поэтому класс безопасен для выделенного сервера. Порядок важен (бит = ordinal) — новые добавлять в конец.
 */
public enum VanillaHudPart {
    HOTBAR("hotbar"),
    HEALTH("health"),
    FOOD("food"),
    ARMOR("armor"),
    AIR("air"),
    EXPERIENCE("experience"),
    MOUNT_HEALTH("mount_health"),
    JUMP_BAR("jump_bar"),
    CROSSHAIR("crosshair"),
    EFFECTS("effects"),
    ITEM_NAME("item_name"),
    SCOREBOARD("scoreboard"),
    BOSSBAR("bossbar"),
    PLAYER_LIST("player_list"),
    CHAT("chat"),
    DEBUG("debug"),
    SLEEP_FADE("sleep_fade"),
    PORTAL("portal"),
    VIGNETTE("vignette"),
    SPYGLASS("spyglass"),
    HELMET("helmet"),
    FROSTBITE("frostbite"),
    RESOURCE_OVERLAY("resource_overlay");

    /** Маска "всё сразу" (hide vanilla hud): все игровые HUD-элементы без системной плашки загрузки ресурсов. */
    public static final int ALL = ((1 << values().length) - 1) & ~RESOURCE_OVERLAY.bit();

    private final String scriptName;

    VanillaHudPart(String scriptName) {
        this.scriptName = scriptName;
    }

    public String scriptName() {
        return scriptName;
    }

    public int bit() {
        return 1 << ordinal();
    }

    /** Имя из скрипта -> маска. "hud"/"all" = всё; -1, если имя неизвестно. */
    public static int maskByName(String name) {
        String n = name.toLowerCase(Locale.ROOT).replace('-', '_');
        switch (n) {
            case "hud", "all", "everything" -> {
                return ALL;
            }
            case "vitals", "status", "bars", "status_bars" -> {
                return HEALTH.bit() | FOOD.bit() | ARMOR.bit() | AIR.bit() | EXPERIENCE.bit();
            }
            case "xp", "experience_bar", "exp" -> {
                return EXPERIENCE.bit();
            }
            case "hunger", "food_level" -> {
                return FOOD.bit();
            }
            case "hearts", "health_bar" -> {
                return HEALTH.bit();
            }
            case "potion_effects", "potions" -> {
                return EFFECTS.bit();
            }
            case "boss_bar", "bossbars" -> {
                return BOSSBAR.bit();
            }
            case "tab", "tab_list", "tablist", "players_list" -> {
                return PLAYER_LIST.bit();
            }
            case "chat_panel", "chat_box", "vanilla_chat" -> {
                return CHAT.bit();
            }
            case "f3", "debug_text", "debug_screen", "debug_overlay" -> {
                return DEBUG.bit();
            }
            case "sleep", "bed_fade" -> {
                return SLEEP_FADE.bit();
            }
            case "nether_portal", "portal_overlay" -> {
                return PORTAL.bit();
            }
            case "vanilla_vignette" -> {
                return VIGNETTE.bit();
            }
            case "pumpkin", "helmet_overlay" -> {
                return HELMET.bit();
            }
            case "freeze", "powder_snow" -> {
                return FROSTBITE.bit();
            }
            case "loading_overlay", "download_overlay", "resource_toast", "resources_overlay" -> {
                return RESOURCE_OVERLAY.bit();
            }
            default -> {
            }
        }
        for (VanillaHudPart part : values()) {
            if (part.scriptName.equals(n)) {
                return part.bit();
            }
        }
        return -1;
    }

    /** Список имён для сообщений об ошибках и документации. */
    public static String names() {
        return Arrays.stream(values()).map(VanillaHudPart::scriptName).collect(Collectors.joining(", ")) + ", hud";
    }
}
