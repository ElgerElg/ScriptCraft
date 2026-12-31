package com.scriptcraft.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.network.ParticlePacket;
import com.scriptcraft.resources.ResourceIndex;
import com.scriptcraft.script.parser.ParticleDefinition;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Клиентский движок кастомных VFX-частиц и эмиттеров ({@code define particle}, v1.4.4 / v1.5.6):
 * - режимы воспроизведения как у анимаций: {@code once} (проигрывается duration сек и завершается),
 *   {@code loop} (бесконечный цикл до {@code stop vfx}) и {@code burst} (мгновенный залп);
 * - поддержка смещения ({@code offset}), локального пространства сущности ({@code local_space})
 *   и направленного полёта к цели ({@code to <X Y Z | location | entity>});
 * - физика 1-в-1 с 3D-превью FX Studio;
 * - прямой billboard-рендер (Tesselator + disableCull + PositionTexColor) — частицы видны под любым углом.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientParticleSystem {
    private static final class LiveParticle {
        final String dimension;
        double x, y, z;
        float vx, vy, vz;
        float age, maxAge;
        final ParticleDefinition def;
        float rotDeg;
        final float seed;
        final boolean orbitMode;
        double orbitCx, orbitCy, orbitCz;
        float orbitRadius, orbitAngle, orbitAngularSpeed, orbitYVel;

        LiveParticle(String dim, double x, double y, double z, float vx, float vy, float vz,
                     ParticleDefinition def, float seed) {
            this.dimension = dim;
            this.x = x; this.y = y; this.z = z;
            this.vx = vx; this.vy = vy; this.vz = vz;
            this.maxAge = Math.max(0.05f, def.lifetime());
            this.def = def;
            this.seed = seed;
            this.rotDeg = def.spin() != 0f ? seed * 360f : 0f;
            this.orbitMode = false;
        }

        LiveParticle(String dim, double cx, double cy, double cz, float radius, float startAngle,
                     float angularSpeedRad, float yVel, ParticleDefinition def, float seed) {
            this.dimension = dim;
            this.orbitMode = true;
            this.orbitCx = cx; this.orbitCy = cy; this.orbitCz = cz;
            this.orbitRadius = radius;
            this.orbitAngle = startAngle;
            this.orbitAngularSpeed = angularSpeedRad;
            this.orbitYVel = yVel;
            this.x = cx + Math.cos(startAngle) * radius;
            this.y = cy;
            this.z = cz + Math.sin(startAngle) * radius;
            this.vx = 0; this.vy = yVel; this.vz = 0;
            this.maxAge = Math.max(0.05f, def.lifetime());
            this.def = def;
            this.seed = seed;
            this.rotDeg = def.spin() != 0f ? seed * 360f : 0f;
        }
    }

    private static final class ActiveEmitter {
        final String key;
        final String instanceId;
        final String dimension;
        final @Nullable UUID entityUuid;
        final double bx, by, bz;
        final float offX, offY, offZ;
        final String bone;
        final boolean hasTarget;
        final double tx, ty, tz;
        final @Nullable UUID destEntityUuid;
        final float speedMul;
        final boolean loop;
        final float maxDuration; // <= 0 -> infinite (for loop)
        final ParticleDefinition def;
        float elapsed = 0f;
        float accum = 0f;

        ActiveEmitter(String key, String instanceId, String dim, @Nullable UUID uuid,
                      double bx, double by, double bz,
                      float offX, float offY, float offZ, String bone,
                      boolean hasTarget, double tx, double ty, double tz, @Nullable UUID destUuid,
                      float speedMul, boolean loop, float maxDuration, ParticleDefinition def) {
            this.key = key;
            this.instanceId = instanceId == null ? "" : instanceId.strip().toLowerCase(Locale.ROOT);
            this.dimension = dim == null ? "" : dim;
            this.entityUuid = uuid;
            this.bx = bx; this.by = by; this.bz = bz;
            this.offX = offX; this.offY = offY; this.offZ = offZ;
            this.bone = bone == null ? "" : bone.strip().toLowerCase(Locale.ROOT);
            this.hasTarget = hasTarget;
            this.tx = tx; this.ty = ty; this.tz = tz;
            this.destEntityUuid = destUuid;
            this.speedMul = speedMul <= 0.01f ? 1.0f : speedMul;
            this.loop = loop;
            this.maxDuration = maxDuration;
            this.def = def;
        }
    }

    private static final int MAX_PARTICLES = 2200;
    private static final int MAX_EMITTERS = 256;
    private static final AtomicInteger EMITTER_SEQ = new AtomicInteger(1);
    private static @Nullable ResourceLocation softGlowTex;
    private static final List<LiveParticle> LIVE = new ArrayList<>();
    private static final Map<String, ActiveEmitter> EMITTERS = new ConcurrentHashMap<>();
    private static final Random RNG = new Random();
    private static long lastNs = System.nanoTime();
    private static float phaseSec = 0f;

    private ClientParticleSystem() {
    }

    public static void reset() {
        synchronized (LIVE) {
            LIVE.clear();
        }
        EMITTERS.clear();
        SPRITE_CACHE.clear();
    }

    private static ResourceLocation ensureSoftGlowTexture() {
        if (softGlowTex != null) return softGlowTex;
        Minecraft mc = Minecraft.getInstance();
        int sz = 64;
        NativeImage img = new NativeImage(sz, sz, true);
        float c = (sz - 1) * 0.5f;
        for (int y = 0; y < sz; y++) {
            for (int x = 0; x < sz; x++) {
                float dx = (x - c) / c;
                float dy = (y - c) / c;
                float d = (float) Math.sqrt(dx * dx + dy * dy);
                float alpha = d >= 1.0f ? 0.0f : (float) Math.pow(1.0f - d, 1.85);
                int a = Mth.clamp(Math.round(alpha * 255f), 0, 255);
                img.setPixelRGBA(x, y, (a << 24) | 0x00FFFFFF);
            }
        }
        DynamicTexture dyn = new DynamicTexture(img);
        dyn.setFilter(true, false);
        softGlowTex = mc.getTextureManager().register(ScriptCraft.MODID + "_vfx_soft_glow", dyn);
        return softGlowTex;
    }

    /** Клиентский живой тест прямо из FX Studio в 2.6 блоках перед глазами игрока без /sc reload! */
    public static void previewInWorld(ParticleDefinition def, byte playModeOverride) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null || def == null) return;
        Vec3 eye = mc.player.getEyePosition(1.0f);
        Vec3 look = mc.player.getViewVector(1.0f);
        Vec3 pos = eye.add(look.scale(2.6));
        String dim = mc.level.dimension().location().toString();
        boolean hasLineDest = "line".equals(def.shape());
        Vec3 dest = pos.add(look.scale(3.0));
        ParticlePacket fake = new ParticlePacket(
                ParticlePacket.PLAY_WORLD, def.id(), "__studio_preview__", dim,
                pos.x, pos.y, pos.z, false, ParticlePacket.ZERO_UUID,
                def.count(), def.attachBone(), playModeOverride,
                playModeOverride == ParticlePacket.MODE_LOOP ? 4.0f : -1f,
                0f, 0f, 0f,
                hasLineDest, dest.x, dest.y, dest.z, false, ParticlePacket.ZERO_UUID, 1.0f, def);
        onPacket(fake);
    }

    public static void onPacket(ParticlePacket p) {
        if (p == null) return;
        switch (p.action()) {
            case ParticlePacket.CLEAR -> reset();
            case ParticlePacket.STOP_INSTANCE -> {
                String want = (p.instanceId() != null && !p.instanceId().isEmpty() ? p.instanceId() : p.id())
                        .strip().toLowerCase(Locale.ROOT);
                if (want.isEmpty() || "*".equals(want) || "all".equals(want)) {
                    EMITTERS.clear();
                } else {
                    EMITTERS.values().removeIf(em -> matchesWant(em, want));
                }
            }
            case ParticlePacket.PLAY_WORLD, ParticlePacket.ATTACH_BLOCK -> {
                ParticleDefinition def = p.def();
                if (def == null) return;
                byte effMode = resolveEffectiveMode(p.playMode(), p.action() == ParticlePacket.ATTACH_BLOCK, def);
                float dur = p.durationSec() >= 0f ? p.durationSec() : def.duration();
                float ox = def.offX() + p.offX();
                float oy = def.offY() + p.offY();
                float oz = def.offZ() + p.offZ();
                double sx = p.x() + ox, sy = p.y() + oy, sz = p.z() + oz;
                UUID destUuid = p.hasTargetUuid() ? p.destEntityUuid() : null;
                double[] tgt = resolveTargetCoords(Minecraft.getInstance(), p.hasTarget(), p.tx(), p.ty(), p.tz(), destUuid);

                if (effMode == ParticlePacket.MODE_BURST || (effMode == ParticlePacket.MODE_ONCE && dur <= 0.02f)) {
                    int cnt = p.overrideCount() > 0 ? p.overrideCount() : def.count();
                    spawnBurstDirected(p.dimension(), sx, sy, sz, 0f, false, cnt, def,
                            tgt != null, tgt != null ? tgt[0] : 0, tgt != null ? tgt[1] : 0, tgt != null ? tgt[2] : 0,
                            p.speedMul());
                } else {
                    boolean isLoop = effMode == ParticlePacket.MODE_LOOP;
                    float maxDur = isLoop ? (p.durationSec() > 0f ? p.durationSec() : -1f) : Math.max(0.05f, dur);
                    String inst = p.instanceId() == null ? "" : p.instanceId().strip();
                    String key;
                    if (!inst.isEmpty()) {
                        key = "inst:" + inst.toLowerCase(Locale.ROOT);
                    } else if (p.action() == ParticlePacket.ATTACH_BLOCK || isLoop) {
                        key = "b:" + Math.floor(p.x()) + "," + Math.floor(p.y()) + "," + Math.floor(p.z()) + ":" + def.id();
                    } else {
                        key = "once:" + EMITTER_SEQ.incrementAndGet() + ":" + def.id();
                    }
                    if (EMITTERS.size() >= MAX_EMITTERS) evictOldestEmitter();
                    ActiveEmitter em = new ActiveEmitter(key, inst, p.dimension(), null,
                            p.x(), p.y(), p.z(), ox, oy, oz, p.bone(),
                            p.hasTarget() || destUuid != null, p.tx(), p.ty(), p.tz(), destUuid,
                            p.speedMul(), isLoop, maxDur, def);
                    EMITTERS.put(key, em);
                    // Мгновенный первый тик спавна, чтобы эффект стартовал на кадре 0 без паузы
                    int initBurst = p.overrideCount() > 0 ? Math.min(p.overrideCount(), 16)
                            : Math.max(1, Math.min(def.count(), Math.max(2, Math.round(def.rate() * 0.25f))));
                    spawnBurstDirected(p.dimension(), sx, sy, sz, 0f, false, initBurst, def,
                            tgt != null, tgt != null ? tgt[0] : 0, tgt != null ? tgt[1] : 0, tgt != null ? tgt[2] : 0,
                            p.speedMul());
                }
            }
            case ParticlePacket.ATTACH_ENTITY -> {
                ParticleDefinition def = p.def();
                if (def == null || !p.hasUuid()) return;
                byte effMode = resolveEffectiveMode(p.playMode(), true, def);
                float dur = p.durationSec() >= 0f ? p.durationSec() : def.duration();
                float ox = def.offX() + p.offX();
                float oy = def.offY() + p.offY();
                float oz = def.offZ() + p.offZ();
                UUID destUuid = p.hasTargetUuid() ? p.destEntityUuid() : null;

                if (effMode == ParticlePacket.MODE_BURST || (effMode == ParticlePacket.MODE_ONCE && dur <= 0.02f)) {
                    Minecraft mc = Minecraft.getInstance();
                    Entity found = findEntityByUuid(mc, p.targetUuid());
                    if (found != null && mc.level != null) {
                        double[] pt = computeEntityAnchorPos(found, p.bone(), ox, oy, oz, def.localSpace());
                        double[] tgt = resolveTargetCoords(mc, p.hasTarget(), p.tx(), p.ty(), p.tz(), destUuid);
                        int cnt = p.overrideCount() > 0 ? p.overrideCount() : def.count();
                        spawnBurstDirected(mc.level.dimension().location().toString(), pt[0], pt[1], pt[2],
                                found.getYRot(), def.localSpace(), cnt, def,
                                tgt != null, tgt != null ? tgt[0] : 0, tgt != null ? tgt[1] : 0, tgt != null ? tgt[2] : 0,
                                p.speedMul());
                    }
                    return;
                }

                boolean isLoop = effMode == ParticlePacket.MODE_LOOP;
                float maxDur = isLoop ? (p.durationSec() > 0f ? p.durationSec() : -1f) : Math.max(0.05f, dur);
                String inst = p.instanceId() == null ? "" : p.instanceId().strip();
                String key = !inst.isEmpty()
                        ? "inst:" + inst.toLowerCase(Locale.ROOT)
                        : ("e:" + p.targetUuid() + ":" + def.id() + (isLoop ? "" : ("#" + EMITTER_SEQ.incrementAndGet())));
                if (EMITTERS.size() >= MAX_EMITTERS) evictOldestEmitter();
                ActiveEmitter em = new ActiveEmitter(key, inst, p.dimension(), p.targetUuid(),
                        0, 0, 0, ox, oy, oz, p.bone(),
                        p.hasTarget() || destUuid != null, p.tx(), p.ty(), p.tz(), destUuid,
                        p.speedMul(), isLoop, maxDur, def);
                EMITTERS.put(key, em);
            }
            case ParticlePacket.DETACH_ENTITY -> {
                String want = p.id() == null ? "" : p.id().strip().toLowerCase(Locale.ROOT);
                boolean all = want.isEmpty() || "*".equals(want) || "all".equals(want);
                EMITTERS.values().removeIf(em -> {
                    if (em.entityUuid == null || !em.entityUuid.equals(p.targetUuid())) return false;
                    return all || matchesWant(em, want);
                });
            }
            case ParticlePacket.DETACH_BLOCK -> {
                String want = p.id() == null ? "" : p.id().strip().toLowerCase(Locale.ROOT);
                boolean all = want.isEmpty() || "*".equals(want) || "all".equals(want);
                double px = Math.floor(p.x()), py = Math.floor(p.y()), pz = Math.floor(p.z());
                EMITTERS.values().removeIf(em -> {
                    if (em.entityUuid != null) return false;
                    if (Math.abs(Math.floor(em.bx) - px) > 1.5 || Math.abs(Math.floor(em.by) - py) > 1.5 || Math.abs(Math.floor(em.bz) - pz) > 1.5) {
                        return false;
                    }
                    return all || matchesWant(em, want);
                });
            }
            default -> {
            }
        }
    }

    private static boolean matchesWant(ActiveEmitter em, String want) {
        if (!em.instanceId.isEmpty() && em.instanceId.equals(want)) return true;
        String defId = em.def.id().toLowerCase(Locale.ROOT);
        if (defId.equals(want)) return true;
        return !want.contains(":") && defId.endsWith(":" + want);
    }

    private static byte resolveEffectiveMode(byte overrideMode, boolean defaultLoop, ParticleDefinition def) {
        if (overrideMode != ParticlePacket.MODE_AUTO) return overrideMode;
        if (defaultLoop) return ParticlePacket.MODE_LOOP;
        return switch (def.playMode()) {
            case "loop" -> ParticlePacket.MODE_LOOP;
            case "burst" -> ParticlePacket.MODE_BURST;
            default -> ParticlePacket.MODE_ONCE;
        };
    }

    private static void evictOldestEmitter() {
        Iterator<String> it = EMITTERS.keySet().iterator();
        if (it.hasNext()) {
            it.next();
            it.remove();
        }
    }

    public static void spawnBurst(String dim, double cx, double cy, double cz, int count, ParticleDefinition def) {
        spawnBurstDirected(dim, cx, cy, cz, 0f, false, count, def, false, 0, 0, 0, 1.0f);
    }

    private static void spawnBurstDirected(String dim, double cx, double cy, double cz,
                                           float yawDeg, boolean localSpace, int count, ParticleDefinition def,
                                           boolean hasTarget, double tx, double ty, double tz, float speedMul) {
        synchronized (LIVE) {
            int n = Math.max(1, Math.min(256, count));
            for (int i = 0; i < n; i++) {
                if (LIVE.size() >= MAX_PARTICLES) LIVE.remove(0);
                LIVE.add(createSingle(dim, cx, cy, cz, yawDeg, localSpace, def, i, n, hasTarget, tx, ty, tz, speedMul));
            }
        }
    }

    private static LiveParticle createSingle(String dim, double cx, double cy, double cz,
                                             float yawDeg, boolean localSpace, ParticleDefinition def,
                                             int idx, int total,
                                             boolean hasTarget, double tx, double ty, double tz, float speedMul) {
        float r = def.radius();
        double ox = 0, oy = 0, oz = 0;
        float vx = def.velX() * speedMul, vy = def.velY() * speedMul, vz = def.velZ() * speedMul;

        if ("orbit".equals(def.shape())) {
            float rad = Math.max(0.15f, r);
            float ang = (float) ((idx / (double) Math.max(1, total)) * Math.PI * 2.0 + phaseSec * 2.5 + RNG.nextDouble() * 0.25);
            float angSpd = (Math.abs(def.spin()) > 1f ? def.spin() : 140f) * Mth.DEG_TO_RAD * speedMul;
            double yOff = (RNG.nextDouble() - 0.5) * Math.min(0.4, rad * 0.25);
            return new LiveParticle(dim, cx, cy + yOff, cz, rad, ang, angSpd, vy, def, RNG.nextFloat());
        }

        switch (def.shape()) {
            case "ring" -> {
                double a = (idx / (double) Math.max(1, total)) * Math.PI * 2.0 + phaseSec;
                ox = Math.cos(a) * r;
                oz = Math.sin(a) * r;
            }
            case "helix" -> {
                double a = phaseSec * 4.5 + idx * 0.65;
                ox = Math.cos(a) * r;
                oz = Math.sin(a) * r;
                oy = (idx / (double) Math.max(1, total)) * Math.max(0.5f, r * 1.6f);
            }
            case "beam" -> oy = RNG.nextDouble() * Math.max(1.0f, r * 3.0f);
            case "line" -> {
                if (hasTarget) {
                    double frac = RNG.nextDouble() * 0.25;
                    ox = (tx - cx) * frac;
                    oy = (ty - cy) * frac;
                    oz = (tz - cz) * frac;
                }
            }
            case "box" -> {
                ox = (RNG.nextDouble() - 0.5) * 2.0 * r;
                oy = (RNG.nextDouble() - 0.5) * 2.0 * r;
                oz = (RNG.nextDouble() - 0.5) * 2.0 * r;
            }
            case "cone" -> {
                double a = RNG.nextDouble() * Math.PI * 2.0;
                double sp = RNG.nextDouble() * def.spread() * speedMul;
                vx += (float) (Math.cos(a) * sp);
                vz += (float) (Math.sin(a) * sp);
                vy += Math.abs(def.velY()) < 0.01f ? (0.45f * speedMul) : 0f;
            }
            case "burst" -> {
                double theta = RNG.nextDouble() * Math.PI * 2.0;
                double phi = Math.acos(2.0 * RNG.nextDouble() - 1.0);
                float spd = Math.max(0.25f, def.spread() + 0.3f) * speedMul;
                vx += (float) (Math.sin(phi) * Math.cos(theta) * spd);
                vy += (float) (Math.cos(phi) * spd);
                vz += (float) (Math.sin(phi) * Math.sin(theta) * spd);
            }
            case "point" -> {
            }
            default -> { // sphere
                double theta = RNG.nextDouble() * Math.PI * 2.0;
                double phi = Math.acos(2.0 * RNG.nextDouble() - 1.0);
                double rad = r * Math.cbrt(RNG.nextDouble());
                ox = Math.sin(phi) * Math.cos(theta) * rad;
                oy = Math.cos(phi) * rad;
                oz = Math.sin(phi) * Math.sin(theta) * rad;
            }
        }

        if (localSpace && !hasTarget) {
            float rad = yawDeg * Mth.DEG_TO_RAD;
            float cos = Mth.cos(rad);
            float sin = Mth.sin(rad);
            // Локальная система сущности: +Z = вперёд по взгляду (-sin, cos), +X = право (-cos, -sin)
            float wx = (float) (-ox * cos - oz * sin);
            float wz = (float) (-ox * sin + oz * cos);
            ox = wx;
            oz = wz;
            float wvx = -vx * cos - vz * sin;
            float wvz = -vx * sin + vz * cos;
            vx = wvx;
            vz = wvz;
        }

        if (hasTarget) {
            // Частицы летят прямо от точки спавна к целевой точке (to <X Y Z | entity>) за время lifetime!
            double sx = cx + ox, sy = cy + oy, sz = cz + oz;
            float life = Math.max(0.08f, def.lifetime());
            double invLife = (1.0 / life) * speedMul;
            vx = (float) ((tx - sx) * invLife);
            vy = (float) ((ty - sy) * invLife);
            vz = (float) ((tz - sz) * invLife);
        }

        if (def.spread() > 0f && !"cone".equals(def.shape()) && !"burst".equals(def.shape())) {
            float sp = def.spread() * (hasTarget ? 0.35f : 1.0f);
            vx += (RNG.nextFloat() - 0.5f) * 2f * sp;
            vy += (RNG.nextFloat() - 0.5f) * 2f * sp;
            vz += (RNG.nextFloat() - 0.5f) * 2f * sp;
        }
        return new LiveParticle(dim, cx + ox, cy + oy, cz + oz, vx, vy, vz, def, RNG.nextFloat());
    }

    public static void renderWorld(PoseStack pose, Camera camera) {
        long now = System.nanoTime();
        float dt = Mth.clamp((now - lastNs) * 1e-9f, 0.001f, 0.08f);
        lastNs = now;
        phaseSec += dt;

        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) return;
        String curDim = mc.level.dimension().location().toString();

        // 1. Тикаем активные эмиттеры (once с автозавершением и loop до stop vfx)
        if (!EMITTERS.isEmpty()) {
            Iterator<Map.Entry<String, ActiveEmitter>> eit = EMITTERS.entrySet().iterator();
            while (eit.hasNext()) {
                ActiveEmitter em = eit.next().getValue();
                em.elapsed += dt;
                if (em.maxDuration > 0f && em.elapsed >= em.maxDuration) {
                    eit.remove();
                    continue;
                }
                float rate = em.def.rate() > 0f ? em.def.rate() : 12f;
                em.accum += dt * rate;
                int spawnN = Math.min(10, (int) em.accum);
                if (spawnN <= 0) continue;
                em.accum -= spawnN;

                double ex = em.bx + em.offX, ey = em.by + em.offY, ez = em.bz + em.offZ;
                float yaw = 0f;
                if (em.entityUuid != null) {
                    Entity found = findEntityByUuid(mc, em.entityUuid);
                    if (found == null) continue;
                    double[] bonePt = computeEntityAnchorPos(found, em.bone, em.offX, em.offY, em.offZ, em.def.localSpace());
                    ex = bonePt[0]; ey = bonePt[1]; ez = bonePt[2];
                    yaw = found.getYRot();
                } else if (!em.dimension.isEmpty() && !em.dimension.equalsIgnoreCase(curDim)) {
                    continue;
                }

                double[] tgt = resolveTargetCoords(mc, em.hasTarget, em.tx, em.ty, em.tz, em.destEntityUuid);
                spawnBurstDirected(curDim, ex, ey, ez, yaw, em.entityUuid != null && em.def.localSpace(),
                        spawnN, em.def,
                        tgt != null, tgt != null ? tgt[0] : 0, tgt != null ? tgt[1] : 0, tgt != null ? tgt[2] : 0,
                        em.speedMul);
            }
        }

        // 2. Обновляем и рендерим живые частицы напрямую (1:1 физика с FX Studio!)
        Vec3 camPos = camera.getPosition();
        List<LiveParticle> toDraw;
        synchronized (LIVE) {
            if (LIVE.isEmpty()) return;
            toDraw = new ArrayList<>(LIVE.size());
            Iterator<LiveParticle> it = LIVE.iterator();
            while (it.hasNext()) {
                LiveParticle p = it.next();
                p.age += dt;
                if (p.age >= p.maxAge) {
                    it.remove();
                    continue;
                }
                if (p.orbitMode) {
                    p.orbitAngle += p.orbitAngularSpeed * dt;
                    p.orbitCy += p.orbitYVel * dt;
                    p.x = p.orbitCx + Math.cos(p.orbitAngle) * p.orbitRadius;
                    p.y = p.orbitCy;
                    p.z = p.orbitCz + Math.sin(p.orbitAngle) * p.orbitRadius;
                } else {
                    p.vy -= p.def.gravity() * dt;
                    float dragMul = (float) Math.pow(p.def.drag(), dt * 20.0f);
                    p.vx *= dragMul; p.vy *= dragMul; p.vz *= dragMul;
                    p.x += p.vx * dt; p.y += p.vy * dt; p.z += p.vz * dt;
                }
                p.rotDeg += p.def.spin() * dt;
                if (!p.dimension.isEmpty() && !p.dimension.equalsIgnoreCase(curDim)) continue;
                toDraw.add(p);
            }
        }
        if (toDraw.isEmpty()) return;

        toDraw.sort((a, b) -> {
            double da = (a.x - camPos.x) * (a.x - camPos.x) + (a.y - camPos.y) * (a.y - camPos.y) + (a.z - camPos.z) * (a.z - camPos.z);
            double db = (b.x - camPos.x) * (b.x - camPos.x) + (b.y - camPos.y) * (b.y - camPos.y) + (b.z - camPos.z) * (b.z - camPos.z);
            return Double.compare(db, da);
        });

        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);

        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();

        for (LiveParticle p : toDraw) {
            float t = Mth.clamp(p.age / p.maxAge, 0f, 1f);
            float sz = Mth.lerp(t, p.def.sizeStart(), p.def.sizeEnd()) * 0.5f;
            if (sz <= 0.002f) continue;
            float a = Mth.lerp(t, p.def.alphaStart(), p.def.alphaEnd());
            if (a <= 0.01f) continue;

            int c0 = p.def.colorStart(), c1 = p.def.colorEnd();
            float r = Mth.lerp(t, ((c0 >> 16) & 0xFF) / 255f, ((c1 >> 16) & 0xFF) / 255f);
            float g = Mth.lerp(t, ((c0 >> 8) & 0xFF) / 255f, ((c1 >> 8) & 0xFF) / 255f);
            float b = Mth.lerp(t, (c0 & 0xFF) / 255f, (c1 & 0xFF) / 255f);

            ResourceLocation tex = resolveSprite(p.def.sprite());
            RenderSystem.setShaderTexture(0, tex);
            if (p.def.glow()) {
                RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
            } else {
                RenderSystem.defaultBlendFunc();
            }

            pose.pushPose();
            pose.translate(p.x - camPos.x, p.y - camPos.y, p.z - camPos.z);
            pose.mulPose(camera.rotation());
            if (p.rotDeg != 0f) pose.mulPose(Axis.ZP.rotationDegrees(p.rotDeg));
            Matrix4f mat = pose.last().pose();

            buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            buf.vertex(mat, -sz, -sz, 0f).uv(0f, 1f).color(r, g, b, a).endVertex();
            buf.vertex(mat, sz, -sz, 0f).uv(1f, 1f).color(r, g, b, a).endVertex();
            buf.vertex(mat, sz, sz, 0f).uv(1f, 0f).color(r, g, b, a).endVertex();
            buf.vertex(mat, -sz, sz, 0f).uv(0f, 0f).color(r, g, b, a).endVertex();
            tess.end();

            pose.popPose();
        }

        RenderSystem.defaultBlendFunc();
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
    }

    @Nullable
    private static Entity findEntityByUuid(@Nullable Minecraft mc, @Nullable UUID uuid) {
        if (mc == null || mc.level == null || uuid == null) return null;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (uuid.equals(e.getUUID())) return e;
        }
        return null;
    }

    @Nullable
    private static double[] resolveTargetCoords(@Nullable Minecraft mc, boolean hasTarget,
                                                double tx, double ty, double tz, @Nullable UUID destUuid) {
        if (destUuid != null) {
            Entity dest = findEntityByUuid(mc, destUuid);
            if (dest != null) {
                return new double[]{dest.getX(), dest.getY() + Math.max(0.2, dest.getBbHeight() * 0.55), dest.getZ()};
            }
        }
        return hasTarget ? new double[]{tx, ty, tz} : null;
    }

    private static final Map<String, Optional<ResourceLocation>> SPRITE_CACHE = new ConcurrentHashMap<>();
    private static int spriteTexSeq = 0;

    public static void clearSpriteCache() {
        SPRITE_CACHE.clear();
    }

    public static ResourceLocation resolveSprite(@Nullable String raw) {
        ResourceLocation found = resolveSpriteStrict(raw, null);
        return found != null ? found : ensureSoftGlowTexture();
    }

    @Nullable
    @SuppressWarnings("removal")
    public static ResourceLocation resolveSpriteStrict(@Nullable String raw, @Nullable String defaultNs) {
        if (raw == null || raw.isBlank()) return null;
        String clean = raw.strip().replace('\\', '/').toLowerCase(Locale.ROOT);
        String ns = (defaultNs != null && !defaultNs.isBlank()) ? defaultNs.strip().toLowerCase(Locale.ROOT) : "minecraft";
        String path = clean;
        int col = clean.indexOf(':');
        if (col > 0) {
            ns = clean.substring(0, col);
            path = clean.substring(col + 1);
        }
        if (path.startsWith("assets/" + ns + "/")) path = path.substring(("assets/" + ns + "/").length());
        if (path.startsWith("textures/")) path = path.substring("textures/".length());
        if (path.endsWith(".png")) path = path.substring(0, path.length() - 4);
        if (path.isBlank()) return null;

        String cacheKey = ns + ":" + path;
        Optional<ResourceLocation> cached = SPRITE_CACHE.get(cacheKey);
        if (cached != null) return cached.orElse(null);

        String[] relCandidates = {
                "textures/" + path + ".png",
                "textures/particle/" + path + ".png",
                "textures/vfx/" + path + ".png",
                "textures/effect/" + path + ".png",
                "textures/item/" + path + ".png",
                "textures/block/" + path + ".png",
                path + ".png"
        };

        ResourceLocation resolved = null;
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && ns.matches("[a-z0-9_.-]+") && com.scriptcraft.resources.ClientResourceVault.isProtectedMode()) {
            for (String cand : relCandidates) {
                byte[] vaultRaw = com.scriptcraft.resources.ClientResourceVault.readBytesUnderAssets(ns + "/" + cand);
                if (vaultRaw != null && vaultRaw.length > 0) {
                    try (InputStream in = new java.io.ByteArrayInputStream(vaultRaw)) {
                        NativeImage img = NativeImage.read(in);
                        ResourceLocation dynId = new ResourceLocation(ScriptCraft.MODID, "vfx_tex/" + (++spriteTexSeq));
                        mc.getTextureManager().register(dynId, new DynamicTexture(img));
                        resolved = dynId;
                        break;
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        Path[] assetRoots = ClientResources.isRemoteMultiplayer()
                ? new Path[]{ModPaths.cacheAssets()}
                : new Path[]{ModPaths.cacheAssets(), ModPaths.resources().resolve("assets")};
        if (resolved == null && mc != null && ns.matches("[a-z0-9_.-]+")) {
            outer:
            for (Path base : assetRoots) {
                if (!Files.isDirectory(base)) continue;
                for (String cand : relCandidates) {
                    try {
                        Path file = ResourceIndex.resolveCaseInsensitive(base, ns + "/" + cand);
                        if (file != null && Files.isRegularFile(file)) {
                            try (InputStream in = Files.newInputStream(file)) {
                                NativeImage img = NativeImage.read(in);
                                ResourceLocation dynId = new ResourceLocation(ScriptCraft.MODID, "vfx_tex/" + (++spriteTexSeq));
                                mc.getTextureManager().register(dynId, new DynamicTexture(img));
                                resolved = dynId;
                                break outer;
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        if (resolved == null && mc != null && mc.getResourceManager() != null) {
            for (String cand : relCandidates) {
                ResourceLocation rl = ResourceLocation.tryBuild(ns, cand);
                if (rl != null && mc.getResourceManager().getResource(rl).isPresent()) {
                    resolved = rl;
                    break;
                }
            }
            if (resolved == null && col < 0 && !"minecraft".equals(ns)) {
                for (String cand : relCandidates) {
                    ResourceLocation rl = ResourceLocation.tryBuild("minecraft", cand);
                    if (rl != null && mc.getResourceManager().getResource(rl).isPresent()) {
                        resolved = rl;
                        break;
                    }
                }
            }
        }
        if (resolved != null) {
            SPRITE_CACHE.put(cacheKey, Optional.of(resolved));
        }
        return resolved;
    }

    private static double[] computeEntityAnchorPos(Entity e, String rawBone, float offX, float offY, float offZ, boolean localSpace) {
        double[] base = computeEntityBonePos(e, rawBone);
        if (Math.abs(offX) < 1e-4f && Math.abs(offY) < 1e-4f && Math.abs(offZ) < 1e-4f) {
            return base;
        }
        if (localSpace) {
            float rad = e.getYRot() * Mth.DEG_TO_RAD;
            double cos = Math.cos(rad);
            double sin = Math.sin(rad);
            double wx = -offX * cos - offZ * sin;
            double wz = -offX * sin + offZ * cos;
            return new double[]{base[0] + wx, base[1] + offY, base[2] + wz};
        }
        return new double[]{base[0] + offX, base[1] + offY, base[2] + offZ};
    }

    private static double[] computeEntityBonePos(Entity e, String rawBone) {
        double x = e.getX(), y = e.getY(), z = e.getZ();
        double h = Math.max(0.4, e.getBbHeight());
        String b = rawBone == null ? "" : rawBone.strip().toLowerCase(Locale.ROOT).replace('-', '_');
        if (b.isEmpty()) {
            return new double[]{x, y + h * 0.55, z};
        }
        float rad = e.getYRot() * Mth.DEG_TO_RAD;
        double rightX = Math.cos(rad);
        double rightZ = Math.sin(rad);
        return switch (b) {
            case "head", "eyes", "helmet", "hat" -> new double[]{x, y + e.getEyeHeight(), z};
            case "feet", "foot", "ground" -> new double[]{x, y + 0.05, z};
            case "right_arm", "rightarm", "rarm", "right_hand", "mainhand" ->
                    new double[]{x - rightX * 0.38, y + h * 0.62, z - rightZ * 0.38};
            case "left_arm", "leftarm", "larm", "left_hand", "offhand" ->
                    new double[]{x + rightX * 0.38, y + h * 0.62, z + rightZ * 0.38};
            case "right_leg", "rightleg", "rleg", "right_foot" ->
                    new double[]{x - rightX * 0.14, y + h * 0.22, z - rightZ * 0.14};
            case "left_leg", "leftleg", "lleg", "left_foot" ->
                    new double[]{x + rightX * 0.14, y + h * 0.22, z + rightZ * 0.14};
            default -> new double[]{x, y + h * 0.58, z};
        };
    }
}
