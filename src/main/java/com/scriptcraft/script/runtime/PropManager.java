package com.scriptcraft.script.runtime;

import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.PropAttachPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Серверный менеджер 3D-аттачей (Props) на костях игроков и NPC (обновлён в v1.4.6):
 * поддерживает привязку предметов и .geo.json моделей к любой кости, кадрирование костей ({@code bones}),
 * а также автоматический и ручной риггинг одной .geo.json модели на все 6 частей тела ({@code rigged} / {@code to all}).
 */
public final class PropManager {
    public static final String BONE_ALL = "all";

    public record PropSpec(
            String slotId,
            String bone,
            boolean itemMode,
            String modelOrItem,
            String texture,
            String animation,
            float ox, float oy, float oz,
            float rx, float ry, float rz,
            float scale,
            String boneFilter,
            String rigMap,
            String animFile,
            float animSpeed,
            String animMode,
            boolean fullBright,
            String glowTexture,
            int tintColor
    ) {
        public PropSpec(String slotId, String bone, boolean itemMode, String modelOrItem, String texture, String animation,
                        float ox, float oy, float oz, float rx, float ry, float rz, float scale) {
            this(slotId, bone, itemMode, modelOrItem, texture, animation, ox, oy, oz, rx, ry, rz, scale,
                    "", "", "", 1.0f, "auto", false, "", 0xFFFFFFFF);
        }

        public PropSpec(String slotId, String bone, boolean itemMode, String modelOrItem, String texture, String animation,
                        float ox, float oy, float oz, float rx, float ry, float rz, float scale,
                        String boneFilter, String rigMap) {
            this(slotId, bone, itemMode, modelOrItem, texture, animation, ox, oy, oz, rx, ry, rz, scale,
                    boneFilter, rigMap, "", 1.0f, "auto", false, "", 0xFFFFFFFF);
        }

        public PropSpec {
            boneFilter = boneFilter == null ? "" : boneFilter.strip();
            rigMap = rigMap == null ? "" : rigMap.strip();
            animFile = animFile == null ? "" : animFile.strip();
            animSpeed = Float.isFinite(animSpeed) ? Math.max(0f, Math.min(10f, animSpeed)) : 1.0f;
            animMode = normalizeAnimMode(animMode);
            glowTexture = glowTexture == null ? "" : glowTexture.strip();
        }
    }

    public static String normalizeAnimMode(String raw) {
        if (raw == null || raw.isBlank()) return "auto";
        return switch (raw.strip().toLowerCase(Locale.ROOT).replace("-", "_")) {
            case "loop", "repeat", "cycle" -> "loop";
            case "once", "play_once", "single" -> "once";
            case "hold", "hold_last", "hold_on_last_frame", "freeze" -> "hold";
            default -> "auto";
        };
    }

    public static int parseColorArgb(String raw) {
        if (raw == null || raw.isBlank()) return 0xFFFFFFFF;
        String s = raw.strip();
        if (s.startsWith("#")) s = s.substring(1);
        else if (s.startsWith("0x") || s.startsWith("0X")) s = s.substring(2);
        try {
            if (s.length() == 6) {
                return 0xFF000000 | Integer.parseUnsignedInt(s, 16);
            }
            if (s.length() == 8) {
                return Integer.parseUnsignedInt(s, 16);
            }
        } catch (NumberFormatException ignored) {
        }
        return 0xFFFFFFFF;
    }

    private static final Map<UUID, Map<String, PropSpec>> SERVER_PROPS = new ConcurrentHashMap<>();

    private PropManager() {
    }

    public static String normalizeBone(String raw) {
        if (raw == null) return "body";
        return switch (raw.strip().toLowerCase(Locale.ROOT).replace("-", "_")) {
            case "all", "rig", "rigged", "armor", "full", "body_rig", "limbs" -> BONE_ALL;
            case "head", "helmet", "hat" -> "head";
            case "body", "torso", "chest", "back", "spine" -> "body";
            case "right_arm", "rightarm", "rarm", "r_arm", "arm_r", "right_hand", "mainhand" -> "right_arm";
            case "left_arm", "leftarm", "larm", "l_arm", "arm_l", "left_hand", "offhand" -> "left_arm";
            case "right_leg", "rightleg", "rleg", "r_leg", "leg_r", "right_foot", "right_boot" -> "right_leg";
            case "left_leg", "leftleg", "lleg", "l_leg", "leg_l", "left_foot", "left_boot" -> "left_leg";
            case "off", "none", "hide", "hidden" -> "off";
            default -> "body";
        };
    }

    /** Авто-определение части тела игрока по имени кости из Blockbench / GeckoLib (.geo.json). */
    public static String autoMapGeoBoneToLimb(String geoBoneName) {
        if (geoBoneName == null || geoBoneName.isBlank()) return "body";
        String n = geoBoneName.strip().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        if (n.contains("head") || n.contains("helm") || n.contains("hat") || n.contains("visor")
                || n.contains("mask") || n.contains("glasses") || n.contains("crown") || n.contains("hair") || n.contains("hood")) {
            return "head";
        }
        boolean isRight = n.contains("right") || n.startsWith("r_") || n.endsWith("_r") || n.contains("_r_") || n.startsWith("rarm") || n.startsWith("rleg");
        boolean isLeft = n.contains("left") || n.startsWith("l_") || n.endsWith("_l") || n.contains("_l_") || n.startsWith("larm") || n.startsWith("lleg");
        boolean isArm = n.contains("arm") || n.contains("hand") || n.contains("sleeve")
                || n.contains("shoulder") || n.contains("pauldron") || n.contains("glove") || n.contains("wrist") || n.contains("elbow");
        boolean isLeg = n.contains("leg") || n.contains("boot") || n.contains("foot") || n.contains("feet")
                || n.contains("thigh") || n.contains("knee") || n.contains("shin") || n.contains("shoe") || n.contains("pant");
        if (isArm && isRight) return "right_arm";
        if (isArm && isLeft) return "left_arm";
        if (isLeg && isRight) return "right_leg";
        if (isLeg && isLeft) return "left_leg";
        return "body";
    }

    /** Стандартный пивот части тела в шаблоне игрока Blockbench (в пикселях, 16 px = 1 блок). */
    public static float[] limbAnchorPivot(String limb) {
        return switch (limb) {
            case "head" -> new float[]{0f, 24f, 0f};
            case "right_arm" -> new float[]{-5f, 22f, 0f};
            case "left_arm" -> new float[]{5f, 22f, 0f};
            case "right_leg" -> new float[]{-2f, 12f, 0f};
            case "left_leg" -> new float[]{2f, 12f, 0f};
            default -> new float[]{0f, 24f, 0f}; // body
        };
    }

    /** Разбирает список кадрированных костей "bone1,bone2;bone3" в нижний регистр. */
    public static Set<String> parseBoneFilter(String raw) {
        Set<String> out = new LinkedHashSet<>();
        if (raw == null || raw.isBlank()) return out;
        for (String tok : raw.split("[,;\\s]+")) {
            String clean = tok.strip().toLowerCase(Locale.ROOT);
            if (!clean.isEmpty()) out.add(clean);
        }
        return out;
    }

    /** Разбирает карту риггинга "pauldron_r=right_arm; pauldron_l=left_arm; cape=body; extra=off". */
    public static Map<String, String> parseRigMap(String raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw == null || raw.isBlank()) return out;
        for (String entry : raw.split("[;,]")) {
            String s = entry.strip();
            if (s.isEmpty()) continue;
            int eq = s.indexOf('=');
            if (eq < 0) eq = s.indexOf(':');
            if (eq <= 0 || eq >= s.length() - 1) continue;
            String geoBone = s.substring(0, eq).strip().toLowerCase(Locale.ROOT);
            String limb = normalizeBone(s.substring(eq + 1).strip());
            if (!geoBone.isEmpty()) {
                out.put(geoBone, limb);
            }
        }
        return out;
    }

    public static String encodeRigMap(Map<String, String> map) {
        if (map == null || map.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (var e : map.entrySet()) {
            if (e.getKey() == null || e.getKey().isBlank() || e.getValue() == null || e.getValue().isBlank()) continue;
            if (!sb.isEmpty()) sb.append("; ");
            sb.append(e.getKey().strip()).append('=').append(e.getValue().strip());
        }
        return sb.toString();
    }

    @org.jetbrains.annotations.Nullable
    public static PropSpec getSpec(UUID targetUuid, String slotId) {
        if (targetUuid == null || slotId == null) return null;
        Map<String, PropSpec> map = SERVER_PROPS.get(targetUuid);
        if (map == null) return null;
        return map.get(slotId.strip().toLowerCase(Locale.ROOT));
    }

    public static void attach(MinecraftServer server, UUID targetUuid, PropSpec spec) {
        if (targetUuid == null || spec == null) return;
        String key = spec.slotId().strip().toLowerCase(Locale.ROOT);
        if (key.isEmpty()) key = "default";
        PropSpec clean = new PropSpec(key, normalizeBone(spec.bone()), spec.itemMode(),
                spec.modelOrItem(), spec.texture(), spec.animation(),
                spec.ox(), spec.oy(), spec.oz(), spec.rx(), spec.ry(), spec.rz(), spec.scale(),
                spec.boneFilter(), spec.rigMap(), spec.animFile(), spec.animSpeed(),
                spec.animMode(), spec.fullBright(), spec.glowTexture(), spec.tintColor());
        Map<String, PropSpec> slots = SERVER_PROPS.computeIfAbsent(targetUuid, u -> new ConcurrentHashMap<>());
        PropSpec previous = slots.put(key, clean);
        if (!clean.itemMode() && !clean.animation().isBlank()) {
            if (!AnimationStateTracker.onGeoPropPlay(server, targetUuid, clean)) {
                if (previous == null) slots.remove(key, clean);
                else slots.replace(key, clean, previous);
                return;
            }
        } else {
            AnimationStateTracker.onGeoPropStop(targetUuid, key);
        }
        if (server != null) {
            ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), new PropAttachPacket(
                    PropAttachPacket.ATTACH, targetUuid, clean.slotId(), clean.bone(), clean.itemMode(),
                    clean.modelOrItem(), clean.texture(), clean.animation(),
                    clean.ox(), clean.oy(), clean.oz(), clean.rx(), clean.ry(), clean.rz(), clean.scale(),
                    clean.boneFilter(), clean.rigMap(), clean.animFile(), clean.animSpeed(),
                    clean.animMode(), clean.fullBright(), clean.glowTexture(), clean.tintColor()));
        }
    }

    public static void detach(MinecraftServer server, UUID targetUuid, String slotId) {
        if (targetUuid == null || slotId == null) return;
        String key = slotId.strip().toLowerCase(Locale.ROOT);
        Map<String, PropSpec> map = SERVER_PROPS.get(targetUuid);
        if (map != null) {
            map.remove(key);
            if (map.isEmpty()) SERVER_PROPS.remove(targetUuid);
        }
        AnimationStateTracker.onGeoPropStop(targetUuid, key);
        if (server != null) {
            ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), PropAttachPacket.detach(targetUuid, key));
        }
    }

    public static void clearEntity(MinecraftServer server, UUID targetUuid) {
        if (targetUuid == null) return;
        SERVER_PROPS.remove(targetUuid);
        AnimationStateTracker.onGeoPropClear(targetUuid);
        if (server != null) {
            ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), PropAttachPacket.clearEntity(targetUuid));
        }
    }

    public static void syncToPlayer(ServerPlayer player) {
        if (player == null) return;
        SERVER_PROPS.forEach((uuid, slots) -> slots.values().forEach(spec ->
                ModNetwork.sendTo(player, new PropAttachPacket(
                        PropAttachPacket.ATTACH, uuid, spec.slotId(), spec.bone(), spec.itemMode(),
                        spec.modelOrItem(), spec.texture(), spec.animation(),
                        spec.ox(), spec.oy(), spec.oz(), spec.rx(), spec.ry(), spec.rz(), spec.scale(),
                        spec.boneFilter(), spec.rigMap(), spec.animFile(), spec.animSpeed(),
                        spec.animMode(), spec.fullBright(), spec.glowTexture(), spec.tintColor()))));
    }

    public static void onServerStopped() {
        SERVER_PROPS.clear();
    }
}
