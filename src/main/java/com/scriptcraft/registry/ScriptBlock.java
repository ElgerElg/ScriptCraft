package com.scriptcraft.registry;

import com.scriptcraft.script.parser.BlockDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Общая основа блоков из скриптов: обычные кубы, плиты (slab), вертикальные плиты (vertical_slab),
 * ступени с авто-углами (stairs), соединяющиеся панели (pane), скосы (slope), кастомные хитбоксы,
 * блоки редстоуна, динамические блоки-хамелеоны (dynamic: true) и 3D Geo-блоки.
 *
 * Набор свойств состояния одинаков у ВСЕХ ScriptBlock (LIGHT 0..15, FACING 6 сторон, PART 0..9),
 * поэтому смена shape / facing / light / dynamic через /sc reload безопасна без рассинхрона ID состояний.
 */
public abstract class ScriptBlock extends Block implements EntityBlock {
    public static final IntegerProperty LIGHT = IntegerProperty.create("light", 0, 15);
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    public static final IntegerProperty PART = IntegerProperty.create("part", 0, 9);

    private static final java.util.concurrent.atomic.AtomicInteger CACHE_GEN = new java.util.concurrent.atomic.AtomicInteger(1);
    /** Включается автоматически, только если скрипт в рантайме менял redstone/collision/mimic/roll у статичного блока. */
    private static volatile boolean anyRuntimeStaticBe = false;

    private record FastMeta(
            int gen,
            @Nullable BlockDefinition def,
            boolean opaqueNormal,
            boolean opaqueDouble,
            boolean canOccludeNormal,
            boolean canOccludeDouble,
            boolean useShapeLightNormal,
            boolean useShapeLightDouble,
            boolean fullCubeGeomNormal,
            boolean fullCubeGeomDouble,
            int skyLightBlockNormal,
            int skyLightBlockDouble,
            int blockLightBlockNormal,
            int blockLightBlockDouble,
            boolean isGeo,
            boolean isPane,
            boolean isDynamic,
            boolean isRoll,
            boolean isHitboxOnAnimate,
            boolean isGeoHitbox,
            boolean isDoubleCapableSlab,
            boolean isSimpleCube,
            boolean needsBe,
            boolean collision,
            boolean gravity,
            int redstonePower
    ) {
    }

    private volatile FastMeta cachedMeta = null;

    public static void invalidateAllCaches() {
        CACHE_GEN.incrementAndGet();
    }

    public static int cacheGeneration() {
        return CACHE_GEN.get();
    }

    private FastMeta meta() {
        int curGen = CACHE_GEN.get();
        FastMeta m = cachedMeta;
        if (m != null && m.gen == curGen) {
            return m;
        }
        BlockDefinition def = definition();
        FastMeta built = buildMeta(curGen, def);
        cachedMeta = built;
        return built;
    }

    private static FastMeta buildMeta(int gen, @Nullable BlockDefinition def) {
        if (def == null) {
            return new FastMeta(gen, null, false, false, false, false, false, false, false, false,
                    0, 0, 0, 0,
                    false, false, false, false, false, false, false, true,
                    true, true, false, 0);
        }
        boolean isGeo = def.isGeo();
        boolean isPane = BlockDefinition.SHAPE_PANE.equals(def.shape());
        boolean isDynamic = def.dynamic();
        boolean isRoll = def.roll();
        boolean isHitboxOnAnimate = def.hitboxOnAnimate();
        boolean isGeoHitbox = def.isGeoHitbox();
        boolean isDoubleSlab = BlockDefinition.SHAPE_SLAB.equals(def.shape())
                || BlockDefinition.SHAPE_VERTICAL_SLAB.equals(def.shape());

        boolean opaqueNormal = false;
        if (def.occludes()) {
            if (!def.isAutoHitbox()) {
                opaqueNormal = true;
            } else {
                try {
                    opaqueNormal = !GeoHitboxExtractor.isCustomShaped(def);
                } catch (RuntimeException ignored) {
                    opaqueNormal = false;
                }
            }
        }
        boolean opaqueDouble = opaqueNormal || (isDoubleSlab && !isGeo && !isDynamic
                && BlockDefinition.RENDER_SOLID.equals(def.render()));

        // Полная геометрия 16×16×16 (включая полнокубные хамелеоны вроде texture_block, но НЕ неполные клинья/ступени/плиты)
        boolean fullCubeGeomNormal = !isGeo && !isGeoHitbox && !def.hasCustomHitbox()
                && def.customModel().isEmpty() && BlockDefinition.SHAPE_CUBE.equals(def.shape());
        boolean fullCubeGeomDouble = fullCubeGeomNormal || (isDoubleSlab && !isGeo && !isGeoHitbox
                && !def.hasCustomHitbox() && def.customModel().isEmpty());

        // Статичные непрозрачные плиты и ступени без явного block_light работают 1-в-1 как ванильные SlabBlock/StairBlock
        boolean isStaticSolidPartial = !isGeo && !isDynamic && !isGeoHitbox && !def.hasCustomHitbox()
                && def.customModel().isEmpty() && BlockDefinition.RENDER_SOLID.equals(def.render())
                && (isDoubleSlab || BlockDefinition.SHAPE_STAIRS.equals(def.shape()));

        int explicitLb = def.lightBlock();
        boolean useShapeLightNormal = isStaticSolidPartial && explicitLb < 0;
        boolean useShapeLightDouble = false;
        boolean canOccludeNormal = opaqueNormal || useShapeLightNormal;
        boolean canOccludeDouble = opaqueDouble;

        int skyLbNormal, blkLbNormal, skyLbDouble, blkLbDouble;
        if (explicitLb == BlockDefinition.LIGHT_BLOCK_SOLID) {
            skyLbNormal = 15;
            blkLbNormal = 15;
            skyLbDouble = 15;
            blkLbDouble = 15;
        } else if (explicitLb >= 0) {
            skyLbNormal = Math.min(15, explicitLb);
            skyLbDouble = Math.min(15, explicitLb);
            // Для полных кубов (обычные блоки и texture_block) block_light: true перекрывает оба канала (15/15).
            // Для неполных моделей/клиньев/ступеней block_light: true блокирует 100% SkyLight (15),
            // а BlockLight оставляет на уровне 1, чтобы лампы комнаты ровно освещали внутренние/ступенчатые грани модели!
            blkLbNormal = (explicitLb >= 15 && !fullCubeGeomNormal) ? 1 : Math.min(15, explicitLb);
            blkLbDouble = (explicitLb >= 15 && !fullCubeGeomDouble) ? 1 : Math.min(15, explicitLb);
        } else {
            boolean fullTrue = Boolean.TRUE.equals(def.full());
            skyLbNormal = (opaqueNormal || fullTrue) ? 15 : 0;
            blkLbNormal = (opaqueNormal || (fullTrue && fullCubeGeomNormal)) ? 15 : (fullTrue ? 1 : 0);
            skyLbDouble = (opaqueDouble || fullTrue) ? 15 : 0;
            blkLbDouble = (opaqueDouble || (fullTrue && fullCubeGeomDouble)) ? 15 : (fullTrue ? 1 : 0);
        }

        boolean isSimpleCube = !isGeoHitbox && !def.hasCustomHitbox() && !isRoll
                && BlockDefinition.SHAPE_CUBE.equals(def.shape());
        // Блок-сущность нужна ТОЛЬКО для Geo, хамелеонов, вращаемых (roll), панелей и анимированных хитбоксов!
        // Обычные статичные блоки стен/полов/ступеней/плит работают без BlockEntity -> 0 нагрузки при массовом ломании!
        boolean needsBe = isGeo || isDynamic || isRoll || isHitboxOnAnimate || isPane;

        return new FastMeta(gen, def, opaqueNormal, opaqueDouble, canOccludeNormal, canOccludeDouble,
                useShapeLightNormal, useShapeLightDouble, fullCubeGeomNormal, fullCubeGeomDouble,
                skyLbNormal, skyLbDouble, blkLbNormal, blkLbDouble,
                isGeo, isPane, isDynamic, isRoll, isHitboxOnAnimate, isGeoHitbox, isDoubleSlab, isSimpleCube,
                needsBe, def.collision(), def.gravity(), def.clampedRedstonePower());
    }

    @Nullable
    public BlockDefinition fastDefinition() {
        return meta().def;
    }

    public boolean isGeoFast() {
        return meta().isGeo;
    }

    public boolean isPaneFast() {
        return meta().isPane;
    }

    public boolean needsBlockEntityFast() {
        return meta().needsBe;
    }

    /** Ленивое получение или создание ScriptBlockEntity на сервере при динамическом изменении статичного блока из скрипта. */
    @Nullable
    public static ScriptBlockEntity getOrCreateBlockEntity(Level level, BlockPos pos) {
        if (level == null || pos == null) return null;
        BlockEntity existing = level.getBlockEntity(pos);
        if (existing instanceof ScriptBlockEntity sbe) {
            return sbe;
        }
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof ScriptBlock) {
            anyRuntimeStaticBe = true;
            ScriptBlockEntity created = new ScriptBlockEntity(pos, state);
            level.setBlockEntity(created);
            return created;
        }
        return null;
    }

    protected ScriptBlock() {
        super(Properties.of()
                .strength(1.5f, 6f)
                .lightLevel(state -> state.getValue(LIGHT))
                .noOcclusion()
                .dynamicShape()
                .isViewBlocking((state, level, pos) -> state.getBlock() instanceof ScriptBlock sb && sb.isLightSolidCube(state, level, pos))
                .isSuffocating((state, level, pos) -> state.getBlock() instanceof ScriptBlock sb && sb.isOpaqueCube(state)
                        && sb.meta().collision));
        registerDefaultState(stateDefinition.any()
                .setValue(LIGHT, 0)
                .setValue(FACING, Direction.NORTH)
                .setValue(PART, 0));
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        FastMeta m = meta();
        return m.needsBe ? new ScriptBlockEntity(pos, state) : null;
    }

    @Override
    @SuppressWarnings("deprecation")
    public RenderShape getRenderShape(BlockState state) {
        return meta().isGeo ? RenderShape.ENTITYBLOCK_ANIMATED : RenderShape.MODEL;
    }

    @Nullable
    public abstract BlockDefinition definition();

    protected abstract MutableComponent unboundName();

    @Nullable
    protected abstract ResourceLocation fallbackLootTable();

    /**
     * Является ли блок полным непрозрачным кубом (для скрытия граней соседей, удушья и AO-затенения).
     * Значение кэшируется в O(1) и сбрасывается только при смене Bindings / кэша хитбоксов.
     */
    public boolean isOpaqueCube(BlockState state) {
        FastMeta m = meta();
        if (m.isDoubleCapableSlab && state.getValue(PART) == ScriptBlockShapes.PART_DOUBLE) {
            return m.opaqueDouble;
        }
        return m.opaqueNormal;
    }

    /** Динамическое значение {@code BlockStateBase#canOcclude()} для {@link com.scriptcraft.mixin.BlockStateBaseMixin}. */
    public boolean canOccludeDynamic(BlockState state) {
        FastMeta m = meta();
        if (m.isDoubleCapableSlab && state.getValue(PART) == ScriptBlockShapes.PART_DOUBLE) {
            return m.canOccludeDouble;
        }
        return m.canOccludeNormal;
    }

    /** Имеет ли блок полную кубическую геометрию 16×16×16 (включая полнокубные хамелеоны вроде {@code texture_block}). */
    public boolean isFullCubeGeom(BlockState state) {
        FastMeta m = meta();
        if (m.isDoubleCapableSlab && state.getValue(PART) == ScriptBlockShapes.PART_DOUBLE) {
            return m.fullCubeGeomDouble;
        }
        return m.fullCubeGeomNormal;
    }

    /**
     * Должен ли блок отбрасывать ванильную мягкую тень Ambient Occlusion ({@code shadeBrightness = 0.2f}) и перекрывать обзор:
     * да — для всех обычных полных блоков и для полнокубных хамелеонов с {@code block_light: true}, закрашенных непрозрачным блоком.
     */
    public boolean isLightSolidCube(BlockState state, @Nullable BlockGetter level, @Nullable BlockPos pos) {
        if (isOpaqueCube(state)) {
            return true;
        }
        FastMeta m = meta();
        if (!isFullCubeGeom(state) || effectiveBlockLightBlock(state) < 15) {
            return false;
        }
        if (m.isDynamic) {
            return safeBlockEntity(level, pos) instanceof ScriptBlockEntity sbe && sbe.hasOpaqueMimic();
        }
        return true;
    }

    /**
     * Сколько уровней небесного света (0..15) задерживает блок в {@link net.minecraft.world.level.lighting.SkyLightEngine}.
     */
    public int effectiveSkyLightBlock(BlockState state) {
        FastMeta m = meta();
        if (m.isDoubleCapableSlab && state.getValue(PART) == ScriptBlockShapes.PART_DOUBLE) {
            return m.skyLightBlockDouble;
        }
        return m.skyLightBlockNormal;
    }

    /**
     * Сколько уровней блочного света (0..15) задерживает блок в {@link net.minecraft.world.level.lighting.BlockLightEngine}
     * и в {@link #getLightBlock}. Для неполных моделей с {@code block_light: true} это {@code 1}:
     * прямой вертикальный небесный столб останавливается в {@code ChunkSkyLightSources}, а лампы помещения
     * ровно освещают внутренние грани модели вместо провала в чёрный {@code 0}.
     */
    public int effectiveBlockLightBlock(BlockState state) {
        FastMeta m = meta();
        if (m.isDoubleCapableSlab && state.getValue(PART) == ScriptBlockShapes.PART_DOUBLE) {
            return m.blockLightBlockDouble;
        }
        return m.blockLightBlockNormal;
    }

    protected int effectiveLightBlock(BlockState state) {
        return effectiveSkyLightBlock(state);
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
        if (isOpaqueCube(state)) {
            return Shapes.block();
        }
        if (useShapeForLightOcclusion(state)) {
            return getShape(state, level, pos, CollisionContext.empty());
        }
        return Shapes.empty();
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return isOpaqueCube(state) ? Shapes.block() : Shapes.empty();
    }

    @Override
    @SuppressWarnings("deprecation")
    public boolean useShapeForLightOcclusion(BlockState state) {
        FastMeta m = meta();
        if (m.isDoubleCapableSlab && state.getValue(PART) == ScriptBlockShapes.PART_DOUBLE) {
            return m.useShapeLightDouble;
        }
        return m.useShapeLightNormal;
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getLightBlock(BlockState state, BlockGetter level, BlockPos pos) {
        int lb = effectiveBlockLightBlock(state);
        return lb >= 15 ? level.getMaxLightLevel() : lb;
    }

    @Override
    @SuppressWarnings("deprecation")
    public float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return isLightSolidCube(state, level, pos) ? 0.2f : 1.0f;
    }

    @Nullable
    private static BlockEntity safeBlockEntity(@Nullable BlockGetter level, @Nullable BlockPos pos) {
        if (level == null || pos == null) {
            return null;
        }
        try {
            return level.getBlockEntity(pos);
        } catch (IndexOutOfBoundsException | IllegalArgumentException ignored) {
            return null;
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        FastMeta m = meta();
        if (m.isSimpleCube) {
            return Shapes.block();
        }
        if (m.isHitboxOnAnimate && m.def != null && safeBlockEntity(level, pos) instanceof ScriptBlockEntity sbe) {
            long gt = sbe.getLevel() != null ? sbe.getLevel().getGameTime() : 0L;
            GeoHitboxExtractor.ModelLayout animFrame = sbe.currentFrameLayout(m.def, state, gt);
            if (animFrame != null) {
                return animFrame.originShape();
            }
        }
        return ScriptBlockShapes.getShape(m.def, state, level, pos);
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        FastMeta m = meta();
        if (m.needsBe || anyRuntimeStaticBe) {
            if (safeBlockEntity(level, pos) instanceof ScriptBlockEntity sbe && sbe.dynamicCollision() >= 0) {
                if (sbe.dynamicCollision() == 0) {
                    return Shapes.empty();
                }
                return getShape(state, level, pos, context);
            }
        }
        if (!m.collision) {
            return Shapes.empty();
        }
        return getShape(state, level, pos, context);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(
            Level level, BlockState state, net.minecraft.world.level.block.entity.BlockEntityType<T> type) {
        FastMeta m = meta();
        if (level.isClientSide || !m.isHitboxOnAnimate || type != ScriptRegistries.SCRIPT_BLOCK_ENTITY.get()) {
            return null;
        }
        return (lvl, p, st, be) -> {
            if (be instanceof ScriptBlockEntity sbe) {
                ScriptBlockEntity.serverTick(lvl, p, st, sbe);
            }
        };
    }

    @Override
    @SuppressWarnings("deprecation")
    public boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        if (effectiveSkyLightBlock(state) > 0) {
            return false;
        }
        if (useShapeForLightOcclusion(state)) {
            return false;
        }
        return true;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LIGHT, FACING, PART);
    }

    @Override
    @SuppressWarnings("deprecation")
    public boolean canBeReplaced(BlockState state, BlockPlaceContext ctx) {
        BlockDefinition def = definition();
        if (def == null) {
            return super.canBeReplaced(state, ctx);
        }
        ItemStack stack = ctx.getItemInHand();
        int part = state.getValue(PART);
        if (BlockDefinition.SHAPE_SLAB.equals(def.shape()) && part != ScriptBlockShapes.PART_DOUBLE && stack.is(this.asItem())) {
            if (ctx.replacingClickedOnBlock()) {
                boolean upperClick = ctx.getClickLocation().y - (double) ctx.getClickedPos().getY() > 0.5D;
                Direction clickedFace = ctx.getClickedFace();
                if (part == ScriptBlockShapes.PART_BOTTOM) {
                    return clickedFace == Direction.UP || (upperClick && clickedFace.getAxis().isHorizontal());
                } else {
                    return clickedFace == Direction.DOWN || (!upperClick && clickedFace.getAxis().isHorizontal());
                }
            }
            return true;
        }
        if (BlockDefinition.SHAPE_VERTICAL_SLAB.equals(def.shape()) && part != ScriptBlockShapes.PART_DOUBLE && stack.is(this.asItem())) {
            if (ctx.replacingClickedOnBlock()) {
                Direction slabFacing = state.getValue(FACING);
                return ctx.getClickedFace() == slabFacing;
            }
            return true;
        }
        return super.canBeReplaced(state, ctx);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockDefinition def = definition();
        BlockPos pos = context.getClickedPos();
        Level level = context.getLevel();
        BlockState existing = level.getBlockState(pos);

        // Слияние второго полублока / вертикальной плиты в двойной блок (PART_DOUBLE)
        if (def != null && existing.is(this)) {
            if (BlockDefinition.SHAPE_SLAB.equals(def.shape()) || BlockDefinition.SHAPE_VERTICAL_SLAB.equals(def.shape())) {
                return existing.setValue(PART, ScriptBlockShapes.PART_DOUBLE).setValue(LIGHT, def.light());
            }
        }

        BlockState state = defaultBlockState().setValue(LIGHT, def == null ? 0 : def.light());
        if (def == null) {
            return state;
        }

        // Если предмет скопирован через СКМ (BlockStateTag), восстанавливаем точные оси (FACING / PART)
        // ещё до canPlace() и placeBlock() — одинаково на клиенте и сервере, независимо от поворота игрока.
        CompoundTag itemTag = context.getItemInHand().getTag();
        CompoundTag bsTag = (itemTag != null && itemTag.contains("BlockStateTag", net.minecraft.nbt.Tag.TAG_COMPOUND))
                ? itemTag.getCompound("BlockStateTag") : null;
        boolean hasSavedFacing = false;
        if (def.rotatable()) {
            Direction facing = null;
            if (bsTag != null && bsTag.contains("facing", net.minecraft.nbt.Tag.TAG_STRING)) {
                facing = Direction.byName(bsTag.getString("facing"));
                if (facing != null) {
                    hasSavedFacing = true;
                }
            }
            if (facing == null) {
                facing = BlockDefinition.FACING_ALL.equals(def.facing())
                        && !BlockDefinition.SHAPE_STAIRS.equals(def.shape())
                        && !BlockDefinition.SHAPE_VERTICAL_SLAB.equals(def.shape())
                        && !BlockDefinition.SHAPE_SLOPE.equals(def.shape())
                        ? context.getNearestLookingDirection().getOpposite()
                        : context.getHorizontalDirection().getOpposite();
            }
            state = state.setValue(FACING, facing);
        }

        if (bsTag != null && bsTag.contains("part", net.minecraft.nbt.Tag.TAG_STRING)) {
            try {
                int savedPart = Integer.parseInt(bsTag.getString("part"));
                if (savedPart >= 0 && savedPart <= 9) {
                    return state.setValue(PART, savedPart);
                }
            } catch (NumberFormatException ignored) {
            }
        }
        if (hasSavedFacing && BlockDefinition.SHAPE_CUBE.equals(def.shape())) {
            return state;
        }

        Direction clickedFace = context.getClickedFace();
        boolean topHalf = clickedFace == Direction.DOWN
                || (clickedFace != Direction.UP && (context.getClickLocation().y - (double) pos.getY() > 0.5D));

        return switch (def.shape()) {
            case BlockDefinition.SHAPE_SLAB, BlockDefinition.SHAPE_SLOPE ->
                    state.setValue(PART, topHalf ? ScriptBlockShapes.PART_TOP : ScriptBlockShapes.PART_BOTTOM);
            case BlockDefinition.SHAPE_STAIRS ->
                    state.setValue(PART, ScriptBlockShapes.computeStairsPart(state, level, pos, topHalf));
            default -> state;
        };
    }

    @Override
    @SuppressWarnings("deprecation")
    public BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                  LevelAccessor level, BlockPos currentPos, BlockPos neighborPos) {
        BlockDefinition def = definition();
        if (def != null) {
            if (BlockDefinition.SHAPE_STAIRS.equals(def.shape()) && direction.getAxis().isHorizontal()) {
                boolean top = ScriptBlockShapes.isTopStairsPart(state.getValue(PART));
                return state.setValue(PART, ScriptBlockShapes.computeStairsPart(state, level, currentPos, top));
            }
            if (BlockDefinition.SHAPE_PANE.equals(def.shape()) && direction.getAxis().isHorizontal()) {
                BlockEntity be = level.getBlockEntity(currentPos);
                if (be != null && level.isClientSide()) {
                    be.requestModelDataUpdate();
                }
            }
        }
        return super.updateShape(state, direction, neighborState, level, currentPos, neighborPos);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        FastMeta m = meta();
        BlockDefinition def = m.def;
        if (!level.isClientSide && def != null && state.getValue(LIGHT) != def.light()) {
            level.setBlock(pos, state.setValue(LIGHT, def.light()), Block.UPDATE_ALL);
        }
        if (!level.isClientSide && effectiveRedstonePower(level, pos, m) > 0) {
            level.updateNeighborsAt(pos, this);
        }
        if (!level.isClientSide && m.isGeoHitbox && def != null) {
            placeGeoColliders(level, pos, state, def);
        }
        if (m.gravity) {
            scheduleFall(level, pos);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock())) {
            FastMeta m = meta();
            boolean powered = !level.isClientSide && effectiveRedstonePower(level, pos, m) > 0;
            if (!level.isClientSide && m.isGeoHitbox && m.def != null) {
                removeGeoColliders(level, pos, state, m.def);
            }
            if (m.needsBe || anyRuntimeStaticBe) {
                super.onRemove(state, level, pos, newState, movedByPiston);
            }
            if (powered) {
                level.updateNeighborsAt(pos, this);
            }
        } else if (meta().needsBe || anyRuntimeStaticBe) {
            super.onRemove(state, level, pos, newState, movedByPiston);
        }
    }

    public void placeGeoColliders(Level level, BlockPos pos, BlockState state, BlockDefinition def) {
        Direction dir = def.rotatable() ? state.getValue(FACING) : Direction.NORTH;
        int roll = (def.roll() && level.getBlockEntity(pos) instanceof ScriptBlockEntity sbe) ? sbe.roll() : 0;
        java.util.Set<BlockPos> offsets = def.hitboxOnAnimate()
                ? GeoHitboxExtractor.sweptNeighborCellsFor(def, dir, roll)
                : GeoHitboxExtractor.layoutFor(def, dir, roll).neighborCells().keySet();
        if (offsets.isEmpty()) return;
        BlockState colliderState = ScriptRegistries.GEO_COLLIDER.get().defaultBlockState();
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        for (BlockPos offset : offsets) {
            BlockPos target = pos.offset(offset);
            BlockState existing = level.getBlockState(target);
            if (existing.isAir() || existing.canBeReplaced()) {
                level.setBlock(target, colliderState, flags);
                if (level.getBlockEntity(target) instanceof ScriptGeoColliderEntity colliderBe) {
                    colliderBe.setParent(pos, def.id(), def.rotatable() ? dir : null);
                }
            }
        }
    }

    public void removeGeoColliders(Level level, BlockPos pos, BlockState state, BlockDefinition def) {
        int roll = (def.roll() && level.getBlockEntity(pos) instanceof ScriptBlockEntity sbe) ? sbe.roll() : 0;
        removeGeoCollidersWithRoll(level, pos, state, def, roll);
    }

    private void removeGeoCollidersWithRoll(Level level, BlockPos pos, BlockState state, BlockDefinition def, int roll) {
        Direction dir = def.rotatable() ? state.getValue(FACING) : Direction.NORTH;
        java.util.Set<BlockPos> offsets = def.hitboxOnAnimate()
                ? GeoHitboxExtractor.sweptNeighborCellsFor(def, dir, roll)
                : GeoHitboxExtractor.layoutFor(def, dir, roll).neighborCells().keySet();
        if (offsets.isEmpty()) return;
        BlockState air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        for (BlockPos offset : offsets) {
            BlockPos target = pos.offset(offset);
            if (level.getBlockEntity(target) instanceof ScriptGeoColliderEntity colliderBe
                    && pos.equals(colliderBe.parentPos())) {
                level.setBlock(target, air, flags);
            }
        }
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        BlockDefinition def = definition();
        if (def == null || (!def.dynamic() && !def.roll())) {
            return;
        }
        CompoundTag beTag = BlockItem.getBlockEntityData(stack);
        if (beTag == null || beTag.isEmpty()) {
            return;
        }
        if (level.getBlockEntity(pos) instanceof ScriptBlockEntity sbe) {
            if (level.isClientSide) {
                CompoundTag merged = sbe.saveWithoutMetadata();
                merged.merge(beTag);
                sbe.load(merged);
            } else {
                CompoundTag merged = sbe.saveWithoutMetadata();
                CompoundTag before = merged.copy();
                merged.merge(beTag);
                if (!merged.equals(before)) {
                    sbe.load(merged);
                }
                if (def.isGeoHitbox() && sbe.roll() != 0) {
                    removeGeoCollidersWithRoll(level, pos, state, def, 0);
                    placeGeoColliders(level, pos, state, def);
                }
                sbe.syncToClients();
            }
        }
    }

    // ==================== РЕДСТОУН СИГНАЛ ====================

    private static int effectiveRedstonePower(BlockGetter level, BlockPos pos, FastMeta m) {
        if (m.needsBe || anyRuntimeStaticBe) {
            BlockEntity be = safeBlockEntity(level, pos);
            if (be instanceof ScriptBlockEntity sbe && sbe.dynamicSignal() >= 0) {
                return sbe.dynamicSignal();
            }
        }
        return m.redstonePower;
    }

    @Override
    @SuppressWarnings("deprecation")
    public boolean isSignalSource(BlockState state) {
        return meta().redstonePower > 0 || anyRuntimeStaticBe;
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return effectiveRedstonePower(level, pos, meta());
    }

    @Override
    public boolean canConnectRedstone(BlockState state, BlockGetter level, BlockPos pos, @Nullable Direction direction) {
        return effectiveRedstonePower(level, pos, meta()) > 0;
    }

    // ==================== ДИНАМИЧЕСКИЕ БЛОКИ-ХАМЕЛЕОНЫ (dynamic: true) ====================

    @Override
    @SuppressWarnings("deprecation")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        BlockDefinition def = definition();
        ItemStack held = player.getItemInHand(hand);

        // Поворот по оси на 90° для любых блоков (Geo, обычных и dynamic) с roll: true — только в креативе ПКМ пустой рукой
        if (def != null && def.roll() && player.isCreative() && !player.isShiftKeyDown() && held.isEmpty()) {
            if (level.getBlockEntity(pos) instanceof ScriptBlockEntity sbe) {
                if (!level.isClientSide) {
                    if (def.isAutoHitbox()) {
                        removeGeoColliders(level, pos, state, def);
                    }
                    sbe.setRoll(sbe.roll() + 1);
                    if (def.isAutoHitbox()) {
                        placeGeoColliders(level, pos, state, def);
                    }
                    level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.4f, 1.25f);
                }
                return InteractionResult.sidedSuccess(level.isClientSide);
            }
        }

        if (def != null && def.inventoryRows() > 0 && !player.isShiftKeyDown()) {
            if (!level.isClientSide && player instanceof net.minecraft.server.level.ServerPlayer sp) {
                String invTitle = def.inventoryTitle() != null && !def.inventoryTitle().isBlank()
                        ? def.inventoryTitle()
                        : (def.displayName() != null ? def.displayName() : "Хранилище");
                com.scriptcraft.world.BlockStorageManager.openInventory(sp, level, pos, def.inventoryRows(), invTitle);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        if (def == null || !def.dynamic()) {
            return super.use(state, level, pos, player, hand, hit);
        }
        // Обычный Shift + ПКМ по текстурированным блокам не перехватываем — игрок может спокойно ставить блоки вприсядку.
        if (player.isShiftKeyDown()) {
            return InteractionResult.PASS;
        }
        net.minecraft.world.phys.Vec3 loc = hit.getLocation();
        return handleDynamicInteract(level, pos, player, hand, hit.getDirection(),
                false, false, false,
                loc.x - pos.getX(), loc.y - pos.getY(), loc.z - pos.getZ());
    }

    public InteractionResult handleDynamicInteract(Level level, BlockPos pos, Player player,
                                                   InteractionHand hand, Direction clickedFace,
                                                   boolean ctrlHeld, boolean shiftHeld) {
        return handleDynamicInteract(level, pos, player, hand, clickedFace, ctrlHeld, shiftHeld, false, 0.5, 0.5, 0.5);
    }

    /**
     * Общий обработчик ПКМ по динамическому блоку-хамелеону (обычный ПКМ, Ctrl+ПКМ и Alt+ПКМ через DynamicBlockClickPacket):
     * - Обычный ПКМ с блоком в руке: автоматически применяет текстуру блока на все незакрашенные грани и пустые половины.
     * - Ctrl + ПКМ с блоком в руке: применяет текстуру ТОЛЬКО на наведённую грань целиком (dynamic_faces: true).
     * - Alt + ПКМ с блоком в руке: делит грань на 2 половины по горизонтали (низ/верх или север/юг) и красит наведённую половину (dynamic_split: true).
     * - Alt + Ctrl + ПКМ с блоком в руке: делит грань на 2 половины по вертикали (лево/право) и красит наведённую половину.
     * - Защита от перезаписи (dynamic_replace: false по умолчанию): уже покрашенный блок/грань/половина НЕ переодеваются!
     * - Shift + Ctrl + ПКМ пустой рукой: сброс одной грани; Shift + Alt + ПКМ пустой рукой: сброс одной половины грани.
     * - Обычный Shift + ПКМ (без Ctrl/Alt) не перехватывается.
     */
    public InteractionResult handleDynamicInteract(Level level, BlockPos pos, Player player,
                                                   InteractionHand hand, Direction clickedFace,
                                                   boolean ctrlHeld, boolean shiftHeld, boolean altHeld,
                                                   double hitX, double hitY, double hitZ) {
        if (shiftHeld && !ctrlHeld && !altHeld) {
            return InteractionResult.PASS;
        }
        BlockDefinition def = definition();
        if (def == null || !def.dynamic()) {
            return InteractionResult.PASS;
        }
        if (!canPlayerUseDynamic(player, def.dynamicClick())) {
            return InteractionResult.PASS;
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof ScriptBlockEntity sbe)) {
            return InteractionResult.PASS;
        }
        ItemStack held = player.getItemInHand(hand);
        Direction face = clickedFace != null ? clickedFace : Direction.NORTH;
        int faceIdx = face.get3DDataValue();
        boolean perFace = def.dynamicFaces();
        boolean canSplit = perFace && def.dynamicSplit();
        boolean canReplace = def.dynamicReplace();

        // Shift + Alt + ПКМ пустой рукой — сброс конкретной половины разделённой грани
        if (shiftHeld && altHeld && held.isEmpty() && canSplit && sbe.isFaceTextured(faceIdx)) {
            if (!level.isClientSide) {
                byte curSplit = sbe.faceSplit(faceIdx);
                if (curSplit != ScriptBlockEntity.SPLIT_NONE) {
                    int half = ScriptBlockEntity.halfFromHit(face, curSplit, hitX, hitY, hitZ);
                    sbe.clearFaceHalfMimic(faceIdx, half);
                } else {
                    sbe.clearFaceMimic(faceIdx);
                }
                level.playSound(null, pos, SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.7f, 1.35f);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        // Shift + Ctrl + ПКМ пустой рукой — сброс конкретной грани целиком
        if (shiftHeld && ctrlHeld && held.isEmpty() && perFace && sbe.isFaceTextured(faceIdx)) {
            if (!level.isClientSide) {
                sbe.clearFaceMimic(faceIdx);
                level.playSound(null, pos, SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.7f, 1.25f);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        // Клик с блоком в руке
        if (held.getItem() instanceof BlockItem bi) {
            Block targetBlock = bi.getBlock();
            if (targetBlock instanceof ScriptBlock otherSb) {
                BlockDefinition otherDef = otherSb.definition();
                if (otherDef != null && otherDef.dynamic()) {
                    return InteractionResult.PASS; // Не маскируем хамелеон в пустой хамелеон
                }
            }
            ResourceLocation targetKey = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(targetBlock);
            if (targetKey == null) {
                return InteractionResult.PASS;
            }
            String keyStr = targetKey.toString();

            // Alt + ПКМ (горизонтальное деление: низ/верх) или Alt + Ctrl + ПКМ (вертикальное: лево/право)
            if (altHeld && canSplit) {
                byte reqSplit = ctrlHeld ? ScriptBlockEntity.SPLIT_V : ScriptBlockEntity.SPLIT_H;
                byte curSplit = sbe.faceSplit(faceIdx);
                byte effSplit = (curSplit != ScriptBlockEntity.SPLIT_NONE
                        && (!canReplace || !sbe.isHalfTextured(faceIdx, 0) || !sbe.isHalfTextured(faceIdx, 1)))
                        ? curSplit : reqSplit;
                int half = ScriptBlockEntity.halfFromHit(face, effSplit, hitX, hitY, hitZ);
                if (!canReplace && sbe.isHalfTextured(faceIdx, half)) {
                    if (!level.isClientSide) {
                        level.playSound(null, pos, SoundEvents.WOODEN_BUTTON_CLICK_OFF, SoundSource.BLOCKS, 0.25f, 0.75f);
                    }
                    return InteractionResult.CONSUME;
                }
                if (!level.isClientSide) {
                    sbe.setFaceHalfMimic(faceIdx, effSplit, half, keyStr, -1);
                    SoundType st = targetBlock.defaultBlockState().getSoundType();
                    level.playSound(null, pos, st.getPlaceSound(), SoundSource.BLOCKS, 0.8f, st.getPitch() * 1.08f);
                }
                return InteractionResult.sidedSuccess(level.isClientSide);
            }

            // Ctrl + ПКМ -> применить текстуру ТОЛЬКО на конкретную наведённую грань целиком
            if (ctrlHeld && perFace) {
                if (!canReplace && sbe.isFaceTextured(faceIdx)) {
                    // Грань уже имеет текстуру — не переодеваем!
                    if (!level.isClientSide) {
                        level.playSound(null, pos, SoundEvents.WOODEN_BUTTON_CLICK_OFF, SoundSource.BLOCKS, 0.25f, 0.75f);
                    }
                    return InteractionResult.CONSUME;
                }
                if (!level.isClientSide) {
                    sbe.setFaceMimic(faceIdx, keyStr, -1);
                    SoundType st = targetBlock.defaultBlockState().getSoundType();
                    level.playSound(null, pos, st.getPlaceSound(), SoundSource.BLOCKS, 0.8f, st.getPitch());
                }
                return InteractionResult.sidedSuccess(level.isClientSide);
            }

            // Обычный ПКМ (без Shift) -> автоматически применить текстуру на все незакрашенные грани и пустые половины
            if (!shiftHeld) {
                if (!canReplace) {
                    if (sbe.hasBaseMimic() || sbe.areAllFacesTextured()) {
                        // На всём блоке уже есть текстура — не переодеваем (и позволяем ставить соседние блоки на него!)
                        return InteractionResult.PASS;
                    }
                    if (!level.isClientSide) {
                        boolean changed = sbe.fillUntexturedFaces(keyStr, -1);
                        if (changed) {
                            SoundType st = targetBlock.defaultBlockState().getSoundType();
                            level.playSound(null, pos, st.getPlaceSound(), SoundSource.BLOCKS, 0.8f, st.getPitch());
                        }
                    }
                    return InteractionResult.sidedSuccess(level.isClientSide);
                } else {
                    if (!level.isClientSide) {
                        sbe.setMimic(keyStr, -1);
                        SoundType st = targetBlock.defaultBlockState().getSoundType();
                        level.playSound(null, pos, st.getPlaceSound(), SoundSource.BLOCKS, 0.8f, st.getPitch());
                    }
                    return InteractionResult.sidedSuccess(level.isClientSide);
                }
            }
        }

        return InteractionResult.PASS;
    }

    /** Поворот меняет только UV на выбранной грани. Запрет замены материала сохраняется. */
    public boolean canRotateTexture(Player player, ScriptBlockEntity sbe, Direction face) {
        BlockDefinition def = definition();
        return def != null && def.dynamic() && def.dynamicFaces() && !player.isSpectator()
                && canPlayerUseDynamic(player, def.dynamicClick()) && sbe.isFaceTextured(face.get3DDataValue());
    }

    public void rotateTexture(ServerPlayer player, BlockPos pos, Direction face, int step) {
        ServerLevel level = player.serverLevel();
        if ((step != 1 && step != -1) || !level.mayInteract(player, pos)
                || !(level.getBlockEntity(pos) instanceof ScriptBlockEntity sbe)
                || !canRotateTexture(player, sbe, face)) return;
        if (!com.scriptcraft.world.RegionManager.isAllowed(player, level.dimension().location().toString(),
                pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, "interact")) return;
        if (sbe.rotateTexture(face.get3DDataValue(), step)) {
            level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.3f,
                    step > 0 ? 1.35f : 1.15f);
        }
    }

    public static boolean canPlayerUseDynamic(Player player, String mode) {
        return switch (mode) {
            case BlockDefinition.DYN_CLICK_NONE -> false;
            case BlockDefinition.DYN_CLICK_ALL -> true;
            case BlockDefinition.DYN_CLICK_OP -> player.hasPermissions(2);
            default -> player.isCreative() || player.hasPermissions(2);
        };
    }

    @Override
    public ItemStack getCloneItemStack(BlockState state, HitResult target, BlockGetter level, BlockPos pos, Player player) {
        ItemStack stack = new ItemStack(this.asItem());
        BlockDefinition def = definition();
        if (def != null && (def.dynamic() || def.roll())) {
            BlockEntity be = level.getBlockEntity(pos);
            ScriptBlockEntity sbe = be instanceof ScriptBlockEntity e ? e : null;
            boolean hasMimic = sbe != null && sbe.hasMimic();
            int roll = sbe != null ? sbe.roll() : 0;
            int turns = sbe != null ? sbe.textureTurns() : 0;
            Direction facing = state.getValue(FACING);
            int part = state.getValue(PART);
            boolean hasCustomOrientation = (def.rotatable() && facing != Direction.NORTH) || part != 0;

            if (hasMimic || roll != 0 || turns != 0) {
                CompoundTag beTag = new CompoundTag();
                if (sbe.hasBaseMimic()) {
                    beTag.putString("ScMimic", sbe.mimicBlockId());
                    beTag.putInt("ScFace", sbe.mimicFace());
                }
                for (int i = 0; i < 6; i++) {
                    String fm = sbe.faceMimic(i);
                    if (!fm.isEmpty()) {
                        beTag.putString("ScFace" + i, fm);
                        int fsrc = sbe.faceMimicSrc(i);
                        if (fsrc >= 0) {
                            beTag.putInt("ScFaceSrc" + i, fsrc);
                        }
                    }
                    byte sp = sbe.faceSplit(i);
                    if (sp != ScriptBlockEntity.SPLIT_NONE) {
                        beTag.putByte("ScSplit" + i, sp);
                        String fm2 = sbe.faceMimic2(i);
                        if (!fm2.isEmpty()) {
                            beTag.putString("ScFaceB" + i, fm2);
                            int fsrc2 = sbe.faceMimicSrc2(i);
                            if (fsrc2 >= 0) {
                                beTag.putInt("ScFaceSrcB" + i, fsrc2);
                            }
                        }
                    }
                }
                if (hasMimic || turns != 0) {
                    beTag.putInt("ScTextureTurns", turns);
                }
                if (roll != 0) {
                    beTag.putInt("ScRoll", roll);
                }
                stack.getOrCreateTag().put("BlockEntityTag", beTag);
            }

            // Сохраняем все оси (FACING и PART) в BlockStateTag, чтобы копия ставилась той же стороной
            // независимо от того, куда смотрит игрок, и не ломала ось ScRoll / грани ScFace0..5 / повороты UV.
            if (hasMimic || roll != 0 || turns != 0 || (def.roll() && hasCustomOrientation)) {
                CompoundTag bsTag = new CompoundTag();
                if (def.rotatable()) {
                    bsTag.putString("facing", facing.getSerializedName());
                }
                if (part != 0) {
                    bsTag.putString("part", Integer.toString(part));
                }
                if (!bsTag.isEmpty()) {
                    stack.getOrCreateTag().put("BlockStateTag", bsTag);
                }
            }
        }
        return stack;
    }

    @Override
    @SuppressWarnings("deprecation")
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos from, boolean moving) {
        if (meta().gravity) {
            scheduleFall(level, pos);
        }
    }

    private void scheduleFall(Level level, BlockPos pos) {
        if (meta().gravity && !level.isClientSide) {
            level.scheduleTick(pos, this, 2);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        BlockDefinition def = definition();
        if (def != null && def.gravity() && FallingBlock.isFree(level.getBlockState(pos.below()))) {
            FallingBlockEntity.fall(level, pos, state);
        }
    }

    @Override
    public float getFriction() {
        BlockDefinition def = definition();
        return def == null ? super.getFriction() : def.friction();
    }

    @Override
    public float getSpeedFactor() {
        BlockDefinition def = definition();
        return def == null ? super.getSpeedFactor() : def.speed();
    }

    @Override
    public float getJumpFactor() {
        BlockDefinition def = definition();
        return def == null ? super.getJumpFactor() : def.jump();
    }

    @Override
    public int getFlammability(BlockState state, BlockGetter level, BlockPos pos, Direction face) {
        BlockDefinition def = definition();
        return def == null ? 0 : def.burn();
    }

    @Override
    public int getFireSpreadSpeed(BlockState state, BlockGetter level, BlockPos pos, Direction face) {
        BlockDefinition def = definition();
        return def == null ? 0 : def.spread();
    }

    @Override
    @SuppressWarnings("deprecation")
    public BlockState rotate(BlockState state, Rotation rotation) {
        BlockDefinition def = definition();
        return def != null && def.rotatable() ? state.setValue(FACING, rotation.rotate(state.getValue(FACING))) : state;
    }

    @Override
    @SuppressWarnings("deprecation")
    public BlockState mirror(BlockState state, Mirror mirror) {
        BlockDefinition def = definition();
        return def != null && def.rotatable() ? state.rotate(mirror.getRotation(state.getValue(FACING))) : state;
    }

    @Override
    public String getDescriptionId() {
        BlockDefinition def = definition();
        return def == null ? super.getDescriptionId() : "block." + def.namespace() + "." + def.path();
    }

    @Override
    public MutableComponent getName() {
        BlockDefinition def = definition();
        if (def == null) {
            return unboundName();
        }
        return def.displayName() != null
                ? com.scriptcraft.util.TextFormat.formatItemName(def.displayName())
                : Component.translatable(getDescriptionId());
    }

    @Override
    @SuppressWarnings("deprecation")
    public float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        BlockDefinition def = definition();
        if (def == null) {
            return super.getDestroyProgress(state, player, level, pos);
        }
        float hardness = def.hardness();
        if (hardness < 0) {
            return 0f;
        }
        if (hardness == 0) {
            return 1f;
        }
        int divider = canHarvestBlock(state, level, pos, player) ? 30 : 100;
        return player.getDigSpeed(state, pos) / hardness / divider;
    }

    @Override
    public boolean canHarvestBlock(BlockState state, BlockGetter level, BlockPos pos, Player player) {
        BlockDefinition def = definition();
        if (def == null || !def.requiresTool()) {
            return true;
        }
        return player.getMainHandItem().isCorrectToolForDrops(state);
    }

    @Override
    public float getExplosionResistance() {
        BlockDefinition def = definition();
        return def == null ? super.getExplosionResistance() : def.resistance();
    }

    @Override
    @SuppressWarnings("deprecation")
    public SoundType getSoundType(BlockState state) {
        BlockDefinition def = definition();
        return def == null ? super.getSoundType(state) : def.soundType();
    }

    @Override
    @SuppressWarnings("deprecation")
    public List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
        BlockDefinition def = definition();
        ResourceLocation tableId = def != null ? ResourceLocation.tryBuild(def.namespace(), "blocks/" + def.path())
                : fallbackLootTable();
        if (tableId != null) {
            ServerLevel level = builder.getLevel();
            MinecraftServer server = level.getServer();
            LootTable table = server.getLootData().getLootTable(tableId);
            if (table != LootTable.EMPTY) {
                LootParams params = builder.withParameter(LootContextParams.BLOCK_STATE, state).create(LootContextParamSets.BLOCK);
                return table.getRandomItems(params);
            }
        }
        int count = 1;
        if (def != null && (BlockDefinition.SHAPE_SLAB.equals(def.shape()) || BlockDefinition.SHAPE_VERTICAL_SLAB.equals(def.shape()))
                && state.getValue(PART) == ScriptBlockShapes.PART_DOUBLE) {
            count = 2;
        }
        return List.of(new ItemStack(asItem(), count));
    }
}
