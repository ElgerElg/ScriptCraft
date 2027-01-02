package com.scriptcraft.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.scriptcraft.client.ClientColoredLights;
import com.scriptcraft.client.ClientEntityVisibility;
import com.scriptcraft.client.ColoredLightBufferSource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelReader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Прозрачно подключает цветное RGB-освещение ScriptCraft ко всем 3D-сущностям в мире:
 * игрокам, кастомным скинам, ванильным/модовым мобам, 3D Geo-сущностям, предметам на земле, броне и оружию в руках.
 * 2D-превью сущностей в GUI/HUD (где {@code shouldRenderShadow == false} и открыт экран) не затрагивает.
 */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {

    @Shadow
    private boolean shouldRenderShadow;

    @ModifyVariable(
            method = "render(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"),
            argsOnly = true,
            ordinal = 0
    )
    private MultiBufferSource scriptcraft$wrapEntityColoredLight(
            MultiBufferSource buffer,
            Entity entity,
            double x,
            double y,
            double z,
            float rotationYaw,
            float partialTicks,
            PoseStack poseStack,
            MultiBufferSource origBuffer,
            int packedLight
    ) {
        if (!this.shouldRenderShadow || !ClientColoredLights.hasAnyActiveLight() || entity == null) {
            return buffer;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || entity.level() != mc.level) {
            return buffer;
        }
        double wx = Mth.lerp(partialTicks, entity.xo, entity.getX());
        double wy = Mth.lerp(partialTicks, entity.yo, entity.getY()) + entity.getBbHeight() * 0.55D;
        double wz = Mth.lerp(partialTicks, entity.zo, entity.getZ());
        return ColoredLightBufferSource.wrapIfLit(buffer, wx, wy, wz, packedLight);
    }

    @Inject(
            method = "renderShadow(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/entity/Entity;FFLnet/minecraft/world/level/LevelReader;F)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private static void scriptcraft$cancelHiddenShadow(
            PoseStack poseStack,
            MultiBufferSource buffer,
            Entity entity,
            float weight,
            float partialTicks,
            LevelReader level,
            float radius,
            CallbackInfo ci
    ) {
        if (entity != null && ClientEntityVisibility.isShadowHidden(entity)) {
            ci.cancel();
        }
    }
}
