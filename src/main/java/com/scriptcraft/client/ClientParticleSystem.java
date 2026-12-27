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

/**
 * Клиентский движок кастомных VFX-частиц и эмиттеров ({@code define particle}, v1.4.4):
 * - прямой billboard-рендер (Tesselator + disableCull + PositionTexColor) — частицы видны под любым углом
 *   и с любым ресурс-паком, без проблем backface culling и атласов;
 * - мягкая процедурная сфера-свечение по умолчанию, либо любой PNG-спрайт из ресурсов сервера;
 * - плавные градиенты цвета, прозрачности и размера по времени жизни;
 * - формы спавна: {@code point / sphere / ring / helix / beam / cone / box / burst};
 * - привязка эмиттеров к сущностям, игрокам и блокам.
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

        LiveParticle(String dim, double x, double y, double z, float vx, float vy, float vz, ParticleDefinition def, float seed) {
            this.dimension = dim;
            this.x = x; this.y = y; this.z = z;
            this.vx = vx; this.vy = vy; this.vz = vz;
            this.maxAge = Math.max(0.05f, def.lifetime());
            this.def = def;
            this.seed = seed;
            this.rotDeg = def.spin() != 0f ? seed * 360f : 0f;
        }
    }

    private static final class AttachedEmitter {
        final String key;
        final String dimension;
        final @Nullable UUID entityUuid;
        final double bx, by, bz;
        final String bone;
        final ParticleDefinition def;
        float accum;

        AttachedEmitter(String key, String dim, @Nullable UUID uuid, double bx, double by, double bz, String bone, ParticleDefinition def) {
            this.key = key;
            this.dimension = dim;
            this.entityUuid = uuid;
            this.bx = bx; this.by = by; this.bz = bz;
            this.bone = bone == null ? "" : bone.strip().toLowerCase(java.util.Locale.ROOT);
            this.def = def;
        }
    }

    private static final int MAX_PARTICLES = 1800;
    private static @Nullable ResourceLocation softGlowTex;
    private static final List<LiveParticle> LIVE = new ArrayList<>();
    private static final Map<String, AttachedEmitter> EMITTERS = new ConcurrentHashMap<>();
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
                // NativeImage uses ABGR byte order
                img.setPixelRGBA(x, y, (a << 24) | 0x00FFFFFF);
            }
        }
        DynamicTexture dyn = new DynamicTexture(img);
        dyn.setFilter(true, false);
        softGlowTex = mc.getTextureManager().register(ScriptCraft.MODID + "_vfx_soft_glow", dyn);
        return softGlowTex;
    }

    public static void onPacket(ParticlePacket p) {
        if (p == null) return;
        switch (p.action()) {
            case ParticlePacket.CLEAR -> reset();
            case ParticlePacket.BURST -> {
                if (p.def() != null) {
                    spawnBurst(p.dimension(), p.x(), p.y(), p.z(), p.overrideCount() > 0 ? p.overrideCount() : p.def().count(), p.def());
                }
            }
            case ParticlePacket.ATTACH_ENTITY -> {
                if (p.def() != null && p.hasUuid()) {
                    String key = "e:" + p.targetUuid() + ":" + p.id();
                    EMITTERS.put(key, new AttachedEmitter(key, p.dimension(), p.targetUuid(), 0, 0, 0, p.bone(), p.def()));
                }
            }
            case ParticlePacket.DETACH_ENTITY -> {
                String prefix = "e:" + p.targetUuid() + ":";
                String want = p.id() == null ? "" : p.id().strip().toLowerCase(Locale.ROOT);
                boolean all = want.isEmpty() || "*".equals(want) || "all".equals(want);
                EMITTERS.keySet().removeIf(k -> {
                    if (!k.startsWith(prefix)) return false;
                    if (all) return true;
                    String actual = k.substring(prefix.length()).toLowerCase(Locale.ROOT);
                    return actual.equals(want) || (!want.contains(":") && actual.endsWith(":" + want));
                });
            }
            case ParticlePacket.ATTACH_BLOCK -> {
                if (p.def() != null) {
                    String key = "b:" + Math.floor(p.x()) + "," + Math.floor(p.y()) + "," + Math.floor(p.z()) + ":" + p.id();
                    EMITTERS.put(key, new AttachedEmitter(key, p.dimension(), null, p.x(), p.y(), p.z(), p.bone(), p.def()));
                }
            }
            case ParticlePacket.DETACH_BLOCK -> {
                String prefix = "b:" + Math.floor(p.x()) + "," + Math.floor(p.y()) + "," + Math.floor(p.z()) + ":";
                String want = p.id() == null ? "" : p.id().strip().toLowerCase(Locale.ROOT);
                boolean all = want.isEmpty() || "*".equals(want) || "all".equals(want);
                EMITTERS.keySet().removeIf(k -> {
                    if (!k.startsWith(prefix)) return false;
                    if (all) return true;
                    String actual = k.substring(prefix.length()).toLowerCase(Locale.ROOT);
                    return actual.equals(want) || (!want.contains(":") && actual.endsWith(":" + want));
                });
            }
            default -> {
            }
        }
    }

    public static void spawnBurst(String dim, double cx, double cy, double cz, int count, ParticleDefinition def) {
        synchronized (LIVE) {
            int n = Math.max(1, Math.min(256, count));
            for (int i = 0; i < n; i++) {
                if (LIVE.size() >= MAX_PARTICLES) LIVE.remove(0);
                LIVE.add(createSingle(dim, cx, cy, cz, def, i, n));
            }
        }
    }

    private static LiveParticle createSingle(String dim, double cx, double cy, double cz, ParticleDefinition def, int idx, int total) {
        float r = def.radius();
        double ox = 0, oy = 0, oz = 0;
        float vx = def.velX(), vy = def.velY(), vz = def.velZ();
        switch (def.shape()) {
            case "ring" -> {
                double a = (idx / (double) Math.max(1, total)) * Math.PI * 2.0 + phaseSec;
                ox = Math.cos(a) * r;
                oz = Math.sin(a) * r;
            }
            case "helix" -> {
                double a = phaseSec * 5.0 + idx * 0.65;
                ox = Math.cos(a) * r;
                oz = Math.sin(a) * r;
                oy = (idx / (double) Math.max(1, total)) * Math.max(0.5f, r * 1.6f);
            }
            case "beam" -> oy = RNG.nextDouble() * Math.max(1.0f, r * 3.0f);
            case "box" -> {
                ox = (RNG.nextDouble() - 0.5) * 2.0 * r;
                oy = (RNG.nextDouble() - 0.5) * 2.0 * r;
                oz = (RNG.nextDouble() - 0.5) * 2.0 * r;
            }
            case "cone" -> {
                double a = RNG.nextDouble() * Math.PI * 2.0;
                double sp = RNG.nextDouble() * def.spread();
                vx += (float) (Math.cos(a) * sp);
                vz += (float) (Math.sin(a) * sp);
                vy += Math.abs(def.velY()) < 0.01f ? 0.5f : 0f;
            }
            case "burst" -> {
                double theta = RNG.nextDouble() * Math.PI * 2.0;
                double phi = Math.acos(2.0 * RNG.nextDouble() - 1.0);
                float spd = Math.max(0.25f, def.spread() + 0.3f);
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
        if (def.spread() > 0f && !"cone".equals(def.shape()) && !"burst".equals(def.shape())) {
            vx += (RNG.nextFloat() - 0.5f) * 2f * def.spread();
            vy += (RNG.nextFloat() - 0.5f) * 2f * def.spread();
            vz += (RNG.nextFloat() - 0.5f) * 2f * def.spread();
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

        // 1. Тикаем непрерывные привязанные эмиттеры
        if (!EMITTERS.isEmpty()) {
            for (AttachedEmitter em : EMITTERS.values()) {
                float rate = em.def.rate() > 0f ? em.def.rate() : 10f;
                em.accum += dt * rate;
                int spawnN = Math.min(8, (int) em.accum);
                if (spawnN <= 0) continue;
                em.accum -= spawnN;
                double ex = em.bx, ey = em.by, ez = em.bz;
                if (em.entityUuid != null) {
                    Entity found = null;
                    for (Entity e : mc.level.entitiesForRendering()) {
                        if (em.entityUuid.equals(e.getUUID())) { found = e; break; }
                    }
                    if (found == null) continue;
                    double[] bonePt = computeEntityBonePos(found, em.bone);
                    ex = bonePt[0];
                    ey = bonePt[1];
                    ez = bonePt[2];
                } else if (!em.dimension.isEmpty() && !em.dimension.equalsIgnoreCase(curDim)) {
                    continue;
                }
                spawnBurst(curDim, ex, ey, ez, spawnN, em.def);
            }
        }

        // 2. Обновляем и рендерим живые частицы напрямую (двусторонние billboard-квады, нулевой cull)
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
                p.vy -= p.def.gravity() * dt * 4.0f;
                float dragMul = (float) Math.pow(p.def.drag(), dt * 20.0f);
                p.vx *= dragMul; p.vy *= dragMul; p.vz *= dragMul;
                p.x += p.vx * dt; p.y += p.vy * dt; p.z += p.vz * dt;
                p.rotDeg += p.def.spin() * dt;
                if (!p.dimension.isEmpty() && !p.dimension.equalsIgnoreCase(curDim)) continue;
                toDraw.add(p);
            }
        }
        if (toDraw.isEmpty()) return;

        // Сортируем частицы back-to-front, чтобы полупрозрачные PNG-спрайты корректно перекрывались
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
        // 1. Локальные файлы в кэше клиента (серверные ресурсы) и в scriptcraft/resources/assets/ (одиночка/разработка)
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
        // 2. Ванильные и модовые ресурс-паки через ResourceManager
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
        // Кэшируем найденную текстуру сразу; ненайденные не кэшируем навсегда, если ресурсы ещё могут добавиться
        if (resolved != null) {
            SPRITE_CACHE.put(cacheKey, Optional.of(resolved));
        }
        return resolved;
    }

    private static double[] computeEntityBonePos(Entity e, String rawBone) {
        double x = e.getX(), y = e.getY(), z = e.getZ();
        double h = Math.max(0.4, e.getBbHeight());
        String b = rawBone == null ? "" : rawBone.strip().toLowerCase(java.util.Locale.ROOT).replace('-', '_');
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
