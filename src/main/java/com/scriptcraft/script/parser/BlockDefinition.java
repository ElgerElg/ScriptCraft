package com.scriptcraft.script.parser;

import net.minecraft.world.level.block.SoundType;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Блок из "define block <id>:" (поддерживает обычные кубы/модели, формы slab/stairs/vertical_slab/pane/slope,
 * кастомные хитбоксы, сигнал редстоуна, динамические блоки-хамелеоны и анимированные 3D Geo-модели).
 */
public record BlockDefinition(String id, @Nullable String displayName, float hardness, float resistance,
                              String sound, int lightLevel, boolean requiresTool, String facing,
                              String render, @Nullable Boolean full, float friction, float speed, float jump,
                              boolean gravity, boolean collision, int burn, int spread,
                              String geoModel, String geoTexture, String geoAnimation,
                              String idleAnimation, float geoScale,
                              @Nullable String lore, boolean glow,
                              String shape, int redstonePower, boolean dynamic, String dynamicClick,
                              @Nullable String hitbox, @Nullable String baseTexture,
                              @Nullable String creativeTab, boolean roll,
                              int inventoryRows, @Nullable String inventoryTitle,
                              int lightColor, float lightRadius, float lightIntensity,
                              boolean hitboxOnAnimate, int lightBlock,
                              boolean dynamicFaces, boolean dynamicReplace, boolean dynamicSplit) {
    public BlockDefinition(String id, @Nullable String displayName, float hardness, float resistance,
                           String sound, int lightLevel, boolean requiresTool, String facing,
                           String render, @Nullable Boolean full, float friction, float speed, float jump,
                           boolean gravity, boolean collision, int burn, int spread,
                           String geoModel, String geoTexture, String geoAnimation,
                           String idleAnimation, float geoScale,
                           @Nullable String lore, boolean glow,
                           String shape, int redstonePower, boolean dynamic, String dynamicClick,
                           @Nullable String hitbox, @Nullable String baseTexture,
                           @Nullable String creativeTab, boolean roll,
                           int inventoryRows, @Nullable String inventoryTitle,
                           int lightColor, float lightRadius, float lightIntensity,
                           boolean hitboxOnAnimate, int lightBlock,
                           boolean dynamicFaces, boolean dynamicReplace) {
        this(id, displayName, hardness, resistance, sound, lightLevel, requiresTool, facing, render, full,
                friction, speed, jump, gravity, collision, burn, spread,
                geoModel, geoTexture, geoAnimation, idleAnimation, geoScale, lore, glow,
                shape, redstonePower, dynamic, dynamicClick, hitbox, baseTexture, creativeTab, roll,
                inventoryRows, inventoryTitle, lightColor, lightRadius, lightIntensity, hitboxOnAnimate, lightBlock,
                dynamicFaces, dynamicReplace, true);
    }
    public BlockDefinition(String id, @Nullable String displayName, float hardness, float resistance,
                           String sound, int lightLevel, boolean requiresTool, String facing,
                           String render, @Nullable Boolean full, float friction, float speed, float jump,
                           boolean gravity, boolean collision, int burn, int spread,
                           String geoModel, String geoTexture, String geoAnimation,
                           String idleAnimation, float geoScale,
                           @Nullable String lore, boolean glow,
                           String shape, int redstonePower, boolean dynamic, String dynamicClick,
                           @Nullable String hitbox, @Nullable String baseTexture,
                           @Nullable String creativeTab, boolean roll,
                           int inventoryRows, @Nullable String inventoryTitle,
                           int lightColor, float lightRadius, float lightIntensity,
                           boolean hitboxOnAnimate, int lightBlock) {
        this(id, displayName, hardness, resistance, sound, lightLevel, requiresTool, facing, render, full,
                friction, speed, jump, gravity, collision, burn, spread,
                geoModel, geoTexture, geoAnimation, idleAnimation, geoScale, lore, glow,
                shape, redstonePower, dynamic, dynamicClick, hitbox, baseTexture, creativeTab, roll,
                inventoryRows, inventoryTitle, lightColor, lightRadius, lightIntensity, hitboxOnAnimate, lightBlock,
                true, false, true);
    }
    public BlockDefinition(String id, @Nullable String displayName, float hardness, float resistance,
                           String sound, int lightLevel, boolean requiresTool, String facing,
                           String render, @Nullable Boolean full, float friction, float speed, float jump,
                           boolean gravity, boolean collision, int burn, int spread,
                           String geoModel, String geoTexture, String geoAnimation,
                           String idleAnimation, float geoScale,
                           @Nullable String lore, boolean glow,
                           String shape, int redstonePower, boolean dynamic, String dynamicClick,
                           @Nullable String hitbox, @Nullable String baseTexture,
                           @Nullable String creativeTab, boolean roll,
                           int inventoryRows, @Nullable String inventoryTitle,
                           int lightColor, float lightRadius, float lightIntensity,
                           boolean hitboxOnAnimate) {
        this(id, displayName, hardness, resistance, sound, lightLevel, requiresTool, facing, render, full,
                friction, speed, jump, gravity, collision, burn, spread,
                geoModel, geoTexture, geoAnimation, idleAnimation, geoScale, lore, glow,
                shape, redstonePower, dynamic, dynamicClick, hitbox, baseTexture, creativeTab, roll,
                inventoryRows, inventoryTitle, lightColor, lightRadius, lightIntensity, hitboxOnAnimate, -1);
    }
    public BlockDefinition(String id, @Nullable String displayName, float hardness, float resistance,
                           String sound, int lightLevel, boolean requiresTool, String facing,
                           String render, @Nullable Boolean full, float friction, float speed, float jump,
                           boolean gravity, boolean collision, int burn, int spread,
                           String geoModel, String geoTexture, String geoAnimation,
                           String idleAnimation, float geoScale,
                           @Nullable String lore, boolean glow,
                           String shape, int redstonePower, boolean dynamic, String dynamicClick,
                           @Nullable String hitbox, @Nullable String baseTexture,
                           @Nullable String creativeTab, boolean roll,
                           int inventoryRows, @Nullable String inventoryTitle,
                           int lightColor, float lightRadius, float lightIntensity) {
        this(id, displayName, hardness, resistance, sound, lightLevel, requiresTool, facing, render, full,
                friction, speed, jump, gravity, collision, burn, spread,
                geoModel, geoTexture, geoAnimation, idleAnimation, geoScale, lore, glow,
                shape, redstonePower, dynamic, dynamicClick, hitbox, baseTexture, creativeTab, roll,
                inventoryRows, inventoryTitle, lightColor, lightRadius, lightIntensity, false);
    }
    public BlockDefinition(String id, @Nullable String displayName, float hardness, float resistance,
                           String sound, int lightLevel, boolean requiresTool, String facing,
                           String render, @Nullable Boolean full, float friction, float speed, float jump,
                           boolean gravity, boolean collision, int burn, int spread,
                           String geoModel, String geoTexture, String geoAnimation,
                           String idleAnimation, float geoScale,
                           @Nullable String lore, boolean glow,
                           String shape, int redstonePower, boolean dynamic, String dynamicClick,
                           @Nullable String hitbox, @Nullable String baseTexture,
                           @Nullable String creativeTab, boolean roll,
                           int inventoryRows, @Nullable String inventoryTitle) {
        this(id, displayName, hardness, resistance, sound, lightLevel, requiresTool, facing, render, full,
                friction, speed, jump, gravity, collision, burn, spread,
                geoModel, geoTexture, geoAnimation, idleAnimation, geoScale, lore, glow,
                shape, redstonePower, dynamic, dynamicClick, hitbox, baseTexture, creativeTab, roll,
                inventoryRows, inventoryTitle, 0, 0f, 1.0f);
    }

    public BlockDefinition(String id, @Nullable String displayName, float hardness, float resistance,
                           String sound, int lightLevel, boolean requiresTool, String facing,
                           String render, @Nullable Boolean full, float friction, float speed, float jump,
                           boolean gravity, boolean collision, int burn, int spread,
                           String geoModel, String geoTexture, String geoAnimation,
                           String idleAnimation, float geoScale,
                           @Nullable String lore, boolean glow,
                           String shape, int redstonePower, boolean dynamic, String dynamicClick,
                           @Nullable String hitbox, @Nullable String baseTexture,
                           @Nullable String creativeTab, boolean roll) {
        this(id, displayName, hardness, resistance, sound, lightLevel, requiresTool, facing, render, full,
                friction, speed, jump, gravity, collision, burn, spread,
                geoModel, geoTexture, geoAnimation, idleAnimation, geoScale, lore, glow,
                shape, redstonePower, dynamic, dynamicClick, hitbox, baseTexture, creativeTab, roll,
                0, null, 0, 0f, 1.0f);
    }

    public float effectiveLightRadius() {
        if (lightRadius > 0.1f) return Math.max(1f, Math.min(20f, lightRadius));
        return lightLevel > 0 ? Math.max(4f, Math.min(20f, lightLevel)) : 10f;
    }

    public float effectiveLightIntensity() {
        return lightIntensity <= 0.01f ? 1.0f : Math.max(0.1f, Math.min(2.0f, lightIntensity));
    }
    public static final String FACING_NONE = "none";
    public static final String FACING_HORIZONTAL = "horizontal";
    public static final String FACING_ALL = "all";
    public static final String RENDER_SOLID = "solid";
    public static final String RENDER_CUTOUT = "cutout";
    public static final String RENDER_TRANSLUCENT = "translucent";

    public static final String SHAPE_CUBE = "cube";
    public static final String SHAPE_SLAB = "slab";
    public static final String SHAPE_STAIRS = "stairs";
    public static final String SHAPE_VERTICAL_SLAB = "vertical_slab";
    public static final String SHAPE_PANE = "pane";
    public static final String SHAPE_SLOPE = "slope";

    public static final String DYN_CLICK_CREATIVE = "creative";
    public static final String DYN_CLICK_OP = "op";
    public static final String DYN_CLICK_ALL = "all";
    public static final String DYN_CLICK_NONE = "none";

    public BlockDefinition(String id, @Nullable String displayName, float hardness, float resistance,
                           String sound, int lightLevel, boolean requiresTool, String facing,
                           String render, @Nullable Boolean full, float friction, float speed, float jump,
                           boolean gravity, boolean collision, int burn, int spread) {
        this(id, displayName, hardness, resistance, sound, lightLevel, requiresTool, facing, render, full,
                friction, speed, jump, gravity, collision, burn, spread, "", "", "", "idle", 1.0f, null, false,
                SHAPE_CUBE, 0, false, DYN_CLICK_CREATIVE, null, null, null, false);
    }

    public BlockDefinition(String id, @Nullable String displayName, float hardness, float resistance,
                           String sound, int lightLevel, boolean requiresTool, String facing,
                           String render, @Nullable Boolean full, float friction, float speed, float jump,
                           boolean gravity, boolean collision, int burn, int spread,
                           String geoModel, String geoTexture, String geoAnimation,
                           String idleAnimation, float geoScale) {
        this(id, displayName, hardness, resistance, sound, lightLevel, requiresTool, facing, render, full,
                friction, speed, jump, gravity, collision, burn, spread,
                geoModel, geoTexture, geoAnimation, idleAnimation, geoScale, null, false,
                SHAPE_CUBE, 0, false, DYN_CLICK_CREATIVE, null, null, null, false);
    }

    public BlockDefinition(String id, @Nullable String displayName, float hardness, float resistance,
                           String sound, int lightLevel, boolean requiresTool, String facing,
                           String render, @Nullable Boolean full, float friction, float speed, float jump,
                           boolean gravity, boolean collision, int burn, int spread,
                           String geoModel, String geoTexture, String geoAnimation,
                           String idleAnimation, float geoScale,
                           @Nullable String lore, boolean glow) {
        this(id, displayName, hardness, resistance, sound, lightLevel, requiresTool, facing, render, full,
                friction, speed, jump, gravity, collision, burn, spread,
                geoModel, geoTexture, geoAnimation, idleAnimation, geoScale, lore, glow,
                SHAPE_CUBE, 0, false, DYN_CLICK_CREATIVE, null, null, null, false);
    }

    public BlockDefinition(String id, @Nullable String displayName, float hardness, float resistance,
                           String sound, int lightLevel, boolean requiresTool, String facing,
                           String render, @Nullable Boolean full, float friction, float speed, float jump,
                           boolean gravity, boolean collision, int burn, int spread,
                           String geoModel, String geoTexture, String geoAnimation,
                           String idleAnimation, float geoScale,
                           @Nullable String lore, boolean glow,
                           String shape, int redstonePower, boolean dynamic, String dynamicClick,
                           @Nullable String hitbox, @Nullable String baseTexture) {
        this(id, displayName, hardness, resistance, sound, lightLevel, requiresTool, facing, render, full,
                friction, speed, jump, gravity, collision, burn, spread,
                geoModel, geoTexture, geoAnimation, idleAnimation, geoScale, lore, glow,
                shape, redstonePower, dynamic, dynamicClick, hitbox, baseTexture, null, false);
    }

    public BlockDefinition(String id, @Nullable String displayName, float hardness, float resistance,
                           String sound, int lightLevel, boolean requiresTool, String facing,
                           String render, @Nullable Boolean full, float friction, float speed, float jump,
                           boolean gravity, boolean collision, int burn, int spread,
                           String geoModel, String geoTexture, String geoAnimation,
                           String idleAnimation, float geoScale,
                           @Nullable String lore, boolean glow,
                           String shape, int redstonePower, boolean dynamic, String dynamicClick,
                           @Nullable String hitbox, @Nullable String baseTexture, @Nullable String creativeTab) {
        this(id, displayName, hardness, resistance, sound, lightLevel, requiresTool, facing, render, full,
                friction, speed, jump, gravity, collision, burn, spread,
                geoModel, geoTexture, geoAnimation, idleAnimation, geoScale, lore, glow,
                shape, redstonePower, dynamic, dynamicClick, hitbox, baseTexture, creativeTab, false);
    }

    public boolean isGeo() {
        if (geoModel == null || geoModel.isBlank()) {
            return false;
        }
        String low = geoModel.trim().toLowerCase(Locale.ROOT);
        if (low.endsWith(".geo.json") || low.contains("geo/") || low.startsWith("geo:")) {
            return true;
        }
        return geoAnimation != null && !geoAnimation.isBlank();
    }

    /** Обычная (не-Geo) JSON-модель блока, например "minecraft:block/oak_log" или "mymod:block/pillar". */
    public String customModel() {
        if (isGeo() || geoModel == null || geoModel.isBlank()) {
            return "";
        }
        return ItemDefinition.normalizeModelRef(namespace(), geoModel, "block/");
    }

    public String effectiveBaseTexture() {
        if (baseTexture != null && !baseTexture.isBlank()) {
            String t = baseTexture.trim().replace('\\', '/');
            String ns = namespace();
            String body = t;
            int c = t.indexOf(':');
            if (c >= 0) {
                ns = t.substring(0, c).trim();
                body = t.substring(c + 1).trim();
            }
            if (body.startsWith("textures/")) body = body.substring("textures/".length());
            if (body.endsWith(".png")) body = body.substring(0, body.length() - 4);
            if (!body.contains("/")) body = "block/" + body;
            return ns + ":" + body;
        }
        return namespace() + ":block/" + path();
    }

    @Nullable
    public static String parseFacing(@Nullable String raw) {
        if (raw == null) {
            return FACING_NONE;
        }
        return switch (raw.replace("\"", "").strip().toLowerCase(Locale.ROOT)) {
            case "none", "false", "no" -> FACING_NONE;
            case "horizontal", "true", "yes" -> FACING_HORIZONTAL;
            case "all" -> FACING_ALL;
            default -> null;
        };
    }

    @Nullable
    public static String parseRender(@Nullable String raw) {
        if (raw == null) {
            return RENDER_SOLID;
        }
        return switch (raw.replace("\"", "").strip().toLowerCase(Locale.ROOT)) {
            case "solid", "opaque", "cube" -> RENDER_SOLID;
            case "cutout", "transparent", "cutout_mipped" -> RENDER_CUTOUT;
            case "translucent", "glass" -> RENDER_TRANSLUCENT;
            default -> null;
        };
    }

    @Nullable
    public static String parseShape(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return SHAPE_CUBE;
        }
        return switch (raw.replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_')) {
            case "cube", "block", "full", "normal", "default" -> SHAPE_CUBE;
            case "slab", "half", "half_block" -> SHAPE_SLAB;
            case "stairs", "stair", "steps" -> SHAPE_STAIRS;
            case "vertical_slab", "vslab", "wall_slab" -> SHAPE_VERTICAL_SLAB;
            case "pane", "glass_pane", "bars", "iron_bars", "panel" -> SHAPE_PANE;
            case "slope", "wedge", "ramp", "triangle" -> SHAPE_SLOPE;
            default -> null;
        };
    }

    public static String parseDynamicClick(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return DYN_CLICK_CREATIVE;
        }
        return switch (raw.replace("\"", "").strip().toLowerCase(Locale.ROOT)) {
            case "op", "admin", "operator" -> DYN_CLICK_OP;
            case "all", "survival", "everyone", "true", "any" -> DYN_CLICK_ALL;
            case "none", "false", "script", "off" -> DYN_CLICK_NONE;
            default -> DYN_CLICK_CREATIVE;
        };
    }

    /** Поворачивается ли блок вообще. */
    public boolean rotatable() {
        if (SHAPE_STAIRS.equals(shape) || SHAPE_VERTICAL_SLAB.equals(shape) || SHAPE_SLOPE.equals(shape)) {
            return true;
        }
        return !FACING_NONE.equals(facing);
    }

    public boolean isAutoHitbox() {
        if (hitbox == null || hitbox.isBlank()) {
            return false;
        }
        String h = hitbox.strip().toLowerCase(Locale.ROOT);
        return "auto".equals(h) || "geo".equals(h) || "model".equals(h);
    }

    public boolean isGeoHitbox() {
        return isAutoHitbox() || (hitboxOnAnimate && isGeo());
    }

    public boolean hasCustomHitbox() {
        return hitbox != null && !hitbox.isBlank() && !isGeoHitbox();
    }

    /** Специальное значение {@code block_light: solid / all}: блокирует и небесный (15), и блочный (15) свет даже на неполных моделях. */
    public static final int LIGHT_BLOCK_SOLID = 16;

    /**
     * Разбор свойства {@code block_light}:
     * {@code auto} (-1), {@code true}/{@code sky} (15 — 100% SkyLight, а на полных кубах также 100% BlockLight),
     * {@code solid}/{@code all} (16 — жёстко 15/15 даже на неполных моделях), {@code false} (0) или уровень 0..15.
     */
    public static int parseLightBlock(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return -1;
        }
        String s = raw.replace("\"", "").strip().toLowerCase(Locale.ROOT);
        return switch (s) {
            case "auto", "default" -> -1;
            case "true", "yes", "on", "sky", "skylight", "block" -> 15;
            case "solid", "all", "full", "opaque" -> LIGHT_BLOCK_SOLID;
            case "false", "no", "off", "none", "transparent", "pass" -> 0;
            default -> {
                try {
                    yield Math.max(0, Math.min(15, Integer.parseInt(s)));
                } catch (NumberFormatException ignored) {
                    yield -1;
                }
            }
        };
    }

    /**
     * Прячет ли блок грани соседей. У полного непрозрачного куба — да.
     * У дырявой текстуры, полублоков/ступеней/панелей, кастомных хитбоксов, хамелеонов и 3D Geo-моделей — нет.
     */
    public boolean occludes() {
        if (isGeo() || dynamic || !SHAPE_CUBE.equals(shape) || hasCustomHitbox()) {
            return false;
        }
        if (full != null) {
            return full;
        }
        if (!customModel().isEmpty()) {
            return false;
        }
        return RENDER_SOLID.equals(render);
    }

    public String namespace() {
        return id.substring(0, id.indexOf(':'));
    }

    public String path() {
        return id.substring(id.indexOf(':') + 1);
    }

    public int light() {
        return Math.max(0, Math.min(15, lightLevel));
    }

    public int clampedRedstonePower() {
        return Math.max(0, Math.min(15, redstonePower));
    }

    public SoundType soundType() {
        return switch (sound) {
            case "wood" -> SoundType.WOOD;
            case "metal" -> SoundType.METAL;
            case "glass" -> SoundType.GLASS;
            case "grass" -> SoundType.GRASS;
            case "sand" -> SoundType.SAND;
            case "wool" -> SoundType.WOOL;
            case "gravel" -> SoundType.GRAVEL;
            case "honey" -> SoundType.HONEY_BLOCK;
            case "slime" -> SoundType.SLIME_BLOCK;
            case "snow" -> SoundType.SNOW;
            default -> SoundType.STONE;
        };
    }
}
