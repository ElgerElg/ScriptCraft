package com.scriptcraft.mixin;

import com.scriptcraft.client.PlayerBoneScaleTracker;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Применяет по-костное скалирование ({@code Scale X/Y/Z}) из редактора анимаций игрока
 * ко всем частям тела {@link PlayerModel} и их вторым слоям (hat, jacket, sleeves, pants).
 */
@Mixin(PlayerModel.class)
public abstract class PlayerModelMixin<T extends LivingEntity> {

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void scriptcraft$applyAnimatedBoneScales(
            T entity,
            float limbSwing,
            float limbSwingAmount,
            float ageInTicks,
            float netHeadYaw,
            float headPitch,
            CallbackInfo ci
    ) {
        PlayerBoneScaleTracker.applyToPlayerModel((PlayerModel<?>) (Object) this, entity);
    }
}
