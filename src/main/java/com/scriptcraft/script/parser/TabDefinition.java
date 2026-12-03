package com.scriptcraft.script.parser;

import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Вкладка творческого режима из "define tab <id>:" или автосозданная через "tab <id>".
 */
public record TabDefinition(
        String id,
        @Nullable String displayName,
        @Nullable String iconItem,
        boolean searchBar
) {
    public String namespace() {
        int c = id.indexOf(':');
        return c >= 0 ? id.substring(0, c) : "scriptcraft";
    }

    public String path() {
        int c = id.indexOf(':');
        return c >= 0 ? id.substring(c + 1) : id;
    }

    public String effectiveTitle() {
        if (displayName != null && !displayName.isBlank()) {
            return displayName;
        }
        String p = path().replace('_', ' ').replace('-', ' ');
        if (p.isEmpty()) {
            return id;
        }
        return Character.toUpperCase(p.charAt(0)) + p.substring(1);
    }

    /**
     * Нормализует значение tab: / директивы tab &lt;id&gt;:
     * "default" / "scriptcraft" -> null (вкладка ScriptCraft по умолчанию),
     * "none" / "hidden" -> "none" (скрыть из вкладок),
     * ванильные имена ("building_blocks", "combat", ...) -> "minecraft:...",
     * иначе -> "&lt;defaultNs&gt;:&lt;id&gt;" или "&lt;ns&gt;:&lt;id&gt;".
     */
    @Nullable
    public static String normalizeRef(String defaultNs, @Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.strip().toLowerCase(Locale.ROOT);
        if (s.isEmpty() || "default".equals(s) || "scriptcraft".equals(s)
                || "scripted".equals(s) || "scriptcraft:scripted".equals(s)) {
            return null;
        }
        if ("none".equals(s) || "hidden".equals(s) || "false".equals(s) || "off".equals(s)) {
            return "none";
        }
        if (s.contains(":")) {
            return s;
        }
        return switch (s) {
            case "building_blocks", "colored_blocks", "natural_blocks", "functional_blocks",
                 "redstone_blocks", "redstone", "tools_and_utilities", "tools", "combat",
                 "food_and_drinks", "food", "ingredients", "spawn_eggs" -> {
                String mapped = switch (s) {
                    case "redstone" -> "redstone_blocks";
                    case "tools" -> "tools_and_utilities";
                    case "food" -> "food_and_drinks";
                    default -> s;
                };
                yield "minecraft:" + mapped;
            }
            default -> defaultNs + ":" + s;
        };
    }
}
