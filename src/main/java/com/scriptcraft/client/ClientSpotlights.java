package com.scriptcraft.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.scriptcraft.network.SpotlightPacket;
import com.scriptcraft.registry.ScriptBlock;
import com.scriptcraft.script.runtime.SpotlightManager;
import com.scriptcraft.script.runtime.SpotlightManager.SpotlightEntry;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Клиентский движок направленных источников света (фонарики, прожекторы, фары авто, вращающиеся мигалки):
 * <ul>
 *   <li>работает на ванильном Forge 1.20.1 <b>без шейдеров и без Embeddium</b>;</li>
 *   <li>попиксельно-гладкий круглый конус света за счёт аналитической оценки угла в каждой вершине грани + 2×2 сабдивижен вблизи;</li>
 *   <li>строгая 3D DDA-окклюзия стенами/дверями (свет не проходит сквозь стены и не засвечивает обратную сторону);</li>
 *   <li>плавная 144Hz интерполяция позиции/взгляда каждый кадр (от 1-го и 3-го лица и для чужих игроков);</li>
 *   <li>объёмный полупрозрачный конус луча ({@code beam: true}), автоматически обрезающийся об ближайшую стену;</li>
 *   <li>подсветка 3D-сущностей, игроков, NPC и Geo-моделей через {@link #sampleLightAt(double, double, double)}.</li>
 * </ul>
 */
@OnlyIn(Dist.CLIENT)
public final class ClientSpotlights {
    private static final Map<String, SpotlightEntry> SPOTLIGHTS = new ConcurrentHashMap<>();
    private static final double ACTIVE_DIST = 68.0;
    private static final float FACE_EPS = 0.0055f;

    private record ResolvedSpot(
            SpotlightEntry entry,
            double ox, double oy, double oz,
            double dx, double dy, double dz,
            float r, float g, float b,
            float range,
            float cosOuter,
            float cosInner,
            float intensity,
            boolean isLocalFirstPerson
    ) {
    }

    private static final List<ResolvedSpot> FRAME_SPOTS = new ArrayList<>();
    private static volatile List<ResolvedSpot> SAMPLE_SPOTS = List.of();
    private static ClientLevel lastLevel = null;

    private ClientSpotlights() {
    }

    public static void handlePacket(SpotlightPacket pkt) {
        switch (pkt.op()) {
            case UPSERT -> {
                for (SpotlightEntry e : pkt.entries()) {
                    SPOTLIGHTS.put(e.id(), e);
                }
            }
            case REMOVE -> SPOTLIGHTS.remove(pkt.id());
            case CLEAR_ALL -> SPOTLIGHTS.clear();
            case SYNC_ALL -> {
                SPOTLIGHTS.clear();
                for (SpotlightEntry e : pkt.entries()) {
                    SPOTLIGHTS.put(e.id(), e);
                }
            }
        }
    }

    public static void reset() {
        SPOTLIGHTS.clear();
        FRAME_SPOTS.clear();
        SAMPLE_SPOTS = List.of();
        lastLevel = null;
    }

    public static void onRespawn() {
        FRAME_SPOTS.clear();
        SAMPLE_SPOTS = List.of();
        lastLevel = null;
    }

    public static boolean hasAnyActive() {
        return !SAMPLE_SPOTS.isEmpty();
    }

    /** Добавляет вклад направленных фонариков/фар в освещение 3D-сущностей, игроков, NPC и Geo-блоков. */
    @Nullable
    public static float[] sampleLightAt(double wx, double wy, double wz) {
        List<ResolvedSpot> list = SAMPLE_SPOTS;
        if (list.isEmpty()) return null;
        float ar = 0f, ag = 0f, ab = 0f;
        for (ResolvedSpot sp : list) {
            double vx = wx - sp.ox;
            double vy = wy - sp.oy;
            double vz = wz - sp.oz;
            double d2 = vx * vx + vy * vy + vz * vz;
            if (d2 < 0.01 || d2 > (double) sp.range * sp.range) continue;
            double dist = Math.sqrt(d2);
            double cos = (vx * sp.dx + vy * sp.dy + vz * sp.dz) / dist;
            if (cos <= sp.cosOuter) continue;
            float ang = smoothstep(sp.cosOuter, sp.cosInner, (float) cos);
            float df = (float) Math.pow(Math.max(0.0, 1.0 - dist / sp.range), 1.35);
            float f = ang * df * sp.intensity * 0.95f;
            if (f > 0.01f) {
                ar += sp.r * f;
                ag += sp.g * f;
                ab += sp.b * f;
            }
        }
        if (ar + ag + ab < 0.015f) return null;
        return new float[]{Math.min(1.4f, ar), Math.min(1.4f, ag), Math.min(1.4f, ab)};
    }

    public static void renderWorld(PoseStack poseStack, Vec3 camera, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || SPOTLIGHTS.isEmpty()) {
            SAMPLE_SPOTS = List.of();
            return;
        }
        ClientLevel level = mc.level;
        if (level != lastLevel) {
            FRAME_SPOTS.clear();
            SAMPLE_SPOTS = List.of();
            lastLevel = level;
        }
        String curDim = level.dimension().location().toString();
        double timeSec = (System.currentTimeMillis() % 86_400_000L) * 0.001;
        boolean firstPerson = mc.options.getCameraType().isFirstPerson();
        int localPlayerId = mc.player != null ? mc.player.getId() : -1;

        FRAME_SPOTS.clear();
        for (SpotlightEntry e : SPOTLIGHTS.values()) {
            if (!curDim.equals(e.worldKey())) continue;
            ResolvedSpot resolved = resolveSpot(level, e, partialTick, timeSec, firstPerson, localPlayerId, camera);
            if (resolved != null) {
                FRAME_SPOTS.add(resolved);
            }
        }
        if (FRAME_SPOTS.isEmpty()) {
            SAMPLE_SPOTS = List.of();
            return;
        }
        SAMPLE_SPOTS = List.copyOf(FRAME_SPOTS);

        poseStack.pushPose();
        poseStack.translate(-camera.x, -camera.y, -camera.z);
        Matrix4f mat = poseStack.last().pose();

        LongOpenHashSet solidCache = new LongOpenHashSet(512);
        LongOpenHashSet openCache = new LongOpenHashSet(512);
        BlockPos.MutableBlockPos mpos = new BlockPos.MutableBlockPos();

        // 1. Поверхностные световые пятна на гранях блоков
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        int emittedQuads = 0;

        for (ResolvedSpot sp : FRAME_SPOTS) {
            emittedQuads += emitSpotSurfaceQuads(level, sp, mat, buf, mpos, solidCache, openCache);
        }
        if (emittedQuads > 0) {
            tess.end();
        } else {
            buf.discard();
        }

        // 2. Объёмные световые конусы луча (beam: true), автоматически обрезающиеся об препятствия
        RenderSystem.disableCull();
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        int beamQuads = 0;
        for (ResolvedSpot sp : FRAME_SPOTS) {
            if (sp.entry.beam()) {
                beamQuads += emitVolumetricBeam(level, sp, mat, buf, mpos, solidCache, openCache);
            }
        }
        if (beamQuads > 0) {
            tess.end();
        } else {
            buf.discard();
        }

        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        poseStack.popPose();
    }

    @Nullable
    private static ResolvedSpot resolveSpot(ClientLevel level, SpotlightEntry e, float pt, double timeSec,
                                            boolean firstPerson, int localPlayerId, Vec3 camera) {
        double ox, oy, oz;
        double dx, dy, dz;
        boolean local1p = false;

        if (e.entityId() >= 0 && e.attachMode() != SpotlightManager.MODE_WORLD) {
            Entity ent = level.getEntity(e.entityId());
            if (ent == null || ent.isRemoved()) return null;
            if (e.attachMode() == SpotlightManager.MODE_LOOK) {
                local1p = firstPerson && ent.getId() == localPlayerId;
                Vec3 eye = ent.getEyePosition(pt);
                float baseYaw = ent.getViewYRot(pt) + e.yaw() + (float) (e.spinSpeed() * timeSec);
                float basePitch = Mth.clamp(ent.getViewXRot(pt) + e.pitch(), -89.5f, 89.5f);
                Vec3 look = dirFromYawPitch(baseYaw, basePitch);
                Vec3 right = look.cross(new Vec3(0, 1, 0));
                if (right.lengthSqr() < 1e-6) right = new Vec3(1, 0, 0);
                else right = right.normalize();
                Vec3 up = right.cross(look).normalize();
                double rx = e.x(), ry = e.y(), rz = e.z();
                if (local1p) {
                    // В 1-м лице слегка сглаживаем смещение к камере, чтобы луч шёл ровно туда, куда смотрит прицел
                    ox = eye.x + right.x * (rx * 0.45) + up.x * (ry * 0.45) + look.x * Math.max(0.12, rz);
                    oy = eye.y + right.y * (rx * 0.45) + up.y * (ry * 0.45) + look.y * Math.max(0.12, rz);
                    oz = eye.z + right.z * (rx * 0.45) + up.z * (ry * 0.45) + look.z * Math.max(0.12, rz);
                } else {
                    ox = eye.x + right.x * rx + up.x * ry + look.x * rz;
                    oy = eye.y + right.y * rx + up.y * ry + look.y * rz;
                    oz = eye.z + right.z * rx + up.z * ry + look.z * rz;
                }
                dx = look.x;
                dy = look.y;
                dz = look.z;
            } else {
                // MODE_BODY: фары машины / прожектор на корпусе моба или транспорта
                double ex = Mth.lerp(pt, ent.xo, ent.getX());
                double ey = Mth.lerp(pt, ent.yo, ent.getY());
                double ez = Mth.lerp(pt, ent.zo, ent.getZ());
                float bodyYaw = (ent instanceof LivingEntity le && !ent.isVehicle())
                        ? Mth.rotLerp(pt, le.yBodyRotO, le.yBodyRot)
                        : Mth.rotLerp(pt, ent.yRotO, ent.getYRot());
                float radBody = bodyYaw * Mth.DEG_TO_RAD;
                double fwdX = -Mth.sin(radBody);
                double fwdZ = Mth.cos(radBody);
                double rightX = -fwdZ;
                double rightZ = fwdX;
                ox = ex + rightX * e.x() + fwdX * e.z();
                oy = ey + e.y();
                oz = ez + rightZ * e.x() + fwdZ * e.z();
                float dirYaw = bodyYaw + e.yaw() + (float) (e.spinSpeed() * timeSec);
                Vec3 dir = dirFromYawPitch(dirYaw, Mth.clamp(e.pitch(), -89.5f, 89.5f));
                dx = dir.x;
                dy = dir.y;
                dz = dir.z;
            }
        } else {
            ox = e.x();
            oy = e.y();
            oz = e.z();
            float dirYaw = e.yaw() + (float) (e.spinSpeed() * timeSec);
            Vec3 dir = dirFromYawPitch(dirYaw, Mth.clamp(e.pitch(), -89.5f, 89.5f));
            dx = dir.x;
            dy = dir.y;
            dz = dir.z;
        }

        double distToCamSq = (ox - camera.x) * (ox - camera.x)
                + (oy - camera.y) * (oy - camera.y)
                + (oz - camera.z) * (oz - camera.z);
        double maxCull = ACTIVE_DIST + e.range();
        if (distToCamSq > maxCull * maxCull) return null;

        float flickMul = 1.0f;
        if (e.flicker() > 0.001f) {
            int seed = e.id().hashCode();
            double n1 = Math.sin(timeSec * 29.3 + seed * 0.13);
            double n2 = Math.cos(timeSec * 53.7 - seed * 0.31);
            double n3 = Math.sin(timeSec * 11.1 + seed * 0.07);
            float wave = (float) Math.max(0.0, 0.5 + 0.32 * n1 + 0.18 * n2 * n3);
            flickMul = 1.0f - e.flicker() * (1.0f - wave);
        }

        float halfRad = (float) Math.toRadians(Math.max(4f, Math.min(72f, e.angleDeg() * 0.5f)));
        float innerRad = (float) Math.toRadians(Math.max(2f, Math.min(e.angleDeg() * 0.48f, e.innerAngleDeg() * 0.5f)));
        float cosOuter = (float) Math.cos(halfRad);
        float cosInner = (float) Math.cos(innerRad);
        if (cosInner <= cosOuter + 0.002f) {
            cosInner = Math.min(0.9995f, cosOuter + 0.06f);
        }

        int c = e.colorRgb();
        float r = ((c >> 16) & 0xFF) / 255f;
        float g = ((c >> 8) & 0xFF) / 255f;
        float b = (c & 0xFF) / 255f;
        return new ResolvedSpot(e, ox, oy, oz, dx, dy, dz, r, g, b, e.range(), cosOuter, cosInner,
                e.intensity() * flickMul, local1p);
    }

    private static int emitSpotSurfaceQuads(ClientLevel level, ResolvedSpot sp, Matrix4f mat, BufferBuilder buf,
                                            BlockPos.MutableBlockPos mpos,
                                            LongOpenHashSet solidCache, LongOpenHashSet openCache) {
        double range = sp.range;
        double halfRad = Math.acos(Mth.clamp(sp.cosOuter, -1f, 1f));
        double farRadius = Math.tan(Math.min(1.26, halfRad)) * range;

        // Строим плотный AABB, охватывающий конус света (вершина O + 4 угла дальнего основания)
        Vec3 dir = new Vec3(sp.dx, sp.dy, sp.dz);
        Vec3 right = dir.cross(new Vec3(0, 1, 0));
        if (right.lengthSqr() < 1e-6) right = new Vec3(1, 0, 0);
        else right = right.normalize();
        Vec3 up = right.cross(dir).normalize();

        double fx = sp.ox + sp.dx * range;
        double fy = sp.oy + sp.dy * range;
        double fz = sp.oz + sp.dz * range;
        double rx = Math.abs(right.x) * farRadius + Math.abs(up.x) * farRadius;
        double ry = Math.abs(right.y) * farRadius + Math.abs(up.y) * farRadius;
        double rz = Math.abs(right.z) * farRadius + Math.abs(up.z) * farRadius;

        int minX = Mth.floor(Math.min(sp.ox, fx - rx)) - 1;
        int maxX = Mth.floor(Math.max(sp.ox, fx + rx)) + 1;
        int minY = Math.max(level.getMinBuildHeight(), Mth.floor(Math.min(sp.oy, fy - ry)) - 1);
        int maxY = Math.min(level.getMaxBuildHeight() - 1, Mth.floor(Math.max(sp.oy, fy + ry)) + 1);
        int minZ = Mth.floor(Math.min(sp.oz, fz - rz)) - 1;
        int maxZ = Mth.floor(Math.max(sp.oz, fz + rz)) + 1;

        int startBx = Mth.floor(sp.ox);
        int startBy = Mth.floor(sp.oy);
        int startBz = Mth.floor(sp.oz);
        double maxDistPad = range + 1.4;
        double maxDistPadSq = maxDistPad * maxDistPad;
        int quads = 0;

        for (int bx = minX; bx <= maxX; bx++) {
            double cx = bx + 0.5 - sp.ox;
            for (int bz = minZ; bz <= maxZ; bz++) {
                double cz = bz + 0.5 - sp.oz;
                double hSq = cx * cx + cz * cz;
                if (hSq > maxDistPadSq) continue;
                for (int by = minY; by <= maxY; by++) {
                    double cy = by + 0.5 - sp.oy;
                    double d2 = hSq + cy * cy;
                    if (d2 > maxDistPadSq) continue;

                    // Быстрая угловая отсечка вокселя (с запасом ~0.9 блока радиуса куба) ДО запроса BlockState!
                    double dist = Math.sqrt(d2);
                    if (dist > 1.2) {
                        double cosCenter = (cx * sp.dx + cy * sp.dy + cz * sp.dz) / dist;
                        // Запас на радиус диагонали блока (sqrt(3)/2 ≈ 0.87)
                        double angularPad = 0.92 / dist;
                        if (cosCenter + angularPad < sp.cosOuter) continue;
                    }

                    if (!checkOccluderCached(level, bx, by, bz, mpos, solidCache, openCache)) {
                        continue;
                    }
                    mpos.set(bx, by, bz);
                    BlockState st = level.getBlockState(mpos);
                    if (st.isAir()) continue;
                    if (st.getBlock() instanceof ScriptBlock sb && sb.definition() != null && sb.definition().isGeo()) {
                        continue;
                    }

                    boolean subdivide = dist < 9.5;
                    for (Direction normal : Direction.values()) {
                        int nx = normal.getStepX();
                        int ny = normal.getStepY();
                        int nz = normal.getStepZ();
                        // Грань должна выходить в открытый воздух
                        if (checkOccluderCached(level, bx + nx, by + ny, bz + nz, mpos, solidCache, openCache)) {
                            continue;
                        }
                        // Центр грани
                        double faceX = bx + 0.5 + nx * 0.5;
                        double faceY = by + 0.5 + ny * 0.5;
                        double faceZ = bz + 0.5 + nz * 0.5;
                        double toOx = sp.ox - faceX;
                        double toOy = sp.oy - faceY;
                        double toOz = sp.oz - faceZ;
                        // Backface culling: источник обязан быть СПЕРЕДИ грани!
                        if (toOx * nx + toOy * ny + toOz * nz <= 0.015) {
                            continue;
                        }
                        if (!st.isSolidRender(level, mpos)
                                && !Block.isFaceFull(st.getVisualShape(level, mpos, CollisionContext.empty()), normal)) {
                            continue;
                        }
                        // Строгий DDA-луч от источника света к точке прямо перед гранью
                        int airX = bx + nx;
                        int airY = by + ny;
                        int airZ = bz + nz;
                        if (!hasLineOfSight(level, sp.ox, sp.oy, sp.oz,
                                faceX + nx * 0.06, faceY + ny * 0.06, faceZ + nz * 0.06,
                                startBx, startBy, startBz, airX, airY, airZ, mpos, solidCache, openCache)) {
                            continue;
                        }
                        quads += emitLitFace(sp, mat, buf, bx, by, bz, normal, subdivide);
                    }
                }
            }
        }
        return quads;
    }

    private static int emitLitFace(ResolvedSpot sp, Matrix4f mat, BufferBuilder buf,
                                   int bx, int by, int bz, Direction normal, boolean subdivide) {
        int steps = subdivide ? 2 : 1;
        float inv = 1.0f / steps;
        int count = 0;

        for (int iu = 0; iu < steps; iu++) {
            float u0 = iu * inv;
            float u1 = (iu + 1) * inv;
            for (int iv = 0; iv < steps; iv++) {
                float v0 = iv * inv;
                float v1 = (iv + 1) * inv;
                float x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3;
                switch (normal) {
                    case UP -> {
                        float y = by + 1f + FACE_EPS;
                        x0 = bx + u0; y0 = y; z0 = bz + v0;
                        x1 = bx + u0; y1 = y; z1 = bz + v1;
                        x2 = bx + u1; y2 = y; z2 = bz + v1;
                        x3 = bx + u1; y3 = y; z3 = bz + v0;
                    }
                    case DOWN -> {
                        float y = by - FACE_EPS;
                        x0 = bx + u0; y0 = y; z0 = bz + v1;
                        x1 = bx + u0; y1 = y; z1 = bz + v0;
                        x2 = bx + u1; y2 = y; z2 = bz + v0;
                        x3 = bx + u1; y3 = y; z3 = bz + v1;
                    }
                    case NORTH -> {
                        float z = bz - FACE_EPS;
                        x0 = bx + u1; y0 = by + v1; z0 = z;
                        x1 = bx + u1; y1 = by + v0; z1 = z;
                        x2 = bx + u0; y2 = by + v0; z2 = z;
                        x3 = bx + u0; y3 = by + v1; z3 = z;
                    }
                    case SOUTH -> {
                        float z = bz + 1f + FACE_EPS;
                        x0 = bx + u0; y0 = by + v1; z0 = z;
                        x1 = bx + u0; y1 = by + v0; z1 = z;
                        x2 = bx + u1; y2 = by + v0; z2 = z;
                        x3 = bx + u1; y3 = by + v1; z3 = z;
                    }
                    case WEST -> {
                        float x = bx - FACE_EPS;
                        x0 = x; y0 = by + v1; z0 = bz + u0;
                        x1 = x; y1 = by + v0; z1 = bz + u0;
                        x2 = x; y2 = by + v0; z2 = bz + u1;
                        x3 = x; y3 = by + v1; z3 = bz + u1;
                    }
                    default -> { // EAST
                        float x = bx + 1f + FACE_EPS;
                        x0 = x; y0 = by + v1; z0 = bz + u1;
                        x1 = x; y1 = by + v0; z1 = bz + u1;
                        x2 = x; y2 = by + v0; z2 = bz + u0;
                        x3 = x; y3 = by + v1; z3 = bz + u0;
                    }
                }
                float b0 = evalVertexSpot(sp, x0, y0, z0, normal);
                float b1 = evalVertexSpot(sp, x1, y1, z1, normal);
                float b2 = evalVertexSpot(sp, x2, y2, z2, normal);
                float b3 = evalVertexSpot(sp, x3, y3, z3, normal);
                if (b0 < 0.008f && b1 < 0.008f && b2 < 0.008f && b3 < 0.008f) {
                    continue;
                }
                buf.vertex(mat, x0, y0, z0).color(Math.min(1f, sp.r * b0), Math.min(1f, sp.g * b0), Math.min(1f, sp.b * b0), 1.0f).endVertex();
                buf.vertex(mat, x1, y1, z1).color(Math.min(1f, sp.r * b1), Math.min(1f, sp.g * b1), Math.min(1f, sp.b * b1), 1.0f).endVertex();
                buf.vertex(mat, x2, y2, z2).color(Math.min(1f, sp.r * b2), Math.min(1f, sp.g * b2), Math.min(1f, sp.b * b2), 1.0f).endVertex();
                buf.vertex(mat, x3, y3, z3).color(Math.min(1f, sp.r * b3), Math.min(1f, sp.g * b3), Math.min(1f, sp.b * b3), 1.0f).endVertex();
                count++;
            }
        }
        return count;
    }

    private static float evalVertexSpot(ResolvedSpot sp, float vx, float vy, float vz, Direction normal) {
        double dx = vx - sp.ox;
        double dy = vy - sp.oy;
        double dz = vz - sp.oz;
        double d2 = dx * dx + dy * dy + dz * dz;
        if (d2 < 1e-5 || d2 >= (double) sp.range * sp.range) return 0f;
        double dist = Math.sqrt(d2);
        double invD = 1.0 / dist;
        double cosTheta = (dx * sp.dx + dy * sp.dy + dz * sp.dz) * invD;
        if (cosTheta <= sp.cosOuter) return 0f;

        double cosInc = -(dx * normal.getStepX() + dy * normal.getStepY() + dz * normal.getStepZ()) * invD;
        if (cosInc <= 0.0) return 0f;

        float ang = smoothstep(sp.cosOuter, sp.cosInner, (float) cosTheta);
        float distNorm = (float) Math.max(0.0, 1.0 - dist / sp.range);
        float distFalloff = (float) Math.pow(distNorm, 1.32);
        float incidence = (float) (0.28 + 0.72 * Math.sqrt(cosInc));
        return Math.min(1.15f, ang * distFalloff * incidence * sp.intensity * 0.80f);
    }

    private static int emitVolumetricBeam(ClientLevel level, ResolvedSpot sp, Matrix4f mat, BufferBuilder buf,
                                          BlockPos.MutableBlockPos mpos,
                                          LongOpenHashSet solidCache, LongOpenHashSet openCache) {
        double hitDist = raycastBeamDistance(level, sp.ox, sp.oy, sp.oz, sp.dx, sp.dy, sp.dz, sp.range, mpos, solidCache, openCache);
        double startDist = sp.isLocalFirstPerson ? 0.55 : 0.12;
        if (hitDist <= startDist + 0.25) return 0;

        float baseAlpha = sp.entry.beamAlpha() * Math.min(1.5f, sp.intensity) * (sp.isLocalFirstPerson ? 0.26f : 1.0f);
        if (baseAlpha < 0.005f) return 0;

        Vec3 dir = new Vec3(sp.dx, sp.dy, sp.dz);
        Vec3 right = dir.cross(new Vec3(0, 1, 0));
        if (right.lengthSqr() < 1e-6) right = new Vec3(1, 0, 0);
        else right = right.normalize();
        Vec3 up = right.cross(dir).normalize();

        double halfRad = Math.acos(Mth.clamp(sp.cosOuter, -1f, 1f)) * 0.85;
        double tanA = Math.tan(Math.min(1.15, halfRad));
        double r0 = Math.max(0.06, startDist * tanA);
        double r1 = Math.max(r0 + 0.05, hitDist * tanA);

        double sx = sp.ox + sp.dx * startDist;
        double sy = sp.oy + sp.dy * startDist;
        double sz = sp.oz + sp.dz * startDist;
        double ex = sp.ox + sp.dx * hitDist;
        double ey = sp.oy + sp.dy * hitDist;
        double ez = sp.oz + sp.dz * hitDist;

        float a0 = Math.min(0.65f, baseAlpha);
        float a1 = Math.min(0.25f, baseAlpha * (float) Math.max(0.0, 1.0 - (hitDist / sp.range)) * 0.28f);

        final int segs = 16;
        for (int i = 0; i < segs; i++) {
            double t0 = (Math.PI * 2.0 * i) / segs;
            double t1 = (Math.PI * 2.0 * (i + 1)) / segs;
            double c0 = Math.cos(t0), s0 = Math.sin(t0);
            double c1 = Math.cos(t1), s1 = Math.sin(t1);

            double nx0 = right.x * c0 + up.x * s0;
            double ny0 = right.y * c0 + up.y * s0;
            double nz0 = right.z * c0 + up.z * s0;
            double nx1 = right.x * c1 + up.x * s1;
            double ny1 = right.y * c1 + up.y * s1;
            double nz1 = right.z * c1 + up.z * s1;

            buf.vertex(mat, (float) (sx + nx0 * r0), (float) (sy + ny0 * r0), (float) (sz + nz0 * r0))
                    .color(sp.r, sp.g, sp.b, a0).endVertex();
            buf.vertex(mat, (float) (ex + nx0 * r1), (float) (ey + ny0 * r1), (float) (ez + nz0 * r1))
                    .color(sp.r, sp.g, sp.b, a1).endVertex();
            buf.vertex(mat, (float) (ex + nx1 * r1), (float) (ey + ny1 * r1), (float) (ez + nz1 * r1))
                    .color(sp.r, sp.g, sp.b, a1).endVertex();
            buf.vertex(mat, (float) (sx + nx1 * r0), (float) (sy + ny1 * r0), (float) (sz + nz1 * r0))
                    .color(sp.r, sp.g, sp.b, a0).endVertex();
        }
        return segs;
    }

    private static double raycastBeamDistance(ClientLevel level, double ox, double oy, double oz,
                                              double dx, double dy, double dz, double maxDist,
                                              BlockPos.MutableBlockPos mpos,
                                              LongOpenHashSet solidCache, LongOpenHashSet openCache) {
        double step = 0.35;
        int startBx = Mth.floor(ox);
        int startBy = Mth.floor(oy);
        int startBz = Mth.floor(oz);
        for (double t = 0.35; t <= maxDist; t += step) {
            int bx = Mth.floor(ox + dx * t);
            int by = Mth.floor(oy + dy * t);
            int bz = Mth.floor(oz + dz * t);
            if (bx == startBx && by == startBy && bz == startBz) continue;
            if (checkOccluderCached(level, bx, by, bz, mpos, solidCache, openCache)) {
                return Math.max(0.25, t - 0.15);
            }
        }
        return maxDist;
    }

    private static Vec3 dirFromYawPitch(float yawDeg, float pitchDeg) {
        float yr = yawDeg * Mth.DEG_TO_RAD;
        float pr = pitchDeg * Mth.DEG_TO_RAD;
        float cp = Mth.cos(pr);
        return new Vec3(-Mth.sin(yr) * cp, -Mth.sin(pr), Mth.cos(yr) * cp).normalize();
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        float t = Mth.clamp((x - edge0) / Math.max(1e-5f, edge1 - edge0), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    private static boolean checkOccluderCached(ClientLevel level, int x, int y, int z,
                                               BlockPos.MutableBlockPos mpos,
                                               LongOpenHashSet solidCache, LongOpenHashSet openCache) {
        long key = BlockPos.asLong(x, y, z);
        if (solidCache.contains(key)) return true;
        if (openCache.contains(key)) return false;
        mpos.set(x, y, z);
        BlockState st = level.getBlockState(mpos);
        boolean solid = isLightBlocking(level, mpos, st);
        if (solid) solidCache.add(key);
        else openCache.add(key);
        return solid;
    }

    private static boolean isLightBlocking(ClientLevel level, BlockPos pos, BlockState st) {
        if (st.isAir()) return false;
        if (st.isSolidRender(level, pos) || st.canOcclude()) return true;
        if (st.getLightBlock(level, pos) >= 8) return true;
        if (st.isCollisionShapeFullBlock(level, pos)) return true;
        VoxelShape shape = st.getOcclusionShape(level, pos);
        if (shape.isEmpty()) shape = st.getCollisionShape(level, pos);
        if (!shape.isEmpty()) {
            AABB b = shape.bounds();
            double vol = (b.maxX - b.minX) * (b.maxY - b.minY) * (b.maxZ - b.minZ);
            if (vol >= 0.48D && ((b.maxX - b.minX >= 0.95D && b.maxZ - b.minZ >= 0.95D)
                    || (b.maxX - b.minX >= 0.95D && b.maxY - b.minY >= 0.95D)
                    || (b.maxZ - b.minZ >= 0.95D && b.maxY - b.minY >= 0.95D))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasLineOfSight(ClientLevel level,
                                          double x0, double y0, double z0,
                                          double x1, double y1, double z1,
                                          int startBx, int startBy, int startBz,
                                          int endBx, int endBy, int endBz,
                                          BlockPos.MutableBlockPos mpos,
                                          LongOpenHashSet solidCache, LongOpenHashSet openCache) {
        if (startBx == endBx && startBy == endBy && startBz == endBz) return true;
        double dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
        if (dx * dx + dy * dy + dz * dz < 1e-8) return true;

        int vx = Mth.floor(x0), vy = Mth.floor(y0), vz = Mth.floor(z0);
        int stepX = dx > 0 ? 1 : (dx < 0 ? -1 : 0);
        int stepY = dy > 0 ? 1 : (dy < 0 ? -1 : 0);
        int stepZ = dz > 0 ? 1 : (dz < 0 ? -1 : 0);

        double tDeltaX = stepX == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dx);
        double tDeltaY = stepY == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dy);
        double tDeltaZ = stepZ == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dz);

        double tMaxX = stepX == 0 ? Double.MAX_VALUE : ((stepX > 0 ? (vx + 1.0 - x0) : (x0 - vx)) * tDeltaX);
        double tMaxY = stepY == 0 ? Double.MAX_VALUE : ((stepY > 0 ? (vy + 1.0 - y0) : (y0 - vy)) * tDeltaY);
        double tMaxZ = stepZ == 0 ? Double.MAX_VALUE : ((stepZ > 0 ? (vz + 1.0 - z0) : (z0 - vz)) * tDeltaZ);

        int maxSteps = Math.abs(endBx - vx) + Math.abs(endBy - vy) + Math.abs(endBz - vz) + 4;
        for (int i = 0; i < maxSteps; i++) {
            if (!(vx == startBx && vy == startBy && vz == startBz)
                    && !(vx == endBx && vy == endBy && vz == endBz)) {
                if (checkOccluderCached(level, vx, vy, vz, mpos, solidCache, openCache)) {
                    return false;
                }
            }
            if (vx == endBx && vy == endBy && vz == endBz) return true;
            if (tMaxX < tMaxY) {
                if (tMaxX < tMaxZ) {
                    if (tMaxX > 1.0) break;
                    vx += stepX;
                    tMaxX += tDeltaX;
                } else {
                    if (tMaxZ > 1.0) break;
                    vz += stepZ;
                    tMaxZ += tDeltaZ;
                }
            } else {
                if (tMaxY < tMaxZ) {
                    if (tMaxY > 1.0) break;
                    vy += stepY;
                    tMaxY += tDeltaY;
                } else {
                    if (tMaxZ > 1.0) break;
                    vz += stepZ;
                    tMaxZ += tDeltaZ;
                }
            }
        }
        return true;
    }
}
