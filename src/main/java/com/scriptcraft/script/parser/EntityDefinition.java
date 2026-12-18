package com.scriptcraft.script.parser;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Описание кастомной 3D-сущности из "define entity <id>:" (моб, босс, турель, многоместный транспорт или декор без лимита слотов!).
 */
public record EntityDefinition(
        String id,
        @Nullable String displayName,
        String ai,
        @Nullable String model,
        @Nullable String texture,
        @Nullable String animation,
        String idleAnimation,
        String walkAnimation,
        String attackAnimation,
        String deathAnimation,
        @Nullable String spawnAnimation,
        float health,
        float speed,
        float damage,
        float attackRange,
        float followRange,
        float width,
        float height,
        float scale,
        boolean glow,
        boolean nametag,
        boolean pushable,
        boolean invulnerable,
        boolean gravity,
        Map<String, String> particleBones,
        float mountY,
        List<SeatDef> seats,
        String vehicleType,
        float maxSpeed,
        float reverseSpeed,
        float acceleration,
        float braking,
        float turnSpeed,
        float stepHeight,
        boolean waterFloat
) {
    /**
     * Место в многоместном транспорте ({@code seats: "driver 0 0.8 0.6; passenger -0.6 0.8 -0.4; passenger 0.6 0.8 -0.4"}):
     * локальный сдвиг {@code (x, y, z)} поворачивается вместе с рысканьем (yaw) машины!
     * {@code +X} — вправо от машины, {@code +Y} — вверх, {@code +Z} — вперёд.
     */
    public record SeatDef(String name, float x, float y, float z, boolean canSteer, boolean canShoot, String bone) {
    }

    public EntityDefinition(
            String id,
            @Nullable String displayName,
            String ai,
            @Nullable String model,
            @Nullable String texture,
            @Nullable String animation,
            String idleAnimation,
            String walkAnimation,
            String attackAnimation,
            String deathAnimation,
            @Nullable String spawnAnimation,
            float health,
            float speed,
            float damage,
            float attackRange,
            float followRange,
            float width,
            float height,
            float scale,
            boolean glow,
            boolean nametag,
            boolean pushable,
            boolean invulnerable,
            boolean gravity,
            Map<String, String> particleBones,
            float mountY
    ) {
        this(id, displayName, ai, model, texture, animation, idleAnimation, walkAnimation,
                attackAnimation, deathAnimation, spawnAnimation, health, speed, damage,
                attackRange, followRange, width, height, scale, glow, nametag, pushable,
                invulnerable, gravity, particleBones, mountY,
                List.of(), VEHICLE_CAR, 0.45f, 0.25f, 0.16f, 0.28f, 4.5f, 1.0f, false);
    }
    public EntityDefinition(
            String id,
            @Nullable String displayName,
            String ai,
            @Nullable String model,
            @Nullable String texture,
            @Nullable String animation,
            String idleAnimation,
            String walkAnimation,
            String attackAnimation,
            String deathAnimation,
            @Nullable String spawnAnimation,
            float health,
            float speed,
            float damage,
            float attackRange,
            float followRange,
            float width,
            float height,
            float scale,
            boolean glow,
            boolean nametag,
            boolean pushable,
            boolean invulnerable,
            boolean gravity,
            Map<String, String> particleBones
    ) {
        this(id, displayName, ai, model, texture, animation, idleAnimation, walkAnimation,
                attackAnimation, deathAnimation, spawnAnimation, health, speed, damage,
                attackRange, followRange, width, height, scale, glow, nametag, pushable,
                invulnerable, gravity, particleBones, -999f);
    }

    public static final String AI_HOSTILE = "hostile";
    public static final String AI_PASSIVE = "passive";
    public static final String AI_TURRET = "turret";
    public static final String AI_VEHICLE = "vehicle";
    public static final String AI_NONE = "none";

    public static final String VEHICLE_CAR = "car";
    public static final String VEHICLE_BOAT = "boat";
    public static final String VEHICLE_AIRCRAFT = "aircraft";
    public static final String VEHICLE_HOVER = "hover";

    public static String normalizeVehicleType(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return VEHICLE_CAR;
        return switch (raw.strip().toLowerCase(Locale.ROOT)) {
            case "boat", "ship", "water", "sub" -> VEHICLE_BOAT;
            case "aircraft", "plane", "heli", "helicopter", "fly", "flying" -> VEHICLE_AIRCRAFT;
            case "hover", "hovercraft", "glider" -> VEHICLE_HOVER;
            default -> VEHICLE_CAR;
        };
    }

    /**
     * Кодирует список мест в компактную строку для синхронизации по сети и NBT:
     * {@code name,x,y,z,steer(1/0),shoot(1/0),bone;...}
     */
    public static String encodeSeats(@Nullable List<SeatDef> seats) {
        if (seats == null || seats.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < seats.size(); i++) {
            SeatDef s = seats.get(i);
            if (i > 0) sb.append(';');
            sb.append(s.name().replace(';', '_').replace(',', '_'))
                    .append(',').append(s.x())
                    .append(',').append(s.y())
                    .append(',').append(s.z())
                    .append(',').append(s.canSteer() ? '1' : '0')
                    .append(',').append(s.canShoot() ? '1' : '0')
                    .append(',').append(s.bone() == null ? "" : s.bone().replace(';', '_').replace(',', '_'));
        }
        return sb.toString();
    }

    public static List<SeatDef> decodeSeats(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        List<SeatDef> out = new ArrayList<>();
        for (String entry : raw.split(";")) {
            String e = entry.strip();
            if (e.isEmpty()) continue;
            if (e.contains(",")) {
                String[] p = e.split(",", -1);
                if (p.length >= 4) {
                    try {
                        String nm = p[0].strip().isEmpty() ? ("seat_" + out.size()) : p[0].strip();
                        float x = Float.parseFloat(p[1].strip());
                        float y = Float.parseFloat(p[2].strip());
                        float z = Float.parseFloat(p[3].strip());
                        boolean steer = p.length >= 5 ? "1".equals(p[4].strip()) || "true".equalsIgnoreCase(p[4].strip()) : out.isEmpty();
                        boolean shoot = p.length >= 6 && ("1".equals(p[5].strip()) || "true".equalsIgnoreCase(p[5].strip()));
                        String bone = p.length >= 7 ? p[6].strip() : "";
                        out.add(new SeatDef(nm, x, y, z, steer, shoot, bone));
                    } catch (NumberFormatException ignored) {
                    }
                }
            } else {
                // Дружелюбный скриптовый формат: "driver 0 0.8 0.6 [shoot] [bone=seat_1]" или "passenger -0.6 0.8 -0.4"
                String[] tok = e.split("\\s+");
                if (tok.length >= 4) {
                    try {
                        String nm = tok[0].strip().toLowerCase(Locale.ROOT);
                        float x = Float.parseFloat(tok[1]);
                        float y = Float.parseFloat(tok[2]);
                        float z = Float.parseFloat(tok[3]);
                        boolean steer = nm.equals("driver") || nm.equals("pilot") || nm.equals("helm") || out.isEmpty();
                        boolean shoot = false;
                        String bone = "";
                        for (int k = 4; k < tok.length; k++) {
                            String opt = tok[k].strip().toLowerCase(Locale.ROOT);
                            if (opt.equals("steer") || opt.equals("driver") || opt.equals("can_steer")) steer = true;
                            else if (opt.equals("no_steer") || opt.equals("passenger")) steer = false;
                            else if (opt.equals("shoot") || opt.equals("can_shoot") || opt.equals("gunner")) shoot = true;
                            else if (opt.startsWith("bone=")) bone = tok[k].substring(5).strip();
                        }
                        out.add(new SeatDef(nm, x, y, z, steer, shoot, bone));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        return Collections.unmodifiableList(out);
    }

    public String namespace() {
        int colon = id.indexOf(':');
        return colon >= 0 ? id.substring(0, colon) : "scriptcraft";
    }

    public String path() {
        int colon = id.indexOf(':');
        return colon >= 0 ? id.substring(colon + 1) : id;
    }

    public String effectiveModel() {
        return (model != null && !model.isBlank()) ? model : id;
    }

    public String effectiveTexture() {
        return (texture != null && !texture.isBlank()) ? texture : (namespace() + ":textures/entity/" + path() + ".png");
    }

    public String effectiveAnimationFile() {
        return (animation != null && !animation.isBlank()) ? animation : effectiveModel();
    }

    @Nullable
    public static String parseAi(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return AI_PASSIVE;
        }
        return switch (raw.replace("\"", "").strip().toLowerCase(Locale.ROOT)) {
            case "hostile", "monster", "boss", "aggressive", "enemy" -> AI_HOSTILE;
            case "passive", "mob", "wander", "animal", "friendly" -> AI_PASSIVE;
            case "turret", "tower", "sentry", "guard" -> AI_TURRET;
            case "vehicle", "car", "mount", "drive", "ride" -> AI_VEHICLE;
            case "none", "prop", "static", "decor", "statue", "dummy", "false" -> AI_NONE;
            default -> null;
        };
    }
}
