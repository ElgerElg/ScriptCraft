package com.scriptcraft.mixin;

import com.scriptcraft.client.ClientLoadScreenRenderer;
import com.scriptcraft.client.ClientPiPCameraEngine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderBuffers;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 1) Наивысший приоритет отрисовки (priority = 20000, прямо перед финальным GuiGraphics.flush()):
 *    гарантирует, что загрузочные экраны ScriptCraft рисуются ПОВЕРХ LoadingOverlay / FancyMenu.
 * 2) Хуки PiP-рендера (v1.5.7):
 *    - подмена матрицы проекции (off-axis frustum для настоящего плоского зеркала и укороченный far plane для камер);
 *    - ограничение дистанции прорисовки (getRenderDistance) для ускорения PiP в 4–8 раз;
 *    - пропуск pick(float) внутри PiP, чтобы не тратить CPU на лишние raycast и не портить прицел игрока.
 */
@Mixin(value = GameRenderer.class, priority = 20000)
public abstract class GameRendererMixin {
    @Shadow @Final Minecraft minecraft;
    @Shadow @Final private RenderBuffers renderBuffers;

    @Inject(
            method = "render(FJZ)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;flush()V")
    )
    private void scriptcraft$renderTopPriorityLoadingScreens(float partialTick, long nanoTime, boolean renderLevel, CallbackInfo ci) {
        com.scriptcraft.client.ClientHud.renderTopMost(this.minecraft, this.renderBuffers.bufferSource(), partialTick);
        ClientLoadScreenRenderer.renderTopMostHook(this.minecraft, this.renderBuffers.bufferSource(), partialTick);
    }

    @Inject(method = "getProjectionMatrix(D)Lorg/joml/Matrix4f;", at = @At("HEAD"), cancellable = true)
    private void scriptcraft$pipProjectionMatrix(double fov, CallbackInfoReturnable<Matrix4f> cir) {
        if (ClientPiPCameraEngine.isRenderingPiP()) {
            Matrix4f custom = ClientPiPCameraEngine.activeProjectionMatrix();
            if (custom != null) {
                cir.setReturnValue(new Matrix4f(custom));
            }
        }
    }

    @Inject(method = "getRenderDistance()F", at = @At("RETURN"), cancellable = true)
    private void scriptcraft$pipRenderDistance(CallbackInfoReturnable<Float> cir) {
        if (ClientPiPCameraEngine.isRenderingPiP()) {
            float limit = ClientPiPCameraEngine.activeRenderDistance();
            if (limit > 0f && cir.getReturnValueF() > limit) {
                cir.setReturnValue(limit);
            }
        }
    }

    @Inject(method = "pick(F)V", at = @At("HEAD"), cancellable = true)
    private void scriptcraft$skipPickDuringPiP(float partialTick, CallbackInfo ci) {
        if (ClientPiPCameraEngine.isRenderingPiP()) {
            ci.cancel();
        }
    }
}
