package com.scriptcraft.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.scriptcraft.client.ClientColoredLights;
import com.scriptcraft.client.ColoredLightBufferSource;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Прозрачно подключает цветное RGB-освещение ScriptCraft ко всем 3D-моделям блоков (BlockEntity):
 * кастомным 3D Geo-блокам ({@code define block ... model: ...}), сундукам, табличкам, головам и декору.
 */
@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityRenderDispatcherMixin {

    @ModifyVariable(
            method = "render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V",
            at = @At("HEAD"),
            argsOnly = true,
            ordinal = 0
    )
    private MultiBufferSource scriptcraft$wrapBlockEntityColoredLight(
            MultiBufferSource buffer,
            BlockEntity blockEntity,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource origBuffer
    ) {
        if (!ClientColoredLights.hasAnyActiveLight() || blockEntity == null) {
            return buffer;
        }
        Level level = blockEntity.getLevel();
        if (level == null) {
            return buffer;
        }
        BlockPos pos = blockEntity.getBlockPos();
        int packedLight = LevelRenderer.getLightColor(level, pos);
        return ColoredLightBufferSource.wrapIfLit(
                buffer, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, packedLight);
    }
}
