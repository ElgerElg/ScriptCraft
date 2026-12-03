package com.scriptcraft.client;

import com.scriptcraft.ScriptCraft;
import com.scriptcraft.registry.ScriptBlock;
import com.scriptcraft.registry.ScriptBlockEntity;
import com.scriptcraft.registry.ScriptBlockShapes;
import com.scriptcraft.script.parser.BlockDefinition;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockElementFace;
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

    private record CacheKey(BlockState state, BlockState source, int face, int paneMask) {
    }

    private final BakedModel base;
    private final Map<CacheKey, QuadGroup> quadCache = new ConcurrentHashMap<>();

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
        BlockDefinition def = sb.definition();
        String mimicId = data.get(ScriptBlockEntity.MIMIC_BLOCK);
        boolean isPane = def != null && BlockDefinition.SHAPE_PANE.equals(def.shape());
        Integer paneMaskObj = data.get(ScriptBlockEntity.PANE_MASK);
        int paneMask = paneMaskObj != null ? paneMaskObj : (2 | 8);

        // Быстрый путь для обычных блоков без камуфляжа и без динамических соединений панели
        if ((mimicId == null || mimicId.isEmpty()) && !isPane) {
            return base.getQuads(state, side, rand, data, renderType);
        }

        BlockState sourceState = resolveSourceState(mimicId);
        // Если это не замаскированная панель — рисуем соединение её собственной базовой текстурой!
        if (sourceState == null && isPane) {
            sourceState = state;
        }
        if (sourceState == null) {
            return base.getQuads(state, side, rand, data, renderType);
        }

        if (renderType != null && !getRenderTypes(state, rand, data).contains(renderType)) {
            return List.of();
        }

        Integer faceObj = data.get(ScriptBlockEntity.MIMIC_FACE);
        int face = faceObj != null ? faceObj : -1;

        if (quadCache.size() > CACHE_LIMIT) {
            quadCache.clear();
        }
        CacheKey key = new CacheKey(state, sourceState, face, isPane ? paneMask : 0);
        QuadGroup group = quadCache.computeIfAbsent(key, k -> buildQuads(def, k.state, k.source, k.face, k.paneMask, isPane));
        return group.get(side);
    }

    @Nullable
    private static BlockState resolveSourceState(@Nullable String mimicId) {
        if (mimicId == null || mimicId.isEmpty()) {
            return null;
        }
        ResourceLocation rl = ResourceLocation.tryParse(mimicId);
        if (rl == null) {
            return null;
        }
        Block b = ForgeRegistries.BLOCKS.getValue(rl);
        if (b == null || b == Blocks.AIR) {
            return null;
        }
        return b.defaultBlockState();
    }

    private QuadGroup buildQuads(@Nullable BlockDefinition def, BlockState state, BlockState source,
                                 int face, int paneMask, boolean isPane) {
        VoxelShape shape = isPane
                ? ScriptBlockShapes.getPaneShapeByMask(paneMask)
                : state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty());
        List<AABB> boxes = shape.toAabbs();
        QuadGroup group = new QuadGroup();
        if (boxes.isEmpty()) {
            group.freeze();
            return group;
        }

        Direction forced = (face >= 0 && face <= 5) ? Direction.from3DDataValue(face) : null;
        TextureAtlasSprite[] sprites = new TextureAtlasSprite[6];
        for (Direction d : Direction.values()) {
            Direction srcDir = forced != null ? forced : d;
            sprites[d.get3DDataValue()] = source == state ? base.getParticleIcon() : resolveSprite(source, srcDir);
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
        group.freeze();
        return group;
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
        String mimicId = data.get(ScriptBlockEntity.MIMIC_BLOCK);
        if (state.getBlock() instanceof ScriptBlock sb) {
            BlockDefinition def = sb.definition();
            if (def != null && BlockDefinition.RENDER_TRANSLUCENT.equals(def.render())) {
                return TRANSLUCENT;
            }
            if ((mimicId == null || mimicId.isEmpty()) && def != null && !BlockDefinition.SHAPE_PANE.equals(def.shape())) {
                return base.getRenderTypes(state, rand, data);
            }
            if (def != null && BlockDefinition.SHAPE_PANE.equals(def.shape()) && (mimicId == null || mimicId.isEmpty())) {
                return CUTOUT;
            }
        }
        BlockState src = resolveSourceState(mimicId);
        if (src != null) {
            BakedModel srcModel = Minecraft.getInstance().getBlockRenderer().getBlockModel(src);
            ChunkRenderTypeSet srcTypes = srcModel.getRenderTypes(src, rand, ModelData.EMPTY);
            if (srcTypes.contains(RenderType.translucent())) return TRANSLUCENT;
            if (srcTypes.contains(RenderType.cutout()) || srcTypes.contains(RenderType.cutoutMipped())) return CUTOUT;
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
