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
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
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

    protected ScriptBlock() {
        super(Properties.of()
                .strength(1.5f, 6f)
                .lightLevel(state -> state.getValue(LIGHT))
                .noOcclusion()
                .dynamicShape()
                .isViewBlocking((state, level, pos) -> state.getBlock() instanceof ScriptBlock sb && sb.isOpaqueCube(state))
                .isSuffocating((state, level, pos) -> state.getBlock() instanceof ScriptBlock sb && sb.isOpaqueCube(state)
                        && (sb.definition() == null || sb.definition().collision())));
        registerDefaultState(stateDefinition.any()
                .setValue(LIGHT, 0)
                .setValue(FACING, Direction.NORTH)
                .setValue(PART, 0));
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ScriptBlockEntity(pos, state);
    }

    @Override
    @SuppressWarnings("deprecation")
    public RenderShape getRenderShape(BlockState state) {
        BlockDefinition def = definition();
        return def != null && def.isGeo() ? RenderShape.ENTITYBLOCK_ANIMATED : RenderShape.MODEL;
    }

    @Nullable
    public abstract BlockDefinition definition();

    protected abstract MutableComponent unboundName();

    @Nullable
    protected abstract ResourceLocation fallbackLootTable();

    /**
     * Является ли блок полным непрозрачным кубом (для света, теней и удушья).
     * Если {@code def == null} (до синхронизации привязок), возвращает {@code false},
     * чтобы никогда не «отравлять» кэш окклюзии соседних блоков.
     */
    protected boolean isOpaqueCube(BlockState state) {
        BlockDefinition def = definition();
        if (def == null) {
            return false;
        }
        if ((BlockDefinition.SHAPE_SLAB.equals(def.shape()) || BlockDefinition.SHAPE_VERTICAL_SLAB.equals(def.shape()))
                && state.getValue(PART) == ScriptBlockShapes.PART_DOUBLE && !def.isGeo() && !def.dynamic()
                && BlockDefinition.RENDER_SOLID.equals(def.render())) {
            return true;
        }
        if (!def.occludes()) {
            return false;
        }
        if (!def.isAutoHitbox()) {
            return true;
        }
        try {
            return !GeoHitboxExtractor.isCustomShaped(def);
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return isOpaqueCube(state) ? Shapes.block() : Shapes.empty();
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return isOpaqueCube(state) ? Shapes.block() : Shapes.empty();
    }

    @Override
    @SuppressWarnings("deprecation")
    public boolean useShapeForLightOcclusion(BlockState state) {
        return !isOpaqueCube(state);
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getLightBlock(BlockState state, BlockGetter level, BlockPos pos) {
        return isOpaqueCube(state) ? level.getMaxLightLevel() : 0;
    }

    @Override
    @SuppressWarnings("deprecation")
    public float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return isOpaqueCube(state) ? 0.2f : 1.0f;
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
        BlockDefinition def = definition();
        if (def != null && def.hitboxOnAnimate() && safeBlockEntity(level, pos) instanceof ScriptBlockEntity sbe) {
            long gt = sbe.getLevel() != null ? sbe.getLevel().getGameTime() : 0L;
            GeoHitboxExtractor.ModelLayout animFrame = sbe.currentFrameLayout(def, state, gt);
            if (animFrame != null) {
                return animFrame.originShape();
            }
        }
        return ScriptBlockShapes.getShape(def, state, level, pos);
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        BlockDefinition def = definition();
        if (safeBlockEntity(level, pos) instanceof ScriptBlockEntity sbe && sbe.dynamicCollision() >= 0) {
            if (sbe.dynamicCollision() == 0) {
                return Shapes.empty();
            }
            return getShape(state, level, pos, context);
        }
        if (def != null && !def.collision()) {
            return Shapes.empty();
        }
        return getShape(state, level, pos, context);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(
            Level level, BlockState state, net.minecraft.world.level.block.entity.BlockEntityType<T> type) {
        BlockDefinition def = definition();
        if (level.isClientSide || def == null || !def.hitboxOnAnimate() || type != ScriptRegistries.SCRIPT_BLOCK_ENTITY.get()) {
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
        return !isOpaqueCube(state) || super.propagatesSkylightDown(state, level, pos);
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

        if (def.rotatable()) {
            Direction facing = BlockDefinition.FACING_ALL.equals(def.facing())
                    && !BlockDefinition.SHAPE_STAIRS.equals(def.shape())
                    && !BlockDefinition.SHAPE_VERTICAL_SLAB.equals(def.shape())
                    && !BlockDefinition.SHAPE_SLOPE.equals(def.shape())
                    ? context.getNearestLookingDirection().getOpposite()
                    : context.getHorizontalDirection().getOpposite();
            state = state.setValue(FACING, facing);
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
        BlockDefinition def = definition();
        if (!level.isClientSide && def != null && state.getValue(LIGHT) != def.light()) {
            level.setBlock(pos, state.setValue(LIGHT, def.light()), Block.UPDATE_ALL);
        }
        if (!level.isClientSide && effectiveRedstonePower(level, pos, def) > 0) {
            level.updateNeighborsAt(pos, this);
        }
        if (!level.isClientSide && def != null && def.isGeoHitbox()) {
            placeGeoColliders(level, pos, state, def);
        }
        scheduleFall(level, pos);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock())) {
            BlockDefinition def = definition();
            boolean powered = effectiveRedstonePower(level, pos, def) > 0;
            if (!level.isClientSide && def != null && def.isGeoHitbox()) {
                removeGeoColliders(level, pos, state, def);
            }
            super.onRemove(state, level, pos, newState, movedByPiston);
            if (!level.isClientSide && powered) {
                level.updateNeighborsAt(pos, this);
            }
        } else {
            super.onRemove(state, level, pos, newState, movedByPiston);
        }
    }

    public void placeGeoColliders(Level level, BlockPos pos, BlockState state, BlockDefinition def) {
        Direction dir = def.rotatable() ? state.getValue(FACING) : Direction.NORTH;
        int roll = (def.roll() && level.getBlockEntity(pos) instanceof ScriptBlockEntity sbe) ? sbe.roll() : 0;
        java.util.Set<BlockPos> offsets = def.hitboxOnAnimate()
                ? GeoHitboxExtractor.sweptNeighborCellsFor(def, dir, roll)
                : GeoHitboxExtractor.layoutFor(def, dir, roll).neighborCells().keySet();
        BlockState colliderState = ScriptRegistries.GEO_COLLIDER.get().defaultBlockState();
        for (BlockPos offset : offsets) {
            BlockPos target = pos.offset(offset);
            BlockState existing = level.getBlockState(target);
            if (existing.isAir() || existing.canBeReplaced()) {
                level.setBlock(target, colliderState, Block.UPDATE_ALL);
                if (level.getBlockEntity(target) instanceof ScriptGeoColliderEntity colliderBe) {
                    colliderBe.setParent(pos, def.id(), def.rotatable() ? dir : null);
                }
            }
        }
    }

    public void removeGeoColliders(Level level, BlockPos pos, BlockState state, BlockDefinition def) {
        Direction dir = def.rotatable() ? state.getValue(FACING) : Direction.NORTH;
        int roll = (def.roll() && level.getBlockEntity(pos) instanceof ScriptBlockEntity sbe) ? sbe.roll() : 0;
        java.util.Set<BlockPos> offsets = def.hitboxOnAnimate()
                ? GeoHitboxExtractor.sweptNeighborCellsFor(def, dir, roll)
                : GeoHitboxExtractor.layoutFor(def, dir, roll).neighborCells().keySet();
        for (BlockPos offset : offsets) {
            BlockPos target = pos.offset(offset);
            if (level.getBlockEntity(target) instanceof ScriptGeoColliderEntity colliderBe
                    && pos.equals(colliderBe.parentPos())) {
                level.removeBlock(target, false);
            }
        }
    }

    // ==================== РЕДСТОУН СИГНАЛ ====================

    private static int effectiveRedstonePower(BlockGetter level, BlockPos pos, @Nullable BlockDefinition def) {
        BlockEntity be = safeBlockEntity(level, pos);
        if (be instanceof ScriptBlockEntity sbe && sbe.dynamicSignal() >= 0) {
            return sbe.dynamicSignal();
        }
        return def == null ? 0 : def.clampedRedstonePower();
    }

    @Override
    @SuppressWarnings("deprecation")
    public boolean isSignalSource(BlockState state) {
        BlockDefinition def = definition();
        return def != null && def.clampedRedstonePower() > 0;
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return effectiveRedstonePower(level, pos, definition());
    }

    @Override
    public boolean canConnectRedstone(BlockState state, BlockGetter level, BlockPos pos, @Nullable Direction direction) {
        return effectiveRedstonePower(level, pos, definition()) > 0;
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
        if (!canPlayerUseDynamic(player, def.dynamicClick())) {
            return InteractionResult.PASS;
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof ScriptBlockEntity sbe)) {
            return InteractionResult.PASS;
        }

        // Shift + ПКМ пустой рукой — сброс камуфляжа
        if (player.isShiftKeyDown() && held.isEmpty() && sbe.hasMimic()) {
            if (!level.isClientSide) {
                sbe.setMimic("", -1);
                level.playSound(null, pos, SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.7f, 1.1f);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        // Shift + ПКМ (не пустой рукой) по уже замаскированному блоку — переключение грани (-1 auto -> 0..5 -> -1)
        if (player.isShiftKeyDown() && sbe.hasMimic()) {
            if (!level.isClientSide) {
                int nextFace = sbe.mimicFace() >= 5 ? -1 : (sbe.mimicFace() + 1);
                sbe.setMimic(sbe.mimicBlockId(), nextFace);
                level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.4f, 1.3f);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        // Обычный ПКМ с любым блоком в руке — натягиваем текстуру этого блока!
        if (held.getItem() instanceof BlockItem bi) {
            Block targetBlock = bi.getBlock();
            if (targetBlock instanceof ScriptBlock otherSb) {
                BlockDefinition otherDef = otherSb.definition();
                if (otherDef != null && otherDef.dynamic()) {
                    return InteractionResult.PASS; // Не маскируем хамелеон в пустой хамелеон
                }
            }
            ResourceLocation targetKey = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(targetBlock);
            if (targetKey != null) {
                if (!level.isClientSide) {
                    sbe.setMimic(targetKey.toString(), -1);
                    SoundType st = targetBlock.defaultBlockState().getSoundType();
                    level.playSound(null, pos, st.getPlaceSound(), SoundSource.BLOCKS, 0.8f, st.getPitch());
                }
                return InteractionResult.sidedSuccess(level.isClientSide);
            }
        }

        return super.use(state, level, pos, player, hand, hit);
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
            if (be instanceof ScriptBlockEntity sbe && (sbe.hasMimic() || sbe.roll() != 0)) {
                CompoundTag beTag = new CompoundTag();
                if (sbe.hasMimic()) {
                    beTag.putString("ScMimic", sbe.mimicBlockId());
                    beTag.putInt("ScFace", sbe.mimicFace());
                }
                if (sbe.roll() != 0) {
                    beTag.putInt("ScRoll", sbe.roll());
                }
                stack.getOrCreateTag().put("BlockEntityTag", beTag);
            }
        }
        return stack;
    }

    @Override
    @SuppressWarnings("deprecation")
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos from, boolean moving) {
        scheduleFall(level, pos);
    }

    private void scheduleFall(Level level, BlockPos pos) {
        BlockDefinition def = definition();
        if (def != null && def.gravity() && !level.isClientSide) {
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
