package com.scriptcraft.script.parser;

import java.util.Map;
import java.util.Set;

/** Numeric per-entity state. Regeneration and delay use game seconds. */
public record AttributeDefinition(String id, String target, String type, double initial,
                                  double min, double max, double regen, double delay) {
    public static final Set<String> KEYS = Set.of("target", "type", "default", "min", "max", "regen", "delay");

    public static AttributeDefinition parse(String id, Map<String, String> props) {
        if (!id.matches("[a-z0-9_][a-z0-9_.:-]*")) throw new IllegalArgumentException("неверный ID атрибута");
        String target = props.getOrDefault("target", "players");
        String type = props.getOrDefault("type", "number");
        if (!Set.of("players", "mobs", "all").contains(target)) throw new IllegalArgumentException("target: players, mobs или all");
        if (!Set.of("number", "shield").contains(type)) throw new IllegalArgumentException("type: number или shield");
        double min = number(props, "min", 0);
        double max = number(props, "max", 20);
        double initial = number(props, "default", max);
        double regen = number(props, "regen", 0);
        double delay = number(props, "delay", 0);
        if (min >= max || initial < min || initial > max || regen < 0 || delay < 0)
            throw new IllegalArgumentException("нужно min < max, default в пределах диапазона, regen и delay >= 0");
        if (type.equals("shield") && min != 0) throw new IllegalArgumentException("для shield нужно min: 0");
        return new AttributeDefinition(id, target, type, initial, min, max, regen, delay);
    }

    private static double number(Map<String, String> props, String key, double fallback) {
        if (!props.containsKey(key)) return fallback;
        try {
            double n = Double.parseDouble(props.get(key));
            if (Double.isFinite(n)) return n;
        } catch (NumberFormatException ignored) {}
        throw new IllegalArgumentException(key + ": ожидается конечное число");
    }

    public double clamp(double value) {
        return Math.min(max, Math.max(min, value));
    }

    public double current(double value, long elapsedTicks) {
        return clamp(value + regen * Math.max(0, elapsedTicks / 20.0 - delay));
    }

    public double absorbed(double available, double damage) {
        return type.equals("shield") ? Math.min(available, damage) : 0;
    }
}
