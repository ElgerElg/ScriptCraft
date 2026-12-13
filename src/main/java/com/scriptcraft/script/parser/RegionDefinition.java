package com.scriptcraft.script.parser;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Объявление 3D-зоны / региона через {@code define region <id>:} (v1.4.3).
 * Поддерживает формы {@code cuboid}, {@code sphere} и {@code cylinder}, приоритеты,
 * цвет 3D-границ, WorldGuard-подобные флаги защиты, приветствия и фоновую музыку.
 */
public record RegionDefinition(
        String id,
        String displayName,
        String world,
        String shape, // cuboid | sphere | cylinder
        double minX, double minY, double minZ,
        double maxX, double maxY, double maxZ,
        double centerX, double centerY, double centerZ,
        double radius,
        int priority,
        int color,
        Map<String, Boolean> flags,
        String bypassPermission,
        String greeting,
        String farewell,
        String music
) {
    public static final String CUBOID = "cuboid";
    public static final String SPHERE = "sphere";
    public static final String CYLINDER = "cylinder";

    public static final String[] ALL_FLAGS = {
            "pvp", "break", "place", "interact", "damage", "fall_damage",
            "hunger", "mob_spawn", "explosions", "item_drop", "item_pickup", "entry"
    };

    public RegionDefinition {
        id = id == null ? "" : id.strip().toLowerCase(Locale.ROOT);
        displayName = displayName == null ? id : displayName;
        world = (world == null || world.isBlank()) ? "minecraft:overworld" : world.strip().toLowerCase(Locale.ROOT);
        shape = normalizeShape(shape);
        if (minX > maxX) { double t = minX; minX = maxX; maxX = t; }
        if (minY > maxY) { double t = minY; minY = maxY; maxY = t; }
        if (minZ > maxZ) { double t = minZ; minZ = maxZ; maxZ = t; }
        radius = Math.max(0.5, radius);
        if (CUBOID.equals(shape)) {
            centerX = (minX + maxX) * 0.5;
            centerY = (minY + maxY) * 0.5;
            centerZ = (minZ + maxZ) * 0.5;
        } else if (SPHERE.equals(shape)) {
            minX = centerX - radius;
            maxX = centerX + radius;
            minY = centerY - radius;
            maxY = centerY + radius;
            minZ = centerZ - radius;
            maxZ = centerZ + radius;
        } else { // cylinder
            minX = centerX - radius;
            maxX = centerX + radius;
            minZ = centerZ - radius;
            maxZ = centerZ + radius;
            if (maxY - minY < 1.0) {
                minY = centerY - 2.0;
                maxY = centerY + 6.0;
            }
        }
        flags = flags == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(flags));
        bypassPermission = bypassPermission == null ? "" : bypassPermission.strip();
        greeting = greeting == null ? "" : greeting;
        farewell = farewell == null ? "" : farewell;
        music = music == null ? "" : music.strip();
    }

    public static String normalizeShape(String raw) {
        if (raw == null) return CUBOID;
        return switch (raw.strip().toLowerCase(Locale.ROOT)) {
            case "sphere", "ball", "radius" -> SPHERE;
            case "cylinder", "cyl", "column" -> CYLINDER;
            default -> CUBOID;
        };
    }

    public static String normalizeFlag(String raw) {
        if (raw == null) return "";
        return switch (raw.strip().toLowerCase(Locale.ROOT).replace('-', '_')) {
            case "pvp", "combat" -> "pvp";
            case "break", "block_break", "mine", "destroy" -> "break";
            case "place", "block_place" -> "place";
            case "interact", "use", "containers", "chest_access" -> "interact";
            case "damage", "hurt" -> "damage";
            case "fall_damage", "fall" -> "fall_damage";
            case "hunger", "starve", "food" -> "hunger";
            case "mob_spawn", "mob_spawning", "spawning", "mobs" -> "mob_spawn";
            case "explosions", "explosion", "tnt", "creeper" -> "explosions";
            case "item_drop", "drop" -> "item_drop";
            case "item_pickup", "pickup" -> "item_pickup";
            case "entry", "enter" -> "entry";
            default -> raw.strip().toLowerCase(Locale.ROOT).replace('-', '_');
        };
    }

    /** Точная проверка попадания мировой точки (x, y, z) в границы региона. */
    public boolean contains(double x, double y, double z) {
        if (x < minX || x > maxX + 1.0 || y < minY || y > maxY + 1.0 || z < minZ || z > maxZ + 1.0) {
            return false;
        }
        return switch (shape) {
            case SPHERE -> {
                double dx = x - centerX;
                double dy = y - centerY;
                double dz = z - centerZ;
                yield (dx * dx + dy * dy + dz * dz) <= radius * radius;
            }
            case CYLINDER -> {
                if (y < minY || y > maxY + 1.0) yield false;
                double dx = x - centerX;
                double dz = z - centerZ;
                yield (dx * dx + dz * dz) <= radius * radius;
            }
            default -> true; // cuboid уже проверен AABB выше
        };
    }

    public boolean matchesWorld(String dimId) {
        if (world.isEmpty() || "*".equals(world) || "any".equals(world)) return true;
        if (dimId == null || dimId.isEmpty()) return true;
        String d = dimId.strip().toLowerCase(Locale.ROOT);
        if (world.equals(d)) return true;
        if (!world.contains(":") && d.endsWith(":" + world)) return true;
        return !d.contains(":") && world.endsWith(":" + d);
    }

    public int minChunkX() { return (int) Math.floor(minX) >> 4; }
    public int maxChunkX() { return (int) Math.floor(maxX + 1.0) >> 4; }
    public int minChunkZ() { return (int) Math.floor(minZ) >> 4; }
    public int maxChunkZ() { return (int) Math.floor(maxZ + 1.0) >> 4; }
}
