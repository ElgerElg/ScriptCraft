package com.scriptcraft.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.scriptcraft.network.ColoredLightPacket;
import com.scriptcraft.registry.ScriptBlock;
import com.scriptcraft.registry.ScriptBlockItem;
import com.scriptcraft.registry.ScriptItem;
import com.scriptcraft.script.parser.BlockDefinition;
import com.scriptcraft.script.parser.ItemDefinition;
import com.scriptcraft.script.runtime.ColoredLightManager.LightEntry;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Встроенный воксельный движок цветного RGB-освещения ScriptCraft (без внешних зависимостей):
 * - Реальная проверка стен через 3D BFS (цветной свет НЕ проходит сквозь глухие стены и огибает углы);
 * - Автоматически поддерживает скриптовые источники ({@code spawn colored light}),
 *   блоки из {@code define block} (обычные и 3D Geo) с {@code light_color},
 *   и предметы из {@code define item} (обычные и 3D Geo) в руках, броне или на земле;
 * - Билинейная интерполяция по 4 углам каждой грани блока (плавные градиенты без ступенек)
 *   и аддитивное смешивание разных цветов RGB (красный + синий = фиолетовый).
 */
public final class ClientColoredLights {
    private static final Map<String, LightEntry> SCRIPT_LIGHTS = new ConcurrentHashMap<>();

    private record ActiveLight(double x, double y, double z, float r, float g, float b, float radius, float intensity, boolean fromBlock) {
    }

    private record LitQuad(
            float x0, float y0, float z0, float r0, float g0, float b0,
            float x1, float y1, float z1, float r1, float g1, float b1,
            float x2, float y2, float z2, float r2, float g2, float b2,
            float x3, float y3, float z3, float r3, float g3, float b3
    ) {
    }

    private static final List<ActiveLight> CACHED_BLOCK_LIGHTS = new ArrayList<>();
    private static final List<LitQuad> CACHED_QUADS = new ArrayList<>();
    private static int tickCounter = 0;
    private static int lastBlockScanTick = -100;
    private static double lastScanX = Double.NaN, lastScanY = Double.NaN, lastScanZ = Double.NaN;
    private static boolean dirty = true;

    private static final int BLOCK_SCAN_RADIUS = 26;
    private static final double ENTITY_SCAN_RADIUS = 36.0;
    private static final double LIGHT_ACTIVE_DIST = 48.0;
    private static final float FACE_OFFSET = 0.0045f;

    private ClientColoredLights() {
    }

    public static void handlePacket(ColoredLightPacket pkt) {
        switch (pkt.op()) {
            case UPSERT -> {
                for (LightEntry e : pkt.entries()) {
                    SCRIPT_LIGHTS.put(e.id(), e);
                }
            }
            case REMOVE -> SCRIPT_LIGHTS.remove(pkt.id());
            case CLEAR_ALL -> SCRIPT_LIGHTS.clear();
            case SYNC_ALL -> {
                SCRIPT_LIGHTS.clear();
                for (LightEntry e : pkt.entries()) {
                    SCRIPT_LIGHTS.put(e.id(), e);
                }
            }
        }
        dirty = true;
    }

    public static void reset() {
        SCRIPT_LIGHTS.clear();
        CACHED_BLOCK_LIGHTS.clear();
        CACHED_QUADS.clear();
        lastBlockScanTick = -100;
        lastScanX = Double.NaN;
        dirty = true;
    }

    public static void clientTick(Minecraft mc) {
        if (mc == null || mc.level == null || mc.player == null) {
            return;
        }
        tickCounter++;
        ClientLevel level = mc.level;
        Vec3 playerPos = mc.player.position();

        // 1. Сканируем nearby define block с light_color раз в 10 тиков или при смещении > 2.5 блоков
        boolean movedFar = Double.isNaN(lastScanX)
                || playerPos.distanceToSqr(lastScanX, lastScanY, lastScanZ) > 6.25;
        if (movedFar || (tickCounter - lastBlockScanTick) >= 10) {
            scanNearbyBlockLights(level, mc.player.blockPosition());
            lastBlockScanTick = tickCounter;
            lastScanX = playerPos.x;
            lastScanY = playerPos.y;
            lastScanZ = playerPos.z;
            dirty = true;
        }

        // 2. Пересобираем воксельную карту света каждые 2 тика (плавно для движущихся игроков/энтити/предметов)
        if (dirty || (tickCounter % 2 == 0)) {
            rebuildLightField(mc, level, playerPos);
            dirty = false;
        }
    }

    private static void scanNearbyBlockLights(ClientLevel level, BlockPos center) {
        CACHED_BLOCK_LIGHTS.clear();
        int minCx = (center.getX() - BLOCK_SCAN_RADIUS) >> 4;
        int maxCx = (center.getX() + BLOCK_SCAN_RADIUS) >> 4;
        int minCz = (center.getZ() - BLOCK_SCAN_RADIUS) >> 4;
        int maxCz = (center.getZ() + BLOCK_SCAN_RADIUS) >> 4;
        int minY = Math.max(level.getMinBuildHeight(), center.getY() - BLOCK_SCAN_RADIUS);
        int maxY = Math.min(level.getMaxBuildHeight() - 1, center.getY() + BLOCK_SCAN_RADIUS);
        int minSec = level.getSectionIndex(minY);
        int maxSec = level.getSectionIndex(maxY);

        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                LevelChunkSection[] sections = chunk.getSections();
                for (int si = Math.max(0, minSec); si <= Math.min(sections.length - 1, maxSec); si++) {
                    LevelChunkSection sec = sections[si];
                    if (sec == null || sec.hasOnlyAir()) continue;
                    if (!sec.maybeHas(ClientColoredLights::isColoredLightBlockState)) continue;
                    int baseX = cx << 4;
                    int baseY = level.getSectionYFromSectionIndex(si) << 4;
                    int baseZ = cz << 4;
                    for (int ly = 0; ly < 16; ly++) {
                        int wy = baseY + ly;
                        if (wy < minY || wy > maxY) continue;
                        for (int lz = 0; lz < 16; lz++) {
                            for (int lx = 0; lx < 16; lx++) {
                                BlockState st = sec.getBlockState(lx, ly, lz);
                                Block b = st.getBlock();
                                if (b instanceof ScriptBlock sb) {
                                    BlockDefinition def = sb.definition();
                                    if (def != null && def.lightColor() != 0) {
                                        int c = def.lightColor();
                                        CACHED_BLOCK_LIGHTS.add(new ActiveLight(
                                                baseX + lx + 0.5, wy + 0.5, baseZ + lz + 0.5,
                                                ((c >> 16) & 0xFF) / 255f,
                                                ((c >> 8) & 0xFF) / 255f,
                                                (c & 0xFF) / 255f,
                                                def.effectiveLightRadius(),
                                                def.effectiveLightIntensity(),
                                                true));
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private static boolean isColoredLightBlockState(BlockState state) {
        if (state.getBlock() instanceof ScriptBlock sb) {
            BlockDefinition def = sb.definition();
            return def != null && def.lightColor() != 0;
        }
        return false;
    }

    private static void rebuildLightField(Minecraft mc, ClientLevel level, Vec3 playerPos) {
        List<ActiveLight> sources = new ArrayList<>(CACHED_BLOCK_LIGHTS.size() + SCRIPT_LIGHTS.size() + 8);
        sources.addAll(CACHED_BLOCK_LIGHTS);

        String curWorld = level.dimension().location().toString();
        double maxDistSq = LIGHT_ACTIVE_DIST * LIGHT_ACTIVE_DIST;

        // 1. Скриптовые источники (статические и привязанные к энтити)
        for (LightEntry e : SCRIPT_LIGHTS.values()) {
            if (!curWorld.equals(e.worldKey())) continue;
            double lx = e.x(), ly = e.y(), lz = e.z();
            if (e.entityId() >= 0) {
                Entity ent = level.getEntity(e.entityId());
                if (ent == null || ent.isRemoved()) continue;
                lx = ent.getX();
                ly = ent.getY() + ent.getBbHeight() * 0.65;
                lz = ent.getZ();
            }
            if (playerPos.distanceToSqr(lx, ly, lz) > maxDistSq) continue;
            int c = e.colorRgb();
            sources.add(new ActiveLight(
                    lx, ly, lz,
                    ((c >> 16) & 0xFF) / 255f,
                    ((c >> 8) & 0xFF) / 255f,
                    (c & 0xFF) / 255f,
                    e.radius(),
                    e.intensity(),
                    false));
        }

        // 2. Светящиеся предметы (define item — обычные и Geo, а также define block в руке) у игроков и на земле
        AABB box = new AABB(
                playerPos.x - ENTITY_SCAN_RADIUS, playerPos.y - ENTITY_SCAN_RADIUS, playerPos.z - ENTITY_SCAN_RADIUS,
                playerPos.x + ENTITY_SCAN_RADIUS, playerPos.y + ENTITY_SCAN_RADIUS, playerPos.z + ENTITY_SCAN_RADIUS);
        for (Player p : level.players()) {
            if (p.distanceToSqr(playerPos) > ENTITY_SCAN_RADIUS * ENTITY_SCAN_RADIUS) continue;
            collectHeldLight(sources, p.getMainHandItem(), p.getX(), p.getY() + p.getEyeHeight() * 0.85, p.getZ());
            collectHeldLight(sources, p.getOffhandItem(), p.getX(), p.getY() + p.getEyeHeight() * 0.85, p.getZ());
            for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                collectHeldLight(sources, p.getItemBySlot(slot), p.getX(), p.getY() + p.getBbHeight() * 0.55, p.getZ());
            }
        }
        for (ItemEntity ie : level.getEntitiesOfClass(ItemEntity.class, box)) {
            if (!ie.isAlive()) continue;
            collectHeldLight(sources, ie.getItem(), ie.getX(), ie.getY() + 0.35, ie.getZ());
        }

        CACHED_QUADS.clear();
        if (sources.isEmpty()) {
            return;
        }

        // 3. Воксельный BFS для каждого источника -> накопление RGB в воздушных/прозрачных ячейках (стены блокируют!)
        Long2ObjectOpenHashMap<float[]> airRgb = new Long2ObjectOpenHashMap<>(256);
        BlockPos.MutableBlockPos mpos = new BlockPos.MutableBlockPos();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue(256);
        LongOpenHashSet visited = new LongOpenHashSet(256);

        for (ActiveLight src : sources) {
            int maxR = Math.max(1, Math.min(20, (int) Math.ceil(src.radius())));
            double rad = Math.max(1.0, src.radius());
            int ox = (int) Math.floor(src.x());
            int oy = (int) Math.floor(src.y());
            int oz = (int) Math.floor(src.z());

            visited.clear();
            queue.clear();

            mpos.set(ox, oy, oz);
            boolean originSolid = isOpaqueOccluder(level, mpos);
            if (originSolid) {
                // Если источник — сам твёрдый блок (define block), выпускаем свет из его открытых соседних ячеек
                for (Direction d : Direction.values()) {
                    int nx = ox + d.getStepX();
                    int ny = oy + d.getStepY();
                    int nz = oz + d.getStepZ();
                    mpos.set(nx, ny, nz);
                    if (!isOpaqueOccluder(level, mpos)) {
                        long k = BlockPos.asLong(nx, ny, nz);
                        if (visited.add(k)) {
                            queue.enqueue(k);
                        }
                    }
                }
            } else {
                long k = BlockPos.asLong(ox, oy, oz);
                visited.add(k);
                queue.enqueue(k);
            }

            while (!queue.isEmpty()) {
                long curKey = queue.dequeueLong();
                int cx = BlockPos.getX(curKey);
                int cy = BlockPos.getY(curKey);
                int cz = BlockPos.getZ(curKey);

                double dx = (cx + 0.5) - src.x();
                double dy = (cy + 0.5) - src.y();
                double dz = (cz + 0.5) - src.z();
                double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (dist > rad) continue;

                double norm = Math.max(0.0, 1.0 - (dist / rad));
                float falloff = (float) (Math.pow(norm, 1.45) * src.intensity() * 0.58);
                if (falloff > 0.008f) {
                    float[] acc = airRgb.get(curKey);
                    if (acc == null) {
                        acc = new float[3];
                        airRgb.put(curKey, acc);
                    }
                    acc[0] = Math.min(1.0f, acc[0] + src.r() * falloff);
                    acc[1] = Math.min(1.0f, acc[1] + src.g() * falloff);
                    acc[2] = Math.min(1.0f, acc[2] + src.b() * falloff);
                }

                if (dist + 0.85 >= rad) continue;

                for (Direction d : Direction.values()) {
                    int nx = cx + d.getStepX();
                    int ny = cy + d.getStepY();
                    int nz = cz + d.getStepZ();
                    if (Math.abs(nx - ox) > maxR || Math.abs(ny - oy) > maxR || Math.abs(nz - oz) > maxR) continue;
                    long nk = BlockPos.asLong(nx, ny, nz);
                    if (visited.contains(nk)) continue;
                    mpos.set(nx, ny, nz);
                    if (!isOpaqueOccluder(level, mpos)) {
                        visited.add(nk);
                        queue.enqueue(nk);
                    }
                }
            }
        }

        if (airRgb.isEmpty()) {
            return;
        }

        // 4. Строим плавные билинейные квады на всех открытых гранях твёрдых блоков, граничащих с освещённым воздухом
        for (var entry : airRgb.long2ObjectEntrySet()) {
            long airKey = entry.getLongKey();
            int ax = BlockPos.getX(airKey);
            int ay = BlockPos.getY(airKey);
            int az = BlockPos.getZ(airKey);
            float[] centerCol = entry.getValue();
            if (centerCol[0] + centerCol[1] + centerCol[2] < 0.015f) continue;

            for (Direction dir : Direction.values()) {
                int bx = ax + dir.getStepX();
                int by = ay + dir.getStepY();
                int bz = az + dir.getStepZ();
                mpos.set(bx, by, bz);
                BlockState st = level.getBlockState(mpos);
                if (!st.isSolidRender(level, mpos)) continue;

                // Грань блока (bx, by, bz), обращённая к (ax, ay, az) (нормаль = dir.getOpposite())
                Direction faceNormal = dir.getOpposite();
                emitSmoothFace(airRgb, bx, by, bz, ax, ay, az, faceNormal, centerCol);
            }
        }
    }

    private static void collectHeldLight(List<ActiveLight> out, ItemStack stack, double x, double y, double z) {
        if (stack == null || stack.isEmpty()) return;
        Item item = stack.getItem();
        if (item instanceof ScriptItem si) {
            ItemDefinition def = si.definition();
            if (def != null && def.lightColor() != 0) {
                int c = def.lightColor();
                out.add(new ActiveLight(
                        x, y, z,
                        ((c >> 16) & 0xFF) / 255f,
                        ((c >> 8) & 0xFF) / 255f,
                        (c & 0xFF) / 255f,
                        def.effectiveLightRadius(),
                        def.effectiveLightIntensity(),
                        false));
            }
        } else if (item instanceof ScriptBlockItem sbi && sbi.getBlock() instanceof ScriptBlock sb) {
            BlockDefinition def = sb.definition();
            if (def != null && def.lightColor() != 0) {
                int c = def.lightColor();
                out.add(new ActiveLight(
                        x, y, z,
                        ((c >> 16) & 0xFF) / 255f,
                        ((c >> 8) & 0xFF) / 255f,
                        (c & 0xFF) / 255f,
                        def.effectiveLightRadius(),
                        def.effectiveLightIntensity(),
                        false));
            }
        }
    }

    private static boolean isOpaqueOccluder(ClientLevel level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        if (st.isAir()) return false;
        return st.isSolidRender(level, pos);
    }

    /**
     * Вычисляет гладкий цвет в 4 углах грани (усредняя 4 соседние воздушные ячейки вокруг каждого угла),
     * чтобы переходы цветного света между соседними блоками были идеально плавными.
     */
    private static void emitSmoothFace(Long2ObjectOpenHashMap<float[]> airRgb,
                                       int bx, int by, int bz,
                                       int ax, int ay, int az,
                                       Direction normal, float[] baseCol) {
        float ox = bx, oy = by, oz = bz;
        float eps = FACE_OFFSET;

        // Базисные векторы U и V в плоскости грани
        int ux, uy, uz, vx, vy, vz;
        float x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3;

        switch (normal) {
            case UP -> {
                float y = oy + 1f + eps;
                x0 = ox;      y0 = y; z0 = oz;
                x1 = ox;      y1 = y; z1 = oz + 1f;
                x2 = ox + 1f; y2 = y; z2 = oz + 1f;
                x3 = ox + 1f; y3 = y; z3 = oz;
                ux = 1; uy = 0; uz = 0;
                vx = 0; vy = 0; vz = 1;
                float[] c00 = sampleCorner(airRgb, ax, ay, az, -ux, -uy, -uz, -vx, -vy, -vz, baseCol);
                float[] c01 = sampleCorner(airRgb, ax, ay, az, -ux, -uy, -uz,  vx,  vy,  vz, baseCol);
                float[] c11 = sampleCorner(airRgb, ax, ay, az,  ux,  uy,  uz,  vx,  vy,  vz, baseCol);
                float[] c10 = sampleCorner(airRgb, ax, ay, az,  ux,  uy,  uz, -vx, -vy, -vz, baseCol);
                CACHED_QUADS.add(new LitQuad(x0, y0, z0, c00[0], c00[1], c00[2],
                        x1, y1, z1, c01[0], c01[1], c01[2],
                        x2, y2, z2, c11[0], c11[1], c11[2],
                        x3, y3, z3, c10[0], c10[1], c10[2]));
            }
            case DOWN -> {
                float y = oy - eps;
                x0 = ox;      y0 = y; z0 = oz + 1f;
                x1 = ox;      y1 = y; z1 = oz;
                x2 = ox + 1f; y2 = y; z2 = oz;
                x3 = ox + 1f; y3 = y; z3 = oz + 1f;
                ux = 1; uy = 0; uz = 0;
                vx = 0; vy = 0; vz = 1;
                float[] c01 = sampleCorner(airRgb, ax, ay, az, -ux, -uy, -uz,  vx,  vy,  vz, baseCol);
                float[] c00 = sampleCorner(airRgb, ax, ay, az, -ux, -uy, -uz, -vx, -vy, -vz, baseCol);
                float[] c10 = sampleCorner(airRgb, ax, ay, az,  ux,  uy,  uz, -vx, -vy, -vz, baseCol);
                float[] c11 = sampleCorner(airRgb, ax, ay, az,  ux,  uy,  uz,  vx,  vy,  vz, baseCol);
                CACHED_QUADS.add(new LitQuad(x0, y0, z0, c01[0], c01[1], c01[2],
                        x1, y1, z1, c00[0], c00[1], c00[2],
                        x2, y2, z2, c10[0], c10[1], c10[2],
                        x3, y3, z3, c11[0], c11[1], c11[2]));
            }
            case NORTH -> {
                float z = oz - eps;
                x0 = ox + 1f; y0 = oy + 1f; z0 = z;
                x1 = ox + 1f; y1 = oy;      z1 = z;
                x2 = ox;      y2 = oy;      z2 = z;
                x3 = ox;      y3 = oy + 1f; z3 = z;
                ux = 1; uy = 0; uz = 0;
                vx = 0; vy = 1; vz = 0;
                float[] c11 = sampleCorner(airRgb, ax, ay, az,  ux,  uy,  uz,  vx,  vy,  vz, baseCol);
                float[] c10 = sampleCorner(airRgb, ax, ay, az,  ux,  uy,  uz, -vx, -vy, -vz, baseCol);
                float[] c00 = sampleCorner(airRgb, ax, ay, az, -ux, -uy, -uz, -vx, -vy, -vz, baseCol);
                float[] c01 = sampleCorner(airRgb, ax, ay, az, -ux, -uy, -uz,  vx,  vy,  vz, baseCol);
                CACHED_QUADS.add(new LitQuad(x0, y0, z0, c11[0], c11[1], c11[2],
                        x1, y1, z1, c10[0], c10[1], c10[2],
                        x2, y2, z2, c00[0], c00[1], c00[2],
                        x3, y3, z3, c01[0], c01[1], c01[2]));
            }
            case SOUTH -> {
                float z = oz + 1f + eps;
                x0 = ox;      y0 = oy + 1f; z0 = z;
                x1 = ox;      y1 = oy;      z1 = z;
                x2 = ox + 1f; y2 = oy;      z2 = z;
                x3 = ox + 1f; y3 = oy + 1f; z3 = z;
                ux = 1; uy = 0; uz = 0;
                vx = 0; vy = 1; vz = 0;
                float[] c01 = sampleCorner(airRgb, ax, ay, az, -ux, -uy, -uz,  vx,  vy,  vz, baseCol);
                float[] c00 = sampleCorner(airRgb, ax, ay, az, -ux, -uy, -uz, -vx, -vy, -vz, baseCol);
                float[] c10 = sampleCorner(airRgb, ax, ay, az,  ux,  uy,  uz, -vx, -vy, -vz, baseCol);
                float[] c11 = sampleCorner(airRgb, ax, ay, az,  ux,  uy,  uz,  vx,  vy,  vz, baseCol);
                CACHED_QUADS.add(new LitQuad(x0, y0, z0, c01[0], c01[1], c01[2],
                        x1, y1, z1, c00[0], c00[1], c00[2],
                        x2, y2, z2, c10[0], c10[1], c10[2],
                        x3, y3, z3, c11[0], c11[1], c11[2]));
            }
            case WEST -> {
                float x = ox - eps;
                x0 = x; y0 = oy + 1f; z0 = oz;
                x1 = x; y1 = oy;      z1 = oz;
                x2 = x; y2 = oy;      z2 = oz + 1f;
                x3 = x; y3 = oy + 1f; z3 = oz + 1f;
                ux = 0; uy = 0; uz = 1;
                vx = 0; vy = 1; vz = 0;
                float[] c01 = sampleCorner(airRgb, ax, ay, az, -ux, -uy, -uz,  vx,  vy,  vz, baseCol);
                float[] c00 = sampleCorner(airRgb, ax, ay, az, -ux, -uy, -uz, -vx, -vy, -vz, baseCol);
                float[] c10 = sampleCorner(airRgb, ax, ay, az,  ux,  uy,  uz, -vx, -vy, -vz, baseCol);
                float[] c11 = sampleCorner(airRgb, ax, ay, az,  ux,  uy,  uz,  vx,  vy,  vz, baseCol);
                CACHED_QUADS.add(new LitQuad(x0, y0, z0, c01[0], c01[1], c01[2],
                        x1, y1, z1, c00[0], c00[1], c00[2],
                        x2, y2, z2, c10[0], c10[1], c10[2],
                        x3, y3, z3, c11[0], c11[1], c11[2]));
            }
            case EAST -> {
                float x = ox + 1f + eps;
                x0 = x; y0 = oy + 1f; z0 = oz + 1f;
                x1 = x; y1 = oy;      z1 = oz + 1f;
                x2 = x; y2 = oy;      z2 = oz;
                x3 = x; y3 = oy + 1f; z3 = oz;
                ux = 0; uy = 0; uz = 1;
                vx = 0; vy = 1; vz = 0;
                float[] c11 = sampleCorner(airRgb, ax, ay, az,  ux,  uy,  uz,  vx,  vy,  vz, baseCol);
                float[] c10 = sampleCorner(airRgb, ax, ay, az,  ux,  uy,  uz, -vx, -vy, -vz, baseCol);
                float[] c00 = sampleCorner(airRgb, ax, ay, az, -ux, -uy, -uz, -vx, -vy, -vz, baseCol);
                float[] c01 = sampleCorner(airRgb, ax, ay, az, -ux, -uy, -uz,  vx,  vy,  vz, baseCol);
                CACHED_QUADS.add(new LitQuad(x0, y0, z0, c11[0], c11[1], c11[2],
                        x1, y1, z1, c10[0], c10[1], c10[2],
                        x2, y2, z2, c00[0], c00[1], c00[2],
                        x3, y3, z3, c01[0], c01[1], c01[2]));
            }
        }
    }

    private static float[] sampleCorner(Long2ObjectOpenHashMap<float[]> airRgb,
                                        int ax, int ay, int az,
                                        int duX, int duY, int duZ,
                                        int dvX, int dvY, int dvZ,
                                        float[] base) {
        float r = base[0], g = base[1], b = base[2];
        int count = 1;
        float[] n1 = airRgb.get(BlockPos.asLong(ax + duX, ay + duY, az + duZ));
        if (n1 != null) { r += n1[0]; g += n1[1]; b += n1[2]; count++; }
        float[] n2 = airRgb.get(BlockPos.asLong(ax + dvX, ay + dvY, az + dvZ));
        if (n2 != null) { r += n2[0]; g += n2[1]; b += n2[2]; count++; }
        float[] n3 = airRgb.get(BlockPos.asLong(ax + duX + dvX, ay + duY + dvY, az + duZ + dvZ));
        if (n3 != null) { r += n3[0]; g += n3[1]; b += n3[2]; count++; }
        // Делим на 4 (если соседняя ячейка — стена, угол естественно слегка темнеет на границе)
        float inv = 1.0f / Math.max(count, 2);
        return new float[]{
                Math.min(1f, r * inv),
                Math.min(1f, g * inv),
                Math.min(1f, b * inv)
        };
    }

    public static void renderWorld(PoseStack poseStack, Vec3 camera) {
        if (CACHED_QUADS.isEmpty()) {
            return;
        }
        poseStack.pushPose();
        poseStack.translate(-camera.x, -camera.y, -camera.z);
        Matrix4f mat = poseStack.last().pose();

        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (LitQuad q : CACHED_QUADS) {
            buf.vertex(mat, q.x0, q.y0, q.z0).color(q.r0, q.g0, q.b0, 1.0f).endVertex();
            buf.vertex(mat, q.x1, q.y1, q.z1).color(q.r1, q.g1, q.b1, 1.0f).endVertex();
            buf.vertex(mat, q.x2, q.y2, q.z2).color(q.r2, q.g2, q.b2, 1.0f).endVertex();
            buf.vertex(mat, q.x3, q.y3, q.z3).color(q.r3, q.g3, q.b3, 1.0f).endVertex();
        }
        tess.end();

        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        poseStack.popPose();
    }
}
