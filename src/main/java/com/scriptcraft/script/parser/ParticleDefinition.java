package com.scriptcraft.script.parser;

import java.util.Locale;

/**
 * Описание кастомных частиц / VFX-эмиттера из {@code define particle <id>:} (v1.4.4, переработано в v1.5.6).
 * Поддерживает режимы воспроизведения как у анимаций ({@code once} / {@code loop} / {@code burst}),
 * длительность ({@code duration}), смещение спавна ({@code offset}), локальное пространство ({@code local_space}),
 * формы эмиттера ({@code point/sphere/ring/helix/beam/cone/box/burst/line/orbit}), градиент цвета/прозрачности/размера,
 * гравитацию, скорость, свой PNG-спрайт, вращение (spin), свечение (glow) и привязку к костям моделей.
 */
public record ParticleDefinition(
        String id,
        String shape,       // point | sphere | ring | helix | beam | cone | box | burst | line | orbit
        String sprite,      // ns:textures/particle/spark.png или пусто (мягкая светящаяся сфера)
        int count,          // частиц за залп (burst / начальный всплеск)
        float rate,         // частиц/сек для непрерывного эмиттера (once / loop)
        float lifetime,     // время жизни каждой частицы (сек)
        float radius,       // радиус спавна (блоки)
        float spread,       // случайный разброс скорости
        int colorStart,     // 0xRRGGBB
        int colorEnd,       // 0xRRGGBB
        float alphaStart,   // 0..1
        float alphaEnd,     // 0..1
        float sizeStart,    // размер в блоках
        float sizeEnd,
        float velX, float velY, float velZ,
        float gravity,      // ускорение по Y (полож. = вниз, 1:1 с FX Studio превью)
        float drag,         // сопротивление воздуха (0.5..1.0)
        boolean glow,       // полное свечение (additive blend, игнорирует темноту)
        float spin,         // скорость вращения спрайта (град/сек)
        String attachBone,  // кость по умолчанию (для сущностей/игроков)
        String playMode,    // once | loop | burst
        float duration,     // длительность проигрывания эмиттера для once (сек, 0 = мгновенный залп)
        float offX, float offY, float offZ, // смещение точки спавна относительно якоря/кости
        boolean localSpace  // поворачивать offset и velocity по направлению взгляда сущности
) {
    public ParticleDefinition(
            String id, String shape, String sprite, int count, float rate, float lifetime,
            float radius, float spread, int colorStart, int colorEnd,
            float alphaStart, float alphaEnd, float sizeStart, float sizeEnd,
            float velX, float velY, float velZ, float gravity, float drag,
            boolean glow, float spin, String attachBone) {
        this(id, shape, sprite, count, rate, lifetime, radius, spread, colorStart, colorEnd,
                alphaStart, alphaEnd, sizeStart, sizeEnd, velX, velY, velZ, gravity, drag,
                glow, spin, attachBone, "once", 1.5f, 0f, 0f, 0f, false);
    }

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
        sizeEnd = Math.max(0.0f, Math.min(4f, sizeEnd));
        drag = Math.max(0.5f, Math.min(1.0f, drag));
        attachBone = attachBone == null ? "" : attachBone.strip();
        playMode = normalizePlayMode(playMode);
        duration = Math.max(0f, Math.min(120f, duration));
    }

    public static String normalizeShape(String raw) {
        if (raw == null || raw.isBlank()) return "sphere";
        return switch (raw.strip().toLowerCase(Locale.ROOT).replace('-', '_')) {
            case "point", "dot" -> "point";
            case "ring", "circle" -> "ring";
            case "helix", "spiral" -> "helix";
            case "beam", "pillar" -> "beam";
            case "line", "ray", "stream", "trail" -> "line";
            case "orbit", "swirl", "vortex" -> "orbit";
            case "cone", "jet", "fountain" -> "cone";
            case "box", "cube" -> "box";
            case "burst", "explosion" -> "burst";
            default -> "sphere";
        };
    }

    public static String normalizePlayMode(String raw) {
        if (raw == null || raw.isBlank()) return "once";
        return switch (raw.strip().toLowerCase(Locale.ROOT).replace('-', '_')) {
            case "loop", "repeat", "continuous", "infinite" -> "loop";
            case "burst", "instant", "single" -> "burst";
            default -> "once";
        };
    }
}
