package com.scriptcraft.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.scriptcraft.client.ClientColoredLights;
import com.scriptcraft.client.ClientSkinManager;
import com.scriptcraft.client.ColoredLightBufferSource;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerRenderer.class)
public abstract class PlayerRendererMixin {

    @ModifyVariable(
            method = "renderHand",
            at = @At("HEAD"),
            argsOnly = true,
            ordinal = 0
    )
    private MultiBufferSource scriptcraft$coloredLightFirstPersonHand(
            MultiBufferSource buffer,
            PoseStack poseStack,
            MultiBufferSource origBuffer,
            int combinedLight,
            AbstractClientPlayer player,
            ModelPart rendererArm,
            ModelPart rendererArmwear
    ) {
        if (!ClientColoredLights.hasAnyActiveLight() || player == null) {
            return buffer;
        }
        return ColoredLightBufferSource.wrapIfLit(buffer, player.getX(), player.getEyeY() - 0.15D, player.getZ(), combinedLight);
    }

    @Redirect(
            method = "renderHand",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/RenderType;entitySolid(Lnet/minecraft/resources/ResourceLocation;)Lnet/minecraft/client/renderer/RenderType;")
    )
    private RenderType scriptcraft$translucentFirstPersonArm(
            ResourceLocation location,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int combinedLight,
            AbstractClientPlayer player,
            ModelPart rendererArm,
            ModelPart rendererArmwear
    ) {
        if (ClientSkinManager.shouldRenderTranslucent(player)) {
            return RenderType.entityTranslucent(location);
        }
        return RenderType.entitySolid(location);
    }

    @Inject(method = "renderHand", at = @At("HEAD"))
    private void scriptcraft$applyFirstPersonHandScale(
            PoseStack poseStack,
            MultiBufferSource buffer,
            int combinedLight,
            AbstractClientPlayer player,
            ModelPart rendererArm,
            ModelPart rendererArmwear,
            CallbackInfo ci
    ) {
        PlayerRenderer self = (PlayerRenderer) (Object) this;
        boolean isRight = rendererArm == self.getModel().rightArm;
        com.scriptcraft.client.PlayerBoneScaleTracker.applyToFirstPersonArm(rendererArm, rendererArmwear, player, isRight);
    }

    @Inject(method = "renderHand", at = @At("TAIL"))
    private void scriptcraft$renderFirstPersonHandGlow(
            PoseStack poseStack,
            MultiBufferSource buffer,
            int combinedLight,
            AbstractClientPlayer player,
            ModelPart rendererArm,
            ModelPart rendererArmwear,
            CallbackInfo ci
    ) {
        ResourceLocation glow = ClientSkinManager.resolveEntityGlow(player);
        if (glow != null) {
            VertexConsumer vc = buffer.getBuffer(RenderType.entityTranslucentEmissive(glow));
            rendererArm.xRot = 0.0F;
            rendererArm.render(poseStack, vc, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            rendererArmwear.xRot = 0.0F;
            rendererArmwear.render(poseStack, vc, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        }
        rendererArm.xScale = rendererArm.yScale = rendererArm.zScale = 1.0F;
        rendererArmwear.xScale = rendererArmwear.yScale = rendererArmwear.zScale = 1.0F;
    }
}
