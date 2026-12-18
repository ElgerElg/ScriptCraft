package com.scriptcraft.script.parser;

import java.util.Locale;

/**
 * Описание кастомных частиц / VFX-эмиттера из {@code define particle <id>:} (v1.4.4).
 * Поддерживает формы эмиттера, градиент цвета/прозрачности/размера, гравитацию,
 * скорость, свой PNG-спрайт, свечение (glow) и привязку к костям моделей.
 */
public record ParticleDefinition(
        String id,
        String shape,       // point | sphere | ring | helix | beam | cone | box | burst
        String sprite,      // ns:textures/particle/spark.png или пусто (мягкая светящаяся сфера)
        int count,          // частиц за спавн (burst)
        float rate,         // частиц/сек для непрерывного эмиттера
        float lifetime,     // время жизни частицы (сек)
        float radius,       // радиус спавна (блоки)
        float spread,       // случайный разброс скорости
        int colorStart,     // 0xRRGGBB
        int colorEnd,       // 0xRRGGBB
        float alphaStart,   // 0..1
        float alphaEnd,     // 0..1
        float sizeStart,    // размер в блоках
        float sizeEnd,
        float velX, float velY, float velZ,
        float gravity,      // ускорение по Y (полож. = вниз)
        float drag,         // сопротивление воздуха (0.8..1.0)
        boolean glow,       // полное свечение (игнорирует темноту)
        float spin,         // скорость вращения спрайта (град/сек)
        String attachBone   // кость по умолчанию (для сущностей/игроков)
) {
    public ParticleDefinition {
        id = id == null ? "" : id.strip().toLowerCase(Locale.ROOT);
        shape = normalizeShape(shape);
        sprite = sprite == null ? "" : sprite.strip();
        count = Math.max(1, Math.min(256, count));
        rate = Math.max(0f, Math.min(120f, rate));
        lifetime = Math.max(0.05f, Math.min(20f, lifetime));
        radius = Math.max(0f, Math.min(16f, radius));
        spread = Math.max(0f, Math.min(5f, spread));
        alphaStart = Math.max(0f, Math.min(1f, alphaStart));
        alphaEnd = Math.max(0f, Math.min(1f, alphaEnd));
        sizeStart = Math.max(0.02f, Math.min(4f, sizeStart));
        sizeEnd = Math.max(0f, Math.min(4f, sizeEnd));
        drag = Math.max(0.5f, Math.min(1.0f, drag));
        attachBone = attachBone == null ? "" : attachBone.strip();
    }

    public static String normalizeShape(String raw) {
        if (raw == null || raw.isBlank()) return "sphere";
        return switch (raw.strip().toLowerCase(Locale.ROOT)) {
            case "point", "dot" -> "point";
            case "ring", "circle" -> "ring";
            case "helix", "spiral" -> "helix";
            case "beam", "line", "pillar" -> "beam";
            case "cone", "jet", "fountain" -> "cone";
            case "box", "cube" -> "box";
            case "burst", "explosion" -> "burst";
            default -> "sphere";
        };
    }
}
