package com.scriptcraft.registry;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Хранит ссылку на главный Geo-блок, которому принадлежит эта ячейка хитбокса.
 */
public class ScriptGeoColliderEntity extends BlockEntity {
    @Nullable
    private BlockPos parentPos;

    public ScriptGeoColliderEntity(BlockPos pos, BlockState state) {
        super(ScriptRegistries.GEO_COLLIDER_ENTITY.get(), pos, state);
    }

    @Nullable
    public BlockPos parentPos() {
        return parentPos;
    }

    public void setParentPos(BlockPos parentPos) {
        this.parentPos = parentPos;
        setChanged();
        if (level != null && !level.isClientSide) {
            BlockState st = getBlockState();
            level.sendBlockUpdated(worldPosition, st, st, 3);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if (parentPos != null) {
            tag.put("ParentPos", NbtUtils.writeBlockPos(parentPos));
        }
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        if (tag.contains("ParentPos")) {
            parentPos = NbtUtils.readBlockPos(tag.getCompound("ParentPos"));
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
