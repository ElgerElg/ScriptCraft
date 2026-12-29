package com.scriptcraft.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.network.DecalPacket;
import com.scriptcraft.resources.ClientResourceVault;
import com.scriptcraft.resources.ResourceIndex;
import com.scriptcraft.script.runtime.DecalManager.DecalEntry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Клиентский рендерер мировых декалей / наклеек на гранях блоков (плакаты, следы пуль, кровь, разметка, таблички).
 * Поддерживает PNG из ресурсов сервера (включая зашифрованный {@link ClientResourceVault}), поворот, масштаб,
 * мировое + цветное RGB-освещение, режим {@code emissive} и плавное исчезновение в последнюю секунду TTL.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientDecals {
    private static final Map<String, DecalEntry> DECALS = new ConcurrentHashMap<>();
    private static final Map<String, ResourceLocation> TEX_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, Long> TEX_RETRY = new ConcurrentHashMap<>();
    private static int dynSeq = 0;
    private static final double RENDER_DIST_SQ = 96.0 * 96.0;

    private ClientDecals() {
    }

    public static void handlePacket(DecalPacket pkt) {
        switch (pkt.op()) {
            case UPSERT -> {
                for (DecalEntry e : pkt.entries()) {
                    DECALS.put(e.id(), e);
                }
            }
            case REMOVE -> DECALS.remove(pkt.id());
            case CLEAR_ALL -> DECALS.clear();
            case SYNC_ALL -> {
                DECALS.clear();
                for (DecalEntry e : pkt.entries()) {
                    DECALS.put(e.id(), e);
                }
            }
        }
    }

    public static void invalidateTextures() {
        TEX_CACHE.clear();
        TEX_RETRY.clear();
    }

    public static void reset() {
        DECALS.clear();
        TEX_CACHE.clear();
        TEX_RETRY.clear();
    }

    public static void renderWorld(PoseStack poseStack, Vec3 camera) {
        if (DECALS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) return;
        ClientLevel level = mc.level;
        String curDim = level.dimension().location().toString();
        long now = System.currentTimeMillis();

        poseStack.pushPose();
        poseStack.translate(-camera.x, -camera.y, -camera.z);
        Matrix4f mat = poseStack.last().pose();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.polygonOffset(-1.0f, -2.0f);
        RenderSystem.enablePolygonOffset();
        RenderSystem.setShader(GameRenderer::getPositionColorTexLightmapShader);

        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();
        BlockPos.MutableBlockPos lightPos = new BlockPos.MutableBlockPos();

        for (DecalEntry d : DECALS.values()) {
            if (!curDim.equals(d.worldKey())) continue;
            if (d.expireAtMs() > 0L && now >= d.expireAtMs()) {
                DECALS.remove(d.id());
                continue;
            }
            double distSq = (d.x() - camera.x) * (d.x() - camera.x)
                    + (d.y() - camera.y) * (d.y() - camera.y)
                    + (d.z() - camera.z) * (d.z() - camera.z);
            if (distSq > RENDER_DIST_SQ) continue;

            ResourceLocation tex = resolveTexture(mc, d.texture());
            if (tex == null) continue;

            Direction face = (d.face() >= 0 && d.face() < Direction.values().length)
                    ? Direction.values()[d.face()] : Direction.UP;

            // Плавный fade-out в последнюю секунду TTL
            float alpha = d.alpha();
            if (d.expireAtMs() > 0L) {
                long rem = d.expireAtMs() - now;
                if (rem < 1000L) {
                    alpha *= Math.max(0f, rem / 1000f);
                }
            }
            if (alpha <= 0.005f) continue;

            // Минимальное уникальное смещение вдоль нормали убирает Z-fighting между блоком и наложенными декалями
            double bias = 0.004 + ((Math.abs(d.id().hashCode()) % 17) * 0.00025);
            double cx = d.x() + face.getStepX() * bias;
            double cy = d.y() + face.getStepY() * bias;
            double cz = d.z() + face.getStepZ() * bias;

            // Оси плоскости грани (uAxis = право, vAxis = вверх на стенах / юг на полу)
            double ux, uy, uz, vx, vy, vz;
            switch (face) {
                case UP ->    { ux = 1;  uy = 0; uz = 0;  vx = 0; vy = 0; vz = 1; }
                case DOWN ->  { ux = 1;  uy = 0; uz = 0;  vx = 0; vy = 0; vz = -1; }
                case NORTH -> { ux = -1; uy = 0; uz = 0;  vx = 0; vy = -1; vz = 0; }
                case SOUTH -> { ux = 1;  uy = 0; uz = 0;  vx = 0; vy = -1; vz = 0; }
                case WEST ->  { ux = 0;  uy = 0; uz = 1;  vx = 0; vy = -1; vz = 0; }
                default ->    { ux = 0;  uy = 0; uz = -1; vx = 0; vy = -1; vz = 0; } // EAST
            }

            // Поворот вокруг нормали грани
            double rad = Math.toRadians(d.rotation());
            double cr = Math.cos(rad);
            double sr = Math.sin(rad);
            double rux = ux * cr - vx * sr;
            double ruy = uy * cr - vy * sr;
            double ruz = uz * cr - vz * sr;
            double rvx = ux * sr + vx * cr;
            double rvy = uy * sr + vy * cr;
            double rvz = uz * sr + vz * cr;

            double hw = d.width() * 0.5;
            double hh = d.height() * 0.5;

            float x0 = (float) (cx - rux * hw - rvx * hh);
            float y0 = (float) (cy - ruy * hw - rvy * hh);
            float z0 = (float) (cz - ruz * hw - rvz * hh);

            float x1 = (float) (cx - rux * hw + rvx * hh);
            float y1 = (float) (cy - ruy * hw + rvy * hh);
            float z1 = (float) (cz - ruz * hw + rvz * hh);

            float x2 = (float) (cx + rux * hw + rvx * hh);
            float y2 = (float) (cy + ruy * hw + rvy * hh);
            float z2 = (float) (cz + ruz * hw + rvz * hh);

            float x3 = (float) (cx + rux * hw - rvx * hh);
            float y3 = (float) (cy + ruy * hw - rvy * hh);
            float z3 = (float) (cz + ruz * hw - rvz * hh);

            int packedLight;
            float r = ((d.colorRgb() >> 16) & 0xFF) / 255f;
            float g = ((d.colorRgb() >> 8) & 0xFF) / 255f;
            float b = (d.colorRgb() & 0xFF) / 255f;

            if (d.emissive()) {
                packedLight = LightTexture.FULL_BRIGHT;
            } else {
                lightPos.set(Mth.floor(cx + face.getStepX() * 0.15),
                        Mth.floor(cy + face.getStepY() * 0.15),
                        Mth.floor(cz + face.getStepZ() * 0.15));
                packedLight = LevelRenderer.getLightColor(level, lightPos);
                float[] colLight = ClientColoredLights.sampleLightAt(cx, cy, cz);
                if (colLight != null) {
                    r = Math.min(1f, r * (1f + colLight[0] * 0.65f) + colLight[0] * 0.25f);
                    g = Math.min(1f, g * (1f + colLight[1] * 0.65f) + colLight[1] * 0.25f);
                    b = Math.min(1f, b * (1f + colLight[2] * 0.65f) + colLight[2] * 0.25f);
                    int sky = LightTexture.sky(packedLight);
                    int blk = Math.max(LightTexture.block(packedLight),
                            Math.min(15, Math.round((colLight[0] + colLight[1] + colLight[2]) * 5f)));
                    packedLight = LightTexture.pack(blk, sky);
                }
            }

            RenderSystem.setShaderTexture(0, tex);
            buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP);
            buf.vertex(mat, x0, y0, z0).color(r, g, b, alpha).uv(0f, 0f).uv2(packedLight).endVertex();
            buf.vertex(mat, x1, y1, z1).color(r, g, b, alpha).uv(0f, 1f).uv2(packedLight).endVertex();
            buf.vertex(mat, x2, y2, z2).color(r, g, b, alpha).uv(1f, 1f).uv2(packedLight).endVertex();
            buf.vertex(mat, x3, y3, z3).color(r, g, b, alpha).uv(1f, 0f).uv2(packedLight).endVertex();
            tess.end();
        }

        RenderSystem.disablePolygonOffset();
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        poseStack.popPose();
    }

    @Nullable
    private static ResourceLocation resolveTexture(Minecraft mc, String raw) {
        if (raw == null || raw.isBlank()) return null;
        String key = raw.strip().replace('\\', '/').toLowerCase(Locale.ROOT);
        ResourceLocation cached = TEX_CACHE.get(key);
        if (cached != null) return cached;

        long now = System.currentTimeMillis();
        Long retry = TEX_RETRY.get(key);
        if (retry != null && now < retry) return null;

        // 1. Нормализуем namespace:path
        String ns = ScriptCraft.MODID;
        String path = key;
        if (path.startsWith("resources/")) path = path.substring("resources/".length());
        if (path.startsWith("assets/")) {
            String rest = path.substring("assets/".length());
            int sl = rest.indexOf('/');
            if (sl > 0) {
                ns = rest.substring(0, sl);
                path = rest.substring(sl + 1);
            }
        } else {
            int col = path.indexOf(':');
            if (col > 0) {
                ns = path.substring(0, col);
                path = path.substring(col + 1);
            }
        }
        String[] candidates = path.endsWith(".png")
                ? (path.startsWith("textures/") ? new String[]{path} : new String[]{"textures/" + path, path})
                : (path.startsWith("textures/") ? new String[]{path + ".png"} : new String[]{"textures/" + path + ".png", "textures/decals/" + path + ".png", "textures/gui/" + path + ".png", path + ".png"});

        // 2. Проверяем защищённый vault / кэш / локальные ресурсы -> загружаем через DynamicTexture
        for (String rel : candidates) {
            byte[] bytes = null;
            if (ClientResourceVault.isProtectedMode()) {
                bytes = ClientResourceVault.readBytesUnderAssets(ns + "/" + rel);
            }
            if (bytes == null) {
                for (Path root : new Path[]{ModPaths.cacheAssets(), ModPaths.resources().resolve("assets")}) {
                    Path p = ResourceIndex.resolveCaseInsensitive(root, ns + "/" + rel);
                    if (p != null && Files.isRegularFile(p)) {
                        try {
                            bytes = Files.readAllBytes(p);
                            break;
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
            if (bytes != null) {
                try (InputStream is = new ByteArrayInputStream(bytes)) {
                    NativeImage img = NativeImage.read(is);
                    DynamicTexture dt = new DynamicTexture(img);
                    ResourceLocation dynId = ResourceLocation.tryBuild(ScriptCraft.MODID, "decal_dyn/" + (++dynSeq));
                    if (dynId != null) {
                        mc.getTextureManager().register(dynId, dt);
                        TEX_CACHE.put(key, dynId);
                        return dynId;
                    }
                } catch (Exception ignored) {
                }
            }
        }

        // 3. Проверяем ресурспаки Minecraft / модов (включая minecraft:textures/block/... и т.д.)
        for (String rel : candidates) {
            ResourceLocation rl = ResourceLocation.tryBuild(ns, rel);
            if (rl != null && mc.getResourceManager().getResource(rl).isPresent()) {
                TEX_CACHE.put(key, rl);
                return rl;
            }
        }
        // 4. Встроенные default-ресурсы JAR
        for (String rel : candidates) {
            String cp = "/scriptcraft_defaults/resources/assets/" + ns + "/" + rel;
            try (InputStream is = ScriptCraft.class.getResourceAsStream(cp)) {
                if (is != null) {
                    NativeImage img = NativeImage.read(is);
                    DynamicTexture dt = new DynamicTexture(img);
                    ResourceLocation dynId = ResourceLocation.tryBuild(ScriptCraft.MODID, "decal_dyn/" + (++dynSeq));
                    if (dynId != null) {
                        mc.getTextureManager().register(dynId, dt);
                        TEX_CACHE.put(key, dynId);
                        return dynId;
                    }
                }
            } catch (Exception ignored) {
            }
        }

        TEX_RETRY.put(key, now + 3000L);
        return null;
    }
}
