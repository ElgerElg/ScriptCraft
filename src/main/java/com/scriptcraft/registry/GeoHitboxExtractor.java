package com.scriptcraft.registry;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.script.parser.BlockDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Общий (сервер + клиент) извлекатель точных VoxelShape-хитбоксов из Blockbench .geo.json моделей.
 * Учитывает иерархию костей, пивоты, повороты костей и кубов, inflate, scale и facing блока.
 * Если 3D-модель выходит за пределы 1x1x1, нарезает геометрию по соседним ячейкам (dx, dy, dz).
 */
public final class GeoHitboxExtractor {

    public record ModelLayout(VoxelShape originShape, Map<BlockPos, VoxelShape> neighborCells) {
        public static final ModelLayout FULL_BLOCK = new ModelLayout(Shapes.block(), Map.of());
    }

    /**
     * Предзапечённые кадры анимированного хитбокса блока ({@code hitbox_on_animate: true}):
     * - {@code frames}: массив готовых {@link ModelLayout} с шагом {@code stepTicks};
     * - {@code sweptNeighbors}: объединение всех соседних ячеек за время всей анимации (для однократной расстановки прокси).
     */
    public record AnimatedLayout(ModelLayout[] frames, int totalTicks, float stepTicks,
                                 java.util.Set<BlockPos> sweptNeighbors, CommonGeoAnimSampler.LoopType defaultLoop) {
        public boolean isLoop(int loopModeOverride) {
            return loopModeOverride == 1
                    || (loopModeOverride < 0 && defaultLoop == CommonGeoAnimSampler.LoopType.LOOP);
        }

        public boolean isHold(int loopModeOverride) {
            return loopModeOverride == 2
                    || (loopModeOverride <= 0 && defaultLoop == CommonGeoAnimSampler.LoopType.HOLD);
        }

        public boolean isFinishedOnce(float elapsedTicks, int loopModeOverride) {
            return !isLoop(loopModeOverride) && !isHold(loopModeOverride)
                    && totalTicks > 0 && elapsedTicks >= totalTicks;
        }

        public ModelLayout frameAt(float elapsedTicks, int loopModeOverride) {
            if (frames.length == 0) return ModelLayout.FULL_BLOCK;
            if (frames.length == 1 || totalTicks <= 0) return frames[frames.length - 1];
            if (isLoop(loopModeOverride)) {
                float period = Math.max(1f, (float) totalTicks);
                float t = elapsedTicks % period;
                if (t < 0f) t += period;
                int idx = Math.max(0, Math.min(frames.length - 1, Math.round(t / Math.max(0.25f, stepTicks))));
                return frames[idx];
            }
            if (isHold(loopModeOverride)) {
                if (elapsedTicks >= totalTicks) {
                    return frames[frames.length - 1];
                }
                float t = Math.max(0f, elapsedTicks);
                int idx = Math.max(0, Math.min(frames.length - 1, Math.round(t / Math.max(0.25f, stepTicks))));
                return frames[idx];
            }
            if (elapsedTicks >= totalTicks) {
                return frames[0];
            }
            float t = Math.max(0f, elapsedTicks);
            int idx = Math.max(0, Math.min(frames.length - 1, Math.round(t / Math.max(0.25f, stepTicks))));
            return frames[idx];
        }
    }

    private static final int MAX_CELL_RADIUS = 16;
    private static final int MAX_ANIM_FRAMES = 96;
    private static final Map<String, ModelLayout> CACHE = new ConcurrentHashMap<>();
    private static final Map<String, AnimatedLayout> ANIM_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, java.util.Set<BlockPos>> SWEPT_CACHE = new ConcurrentHashMap<>();

    private GeoHitboxExtractor() {
    }

    public static void invalidateCache() {
        CACHE.clear();
        ANIM_CACHE.clear();
        SWEPT_CACHE.clear();
        JsonModelHitboxExtractor.invalidateCache();
        CommonGeoAnimSampler.invalidateCache();
        ScriptBlock.invalidateAllCaches();
    }

    /** Возвращает true, если у блока нестандартный (не 1x1x1 полный куб) модельный хитбокс. */
    public static boolean isCustomShaped(@Nullable BlockDefinition def) {
        if (def == null) {
            return false;
        }
        if (def.isGeo()) {
            return true;
        }
        ModelLayout layout = layoutFor(def, Direction.NORTH, 0);
        return layout.originShape() != Shapes.block() || !layout.neighborCells().isEmpty();
    }

    public static ModelLayout layoutFor(@Nullable BlockDefinition def, Direction facing) {
        return layoutFor(def, facing, 0);
    }

    public static ModelLayout layoutFor(@Nullable BlockDefinition def, Direction facing, int roll) {
        if (def == null) {
            return ModelLayout.FULL_BLOCK;
        }
        int r = Math.floorMod(roll, 4);
        if (!def.isGeo()) {
            return JsonModelHitboxExtractor.layoutFor(def, facing, r);
        }
        Direction dir = def.rotatable() ? facing : Direction.NORTH;
        String key = def.geoModel() + "|" + def.geoScale() + "|" + dir.getName() + "|" + r;
        ModelLayout cached = CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        if (readGeoJsonText(def.geoModel()) == null) {
            return ModelLayout.FULL_BLOCK;
        }
        return CACHE.computeIfAbsent(key, k -> computeLayout(def.geoModel(), def.geoScale(), dir, r));
    }

    private static ModelLayout computeLayout(String rawSpec, float scale, Direction facing, int roll) {
        String json = readGeoJsonText(rawSpec);
        if (json == null) {
            return ModelLayout.FULL_BLOCK;
        }
        return computeLayoutFromJson(json, scale, facing, roll, null, 0f);
    }

    private static ModelLayout computeLayoutFromJson(String json, float scale, Direction facing, int roll,
                                                     @Nullable CommonGeoAnimSampler.AnimClip clip, float animTimeSec) {
        try {
            List<AABB> worldBoxes = extractWorldBoxes(json, scale, facing, clip, animTimeSec);
            if (worldBoxes.isEmpty()) {
                return ModelLayout.FULL_BLOCK;
            }
            if (roll != 0) {
                Direction.Axis axis = facing.getAxis().isVertical() ? Direction.Axis.Y : facing.getAxis();
                List<AABB> rolled = new ArrayList<>(worldBoxes.size());
                for (AABB b : worldBoxes) {
                    AABB cur = b;
                    for (int i = 0; i < roll; i++) {
                        cur = ScriptBlockShapes.rollBoxOnce(cur, axis);
                    }
                    rolled.add(cur);
                }
                worldBoxes = rolled;
            }
            return sliceBoxesIntoLayout(worldBoxes, clip != null);
        } catch (Exception e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Ошибка сборки Geo-хитбокса: {}", e.getMessage());
            return ModelLayout.FULL_BLOCK;
        }
    }

    /** Возвращает предзапечённый {@link AnimatedLayout} для конкретной анимации блока (или {@code null}, если клипа нет). */
    @Nullable
    public static AnimatedLayout animatedLayoutFor(@Nullable BlockDefinition def, @Nullable String animName,
                                                   Direction facing, int roll, float speed) {
        if (def == null || !def.isGeo() || !def.hitboxOnAnimate() || animName == null || animName.isBlank()) {
            return null;
        }
        String animSpec = (def.geoAnimation() != null && !def.geoAnimation().isBlank())
                ? def.geoAnimation() : def.geoModel();
        Direction dir = def.rotatable() ? facing : Direction.NORTH;
        int r = Math.floorMod(roll, 4);
        float effSpeed = Math.max(0.05f, speed);
        String key = def.geoModel() + "|" + animSpec + "|" + animName.strip().toLowerCase(Locale.ROOT)
                + "|" + def.geoScale() + "|" + dir.getName() + "|" + r + "|" + Math.round(effSpeed * 100f);
        AnimatedLayout cached = ANIM_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        String json = readGeoJsonText(def.geoModel());
        CommonGeoAnimSampler.AnimFile animFile = CommonGeoAnimSampler.load(animSpec);
        if (json == null || animFile == null) {
            return null;
        }
        CommonGeoAnimSampler.AnimClip clip = animFile.find(animName);
        if (clip == null) {
            return null;
        }
        int totalTicks = Math.max(1, (int) Math.ceil((clip.lengthSec() / effSpeed) * 20.0));
        int frameCount = Math.max(2, Math.min(MAX_ANIM_FRAMES, totalTicks + 1));
        float stepTicks = Math.max(0.25f, totalTicks / (float) Math.max(1, frameCount - 1));
        ModelLayout[] frames = new ModelLayout[frameCount];
        java.util.Set<BlockPos> swept = new java.util.LinkedHashSet<>();
        for (int i = 0; i < frameCount; i++) {
            float rawSec = (i == frameCount - 1)
                    ? clip.lengthSec()
                    : Math.min(clip.lengthSec(), ((i * stepTicks) / 20.0f) * effSpeed);
            ModelLayout ml = computeLayoutFromJson(json, def.geoScale(), dir, r, clip, rawSec);
            frames[i] = ml;
            swept.addAll(ml.neighborCells().keySet());
        }
        AnimatedLayout out = new AnimatedLayout(frames, totalTicks, stepTicks,
                Collections.unmodifiableSet(swept), clip.loop());
        ANIM_CACHE.put(key, out);
        return out;
    }

    /** Объединение всех соседних ячеек по всем клипам модели (для однократной расстановки ScriptGeoColliderBlock). */
    public static java.util.Set<BlockPos> sweptNeighborCellsFor(@Nullable BlockDefinition def, Direction facing, int roll) {
        if (def == null || !def.isGeo() || !def.hitboxOnAnimate()) {
            return layoutFor(def, facing, roll).neighborCells().keySet();
        }
        Direction dir = def.rotatable() ? facing : Direction.NORTH;
        int r = Math.floorMod(roll, 4);
        String key = def.geoModel() + "|" + def.geoAnimation() + "|" + def.geoScale() + "|" + dir.getName() + "|" + r;
        java.util.Set<BlockPos> cached = SWEPT_CACHE.get(key);
        if (cached != null) return cached;

        java.util.Set<BlockPos> union = new java.util.LinkedHashSet<>(layoutFor(def, dir, r).neighborCells().keySet());
        String animSpec = (def.geoAnimation() != null && !def.geoAnimation().isBlank())
                ? def.geoAnimation() : def.geoModel();
        CommonGeoAnimSampler.AnimFile animFile = CommonGeoAnimSampler.load(animSpec);
        if (animFile != null) {
            for (String clipName : animFile.clips().keySet()) {
                AnimatedLayout al = animatedLayoutFor(def, clipName, dir, r, 1.0f);
                if (al != null) {
                    union.addAll(al.sweptNeighbors());
                }
            }
        }
        java.util.Set<BlockPos> imm = Collections.unmodifiableSet(union);
        SWEPT_CACHE.put(key, imm);
        return imm;
    }

    static ModelLayout sliceBoxesIntoLayout(List<AABB> worldBoxes) {
        return sliceBoxesIntoLayout(worldBoxes, false);
    }

    static ModelLayout sliceBoxesIntoLayout(List<AABB> worldBoxes, boolean allowEmptyOriginIfNeighbors) {

        int minCx = 0, maxCx = 0, minCy = 0, maxCy = 0, minCz = 0, maxCz = 0;
        for (AABB b : worldBoxes) {
            minCx = Math.min(minCx, Math.max(-MAX_CELL_RADIUS, (int) Math.floor(b.minX + 0.002)));
            maxCx = Math.max(maxCx, Math.min(MAX_CELL_RADIUS, (int) Math.floor(b.maxX - 0.002)));
            minCy = Math.min(minCy, Math.max(-MAX_CELL_RADIUS, (int) Math.floor(b.minY + 0.002)));
            maxCy = Math.max(maxCy, Math.min(MAX_CELL_RADIUS, (int) Math.floor(b.maxY - 0.002)));
            minCz = Math.min(minCz, Math.max(-MAX_CELL_RADIUS, (int) Math.floor(b.minZ + 0.002)));
            maxCz = Math.max(maxCz, Math.min(MAX_CELL_RADIUS, (int) Math.floor(b.maxZ - 0.002)));
        }

        Map<BlockPos, VoxelShape> neighbors = new LinkedHashMap<>();
        for (int dx = minCx; dx <= maxCx; dx++) {
            for (int dy = minCy; dy <= maxCy; dy++) {
                for (int dz = minCz; dz <= maxCz; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) {
                        continue;
                    }
                    VoxelShape cellShape = sliceCell(worldBoxes, dx, dy, dz);
                    if (!cellShape.isEmpty()) {
                        neighbors.put(new BlockPos(dx, dy, dz), cellShape);
                    }
                }
            }
        }

        VoxelShape origin = sliceCell(worldBoxes, 0, 0, 0);
        if (origin.isEmpty() && !(allowEmptyOriginIfNeighbors && !neighbors.isEmpty())) {
            // Если модель целиком пуста или статичный блок висит в стороне без анимированного проёма — оставляем кликабельный столбик
            origin = Shapes.box(0.25, 0.0, 0.25, 0.75, 0.5, 0.75);
        }
        return new ModelLayout(origin, Collections.unmodifiableMap(neighbors));
    }

    private static VoxelShape sliceCell(List<AABB> boxes, int cx, int cy, int cz) {
        boolean isNeighbor = cx != 0 || cy != 0 || cz != 0;
        double minSpan = isNeighbor ? 0.03 : 0.002;
        List<double[]> clamped = new ArrayList<>();
        for (AABB b : boxes) {
            double x1 = Math.max(0.0, b.minX - cx);
            double y1 = Math.max(0.0, b.minY - cy);
            double z1 = Math.max(0.0, b.minZ - cz);
            double x2 = Math.min(1.0, b.maxX - cx);
            double y2 = Math.min(1.0, b.maxY - cy);
            double z2 = Math.min(1.0, b.maxZ - cz);
            if (x2 - x1 > minSpan && y2 - y1 > minSpan && z2 - z1 > minSpan) {
                if (x1 <= 0.004 && y1 <= 0.004 && z1 <= 0.004 && x2 >= 0.996 && y2 >= 0.996 && z2 >= 0.996) {
                    return Shapes.block();
                }
                clamped.add(new double[]{x1, y1, z1, x2, y2, z2});
            }
        }
        if (clamped.isEmpty()) {
            return Shapes.empty();
        }
        if (clamped.size() <= 16) {
            List<VoxelShape> parts = new ArrayList<>(clamped.size());
            for (double[] c : clamped) {
                double sx1 = Math.max(0.0, Math.min(1.0, Math.round(c[0] * 32.0) / 32.0));
                double sy1 = Math.max(0.0, Math.min(1.0, Math.round(c[1] * 32.0) / 32.0));
                double sz1 = Math.max(0.0, Math.min(1.0, Math.round(c[2] * 32.0) / 32.0));
                double sx2 = Math.max(0.0, Math.min(1.0, Math.round(c[3] * 32.0) / 32.0));
                double sy2 = Math.max(0.0, Math.min(1.0, Math.round(c[4] * 32.0) / 32.0));
                double sz2 = Math.max(0.0, Math.min(1.0, Math.round(c[5] * 32.0) / 32.0));
                if (sx2 - sx1 < 1.0 / 32.0) {
                    sx1 = Math.max(0.0, Math.min(31.0 / 32.0, sx1));
                    sx2 = Math.min(1.0, sx1 + 1.0 / 32.0);
                }
                if (sy2 - sy1 < 1.0 / 32.0) {
                    sy1 = Math.max(0.0, Math.min(31.0 / 32.0, sy1));
                    sy2 = Math.min(1.0, sy1 + 1.0 / 32.0);
                }
                if (sz2 - sz1 < 1.0 / 32.0) {
                    sz1 = Math.max(0.0, Math.min(31.0 / 32.0, sz1));
                    sz2 = Math.min(1.0, sz1 + 1.0 / 32.0);
                }
                parts.add(Shapes.box(sx1, sy1, sz1, sx2, sy2, sz2));
            }
            if (parts.size() == 1) {
                return parts.get(0);
            }
            return Shapes.or(parts.get(0), parts.subList(1, parts.size()).toArray(new VoxelShape[0])).optimize();
        }

        // Высокодетализированная Blockbench-модель (>16 элементов): быстрая 16x16x16 пиксельная вокселизация с 3D greedy-слиянием
        final int res = 16;
        boolean[][][] grid = new boolean[res][res][res];
        int filled = 0;
        for (double[] c : clamped) {
            int ix0 = Math.max(0, Math.min(res - 1, (int) Math.floor(c[0] * res + 0.05)));
            int iy0 = Math.max(0, Math.min(res - 1, (int) Math.floor(c[1] * res + 0.05)));
            int iz0 = Math.max(0, Math.min(res - 1, (int) Math.floor(c[2] * res + 0.05)));
            int ix1 = Math.max(ix0, Math.min(res - 1, (int) Math.ceil(c[3] * res - 0.05) - 1));
            int iy1 = Math.max(iy0, Math.min(res - 1, (int) Math.ceil(c[4] * res - 0.05) - 1));
            int iz1 = Math.max(iz0, Math.min(res - 1, (int) Math.ceil(c[5] * res - 0.05) - 1));
            for (int x = ix0; x <= ix1; x++) {
                for (int y = iy0; y <= iy1; y++) {
                    for (int z = iz0; z <= iz1; z++) {
                        if (!grid[x][y][z]) {
                            grid[x][y][z] = true;
                            filled++;
                        }
                    }
                }
            }
        }
        if (filled == 0) {
            return Shapes.empty();
        }
        if (filled == res * res * res) {
            return Shapes.block();
        }
        List<VoxelShape> merged = new ArrayList<>();
        boolean[][][] used = new boolean[res][res][res];
        for (int y = 0; y < res; y++) {
            for (int z = 0; z < res; z++) {
                for (int x = 0; x < res; x++) {
                    if (!grid[x][y][z] || used[x][y][z]) continue;
                    int xEnd = x + 1;
                    while (xEnd < res && grid[xEnd][y][z] && !used[xEnd][y][z]) xEnd++;
                    int zEnd = z + 1;
                    outerZ:
                    while (zEnd < res) {
                        for (int tx = x; tx < xEnd; tx++) {
                            if (!grid[tx][y][zEnd] || used[tx][y][zEnd]) break outerZ;
                        }
                        zEnd++;
                    }
                    int yEnd = y + 1;
                    outerY:
                    while (yEnd < res) {
                        for (int tz = z; tz < zEnd; tz++) {
                            for (int tx = x; tx < xEnd; tx++) {
                                if (!grid[tx][yEnd][tz] || used[tx][yEnd][tz]) break outerY;
                            }
                        }
                        yEnd++;
                    }
                    for (int ty = y; ty < yEnd; ty++) {
                        for (int tz = z; tz < zEnd; tz++) {
                            for (int tx = x; tx < xEnd; tx++) {
                                used[tx][ty][tz] = true;
                            }
                        }
                    }
                    merged.add(Shapes.box(x / 16.0, y / 16.0, z / 16.0, xEnd / 16.0, yEnd / 16.0, zEnd / 16.0));
                }
            }
        }
        if (merged.size() == 1) {
            return merged.get(0);
        }
        return Shapes.or(merged.get(0), merged.subList(1, merged.size()).toArray(new VoxelShape[0]));
    }

    // ==================== ПАРСИНГ .GEO.JSON И МАТРИЦЫ КОСТЕЙ ====================

    private record RawCube(float[] origin, float[] size, float[] pivot, float[] rot, float inflate) {
    }

    private static final class RawBone {
        final String name;
        @Nullable final String parent;
        final float[] pivot;
        final float[] rot;
        final List<RawCube> cubes = new ArrayList<>();
        final List<RawBone> children = new ArrayList<>();

        RawBone(String name, @Nullable String parent, float[] pivot, float[] rot) {
            this.name = name;
            this.parent = parent;
            this.pivot = pivot;
            this.rot = rot;
        }
    }

    private static List<AABB> extractWorldBoxes(String jsonText, float scale, Direction facing,
                                                @Nullable CommonGeoAnimSampler.AnimClip clip, float animTimeSec) {
        List<AABB> out = new ArrayList<>();
        try {
            JsonObject root = JsonParser.parseString(jsonText).getAsJsonObject();
            JsonArray geos = root.getAsJsonArray("minecraft:geometry");
            if (geos == null || geos.isEmpty()) {
                return out;
            }
            JsonObject geo = geos.get(0).getAsJsonObject();
            JsonArray bonesArr = geo.getAsJsonArray("bones");
            if (bonesArr == null || bonesArr.isEmpty()) {
                return out;
            }

            Map<String, RawBone> byName = new LinkedHashMap<>();
            for (JsonElement el : bonesArr) {
                if (!el.isJsonObject()) continue;
                JsonObject bo = el.getAsJsonObject();
                String name = bo.has("name") ? bo.get("name").getAsString() : ("bone_" + byName.size());
                String parent = bo.has("parent") && bo.get("parent").isJsonPrimitive() ? bo.get("parent").getAsString() : null;
                float[] pivot = vec3(bo.get("pivot"));
                float[] rot = vec3(bo.get("rotation"));
                RawBone rb = new RawBone(name, parent, pivot, rot);
                JsonArray cubesArr = bo.getAsJsonArray("cubes");
                if (cubesArr != null) {
                    for (JsonElement cel : cubesArr) {
                        if (!cel.isJsonObject()) continue;
                        JsonObject co = cel.getAsJsonObject();
                        float[] origin = vec3(co.get("origin"));
                        float[] size = vec3(co.get("size"));
                        float[] cPivot = co.has("pivot") ? vec3(co.get("pivot")) : pivot;
                        float[] cRot = vec3(co.get("rotation"));
                        float inflate = co.has("inflate") && co.get("inflate").isJsonPrimitive() ? co.get("inflate").getAsFloat() : 0f;
                        rb.cubes.add(new RawCube(origin, size, cPivot, cRot, inflate));
                    }
                }
                byName.put(name, rb);
            }

            List<RawBone> roots = new ArrayList<>();
            for (RawBone b : byName.values()) {
                if (b.parent != null && byName.containsKey(b.parent)) {
                    byName.get(b.parent).children.add(b);
                } else {
                    roots.add(b);
                }
            }

            Matrix4f base = new Matrix4f();
            base.translate(0.5f, 0f, 0.5f);
            float yDeg = switch (facing) {
                case SOUTH -> 180f;
                case WEST -> 90f;
                case EAST -> -90f;
                default -> 0f;
            };
            if (yDeg != 0f) {
                base.rotateY((float) Math.toRadians(yDeg));
            }
            if (facing == Direction.UP) {
                base.rotateX((float) Math.toRadians(90f));
            } else if (facing == Direction.DOWN) {
                base.rotateX((float) Math.toRadians(-90f));
            }
            if (scale != 1.0f) {
                base.scale(scale, scale, scale);
            }

            for (RawBone rootBone : roots) {
                collectBoneBoxes(rootBone, base, out, clip, animTimeSec);
            }
        } catch (Exception e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Ошибка расчёта Geo-хитбокса: {}", e.getMessage());
        }
        return out;
    }

    private static void collectBoneBoxes(RawBone bone, Matrix4f parentMat, List<AABB> out,
                                         @Nullable CommonGeoAnimSampler.AnimClip clip, float animTimeSec) {
        Matrix4f m = new Matrix4f(parentMat);
        float animRx = 0f, animRy = 0f, animRz = 0f;
        float animPx = 0f, animPy = 0f, animPz = 0f;
        float animSx = 1f, animSy = 1f, animSz = 1f;
        if (clip != null) {
            CommonGeoAnimSampler.BoneTrack track = clip.findBone(bone.name);
            if (track != null) {
                CommonGeoAnimSampler.BonePose bp = track.sample(animTimeSec);
                animRx = bp.rx(); animRy = bp.ry(); animRz = bp.rz();
                animPx = bp.px(); animPy = bp.py(); animPz = bp.pz();
                animSx = bp.sx(); animSy = bp.sy(); animSz = bp.sz();
            }
        }
        if (animPx != 0f || animPy != 0f || animPz != 0f) {
            m.translate(-animPx / 16f, animPy / 16f, animPz / 16f);
        }
        float px = -bone.pivot[0] / 16f;
        float py = bone.pivot[1] / 16f;
        float pz = bone.pivot[2] / 16f;
        m.translate(px, py, pz);
        float totRz = bone.rot[2] + animRz;
        float totRy = bone.rot[1] + animRy;
        float totRx = bone.rot[0] + animRx;
        if (totRz != 0f) m.rotateZ((float) Math.toRadians(totRz));
        if (totRy != 0f) m.rotateY((float) Math.toRadians(-totRy));
        if (totRx != 0f) m.rotateX((float) Math.toRadians(-totRx));
        if (animSx != 1f || animSy != 1f || animSz != 1f) {
            m.scale(animSx, animSy, animSz);
        }
        m.translate(-px, -py, -pz);

        for (RawCube c : bone.cubes) {
            Matrix4f cm = new Matrix4f(m);
            if (c.rot[0] != 0f || c.rot[1] != 0f || c.rot[2] != 0f) {
                float cpx = -c.pivot[0] / 16f;
                float cpy = c.pivot[1] / 16f;
                float cpz = c.pivot[2] / 16f;
                cm.translate(cpx, cpy, cpz);
                if (c.rot[2] != 0f) cm.rotateZ((float) Math.toRadians(c.rot[2]));
                if (c.rot[1] != 0f) cm.rotateY((float) Math.toRadians(-c.rot[1]));
                if (c.rot[0] != 0f) cm.rotateX((float) Math.toRadians(-c.rot[0]));
                cm.translate(-cpx, -cpy, -cpz);
            }
            float inf = c.inflate;
            float x1 = -(c.origin[0] + c.size[0] + inf) / 16f;
            float x2 = -(c.origin[0] - inf) / 16f;
            float y1 = (c.origin[1] - inf) / 16f;
            float y2 = (c.origin[1] + c.size[1] + inf) / 16f;
            float z1 = (c.origin[2] - inf) / 16f;
            float z2 = (c.origin[2] + c.size[2] + inf) / 16f;
            // Плоские 2D-стенки/панели (size == 0) в Blockbench должны иметь минимальную толщину хитбокса
            if (Math.abs(x2 - x1) < 0.004f) { float mid = 0.5f * (x1 + x2); x1 = mid - 0.015f; x2 = mid + 0.015f; }
            if (Math.abs(y2 - y1) < 0.004f) { float mid = 0.5f * (y1 + y2); y1 = mid - 0.015f; y2 = mid + 0.015f; }
            if (Math.abs(z2 - z1) < 0.004f) { float mid = 0.5f * (z1 + z2); z1 = mid - 0.015f; z2 = mid + 0.015f; }

            float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
            Vector4f v = new Vector4f();
            for (int ix = 0; ix < 2; ix++) {
                float vx = ix == 0 ? x1 : x2;
                for (int iy = 0; iy < 2; iy++) {
                    float vy = iy == 0 ? y1 : y2;
                    for (int iz = 0; iz < 2; iz++) {
                        float vz = iz == 0 ? z1 : z2;
                        v.set(vx, vy, vz, 1f).mul(cm);
                        if (v.x < minX) minX = v.x;
                        if (v.y < minY) minY = v.y;
                        if (v.z < minZ) minZ = v.z;
                        if (v.x > maxX) maxX = v.x;
                        if (v.y > maxY) maxY = v.y;
                        if (v.z > maxZ) maxZ = v.z;
                    }
                }
            }
            if (maxX - minX > 1e-4f && maxY - minY > 1e-4f && maxZ - minZ > 1e-4f) {
                out.add(new AABB(minX, minY, minZ, maxX, maxY, maxZ));
            }
        }

        for (RawBone child : bone.children) {
            collectBoneBoxes(child, m, out, clip, animTimeSec);
        }
    }

    private static float[] vec3(@Nullable JsonElement el) {
        if (el == null || !el.isJsonArray()) {
            return new float[]{0f, 0f, 0f};
        }
        JsonArray arr = el.getAsJsonArray();
        return new float[]{
                arr.size() > 0 && arr.get(0).isJsonPrimitive() ? arr.get(0).getAsFloat() : 0f,
                arr.size() > 1 && arr.get(1).isJsonPrimitive() ? arr.get(1).getAsFloat() : 0f,
                arr.size() > 2 && arr.get(2).isJsonPrimitive() ? arr.get(2).getAsFloat() : 0f
        };
    }

    @Nullable
    private static String readGeoJsonText(String rawSpec) {
        String key = rawSpec.strip().toLowerCase(Locale.ROOT);
        String ns = ScriptCraft.MODID;
        String path = key;
        int colon = key.indexOf(':');
        if (colon >= 0) {
            ns = key.substring(0, colon).strip();
            path = key.substring(colon + 1).strip();
        }
        if (path.endsWith(".geo.json")) path = path.substring(0, path.length() - ".geo.json".length());
        else if (path.endsWith(".json")) path = path.substring(0, path.length() - ".json".length());
        if (path.startsWith("geo/")) path = path.substring(4);

        String[] candidates = {
                "geo/" + path + ".geo.json",
                "geo/block/" + path + ".geo.json",
                "geo/" + path + ".json",
                path + ".geo.json"
        };

        for (String rel : candidates) {
            if (com.scriptcraft.resources.ClientResourceVault.isProtectedMode()) {
                String txt = com.scriptcraft.resources.ClientResourceVault.readStringUnderAssets(ns + "/" + rel);
                if (txt != null) return txt;
            }
            for (Path root : new Path[]{ModPaths.resources().resolve("assets"), ModPaths.cacheAssets()}) {
                Path p = com.scriptcraft.resources.ResourceIndex.resolveCaseInsensitive(root, ns + "/" + rel);
                if (p != null && Files.isRegularFile(p)) {
                    try {
                        return Files.readString(p, StandardCharsets.UTF_8);
                    } catch (Exception ignored) {
                    }
                }
            }
            String cp = "/scriptcraft_defaults/resources/assets/" + ns + "/" + rel;
            try (InputStream is = ScriptCraft.class.getResourceAsStream(cp)) {
                if (is != null) {
                    return new String(is.readAllBytes(), StandardCharsets.UTF_8);
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }
}
