package com.scriptcraft.registry;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.Property;
import org.jetbrains.annotations.Nullable;

/**
 * Хранит ссылку на главный Geo-блок, которому принадлежит эта ячейка хитбокса,
 * а также его логический ID ({@code ParentBlock}), координаты ({@code ParentPos},
 * {@code ParentX/Y/Z}) и направление ({@code ParentFacing}) в NBT для удобного
 * чтения из скриптов ({@code nbt "ParentBlock" of loop-block}, {@code parent block of ...}).
 */
public class ScriptGeoColliderEntity extends BlockEntity {
    public static final String TAG_PARENT_POS = "ParentPos";
    public static final String TAG_PARENT_BLOCK = "ParentBlock";
    public static final String TAG_PARENT_FACING = "ParentFacing";
    public static final String TAG_PARENT_X = "ParentX";
    public static final String TAG_PARENT_Y = "ParentY";
    public static final String TAG_PARENT_Z = "ParentZ";

    @Nullable
    private BlockPos parentPos;
    @Nullable
    private String parentBlockId;
    @Nullable
    private String parentFacing;

    public ScriptGeoColliderEntity(BlockPos pos, BlockState state) {
        super(ScriptRegistries.GEO_COLLIDER_ENTITY.get(), pos, state);
    }

    @Nullable
    public BlockPos parentPos() {
        return parentPos;
    }

    @Nullable
    public String parentBlockId() {
        return resolveParentBlockId();
    }

    @Nullable
    public String parentFacing() {
        return resolveParentFacing();
    }

    public void setParentPos(BlockPos parentPos) {
        setParent(parentPos, null, null);
    }

    public void setParent(BlockPos parentPos, @Nullable String parentBlockId, @Nullable Direction facing) {
        this.parentPos = parentPos == null ? null : parentPos.immutable();
        this.parentBlockId = (parentBlockId != null && !parentBlockId.isBlank()) ? parentBlockId.strip() : null;
        this.parentFacing = facing != null ? facing.getSerializedName() : null;
        resolveParentBlockId();
        resolveParentFacing();
        setChanged();
        if (level != null && !level.isClientSide) {
            BlockState st = getBlockState();
            level.sendBlockUpdated(worldPosition, st, st, 3);
        }
    }

    @Nullable
    public String resolveParentBlockId() {
        if (parentBlockId != null && !parentBlockId.isBlank()) {
            return parentBlockId;
        }
        if (parentPos != null && level != null && level.isLoaded(parentPos)) {
            BlockState st = level.getBlockState(parentPos);
            Block blk = st.getBlock();
            if (!st.isAir() && !(blk instanceof ScriptGeoColliderBlock)) {
                String id = Bindings.Snapshot.logicalBlockId(blk);
                if (id != null && !id.isBlank()) {
                    parentBlockId = id;
                    return id;
                }
            }
        }
        return null;
    }

    @Nullable
    public String resolveParentFacing() {
        if (parentFacing != null && !parentFacing.isBlank()) {
            return parentFacing;
        }
        if (parentPos != null && level != null && level.isLoaded(parentPos)) {
            BlockState st = level.getBlockState(parentPos);
            if (st.hasProperty(ScriptBlock.FACING)) {
                parentFacing = st.getValue(ScriptBlock.FACING).getSerializedName();
                return parentFacing;
            }
            for (Property<?> prop : st.getProperties()) {
                if (prop instanceof DirectionProperty dp && "facing".equalsIgnoreCase(prop.getName())) {
                    parentFacing = st.getValue(dp).getSerializedName();
                    return parentFacing;
                }
            }
        }
        return null;
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if (parentPos != null) {
            tag.put(TAG_PARENT_POS, NbtUtils.writeBlockPos(parentPos));
            tag.putInt(TAG_PARENT_X, parentPos.getX());
            tag.putInt(TAG_PARENT_Y, parentPos.getY());
            tag.putInt(TAG_PARENT_Z, parentPos.getZ());
        }
        String blkId = resolveParentBlockId();
        if (blkId != null && !blkId.isBlank()) {
            tag.putString(TAG_PARENT_BLOCK, blkId);
        }
        String face = resolveParentFacing();
        if (face != null && !face.isBlank()) {
            tag.putString(TAG_PARENT_FACING, face);
        }
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        if (tag.contains(TAG_PARENT_POS)) {
            parentPos = NbtUtils.readBlockPos(tag.getCompound(TAG_PARENT_POS));
        } else if (tag.contains(TAG_PARENT_X) && tag.contains(TAG_PARENT_Y) && tag.contains(TAG_PARENT_Z)) {
            parentPos = new BlockPos(tag.getInt(TAG_PARENT_X), tag.getInt(TAG_PARENT_Y), tag.getInt(TAG_PARENT_Z));
        }
        if (tag.contains(TAG_PARENT_BLOCK)) {
            String s = tag.getString(TAG_PARENT_BLOCK);
            parentBlockId = s.isBlank() ? null : s.strip();
        }
        if (tag.contains(TAG_PARENT_FACING)) {
            String f = tag.getString(TAG_PARENT_FACING);
            parentFacing = f.isBlank() ? null : f.strip();
        }
    }

    @Override
    public CompoundTag getUpdateTag() {
        return saveWithoutMetadata();
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
