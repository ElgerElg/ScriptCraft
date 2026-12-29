package com.scriptcraft.script.parser;

import java.util.Locale;

/**
 * Описание профиля поведения ИИ ({@code define ai "<id>":}) для NPC ({@code ScriptFakeNpcEntity}),
 * 3D Geo-мобов ({@code ScriptGeoEntity}) и любых ванильных/модовых мобов.
 */
public record AiProfileDefinition(
        String id,
        String patrolId,
        double visionRange,
        float visionFov,
        double hearingRange,
        String targetFilter,       // players | mobs | hostile | all | none
        boolean ignoreCreative,
        String ignorePermission,
        String behavior,           // attack | chase | flee | investigate | observe
        double patrolSpeed,
        double chaseSpeed,
        double attackRange,
        float attackDamage,
        int attackCooldownTicks,
        int loseTimeTicks,
        int investigateTicks,
        boolean openDoors,
        boolean returnHome,
        String idleAnim,
        String walkAnim,
        String chaseAnim,
        String attackAnim,
        String investigateAnim,
        String fleeAnim
) {
    public static final String TARGET_PLAYERS = "players";
    public static final String TARGET_MOBS = "mobs";
    public static final String TARGET_HOSTILE = "hostile";
    public static final String TARGET_ALL = "all";
    public static final String TARGET_NONE = "none";

    public static final String BEHAVIOR_ATTACK = "attack";
    public static final String BEHAVIOR_CHASE = "chase";
    public static final String BEHAVIOR_FLEE = "flee";
    public static final String BEHAVIOR_INVESTIGATE = "investigate";
    public static final String BEHAVIOR_OBSERVE = "observe";

    public static final AiProfileDefinition DEFAULT = new AiProfileDefinition(
            "default", "", 16.0, 110f, 12.0,
            TARGET_PLAYERS, true, "", BEHAVIOR_ATTACK,
            0.85, 1.20, 2.2, 4.0f, 20, 100, 80,
            true, true,
            "", "", "", "", "", ""
    );

    public AiProfileDefinition {
        id = id == null ? "" : id.strip().toLowerCase(Locale.ROOT);
        patrolId = patrolId == null ? "" : patrolId.strip().toLowerCase(Locale.ROOT);
        visionRange = Math.max(0.0, Math.min(96.0, visionRange));
        visionFov = Math.max(10f, Math.min(360f, visionFov));
        hearingRange = Math.max(0.0, Math.min(96.0, hearingRange));
        targetFilter = normalizeTarget(targetFilter);
        ignorePermission = ignorePermission == null ? "" : ignorePermission.strip();
        behavior = normalizeBehavior(behavior);
        patrolSpeed = Math.max(0.1, Math.min(3.0, patrolSpeed));
        chaseSpeed = Math.max(0.1, Math.min(3.5, chaseSpeed));
        attackRange = Math.max(1.0, Math.min(24.0, attackRange));
        attackDamage = Math.max(0f, Math.min(500f, attackDamage));
        attackCooldownTicks = Math.max(4, Math.min(400, attackCooldownTicks));
        loseTimeTicks = Math.max(10, Math.min(2400, loseTimeTicks));
        investigateTicks = Math.max(10, Math.min(2400, investigateTicks));
        idleAnim = idleAnim == null ? "" : idleAnim.strip();
        walkAnim = walkAnim == null ? "" : walkAnim.strip();
        chaseAnim = chaseAnim == null ? "" : chaseAnim.strip();
        attackAnim = attackAnim == null ? "" : attackAnim.strip();
        investigateAnim = investigateAnim == null ? "" : investigateAnim.strip();
        fleeAnim = fleeAnim == null ? "" : fleeAnim.strip();
    }

    public static String normalizeTarget(String raw) {
        if (raw == null) return TARGET_PLAYERS;
        return switch (raw.strip().toLowerCase(Locale.ROOT)) {
            case "player", "players" -> TARGET_PLAYERS;
            case "mob", "mobs", "entities", "living" -> TARGET_MOBS;
            case "hostile", "monsters", "enemies", "enemy" -> TARGET_HOSTILE;
            case "all", "any", "everything" -> TARGET_ALL;
            case "none", "off", "nobody" -> TARGET_NONE;
            default -> TARGET_PLAYERS;
        };
    }

    public static String normalizeBehavior(String raw) {
        if (raw == null) return BEHAVIOR_ATTACK;
        return switch (raw.strip().toLowerCase(Locale.ROOT)) {
            case "chase", "follow", "pursue" -> BEHAVIOR_CHASE;
            case "flee", "run", "escape", "panic" -> BEHAVIOR_FLEE;
            case "investigate", "alert", "inspect" -> BEHAVIOR_INVESTIGATE;
            case "observe", "watch", "look" -> BEHAVIOR_OBSERVE;
            default -> BEHAVIOR_ATTACK;
        };
    }
}
