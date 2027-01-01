package com.scriptcraft.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.scriptcraft.client.PlayerBoneScaleTracker;
import com.scriptcraft.client.StudioAnimEditor;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.CapeLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Исправление и настройка плаща в Редакторе анимаций и во время проигрывания анимаций (v1.5.8):
 * 1) Скрывает плащ, если в Редакторе анимаций выключен тумблер «Плащ».
 * 2) Привязывает плащ к трансформациям торса ({@code model.body.translateAndRotate}),
 *    чтобы плащ двигался и поворачивался вместе со спиной игрока, а не зависал на месте!
 */
@Mixin(CapeLayer.class)
public abstract class CapeLayerMixin extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    protected CapeLayerMixin(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
        super(parent);
    }

    @Inject(
            method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/player/AbstractClientPlayer;FFFFFF)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void scriptcraft$maybeHideCapeInStudio(PoseStack poseStack, MultiBufferSource buffer, int packedLight,
                                                   AbstractClientPlayer player, float limbSwing, float limbSwingAmount,
                                                   float partialTick, float ageInTicks, float netHeadYaw, float headPitch,
                                                   CallbackInfo ci) {
        if (StudioAnimEditor.shouldHideCape()) {
            ci.cancel();
        }
    }

    @Inject(
            method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/player/AbstractClientPlayer;FFFFFF)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V", ordinal = 0)
    )
    private void scriptcraft$attachCapeToAnimatedTorso(PoseStack poseStack, MultiBufferSource buffer, int packedLight,
                                                        AbstractClientPlayer player, float limbSwing, float limbSwingAmount,
                                                        float partialTick, float ageInTicks, float netHeadYaw, float headPitch,
                                                        CallbackInfo ci) {
        if (StudioAnimEditor.isRenderingPreview() || PlayerBoneScaleTracker.isEntityAnimated(player)) {
            this.getParentModel().body.translateAndRotate(poseStack);
        }
    }
}
