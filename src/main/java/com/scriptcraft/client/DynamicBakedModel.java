package com.scriptcraft.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.registry.JsonModelHitboxExtractor;
import com.scriptcraft.registry.ScriptBlock;
import com.scriptcraft.registry.ScriptBlockEntity;
import com.scriptcraft.registry.ScriptBlockShapes;
import com.scriptcraft.script.parser.BlockDefinition;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockElementFace;
import net.minecraft.client.renderer.block.model.BlockElementRotation;
import net.minecraft.client.renderer.block.model.BlockFaceUV;
import net.minecraft.client.renderer.block.model.FaceBakery;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.BlockModelRotation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.ChunkRenderTypeSet;
import net.minecraftforge.client.model.IDynamicBakedModel;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Высокопроизводительная динамическая модель для блоков-хамелеонов (dynamic: true) и соединяющихся панелей (shape: pane).
 * Работает прямо в чанк-меше с полным Ambient Occlusion, face culling и поддержкой любых форм (cube, slab, stairs,
 * vertical_slab, pane, slope и кастомных hitbox)!
 * Если блок не замаскирован (и не является динамической панелью с соседями), с нулевыми накладными расходами
 * делегирует вызов базовой запечённой модели.
 */
@OnlyIn(Dist.CLIENT)
public final class DynamicBakedModel implements IDynamicBakedModel {
    private static final FaceBakery FACE_BAKERY = new FaceBakery();
    @SuppressWarnings("removal")
    private static final ResourceLocation MODEL_LOC = new ResourceLocation(ScriptCraft.MODID, "dynamic_mimic");
    private static final ChunkRenderTypeSet SOLID = ChunkRenderTypeSet.of(RenderType.solid());
    private static final ChunkRenderTypeSet CUTOUT = ChunkRenderTypeSet.of(RenderType.cutout());
    private static final ChunkRenderTypeSet TRANSLUCENT = ChunkRenderTypeSet.of(RenderType.translucent());
    private static final ChunkRenderTypeSet CUTOUT_AND_TRANSLUCENT = ChunkRenderTypeSet.of(RenderType.cutout(), RenderType.translucent());
    private static final double FACE_EPS = 1.0E-4D;
    /** Общий допуск подтяжки микро-дрейфа Blockbench (0.032 px -> ловит ±0.00377 / 0.025 / 15.975, не схлопывая 0.05px пластины). */
    private static final float BOUNDARY_SNAP_EPS = 0.002f;
    /** Допуск подтяжки внешних граней по их выходной нормали (0.072 px -> ловит 15.95 / 16.05 на лицевой стороне, не трогая обратную). */
    private static final float OUTER_FACE_SNAP_EPS = 0.0045f;
    private static final int CACHE_LIMIT = 2048;

    private record CacheKey(
            BlockState state,
            @Nullable BlockState s0, @Nullable BlockState s1, @Nullable BlockState s2,
            @Nullable BlockState s3, @Nullable BlockState s4, @Nullable BlockState s5,
            @Nullable BlockState b0, @Nullable BlockState b1, @Nullable BlockState b2,
            @Nullable BlockState b3, @Nullable BlockState b4, @Nullable BlockState b5,
            int splitPack, int srcPack, int srcPack2, int paneMask, int roll, int textureTurns
    ) {
        @Nullable
        BlockState faceSource(int i) {
            return switch (i) {
                case 0 -> s0; case 1 -> s1; case 2 -> s2;
                case 3 -> s3; case 4 -> s4; default -> s5;
            };
        }

        @Nullable
        BlockState faceSource2(int i) {
            return switch (i) {
                case 0 -> b0; case 1 -> b1; case 2 -> b2;
                case 3 -> b3; case 4 -> b4; default -> b5;
            };
        }

        byte faceSplitMode(int i) {
            return (byte) ((splitPack >>> (i * 2)) & 3);
        }

        int faceSrcDir(int i) {
            int raw = (srcPack >>> (i * 4)) & 0xF;
            return raw == 15 ? -1 : raw;
        }

        int faceSrcDir2(int i) {
            int raw = (srcPack2 >>> (i * 4)) & 0xF;
            return raw == 15 ? -1 : raw;
        }
    }

    private record RollKey(BlockState state, int roll) {
    }

    private final BakedModel base;
    private final Map<CacheKey, QuadGroup> quadCache = new ConcurrentHashMap<>();
    private final Map<RollKey, QuadGroup> rolledBaseCache = new ConcurrentHashMap<>();
    private volatile int localCacheGen = -1;

    public DynamicBakedModel(BakedModel base) {
        this.base = base;
    }

    private void syncCacheGeneration() {
        int gen = ScriptBlock.cacheGeneration();
        if (this.localCacheGen != gen) {
            this.quadCache.clear();
            this.rolledBaseCache.clear();
            this.localCacheGen = gen;
        }
    }

    public BakedModel unwrapBase() {
        return base instanceof DynamicBakedModel dm ? dm.unwrapBase() : base;
    }

    private static CacheKey buildCacheKey(BlockState state, ModelData data, boolean isPane, int paneMask, int roll) {
        String mimicId = data.get(ScriptBlockEntity.MIMIC_BLOCK);
        Integer baseFaceObj = data.get(ScriptBlockEntity.MIMIC_FACE);
        int baseFace = baseFaceObj != null ? baseFaceObj : -1;
        BlockState baseSrc = resolveSourceState(mimicId);
        String[] fIds = data.get(ScriptBlockEntity.FACE_MIMICS);
        int[] fSrcs = data.get(ScriptBlockEntity.FACE_MIMIC_SRC);
        byte[] fSplits = data.get(ScriptBlockEntity.FACE_SPLIT);
        String[] fIds2 = data.get(ScriptBlockEntity.FACE_MIMICS_2);
        int[] fSrcs2 = data.get(ScriptBlockEntity.FACE_MIMIC_SRC_2);

        BlockState[] fs = new BlockState[6];
        BlockState[] fs2 = new BlockState[6];
        int splitPack = 0, srcPack = 0, srcPack2 = 0;
        boolean any = false;
        for (int i = 0; i < 6; i++) {
            byte sp = (fSplits != null && i < fSplits.length) ? fSplits[i] : ScriptBlockEntity.SPLIT_NONE;
            if (sp != ScriptBlockEntity.SPLIT_H && sp != ScriptBlockEntity.SPLIT_V) sp = ScriptBlockEntity.SPLIT_NONE;
            splitPack |= ((sp & 3) << (i * 2));

            BlockState src = null;
            int sf = -1;
            if (fIds != null && i < fIds.length && fIds[i] != null && !fIds[i].isEmpty()) {
                src = resolveSourceState(fIds[i]);
                sf = (fSrcs != null && i < fSrcs.length) ? fSrcs[i] : -1;
            }
            if (src == null) {
                src = baseSrc;
                sf = baseFace;
            }
            if (src == null && isPane) {
                src = state;
                sf = -1;
            }
            fs[i] = src;
            if (src != null) any = true;
            srcPack |= (((sf >= 0 && sf <= 5) ? sf : 15) << (i * 4));

            BlockState src2 = null;
            int sf2 = -1;
            if (sp != ScriptBlockEntity.SPLIT_NONE) {
                if (fIds2 != null && i < fIds2.length && fIds2[i] != null && !fIds2[i].isEmpty()) {
                    src2 = resolveSourceState(fIds2[i]);
                    sf2 = (fSrcs2 != null && i < fSrcs2.length) ? fSrcs2[i] : -1;
                }
                if (src2 == null) {
                    src2 = baseSrc;
                    sf2 = baseFace;
                }
                if (src2 != null) any = true;
            }
            fs2[i] = src2;
            srcPack2 |= (((sf2 >= 0 && sf2 <= 5) ? sf2 : 15) << (i * 4));
        }
        if (!any) return null;
        Integer turns = data.get(ScriptBlockEntity.TEXTURE_TURNS_PROP);
        return new CacheKey(state,
                fs[0], fs[1], fs[2], fs[3], fs[4], fs[5],
                fs2[0], fs2[1], fs2[2], fs2[3], fs2[4], fs2[5],
                splitPack, srcPack, srcPack2, isPane ? paneMask : 0, roll, turns == null ? 0 : turns);
    }

    @NotNull
    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, @NotNull RandomSource rand,
                                    @NotNull ModelData data, @Nullable RenderType renderType) {
        if (state == null || !(state.getBlock() instanceof ScriptBlock sb)) {
            return base.getQuads(state, side, rand, data, renderType);
        }
        syncCacheGeneration();
        boolean isPane = sb.isPaneFast();
        BlockDefinition def = sb.fastDefinition();
        boolean needsQuadFix = def != null && !def.isGeo() && BlockDefinition.SHAPE_CUBE.equals(def.shape())
                && (!def.customModel().isEmpty() || Boolean.FALSE.equals(def.full()));
        if (data == ModelData.EMPTY && !isPane) {
            if (!needsQuadFix) {
                return base.getQuads(state, side, rand, data, renderType);
            }
            if (rolledBaseCache.size() > CACHE_LIMIT) {
                rolledBaseCache.clear();
            }
            QuadGroup snapped = rolledBaseCache.computeIfAbsent(new RollKey(state, 0),
                    k -> buildRolledBase(def, k.state, 0, rand, ModelData.EMPTY));
            return snapped.get(side);
        }
        Integer paneMaskObj = data.get(ScriptBlockEntity.PANE_MASK);
        int paneMask = paneMaskObj != null ? paneMaskObj : (2 | 8);

        Integer rollObj = data.get(ScriptBlockEntity.ROLL_PROP);
        int roll = rollObj != null ? Math.floorMod(rollObj, 4) : 0;

        CacheKey key = buildCacheKey(state, data, isPane, paneMask, roll);
        if (key == null) {
            if (roll == 0 && !needsQuadFix) {
                return base.getQuads(state, side, rand, data, renderType);
            }
            if (rolledBaseCache.size() > CACHE_LIMIT) {
                rolledBaseCache.clear();
            }
            QuadGroup rolledGroup = rolledBaseCache.computeIfAbsent(new RollKey(state, roll),
                    k -> buildRolledBase(def, k.state, k.roll, rand, data));
            return rolledGroup.get(side);
        }

        if (renderType != null && !getRenderTypes(state, rand, data).contains(renderType)) {
            return List.of();
        }

        if (quadCache.size() > CACHE_LIMIT) {
            quadCache.clear();
        }
        QuadGroup group = quadCache.computeIfAbsent(key, k -> buildQuads(def, k, isPane, rand));
        return group.get(side, renderType);
    }

    @Nullable
    private static BlockState resolveSourceState(@Nullable String mimicId) {
        if (mimicId == null || mimicId.isEmpty()) {
            return null;
        }
        ResourceLocation rl = ResourceLocation.tryParse(mimicId.strip().toLowerCase(java.util.Locale.ROOT));
        if (rl == null) {
            return null;
        }
        Block b = ForgeRegistries.BLOCKS.getValue(rl);
        if (b == null || b == Blocks.AIR) {
            return null;
        }
        return b.defaultBlockState();
    }

    private QuadGroup buildRolledBase(@Nullable BlockDefinition def, BlockState state, int roll,
                                      RandomSource rand, ModelData data) {
        QuadGroup group = new QuadGroup();
        Direction.Axis axis = ScriptBlockShapes.rollAxis(state, def);
        for (Direction side : Direction.values()) {
            Direction rotatedSide = roll != 0 ? rotateDirByAxis(side, axis, roll) : side;
            for (BakedQuad q : base.getQuads(state, side, rand, data, null)) {
                BakedQuad out = roll != 0 ? transformQuad(q, null, axis, roll) : snapQuadBoundaries(q);
                group.add(rotatedSide, out);
            }
        }
        for (BakedQuad q : base.getQuads(state, null, rand, data, null)) {
            BakedQuad out = roll != 0 ? transformQuad(q, null, axis, roll) : snapQuadBoundaries(q);
            group.add(null, out);
        }
        group.freeze();
        return group;
    }

    private boolean isTranslucentSource(@Nullable BlockDefinition def, BlockState state, @Nullable BlockState src, RandomSource rand) {
        if (def != null && BlockDefinition.RENDER_TRANSLUCENT.equals(def.render())) {
            return true;
        }
        if (src == null || src == state) {
            ChunkRenderTypeSet baseTypes = base.getRenderTypes(state, rand, ModelData.EMPTY);
            return baseTypes.contains(RenderType.translucent());
        }
        BakedModel m = Minecraft.getInstance().getBlockRenderer().getBlockModel(src);
        return m.getRenderTypes(src, rand, ModelData.EMPTY).contains(RenderType.translucent());
    }

    private QuadGroup buildQuads(@Nullable BlockDefinition def, CacheKey key, boolean isPane, RandomSource rand) {
        BlockState state = key.state;
        int paneMask = key.paneMask;
        int roll = key.roll;
        TextureAtlasSprite[] sprites = new TextureAtlasSprite[6];
        TextureAtlasSprite[] sprites2 = new TextureAtlasSprite[6];
        byte[] faceSplit = new byte[6];
        boolean[] faceTranslucent = new boolean[6];
        boolean[] faceTranslucent2 = new boolean[6];
        boolean anyTranslucent = false, anyOpaque = false;
        for (Direction d : Direction.values()) {
            int di = d.get3DDataValue();
            byte spMode = key.faceSplitMode(di);
            faceSplit[di] = spMode;
            BlockState fSrc = key.faceSource(di);
            int forcedIdx = key.faceSrcDir(di);
            Direction srcDir = (forcedIdx >= 0 && forcedIdx <= 5) ? Direction.from3DDataValue(forcedIdx) : d;
            sprites[di] = fSrc == null ? null : (fSrc == state ? base.getParticleIcon() : resolveSprite(fSrc, srcDir));
            boolean tr = isTranslucentSource(def, state, fSrc, rand);
            faceTranslucent[di] = tr;
            if (tr) anyTranslucent = true; else anyOpaque = true;

            if (spMode != ScriptBlockEntity.SPLIT_NONE) {
                BlockState fSrc2 = key.faceSource2(di);
                int forcedIdx2 = key.faceSrcDir2(di);
                Direction srcDir2 = (forcedIdx2 >= 0 && forcedIdx2 <= 5) ? Direction.from3DDataValue(forcedIdx2) : d;
                sprites2[di] = fSrc2 == null ? null : (fSrc2 == state ? base.getParticleIcon() : resolveSprite(fSrc2, srcDir2));
                boolean tr2 = isTranslucentSource(def, state, fSrc2, rand);
                faceTranslucent2[di] = tr2;
                if (tr2) anyTranslucent = true; else anyOpaque = true;
            } else {
                sprites2[di] = null;
                faceTranslucent2[di] = tr;
            }
        }
        boolean splitLayers = anyTranslucent && anyOpaque;

        // Если у динамического блока есть собственная JSON-модель (в т.ч. треугольные клинья и детали с углами),
        // берём запечённые квады base и перетягиваем текстуру (включая точный разрез квадов пополам при splitMode != 0!).
        if (!isPane && def != null && !def.isGeo() && !def.customModel().isEmpty()
                && BlockDefinition.SHAPE_CUBE.equals(def.shape())) {
            return buildRetexturedBase(def, key, sprites, sprites2, faceSplit, faceTranslucent, faceTranslucent2, splitLayers);
        }

        VoxelShape shape = isPane
                ? ScriptBlockShapes.getPaneShapeByMask(paneMask)
                : state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty());
        if (roll != 0 && !isPane) {
            shape = ScriptBlockShapes.rollAround(shape, ScriptBlockShapes.rollAxis(state, def), roll);
        }
        List<AABB> boxes = shape.toAabbs();
        QuadGroup group = new QuadGroup(splitLayers, key.textureTurns);
        if (boxes.isEmpty()) {
            group.freeze();
            return group;
        }

        TextureAtlasSprite fallbackBaseSprite = base.getParticleIcon();
        for (AABB box : boxes) {
            float x1 = (float) (box.minX * 16.0D);
            float y1 = (float) (box.minY * 16.0D);
            float z1 = (float) (box.minZ * 16.0D);
            float x2 = (float) (box.maxX * 16.0D);
            float y2 = (float) (box.maxY * 16.0D);
            float z2 = (float) (box.maxZ * 16.0D);

            for (Direction dir : Direction.values()) {
                if (isInternalFace(box, dir, boxes)) {
                    continue;
                }
                int di = dir.get3DDataValue();
                byte spMode = faceSplit[di];
                Direction cull = cullFace(dir, box);
                if (spMode == ScriptBlockEntity.SPLIT_NONE) {
                    TextureAtlasSprite sprite = sprites[di] != null ? sprites[di] : fallbackBaseSprite;
                    if (sprite == null) continue;
                    bakeBoxFace(group, dir, cull, x1, y1, z1, x2, y2, z2, sprite, faceTranslucent[di]);
                } else {
                    TextureAtlasSprite sp0 = sprites[di] != null ? sprites[di] : fallbackBaseSprite;
                    TextureAtlasSprite sp1 = sprites2[di] != null ? sprites2[di] : fallbackBaseSprite;
                    Direction.Axis ax = ScriptBlockEntity.splitAxis(dir, spMode);
                    float aMin = ax == Direction.Axis.X ? x1 : (ax == Direction.Axis.Y ? y1 : z1);
                    float aMax = ax == Direction.Axis.X ? x2 : (ax == Direction.Axis.Y ? y2 : z2);
                    if (aMax <= 8.001f) {
                        if (sp0 != null) bakeBoxFace(group, dir, cull, x1, y1, z1, x2, y2, z2, sp0, faceTranslucent[di]);
                    } else if (aMin >= 7.999f) {
                        if (sp1 != null) bakeBoxFace(group, dir, cull, x1, y1, z1, x2, y2, z2, sp1, faceTranslucent2[di]);
                    } else {
                        // Режем грань ровно по координате 8.0 (0.5 блока) на две пиксельно-точные половинки!
                        if (sp0 != null) {
                            bakeBoxFace(group, dir, cull, x1, y1, z1,
                                    ax == Direction.Axis.X ? 8.0f : x2,
                                    ax == Direction.Axis.Y ? 8.0f : y2,
                                    ax == Direction.Axis.Z ? 8.0f : z2,
                                    sp0, faceTranslucent[di]);
                        }
                        if (sp1 != null) {
                            bakeBoxFace(group, dir, cull,
                                    ax == Direction.Axis.X ? 8.0f : x1,
                                    ax == Direction.Axis.Y ? 8.0f : y1,
                                    ax == Direction.Axis.Z ? 8.0f : z1,
                                    x2, y2, z2,
                                    sp1, faceTranslucent2[di]);
                        }
                    }
                }
            }
        }
        addRotatedElements(group, def, state, roll, sprites, fallbackBaseSprite, faceTranslucent);
        group.freeze();
        return group;
    }

    private static void bakeBoxFace(QuadGroup group, Direction dir, @Nullable Direction cull,
                                    float x1, float y1, float z1, float x2, float y2, float z2,
                                    TextureAtlasSprite sprite, boolean translucent) {
        Vector3f from = new Vector3f(x1, y1, z1);
        Vector3f to = new Vector3f(x2, y2, z2);
        float[] uv = faceUv(dir, x1, y1, z1, x2, y2, z2);
        BlockElementFace elemFace = new BlockElementFace(cull, -1, "", new BlockFaceUV(uv, 0));
        BakedQuad quad = FACE_BAKERY.bakeQuad(from, to, elemFace, sprite, dir, BlockModelRotation.X0_Y0, null, true, MODEL_LOC);
        group.add(cull, quad, translucent, dir);
    }

    private QuadGroup buildRetexturedBase(@Nullable BlockDefinition def, CacheKey key,
                                          TextureAtlasSprite[] sprites, TextureAtlasSprite[] sprites2,
                                          byte[] faceSplit, boolean[] faceTranslucent, boolean[] faceTranslucent2,
                                          boolean splitLayers) {
        BlockState state = key.state;
        int roll = key.roll;
        QuadGroup group = new QuadGroup(splitLayers, key.textureTurns);
        Direction.Axis rollAxis = ScriptBlockShapes.rollAxis(state, def);
        RandomSource rand = RandomSource.create(42L);
        for (Direction side : Direction.values()) {
            Direction outSide = rotateDirByAxis(side, rollAxis, roll);
            int di = outSide.get3DDataValue();
            for (BakedQuad q : base.getQuads(state, side, rand, ModelData.EMPTY, null)) {
                emitPossiblySplitQuad(group, outSide, outSide, q, rollAxis, roll,
                        faceSplit[di], sprites[di], sprites2[di], faceTranslucent[di], faceTranslucent2[di]);
            }
        }
        for (BakedQuad q : base.getQuads(state, null, rand, ModelData.EMPTY, null)) {
            Direction qDir = computeSmartFacingAfterRoll(q, rollAxis, roll);
            int di = qDir.get3DDataValue();
            emitPossiblySplitQuad(group, null, qDir, q, rollAxis, roll,
                    faceSplit[di], sprites[di], sprites2[di], faceTranslucent[di], faceTranslucent2[di]);
        }
        group.freeze();
        return group;
    }

    private static void emitPossiblySplitQuad(QuadGroup group, @Nullable Direction cullSide, Direction worldFaceDir,
                                              BakedQuad rawQuad, Direction.Axis rollAxis, int roll,
                                              byte spMode, @Nullable TextureAtlasSprite sp0, @Nullable TextureAtlasSprite sp1,
                                              boolean tr0, boolean tr1) {
        if (spMode == ScriptBlockEntity.SPLIT_NONE) {
            BakedQuad outQ = sp0 != null
                    ? retextureQuad(rawQuad, sp0, rollAxis, roll)
                    : (roll != 0 ? transformQuad(rawQuad, null, rollAxis, roll) : snapQuadBoundaries(rawQuad));
            group.add(cullSide, outQ, tr0, sp0 != null ? worldFaceDir : null);
            return;
        }
        // Переводим в мировое пространство блока (с учётом roll), режем плоскостью coord == 0.5 и красим каждую половину!
        BakedQuad positioned = roll != 0 ? transformQuad(rawQuad, null, rollAxis, roll) : snapQuadBoundaries(rawQuad);
        Direction.Axis ax = ScriptBlockEntity.splitAxis(worldFaceDir, spMode);
        int axisIdx = ax == Direction.Axis.X ? 0 : (ax == Direction.Axis.Y ? 1 : 2);
        int[] v = positioned.getVertices();
        float minA = Float.POSITIVE_INFINITY, maxA = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < 4; i++) {
            float c = Float.intBitsToFloat(v[i * 8 + axisIdx]);
            if (c < minA) minA = c;
            if (c > maxA) maxA = c;
        }
        if (maxA <= 0.5005f) {
            group.add(cullSide, sp0 != null ? retextureQuad(positioned, sp0, rollAxis, 0) : positioned, tr0, sp0 != null ? worldFaceDir : null);
        } else if (minA >= 0.4995f) {
            group.add(cullSide, sp1 != null ? retextureQuad(positioned, sp1, rollAxis, 0) : positioned, tr1, sp1 != null ? worldFaceDir : null);
        } else {
            BakedQuad q0 = clipQuadAtHalf(positioned, axisIdx, true);
            if (q0 != null) {
                group.add(cullSide, sp0 != null ? retextureQuad(q0, sp0, rollAxis, 0) : q0, tr0, sp0 != null ? worldFaceDir : null);
            }
            BakedQuad q1 = clipQuadAtHalf(positioned, axisIdx, false);
            if (q1 != null) {
                group.add(cullSide, sp1 != null ? retextureQuad(q1, sp1, rollAxis, 0) : q1, tr1, sp1 != null ? worldFaceDir : null);
            }
        }
    }

    /** Точное отсечение 4-вершинного BakedQuad плоскостью coord == 0.5 (алгоритм Сазерленда–Ходжмана с интерполяцией UV/света). */
    @Nullable
    private static BakedQuad clipQuadAtHalf(BakedQuad src, int axisIdx, boolean keepLower) {
        int[] sv = src.getVertices();
        // Вершины: x, y, z, color, u, v, light, normal
        float[][] in = new float[4][6]; // x, y, z, u, v, lightFrac
        int[] colors = new int[4];
        int[] lights = new int[4];
        int[] norms = new int[4];
        for (int i = 0; i < 4; i++) {
            int o = i * 8;
            in[i][0] = Float.intBitsToFloat(sv[o]);
            in[i][1] = Float.intBitsToFloat(sv[o + 1]);
            in[i][2] = Float.intBitsToFloat(sv[o + 2]);
            colors[i] = sv[o + 3];
            in[i][3] = Float.intBitsToFloat(sv[o + 4]);
            in[i][4] = Float.intBitsToFloat(sv[o + 5]);
            lights[i] = sv[o + 6];
            norms[i] = sv[o + 7];
        }
        List<float[]> outPosUv = new ArrayList<>(5);
        List<int[]> outMeta = new ArrayList<>(5); // [color, light, norm]
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) & 3;
            float[] a = in[i], b = in[j];
            float da = keepLower ? (0.5f - a[axisIdx]) : (a[axisIdx] - 0.5f);
            float db = keepLower ? (0.5f - b[axisIdx]) : (b[axisIdx] - 0.5f);
            boolean aIn = da >= -1e-5f;
            boolean bIn = db >= -1e-5f;
            if (aIn) {
                outPosUv.add(a);
                outMeta.add(new int[]{colors[i], lights[i], norms[i]});
            }
            if (aIn != bIn) {
                float denom = (a[axisIdx] - b[axisIdx]);
                float t = Math.abs(denom) > 1e-6f ? Math.max(0f, Math.min(1f, (a[axisIdx] - 0.5f) / denom)) : 0.5f;
                float[] inter = new float[6];
                for (int k = 0; k < 5; k++) {
                    inter[k] = a[k] + (b[k] - a[k]) * t;
                }
                inter[axisIdx] = 0.5f;
                outPosUv.add(inter);
                outMeta.add(new int[]{colors[i], lights[i], norms[i]});
            }
        }
        if (outPosUv.size() < 3) return null;
        int[] nv = new int[32];
        for (int i = 0; i < 4; i++) {
            int idx = Math.min(i, outPosUv.size() - 1);
            float[] p = outPosUv.get(idx);
            int[] m = outMeta.get(idx);
            int o = i * 8;
            nv[o] = Float.floatToRawIntBits(p[0]);
            nv[o + 1] = Float.floatToRawIntBits(p[1]);
            nv[o + 2] = Float.floatToRawIntBits(p[2]);
            nv[o + 3] = m[0];
            nv[o + 4] = Float.floatToRawIntBits(p[3]);
            nv[o + 5] = Float.floatToRawIntBits(p[4]);
            nv[o + 6] = m[1];
            nv[o + 7] = m[2];
        }
        return new BakedQuad(nv, src.getTintIndex(), src.getDirection(), src.getSprite(), src.isShade());
    }

    private static BakedQuad retextureQuad(BakedQuad src, TextureAtlasSprite newSprite,
                                           Direction.Axis rollAxis, int roll) {
        TextureAtlasSprite oldSprite = src.getSprite();
        int[] v = src.getVertices().clone();
        float oldU0 = oldSprite.getU0(), oldU1 = oldSprite.getU1();
        float oldV0 = oldSprite.getV0(), oldV1 = oldSprite.getV1();
        float du = oldU1 - oldU0;
        float dv = oldV1 - oldV0;
        float newU0 = newSprite.getU0(), newU1 = newSprite.getU1();
        float newV0 = newSprite.getV0(), newV1 = newSprite.getV1();
        float ndu = newU1 - newU0;
        float ndv = newV1 - newV0;

        for (int i = 0; i < 4; i++) {
            int off = i * 8;
            float u = Float.intBitsToFloat(v[off + 4]);
            float vc = Float.intBitsToFloat(v[off + 5]);
            float nu = Math.abs(du) > 1e-7f ? (u - oldU0) / du : 0f;
            float nv = Math.abs(dv) > 1e-7f ? (vc - oldV0) / dv : 0f;
            nu = Math.max(0f, Math.min(1f, nu));
            nv = Math.max(0f, Math.min(1f, nv));
            v[off + 4] = Float.floatToRawIntBits(newU0 + nu * ndu);
            v[off + 5] = Float.floatToRawIntBits(newV0 + nv * ndv);
        }
        BakedQuad out = new BakedQuad(v, -1, src.getDirection(), newSprite, src.isShade());
        if (roll != 0) {
            out = transformQuad(out, null, rollAxis, roll);
        } else {
            out = snapQuadBoundaries(out);
        }
        return out;
    }

    /**
     * Подтягивает микро-дрейф координат из Blockbench (0.025 / 15.95 / 15.975 / 15.97877 / -0.00377 -> 0.0 / 16.0)
     * ровно к границе ячейки [0.0..1.0], чтобы Minecraft корректно определял внешние грани (faceAligned = true)
     * и брал освещение из открытого воздуха (pos.relative(dir)), а не из соседних твёрдых блоков пола/стены.
     */
    private static BakedQuad snapQuadBoundaries(BakedQuad src) {
        int[] v = src.getVertices();
        Direction smartDir = computeSmartFacing(v, src.getDirection());
        boolean needsSnap = needsVertexSnap(v, smartDir);
        if (!needsSnap && smartDir == src.getDirection()) {
            return src;
        }
        int[] nv = needsSnap ? v.clone() : v;
        if (needsSnap) {
            snapVertexCoords(nv, smartDir);
            smartDir = computeSmartFacing(nv, src.getDirection());
        }
        return new BakedQuad(nv, src.getTintIndex(), smartDir, src.getSprite(), src.isShade());
    }

    private static boolean needsVertexSnap(int[] v, Direction dir) {
        int nAxis = dir.getAxis().ordinal();
        float minN = Float.POSITIVE_INFINITY, maxN = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < 4; i++) {
            int off = i * 8;
            for (int k = 0; k < 3; k++) {
                float c = Float.intBitsToFloat(v[off + k]);
                if ((c != 0.0f && Math.abs(c) < BOUNDARY_SNAP_EPS)
                        || (c != 1.0f && Math.abs(c - 1.0f) < BOUNDARY_SNAP_EPS)) {
                    return true;
                }
                if (k == nAxis) {
                    if (c < minN) minN = c;
                    if (c > maxN) maxN = c;
                }
            }
        }
        if (maxN - minN < 0.001f) {
            if (dir.getAxisDirection() == Direction.AxisDirection.POSITIVE) {
                return maxN != 1.0f && Math.abs(maxN - 1.0f) < OUTER_FACE_SNAP_EPS;
            }
            return minN != 0.0f && Math.abs(minN) < OUTER_FACE_SNAP_EPS;
        }
        return false;
    }

    private static void snapVertexCoords(int[] v, Direction dir) {
        int nAxis = dir.getAxis().ordinal();
        float minN = Float.POSITIVE_INFINITY, maxN = Float.NEGATIVE_INFINITY;
        int oneBits = Float.floatToRawIntBits(1.0f);
        for (int i = 0; i < 4; i++) {
            int off = i * 8;
            for (int k = 0; k < 3; k++) {
                float c = Float.intBitsToFloat(v[off + k]);
                if (Math.abs(c) < BOUNDARY_SNAP_EPS) {
                    c = 0.0f;
                    v[off + k] = 0;
                } else if (Math.abs(c - 1.0f) < BOUNDARY_SNAP_EPS) {
                    c = 1.0f;
                    v[off + k] = oneBits;
                }
                if (k == nAxis) {
                    if (c < minN) minN = c;
                    if (c > maxN) maxN = c;
                }
            }
        }
        if (maxN - minN < 0.001f) {
            if (dir.getAxisDirection() == Direction.AxisDirection.POSITIVE
                    && Math.abs(maxN - 1.0f) < OUTER_FACE_SNAP_EPS) {
                for (int i = 0; i < 4; i++) {
                    v[i * 8 + nAxis] = oneBits;
                }
            } else if (dir.getAxisDirection() == Direction.AxisDirection.NEGATIVE
                    && Math.abs(minN) < OUTER_FACE_SNAP_EPS) {
                for (int i = 0; i < 4; i++) {
                    v[i * 8 + nAxis] = 0;
                }
            }
        }
    }

    /**
     * Вычисляет направление грани напрямую по фактическим вершинам квада (как {@link FaceBakery#calculateFacing}),
     * но для потолочных 45°-скосов (ny < 0) и вертикальных 45°-углов выбирает горизонтальное стеновое направление
     * вместо тёмного DOWN (shade=0.5 + нижняя текстура), сохраняя при этом напольные рампы (ny > 0.45) яркими (UP).
     */
    private static Direction computeSmartFacing(int[] v, @Nullable Direction fallback) {
        float x0 = Float.intBitsToFloat(v[0]),  y0 = Float.intBitsToFloat(v[1]),  z0 = Float.intBitsToFloat(v[2]);
        float x1 = Float.intBitsToFloat(v[8]),  y1 = Float.intBitsToFloat(v[9]),  z1 = Float.intBitsToFloat(v[10]);
        float x2 = Float.intBitsToFloat(v[16]), y2 = Float.intBitsToFloat(v[17]), z2 = Float.intBitsToFloat(v[18]);
        float ax = x2 - x1, ay = y2 - y1, az = z2 - z1;
        float bx = x0 - x1, by = y0 - y1, bz = z0 - z1;
        float nx = ay * bz - az * by;
        float ny = az * bx - ax * bz;
        float nz = ax * by - ay * bx;
        float lenSq = nx * nx + ny * ny + nz * nz;
        if (lenSq < 1.0e-12f) {
            return fallback != null ? fallback : Direction.NORTH;
        }
        float inv = (float) (1.0 / Math.sqrt(lenSq));
        nx *= inv;
        ny *= inv;
        nz *= inv;

        float axAbs = Math.abs(nx);
        float ayAbs = Math.abs(ny);
        float azAbs = Math.abs(nz);
        float maxAxis = Math.max(axAbs, Math.max(ayAbs, azAbs));
        if (maxAxis < 0.85f && ny <= 0.25f && Math.max(axAbs, azAbs) >= 0.45f) {
            if (azAbs >= axAbs - 1.0e-3f) {
                return nz < 0f ? Direction.NORTH : Direction.SOUTH;
            }
            return nx < 0f ? Direction.WEST : Direction.EAST;
        }
        return Direction.getNearest(nx, ny, nz);
    }

    /**
     * Для 45°-наклонного квада возвращает вторую значимую ось нормали (например EAST для диагонали NE),
     * чтобы прокрутка Shift+колёсико работала по любому микро-уступу ступенчатого хитбокса клина.
     */
    @Nullable
    private static Direction computeSecondaryFacing(int[] v, Direction primary) {
        float x0 = Float.intBitsToFloat(v[0]),  y0 = Float.intBitsToFloat(v[1]),  z0 = Float.intBitsToFloat(v[2]);
        float x1 = Float.intBitsToFloat(v[8]),  y1 = Float.intBitsToFloat(v[9]),  z1 = Float.intBitsToFloat(v[10]);
        float x2 = Float.intBitsToFloat(v[16]), y2 = Float.intBitsToFloat(v[17]), z2 = Float.intBitsToFloat(v[18]);
        float ax = x2 - x1, ay = y2 - y1, az = z2 - z1;
        float bx = x0 - x1, by = y0 - y1, bz = z0 - z1;
        float nx = ay * bz - az * by;
        float ny = az * bx - ax * bz;
        float nz = ax * by - ay * bx;
        float lenSq = nx * nx + ny * ny + nz * nz;
        if (lenSq < 1.0e-12f) {
            return null;
        }
        float inv = (float) (1.0 / Math.sqrt(lenSq));
        nx *= inv;
        ny *= inv;
        nz *= inv;
        float axAbs = Math.abs(nx);
        float ayAbs = Math.abs(ny);
        float azAbs = Math.abs(nz);
        if (Math.max(axAbs, Math.max(ayAbs, azAbs)) >= 0.85f) {
            return null;
        }
        Direction.Axis pAxis = primary.getAxis();
        float best = 0.45f;
        Direction sec = null;
        if (pAxis != Direction.Axis.X && axAbs >= best) {
            best = axAbs;
            sec = nx < 0f ? Direction.WEST : Direction.EAST;
        }
        if (pAxis != Direction.Axis.Z && azAbs >= best) {
            best = azAbs;
            sec = nz < 0f ? Direction.NORTH : Direction.SOUTH;
        }
        if (pAxis != Direction.Axis.Y && ayAbs >= best) {
            sec = ny < 0f ? Direction.DOWN : Direction.UP;
        }
        return sec;
    }

    private static Direction computeSmartFacingAfterRoll(BakedQuad src, Direction.Axis rollAxis, int roll) {
        int[] v = src.getVertices();
        if (roll == 0) {
            return computeSmartFacing(v, src.getDirection());
        }
        float[][] pts = new float[3][3];
        for (int i = 0; i < 3; i++) {
            int off = i * 8;
            pts[i][0] = Float.intBitsToFloat(v[off]);
            pts[i][1] = Float.intBitsToFloat(v[off + 1]);
            pts[i][2] = Float.intBitsToFloat(v[off + 2]);
            for (int r = 0; r < roll; r++) {
                rollPointOnce(pts[i], rollAxis);
            }
        }
        float ax = pts[2][0] - pts[1][0], ay = pts[2][1] - pts[1][1], az = pts[2][2] - pts[1][2];
        float bx = pts[0][0] - pts[1][0], by = pts[0][1] - pts[1][1], bz = pts[0][2] - pts[1][2];
        float nx = ay * bz - az * by;
        float ny = az * bx - ax * bz;
        float nz = ax * by - ay * bx;
        float lenSq = nx * nx + ny * ny + nz * nz;
        if (lenSq < 1.0e-12f) {
            Direction fb = src.getDirection() != null ? src.getDirection() : Direction.NORTH;
            return rotateDirByAxis(fb, rollAxis, roll);
        }
        float inv = (float) (1.0 / Math.sqrt(lenSq));
        nx *= inv;
        ny *= inv;
        nz *= inv;
        float axAbs = Math.abs(nx);
        float ayAbs = Math.abs(ny);
        float azAbs = Math.abs(nz);
        float maxAxis = Math.max(axAbs, Math.max(ayAbs, azAbs));
        if (maxAxis < 0.85f && ny <= 0.25f && Math.max(axAbs, azAbs) >= 0.45f) {
            if (azAbs >= axAbs - 1.0e-3f) {
                return nz < 0f ? Direction.NORTH : Direction.SOUTH;
            }
            return nx < 0f ? Direction.WEST : Direction.EAST;
        }
        return Direction.getNearest(nx, ny, nz);
    }

    private static void addRotatedElements(QuadGroup out, @Nullable BlockDefinition def, BlockState state, int roll,
                                           TextureAtlasSprite[] sprites, @Nullable TextureAtlasSprite fallbackSprite,
                                           boolean[] faceTranslucent) {
        if (def == null || def.isGeo()) {
            return;
        }
        Direction facing = (def.rotatable() && state.hasProperty(ScriptBlock.FACING))
                ? state.getValue(ScriptBlock.FACING) : Direction.NORTH;
        Direction.Axis rollAxis = ScriptBlockShapes.rollAxis(state, def);

        String modelRef = !def.customModel().isEmpty()
                ? def.customModel()
                : (def.namespace() + ":block/" + def.path());
        JsonArray elements = JsonModelHitboxExtractor.resolveElements(modelRef, 0);
        boolean addedFromJson = false;
        if (elements != null) {
            for (JsonElement el : elements) {
                if (!el.isJsonObject()) continue;
                JsonObject obj = el.getAsJsonObject();
                if (!obj.has("rotation") || !obj.get("rotation").isJsonObject()) continue;
                JsonObject rot = obj.getAsJsonObject("rotation");
                float angle = rot.has("angle") ? rot.get("angle").getAsFloat() : 0f;
                if (Math.abs(angle) <= 1e-4f) continue;

                float[] fromArr = vec3(obj.get("from"), 0f);
                float[] toArr = vec3(obj.get("to"), 16f);
                float[] origArr = vec3(rot.get("origin"), 8f);
                String axisStr = rot.has("axis") ? rot.get("axis").getAsString().toLowerCase(java.util.Locale.ROOT) : "y";
                Direction.Axis rotAxis = switch (axisStr) {
                    case "x" -> Direction.Axis.X;
                    case "z" -> Direction.Axis.Z;
                    default -> Direction.Axis.Y;
                };
                boolean rescale = rot.has("rescale") && rot.get("rescale").getAsBoolean();

                Vector3f from = new Vector3f(fromArr[0], fromArr[1], fromArr[2]);
                Vector3f to = new Vector3f(toArr[0], toArr[1], toArr[2]);
                BlockElementRotation elemRot = new BlockElementRotation(
                        new Vector3f(origArr[0] / 16f, origArr[1] / 16f, origArr[2] / 16f),
                        rotAxis, angle, rescale);

                for (Direction dir : Direction.values()) {
                    Direction worldDir = dir;
                    if (facing != Direction.NORTH) worldDir = rotateDirFromNorth(worldDir, facing);
                    if (roll != 0) worldDir = rotateDirByAxis(worldDir, rollAxis, roll);
                    int wdi = worldDir.get3DDataValue();
                    TextureAtlasSprite sprite = sprites[wdi] != null ? sprites[wdi] : fallbackSprite;
                    if (sprite == null) continue;
                    float[] uv = new float[]{0f, 0f, 16f, 16f};
                    BlockElementFace elemFace = new BlockElementFace(null, -1, "", new BlockFaceUV(uv, 0));
                    BakedQuad quad = FACE_BAKERY.bakeQuad(from, to, elemFace, sprite, dir,
                            BlockModelRotation.X0_Y0, elemRot, false, MODEL_LOC);
                    if (facing != Direction.NORTH || roll != 0) {
                        quad = transformQuad(quad, facing, rollAxis, roll);
                    }
                    out.add(null, quad, faceTranslucent[wdi], worldDir);
                }
                addedFromJson = true;
            }
        }

        if (!addedFromJson && BlockDefinition.SHAPE_SLOPE.equals(def.shape())) {
            int part = state.hasProperty(ScriptBlock.PART) ? state.getValue(ScriptBlock.PART) : 0;
            float angle = part == ScriptBlockShapes.PART_TOP ? 45.0f : -45.0f;
            Vector3f from = new Vector3f(0f, -3.314f, 7.95f);
            Vector3f to = new Vector3f(16f, 19.314f, 8.05f);
            BlockElementRotation elemRot = new BlockElementRotation(
                    new Vector3f(0.5f, 0.5f, 0.5f), Direction.Axis.X, angle, false);
            for (Direction dir : Direction.values()) {
                Direction worldDir = dir;
                if (facing != Direction.NORTH) worldDir = rotateDirFromNorth(worldDir, facing);
                if (roll != 0) worldDir = rotateDirByAxis(worldDir, rollAxis, roll);
                int wdi = worldDir.get3DDataValue();
                TextureAtlasSprite sprite = sprites[wdi] != null ? sprites[wdi] : fallbackSprite;
                if (sprite == null) continue;
                float[] uv = new float[]{0f, 0f, 16f, 16f};
                BlockElementFace elemFace = new BlockElementFace(null, -1, "", new BlockFaceUV(uv, 0));
                BakedQuad quad = FACE_BAKERY.bakeQuad(from, to, elemFace, sprite, dir,
                        BlockModelRotation.X0_Y0, elemRot, false, MODEL_LOC);
                if (facing != Direction.NORTH || roll != 0) {
                    quad = transformQuad(quad, facing, rollAxis, roll);
                }
                out.add(null, quad, faceTranslucent[wdi], worldDir);
            }
        }
    }

    private static float[] vec3(@Nullable JsonElement el, float defVal) {
        if (el == null || !el.isJsonArray()) return new float[]{defVal, defVal, defVal};
        JsonArray arr = el.getAsJsonArray();
        return new float[]{
                arr.size() > 0 && arr.get(0).isJsonPrimitive() ? arr.get(0).getAsFloat() : defVal,
                arr.size() > 1 && arr.get(1).isJsonPrimitive() ? arr.get(1).getAsFloat() : defVal,
                arr.size() > 2 && arr.get(2).isJsonPrimitive() ? arr.get(2).getAsFloat() : defVal
        };
    }

    private static BakedQuad transformQuad(BakedQuad src, @Nullable Direction facingFromNorth,
                                           Direction.Axis rollAxis, int roll) {
        int[] v = src.getVertices().clone();
        float[] pos = new float[3];
        for (int i = 0; i < 4; i++) {
            int off = i * 8;
            pos[0] = Float.intBitsToFloat(v[off]);
            pos[1] = Float.intBitsToFloat(v[off + 1]);
            pos[2] = Float.intBitsToFloat(v[off + 2]);
            if (facingFromNorth != null && facingFromNorth != Direction.NORTH) {
                rotatePointFromNorth(pos, facingFromNorth);
            }
            for (int r = 0; r < roll; r++) {
                rollPointOnce(pos, rollAxis);
            }
            for (int k = 0; k < 3; k++) {
                if (Math.abs(pos[k]) < BOUNDARY_SNAP_EPS) pos[k] = 0.0f;
                else if (Math.abs(pos[k] - 1.0f) < BOUNDARY_SNAP_EPS) pos[k] = 1.0f;
            }
            v[off] = Float.floatToRawIntBits(pos[0]);
            v[off + 1] = Float.floatToRawIntBits(pos[1]);
            v[off + 2] = Float.floatToRawIntBits(pos[2]);

            int packedNorm = v[off + 7];
            if (packedNorm != 0) {
                float[] n = new float[]{
                        ((byte) (packedNorm & 0xFF)) / 127.0f,
                        ((byte) ((packedNorm >> 8) & 0xFF)) / 127.0f,
                        ((byte) ((packedNorm >> 16) & 0xFF)) / 127.0f
                };
                if (facingFromNorth != null && facingFromNorth != Direction.NORTH) {
                    rotateNormalFromNorth(n, facingFromNorth);
                }
                for (int r = 0; r < roll; r++) {
                    rollNormalOnce(n, rollAxis);
                }
                int nx = Math.max(-127, Math.min(127, Math.round(n[0] * 127.0f))) & 0xFF;
                int ny = Math.max(-127, Math.min(127, Math.round(n[1] * 127.0f))) & 0xFF;
                int nz = Math.max(-127, Math.min(127, Math.round(n[2] * 127.0f))) & 0xFF;
                v[off + 7] = (packedNorm & 0xFF000000) | (nz << 16) | (ny << 8) | nx;
            }
        }
        Direction fbDir = src.getDirection();
        if (facingFromNorth != null && facingFromNorth != Direction.NORTH) {
            fbDir = rotateDirFromNorth(fbDir, facingFromNorth);
        }
        fbDir = rotateDirByAxis(fbDir, rollAxis, roll);
        Direction dir = computeSmartFacing(v, fbDir);
        if (needsVertexSnap(v, dir)) {
            snapVertexCoords(v, dir);
            dir = computeSmartFacing(v, fbDir);
        }
        return new BakedQuad(v, src.getTintIndex(), dir, src.getSprite(), src.isShade());
    }

    private static void rotatePointFromNorth(float[] p, Direction dir) {
        float x = p[0], y = p[1], z = p[2];
        switch (dir) {
            case SOUTH -> { p[0] = 1f - x; p[2] = 1f - z; }
            case EAST -> { p[0] = 1f - z; p[2] = x; }
            case WEST -> { p[0] = z; p[2] = 1f - x; }
            case UP -> { p[1] = 1f - z; p[2] = y; }
            case DOWN -> { p[1] = z; p[2] = 1f - y; }
            default -> {}
        }
    }

    private static void rollPointOnce(float[] p, Direction.Axis axis) {
        float x = p[0], y = p[1], z = p[2];
        switch (axis) {
            case X -> { p[1] = 1f - z; p[2] = y; }
            case Y -> { p[0] = 1f - z; p[2] = x; }
            case Z -> { p[0] = 1f - y; p[1] = x; }
        }
    }

    private static void rotateNormalFromNorth(float[] n, Direction dir) {
        float x = n[0], y = n[1], z = n[2];
        switch (dir) {
            case SOUTH -> { n[0] = -x; n[2] = -z; }
            case EAST -> { n[0] = -z; n[2] = x; }
            case WEST -> { n[0] = z; n[2] = -x; }
            case UP -> { n[1] = -z; n[2] = y; }
            case DOWN -> { n[1] = z; n[2] = -y; }
            default -> {}
        }
    }

    private static void rollNormalOnce(float[] n, Direction.Axis axis) {
        float x = n[0], y = n[1], z = n[2];
        switch (axis) {
            case X -> { n[1] = -z; n[2] = y; }
            case Y -> { n[0] = -z; n[2] = x; }
            case Z -> { n[0] = -y; n[1] = x; }
        }
    }

    private static Direction rotateDirFromNorth(Direction d, Direction facing) {
        float[] n = new float[]{d.getStepX(), d.getStepY(), d.getStepZ()};
        rotateNormalFromNorth(n, facing);
        return Direction.getNearest(n[0], n[1], n[2]);
    }

    private static Direction rotateDirByAxis(Direction d, Direction.Axis axis, int roll) {
        if (roll == 0) return d;
        float[] n = new float[]{d.getStepX(), d.getStepY(), d.getStepZ()};
        for (int r = 0; r < roll; r++) {
            rollNormalOnce(n, axis);
        }
        return Direction.getNearest(n[0], n[1], n[2]);
    }

    private static TextureAtlasSprite resolveSprite(BlockState source, Direction dir) {
        Minecraft mc = Minecraft.getInstance();
        BakedModel model = mc.getBlockRenderer().getBlockModel(source);
        RandomSource rand = RandomSource.create(42L);
        List<BakedQuad> quads = model.getQuads(source, dir, rand, ModelData.EMPTY, null);
        if (!quads.isEmpty()) {
            return quads.get(0).getSprite();
        }
        List<BakedQuad> gen = model.getQuads(source, null, rand, ModelData.EMPTY, null);
        for (BakedQuad q : gen) {
            if (q.getDirection() == dir) {
                return q.getSprite();
            }
        }
        if (!gen.isEmpty()) {
            return gen.get(0).getSprite();
        }
        return model.getParticleIcon(ModelData.EMPTY);
    }

    private static boolean isInternalFace(AABB box, Direction dir, List<AABB> boxes) {
        for (AABB other : boxes) {
            if (other != box && faceCoveredBy(box, dir, other)) {
                return true;
            }
        }
        return false;
    }

    private static boolean faceCoveredBy(AABB box, Direction dir, AABB other) {
        return switch (dir) {
            case EAST -> Math.abs(other.minX - box.maxX) <= FACE_EPS
                    && other.minY <= box.minY + FACE_EPS && other.maxY >= box.maxY - FACE_EPS
                    && other.minZ <= box.minZ + FACE_EPS && other.maxZ >= box.maxZ - FACE_EPS;
            case WEST -> Math.abs(other.maxX - box.minX) <= FACE_EPS
                    && other.minY <= box.minY + FACE_EPS && other.maxY >= box.maxY - FACE_EPS
                    && other.minZ <= box.minZ + FACE_EPS && other.maxZ >= box.maxZ - FACE_EPS;
            case UP -> Math.abs(other.minY - box.maxY) <= FACE_EPS
                    && other.minX <= box.minX + FACE_EPS && other.maxX >= box.maxX - FACE_EPS
                    && other.minZ <= box.minZ + FACE_EPS && other.maxZ >= box.maxZ - FACE_EPS;
            case DOWN -> Math.abs(other.maxY - box.minY) <= FACE_EPS
                    && other.minX <= box.minX + FACE_EPS && other.maxX >= box.maxX - FACE_EPS
                    && other.minZ <= box.minZ + FACE_EPS && other.maxZ >= box.maxZ - FACE_EPS;
            case SOUTH -> Math.abs(other.minZ - box.maxZ) <= FACE_EPS
                    && other.minX <= box.minX + FACE_EPS && other.maxX >= box.maxX - FACE_EPS
                    && other.minY <= box.minY + FACE_EPS && other.maxY >= box.maxY - FACE_EPS;
            case NORTH -> Math.abs(other.maxZ - box.minZ) <= FACE_EPS
                    && other.minX <= box.minX + FACE_EPS && other.maxX >= box.maxX - FACE_EPS
                    && other.minY <= box.minY + FACE_EPS && other.maxY >= box.maxY - FACE_EPS;
        };
    }

    @Nullable
    private static Direction cullFace(Direction dir, AABB box) {
        return switch (dir) {
            case DOWN -> box.minY <= FACE_EPS ? Direction.DOWN : null;
            case UP -> box.maxY >= 1.0D - FACE_EPS ? Direction.UP : null;
            case NORTH -> box.minZ <= FACE_EPS ? Direction.NORTH : null;
            case SOUTH -> box.maxZ >= 1.0D - FACE_EPS ? Direction.SOUTH : null;
            case WEST -> box.minX <= FACE_EPS ? Direction.WEST : null;
            case EAST -> box.maxX >= 1.0D - FACE_EPS ? Direction.EAST : null;
        };
    }

    private static float[] faceUv(Direction dir, float x1, float y1, float z1, float x2, float y2, float z2) {
        return switch (dir) {
            case DOWN, UP -> new float[]{x1, z1, x2, z2};
            case NORTH -> new float[]{16f - x2, 16f - y2, 16f - x1, 16f - y1};
            case SOUTH -> new float[]{x1, 16f - y2, x2, 16f - y1};
            case WEST -> new float[]{z1, 16f - y2, z2, 16f - y1};
            case EAST -> new float[]{16f - z2, 16f - y2, 16f - z1, 16f - y1};
        };
    }

    @Override
    public boolean useAmbientOcclusion() {
        return base.useAmbientOcclusion();
    }

    @Override
    public boolean useAmbientOcclusion(BlockState state) {
        return base.useAmbientOcclusion(state);
    }

    @Override
    public boolean useAmbientOcclusion(BlockState state, RenderType renderType) {
        return base.useAmbientOcclusion(state, renderType);
    }

    @Override
    public boolean isGui3d() {
        return base.isGui3d();
    }

    @Override
    public boolean usesBlockLight() {
        return base.usesBlockLight();
    }

    @Override
    public boolean isCustomRenderer() {
        return base.isCustomRenderer();
    }

    @Override
    public TextureAtlasSprite getParticleIcon() {
        return base.getParticleIcon();
    }

    @NotNull
    @Override
    public TextureAtlasSprite getParticleIcon(@NotNull ModelData data) {
        if (data == ModelData.EMPTY) {
            return base.getParticleIcon(data);
        }
        String mimicId = data.get(ScriptBlockEntity.MIMIC_BLOCK);
        Integer faceObj = data.get(ScriptBlockEntity.MIMIC_FACE);
        if (mimicId == null || mimicId.isEmpty()) {
            String[] fIds = data.get(ScriptBlockEntity.FACE_MIMICS);
            int[] fSrcs = data.get(ScriptBlockEntity.FACE_MIMIC_SRC);
            if (fIds != null) {
                for (int i = 0; i < fIds.length; i++) {
                    if (fIds[i] != null && !fIds[i].isEmpty()) {
                        mimicId = fIds[i];
                        faceObj = (fSrcs != null && i < fSrcs.length) ? fSrcs[i] : i;
                        break;
                    }
                }
            }
            if (mimicId == null || mimicId.isEmpty()) {
                String[] fIds2 = data.get(ScriptBlockEntity.FACE_MIMICS_2);
                int[] fSrcs2 = data.get(ScriptBlockEntity.FACE_MIMIC_SRC_2);
                if (fIds2 != null) {
                    for (int i = 0; i < fIds2.length; i++) {
                        if (fIds2[i] != null && !fIds2[i].isEmpty()) {
                            mimicId = fIds2[i];
                            faceObj = (fSrcs2 != null && i < fSrcs2.length) ? fSrcs2[i] : i;
                            break;
                        }
                    }
                }
            }
        }
        BlockState src = resolveSourceState(mimicId);
        if (src != null) {
            Direction dir = (faceObj != null && faceObj >= 0 && faceObj <= 5) ? Direction.from3DDataValue(faceObj) : Direction.NORTH;
            TextureAtlasSprite sp = resolveSprite(src, dir);
            if (sp != null) {
                return sp;
            }
        }
        return base.getParticleIcon(data);
    }

    @NotNull
    @Override
    public ChunkRenderTypeSet getRenderTypes(@NotNull BlockState state, @NotNull RandomSource rand, @NotNull ModelData data) {
        if (state.getBlock() instanceof ScriptBlock sb) {
            BlockDefinition def = sb.fastDefinition();
            if (def != null && BlockDefinition.RENDER_TRANSLUCENT.equals(def.render())) {
                return TRANSLUCENT;
            }
            boolean isPane = sb.isPaneFast();
            if (data == ModelData.EMPTY && !isPane) {
                return base.getRenderTypes(state, rand, data);
            }
            String mimicId = data.get(ScriptBlockEntity.MIMIC_BLOCK);
            String[] fIds = data.get(ScriptBlockEntity.FACE_MIMICS);
            byte[] fSplits = data.get(ScriptBlockEntity.FACE_SPLIT);
            String[] fIds2 = data.get(ScriptBlockEntity.FACE_MIMICS_2);
            boolean hasAnyFace = false;
            if (fIds != null) {
                for (String s : fIds) {
                    if (s != null && !s.isEmpty()) { hasAnyFace = true; break; }
                }
            }
            if (!hasAnyFace && fIds2 != null) {
                for (String s : fIds2) {
                    if (s != null && !s.isEmpty()) { hasAnyFace = true; break; }
                }
            }
            boolean hasBase = mimicId != null && !mimicId.isEmpty();
            if (!hasBase && !hasAnyFace) {
                return isPane ? CUTOUT : base.getRenderTypes(state, rand, data);
            }

            boolean needTranslucent = false;
            boolean needCutout = false;
            boolean needSolid = false;
            BlockState baseSrc = resolveSourceState(mimicId);
            for (int i = 0; i < 6; i++) {
                int halves = (fSplits != null && i < fSplits.length && fSplits[i] != ScriptBlockEntity.SPLIT_NONE) ? 2 : 1;
                for (int h = 0; h < halves; h++) {
                    BlockState src = null;
                    String[] arr = h == 0 ? fIds : fIds2;
                    if (arr != null && i < arr.length && arr[i] != null && !arr[i].isEmpty()) {
                        src = resolveSourceState(arr[i]);
                    }
                    if (src == null) src = baseSrc;
                    if (src == null) {
                        ChunkRenderTypeSet bt = base.getRenderTypes(state, rand, ModelData.EMPTY);
                        if (bt.contains(RenderType.translucent())) needTranslucent = true;
                        else if (bt.contains(RenderType.cutout()) || bt.contains(RenderType.cutoutMipped())) needCutout = true;
                        else needSolid = true;
                    } else {
                        BakedModel srcModel = Minecraft.getInstance().getBlockRenderer().getBlockModel(src);
                        ChunkRenderTypeSet srcTypes = srcModel.getRenderTypes(src, rand, ModelData.EMPTY);
                        if (srcTypes.contains(RenderType.translucent())) needTranslucent = true;
                        else if (srcTypes.contains(RenderType.cutout()) || srcTypes.contains(RenderType.cutoutMipped())) needCutout = true;
                        else needSolid = true;
                    }
                }
            }
            if (needTranslucent && (needCutout || needSolid)) return CUTOUT_AND_TRANSLUCENT;
            if (needTranslucent) return TRANSLUCENT;
            if (needCutout) return CUTOUT;
            return SOLID;
        }
        return base.getRenderTypes(state, rand, data);
    }

    @Override
    public ItemOverrides getOverrides() {
        return base.getOverrides();
    }

    @Override
    public ItemTransforms getTransforms() {
        return base.getTransforms();
    }

    private static final class QuadGroup {
        private final boolean splitLayers;
        private final int textureTurns;
        @SuppressWarnings("unchecked")
        private final List<BakedQuad>[] sided = new List[6];
        private List<BakedQuad> general = new ArrayList<>();
        @SuppressWarnings("unchecked")
        private final List<BakedQuad>[] sidedTrans = new List[6];
        private List<BakedQuad> generalTrans = new ArrayList<>();

        private QuadGroup() {
            this(false, 0);
        }

        private QuadGroup(boolean splitLayers, int textureTurns) {
            this.splitLayers = splitLayers;
            this.textureTurns = textureTurns;
        }

        private void add(@Nullable Direction cull, BakedQuad quad) {
            add(cull, quad, false, null);
        }

        private void add(@Nullable Direction cull, BakedQuad quad, boolean translucent, @Nullable Direction textureSide) {
            // Use the same world face as the sprite lookup, including after roll and clipping.
            // For 45-degree sloped wedge faces, combine both normal-component axes so Shift+wheel
            // rotates the diagonal smoothly no matter which stair-step axis the player aimed at.
            if (textureTurns != 0 && textureSide != null) {
                int turns = (textureTurns >>> (2 * textureSide.get3DDataValue())) & 3;
                if (cull == null) {
                    Direction secondarySide = computeSecondaryFacing(quad.getVertices(), textureSide);
                    if (secondarySide != null && secondarySide != textureSide) {
                        turns = (turns + ((textureTurns >>> (2 * secondarySide.get3DDataValue())) & 3)) & 3;
                    }
                }
                if (turns != 0) {
                    TextureAtlasSprite sprite = quad.getSprite();
                    int[] vertices = quad.getVertices().clone();
                    TextureRotation.rotate(vertices, turns, sprite.getU0(), sprite.getU1(), sprite.getV0(), sprite.getV1());
                    quad = new BakedQuad(vertices, quad.getTintIndex(), quad.getDirection(), sprite, quad.isShade());
                }
            }
            if (splitLayers && translucent) {
                if (cull == null) {
                    generalTrans.add(quad);
                } else {
                    int i = cull.ordinal();
                    if (sidedTrans[i] == null) sidedTrans[i] = new ArrayList<>();
                    sidedTrans[i].add(quad);
                }
            } else {
                if (cull == null) {
                    general.add(quad);
                } else {
                    int i = cull.ordinal();
                    if (sided[i] == null) sided[i] = new ArrayList<>();
                    sided[i].add(quad);
                }
            }
        }

        private void freeze() {
            general = general.isEmpty() ? List.of() : List.copyOf(general);
            generalTrans = generalTrans.isEmpty() ? List.of() : List.copyOf(generalTrans);
            for (int i = 0; i < 6; i++) {
                sided[i] = (sided[i] == null || sided[i].isEmpty()) ? List.of() : List.copyOf(sided[i]);
                sidedTrans[i] = (sidedTrans[i] == null || sidedTrans[i].isEmpty()) ? List.of() : List.copyOf(sidedTrans[i]);
            }
        }

        private List<BakedQuad> get(@Nullable Direction side) {
            return side == null ? general : sided[side.ordinal()];
        }

        private List<BakedQuad> get(@Nullable Direction side, @Nullable RenderType renderType) {
            if (!splitLayers || renderType == null) {
                return side == null ? general : sided[side.ordinal()];
            }
            if (renderType == RenderType.translucent()) {
                return side == null ? generalTrans : sidedTrans[side.ordinal()];
            }
            return side == null ? general : sided[side.ordinal()];
        }
    }
}
