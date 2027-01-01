package com.scriptcraft.script.runtime;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.scriptcraft.ModPaths;
import com.scriptcraft.resources.ResourceIndex;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Общий (сервер + клиент) менеджер динамического хитбокса игрока во время проигрывания анимации (v1.5.8):
 * — Активируется, только если у анимации в редакторе включён тумблер {@code dynamicHitbox: true};
 * — На каждом тике вычисляет реальный 3D-AABB хитбокса и высоту глаз {@code eyeHeight} по текущим позам,
 *   позициям, поворотам (включая Pivot, Torso Parenting, Bendy-lib и масштаб частей) и мировому повороту игрока;
 * — Автоматически и мгновенно сбрасывает хитбокс (и вызывает {@code refreshDimensions} + {@code setBoundingBox})
 *   при остановке анимации, естественном завершении, переходе на другую анимацию без {@code dynamicHitbox},
 *   выходе игрока или остановке сервера.
 */
public final class PlayerAnimHitboxManager {

    public record HitboxBox(double minX, double minY, double minZ,
                            double maxX, double maxY, double maxZ,
                            float eyeHeight) {
        public AABB toWorldAABB(double px, double py, double pz) {
            return new AABB(px + minX, py + minY, pz + minZ, px + maxX, py + maxY, pz + maxZ);
        }

        public EntityDimensions toDimensions() {
            float w = (float) Math.max(0.20, Math.min(16.0, Math.max(maxX - minX, maxZ - minZ)));
            float h = (float) Math.max(0.20, Math.min(16.0, maxY - minY));
            return EntityDimensions.scalable(w, h);
        }
    }

    /** Интерфейс выборки каналов кости (используется и серверным HitboxClip, и клиентским StudioAnimModel.AnimDoc). */
    public interface BonePoseSource {
        /** Возвращает [ex, ey, ez, rxRad, ryRad, rzRad, posActive, rotActive] в тех же единицах, что StudioAnimModel.evalComposedTransform. */
        float[] evalComposed(int boneOrdinal, float tick);
        float evalScale(int boneOrdinal, int axis, float tick);
        /** Возвращает [dirDeg, angDeg] для сгибаемой кости. */
        float[] evalBend(int boneOrdinal, float tick);
        boolean isBoneVisible(int boneOrdinal);
        boolean isTorsoParenting();
    }

    // Порядок костей совпадает с StudioAnimModel.BoneId:
    public static final int B_BODY = 0;
    public static final int B_TORSO = 1;
    public static final int B_HEAD = 2;
    public static final int B_RIGHT_ARM = 3;
    public static final int B_LEFT_ARM = 4;
    public static final int B_RIGHT_LEG = 5;
    public static final int B_LEFT_LEG = 6;

    private static final float[] DEF_X = {0f, 0f, 0f, -5f, 5f, -1.9f, 1.9f};
    private static final float[] DEF_Y = {0f, 0f, 0f, 2f, 2f, 12f, 12f};
    private static final float[] DEF_Z = {0f, 0f, 0f, 0f, 0f, 0.1f, 0.1f};

    // ==================== Серверное и клиентское хранилище ====================

    private static final Map<UUID, HitboxBox> SERVER_BOXES = new ConcurrentHashMap<>();
    private static final Map<UUID, HitboxBox> CLIENT_BOXES = new ConcurrentHashMap<>();
    private static final Map<UUID, ServerRun> SERVER_RUNS = new ConcurrentHashMap<>();

    private record CachedClip(long mtime, HitboxClip clip) {}
    private static final Map<String, CachedClip> SERVER_CLIP_CACHE = new ConcurrentHashMap<>();

    private static final class ServerRun {
        HitboxClip clip;
        long startMs;
        float speed;
        float lastEye = -1f;

        ServerRun(HitboxClip clip, long startMs, float speed) {
            this.clip = clip;
            this.startMs = startMs;
            this.speed = Math.max(0.05f, speed);
        }
    }

    private PlayerAnimHitboxManager() {
    }

    @Nullable
    public static HitboxBox getActiveBox(@Nullable Entity entity) {
        if (!(entity instanceof Player)) return null;
        Map<UUID, HitboxBox> map = entity.level().isClientSide() ? CLIENT_BOXES : SERVER_BOXES;
        return map.isEmpty() ? null : map.get(entity.getUUID());
    }

    // ==================== Серверный жизненный цикл ====================

    public static void onServerPlay(@Nullable ServerPlayer player, String animId, float speed) {
        if (player == null) return;
        UUID id = player.getUUID();
        HitboxClip clip = loadServerClip(animId);
        if (clip == null || !clip.dynamicHitbox) {
            // Перешли на анимацию без динамического хитбокса — немедленно сбрасываем прежний хитбокс!
            clearServer(player);
            return;
        }
        ServerRun run = new ServerRun(clip, System.currentTimeMillis(), speed);
        SERVER_RUNS.put(id, run);
        applyServerBox(player, run, clip.beginTick);
    }

    public static void onServerStop(@Nullable MinecraftServer server, @Nullable UUID uuid) {
        if (uuid == null) return;
        SERVER_RUNS.remove(uuid);
        HitboxBox removed = SERVER_BOXES.remove(uuid);
        if (removed != null && server != null) {
            ServerPlayer p = server.getPlayerList().getPlayer(uuid);
            if (p != null && !p.hasDisconnected()) {
                p.refreshDimensions();
                p.setBoundingBox(p.getDimensions(p.getPose()).makeBoundingBox(p.position()));
            }
        }
    }

    public static void clearServer(@Nullable ServerPlayer player) {
        if (player == null) return;
        UUID id = player.getUUID();
        SERVER_RUNS.remove(id);
        if (SERVER_BOXES.remove(id) != null && !player.hasDisconnected()) {
            player.refreshDimensions();
            player.setBoundingBox(player.getDimensions(player.getPose()).makeBoundingBox(player.position()));
        }
    }

    public static void onServerQuit(@Nullable UUID uuid) {
        if (uuid == null) return;
        SERVER_RUNS.remove(uuid);
        SERVER_BOXES.remove(uuid);
    }

    public static void onServerStopped() {
        SERVER_RUNS.clear();
        SERVER_BOXES.clear();
        SERVER_CLIP_CACHE.clear();
    }

    public static void invalidateCache() {
        SERVER_CLIP_CACHE.clear();
    }

    public static void tickServer(@Nullable MinecraftServer server) {
        if (server == null || SERVER_RUNS.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, ServerRun> e : SERVER_RUNS.entrySet()) {
            UUID id = e.getKey();
            ServerRun run = e.getValue();
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null || p.hasDisconnected() || !p.isAlive()) {
                SERVER_RUNS.remove(id);
                SERVER_BOXES.remove(id);
                continue;
            }
            float elapsedTicks = ((now - run.startMs) / 50.0f) * run.speed + run.clip.beginTick;
            HitboxClip c = run.clip;
            int end = Math.max(1, c.endTick);
            int stop = Math.max(end + 1, c.stopTick);

            if (c.loopMode == ClipLoop.ONCE) {
                if (elapsedTicks >= end && !c.nextAnimation.isEmpty()) {
                    HitboxClip nextClip = loadServerClip(c.nextAnimation);
                    if (nextClip != null && nextClip.dynamicHitbox) {
                        run.clip = nextClip;
                        run.startMs = now;
                        applyServerBox(p, run, nextClip.beginTick);
                        continue;
                    } else {
                        clearServer(p);
                        continue;
                    }
                }
                if (elapsedTicks >= end) {
                    clearServer(p);
                    continue;
                }
                applyServerBox(p, run, Math.min(elapsedTicks, end));
            } else if (c.loopMode == ClipLoop.HOLD_LAST) {
                applyServerBox(p, run, Math.min(elapsedTicks, end));
            } else {
                int ret = Math.max(0, Math.min(end - 1, c.returnTick));
                float t = elapsedTicks <= end ? elapsedTicks : ret + ((elapsedTicks - ret) % Math.max(1, end - ret));
                applyServerBox(p, run, t);
            }
        }
    }

    private static void applyServerBox(ServerPlayer p, ServerRun run, float animTick) {
        float bodyYaw = p.yBodyRot;
        HitboxBox box = computeBox(run.clip, animTick, bodyYaw);
        SERVER_BOXES.put(p.getUUID(), box);
        p.setBoundingBox(box.toWorldAABB(p.getX(), p.getY(), p.getZ()));
        if (Math.abs(box.eyeHeight() - run.lastEye) > 0.04f) {
            run.lastEye = box.eyeHeight();
            p.refreshDimensions();
        }
    }

    // ==================== Клиентский жизненный цикл ====================

    public static void updateClientBox(@Nullable Player player, @Nullable HitboxBox box) {
        if (player == null) return;
        UUID id = player.getUUID();
        if (box == null) {
            clearClient(player);
            return;
        }
        HitboxBox prev = CLIENT_BOXES.put(id, box);
        player.setBoundingBox(box.toWorldAABB(player.getX(), player.getY(), player.getZ()));
        if (prev == null || Math.abs(prev.eyeHeight() - box.eyeHeight()) > 0.04f) {
            player.refreshDimensions();
        }
    }

    public static void clearClient(@Nullable Player player) {
        if (player == null) return;
        if (CLIENT_BOXES.remove(player.getUUID()) != null) {
            player.refreshDimensions();
            player.setBoundingBox(player.getDimensions(player.getPose()).makeBoundingBox(player.position()));
        }
    }

    public static void clearClientByUuid(@Nullable UUID uuid, @Nullable Player maybePlayer) {
        if (uuid == null) return;
        HitboxBox prev = CLIENT_BOXES.remove(uuid);
        if (prev != null && maybePlayer != null) {
            maybePlayer.refreshDimensions();
            maybePlayer.setBoundingBox(maybePlayer.getDimensions(maybePlayer.getPose()).makeBoundingBox(maybePlayer.position()));
        }
    }

    public static java.util.List<UUID> activeClientUuids() {
        if (CLIENT_BOXES.isEmpty()) return java.util.List.of();
        return new java.util.ArrayList<>(CLIENT_BOXES.keySet());
    }

    public static void resetClient() {
        CLIENT_BOXES.clear();
    }

    // ==================== 3D расчёт AABB по позам костей и повороту игрока ====================

    /**
     * Вычисляет мировой AABB относительно {@code (0, 0, 0)} (позиция ног игрока) и высоту глаз {@code eyeHeight}.
     * {@code bodyYawDeg}: {@code player.yBodyRot} в мире (для 3D-вьюпорта редактора передавайте {@code 180f}).
     */
    public static HitboxBox computeBox(BonePoseSource src, float tick, float bodyYawDeg) {
        float[] bodyTr = src.evalComposed(B_BODY, tick);
        float bsx = clampScale(src.evalScale(B_BODY, 0, tick));
        float bsy = clampScale(src.evalScale(B_BODY, 1, tick));
        float bsz = clampScale(src.evalScale(B_BODY, 2, tick));

        // Поворот модели в мир: совпадает с LivingEntityRenderer (rotateY(180 - yBodyRot))
        Matrix4f modelRoot = new Matrix4f()
                .rotateY((float) Math.toRadians(180.0 - bodyYawDeg))
                .translate(bodyTr[0], bodyTr[1] + 0.7f, bodyTr[2])
                .rotateZ(bodyTr[5])
                .rotateY(bodyTr[4])
                .rotateX(bodyTr[3])
                .translate(0f, -0.7f, 0f)
                .scale(-0.9375f * bsx, -0.9375f * bsy, 0.9375f * bsz)
                .translate(0f, -1.501f, 0f);

        double[] bounds = {
                Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY
        };

        // Голова (8×7.2×8 px, верх на 1.80 блока в стоячей позе)
        Matrix4f headM = buildPartMatrix(modelRoot, src, B_HEAD, tick);
        if (src.isBoneVisible(B_HEAD)) {
            expandCuboid(bounds, headM, -4f, -7.2f, -4f, 4f, 0f, 4f);
        }
        // Точка глаз в центре головы (0, -3.6/16, 0) -> 1.62 блока в стоячей позе
        Vector4f eyePt = headM.transform(new Vector4f(0f, -3.6f / 16f, 0f, 1f));

        // Торс (8×12×4 px) + учёт изгиба
        Matrix4f torsoM = buildPartMatrix(modelRoot, src, B_TORSO, tick);
        if (src.isBoneVisible(B_TORSO)) {
            expandLimbWithBend(bounds, torsoM, src.evalBend(B_TORSO, tick), -4f, 0f, -2f, 4f, 12f, 2f);
        }

        // Ноги (4×12×4 px каждая) + учёт изгиба коленей
        if (src.isBoneVisible(B_RIGHT_LEG)) {
            Matrix4f rlM = buildPartMatrix(modelRoot, src, B_RIGHT_LEG, tick);
            expandLimbWithBend(bounds, rlM, src.evalBend(B_RIGHT_LEG, tick), -2f, 0f, -2f, 2f, 12f, 2f);
        }
        if (src.isBoneVisible(B_LEFT_LEG)) {
            Matrix4f llM = buildPartMatrix(modelRoot, src, B_LEFT_LEG, tick);
            expandLimbWithBend(bounds, llM, src.evalBend(B_LEFT_LEG, tick), -2f, 0f, -2f, 2f, 12f, 2f);
        }

        // Если все кости вдруг скрыты — фолбэк на ванильный хитбокс
        if (!Double.isFinite(bounds[0])) {
            return new HitboxBox(-0.3, 0.0, -0.3, 0.3, 1.8, 0.3, 1.62f);
        }

        // Небольшой горизонтальный отступ, чтобы в стоячей позе ширина/глубина соответствовали ванильным ~0.60
        double padXZ = 0.06;
        double minX = Mth.clamp(bounds[0] - padXZ, -16.0, 16.0);
        double maxX = Mth.clamp(bounds[3] + padXZ, -16.0, 16.0);
        double minZ = Mth.clamp(bounds[2] - padXZ, -16.0, 16.0);
        double maxZ = Mth.clamp(bounds[5] + padXZ, -16.0, 16.0);
        // Не опускаем нижнюю грань ниже уровня пола 0.0, чтобы игрок не проваливался сквозь блоки
        double minY = Mth.clamp(Math.max(0.0, bounds[1]), 0.0, 16.0);
        double maxY = Mth.clamp(Math.max(minY + 0.25, bounds[4]), 0.25, 16.0);

        if (maxX - minX < 0.25) {
            double mid = (minX + maxX) * 0.5;
            minX = mid - 0.125;
            maxX = mid + 0.125;
        }
        if (maxZ - minZ < 0.25) {
            double mid = (minZ + maxZ) * 0.5;
            minZ = mid - 0.125;
            maxZ = mid + 0.125;
        }

        float eyeH = Mth.clamp(eyePt.y, 0.15f, 16.0f);
        return new HitboxBox(minX, minY, minZ, maxX, maxY, maxZ, eyeH);
    }

    private static Matrix4f buildPartMatrix(Matrix4f modelRoot, BonePoseSource src, int boneOrd, float tick) {
        float[] tr = src.evalComposed(boneOrd, tick);
        float sx = clampScale(src.evalScale(boneOrd, 0, tick));
        float sy = clampScale(src.evalScale(boneOrd, 1, tick));
        float sz = clampScale(src.evalScale(boneOrd, 2, tick));
        return new Matrix4f(modelRoot)
                .translate(tr[0] / 16f, tr[1] / 16f, tr[2] / 16f)
                .rotateZ(tr[5])
                .rotateY(tr[4])
                .rotateX(tr[3])
                .scale(sx, sy, sz);
    }

    private static void expandLimbWithBend(double[] bounds, Matrix4f m, float[] bendDeg,
                                           float x0, float y0, float z0, float x1, float y1, float z1) {
        float midY = (y0 + y1) * 0.5f;
        // Верхняя половина конечности (без сгиба)
        expandCuboid(bounds, m, x0, y0, z0, x1, midY, z1);
        float ang = bendDeg != null && bendDeg.length >= 2 ? bendDeg[1] : 0f;
        if (Math.abs(ang) < 1.0f) {
            expandCuboid(bounds, m, x0, midY, z0, x1, y1, z1);
            return;
        }
        // Нижняя половина конечности с поворотом в суставе сгиба (midY) по оси rotAxis = (cos(dir), 0, sin(dir))
        float dirRad = (float) Math.toRadians(bendDeg[0]);
        float angRad = (float) Math.toRadians(ang);
        float ax = (float) Math.cos(dirRad);
        float az = (float) Math.sin(dirRad);
        Matrix4f lower = new Matrix4f(m)
                .translate(0f, midY / 16f, 0f)
                .rotate(angRad, ax, 0f, az)
                .translate(0f, -midY / 16f, 0f);
        expandCuboid(bounds, lower, x0, midY, z0, x1, y1, z1);
    }

    private static void expandCuboid(double[] bounds, Matrix4f m,
                                     float x0, float y0, float z0, float x1, float y1, float z1) {
        float[] xs = {x0 / 16f, x1 / 16f};
        float[] ys = {y0 / 16f, y1 / 16f};
        float[] zs = {z0 / 16f, z1 / 16f};
        Vector4f v = new Vector4f();
        for (float px : xs) {
            for (float py : ys) {
                for (float pz : zs) {
                    v.set(px, py, pz, 1f).mul(m);
                    if (v.x < bounds[0]) bounds[0] = v.x;
                    if (v.y < bounds[1]) bounds[1] = v.y;
                    if (v.z < bounds[2]) bounds[2] = v.z;
                    if (v.x > bounds[3]) bounds[3] = v.x;
                    if (v.y > bounds[4]) bounds[4] = v.y;
                    if (v.z > bounds[5]) bounds[5] = v.z;
                }
            }
        }
    }

    private static float clampScale(float s) {
        return Math.max(0.05f, Math.min(8.0f, s));
    }

    // ==================== Серверный легковесный парсер JSON-анимации (без @OnlyIn(Dist.CLIENT)) ====================

    private enum ClipLoop { ONCE, HOLD_LAST, LOOP }

    private enum Ch {
        ROT_X("pitch", true), ROT_Y("yaw", true), ROT_Z("roll", true),
        POS_X("x", false), POS_Y("y", false), POS_Z("z", false),
        BEND_DIR("axis", true), BEND_ANG("bend", true),
        SCALE_X("scaleX", false), SCALE_Y("scaleY", false), SCALE_Z("scaleZ", false),
        PIVOT_X("pivotX", false), PIVOT_Y("pivotY", false), PIVOT_Z("pivotZ", false);

        final String jsonKey;
        final boolean angle;
        Ch(String jsonKey, boolean angle) { this.jsonKey = jsonKey; this.angle = angle; }
        boolean isScale() { return this == SCALE_X || this == SCALE_Y || this == SCALE_Z; }
        boolean isPivot() { return this == PIVOT_X || this == PIVOT_Y || this == PIVOT_Z; }
        boolean isBend() { return this == BEND_DIR || this == BEND_ANG; }
        float defVal() { return isScale() ? 1.0f : 0.0f; }

        @Nullable
        static Ch byKey(String k) {
            if (k == null) return null;
            return switch (k.trim().toLowerCase(Locale.ROOT)) {
                case "pitch", "rot_x", "rotx", "rx" -> ROT_X;
                case "yaw", "rot_y", "roty", "ry" -> ROT_Y;
                case "roll", "rot_z", "rotz", "rz" -> ROT_Z;
                case "x", "pos_x", "posx", "px" -> POS_X;
                case "y", "pos_y", "posy", "py" -> POS_Y;
                case "z", "pos_z", "posz", "pz" -> POS_Z;
                case "axis", "bend_dir", "benddir" -> BEND_DIR;
                case "bend", "bend_ang", "bendang" -> BEND_ANG;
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

    private record KPt(int tick, float val, String ease) {}

    private static final class HitboxClip implements BonePoseSource {
        boolean dynamicHitbox = false;
        boolean torsoParenting = false;
        boolean easingBefore = true;
        int beginTick = 0;
        int endTick = 40;
        int stopTick = 45;
        int returnTick = 0;
        ClipLoop loopMode = ClipLoop.ONCE;
        String nextAnimation = "";

        @SuppressWarnings("unchecked")
        final EnumMap<Ch, TreeMap<Integer, KPt>>[] tracks = new EnumMap[7];

        HitboxClip() {
            for (int i = 0; i < 7; i++) {
                tracks[i] = new EnumMap<>(Ch.class);
                for (Ch c : Ch.values()) {
                    tracks[i].put(c, new TreeMap<>());
                }
            }
        }

        void put(int bone, Ch ch, int tick, float val, String ease) {
            if (bone < 0 || bone >= 7) return;
            tracks[bone].get(ch).put(Math.max(0, tick), new KPt(Math.max(0, tick), val, ease == null ? "LINEAR" : ease));
        }

        boolean has(int bone, Ch ch) {
            return bone >= 0 && bone < 7 && !tracks[bone].get(ch).isEmpty();
        }

        boolean hasPivot(int bone) {
            return has(bone, Ch.PIVOT_X) || has(bone, Ch.PIVOT_Y) || has(bone, Ch.PIVOT_Z);
        }

        boolean hasTorsoKeys() {
            return has(B_TORSO, Ch.ROT_X) || has(B_TORSO, Ch.ROT_Y) || has(B_TORSO, Ch.ROT_Z)
                    || has(B_TORSO, Ch.POS_X) || has(B_TORSO, Ch.POS_Y) || has(B_TORSO, Ch.POS_Z)
                    || hasPivot(B_TORSO);
        }

        float eval(int bone, Ch ch, float tick) {
            float def = ch.defVal();
            if (bone < 0 || bone >= 7) return def;
            TreeMap<Integer, KPt> map = tracks[bone].get(ch);
            if (map.isEmpty()) return def;
            float t = Math.max(0f, tick);
            if (loopMode == ClipLoop.HOLD_LAST && t >= endTick) t = endTick;
            else if (loopMode == ClipLoop.LOOP && endTick > returnTick && t > endTick) {
                t = returnTick + ((t - returnTick) % Math.max(1, endTick - returnTick));
            }
            int fl = (int) Math.floor(t);
            Map.Entry<Integer, KPt> b = map.floorEntry(fl);
            Map.Entry<Integer, KPt> a = map.higherEntry(fl);
            if (b == null && a != null) {
                KPt k1 = a.getValue();
                if (k1.tick == 0) return k1.val;
                float w = evalEase(k1.ease, t / Math.max(1f, k1.tick));
                return ch == Ch.BEND_DIR ? k1.val : (def + (k1.val - def) * w);
            }
            if (b != null && a == null) return b.getValue().val;
            if (b != null) {
                KPt k0 = b.getValue();
                KPt k1 = a.getValue();
                if (k1.tick <= k0.tick) return k0.val;
                float frac = Mth.clamp((t - k0.tick) / (k1.tick - k0.tick), 0f, 1f);
                float w = evalEase(easingBefore ? k1.ease : k0.ease, frac);
                if (ch == Ch.BEND_DIR) {
                    float delta = wrap180(k1.val - k0.val);
                    return wrap180(k0.val + delta * w);
                }
                return k0.val + (k1.val - k0.val) * w;
            }
            return def;
        }

        @Override
        public float[] evalComposed(int bone, float tick) {
            boolean ownPos = has(bone, Ch.POS_X) || has(bone, Ch.POS_Y) || has(bone, Ch.POS_Z);
            boolean ownRot = has(bone, Ch.ROT_X) || has(bone, Ch.ROT_Y) || has(bone, Ch.ROT_Z);
            boolean ownPiv = hasPivot(bone);
            boolean inhTorso = torsoParenting && (bone == B_HEAD || bone == B_RIGHT_ARM || bone == B_LEFT_ARM) && hasTorsoKeys();

            float rx = ownRot ? (float) Math.toRadians(eval(bone, Ch.ROT_X, tick)) : 0f;
            float ry = ownRot ? (float) Math.toRadians(eval(bone, Ch.ROT_Y, tick)) : 0f;
            float rz = ownRot ? (float) Math.toRadians(eval(bone, Ch.ROT_Z, tick)) : 0f;

            if (bone == B_BODY) {
                float ex = ownPos ? -eval(B_BODY, Ch.POS_X, tick) / 16f : 0f;
                float ey = ownPos ? eval(B_BODY, Ch.POS_Y, tick) / 16f : 0f;
                float ez = ownPos ? eval(B_BODY, Ch.POS_Z, tick) / 16f : 0f;
                if (ownPiv && ownRot) {
                    float px = -eval(B_BODY, Ch.PIVOT_X, tick) / 16f;
                    float py = eval(B_BODY, Ch.PIVOT_Y, tick) / 16f;
                    float pz = eval(B_BODY, Ch.PIVOT_Z, tick) / 16f;
                    Matrix4f m = new Matrix4f().translate(ex + px, ey + py, ez + pz)
                            .rotateZ(rz).rotateY(ry).rotateX(rx).translate(-px, -py, -pz);
                    ex = m.m30(); ey = m.m31(); ez = m.m32();
                }
                return new float[]{ex, ey, ez, rx, ry, rz, (ownPos || (ownPiv && ownRot)) ? 1f : 0f, ownRot ? 1f : 0f};
            }

            float tx = ownPos ? (DEF_X[bone] + eval(bone, Ch.POS_X, tick)) : DEF_X[bone];
            float ty = ownPos ? (DEF_Y[bone] - eval(bone, Ch.POS_Y, tick)) : DEF_Y[bone];
            float tz = ownPos ? (DEF_Z[bone] + eval(bone, Ch.POS_Z, tick)) : DEF_Z[bone];
            float px = ownPiv ? eval(bone, Ch.PIVOT_X, tick) : 0f;
            float py = ownPiv ? -eval(bone, Ch.PIVOT_Y, tick) : 0f;
            float pz = ownPiv ? eval(bone, Ch.PIVOT_Z, tick) : 0f;

            Matrix4f selfM = new Matrix4f().translate(tx + px, ty + py, tz + pz)
                    .rotateZ(rz).rotateY(ry).rotateX(rx).translate(-px, -py, -pz);
            if (inhTorso) {
                float ttx = eval(B_TORSO, Ch.POS_X, tick);
                float tty = -eval(B_TORSO, Ch.POS_Y, tick);
                float ttz = eval(B_TORSO, Ch.POS_Z, tick);
                float trx = (float) Math.toRadians(eval(B_TORSO, Ch.ROT_X, tick));
                float tryy = (float) Math.toRadians(eval(B_TORSO, Ch.ROT_Y, tick));
                float trz = (float) Math.toRadians(eval(B_TORSO, Ch.ROT_Z, tick));
                boolean tp = hasPivot(B_TORSO);
                float tpx = tp ? eval(B_TORSO, Ch.PIVOT_X, tick) : 0f;
                float tpy = tp ? -eval(B_TORSO, Ch.PIVOT_Y, tick) : 0f;
                float tpz = tp ? eval(B_TORSO, Ch.PIVOT_Z, tick) : 0f;
                Matrix4f torsoM = new Matrix4f().translate(ttx + tpx, tty + tpy, ttz + tpz)
                        .rotateZ(trz).rotateY(tryy).rotateX(trx).translate(-tpx, -tpy, -tpz);
                torsoM.mul(selfM, selfM);
            }
            float[] eul = extractEulerZYX(selfM);
            return new float[]{selfM.m30(), selfM.m31(), selfM.m32(), eul[0], eul[1], eul[2],
                    (ownPos || (ownPiv && ownRot) || inhTorso) ? 1f : 0f, (ownRot || inhTorso) ? 1f : 0f};
        }

        @Override
        public float evalScale(int bone, int axis, float tick) {
            Ch c = axis == 0 ? Ch.SCALE_X : (axis == 1 ? Ch.SCALE_Y : Ch.SCALE_Z);
            return eval(bone, c, tick);
        }

        @Override
        public float[] evalBend(int bone, float tick) {
            if (!has(bone, Ch.BEND_DIR) && !has(bone, Ch.BEND_ANG)) return new float[]{0f, 0f};
            return new float[]{eval(bone, Ch.BEND_DIR, tick), eval(bone, Ch.BEND_ANG, tick)};
        }

        @Override
        public boolean isBoneVisible(int bone) {
            return true;
        }

        @Override
        public boolean isTorsoParenting() {
            return torsoParenting;
        }
    }

    private static float[] extractEulerZYX(Matrix4f m) {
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

    private static float wrap180(float d) {
        float r = d % 360f;
        if (r > 180f) r -= 360f;
        if (r <= -180f) r += 360f;
        return r;
    }

    private static float evalEase(String raw, float t) {
        float x = Mth.clamp(t, 0f, 1f);
        if (raw == null || raw.isEmpty()) return x;
        String u = raw.toUpperCase(Locale.ROOT);
        if (u.contains("CONSTANT")) return x >= 1f ? 1f : 0f;
        if (u.contains("LINEAR")) return x;
        if (u.contains("SMOOTH")) return x * x * x * (x * (x * 6f - 15f) + 10f);
        if (u.contains("INOUT")) return -((float) Math.cos(Math.PI * x) - 1f) / 2f;
        if (u.contains("OUT")) return (float) Math.sin((x * Math.PI) / 2.0);
        if (u.contains("IN")) return 1f - (float) Math.cos((x * Math.PI) / 2.0);
        return x;
    }

    private static int boneOrdinalByKey(String key) {
        if (key == null) return -1;
        String clean = key.trim().replace("_", "").replace("-", "").toLowerCase(Locale.ROOT);
        return switch (clean) {
            case "body" -> B_BODY;
            case "torso" -> B_TORSO;
            case "head" -> B_HEAD;
            case "rightarm" -> B_RIGHT_ARM;
            case "leftarm" -> B_LEFT_ARM;
            case "rightleg" -> B_RIGHT_LEG;
            case "leftleg" -> B_LEFT_LEG;
            default -> -1;
        };
    }

    @Nullable
    private static HitboxClip loadServerClip(String animId) {
        if (animId == null || animId.isBlank()) return null;
        Path p = findPlayerAnimFile(animId.strip());
        if (p == null) return null;
        try {
            long mtime = Files.getLastModifiedTime(p).toMillis();
            String cacheKey = p.toAbsolutePath().toString();
            CachedClip cached = SERVER_CLIP_CACHE.get(cacheKey);
            if (cached != null && cached.mtime == mtime) return cached.clip;
            String raw = Files.readString(p, StandardCharsets.UTF_8);
            HitboxClip clip = parseClipJson(raw);
            if (clip != null) {
                SERVER_CLIP_CACHE.put(cacheKey, new CachedClip(mtime, clip));
            }
            return clip;
        } catch (Exception e) {
            return null;
        }
    }

    @Nullable
    private static HitboxClip parseClipJson(String json) {
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (!parsed.isJsonObject()) return null;
            JsonObject root = parsed.getAsJsonObject();
            HitboxClip clip = new HitboxClip();
            if (root.has("emote") && root.get("emote").isJsonObject()) {
                JsonObject emote = root.getAsJsonObject("emote");
                clip.dynamicHitbox = emote.has("dynamicHitbox") && readBool(emote.get("dynamicHitbox"), false);
                if (!clip.dynamicHitbox) return clip; // быстрый выход для обычных анимаций
                int fmtVer = root.has("version") && root.get("version").isJsonPrimitive() ? root.get("version").getAsInt() : 3;
                boolean degrees = !emote.has("degrees") || readBool(emote.get("degrees"), true);
                clip.beginTick = emote.has("beginTick") ? emote.get("beginTick").getAsInt() : 0;
                clip.endTick = emote.has("endTick") ? Math.max(1, emote.get("endTick").getAsInt()) : 40;
                clip.stopTick = emote.has("stopTick") ? Math.max(clip.endTick + 1, emote.get("stopTick").getAsInt()) : clip.endTick + 5;
                boolean isLoop = emote.has("isLoop") && readBool(emote.get("isLoop"), false);
                clip.returnTick = emote.has("returnTick") ? emote.get("returnTick").getAsInt() : 0;
                String lm = emote.has("loopMode") ? emote.get("loopMode").getAsString().toUpperCase(Locale.ROOT) : "";
                if (lm.contains("HOLD")) clip.loopMode = ClipLoop.HOLD_LAST;
                else if (lm.contains("LOOP")) clip.loopMode = ClipLoop.LOOP;
                else if (lm.contains("ONCE")) clip.loopMode = ClipLoop.ONCE;
                else clip.loopMode = isLoop ? (clip.returnTick >= clip.endTick ? ClipLoop.HOLD_LAST : ClipLoop.LOOP) : ClipLoop.ONCE;
                clip.torsoParenting = emote.has("torsoParenting") && readBool(emote.get("torsoParenting"), false);
                clip.easingBefore = !emote.has("easeBeforeKeyframe") || readBool(emote.get("easeBeforeKeyframe"), true);
                clip.nextAnimation = emote.has("nextAnimation") && emote.get("nextAnimation").isJsonPrimitive()
                        ? emote.get("nextAnimation").getAsString().strip() : "";

                if (emote.has("moves") && emote.get("moves").isJsonArray()) {
                    for (JsonElement el : emote.getAsJsonArray("moves")) {
                        if (!el.isJsonObject()) continue;
                        JsonObject m = el.getAsJsonObject();
                        int tick = m.has("tick") ? m.get("tick").getAsInt() : 0;
                        String ease = m.has("easing") ? m.get("easing").getAsString() : "LINEAR";
                        int turn = m.has("turn") && m.get("turn").isJsonPrimitive() ? m.get("turn").getAsInt() : 0;
                        for (Map.Entry<String, JsonElement> pe : m.entrySet()) {
                            String pk = pe.getKey();
                            if ("tick".equals(pk) || "easing".equals(pk) || "turn".equals(pk) || "comment".equals(pk)) continue;
                            if (!pe.getValue().isJsonObject()) continue;
                            String mapped = (fmtVer < 3 && "torso".equalsIgnoreCase(pk)) ? "body" : pk;
                            int bone = boneOrdinalByKey(mapped);
                            if (bone < 0) continue;
                            JsonObject pobj = pe.getValue().getAsJsonObject();
                            for (Ch ch : Ch.values()) {
                                if (!pobj.has(ch.jsonKey)) continue;
                                JsonElement vel = pobj.get(ch.jsonKey);
                                if (vel == null || !vel.isJsonPrimitive()) continue;
                                float v = vel.getAsFloat();
                                if (ch.angle) {
                                    if (!degrees) v = (float) Math.toDegrees(v);
                                    if (turn != 0 && !ch.isBend()) v += turn * 360f;
                                } else if (!ch.isScale() && !ch.isPivot()) {
                                    v = engineToUi(bone, ch, v);
                                }
                                clip.put(bone, ch, tick, v, ease);
                            }
                        }
                    }
                }
                return clip;
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private static float engineToUi(int bone, Ch ch, float raw) {
        if (bone == B_BODY) {
            return switch (ch) {
                case POS_X -> -raw * 16f;
                case POS_Y, POS_Z -> raw * 16f;
                default -> raw;
            };
        }
        return switch (ch) {
            case POS_X -> raw - DEF_X[bone];
            case POS_Y -> DEF_Y[bone] - raw;
            case POS_Z -> raw - DEF_Z[bone];
            default -> raw;
        };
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

    @Nullable
    private static Path findPlayerAnimFile(String animId) {
        Path resRoot = ModPaths.resources();
        if (resRoot == null || !Files.isDirectory(resRoot)) return null;
        String clean = animId.strip().replace('\\', '/').toLowerCase(Locale.ROOT);
        if (clean.endsWith(".json")) clean = clean.substring(0, clean.length() - 5);
        String ns = "scriptcraft";
        String path = clean;
        int colon = clean.indexOf(':');
        if (colon > 0) {
            ns = clean.substring(0, colon);
            path = clean.substring(colon + 1);
        }
        if (path.startsWith("player_animation/")) path = path.substring("player_animation/".length());
        else if (path.startsWith("player_animations/")) path = path.substring("player_animations/".length());

        String[] folders = {"player_animation", "player_animations"};
        for (String folder : folders) {
            Path p = ResourceIndex.resolveCaseInsensitive(resRoot, "assets/" + ns + "/" + folder + "/" + path + ".json");
            if (p != null) return p;
        }
        if (colon < 0) {
            Path assets = resRoot.resolve("assets");
            if (Files.isDirectory(assets)) {
                try (Stream<Path> dirs = Files.list(assets)) {
                    for (Path nsDir : dirs.toList()) {
                        if (!Files.isDirectory(nsDir)) continue;
                        for (String folder : folders) {
                            Path p = ResourceIndex.resolveCaseInsensitive(nsDir, folder + "/" + path + ".json");
                            if (p != null) return p;
                        }
                    }
                } catch (Exception ignored) {
                }
            }
        }
        return null;
    }
}
