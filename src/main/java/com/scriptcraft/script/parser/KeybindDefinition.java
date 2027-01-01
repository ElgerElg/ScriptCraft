package com.scriptcraft.script.parser;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Объявление пользовательской привязки клавиши / кнопки мыши из блока {@code define keybind "<id>":}.
 * Автоматически появляется в ванильных «Настройки → Управление → Назначение клавиш» без перезапуска игры.
 */
public record KeybindDefinition(
        String id,
        String name,
        String category,
        String defaultKey,
        boolean allowInGui
) {
    public static final Set<String> KEYS = Set.of(
            "name", "title", "label",
            "category", "group",
            "default", "default_key", "default-key", "key", "bind",
            "in_gui", "in-gui", "allow_in_gui", "allow-in-gui", "in_screens", "in-screens"
    );

    public static String normalizeId(String raw) {
        if (raw == null) return "";
        String s = raw.strip();
        if (s.length() >= 2 && ((s.startsWith("\"") && s.endsWith("\""))
                || (s.startsWith("'") && s.endsWith("'")))) {
            s = s.substring(1, s.length() - 1).strip();
        }
        return s.toLowerCase(Locale.ROOT).replace(' ', '_');
    }

    /** Внутренний ключ Minecraft KeyMapping (уникальный и совместимый с options.txt). */
    public static String mappingName(String id) {
        String clean = normalizeId(id);
        if (clean.startsWith("key.")) {
            return clean;
        }
        return "key.scriptcraft." + clean.replace(':', '.');
    }

    public static KeybindDefinition parse(String rawId, Map<String, String> props) {
        String id = normalizeId(rawId);
        if (id.isEmpty() || !id.matches("[a-z0-9_.:/-]{1,80}")) {
            throw new IllegalArgumentException("некорректный id define keybind: '" + rawId + "'");
        }
        String name = firstNonEmpty(props, "name", "title", "label");
        if (name == null || name.isBlank()) {
            name = id;
        }
        String category = firstNonEmpty(props, "category", "group");
        if (category == null || category.isBlank()) {
            category = "ScriptCraft";
        }
        String defKey = firstNonEmpty(props, "default", "default_key", "default-key", "key", "bind");
        if (defKey == null || defKey.isBlank()) {
            defKey = "none";
        }
        String inGuiRaw = firstNonEmpty(props, "in_gui", "in-gui", "allow_in_gui", "allow-in-gui", "in_screens", "in-screens");
        boolean allowInGui = inGuiRaw != null && (inGuiRaw.equalsIgnoreCase("true")
                || inGuiRaw.equalsIgnoreCase("yes") || inGuiRaw.equals("1"));
        return new KeybindDefinition(id, name, category, defKey.strip(), allowInGui);
    }

    private static String firstNonEmpty(Map<String, String> props, String... keys) {
        for (String k : keys) {
            String v = props.get(k);
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return null;
    }
}
