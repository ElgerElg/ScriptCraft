package com.scriptcraft.mixin;

import com.scriptcraft.client.ClientPiPCameraEngine;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * При внеэкранном рендере PiP-камеры или зеркала {@link Camera#setup} использует сохранённые
 * {@code eyeHeight}/{@code eyeHeightOld} игрока (~1.62 блока), из-за чего камера смещалась вверх.
 * Миксин задаёт точные мировые координаты и углы активной PiP-камеры, не затрагивая состояние
 * {@code eyeHeight} основной камеры игрока.
 */
@Mixin(Camera.class)
public abstract class CameraPiPMixin {
    @Shadow
    protected abstract void setRotation(float yRot, float xRot);

    @Shadow
    protected abstract void setPosition(double x, double y, double z);

    @Inject(
            method = "setup(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/world/entity/Entity;ZZF)V",
            at = @At("TAIL")
    )
    private void scriptcraft$overridePiPCameraPose(BlockGetter level, Entity entity, boolean detached,
                                                   boolean thirdPersonReverse, float partialTick, CallbackInfo ci) {
        if (ClientPiPCameraEngine.isRenderingPiP()) {
            this.setRotation(ClientPiPCameraEngine.activeYaw(), ClientPiPCameraEngine.activePitch());
            this.setPosition(
                    ClientPiPCameraEngine.activeCamX(),
                    ClientPiPCameraEngine.activeCamY(),
                    ClientPiPCameraEngine.activeCamZ()
            );
        }
    }
}
