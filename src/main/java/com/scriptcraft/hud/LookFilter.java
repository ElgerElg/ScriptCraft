package com.scriptcraft.hud;

import net.minecraft.network.FriendlyByteBuf;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Описание условия наведения прицела (v1.5.4) — используется и в событиях {@code on look at / away},
 * и напрямую в Look-HUD ({@code create hud "<id>" for player on_look ...:}).
 */
public record LookFilter(
        String kind,          // any | block | player | entity | npc | location
        String filter,        // id блока/сущности/npc/игрока (поддерживает wildcard *), "" = любой
        double range,         // макс. дистанция луча (0.5..32.0, по умолч. 6.0)
        String world,         // для kind="location" ("" = любое измерение)
        double locX,
        double locY,
        double locZ,
        double locRadius,     // радиус вокруг точки location (по умолч. 1.5)
        boolean aboveTarget,  // 3D проекция HUD прямо над целью
        float worldOffsetY    // смещение по Y над целью (по умолч. NaN -> авто по высоте)
) {
    public static final String KIND_ANY = "any";
    public static final String KIND_BLOCK = "block";
    public static final String KIND_PLAYER = "player";
    public static final String KIND_ENTITY = "entity";
    public static final String KIND_NPC = "npc";
    public static final String KIND_LOCATION = "location";

    public static final byte TARGET_NONE = 0;
    public static final byte TARGET_BLOCK = 1;
    public static final byte TARGET_ENTITY = 2;
    public static final byte TARGET_PLAYER = 3;
    public static final byte TARGET_NPC = 4;
    public static final byte TARGET_LOCATION = 5;

    public LookFilter {
        kind = normalizeKind(kind);
        filter = filter == null ? "" : filter.strip().toLowerCase(Locale.ROOT);
        range = Math.max(0.5, Math.min(32.0, range <= 0 ? 6.0 : range));
        world = world == null ? "" : world.strip().toLowerCase(Locale.ROOT);
        locRadius = Math.max(0.25, Math.min(16.0, locRadius <= 0 ? 1.5 : locRadius));
    }

    public static LookFilter simple(String kind, @Nullable String filter, double range) {
        return new LookFilter(kind, filter, range, "", 0, 0, 0, 1.5, false, Float.NaN);
    }

    public static LookFilter location(@Nullable String world, double x, double y, double z,
                                      double radius, double range, boolean aboveTarget, float offsetY) {
        return new LookFilter(KIND_LOCATION, "", range, world, x, y, z, radius, aboveTarget, offsetY);
    }

    public static String normalizeKind(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return KIND_ANY;
        return switch (raw.strip().toLowerCase(Locale.ROOT)) {
            case "block", "blocks" -> KIND_BLOCK;
            case "player", "players" -> KIND_PLAYER;
            case "entity", "entities", "mob", "mobs" -> KIND_ENTITY;
            case "npc", "npcs" -> KIND_NPC;
            case "location", "loc", "pos", "point", "coords" -> KIND_LOCATION;
            default -> KIND_ANY;
        };
    }

    public static String kindName(byte targetKind) {
        return switch (targetKind) {
            case TARGET_BLOCK -> KIND_BLOCK;
            case TARGET_ENTITY -> KIND_ENTITY;
            case TARGET_PLAYER -> KIND_PLAYER;
            case TARGET_NPC -> KIND_NPC;
            case TARGET_LOCATION -> KIND_LOCATION;
            default -> "none";
        };
    }

    /** Уникальный ключ для location-хотспота. */
    public String locationKey() {
        return String.format(Locale.ROOT, "%s@%.2f,%.2f,%.2f:%.2f", world, locX, locY, locZ, locRadius);
    }

    /** Проверяет, подходит ли текущая цель под этот фильтр (работает и на клиенте, и на сервере). */
    public boolean matches(byte targetKind, String targetId, String parentBlockId, String targetName,
                           String curWorld, double hitX, double hitY, double hitZ, double dist) {
        if (targetKind == TARGET_NONE) return false;
        if (dist > range + 0.15) return false;

        if (KIND_LOCATION.equals(kind)) {
            if (!world.isEmpty() && !curWorld.isEmpty() && !worldMatches(world, curWorld)) return false;
            double dx = hitX - locX;
            double dy = hitY - locY;
            double dz = hitZ - locZ;
            return (dx * dx + dy * dy + dz * dz) <= (locRadius * locRadius);
        }

        if (KIND_ANY.equals(kind)) {
            if (filter.isEmpty()) return true;
            return matchesId(filter, targetId)
                    || (!parentBlockId.isEmpty() && matchesId(filter, parentBlockId))
                    || (!targetName.isEmpty() && matchesId(filter, targetName));
        }

        if (KIND_BLOCK.equals(kind)) {
            if (targetKind != TARGET_BLOCK) return false;
            if (filter.isEmpty()) return true;
            return matchesId(filter, targetId) || (!parentBlockId.isEmpty() && matchesId(filter, parentBlockId));
        }

        if (KIND_PLAYER.equals(kind)) {
            if (targetKind != TARGET_PLAYER) return false;
            return filter.isEmpty() || matchesId(filter, targetName) || matchesId(filter, targetId);
        }

        if (KIND_NPC.equals(kind)) {
            if (targetKind != TARGET_NPC) return false;
            return filter.isEmpty() || matchesId(filter, targetId) || matchesId(filter, targetName);
        }

        if (KIND_ENTITY.equals(kind)) {
            if (targetKind != TARGET_ENTITY && targetKind != TARGET_PLAYER && targetKind != TARGET_NPC) return false;
            if (filter.isEmpty()) return true;
            return matchesId(filter, targetId) || matchesId(filter, targetName);
        }

        return false;
    }

    public static boolean worldMatches(String want, String actual) {
        String w = want.strip().toLowerCase(Locale.ROOT);
        String a = actual.strip().toLowerCase(Locale.ROOT);
        if (w.isEmpty() || "any".equals(w)) return true;
        if (w.equals(a)) return true;
        if (!w.contains(":") && a.endsWith(":" + w)) return true;
        return !a.contains(":") && w.endsWith(":" + a);
    }

    /** Сопоставление ID с поддержкой короткого имени без namespace и wildcard {@code *}. */
    public static boolean matchesId(String pattern, @Nullable String candidate) {
        if (pattern == null || pattern.isEmpty()) return true;
        if (candidate == null || candidate.isEmpty()) return false;
        String p = pattern.strip().toLowerCase(Locale.ROOT);
        String c = candidate.strip().toLowerCase(Locale.ROOT);
        if (p.equals(c)) return true;
        if (!p.contains("*") && !p.contains(":") && c.endsWith(":" + p)) return true;
        if (!p.contains("*")) return false;
        return wildcardMatch(p, c) || (!p.contains(":") && c.contains(":") && wildcardMatch(p, c.substring(c.indexOf(':') + 1)));
    }

    private static boolean wildcardMatch(String pattern, String str) {
        int pi = 0, si = 0, starIdx = -1, matchIdx = 0;
        while (si < str.length()) {
            if (pi < pattern.length() && (pattern.charAt(pi) == '?' || pattern.charAt(pi) == str.charAt(si))) {
                pi++;
                si++;
            } else if (pi < pattern.length() && pattern.charAt(pi) == '*') {
                starIdx = pi++;
                matchIdx = si;
            } else if (starIdx != -1) {
                pi = starIdx + 1;
                si = ++matchIdx;
            } else {
                return false;
            }
        }
        while (pi < pattern.length() && pattern.charAt(pi) == '*') pi++;
        return pi == pattern.length();
    }

    public String encode() {
        return kind + "|" + filter.replace('|', '_') + "|" + range + "|" + world.replace('|', '_')
                + "|" + locX + "|" + locY + "|" + locZ + "|" + locRadius
                + "|" + (aboveTarget ? "1" : "0") + "|" + (Float.isNaN(worldOffsetY) ? "" : worldOffsetY);
    }

    public static LookFilter decode(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return simple(KIND_ANY, "", 6.0);
        }
        String[] p = raw.split("\\|", -1);
        String k = p.length > 0 ? p[0] : KIND_ANY;
        String f = p.length > 1 ? p[1] : "";
        double r = p.length > 2 ? parseDouble(p[2], 6.0) : 6.0;
        String w = p.length > 3 ? p[3] : "";
        double lx = p.length > 4 ? parseDouble(p[4], 0) : 0;
        double ly = p.length > 5 ? parseDouble(p[5], 0) : 0;
        double lz = p.length > 6 ? parseDouble(p[6], 0) : 0;
        double lr = p.length > 7 ? parseDouble(p[7], 1.5) : 1.5;
        boolean ab = p.length > 8 && "1".equals(p[8]);
        float oy = (p.length > 9 && !p[9].isEmpty()) ? (float) parseDouble(p[9], Double.NaN) : Float.NaN;
        return new LookFilter(k, f, r, w, lx, ly, lz, lr, ab, oy);
    }

    private static double parseDouble(String s, double def) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException ignored) {
            return def;
        }
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeUtf(kind);
        buf.writeUtf(filter);
        buf.writeDouble(range);
        buf.writeUtf(world);
        buf.writeDouble(locX);
        buf.writeDouble(locY);
        buf.writeDouble(locZ);
        buf.writeDouble(locRadius);
        buf.writeBoolean(aboveTarget);
        buf.writeBoolean(!Float.isNaN(worldOffsetY));
        if (!Float.isNaN(worldOffsetY)) buf.writeFloat(worldOffsetY);
    }

    public static LookFilter read(FriendlyByteBuf buf) {
        String kind = buf.readUtf();
        String filter = buf.readUtf();
        double range = buf.readDouble();
        String world = buf.readUtf();
        double lx = buf.readDouble();
        double ly = buf.readDouble();
        double lz = buf.readDouble();
        double lr = buf.readDouble();
        boolean above = buf.readBoolean();
        float oy = buf.readBoolean() ? buf.readFloat() : Float.NaN;
        return new LookFilter(kind, filter, range, world, lx, ly, lz, lr, above, oy);
    }
}
