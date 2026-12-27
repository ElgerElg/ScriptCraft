package com.scriptcraft.registry;

import com.scriptcraft.script.parser.BlockDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Невидимый прокси-блок для многоблочных 3D Geo-моделей (hitbox: auto / geo_hitbox: true):
 * - берёт срез геометрии .geo.json в данной ячейке;
 * - проксирует коллизию, твёрдость, звуки шагов, ПКМ, Pick Block и поломку на главный блок.
 */
public class ScriptGeoColliderBlock extends Block implements EntityBlock {

    public ScriptGeoColliderBlock() {
        super(BlockBehaviour.Properties.of()
                .strength(1.5f, 6f)
                .noOcclusion()
                .dynamicShape()
                .isViewBlocking((state, level, pos) -> false)
                .isSuffocating((state, level, pos) -> false));
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ScriptGeoColliderEntity(pos, state);
    }

    @Override
    @SuppressWarnings("deprecation")
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return Shapes.empty();
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.empty();
    }

    @Override
    @SuppressWarnings("deprecation")
    public boolean useShapeForLightOcclusion(BlockState state) {
        return false;
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getLightBlock(BlockState state, BlockGetter level, BlockPos pos) {
        return 0;
    }

    @Override
    @SuppressWarnings("deprecation")
    public float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return 1.0f;
    }

    @Override
    @SuppressWarnings("deprecation")
    public boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }

    @Nullable
    private static BlockEntity safeGetBlockEntity(@Nullable BlockGetter level, @Nullable BlockPos pos) {
        if (level == null || pos == null) {
            return null;
        }
        if (level instanceof LevelReader lr && !lr.hasChunkAt(pos)) {
            return null;
        }
        try {
            return level.getBlockEntity(pos);
        } catch (IndexOutOfBoundsException | IllegalArgumentException ignored) {
            return null;
        }
    }

    @Nullable
    private static BlockState safeGetBlockState(@Nullable BlockGetter level, @Nullable BlockPos pos) {
        if (level == null || pos == null) {
            return null;
        }
        if (level instanceof LevelReader lr && !lr.hasChunkAt(pos)) {
            return null;
        }
        try {
            return level.getBlockState(pos);
        } catch (IndexOutOfBoundsException | IllegalArgumentException ignored) {
            return null;
        }
    }

    @Nullable
    private static BlockPos parentPos(BlockGetter level, BlockPos pos) {
        if (safeGetBlockEntity(level, pos) instanceof ScriptGeoColliderEntity gce) {
            return gce.parentPos();
        }
        return null;
    }

    @Nullable
    private static ScriptBlock parentScriptBlock(BlockGetter level, BlockPos parentPos) {
        BlockState st = safeGetBlockState(level, parentPos);
        return st != null && st.getBlock() instanceof ScriptBlock sb ? sb : null;
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        BlockPos pPos = parentPos(level, pos);
        if (pPos == null || pPos.equals(pos)) return Shapes.empty();
        BlockState pState = safeGetBlockState(level, pPos);
        if (pState == null || !(pState.getBlock() instanceof ScriptBlock sb)) return Shapes.empty();
        BlockDefinition def = sb.definition();
        BlockEntity parentBe = safeGetBlockEntity(level, pPos);
        if (def != null && def.hitboxOnAnimate() && parentBe instanceof ScriptBlockEntity sbe) {
            long gt = sbe.getLevel() != null ? sbe.getLevel().getGameTime() : 0L;
            GeoHitboxExtractor.ModelLayout animFrame = sbe.currentFrameLayout(def, pState, gt);
            if (animFrame != null) {
                VoxelShape sliced = animFrame.neighborCells().get(pos.subtract(pPos));
                return sliced != null ? sliced : Shapes.empty();
            }
        }
        Direction facing = pState.hasProperty(ScriptBlock.FACING) ? pState.getValue(ScriptBlock.FACING) : Direction.NORTH;
        int roll = (def != null && def.roll() && parentBe instanceof ScriptBlockEntity sbe)
                ? sbe.roll() : 0;
        GeoHitboxExtractor.ModelLayout layout = GeoHitboxExtractor.layoutFor(def, facing, roll);
        VoxelShape sliced = layout.neighborCells().get(pos.subtract(pPos));
        return sliced != null ? sliced : Shapes.empty();
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        BlockPos pPos = parentPos(level, pos);
        if (pPos == null || pPos.equals(pos)) return Shapes.empty();
        BlockState pState = safeGetBlockState(level, pPos);
        if (pState == null || !(pState.getBlock() instanceof ScriptBlock sb)) return Shapes.empty();
        BlockDefinition def = sb.definition();
        boolean solid = def == null || def.collision();
        if (safeGetBlockEntity(level, pPos) instanceof ScriptBlockEntity sbe && sbe.dynamicCollision() >= 0) {
            solid = sbe.dynamicCollision() > 0;
        }
        if (!solid) {
            return Shapes.empty();
        }
        return getShape(state, level, pos, context);
    }

    @Override
    public SoundType getSoundType(BlockState state, LevelReader level, BlockPos pos, @Nullable Entity entity) {
        BlockPos pPos = parentPos(level, pos);
        if (pPos != null) {
            ScriptBlock sb = parentScriptBlock(level, pPos);
            if (sb != null && sb.definition() != null) {
                return sb.definition().soundType();
            }
        }
        return super.getSoundType(state, level, pos, entity);
    }

    @Override
    @SuppressWarnings("deprecation")
    public float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        BlockPos pPos = parentPos(level, pos);
        if (pPos != null) {
            BlockState pState = safeGetBlockState(level, pPos);
            if (pState != null && pState.getBlock() instanceof ScriptBlock sb) {
                return sb.getDestroyProgress(pState, player, level, pPos);
            }
        }
        return super.getDestroyProgress(state, player, level, pos);
    }

    @Override
    public ItemStack getCloneItemStack(BlockState state, HitResult target, BlockGetter level, BlockPos pos, Player player) {
        BlockPos pPos = parentPos(level, pos);
        if (pPos != null) {
            BlockState pState = safeGetBlockState(level, pPos);
            if (pState != null && pState.getBlock() instanceof ScriptBlock sb) {
                return sb.getCloneItemStack(pState, target, level, pPos, player);
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    @SuppressWarnings("deprecation")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        BlockPos pPos = parentPos(level, pos);
        if (pPos != null) {
            BlockState pState = level.getBlockState(pPos);
            if (pState.getBlock() instanceof ScriptBlock sb) {
                return sb.use(pState, level, pPos, player, hand, hit.withPosition(pPos));
            }
        }
        return InteractionResult.PASS;
    }

    @Override
    public void playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        super.playerWillDestroy(level, pos, state, player);
        if (!level.isClientSide) {
            BlockPos pPos = parentPos(level, pos);
            if (pPos != null && level.getBlockState(pPos).getBlock() instanceof ScriptBlock) {
                level.destroyBlock(pPos, !player.isCreative(), player);
            }
        }
    }
}
