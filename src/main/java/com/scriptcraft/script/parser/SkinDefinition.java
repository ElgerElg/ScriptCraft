package com.scriptcraft.script.parser;

import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Описание пресета скина из структуры {@code define skin <id>:} в {@code .sc}-скриптах.
 * Поддерживает установку по файлу из ресурсов, прямой HTTP/HTTPS ссылке или нику игрока,
 * выбор модели Steve (wide, 4px) / Alex (slim, 3px), HD-разрешения, полупрозрачность (alpha),
 * светящийся в темноте слой (glow), кастомный плащ/элитры (cape), многослойную одежду (layers)
 * и покадровую анимацию (fps).
 */
public record SkinDefinition(
        String id,
        String displayName,
        String source,
        String model,
        boolean translucent,
        String glow,
        String cape,
        List<String> layers,
        int fps
) {
    public SkinDefinition {
        id = id == null ? "" : id.strip().toLowerCase(Locale.ROOT);
        displayName = displayName == null ? "" : displayName;
        source = source == null ? "" : source.strip();
        model = normalizeModel(model);
        glow = glow == null ? "" : glow.strip();
        cape = cape == null ? "" : cape.strip();
        layers = layers == null ? List.of() : Collections.unmodifiableList(layers);
        fps = Math.max(0, Math.min(60, fps));
    }

    public static String normalizeModel(String raw) {
        if (raw == null) return "auto";
        return switch (raw.strip().toLowerCase(Locale.ROOT)) {
            case "slim", "alex", "thin" -> "slim";
            case "wide", "steve", "classic", "default" -> "wide";
            default -> "auto";
        };
    }
}
