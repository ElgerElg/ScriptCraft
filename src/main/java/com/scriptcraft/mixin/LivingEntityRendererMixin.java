package com.scriptcraft.mixin;

import com.scriptcraft.client.ClientSkinManager;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntityRenderer.class)
public abstract class LivingEntityRendererMixin<T extends LivingEntity> {

    @SuppressWarnings("unchecked")
    @Inject(method = "getRenderType", at = @At("HEAD"), cancellable = true)
    private void scriptcraft$translucentSkinRenderType(
            T entity,
            boolean bodyVisible,
            boolean translucentToClient,
            boolean glowing,
            CallbackInfoReturnable<RenderType> cir
    ) {
        if (bodyVisible && !translucentToClient && ClientSkinManager.shouldRenderTranslucent(entity)) {
            ResourceLocation tex = ((EntityRenderer<T>) (Object) this).getTextureLocation(entity);
            cir.setReturnValue(RenderType.entityTranslucent(tex));
        }
    }

    @Inject(method = "scale", at = @At("TAIL"))
    private void scriptcraft$applyCustomVisualScale(
            T entity,
            com.mojang.blaze3d.vertex.PoseStack poseStack,
            float partialTickTime,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci
    ) {
        float vs = com.scriptcraft.script.runtime.EntityScaleManager.visualScaleOf(entity);
        if (Math.abs(vs - 1.0f) > 0.001f) {
            poseStack.scale(vs, vs, vs);
        }
    }
}
