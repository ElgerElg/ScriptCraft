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
import net.minecraft.util.Mth;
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
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Встроенный воксельный движок цветного RGB-освещения ScriptCraft (v1.3.2):
 * <ul>
 *     <li>Строгая воксельная окклюзия (3D BFS + DDA-трассировка прямой видимости + проверка нормали грани) —
 *         цветной свет НЕ просвечивает сквозь стены, потолки, полы и кастомные блоки;</li>
 *     <li>Освещает не только блоки, но и ВСЕ 3D-модели в мире: игроков, кастомные скины, мобов, 3D Geo-сущности,
 *         предметы/оружие в руках и на земле, а также 3D Geo-блоки и BlockEntity (через {@link ColoredLightBufferSource});</li>
 *     <li>Билинейная интерполяция по 4 углам грани без усреднения сквозь глухие стены + аддитивное смешивание цветов RGB.</li>
 * </ul>
 */
public final class ClientColoredLights {
    private static final Map<String, LightEntry> SCRIPT_LIGHTS = new ConcurrentHashMap<>();

    private record ActiveLight(
            double x, double y, double z,
            int originBx, int originBy, int originBz,
            float r, float g, float b,
            float radius, float intensity,
            boolean fromBlock
    ) {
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
    /** Снимок поля RGB в вокселях воздуха для мгновенного сэмплирования 3D-моделями/сущностями в рендер-потоке. */
    private static volatile Long2ObjectOpenHashMap<float[]> ACTIVE_AIR_FIELD = new Long2ObjectOpenHashMap<>(0);
    private static volatile boolean hasActiveLights = false;

    private static int tickCounter = 0;
    private static int lastBlockScanTick = -100;
    private static double lastScanX = Double.NaN, lastScanY = Double.NaN, lastScanZ = Double.NaN;
    private static ClientLevel lastLevel = null;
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
        onRespawn();
    }

    /** Сбрасывает кэши сканирования блоков при респавне или смене измерения без потери серверного списка SCRIPT_LIGHTS. */
    public static void onRespawn() {
        CACHED_BLOCK_LIGHTS.clear();
        CACHED_QUADS.clear();
        ACTIVE_AIR_FIELD = new Long2ObjectOpenHashMap<>(0);
        hasActiveLights = false;
        lastBlockScanTick = -100;
        lastScanX = Double.NaN;
        lastLevel = null;
        dirty = true;
    }

    public static boolean hasAnyActiveLight() {
        return hasActiveLights || ClientSpotlights.hasAnyActive();
    }

    /**
     * Трилинейная выборка цветного RGB-света + направленных прожекторов/фонариков в произвольной мировой точке (x, y, z)
     * для освещения 3D-моделей (игроков, мобов, 3D Geo-сущностей, 3D Geo-блоков, предметов и сундуков).
     * Возвращает {@code float[]{r, g, b}} (0..1+) либо {@code null}, если точка не освещена кастомным светом.
     */
    @Nullable
    public static float[] sampleLightAt(double wx, double wy, double wz) {
        float[] spot = ClientSpotlights.sampleLightAt(wx, wy, wz);
        if (!hasActiveLights) {
            return spot;
        }
        Long2ObjectOpenHashMap<float[]> field = ACTIVE_AIR_FIELD;
        if (field == null || field.isEmpty()) {
            return spot;
        }
        double sx = wx - 0.5D;
        double sy = wy - 0.5D;
        double sz = wz - 0.5D;
        int x0 = Mth.floor(sx);
        int y0 = Mth.floor(sy);
        int z0 = Mth.floor(sz);
        float fx = (float) (sx - x0);
        float fy = (float) (sy - y0);
        float fz = (float) (sz - z0);

        float accR = 0f, accG = 0f, accB = 0f;
        float totalW = 0f;

        for (int dx = 0; dx <= 1; dx++) {
            float wxW = dx == 0 ? (1f - fx) : fx;
            for (int dy = 0; dy <= 1; dy++) {
                float wyW = dy == 0 ? (1f - fy) : fy;
                for (int dz = 0; dz <= 1; dz++) {
                    float wzW = dz == 0 ? (1f - fz) : fz;
                    float w = wxW * wyW * wzW;
                    if (w <= 0.001f) continue;
                    float[] cell = field.get(BlockPos.asLong(x0 + dx, y0 + dy, z0 + dz));
                    if (cell != null) {
                        accR += cell[0] * w;
                        accG += cell[1] * w;
                        accB += cell[2] * w;
                        totalW += w;
                    }
                }
            }
        }
        if (totalW <= 0.001f) {
            // Если центр модели слегка утоплен в блок (например 3D Geo блок на полу), проверим прямую ячейку и 6 соседей
            int cx = Mth.floor(wx);
            int cy = Mth.floor(wy);
            int cz = Mth.floor(wz);
            float[] direct = field.get(BlockPos.asLong(cx, cy, cz));
            if (direct != null) {
                accR = direct[0];
                accG = direct[1];
                accB = direct[2];
                totalW = 1f;
            } else {
                int cnt = 0;
                for (Direction d : Direction.values()) {
                    float[] nb = field.get(BlockPos.asLong(cx + d.getStepX(), cy + d.getStepY(), cz + d.getStepZ()));
                    if (nb != null) {
                        accR += nb[0];
                        accG += nb[1];
                        accB += nb[2];
                        cnt++;
                    }
                }
                if (cnt == 0) {
                    return spot;
                }
                float inv = 1.0f / cnt;
                accR *= inv;
                accG *= inv;
                accB *= inv;
            }
        } else if (totalW < 0.99f) {
            // Частично рядом со стеной: мягко нормализуем с плавным затуханием у самой преграды
            float norm = 1.0f / Math.max(0.45f, totalW);
            accR *= norm;
            accG *= norm;
            accB *= norm;
        }

        if (spot != null) {
            accR += spot[0];
            accG += spot[1];
            accB += spot[2];
        }
        if (accR + accG + accB < 0.015f) {
            return null;
        }
        return new float[]{Math.min(1.35f, accR), Math.min(1.35f, accG), Math.min(1.35f, accB)};
    }

    public static void clientTick(Minecraft mc) {
        if (mc == null || mc.level == null || mc.player == null) {
            return;
        }
        if (mc.level != lastLevel) {
            CACHED_BLOCK_LIGHTS.clear();
            CACHED_QUADS.clear();
            ACTIVE_AIR_FIELD = new Long2ObjectOpenHashMap<>(0);
            hasActiveLights = false;
            lastBlockScanTick = -100;
            lastScanX = Double.NaN;
            lastLevel = mc.level;
            dirty = true;
        }
        tickCounter++;
        com.scriptcraft.registry.Bindings.Snapshot snap = com.scriptcraft.registry.Bindings.current();
        boolean anyColoredBlockDefs = snap.hasColoredLightBlocks();
        boolean anyColoredItemDefs = snap.hasColoredLightItems();
        if (!anyColoredBlockDefs && !anyColoredItemDefs && SCRIPT_LIGHTS.isEmpty()) {
            if (hasActiveLights || !CACHED_BLOCK_LIGHTS.isEmpty() || !CACHED_QUADS.isEmpty()) {
                CACHED_BLOCK_LIGHTS.clear();
                CACHED_QUADS.clear();
                ACTIVE_AIR_FIELD = new Long2ObjectOpenHashMap<>(0);
                hasActiveLights = false;
            }
            return;
        }
        ClientLevel level = mc.level;
        Vec3 playerPos = mc.player.position();

        if (anyColoredBlockDefs) {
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
        } else if (!CACHED_BLOCK_LIGHTS.isEmpty()) {
            CACHED_BLOCK_LIGHTS.clear();
            dirty = true;
        }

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
                                        int bx = baseX + lx;
                                        int bz = baseZ + lz;
                                        CACHED_BLOCK_LIGHTS.add(new ActiveLight(
                                                bx + 0.5, wy + 0.5, bz + 0.5,
                                                bx, wy, bz,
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
                    Mth.floor(lx), Mth.floor(ly), Mth.floor(lz),
                    ((c >> 16) & 0xFF) / 255f,
                    ((c >> 8) & 0xFF) / 255f,
                    (c & 0xFF) / 255f,
                    e.radius(),
                    e.intensity(),
                    false));
        }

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
            ACTIVE_AIR_FIELD = new Long2ObjectOpenHashMap<>(0);
            hasActiveLights = false;
            return;
        }

        // Кэш непрозрачности блоков на текущий проход, чтобы BFS + DDA работали мгновенно
        LongOpenHashSet solidCache = new LongOpenHashSet(512);
        LongOpenHashSet openCache = new LongOpenHashSet(512);
        BlockPos.MutableBlockPos mpos = new BlockPos.MutableBlockPos();

        // 1) Для 3D-моделей/сущностей накапливаем RGB в воздушных вокселях (airField),
        // 2) Для граней блоков накапливаем RGB по каждой грани отдельно с проверкой нормали И прямой видимости (DDA),
        //    чтобы свет НИКОГДА не просвечивал сквозь стены и не засвечивал обратную сторону стены!
        Long2ObjectOpenHashMap<float[]> airField = new Long2ObjectOpenHashMap<>(256);
        // Ключ освещённой воздушной ячейки + направление к блоку: накапливаем per-face RGB [6 * 3 = 18 floats]
        Long2ObjectOpenHashMap<float[]> airDirRgb = new Long2ObjectOpenHashMap<>(256);

        LongArrayFIFOQueue queue = new LongArrayFIFOQueue(256);
        // Храним кратчайшую BFS-дистанцию в шагах до каждой ячейки, чтобы свет за углом мягко гас и не пробивал стены
        Long2ObjectOpenHashMap<int[]> bfsSteps = new Long2ObjectOpenHashMap<>(256);

        for (ActiveLight src : sources) {
            int maxR = Math.max(1, Math.min(20, (int) Math.ceil(src.radius())));
            double rad = Math.max(1.0, src.radius());
            int ox = src.originBx();
            int oy = src.originBy();
            int oz = src.originBz();

            bfsSteps.clear();
            queue.clear();

            boolean originSolid = checkOccluderCached(level, ox, oy, oz, mpos, solidCache, openCache);
            if (originSolid) {
                for (Direction d : Direction.values()) {
                    int nx = ox + d.getStepX();
                    int ny = oy + d.getStepY();
                    int nz = oz + d.getStepZ();
                    if (!checkOccluderCached(level, nx, ny, nz, mpos, solidCache, openCache)) {
                        long k = BlockPos.asLong(nx, ny, nz);
                        bfsSteps.put(k, new int[]{1});
                        queue.enqueue(k);
                    }
                }
            } else {
                long k = BlockPos.asLong(ox, oy, oz);
                bfsSteps.put(k, new int[]{0});
                queue.enqueue(k);
            }

            while (!queue.isEmpty()) {
                long curKey = queue.dequeueLong();
                int steps = bfsSteps.get(curKey)[0];
                int cx = BlockPos.getX(curKey);
                int cy = BlockPos.getY(curKey);
                int cz = BlockPos.getZ(curKey);

                double cellX = cx + 0.5D;
                double cellY = cy + 0.5D;
                double cellZ = cz + 0.5D;
                double dx = cellX - src.x();
                double dy = cellY - src.y();
                double dz = cellZ - src.z();
                double euclid = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (euclid > rad) continue;

                // Проверяем прямую видимость (3D воксельный луч DDA от источника к ячейке).
                // Если луч перекрыт стеной, свет не пробивает стену напрямую — допускается только слабое мягкое рассеивание у самого угла,
                // и только если обходной путь BFS не длиннее прямого более чем на 1.35 блока!
                boolean los = hasLineOfSight(level, src.x(), src.y(), src.z(), cellX, cellY, cellZ,
                        ox, oy, oz, cx, cy, cz, mpos, solidCache, openCache);
                double pathExcess = Math.max(0.0D, (steps * 0.88D) - euclid);
                if (!los && pathExcess > 1.35D) {
                    continue;
                }
                float occlusionMul = los ? 1.0f : (float) Math.max(0.0D, 0.32D * (1.0D - pathExcess / 1.35D));
                if (occlusionMul <= 0.01f) {
                    continue;
                }

                double effDist = los ? euclid : Math.min(rad, euclid + pathExcess * 0.9D);
                double norm = Math.max(0.0D, 1.0D - (effDist / rad));
                float falloff = (float) (Math.pow(norm, 1.55D) * src.intensity() * 0.62D) * occlusionMul;
                if (falloff > 0.008f) {
                    float sr = src.r() * falloff;
                    float sg = src.g() * falloff;
                    float sb = src.b() * falloff;

                    float[] cellAcc = airField.get(curKey);
                    if (cellAcc == null) {
                        cellAcc = new float[3];
                        airField.put(curKey, cellAcc);
                    }
                    cellAcc[0] = Math.min(1.25f, cellAcc[0] + sr);
                    cellAcc[1] = Math.min(1.25f, cellAcc[1] + sg);
                    cellAcc[2] = Math.min(1.25f, cellAcc[2] + sb);

                    // Накапливаем свет для каждой из 6 возможных граней соседних блоков с проверкой угла падения (dot > 0)!
                    float[] dirAcc = null;
                    for (Direction dirToBlock : Direction.values()) {
                        int bx = cx + dirToBlock.getStepX();
                        int by = cy + dirToBlock.getStepY();
                        int bz = cz + dirToBlock.getStepZ();
                        // Сам светящийся блок освещает свои собственные грани мягким ореолом
                        boolean isSelfOriginBlock = src.fromBlock() && bx == ox && by == oy && bz == oz;
                        float incidence;
                        if (isSelfOriginBlock) {
                            incidence = 0.95f;
                        } else {
                            // Центр грани между воздухом (cx,cy,cz) и блоком (bx,by,bz)
                            double fx = cellX + dirToBlock.getStepX() * 0.48D;
                            double fy = cellY + dirToBlock.getStepY() * 0.48D;
                            double fz = cellZ + dirToBlock.getStepZ() * 0.48D;
                            double toLx = src.x() - fx;
                            double toLy = src.y() - fy;
                            double toLz = src.z() - fz;
                            double toLen = Math.sqrt(toLx * toLx + toLy * toLy + toLz * toLz);
                            // Нормаль грани направлена из блока в воздух = -dirToBlock
                            double nx = -dirToBlock.getStepX();
                            double ny = -dirToBlock.getStepY();
                            double nz = -dirToBlock.getStepZ();
                            double cos = toLen > 1.0E-4D ? (toLx * nx + toLy * ny + toLz * nz) / toLen : 1.0D;
                            if (cos <= 0.02D) {
                                // Источник находится ПОЗАДИ этой грани (за стеной) — НЕ засвечиваем обратную сторону стены!
                                continue;
                            }
                            if (!los) {
                                // Дополнительная проверка луча к самой грани при непрямом угле
                                incidence = (float) (0.35D + 0.65D * cos) * 0.55f;
                            } else {
                                incidence = (float) (0.28D + 0.72D * Math.sqrt(cos));
                            }
                        }
                        if (dirAcc == null) {
                            dirAcc = airDirRgb.get(curKey);
                            if (dirAcc == null) {
                                dirAcc = new float[18];
                                airDirRgb.put(curKey, dirAcc);
                            }
                        }
                        int base = dirToBlock.ordinal() * 3;
                        dirAcc[base] = Math.min(1.0f, dirAcc[base] + sr * incidence);
                        dirAcc[base + 1] = Math.min(1.0f, dirAcc[base + 1] + sg * incidence);
                        dirAcc[base + 2] = Math.min(1.0f, dirAcc[base + 2] + sb * incidence);
                    }
                }

                if (euclid + 0.85D >= rad || steps >= maxR + 2) continue;

                for (Direction d : Direction.values()) {
                    int nx = cx + d.getStepX();
                    int ny = cy + d.getStepY();
                    int nz = cz + d.getStepZ();
                    if (Math.abs(nx - ox) > maxR || Math.abs(ny - oy) > maxR || Math.abs(nz - oz) > maxR) continue;
                    long nk = BlockPos.asLong(nx, ny, nz);
                    if (bfsSteps.containsKey(nk)) continue;
                    if (!checkOccluderCached(level, nx, ny, nz, mpos, solidCache, openCache)) {
                        bfsSteps.put(nk, new int[]{steps + 1});
                        queue.enqueue(nk);
                    }
                }
            }
        }

        ACTIVE_AIR_FIELD = airField;
        hasActiveLights = !airField.isEmpty();

        if (airDirRgb.isEmpty()) {
            return;
        }

        // Строим плавные билинейные квады только на тех гранях блоков, которые реально обращены к свету
        for (var entry : airDirRgb.long2ObjectEntrySet()) {
            long airKey = entry.getLongKey();
            int ax = BlockPos.getX(airKey);
            int ay = BlockPos.getY(airKey);
            int az = BlockPos.getZ(airKey);
            float[] dirCols = entry.getValue();

            for (Direction dir : Direction.values()) {
                int base = dir.ordinal() * 3;
                float fr = dirCols[base];
                float fg = dirCols[base + 1];
                float fb = dirCols[base + 2];
                if (fr + fg + fb < 0.014f) continue;

                int bx = ax + dir.getStepX();
                int by = ay + dir.getStepY();
                int bz = az + dir.getStepZ();
                if (!isRenderableLitSurface(level, bx, by, bz, dir.getOpposite(), mpos)) continue;

                Direction faceNormal = dir.getOpposite();
                emitSmoothFace(level, airDirRgb, dir.ordinal(), bx, by, bz, ax, ay, az, faceNormal,
                        fr, fg, fb, mpos, solidCache, openCache);
            }
        }
    }

    private static boolean checkOccluderCached(ClientLevel level, int x, int y, int z,
                                               BlockPos.MutableBlockPos mpos,
                                               LongOpenHashSet solidCache, LongOpenHashSet openCache) {
        long key = BlockPos.asLong(x, y, z);
        if (solidCache.contains(key)) return true;
        if (openCache.contains(key)) return false;
        mpos.set(x, y, z);
        boolean solid = isLightBlockingBlock(level, mpos);
        if (solid) {
            solidCache.add(key);
        } else {
            openCache.add(key);
        }
        return solid;
    }

    /**
     * Строгая проверка, перекрывает ли блок распространение цветного света:
     * учитывает как стандартные блоки ({@code isSolidRender}, {@code getLightBlock >= 8}),
     * так и кастомные блоки ScriptCraft и плотные коллизии (плиты/ступени/двери/стены), не пропуская свет сквозь них!
     */
    private static boolean isLightBlockingBlock(ClientLevel level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        if (st.isAir()) return false;
        if (st.isSolidRender(level, pos) || st.canOcclude()) return true;
        if (st.getLightBlock(level, pos) >= 8) return true;
        if (st.isCollisionShapeFullBlock(level, pos)) return true;
        VoxelShape shape = st.getOcclusionShape(level, pos);
        if (shape.isEmpty()) {
            shape = st.getCollisionShape(level, pos);
        }
        if (!shape.isEmpty()) {
            AABB b = shape.bounds();
            double vol = (b.maxX - b.minX) * (b.maxY - b.minY) * (b.maxZ - b.minZ);
            // Плотные полублоки/ступени/двери перекрывают прямой просвет через стену
            if (vol >= 0.48D && ((b.maxX - b.minX >= 0.95D && b.maxZ - b.minZ >= 0.95D)
                    || (b.maxX - b.minX >= 0.95D && b.maxY - b.minY >= 0.95D)
                    || (b.maxZ - b.minZ >= 0.95D && b.maxY - b.minY >= 0.95D))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isRenderableLitSurface(ClientLevel level, int bx, int by, int bz,
                                                  Direction faceNormal, BlockPos.MutableBlockPos mpos) {
        mpos.set(bx, by, bz);
        BlockState st = level.getBlockState(mpos);
        if (st.isAir()) return false;
        // 3D Geo-блоки освещаются напрямую через ColoredLightBufferSource по всем их 3D-граням, поэтому на них не кладём плоский квад!
        if (st.getBlock() instanceof ScriptBlock sb && sb.definition() != null && sb.definition().isGeo()) {
            return false;
        }
        if (st.isSolidRender(level, mpos)) return true;
        return Block.isFaceFull(st.getVisualShape(level, mpos, net.minecraft.world.phys.shapes.CollisionContext.empty()), faceNormal);
    }

    /**
     * Быстрый 3D воксельный алгоритм Аманатидеса-Ву (DDA): проверяет, нет ли между источником света
     * и целевой точкой непрозрачного блока-преграды. Полностью исключает просвет сквозь стены!
     */
    private static boolean hasLineOfSight(ClientLevel level,
                                          double x0, double y0, double z0,
                                          double x1, double y1, double z1,
                                          int startBx, int startBy, int startBz,
                                          int endBx, int endBy, int endBz,
                                          BlockPos.MutableBlockPos mpos,
                                          LongOpenHashSet solidCache, LongOpenHashSet openCache) {
        if (startBx == endBx && startBy == endBy && startBz == endBz) {
            return true;
        }
        double dx = x1 - x0;
        double dy = y1 - y0;
        double dz = z1 - z0;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1.0E-4D) return true;

        int vx = Mth.floor(x0);
        int vy = Mth.floor(y0);
        int vz = Mth.floor(z0);

        int stepX = dx > 0 ? 1 : (dx < 0 ? -1 : 0);
        int stepY = dy > 0 ? 1 : (dy < 0 ? -1 : 0);
        int stepZ = dz > 0 ? 1 : (dz < 0 ? -1 : 0);

        double tDeltaX = stepX == 0 ? Double.MAX_VALUE : Math.abs(1.0D / dx);
        double tDeltaY = stepY == 0 ? Double.MAX_VALUE : Math.abs(1.0D / dy);
        double tDeltaZ = stepZ == 0 ? Double.MAX_VALUE : Math.abs(1.0D / dz);

        double tMaxX = stepX == 0 ? Double.MAX_VALUE : ((stepX > 0 ? (vx + 1.0D - x0) : (x0 - vx)) * tDeltaX);
        double tMaxY = stepY == 0 ? Double.MAX_VALUE : ((stepY > 0 ? (vy + 1.0D - y0) : (y0 - vy)) * tDeltaY);
        double tMaxZ = stepZ == 0 ? Double.MAX_VALUE : ((stepZ > 0 ? (vz + 1.0D - z0) : (z0 - vz)) * tDeltaZ);

        int maxSteps = Math.abs(endBx - vx) + Math.abs(endBy - vy) + Math.abs(endBz - vz) + 3;
        for (int i = 0; i < maxSteps; i++) {
            if (!(vx == startBx && vy == startBy && vz == startBz)
                    && !(vx == endBx && vy == endBy && vz == endBz)) {
                if (checkOccluderCached(level, vx, vy, vz, mpos, solidCache, openCache)) {
                    return false;
                }
            }
            if (vx == endBx && vy == endBy && vz == endBz) {
                return true;
            }
            if (tMaxX < tMaxY) {
                if (tMaxX < tMaxZ) {
                    if (tMaxX > 1.0D) break;
                    vx += stepX;
                    tMaxX += tDeltaX;
                } else {
                    if (tMaxZ > 1.0D) break;
                    vz += stepZ;
                    tMaxZ += tDeltaZ;
                }
            } else {
                if (tMaxY < tMaxZ) {
                    if (tMaxY > 1.0D) break;
                    vy += stepY;
                    tMaxY += tDeltaY;
                } else {
                    if (tMaxZ > 1.0D) break;
                    vz += stepZ;
                    tMaxZ += tDeltaZ;
                }
            }
        }
        return true;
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
                        Mth.floor(x), Mth.floor(y), Mth.floor(z),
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
                        Mth.floor(x), Mth.floor(y), Mth.floor(z),
                        ((c >> 16) & 0xFF) / 255f,
                        ((c >> 8) & 0xFF) / 255f,
                        (c & 0xFF) / 255f,
                        def.effectiveLightRadius(),
                        def.effectiveLightIntensity(),
                        false));
            }
        }
    }

    private static void emitSmoothFace(ClientLevel level,
                                       Long2ObjectOpenHashMap<float[]> airDirRgb,
                                       int dirOrdinal,
                                       int bx, int by, int bz,
                                       int ax, int ay, int az,
                                       Direction normal,
                                       float baseR, float baseG, float baseB,
                                       BlockPos.MutableBlockPos mpos,
                                       LongOpenHashSet solidCache, LongOpenHashSet openCache) {
        float ox = bx, oy = by, oz = bz;
        float eps = FACE_OFFSET;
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
                float[] c00 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az, -ux, -uy, -uz, -vx, -vy, -vz, baseR, baseG, baseB, mpos, solidCache, openCache);
                float[] c01 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az, -ux, -uy, -uz,  vx,  vy,  vz, baseR, baseG, baseB, mpos, solidCache, openCache);
                float[] c11 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az,  ux,  uy,  uz,  vx,  vy,  vz, baseR, baseG, baseB, mpos, solidCache, openCache);
                float[] c10 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az,  ux,  uy,  uz, -vx, -vy, -vz, baseR, baseG, baseB, mpos, solidCache, openCache);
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
                float[] c01 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az, -ux, -uy, -uz,  vx,  vy,  vz, baseR, baseG, baseB, mpos, solidCache, openCache);
                float[] c00 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az, -ux, -uy, -uz, -vx, -vy, -vz, baseR, baseG, baseB, mpos, solidCache, openCache);
                float[] c10 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az,  ux,  uy,  uz, -vx, -vy, -vz, baseR, baseG, baseB, mpos, solidCache, openCache);
                float[] c11 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az,  ux,  uy,  uz,  vx,  vy,  vz, baseR, baseG, baseB, mpos, solidCache, openCache);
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
                float[] c11 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az,  ux,  uy,  uz,  vx,  vy,  vz, baseR, baseG, baseB, mpos, solidCache, openCache);
                float[] c10 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az,  ux,  uy,  uz, -vx, -vy, -vz, baseR, baseG, baseB, mpos, solidCache, openCache);
                float[] c00 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az, -ux, -uy, -uz, -vx, -vy, -vz, baseR, baseG, baseB, mpos, solidCache, openCache);
                float[] c01 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az, -ux, -uy, -uz,  vx,  vy,  vz, baseR, baseG, baseB, mpos, solidCache, openCache);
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
                float[] c01 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az, -ux, -uy, -uz,  vx,  vy,  vz, baseR, baseG, baseB, mpos, solidCache, openCache);
                float[] c00 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az, -ux, -uy, -uz, -vx, -vy, -vz, baseR, baseG, baseB, mpos, solidCache, openCache);
                float[] c10 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az,  ux,  uy,  uz, -vx, -vy, -vz, baseR, baseG, baseB, mpos, solidCache, openCache);
                float[] c11 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az,  ux,  uy,  uz,  vx,  vy,  vz, baseR, baseG, baseB, mpos, solidCache, openCache);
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
                float[] c01 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az, -ux, -uy, -uz,  vx,  vy,  vz, baseR, baseG, baseB, mpos, solidCache, openCache);
                float[] c00 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az, -ux, -uy, -uz, -vx, -vy, -vz, baseR, baseG, baseB, mpos, solidCache, openCache);
                float[] c10 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az,  ux,  uy,  uz, -vx, -vy, -vz, baseR, baseG, baseB, mpos, solidCache, openCache);
                float[] c11 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az,  ux,  uy,  uz,  vx,  vy,  vz, baseR, baseG, baseB, mpos, solidCache, openCache);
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
                float[] c11 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az,  ux,  uy,  uz,  vx,  vy,  vz, baseR, baseG, baseB, mpos, solidCache, openCache);
                float[] c10 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az,  ux,  uy,  uz, -vx, -vy, -vz, baseR, baseG, baseB, mpos, solidCache, openCache);
                float[] c00 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az, -ux, -uy, -uz, -vx, -vy, -vz, baseR, baseG, baseB, mpos, solidCache, openCache);
                float[] c01 = sampleCorner(level, airDirRgb, dirOrdinal, ax, ay, az, -ux, -uy, -uz,  vx,  vy,  vz, baseR, baseG, baseB, mpos, solidCache, openCache);
                CACHED_QUADS.add(new LitQuad(x0, y0, z0, c11[0], c11[1], c11[2],
                        x1, y1, z1, c10[0], c10[1], c10[2],
                        x2, y2, z2, c00[0], c00[1], c00[2],
                        x3, y3, z3, c01[0], c01[1], c01[2]));
            }
        }
    }

    /**
     * Усредняет цвет угла грани ТОЛЬКО по открытым соседним ячейкам с той же стороны стены (не пробивая углы стен!).
     */
    private static float[] sampleCorner(ClientLevel level,
                                        Long2ObjectOpenHashMap<float[]> airDirRgb,
                                        int dirOrdinal,
                                        int ax, int ay, int az,
                                        int duX, int duY, int duZ,
                                        int dvX, int dvY, int dvZ,
                                        float baseR, float baseG, float baseB,
                                        BlockPos.MutableBlockPos mpos,
                                        LongOpenHashSet solidCache, LongOpenHashSet openCache) {
        int base = dirOrdinal * 3;
        float r = baseR, g = baseG, b = baseB;
        int openNeighbors = 1;
        int wallOcclusion = 0;

        boolean uSolid = checkOccluderCached(level, ax + duX, ay + duY, az + duZ, mpos, solidCache, openCache);
        if (!uSolid) {
            openNeighbors++;
            float[] n1 = airDirRgb.get(BlockPos.asLong(ax + duX, ay + duY, az + duZ));
            if (n1 != null) {
                r += n1[base];
                g += n1[base + 1];
                b += n1[base + 2];
            }
        } else {
            wallOcclusion++;
        }

        boolean vSolid = checkOccluderCached(level, ax + dvX, ay + dvY, az + dvZ, mpos, solidCache, openCache);
        if (!vSolid) {
            openNeighbors++;
            float[] n2 = airDirRgb.get(BlockPos.asLong(ax + dvX, ay + dvY, az + dvZ));
            if (n2 != null) {
                r += n2[base];
                g += n2[base + 1];
                b += n2[base + 2];
            }
        } else {
            wallOcclusion++;
        }

        // Диагональную ячейку берём ТОЛЬКО если хотя бы один из боковых проходов открыт (чтобы не тянуть свет из соседней комнаты через угол!)
        if (!uSolid || !vSolid) {
            boolean uvSolid = checkOccluderCached(level, ax + duX + dvX, ay + duY + dvY, az + duZ + dvZ, mpos, solidCache, openCache);
            if (!uvSolid) {
                openNeighbors++;
                float[] n3 = airDirRgb.get(BlockPos.asLong(ax + duX + dvX, ay + duY + dvY, az + duZ + dvZ));
                if (n3 != null) {
                    r += n3[base];
                    g += n3[base + 1];
                    b += n3[base + 2];
                }
            } else {
                wallOcclusion++;
            }
        } else {
            wallOcclusion++;
        }

        // Мягкое естественное затенение (AO) во внутренних углах стен
        float ao = 1.0f - wallOcclusion * 0.11f;
        float inv = ao / Math.max(1, openNeighbors);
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
