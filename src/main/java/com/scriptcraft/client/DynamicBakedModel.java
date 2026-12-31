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
    private static final double FACE_EPS = 1.0E-4D;
    private static final int CACHE_LIMIT = 2048;

    private record CacheKey(BlockState state, BlockState source, int face, int paneMask, int roll) {
    }

    private record RollKey(BlockState state, int roll) {
    }

    private final BakedModel base;
    private final Map<CacheKey, QuadGroup> quadCache = new ConcurrentHashMap<>();
    private final Map<RollKey, QuadGroup> rolledBaseCache = new ConcurrentHashMap<>();

    public DynamicBakedModel(BakedModel base) {
        this.base = base;
    }

    public BakedModel unwrapBase() {
        return base instanceof DynamicBakedModel dm ? dm.unwrapBase() : base;
    }

    @NotNull
    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, @NotNull RandomSource rand,
                                    @NotNull ModelData data, @Nullable RenderType renderType) {
        if (state == null || !(state.getBlock() instanceof ScriptBlock sb)) {
            return base.getQuads(state, side, rand, data, renderType);
        }
        boolean isPane = sb.isPaneFast();
        if (data == ModelData.EMPTY && !isPane) {
            return base.getQuads(state, side, rand, data, renderType);
        }
        BlockDefinition def = sb.fastDefinition();
        String mimicId = data.get(ScriptBlockEntity.MIMIC_BLOCK);
        Integer paneMaskObj = data.get(ScriptBlockEntity.PANE_MASK);
        int paneMask = paneMaskObj != null ? paneMaskObj : (2 | 8);

        Integer rollObj = data.get(ScriptBlockEntity.ROLL_PROP);
        int roll = rollObj != null ? Math.floorMod(rollObj, 4) : 0;

        // Быстрый путь для обычных блоков без камуфляжа и без динамических соединений панели
        if ((mimicId == null || mimicId.isEmpty()) && !isPane) {
            if (roll == 0) {
                return base.getQuads(state, side, rand, data, renderType);
            }
            if (rolledBaseCache.size() > CACHE_LIMIT) {
                rolledBaseCache.clear();
            }
            QuadGroup rolledGroup = rolledBaseCache.computeIfAbsent(new RollKey(state, roll),
                    k -> buildRolledBase(def, k.state, k.roll, rand, data));
            return rolledGroup.get(side);
        }

        BlockState sourceState = resolveSourceState(mimicId);
        // Если это не замаскированная панель — рисуем соединение её собственной базовой текстурой!
        if (sourceState == null && isPane) {
            sourceState = state;
        }
        if (sourceState == null) {
            if (roll == 0) {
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

        Integer faceObj = data.get(ScriptBlockEntity.MIMIC_FACE);
        int face = faceObj != null ? faceObj : -1;

        if (quadCache.size() > CACHE_LIMIT) {
            quadCache.clear();
        }
        CacheKey key = new CacheKey(state, sourceState, face, isPane ? paneMask : 0, roll);
        QuadGroup group = quadCache.computeIfAbsent(key, k -> buildQuads(def, k.state, k.source, k.face, k.paneMask, isPane, k.roll));
        return group.get(side);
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
            Direction rotatedSide = rotateDirByAxis(side, axis, roll);
            for (BakedQuad q : base.getQuads(state, side, rand, data, null)) {
                group.add(rotatedSide, transformQuad(q, null, axis, roll));
            }
        }
        for (BakedQuad q : base.getQuads(state, null, rand, data, null)) {
            group.add(null, transformQuad(q, null, axis, roll));
        }
        group.freeze();
        return group;
    }

    private QuadGroup buildQuads(@Nullable BlockDefinition def, BlockState state, BlockState source,
                                 int face, int paneMask, boolean isPane, int roll) {
        Direction forced = (face >= 0 && face <= 5) ? Direction.from3DDataValue(face) : null;
        TextureAtlasSprite[] sprites = new TextureAtlasSprite[6];
        for (Direction d : Direction.values()) {
            Direction srcDir = forced != null ? forced : d;
            sprites[d.get3DDataValue()] = source == state ? base.getParticleIcon() : resolveSprite(source, srcDir);
        }

        // Если у динамического блока есть собственная JSON-модель (в т.ч. треугольные клинья с 45° гранями),
        // берём уже запечённые квады base (с готовыми поворотами facing и углами) и перетягиваем на них текстуру source!
        if (!isPane && def != null && !def.isGeo() && !def.customModel().isEmpty()
                && BlockDefinition.SHAPE_CUBE.equals(def.shape())) {
            return buildRetexturedBase(def, state, roll, sprites);
        }

        VoxelShape shape = isPane
                ? ScriptBlockShapes.getPaneShapeByMask(paneMask)
                : state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty());
        if (roll != 0 && !isPane) {
            shape = ScriptBlockShapes.rollAround(shape, ScriptBlockShapes.rollAxis(state, def), roll);
        }
        List<AABB> boxes = shape.toAabbs();
        QuadGroup group = new QuadGroup();
        if (boxes.isEmpty()) {
            group.freeze();
            return group;
        }

        for (AABB box : boxes) {
            float x1 = (float) (box.minX * 16.0D);
            float y1 = (float) (box.minY * 16.0D);
            float z1 = (float) (box.minZ * 16.0D);
            float x2 = (float) (box.maxX * 16.0D);
            float y2 = (float) (box.maxY * 16.0D);
            float z2 = (float) (box.maxZ * 16.0D);
            Vector3f from = new Vector3f(x1, y1, z1);
            Vector3f to = new Vector3f(x2, y2, z2);

            for (Direction dir : Direction.values()) {
                if (isInternalFace(box, dir, boxes)) {
                    continue;
                }
                TextureAtlasSprite sprite = sprites[dir.get3DDataValue()];
                if (sprite == null) {
                    continue;
                }
                float[] uv = faceUv(dir, x1, y1, z1, x2, y2, z2);
                Direction cull = cullFace(dir, box);
                BlockElementFace elemFace = new BlockElementFace(cull, -1, "", new BlockFaceUV(uv, 0));
                BakedQuad quad = FACE_BAKERY.bakeQuad(from, to, elemFace, sprite, dir, BlockModelRotation.X0_Y0, null, true, MODEL_LOC);
                group.add(cull, quad);
            }
        }
        addRotatedElements(group, def, state, roll, sprites);
        group.freeze();
        return group;
    }

    private QuadGroup buildRetexturedBase(@Nullable BlockDefinition def, BlockState state, int roll,
                                          TextureAtlasSprite[] sprites) {
        QuadGroup group = new QuadGroup();
        Direction.Axis rollAxis = ScriptBlockShapes.rollAxis(state, def);
        RandomSource rand = RandomSource.create(42L);
        for (Direction side : Direction.values()) {
            Direction outSide = rotateDirByAxis(side, rollAxis, roll);
            for (BakedQuad q : base.getQuads(state, side, rand, ModelData.EMPTY, null)) {
                TextureAtlasSprite sp = sprites[outSide.get3DDataValue()];
                if (sp != null) {
                    group.add(outSide, retextureQuad(q, sp, rollAxis, roll));
                }
            }
        }
        for (BakedQuad q : base.getQuads(state, null, rand, ModelData.EMPTY, null)) {
            Direction qDir = q.getDirection() != null ? rotateDirByAxis(q.getDirection(), rollAxis, roll) : Direction.NORTH;
            TextureAtlasSprite sp = sprites[qDir.get3DDataValue()];
            if (sp != null) {
                group.add(null, retextureQuad(q, sp, rollAxis, roll));
            }
        }
        group.freeze();
        return group;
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
        }
        return out;
    }

    private static void addRotatedElements(QuadGroup out, @Nullable BlockDefinition def, BlockState state, int roll,
                                           TextureAtlasSprite[] sprites) {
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
                    TextureAtlasSprite sprite = sprites[dir.get3DDataValue()];
                    if (sprite == null) continue;
                    float[] uv = new float[]{0f, 0f, 16f, 16f};
                    BlockElementFace elemFace = new BlockElementFace(null, -1, "", new BlockFaceUV(uv, 0));
                    BakedQuad quad = FACE_BAKERY.bakeQuad(from, to, elemFace, sprite, dir,
                            BlockModelRotation.X0_Y0, elemRot, false, MODEL_LOC);
                    if (facing != Direction.NORTH || roll != 0) {
                        quad = transformQuad(quad, facing, rollAxis, roll);
                    }
                    out.add(null, quad);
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
                TextureAtlasSprite sprite = sprites[dir.get3DDataValue()];
                if (sprite == null) continue;
                float[] uv = new float[]{0f, 0f, 16f, 16f};
                BlockElementFace elemFace = new BlockElementFace(null, -1, "", new BlockFaceUV(uv, 0));
                BakedQuad quad = FACE_BAKERY.bakeQuad(from, to, elemFace, sprite, dir,
                        BlockModelRotation.X0_Y0, elemRot, false, MODEL_LOC);
                if (facing != Direction.NORTH || roll != 0) {
                    quad = transformQuad(quad, facing, rollAxis, roll);
                }
                out.add(null, quad);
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
        Direction dir = src.getDirection();
        if (facingFromNorth != null && facingFromNorth != Direction.NORTH) {
            dir = rotateDirFromNorth(dir, facingFromNorth);
        }
        dir = rotateDirByAxis(dir, rollAxis, roll);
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
        return true;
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
        BlockState src = resolveSourceState(data.get(ScriptBlockEntity.MIMIC_BLOCK));
        if (src != null) {
            Integer faceObj = data.get(ScriptBlockEntity.MIMIC_FACE);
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
            if (data == ModelData.EMPTY && !sb.isPaneFast()) {
                return base.getRenderTypes(state, rand, data);
            }
            String mimicId = data.get(ScriptBlockEntity.MIMIC_BLOCK);
            if ((mimicId == null || mimicId.isEmpty()) && !sb.isPaneFast()) {
                return base.getRenderTypes(state, rand, data);
            }
            if (sb.isPaneFast() && (mimicId == null || mimicId.isEmpty())) {
                return CUTOUT;
            }
            BlockState src = resolveSourceState(mimicId);
            if (src != null) {
                BakedModel srcModel = Minecraft.getInstance().getBlockRenderer().getBlockModel(src);
                ChunkRenderTypeSet srcTypes = srcModel.getRenderTypes(src, rand, ModelData.EMPTY);
                if (srcTypes.contains(RenderType.translucent())) return TRANSLUCENT;
                if (srcTypes.contains(RenderType.cutout()) || srcTypes.contains(RenderType.cutoutMipped())) return CUTOUT;
                return SOLID;
            }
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
        @SuppressWarnings("unchecked")
        private final List<BakedQuad>[] sided = new List[6];
        private List<BakedQuad> general = new ArrayList<>();

        private void add(@Nullable Direction cull, BakedQuad quad) {
            if (cull == null) {
                general.add(quad);
            } else {
                int i = cull.ordinal();
                if (sided[i] == null) sided[i] = new ArrayList<>();
                sided[i].add(quad);
            }
        }

        private void freeze() {
            general = general.isEmpty() ? List.of() : List.copyOf(general);
            for (int i = 0; i < 6; i++) {
                sided[i] = (sided[i] == null || sided[i].isEmpty()) ? List.of() : List.copyOf(sided[i]);
            }
        }

        private List<BakedQuad> get(@Nullable Direction side) {
            return side == null ? general : sided[side.ordinal()];
        }
    }
}
