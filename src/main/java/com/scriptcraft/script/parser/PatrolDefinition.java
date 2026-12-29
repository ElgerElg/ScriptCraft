package com.scriptcraft.script.parser;

import java.util.List;
import java.util.Locale;

/**
 * Описание маршрута патрулирования ({@code define patrol "<id>":}) для NPC и мобов.
 */
public record PatrolDefinition(
        String id,
        String world,
        String mode, // loop | pingpong | once
        double speed,
        List<Waypoint> points
) {
    public static final String MODE_LOOP = "loop";
    public static final String MODE_PINGPONG = "pingpong";
    public static final String MODE_ONCE = "once";

    public record Waypoint(
            double x,
            double y,
            double z,
            int waitTicks,
            float lookYaw,
            float lookPitch,
            boolean hasLook
    ) {
    }

    public PatrolDefinition {
        id = id == null ? "" : id.strip().toLowerCase(Locale.ROOT);
        world = world == null ? "" : world.strip();
        mode = normalizeMode(mode);
        speed = Math.max(0.1, Math.min(3.0, speed <= 0 ? 0.9 : speed));
        points = points == null ? List.of() : List.copyOf(points);
    }

    public static String normalizeMode(String raw) {
        if (raw == null) return MODE_LOOP;
        return switch (raw.strip().toLowerCase(Locale.ROOT).replace('-', '_')) {
            case "pingpong", "ping_pong", "back_and_forth", "bounce" -> MODE_PINGPONG;
            case "once", "single", "stop" -> MODE_ONCE;
            default -> MODE_LOOP;
        };
    }
}
