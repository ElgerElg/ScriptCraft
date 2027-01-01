package com.scriptcraft.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.fml.ModList;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Чистая Java-модель 3D-анимации игрока для редактора в Студии.
 * Использует интуитивные координаты стандарта Blockbench:
 * — Позиция в пикселях (16 px = 1 блок) для всех костей включая {@code body};
 * — {@code +X} вправо на экране (спереди), {@code +Y} ВВЕРХ, {@code +Z} назад (от зрителя), {@code -Z} вперёд.
 */
@OnlyIn(Dist.CLIENT)
public final class StudioAnimModel {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private StudioAnimModel() {
    }

    public enum BoneId {
        BODY("body", "studio.anim.bone.body", 0f, 0f, 0f, true, 0xFFF0B85B),
        TORSO("torso", "studio.anim.bone.torso", 0f, 0f, 0f, true, 0xFF58A6FF),
        HEAD("head", "studio.anim.bone.head", 0f, 0f, 0f, false, 0xFF4CC38A),
        RIGHT_ARM("rightArm", "studio.anim.bone.rarm", -5f, 2f, 0f, true, 0xFFE06C75),
        LEFT_ARM("leftArm", "studio.anim.bone.larm", 5f, 2f, 0f, true, 0xFF61AFEF),
        RIGHT_LEG("rightLeg", "studio.anim.bone.rleg", -1.9f, 12f, 0.1f, true, 0xFFE5C07B),
        LEFT_LEG("leftLeg", "studio.anim.bone.lleg", 1.9f, 12f, 0.1f, true, 0xFFC678DD),
        RIGHT_ITEM("rightItem", "studio.anim.bone.ritem", 0f, 0f, 0f, false, 0xFFF97316),
        LEFT_ITEM("leftItem", "studio.anim.bone.litem", 0f, 0f, 0f, false, 0xFF22D3EE);

        public final String partKey;
        public final String langKey;
        public final float defX;
        public final float defY;
        public final float defZ;
        public final boolean bendable;
        public final int color;

        BoneId(String partKey, String langKey, float defX, float defY, float defZ, boolean bendable, int color) {
            this.partKey = partKey;
            this.langKey = langKey;
            this.defX = defX;
            this.defY = defY;
            this.defZ = defZ;
            this.bendable = bendable;
            this.color = color;
        }

        public static BoneId byPartKey(String key) {
            if (key == null) return null;
            String clean = key.trim().replace("_", "").replace("-", "");
            for (BoneId b : values()) {
                if (b.partKey.equalsIgnoreCase(key) || b.partKey.equalsIgnoreCase(clean)) {
                    return b;
                }
            }
            return null;
        }
    }

    public enum Channel {
        ROT_X("pitch", "Rot X", true, 0xFFEF4444, 5f),
        ROT_Y("yaw", "Rot Y", true, 0xFF22C55E, 5f),
        ROT_Z("roll", "Rot Z", true, 0xFF3B82F6, 5f),
        POS_X("x", "Pos X", false, 0xFFEF4444, 0.5f),
        POS_Y("y", "Pos Y", false, 0xFF22C55E, 0.5f),
        POS_Z("z", "Pos Z", false, 0xFF3B82F6, 0.5f),
        BEND_DIR("axis", "Bend Dir", true, 0xFFA855F7, 5f),
        BEND_ANG("bend", "Bend °", true, 0xFFEC4899, 5f),
        SCALE_X("scaleX", "Scale X", false, 0xFFEF4444, 0.05f),
        SCALE_Y("scaleY", "Scale Y", false, 0xFF22C55E, 0.05f),
        SCALE_Z("scaleZ", "Scale Z", false, 0xFF3B82F6, 0.05f),
        PIVOT_X("pivotX", "Pivot X", false, 0xFFF59E0B, 0.5f),
        PIVOT_Y("pivotY", "Pivot Y", false, 0xFF10B981, 0.5f),
        PIVOT_Z("pivotZ", "Pivot Z", false, 0xFF38BDF8, 0.5f);

        public final String jsonKey;
        public final String shortLabel;
        public final boolean angle;
        public final int axisColor;
        public final float step;

        Channel(String jsonKey, String shortLabel, boolean angle, int axisColor, float step) {
            this.jsonKey = jsonKey;
            this.shortLabel = shortLabel;
            this.angle = angle;
            this.axisColor = axisColor;
            this.step = step;
        }

        public boolean isBend() {
            return this == BEND_DIR || this == BEND_ANG;
        }

        public boolean isScale() {
            return this == SCALE_X || this == SCALE_Y || this == SCALE_Z;
        }

        public boolean isPivot() {
            return this == PIVOT_X || this == PIVOT_Y || this == PIVOT_Z;
        }

        public float defaultValue() {
            return isScale() ? 1.0f : 0.0f;
        }

        public static Channel byAnyKey(String raw) {
            if (raw == null) return null;
            String k = raw.trim().toLowerCase(Locale.ROOT);
            return switch (k) {
                case "pitch", "rot_x", "rotx", "rx" -> ROT_X;
                case "yaw", "rot_y", "roty", "ry" -> ROT_Y;
                case "roll", "rot_z", "rotz", "rz" -> ROT_Z;
                case "x", "pos_x", "posx", "px" -> POS_X;
                case "y", "pos_y", "posy", "py" -> POS_Y;
                case "z", "pos_z", "posz", "pz" -> POS_Z;
                case "axis", "bend_dir", "benddir", "bend_direction", "bend_axis" -> BEND_DIR;
                case "bend", "bend_ang", "bendang", "bend_angle" -> BEND_ANG;
                case "scalex", "scale_x", "sx" -> SCALE_X;
                case "scaley", "scale_y", "sy" -> SCALE_Y;
                case "scalez", "scale_z", "sz" -> SCALE_Z;
                case "pivotx", "pivot_x", "pvx" -> PIVOT_X;
                case "pivoty", "pivot_y", "pvy" -> PIVOT_Y;
                case "pivotz", "pivot_z", "pvz" -> PIVOT_Z;
                default -> null;
            };
        }
    }

    public enum EaseCurve {
        SMOOTH, LINEAR, CONSTANT,
        INOUTSINE, INSINE, OUTSINE,
        INQUAD, OUTQUAD, INOUTQUAD,
        INCUBIC, OUTCUBIC, INOUTCUBIC,
        INQUART, OUTQUART, INOUTQUART,
        INQUINT, OUTQUINT, INOUTQUINT,
        INEXPO, OUTEXPO, INOUTEXPO,
        INCIRC, OUTCIRC, INOUTCIRC,
        INBACK, OUTBACK, INOUTBACK,
        INELASTIC, OUTELASTIC, INOUTELASTIC,
        INBOUNCE, OUTBOUNCE, INOUTBOUNCE;

        public static EaseCurve parse(String raw) {
            if (raw == null || raw.isBlank()) return LINEAR;
            String clean = raw.trim().toUpperCase(Locale.ROOT).replace("_", "").replace("-", "");
            if (clean.startsWith("EASE")) clean = clean.substring(4);
            if (clean.equals("CATMULLROM") || clean.equals("SPLINE") || clean.equals("SMOOTHSTEP")) {
                return SMOOTH;
            }
            for (EaseCurve e : values()) {
                if (e.name().equals(clean)) return e;
            }
            return LINEAR;
        }

        public float eval(float t) {
            float x = Math.max(0f, Math.min(1f, t));
            final float c1 = 1.70158f;
            final float c2 = c1 * 1.525f;
            final float c3 = c1 + 1f;
            final float c4 = (float) ((2.0 * Math.PI) / 3.0);
            final float c5 = (float) ((2.0 * Math.PI) / 4.5);
            return switch (this) {
                case SMOOTH -> x * x * x * (x * (x * 6f - 15f) + 10f); // Smootherstep C2 для превью и крайних сегментов
                case LINEAR -> x;
                case CONSTANT -> x >= 1f ? 1f : 0f;
                case INSINE -> 1f - (float) Math.cos((x * Math.PI) / 2.0);
                case OUTSINE -> (float) Math.sin((x * Math.PI) / 2.0);
                case INOUTSINE -> -((float) Math.cos(Math.PI * x) - 1f) / 2f;
                case INQUAD -> x * x;
                case OUTQUAD -> 1f - (1f - x) * (1f - x);
                case INOUTQUAD -> x < 0.5f ? 2f * x * x : 1f - (float) Math.pow(-2f * x + 2f, 2) / 2f;
                case INCUBIC -> x * x * x;
                case OUTCUBIC -> 1f - (float) Math.pow(1f - x, 3);
                case INOUTCUBIC -> x < 0.5f ? 4f * x * x * x : 1f - (float) Math.pow(-2f * x + 2f, 3) / 2f;
                case INQUART -> x * x * x * x;
                case OUTQUART -> 1f - (float) Math.pow(1f - x, 4);
                case INOUTQUART -> x < 0.5f ? 8f * x * x * x * x : 1f - (float) Math.pow(-2f * x + 2f, 4) / 2f;
                case INQUINT -> x * x * x * x * x;
                case OUTQUINT -> 1f - (float) Math.pow(1f - x, 5);
                case INOUTQUINT -> x < 0.5f ? 16f * x * x * x * x * x : 1f - (float) Math.pow(-2f * x + 2f, 5) / 2f;
                case INEXPO -> x == 0f ? 0f : (float) Math.pow(2.0, 10.0 * x - 10.0);
                case OUTEXPO -> x == 1f ? 1f : 1f - (float) Math.pow(2.0, -10.0 * x);
                case INOUTEXPO -> x == 0f ? 0f : x == 1f ? 1f
                        : x < 0.5f ? (float) Math.pow(2.0, 20.0 * x - 10.0) / 2f
                        : (2f - (float) Math.pow(2.0, -20.0 * x + 10.0)) / 2f;
                case INCIRC -> 1f - (float) Math.sqrt(Math.max(0f, 1f - x * x));
                case OUTCIRC -> (float) Math.sqrt(Math.max(0f, 1f - (x - 1f) * (x - 1f)));
                case INOUTCIRC -> x < 0.5f
                        ? (1f - (float) Math.sqrt(Math.max(0f, 1f - 4f * x * x))) / 2f
                        : ((float) Math.sqrt(Math.max(0f, 1f - (float) Math.pow(-2f * x + 2f, 2))) + 1f) / 2f;
                case INBACK -> c3 * x * x * x - c1 * x * x;
                case OUTBACK -> 1f + c3 * (float) Math.pow(x - 1f, 3) + c1 * (float) Math.pow(x - 1f, 2);
                case INOUTBACK -> x < 0.5f
                        ? ((float) Math.pow(2f * x, 2) * ((c2 + 1f) * 2f * x - c2)) / 2f
                        : ((float) Math.pow(2f * x - 2f, 2) * ((c2 + 1f) * (x * 2f - 2f) + c2) + 2f) / 2f;
                case INELASTIC -> x == 0f ? 0f : x == 1f ? 1f
                        : -(float) Math.pow(2.0, 10.0 * x - 10.0) * (float) Math.sin((x * 10.0 - 10.75) * c4);
                case OUTELASTIC -> x == 0f ? 0f : x == 1f ? 1f
                        : (float) Math.pow(2.0, -10.0 * x) * (float) Math.sin((x * 10.0 - 0.75) * c4) + 1f;
                case INOUTELASTIC -> x == 0f ? 0f : x == 1f ? 1f
                        : x < 0.5f
                        ? -((float) Math.pow(2.0, 20.0 * x - 10.0) * (float) Math.sin((20.0 * x - 11.125) * c5)) / 2f
                        : ((float) Math.pow(2.0, -20.0 * x + 10.0) * (float) Math.sin((20.0 * x - 11.125) * c5)) / 2f + 1f;
                case INBOUNCE -> 1f - bounceOut(1f - x);
                case OUTBOUNCE -> bounceOut(x);
                case INOUTBOUNCE -> x < 0.5f
                        ? (1f - bounceOut(1f - 2f * x)) / 2f
                        : (1f + bounceOut(2f * x - 1f)) / 2f;
            };
        }

        private static float bounceOut(float x) {
            final float n1 = 7.5625f;
            final float d1 = 2.75f;
            if (x < 1f / d1) {
                return n1 * x * x;
            } else if (x < 2f / d1) {
                float t = x - 1.5f / d1;
                return n1 * t * t + 0.75f;
            } else if (x < 2.5f / d1) {
                float t = x - 2.25f / d1;
                return n1 * t * t + 0.9375f;
            } else {
                float t = x - 2.625f / d1;
                return n1 * t * t + 0.984375f;
            }
        }
    }

    public record KeyPoint(int tick, float value, EaseCurve ease) {
    }

    public record KeyRef(BoneId bone, Channel channel, int tick) {
    }

    /** Режим воспроизведения анимации: один раз, остановка на последнем кадре или цикличная. */
    public enum LoopMode {
        ONCE("studio.anim.mode.once"),
        HOLD_LAST("studio.anim.mode.hold_last"),
        LOOP("studio.anim.mode.loop");

        public final String langKey;

        LoopMode(String langKey) {
            this.langKey = langKey;
        }

        public static LoopMode parse(String raw, boolean isLooped, int returnTick, int endTick) {
            if (raw != null && !raw.isBlank()) {
                String k = raw.trim().toUpperCase(Locale.ROOT);
                if (k.equals("HOLD_LAST") || k.equals("HOLD_ON_LAST_FRAME") || k.equals("HOLD")) {
                    return HOLD_LAST;
                }
                if (k.equals("LOOP") || k.equals("TRUE") || k.equals("REPEAT")) {
                    return LOOP;
                }
                if (k.equals("ONCE") || k.equals("PLAY_ONCE") || k.equals("FALSE")) {
                    return ONCE;
                }
            }
            if (isLooped) {
                return returnTick >= endTick && endTick > 0 ? HOLD_LAST : LOOP;
            }
            return ONCE;
        }
    }

    public static final class AnimDoc {
        public String namespace = "scriptcraft";
        public String fileName = "new_anim";
        public String displayName = "New Animation";
        public String author = "ScriptCraft";
        public String description = "";
        public int beginTick = 0;
        public int endTick = 40;
        public int stopTick = 45;
        public LoopMode loopMode = LoopMode.ONCE;
        public boolean looped = false;
        public int returnTick = 0;
        /** Длительность плавного сглаживания (в тиках) при переходе цикла с endTick обратно на returnTick. */
        public int loopBlendTicks = 0;
        public boolean easingBefore = true;
        /** Имя следующей анимации для плавного автоперехода по окончании (например "scriptcraft:idle"). Пусто = без перехода. */
        public String nextAnimation = "";
        /** Длительность кроссфейд-перехода в тиках к {@link #nextAnimation}. */
        public int transitionTicks = 6;
        /** Ведёт ли поворот и сдвиг торса за собой голову и руки (иерархия верхней части тела, v1.5.8). */
        public boolean torsoParenting = false;
        /** Менять ли динамически хитбокс (AABB и высоту глаз) игрока во время проигрывания анимации (v1.5.8). */
        public boolean dynamicHitbox = false;
        public UUID uuid = UUID.randomUUID();

        private final EnumMap<BoneId, EnumMap<Channel, TreeMap<Integer, KeyPoint>>> tracks = new EnumMap<>(BoneId.class);
        private final EnumMap<BoneId, Boolean> boneVisible = new EnumMap<>(BoneId.class);
        private final Deque<String> undoStack = new ArrayDeque<>();
        private final Deque<String> redoStack = new ArrayDeque<>();
        /** O(1) отслеживание правок без сериализации JSON на каждом кадре рендера! */
        private long editVersion = 0L;
        private long savedVersion = 0L;

        public AnimDoc() {
            for (BoneId b : BoneId.values()) {
                EnumMap<Channel, TreeMap<Integer, KeyPoint>> chMap = new EnumMap<>(Channel.class);
                for (Channel c : Channel.values()) {
                    chMap.put(c, new TreeMap<>());
                }
                tracks.put(b, chMap);
                boneVisible.put(b, true);
            }
        }

        public void touch() {
            editVersion++;
        }

        public long version() {
            return editVersion;
        }

        public void clearTracks() {
            for (BoneId b : BoneId.values()) {
                for (Channel c : Channel.values()) {
                    tracks.get(b).get(c).clear();
                }
                boneVisible.put(b, true);
            }
            touch();
        }

        public String fullId() {
            return namespace + ":" + fileName;
        }

        public String serverRelPath() {
            return "resources/assets/" + namespace + "/player_animation/" + fileName + ".json";
        }

        public boolean isBoneVisible(BoneId bone) {
            return boneVisible.getOrDefault(bone, true);
        }

        public void toggleBoneVisible(BoneId bone) {
            boneVisible.put(bone, !isBoneVisible(bone));
        }

        public TreeMap<Integer, KeyPoint> track(BoneId bone, Channel ch) {
            return tracks.get(bone).get(ch);
        }

        public boolean hasKeys(BoneId bone, Channel ch) {
            return !tracks.get(bone).get(ch).isEmpty();
        }

        public boolean boneHasAnyKeys(BoneId bone) {
            for (Channel c : Channel.values()) {
                if (!tracks.get(bone).get(c).isEmpty()) return true;
            }
            return false;
        }

        public boolean boneHasKeyAt(BoneId bone, int tick) {
            for (Channel c : Channel.values()) {
                if (tracks.get(bone).get(c).containsKey(tick)) return true;
            }
            return false;
        }

        public void setLoopMode(LoopMode mode) {
            this.loopMode = mode == null ? LoopMode.ONCE : mode;
            switch (this.loopMode) {
                case ONCE -> this.looped = false;
                case HOLD_LAST -> {
                    this.looped = true;
                    this.returnTick = this.endTick;
                }
                case LOOP -> {
                    this.looped = true;
                    if (this.returnTick >= this.endTick) {
                        this.returnTick = 0;
                    }
                }
            }
            touch();
        }

        public void putKey(BoneId bone, Channel ch, int tick, float value, EaseCurve ease) {
            if (!bone.bendable && ch.isBend()) return;
            int clampedTick = Math.max(0, tick);
            float rounded = Math.round(value * 100f) / 100f;
            if (ch == Channel.BEND_ANG) {
                rounded = Math.max(-180f, Math.min(180f, rounded));
            } else if (ch.isScale()) {
                rounded = Math.max(0.05f, Math.min(8.0f, rounded));
            }
            TreeMap<Integer, KeyPoint> map = tracks.get(bone).get(ch);
            KeyPoint prev = map.get(clampedTick);
            EaseCurve resolvedEase = ease != null ? ease : (prev != null ? prev.ease() : EaseCurve.INOUTSINE);
            map.put(clampedTick, new KeyPoint(clampedTick, rounded, resolvedEase));
            if (clampedTick > endTick) {
                int fadeSpan = Math.max(2, stopTick - endTick);
                endTick = clampedTick;
                stopTick = endTick + fadeSpan;
                if (loopMode == LoopMode.HOLD_LAST) {
                    returnTick = endTick;
                }
            }
            touch();
        }

        /**
         * Вставляет или обновляет ключевой кадр при интерактивном редактировании:
         * 1) Если дорожка была совершенно пустой, а таймлайн уже сдвинут (tick > 0), автоматически
         *    создаёт начальный нейтральный кадр на тике 0 (0 для поворота/сдвига, 1.0 для масштаба);
         * 2) Если на этом тике уже есть кадр и explicitEase == null, сохраняет его собственный Easing!
         */
        public void putKeyInteractive(BoneId bone, Channel ch, int tick, float value, EaseCurve explicitEase) {
            if (!bone.bendable && ch.isBend()) return;
            int clampedTick = Math.max(0, tick);
            TreeMap<Integer, KeyPoint> map = tracks.get(bone).get(ch);
            if (clampedTick > 0 && map.isEmpty()) {
                putKey(bone, ch, 0, ch.defaultValue(), EaseCurve.LINEAR);
            }
            putKey(bone, ch, clampedTick, value, explicitEase);
        }

        /** Конвертирует старые анимации (isEasingBefore == false) к по-кадровому режиму (isEasingBefore == true). */
        public void normalizeToEasingBefore() {
            if (easingBefore) return;
            for (BoneId b : BoneId.values()) {
                for (Channel ch : Channel.values()) {
                    TreeMap<Integer, KeyPoint> map = tracks.get(b).get(ch);
                    if (map.size() < 2) continue;
                    java.util.List<KeyPoint> list = new java.util.ArrayList<>(map.values());
                    for (int i = list.size() - 1; i >= 1; i--) {
                        KeyPoint prev = list.get(i - 1);
                        KeyPoint cur = list.get(i);
                        map.put(cur.tick(), new KeyPoint(cur.tick(), cur.value(), prev.ease()));
                    }
                }
            }
            easingBefore = true;
            touch();
        }

        public void removeKey(BoneId bone, Channel ch, int tick) {
            if (tracks.get(bone).get(ch).remove(tick) != null) {
                touch();
            }
        }

        public float eval(BoneId bone, Channel ch, float tick) {
            return evalRaw(bone, ch, tick, true);
        }

        /** Вычисляет канал без циклического завёртывания (нужно для плавного кроссфейда цикла loopBlendTicks). */
        public float evalUnwrapped(BoneId bone, Channel ch, float tick) {
            return evalRaw(bone, ch, tick, false);
        }

        private float evalRaw(BoneId bone, Channel ch, float tick, boolean applyLoopWrap) {
            float defVal = ch.defaultValue();
            if (!isBoneVisible(bone)) return defVal;
            if (!bone.bendable && ch.isBend()) return defVal;
            TreeMap<Integer, KeyPoint> map = tracks.get(bone).get(ch);
            if (map.isEmpty()) return defVal;

            float t = Math.max(0f, tick);
            if (applyLoopWrap) {
                if (loopMode == LoopMode.HOLD_LAST && t >= endTick) {
                    t = endTick;
                } else if (loopMode == LoopMode.LOOP && endTick > returnTick && t > endTick) {
                    int span = Math.max(1, endTick - returnTick);
                    t = returnTick + ((t - returnTick) % span);
                }
            }

            int floorTick = (int) Math.floor(t);
            Map.Entry<Integer, KeyPoint> beforeEntry = map.floorEntry(floorTick);
            Map.Entry<Integer, KeyPoint> afterEntry = map.higherEntry(floorTick);

            if (beforeEntry == null && afterEntry != null) {
                KeyPoint first = afterEntry.getValue();
                if (first.tick == 0) return first.value;
                float frac = Math.max(0f, Math.min(1f, t / Math.max(1f, first.tick)));
                EaseCurve ease = easingBefore ? first.ease : EaseCurve.INOUTSINE;
                float w = ease.eval(frac);
                return ch == Channel.BEND_DIR ? first.value : lerp(defVal, first.value, w);
            }
            if (beforeEntry != null && afterEntry == null) {
                KeyPoint last = beforeEntry.getValue();
                if (loopMode == LoopMode.HOLD_LAST) {
                    return last.value;
                }
                if (loopMode == LoopMode.LOOP) {
                    Map.Entry<Integer, KeyPoint> loopTarget = map.ceilingEntry(returnTick);
                    if (loopTarget != null && last.tick < endTick) {
                        int totalSpan = (endTick - last.tick) + (loopTarget.getKey() - returnTick);
                        if (totalSpan > 0) {
                            float frac = Math.max(0f, Math.min(1f, (t - last.tick) / totalSpan));
                            EaseCurve ease = easingBefore ? loopTarget.getValue().ease : last.ease;
                            float w = ease.eval(frac);
                            if (ch == Channel.BEND_DIR) {
                                return lerpAngleDeg(last.value, loopTarget.getValue().value, w);
                            }
                            return lerp(last.value, loopTarget.getValue().value, w);
                        }
                    }
                    return last.value;
                }
                if (t <= endTick) {
                    return last.value;
                }
                int fadeSpan = Math.max(1, stopTick - endTick);
                if (t >= stopTick) return defVal;
                float frac = Math.max(0f, Math.min(1f, (t - endTick) / fadeSpan));
                float w = EaseCurve.INOUTSINE.eval(frac);
                return ch == Channel.BEND_DIR ? last.value : lerp(last.value, defVal, w);
            }
            if (beforeEntry != null) {
                KeyPoint k0 = beforeEntry.getValue();
                KeyPoint k1 = afterEntry.getValue();
                if (k1.tick <= k0.tick) return k0.value;
                float frac = Math.max(0f, Math.min(1f, (t - k0.tick) / (k1.tick - k0.tick)));
                EaseCurve ease = easingBefore ? k1.ease : k0.ease;
                if (ease == EaseCurve.SMOOTH) {
                    Map.Entry<Integer, KeyPoint> prevEntry = map.lowerEntry(k0.tick);
                    Map.Entry<Integer, KeyPoint> nextEntry = map.higherEntry(k1.tick);
                    float p0 = prevEntry != null ? prevEntry.getValue().value : k0.value;
                    float p1 = k0.value;
                    float p2 = k1.value;
                    float p3 = nextEntry != null ? nextEntry.getValue().value : k1.value;
                    if (ch == Channel.BEND_DIR) {
                        p0 = p1 + shortestAngleDeltaDeg(p1, p0);
                        p2 = p1 + shortestAngleDeltaDeg(p1, p2);
                        p3 = p2 + shortestAngleDeltaDeg(p2, p3);
                    }
                    float val = catmullRom(p0, p1, p2, p3, frac);
                    return ch.isScale() ? Math.max(0.05f, val) : val;
                }
                float w = ease.eval(frac);
                if (ch == Channel.BEND_DIR) {
                    return lerpAngleDeg(k0.value, k1.value, w);
                }
                return lerp(k0.value, k1.value, w);
            }
            return defVal;
        }

        /**
         * Глобально корректная интерполяция пары изгиба (axis, bend) в градусах:
         * — канонизирует пары (-bend, axis) == (+bend, axis ± 180°);
         * — устраняет перевороты конечностей на стыке ±180° (как в Blender/Emotecraft/SPE);
         * — устраняет паразитный боковой выворот при сгибании из прямой позиции (bend = 0 -> bend != 0).
         */
        public float[] evalBend(BoneId bone, float tick) {
            if (!isBoneVisible(bone) || !bone.bendable) {
                return new float[]{0f, 0f};
            }
            TreeMap<Integer, KeyPoint> dirMap = tracks.get(bone).get(Channel.BEND_DIR);
            TreeMap<Integer, KeyPoint> angMap = tracks.get(bone).get(Channel.BEND_ANG);
            if (dirMap.isEmpty() && angMap.isEmpty()) {
                return new float[]{0f, 0f};
            }

            float t = Math.max(0f, tick);
            if (loopMode == LoopMode.HOLD_LAST && t >= endTick) {
                t = endTick;
            } else if (loopMode == LoopMode.LOOP && endTick > returnTick && t > endTick) {
                int span = Math.max(1, endTick - returnTick);
                t = returnTick + ((t - returnTick) % span);
            }

            java.util.TreeSet<Integer> union = new java.util.TreeSet<>();
            union.addAll(dirMap.keySet());
            union.addAll(angMap.keySet());

            int floorTick = (int) Math.floor(t);
            Integer t0 = union.floor(floorTick);
            Integer t1 = union.higher(floorTick);

            if (t0 == null && t1 != null) {
                float d1 = evalRaw(bone, Channel.BEND_DIR, t1, false);
                float a1 = evalRaw(bone, Channel.BEND_ANG, t1, false);
                if (t1 == 0) return canonicalBendDeg(d1, a1);
                KeyPoint kA = angMap.get(t1);
                KeyPoint kD = dirMap.get(t1);
                EaseCurve ease = easingBefore
                        ? (kA != null ? kA.ease : (kD != null ? kD.ease : EaseCurve.INOUTSINE))
                        : EaseCurve.INOUTSINE;
                float frac = Math.max(0f, Math.min(1f, t / Math.max(1f, t1)));
                return blendBendDeg(d1, 0f, d1, a1, ease.eval(frac));
            }
            if (t0 != null && t1 == null) {
                float d0 = evalRaw(bone, Channel.BEND_DIR, t0, false);
                float a0 = evalRaw(bone, Channel.BEND_ANG, t0, false);
                if (loopMode == LoopMode.HOLD_LAST) {
                    return canonicalBendDeg(d0, a0);
                }
                if (loopMode == LoopMode.LOOP) {
                    Integer lt = union.ceiling(returnTick);
                    if (lt != null && t0 < endTick) {
                        int totalSpan = (endTick - t0) + (lt - returnTick);
                        if (totalSpan > 0) {
                            float dL = evalRaw(bone, Channel.BEND_DIR, lt, false);
                            float aL = evalRaw(bone, Channel.BEND_ANG, lt, false);
                            KeyPoint kL = angMap.get(lt) != null ? angMap.get(lt) : dirMap.get(lt);
                            KeyPoint k0 = angMap.get(t0) != null ? angMap.get(t0) : dirMap.get(t0);
                            EaseCurve ease = easingBefore
                                    ? (kL != null ? kL.ease : EaseCurve.INOUTSINE)
                                    : (k0 != null ? k0.ease : EaseCurve.INOUTSINE);
                            float frac = Math.max(0f, Math.min(1f, (t - t0) / totalSpan));
                            return blendBendDeg(d0, a0, dL, aL, ease.eval(frac));
                        }
                    }
                    return canonicalBendDeg(d0, a0);
                }
                if (t <= endTick) {
                    return canonicalBendDeg(d0, a0);
                }
                int fadeSpan = Math.max(1, stopTick - endTick);
                if (t >= stopTick) return new float[]{0f, 0f};
                float frac = Math.max(0f, Math.min(1f, (t - endTick) / fadeSpan));
                return blendBendDeg(d0, a0, d0, 0f, EaseCurve.INOUTSINE.eval(frac));
            }
            if (t0 != null) {
                float d0 = evalRaw(bone, Channel.BEND_DIR, t0, false);
                float a0 = evalRaw(bone, Channel.BEND_ANG, t0, false);
                float d1 = evalRaw(bone, Channel.BEND_DIR, t1, false);
                float a1 = evalRaw(bone, Channel.BEND_ANG, t1, false);
                if (t1 <= t0) return canonicalBendDeg(d0, a0);
                KeyPoint k0 = angMap.get(t0) != null ? angMap.get(t0) : dirMap.get(t0);
                KeyPoint k1 = angMap.get(t1) != null ? angMap.get(t1) : dirMap.get(t1);
                EaseCurve ease = easingBefore
                        ? (k1 != null ? k1.ease : EaseCurve.LINEAR)
                        : (k0 != null ? k0.ease : EaseCurve.LINEAR);
                float frac = Math.max(0f, Math.min(1f, (t - t0) / (t1 - t0)));
                if (ease == EaseCurve.SMOOTH) {
                    Integer tp = union.lower(t0);
                    Integer tn = union.higher(t1);
                    float[] v0 = bendToVec2(tp != null ? evalRaw(bone, Channel.BEND_DIR, tp, false) : d0,
                            tp != null ? evalRaw(bone, Channel.BEND_ANG, tp, false) : a0);
                    float[] v1 = bendToVec2(d0, a0);
                    float[] v2 = bendToVec2(d1, a1);
                    float[] v3 = bendToVec2(tn != null ? evalRaw(bone, Channel.BEND_DIR, tn, false) : d1,
                            tn != null ? evalRaw(bone, Channel.BEND_ANG, tn, false) : a1);
                    float vx = catmullRom(v0[0], v1[0], v2[0], v3[0], frac);
                    float vy = catmullRom(v0[1], v1[1], v2[1], v3[1], frac);
                    return vec2ToBend(vx, vy);
                }
                return blendBendDeg(d0, a0, d1, a1, ease.eval(frac));
            }
            return new float[]{0f, 0f};
        }

        /** Сглаживает цикл (loopBlendTicks > 0) на стыке endTick -> returnTick после первого прохода. */
        public boolean hasLoopBlend() {
            return loopMode == LoopMode.LOOP && loopBlendTicks > 0 && endTick > returnTick;
        }

        public int effectiveLoopBlendTicks() {
            if (!hasLoopBlend()) return 0;
            int span = Math.max(1, endTick - returnTick);
            return Math.max(1, Math.min(loopBlendTicks, Math.max(1, span / 2)));
        }

        public static float wrapAngleDeg180(float deg) {
            float r = deg % 360f;
            if (r > 180f) r -= 360f;
            if (r <= -180f) r += 360f;
            return r;
        }

        public static float shortestAngleDeltaDeg(float fromDeg, float toDeg) {
            return wrapAngleDeg180(toDeg - fromDeg);
        }

        public static float lerpAngleDeg(float aDeg, float bDeg, float t) {
            return wrapAngleDeg180(aDeg + shortestAngleDeltaDeg(aDeg, bDeg) * t);
        }

        public static float[] canonicalBendDeg(float dirDeg, float angDeg) {
            if (Math.abs(angDeg) < 1e-4f) {
                return new float[]{0f, 0f};
            }
            if (angDeg < 0f) {
                return new float[]{wrapAngleDeg180(dirDeg + 180f), -angDeg};
            }
            return new float[]{wrapAngleDeg180(dirDeg), angDeg};
        }

        private static float[] bendToVec2(float dirDeg, float angDeg) {
            double r = Math.toRadians(dirDeg);
            return new float[]{(float) (angDeg * Math.cos(r)), (float) (angDeg * Math.sin(r))};
        }

        private static float[] vec2ToBend(float vx, float vy) {
            float mag = (float) Math.hypot(vx, vy);
            if (mag < 1e-4f) return new float[]{0f, 0f};
            float dir = (float) Math.toDegrees(Math.atan2(vy, vx));
            return new float[]{wrapAngleDeg180(dir), Math.min(180f, mag)};
        }

        /**
         * Плавно смешивает два состояния изгиба (dir0, ang0) -> (dir1, ang1) без скачков через ±180°
         * и без паразитного бокового скручивания при выходе из/в нулевой изгиб.
         */
        public static float[] blendBendDeg(float dir0, float ang0, float dir1, float ang1, float w) {
            if (w <= 0.0001f) return canonicalBendDeg(dir0, ang0);
            if (w >= 0.9999f) return canonicalBendDeg(dir1, ang1);
            float[] c0 = canonicalBendDeg(dir0, ang0);
            float[] c1 = canonicalBendDeg(dir1, ang1);
            float d0 = c0[0], a0 = c0[1];
            float d1 = c1[0], a1 = c1[1];
            float delta = shortestAngleDeltaDeg(d0, d1);
            if (a0 > 1.0f && a1 > 1.0f && Math.abs(delta) < 175.0f) {
                return new float[]{wrapAngleDeg180(d0 + delta * w), lerp(a0, a1, w)};
            }
            float[] v0 = bendToVec2(d0, a0);
            float[] v1 = bendToVec2(d1, a1);
            return vec2ToBend(lerp(v0[0], v1[0], w), lerp(v0[1], v1[1], w));
        }

        private static float catmullRom(float p0, float p1, float p2, float p3, float t) {
            float t2 = t * t;
            float t3 = t2 * t;
            return 0.5f * ((2f * p1)
                    + (-p0 + p2) * t
                    + (2f * p0 - 5f * p1 + 4f * p2 - p3) * t2
                    + (-p0 + 3f * p1 - 3f * p2 + p3) * t3);
        }

        public boolean hasPivotKeys(BoneId bone) {
            return hasKeys(bone, Channel.PIVOT_X) || hasKeys(bone, Channel.PIVOT_Y) || hasKeys(bone, Channel.PIVOT_Z);
        }

        public boolean hasTorsoTransformKeys() {
            return hasKeys(BoneId.TORSO, Channel.ROT_X) || hasKeys(BoneId.TORSO, Channel.ROT_Y) || hasKeys(BoneId.TORSO, Channel.ROT_Z)
                    || hasKeys(BoneId.TORSO, Channel.POS_X) || hasKeys(BoneId.TORSO, Channel.POS_Y) || hasKeys(BoneId.TORSO, Channel.POS_Z)
                    || hasPivotKeys(BoneId.TORSO);
        }

        /**
         * Вычисляет итоговую позицию (в единицах движка) и поворот (в радианах ZYX) для кости с учётом:
         * 1) пользовательского центра вращения (Pivot X/Y/Z: {@code Translate(T + P) * R * Translate(-P)});
         * 2) иерархии торса ({@link #torsoParenting}): если включено, голова и руки наследуют поворот и сдвиг торса!
         * Возвращает {@code [engineX, engineY, engineZ, rotXRad, rotYRad, rotZRad, posActive(0|1), rotActive(0|1)]}.
         */
        public float[] evalComposedTransform(BoneId bone, float tick) {
            boolean ownPos = hasKeys(bone, Channel.POS_X) || hasKeys(bone, Channel.POS_Y) || hasKeys(bone, Channel.POS_Z);
            boolean ownRot = hasKeys(bone, Channel.ROT_X) || hasKeys(bone, Channel.ROT_Y) || hasKeys(bone, Channel.ROT_Z);
            boolean ownPivot = hasPivotKeys(bone);
            boolean inheritTorso = torsoParenting
                    && (bone == BoneId.HEAD || bone == BoneId.RIGHT_ARM || bone == BoneId.LEFT_ARM)
                    && hasTorsoTransformKeys();

            float rx = ownRot ? (float) Math.toRadians(eval(bone, Channel.ROT_X, tick)) : 0f;
            float ry = ownRot ? (float) Math.toRadians(eval(bone, Channel.ROT_Y, tick)) : 0f;
            float rz = ownRot ? (float) Math.toRadians(eval(bone, Channel.ROT_Z, tick)) : 0f;

            if (bone == BoneId.BODY) {
                float ex = ownPos ? uiPosToEngine(BoneId.BODY, Channel.POS_X, eval(BoneId.BODY, Channel.POS_X, tick), 0f) : 0f;
                float ey = ownPos ? uiPosToEngine(BoneId.BODY, Channel.POS_Y, eval(BoneId.BODY, Channel.POS_Y, tick), 0f) : 0f;
                float ez = ownPos ? uiPosToEngine(BoneId.BODY, Channel.POS_Z, eval(BoneId.BODY, Channel.POS_Z, tick), 0f) : 0f;
                if (ownPivot && ownRot) {
                    float px = uiPosToEngine(BoneId.BODY, Channel.POS_X, eval(BoneId.BODY, Channel.PIVOT_X, tick), 0f);
                    float py = uiPosToEngine(BoneId.BODY, Channel.POS_Y, eval(BoneId.BODY, Channel.PIVOT_Y, tick), 0f);
                    float pz = uiPosToEngine(BoneId.BODY, Channel.POS_Z, eval(BoneId.BODY, Channel.PIVOT_Z, tick), 0f);
                    org.joml.Matrix4f m = new org.joml.Matrix4f()
                            .translate(ex + px, ey + py, ez + pz)
                            .rotateZ(rz).rotateY(ry).rotateX(rx)
                            .translate(-px, -py, -pz);
                    ex = m.m30();
                    ey = m.m31();
                    ez = m.m32();
                }
                boolean posAct = ownPos || (ownPivot && ownRot);
                return new float[]{ex, ey, ez, rx, ry, rz, posAct ? 1f : 0f, ownRot ? 1f : 0f};
            }

            float tx = ownPos ? uiPosToEngine(bone, Channel.POS_X, eval(bone, Channel.POS_X, tick), bone.defX) : bone.defX;
            float ty = ownPos ? uiPosToEngine(bone, Channel.POS_Y, eval(bone, Channel.POS_Y, tick), bone.defY) : bone.defY;
            float tz = ownPos ? uiPosToEngine(bone, Channel.POS_Z, eval(bone, Channel.POS_Z, tick), bone.defZ) : bone.defZ;

            float px = ownPivot ? eval(bone, Channel.PIVOT_X, tick) : 0f;
            float py = ownPivot ? -eval(bone, Channel.PIVOT_Y, tick) : 0f;
            float pz = ownPivot ? eval(bone, Channel.PIVOT_Z, tick) : 0f;

            org.joml.Matrix4f selfM = new org.joml.Matrix4f()
                    .translate(tx + px, ty + py, tz + pz)
                    .rotateZ(rz).rotateY(ry).rotateX(rx)
                    .translate(-px, -py, -pz);

            if (inheritTorso) {
                float ttx = uiPosToEngine(BoneId.TORSO, Channel.POS_X, eval(BoneId.TORSO, Channel.POS_X, tick), 0f);
                float tty = uiPosToEngine(BoneId.TORSO, Channel.POS_Y, eval(BoneId.TORSO, Channel.POS_Y, tick), 0f);
                float ttz = uiPosToEngine(BoneId.TORSO, Channel.POS_Z, eval(BoneId.TORSO, Channel.POS_Z, tick), 0f);
                float trx = (float) Math.toRadians(eval(BoneId.TORSO, Channel.ROT_X, tick));
                float tryy = (float) Math.toRadians(eval(BoneId.TORSO, Channel.ROT_Y, tick));
                float trz = (float) Math.toRadians(eval(BoneId.TORSO, Channel.ROT_Z, tick));
                boolean tPiv = hasPivotKeys(BoneId.TORSO);
                float tpx = tPiv ? eval(BoneId.TORSO, Channel.PIVOT_X, tick) : 0f;
                float tpy = tPiv ? -eval(BoneId.TORSO, Channel.PIVOT_Y, tick) : 0f;
                float tpz = tPiv ? eval(BoneId.TORSO, Channel.PIVOT_Z, tick) : 0f;
                org.joml.Matrix4f torsoM = new org.joml.Matrix4f()
                        .translate(ttx + tpx, tty + tpy, ttz + tpz)
                        .rotateZ(trz).rotateY(tryy).rotateX(trx)
                        .translate(-tpx, -tpy, -tpz);
                torsoM.mul(selfM, selfM);
            }

            float[] eul = extractEulerZYX(selfM);
            boolean posAct = ownPos || (ownPivot && ownRot) || inheritTorso;
            boolean rotAct = ownRot || inheritTorso;
            return new float[]{selfM.m30(), selfM.m31(), selfM.m32(), eul[0], eul[1], eul[2], posAct ? 1f : 0f, rotAct ? 1f : 0f};
        }

        /** Извлекает точные углы Эйлера (rx, ry, rz) в радианах из матрицы порядка R = Rz * Ry * Rx. */
        public static float[] extractEulerZYX(org.joml.Matrix4f m) {
            float sinY = Math.max(-1f, Math.min(1f, -m.m02()));
            float ry = (float) Math.asin(sinY);
            float cosY = (float) Math.cos(ry);
            float rx, rz;
            if (Math.abs(cosY) > 1e-4f) {
                rx = (float) Math.atan2(m.m12(), m.m22());
                rz = (float) Math.atan2(m.m01(), m.m00());
            } else {
                rx = (float) Math.atan2(-m.m21(), m.m11());
                rz = 0f;
            }
            return new float[]{rx, ry, rz};
        }

        public boolean hasAnyScaleKeys() {
            for (BoneId b : BoneId.values()) {
                if (hasKeys(b, Channel.SCALE_X) || hasKeys(b, Channel.SCALE_Y) || hasKeys(b, Channel.SCALE_Z)) {
                    return true;
                }
            }
            return false;
        }

        public boolean hasAnySmoothEasing() {
            for (BoneId b : BoneId.values()) {
                for (Channel ch : Channel.values()) {
                    for (KeyPoint kp : tracks.get(b).get(ch).values()) {
                        if (kp.ease() == EaseCurve.SMOOTH) return true;
                    }
                }
            }
            return false;
        }

        public boolean hasNextAnimation() {
            return nextAnimation != null && !nextAnimation.isBlank();
        }

        /** Адаптер к общему 3D-расчёту динамического хитбокса ({@link com.scriptcraft.script.runtime.PlayerAnimHitboxManager}). */
        public com.scriptcraft.script.runtime.PlayerAnimHitboxManager.BonePoseSource asHitboxSource() {
            BoneId[] vals = BoneId.values();
            return new com.scriptcraft.script.runtime.PlayerAnimHitboxManager.BonePoseSource() {
                @Override
                public float[] evalComposed(int boneOrdinal, float tick) {
                    return evalComposedTransform(vals[boneOrdinal], tick);
                }

                @Override
                public float evalScale(int boneOrdinal, int axis, float tick) {
                    Channel c = axis == 0 ? Channel.SCALE_X : (axis == 1 ? Channel.SCALE_Y : Channel.SCALE_Z);
                    return eval(vals[boneOrdinal], c, tick);
                }

                @Override
                public float[] evalBend(int boneOrdinal, float tick) {
                    return AnimDoc.this.evalBend(vals[boneOrdinal], tick);
                }

                @Override
                public boolean isBoneVisible(int boneOrdinal) {
                    return AnimDoc.this.isBoneVisible(vals[boneOrdinal]);
                }

                @Override
                public boolean isTorsoParenting() {
                    return torsoParenting;
                }
            };
        }

        private static float lerp(float a, float b, float t) {
            return a + (b - a) * t;
        }

        public void mirrorPoseAt(int tick, EaseCurve defaultEase) {
            swapAndMirrorPair(BoneId.RIGHT_ARM, BoneId.LEFT_ARM, tick, defaultEase);
            swapAndMirrorPair(BoneId.RIGHT_LEG, BoneId.LEFT_LEG, tick, defaultEase);
            swapAndMirrorPair(BoneId.RIGHT_ITEM, BoneId.LEFT_ITEM, tick, defaultEase);
            mirrorSingleBone(BoneId.BODY, tick, defaultEase);
            mirrorSingleBone(BoneId.TORSO, tick, defaultEase);
            mirrorSingleBone(BoneId.HEAD, tick, defaultEase);
        }

        private void swapAndMirrorPair(BoneId a, BoneId b, int tick, EaseCurve defaultEase) {
            for (Channel ch : Channel.values()) {
                if (!a.bendable && ch.isBend()) continue;
                boolean hasA = hasKeys(a, ch);
                boolean hasB = hasKeys(b, ch);
                if (!hasA && !hasB) continue;
                float valA = eval(a, ch, tick);
                float valB = eval(b, ch, tick);
                float sign = mirrorSign(ch);
                KeyPoint kpA = track(a, ch).get(tick);
                KeyPoint kpB = track(b, ch).get(tick);
                EaseCurve easeA = kpA != null ? kpA.ease : defaultEase;
                EaseCurve easeB = kpB != null ? kpB.ease : defaultEase;
                putKey(a, ch, tick, valB * sign, easeB);
                putKey(b, ch, tick, valA * sign, easeA);
            }
        }

        private void mirrorSingleBone(BoneId bone, int tick, EaseCurve defaultEase) {
            for (Channel ch : Channel.values()) {
                if (!bone.bendable && ch.isBend()) continue;
                if (!hasKeys(bone, ch)) continue;
                float sign = mirrorSign(ch);
                if (sign < 0f) {
                    float val = eval(bone, ch, tick);
                    KeyPoint kp = track(bone, ch).get(tick);
                    putKey(bone, ch, tick, -val, kp != null ? kp.ease : defaultEase);
                }
            }
        }

        private static float mirrorSign(Channel ch) {
            return switch (ch) {
                case ROT_Y, ROT_Z, POS_X, BEND_DIR, PIVOT_X -> -1f;
                default -> 1f;
            };
        }

        // --- Undo / Redo ---

        public String snapshot() {
            return toStandaloneJson(this);
        }

        public void pushUndo() {
            String snap = snapshot();
            if (!undoStack.isEmpty() && undoStack.peekLast().equals(snap)) {
                return;
            }
            undoStack.addLast(snap);
            while (undoStack.size() > 80) {
                undoStack.removeFirst();
            }
            redoStack.clear();
        }

        public boolean undo() {
            if (undoStack.isEmpty()) return false;
            String cur = snapshot();
            String prev = undoStack.removeLast();
            redoStack.addLast(cur);
            fromStandaloneJson(prev, this);
            touch();
            return true;
        }

        public boolean redo() {
            if (redoStack.isEmpty()) return false;
            String cur = snapshot();
            String next = redoStack.removeLast();
            undoStack.addLast(cur);
            fromStandaloneJson(next, this);
            touch();
            return true;
        }

        public void resetHistory() {
            undoStack.clear();
            redoStack.clear();
            savedVersion = editVersion;
        }

        public void markSaved() {
            savedVersion = editVersion;
        }

        public boolean isDirty() {
            return editVersion != savedVersion;
        }
    }

    // --- Конвертация UI-координат <-> координаты StateCollection движка PlayerAnimator ---

    /** Преобразует смещение UI (в пикселях, +X вправо, +Y вверх) в сырое значение StateCollection. */
    public static float uiPosToEngine(BoneId bone, Channel ch, float uiVal, float stateDefault) {
        if (bone == BoneId.BODY) {
            return switch (ch) {
                case POS_X -> -uiVal / 16f;
                case POS_Y -> uiVal / 16f;
                case POS_Z -> uiVal / 16f;
                default -> uiVal;
            };
        }
        return switch (ch) {
            case POS_X -> stateDefault + uiVal;
            case POS_Y -> stateDefault - uiVal;
            case POS_Z -> stateDefault + uiVal;
            default -> uiVal;
        };
    }

    /** Обратное преобразование из StateCollection движка в UI-координаты (пиксели, +Y вверх). */
    public static float enginePosToUi(BoneId bone, Channel ch, float rawVal, float stateDefault) {
        if (bone == BoneId.BODY) {
            return switch (ch) {
                case POS_X -> -rawVal * 16f;
                case POS_Y -> rawVal * 16f;
                case POS_Z -> rawVal * 16f;
                default -> rawVal;
            };
        }
        return switch (ch) {
            case POS_X -> rawVal - stateDefault;
            case POS_Y -> stateDefault - rawVal;
            case POS_Z -> rawVal - stateDefault;
            default -> rawVal;
        };
    }

    /**
     * Гарантирует допустимый путь ResourceLocation ([a-z0-9/._-]), чтобы PlayerAnimationRegistry
     * никогда не падал с ResourceLocationException при кириллице или пробелах в поле "name".
     */
    public static String safeResourceSlug(String raw, String fallback) {
        String fb = sanitizeSlugOnly(fallback);
        if (fb.isEmpty()) fb = "anim";
        String res = sanitizeSlugOnly(raw);
        return res.isEmpty() ? fb : res;
    }

    private static String sanitizeSlugOnly(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(lower.length());
        boolean prevSep = false;
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '.' || c == '-' || c == '/') {
                sb.append(c);
                prevSep = false;
            } else if (c == '_' || c == ' ') {
                if (!prevSep && !sb.isEmpty()) {
                    sb.append('_');
                    prevSep = true;
                }
            } else {
                String tr = translitRu(c);
                if (!tr.isEmpty()) {
                    sb.append(tr);
                    prevSep = false;
                }
            }
        }
        String out = sb.toString();
        while (out.endsWith("_")) out = out.substring(0, out.length() - 1);
        return out;
    }

    private static String translitRu(char c) {
        return switch (c) {
            case 'а' -> "a"; case 'б' -> "b"; case 'в' -> "v"; case 'г' -> "g"; case 'д' -> "d";
            case 'е', 'ё', 'э' -> "e"; case 'ж' -> "zh"; case 'з' -> "z"; case 'и', 'й', 'ы' -> "i";
            case 'к' -> "k"; case 'л' -> "l"; case 'м' -> "m"; case 'н' -> "n"; case 'о' -> "o";
            case 'п' -> "p"; case 'р' -> "r"; case 'с' -> "s"; case 'т' -> "t"; case 'у' -> "u";
            case 'ф' -> "f"; case 'х' -> "h"; case 'ц' -> "ts"; case 'ч' -> "ch"; case 'ш' -> "sh";
            case 'щ' -> "sch"; case 'ю' -> "yu"; case 'я' -> "ya";
            default -> "";
        };
    }

    // --- Сериализация / десериализация (PlayerAnimator + формат channels/tablurseat + автономный резерв) ---

    public static String serialize(AnimDoc doc) {
        // Всегда сохраняем в расширенном Emotecraft v3 JSON:
        // — 100% совместим с PlayerAnimator (name, emote.moves, pitch/yaw/roll/x/y/z/axis/bend);
        // — сохраняет SCALE_X/Y/Z, кривую SMOOTH и переход nextAnimation + transitionTicks без потерь!
        if (ModList.get().isLoaded("playeranimator")) {
            try {
                PlayerAnimBridge.cacheDoc(doc);
            } catch (Throwable ignored) {
            }
        }
        return toStandaloneJson(doc);
    }

    public static boolean deserialize(String json, AnimDoc out) {
        if (json == null || json.isBlank()) return false;
        // 1) Канальный формат (formatVersion / bones.*.channels.*)
        if (fromChannelsJsonString(json, out)) {
            return true;
        }
        // 2) Наш расширенный парсер Emotecraft JSON (читает scaleX/Y/Z, SMOOTH, nextAnimation, transitionTicks)
        if (fromStandaloneJson(json, out)) {
            return true;
        }
        // 3) Запасной штатный десериализатор PlayerAnimator (Blockbench/GeckoLib animations и старые версии Emotecraft)
        if (ModList.get().isLoaded("playeranimator")) {
            try {
                if (PlayerAnimBridge.deserializeInto(json, out)) {
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    public static String toStandaloneJson(AnimDoc doc) {
        JsonObject root = new JsonObject();
        String safeName = safeResourceSlug(doc.fileName, safeResourceSlug(doc.displayName, "anim"));
        root.addProperty("name", safeName);
        if (doc.displayName != null && !doc.displayName.isBlank()) {
            root.addProperty("title", doc.displayName);
        }
        root.addProperty("author", doc.author == null || doc.author.isBlank() ? "ScriptCraft" : doc.author);
        root.addProperty("description", doc.description == null ? "" : doc.description);
        root.addProperty("version", 3);
        if (doc.uuid != null) {
            root.addProperty("uuid", doc.uuid.toString());
        }

        JsonObject emote = new JsonObject();
        emote.addProperty("beginTick", Math.max(0, doc.beginTick));
        emote.addProperty("endTick", Math.max(1, doc.endTick));
        emote.addProperty("stopTick", Math.max(doc.endTick + 1, doc.stopTick));
        boolean effLoop = doc.loopMode != LoopMode.ONCE;
        int effRet = doc.loopMode == LoopMode.HOLD_LAST
                ? Math.max(1, doc.endTick)
                : Math.max(0, Math.min(doc.endTick, doc.returnTick));
        emote.addProperty("isLoop", effLoop);
        emote.addProperty("returnTick", effRet);
        if (doc.loopBlendTicks > 0) {
            emote.addProperty("loopBlendTicks", Math.max(0, Math.min(100, doc.loopBlendTicks)));
        }
        emote.addProperty("easeBeforeKeyframe", doc.easingBefore);
        emote.addProperty("isEasingBefore", doc.easingBefore);
        emote.addProperty("loopMode", doc.loopMode.name());
        if (doc.nextAnimation != null && !doc.nextAnimation.isBlank()) {
            emote.addProperty("nextAnimation", doc.nextAnimation.strip());
            emote.addProperty("transitionTicks", Math.max(0, Math.min(100, doc.transitionTicks)));
        }
        if (doc.torsoParenting) {
            emote.addProperty("torsoParenting", true);
        }
        if (doc.dynamicHitbox) {
            emote.addProperty("dynamicHitbox", true);
        }
        emote.addProperty("nsfw", false);
        emote.addProperty("degrees", true);

        JsonArray moves = new JsonArray();
        for (BoneId bone : BoneId.values()) {
            for (Channel ch : Channel.values()) {
                if (!bone.bendable && ch.isBend()) continue;
                for (KeyPoint kp : doc.track(bone, ch).values()) {
                    JsonObject m = new JsonObject();
                    m.addProperty("tick", kp.tick);
                    m.addProperty("easing", kp.ease.name());
                    m.addProperty("turn", 0);
                    JsonObject partObj = new JsonObject();
                    float rawVal;
                    if (ch.angle || ch.isScale() || ch.isPivot()) {
                        rawVal = kp.value;
                    } else {
                        float def = ch == Channel.POS_X ? bone.defX : (ch == Channel.POS_Y ? bone.defY : bone.defZ);
                        rawVal = uiPosToEngine(bone, ch, kp.value, def);
                    }
                    partObj.addProperty(ch.jsonKey, rawVal);
                    m.add(bone.partKey, partObj);
                    moves.add(m);
                }
            }
        }
        emote.add("moves", moves);
        root.add("emote", emote);
        return GSON.toJson(root);
    }

    /**
     * Читает формат канальных анимаций (например tablurseat.json):
     * {@code { "formatVersion": 1, "id": "...", "lengthTicks": 40, "loop": "hold_last", "bones": { "right_leg": { "channels": { "rot_x": [{"t": 26, "v": -1.64}] } } } }}
     */
    public static boolean fromChannelsJsonString(String json, AnimDoc out) {
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (!parsed.isJsonObject()) return false;
            JsonObject root = parsed.getAsJsonObject();
            if (!root.has("bones") || !root.get("bones").isJsonObject() || root.has("emote") || root.has("animations")) {
                return false;
            }
            return fromChannelsJson(root, out);
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean fromChannelsJson(JsonObject root, AnimDoc out) {
        out.clearTracks();
        if (root.has("id") && root.get("id").isJsonPrimitive()) {
            String rawId = root.get("id").getAsString();
            if (rawId != null && !rawId.isBlank()) {
                int colon = rawId.indexOf(':');
                if (colon >= 0) {
                    out.namespace = safeResourceSlug(rawId.substring(0, colon), out.namespace);
                    out.fileName = safeResourceSlug(rawId.substring(colon + 1), out.fileName);
                } else if ("new_anim".equals(out.fileName) || out.fileName == null || out.fileName.isBlank()) {
                    out.fileName = safeResourceSlug(rawId, "anim");
                }
                out.displayName = rawId;
            }
        }
        if (root.has("displayName") && root.get("displayName").isJsonPrimitive()) {
            out.displayName = root.get("displayName").getAsString();
        } else if (root.has("title") && root.get("title").isJsonPrimitive()) {
            out.displayName = root.get("title").getAsString();
        } else if (root.has("name") && root.get("name").isJsonPrimitive()) {
            out.displayName = root.get("name").getAsString();
        }
        if (root.has("author") && root.get("author").isJsonPrimitive()) {
            out.author = root.get("author").getAsString();
        }
        if (root.has("description") && root.get("description").isJsonPrimitive()) {
            out.description = root.get("description").getAsString();
        }

        boolean degrees = root.has("degrees") && root.get("degrees").isJsonPrimitive() && root.get("degrees").getAsBoolean();
        int len = root.has("lengthTicks") && root.get("lengthTicks").isJsonPrimitive()
                ? Math.max(1, root.get("lengthTicks").getAsInt())
                : (root.has("endTick") && root.get("endTick").isJsonPrimitive() ? Math.max(1, root.get("endTick").getAsInt()) : 40);
        out.beginTick = root.has("beginTick") && root.get("beginTick").isJsonPrimitive()
                ? Math.max(0, root.get("beginTick").getAsInt()) : 0;
        out.endTick = len;
        out.stopTick = root.has("stopTick") && root.get("stopTick").isJsonPrimitive()
                ? Math.max(len + 1, root.get("stopTick").getAsInt()) : len + 5;
        out.looped = false;
        out.loopMode = LoopMode.ONCE;
        out.returnTick = root.has("returnTick") && root.get("returnTick").isJsonPrimitive()
                ? Math.max(0, root.get("returnTick").getAsInt()) : 0;
        out.easingBefore = true;

        if (root.has("loop") && root.get("loop").isJsonPrimitive()) {
            var lp = root.get("loop").getAsJsonPrimitive();
            if (lp.isBoolean()) {
                out.setLoopMode(lp.getAsBoolean() ? LoopMode.LOOP : LoopMode.ONCE);
            } else if (lp.isString()) {
                out.setLoopMode(LoopMode.parse(lp.getAsString(), false, out.returnTick, out.endTick));
            }
        }

        boolean holdLast = out.loopMode == LoopMode.HOLD_LAST;
        JsonObject bonesObj = root.getAsJsonObject("bones");
        for (Map.Entry<String, JsonElement> boneEntry : bonesObj.entrySet()) {
            BoneId bone = BoneId.byPartKey(boneEntry.getKey());
            if (bone == null || !boneEntry.getValue().isJsonObject()) continue;
            JsonObject boneObj = boneEntry.getValue().getAsJsonObject();
            JsonObject chContainer = boneObj.has("channels") && boneObj.get("channels").isJsonObject()
                    ? boneObj.getAsJsonObject("channels") : boneObj;
            for (Map.Entry<String, JsonElement> chEntry : chContainer.entrySet()) {
                Channel ch = Channel.byAnyKey(chEntry.getKey());
                if (ch == null || !chEntry.getValue().isJsonArray()) continue;
                for (JsonElement kfEl : chEntry.getValue().getAsJsonArray()) {
                    if (!kfEl.isJsonObject()) continue;
                    JsonObject kf = kfEl.getAsJsonObject();
                    int tick = kf.has("t") ? Math.round(kf.get("t").getAsFloat())
                            : (kf.has("tick") ? Math.round(kf.get("tick").getAsFloat()) : 0);
                    float rawVal = kf.has("v") ? kf.get("v").getAsFloat()
                            : (kf.has("value") ? kf.get("value").getAsFloat() : 0f);
                    EaseCurve ease = kf.has("ease") ? EaseCurve.parse(kf.get("ease").getAsString())
                            : (kf.has("easing") ? EaseCurve.parse(kf.get("easing").getAsString()) : EaseCurve.INOUTSINE);
                    float uiVal;
                    if (ch.angle) {
                        uiVal = degrees ? rawVal : (float) Math.toDegrees(rawVal);
                    } else if (ch.isScale()) {
                        uiVal = rawVal;
                    } else {
                        float def = ch == Channel.POS_X ? bone.defX : (ch == Channel.POS_Y ? bone.defY : bone.defZ);
                        uiVal = enginePosToUi(bone, ch, rawVal, def);
                    }
                    out.putKey(bone, ch, tick, uiVal, ease);
                }
            }
        }
        if (holdLast) {
            out.returnTick = out.endTick;
        }
        return true;
    }

    public static boolean fromStandaloneJson(String json, AnimDoc out) {
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (root.has("bones") && root.get("bones").isJsonObject() && !root.has("emote") && !root.has("animations")) {
                return fromChannelsJson(root, out);
            }
            if (!root.has("emote")) {
                return false;
            }
            out.clearTracks();
            if (root.has("title") && root.get("title").isJsonPrimitive()) {
                out.displayName = root.get("title").getAsString();
            } else if (root.has("name") && root.get("name").isJsonPrimitive()) {
                out.displayName = root.get("name").getAsString();
            }
            if (root.has("author") && root.get("author").isJsonPrimitive()) {
                out.author = root.get("author").getAsString();
            }
            if (root.has("description") && root.get("description").isJsonPrimitive()) {
                out.description = root.get("description").getAsString();
            }
            JsonObject emote = root.getAsJsonObject("emote");
            int formatVer = 1;
            if (root.has("version") && root.get("version").isJsonPrimitive()) {
                try {
                    formatVer = root.get("version").getAsInt();
                } catch (Exception ignored) {
                }
            } else if (root.has("format_version") && root.get("format_version").isJsonPrimitive()) {
                try {
                    formatVer = root.get("format_version").getAsInt();
                } catch (Exception ignored) {
                }
            }
            boolean degrees = !emote.has("degrees") || readBool(emote.get("degrees"), true);
            out.beginTick = emote.has("beginTick") ? emote.get("beginTick").getAsInt() : 0;
            out.endTick = emote.has("endTick") ? Math.max(1, emote.get("endTick").getAsInt()) : 40;
            out.stopTick = emote.has("stopTick") ? Math.max(out.endTick + 1, emote.get("stopTick").getAsInt()) : out.endTick + 5;
            out.looped = emote.has("isLoop") && readBool(emote.get("isLoop"), false);
            out.returnTick = emote.has("returnTick")
                    ? emote.get("returnTick").getAsInt()
                    : (emote.has("returnToTick") ? emote.get("returnToTick").getAsInt() : 0);
            out.loopBlendTicks = emote.has("loopBlendTicks") && emote.get("loopBlendTicks").isJsonPrimitive()
                    ? Math.max(0, Math.min(100, emote.get("loopBlendTicks").getAsInt()))
                    : (emote.has("loopSmoothTicks") && emote.get("loopSmoothTicks").isJsonPrimitive()
                    ? Math.max(0, Math.min(100, emote.get("loopSmoothTicks").getAsInt())) : 0);
            String rawLoopMode = emote.has("loopMode") ? emote.get("loopMode").getAsString() : null;
            out.loopMode = LoopMode.parse(rawLoopMode, out.looped, out.returnTick, out.endTick);
            out.looped = out.loopMode != LoopMode.ONCE;
            if (emote.has("easeBeforeKeyframe")) {
                out.easingBefore = readBool(emote.get("easeBeforeKeyframe"), false);
            } else if (emote.has("isEasingBefore")) {
                out.easingBefore = readBool(emote.get("isEasingBefore"), false);
            } else {
                out.easingBefore = false;
            }
            out.nextAnimation = emote.has("nextAnimation") && emote.get("nextAnimation").isJsonPrimitive()
                    ? emote.get("nextAnimation").getAsString().strip() : "";
            out.transitionTicks = emote.has("transitionTicks") && emote.get("transitionTicks").isJsonPrimitive()
                    ? Math.max(0, Math.min(100, emote.get("transitionTicks").getAsInt())) : 6;
            out.torsoParenting = emote.has("torsoParenting") && readBool(emote.get("torsoParenting"), false);
            out.dynamicHitbox = emote.has("dynamicHitbox") && readBool(emote.get("dynamicHitbox"), false);

            if (emote.has("moves") && emote.get("moves").isJsonArray()) {
                for (JsonElement el : emote.getAsJsonArray("moves")) {
                    if (!el.isJsonObject()) continue;
                    JsonObject m = el.getAsJsonObject();
                    int tick = m.has("tick") ? m.get("tick").getAsInt() : 0;
                    EaseCurve ease = m.has("easing") ? EaseCurve.parse(m.get("easing").getAsString()) : EaseCurve.LINEAR;
                    int turn = m.has("turn") && m.get("turn").isJsonPrimitive() ? m.get("turn").getAsInt() : 0;
                    for (Map.Entry<String, JsonElement> partEntry : m.entrySet()) {
                        String rawPartKey = partEntry.getKey();
                        if ("tick".equals(rawPartKey) || "easing".equals(rawPartKey)
                                || "turn".equals(rawPartKey) || "comment".equals(rawPartKey)) {
                            continue;
                        }
                        if (!partEntry.getValue().isJsonObject()) continue;
                        // Emotecraft v1/v2 (formatVer < 3): "torso" соответствует корневой кости "body" (как в KosmX AnimationJson)!
                        String mappedKey = (formatVer < 3 && "torso".equalsIgnoreCase(rawPartKey)) ? "body" : rawPartKey;
                        BoneId bone = BoneId.byPartKey(mappedKey);
                        if (bone == null) continue;
                        JsonObject p = partEntry.getValue().getAsJsonObject();
                        for (Channel ch : Channel.values()) {
                            if (!p.has(ch.jsonKey)) continue;
                            JsonElement vEl = p.get(ch.jsonKey);
                            if (vEl == null || !vEl.isJsonPrimitive()) continue;
                            float v = vEl.getAsFloat();
                            if (ch.angle) {
                                if (!degrees) v = (float) Math.toDegrees(v);
                                if (turn != 0 && !ch.isBend()) {
                                    v += turn * 360f;
                                }
                            } else if (!ch.isScale() && !ch.isPivot()) {
                                float def = ch == Channel.POS_X ? bone.defX : (ch == Channel.POS_Y ? bone.defY : bone.defZ);
                                v = enginePosToUi(bone, ch, v, def);
                            }
                            out.putKey(bone, ch, tick, v, ease);
                        }
                    }
                }
            }
            out.normalizeToEasingBefore();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean readBool(JsonElement el, boolean def) {
        if (el == null || !el.isJsonPrimitive()) return def;
        var p = el.getAsJsonPrimitive();
        if (p.isBoolean()) return p.getAsBoolean();
        if (p.isString()) {
            String s = p.getAsString().trim().toLowerCase(Locale.ROOT);
            if ("true".equals(s) || "1".equals(s) || "yes".equals(s)) return true;
            if ("false".equals(s) || "0".equals(s) || "no".equals(s)) return false;
        }
        return def;
    }
}
