package com.scriptcraft.mixin;

import com.scriptcraft.script.runtime.EntityScaleManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Позволяет динамически менять физический хитбокс (width x height) и высоту камеры глаз (eyeHeight)
 * игрока на сервере и клиенте независимо от визуального масштаба модели.
 */
@Mixin(Player.class)
public abstract class PlayerScaleMixin {

    @Inject(method = "getDimensions", at = @At("RETURN"), cancellable = true)
    private void scriptcraft$customPlayerDimensions(Pose pose, CallbackInfoReturnable<EntityDimensions> cir) {
        Entity self = (Entity) (Object) this;
        var animBox = com.scriptcraft.script.runtime.PlayerAnimHitboxManager.getActiveBox(self);
        if (animBox != null) {
            cir.setReturnValue(animBox.toDimensions());
            return;
        }
        EntityDimensions orig = cir.getReturnValue();
        EntityDimensions custom = EntityScaleManager.computeDimensions(self, orig);
        if (custom != orig) {
            cir.setReturnValue(custom);
        }
    }

    @Inject(method = "getStandingEyeHeight", at = @At("RETURN"), cancellable = true)
    private void scriptcraft$customPlayerEyeHeight(Pose pose, EntityDimensions dims, CallbackInfoReturnable<Float> cir) {
        Entity self = (Entity) (Object) this;
        var animBox = com.scriptcraft.script.runtime.PlayerAnimHitboxManager.getActiveBox(self);
        if (animBox != null) {
            cir.setReturnValue(animBox.eyeHeight());
            return;
        }
        float orig = cir.getReturnValue();
        float standRatio = orig / 1.62f;
        float custom = EntityScaleManager.computeEyeHeight(self, orig, standRatio);
        if (Math.abs(custom - orig) > 0.001f) {
            cir.setReturnValue(custom);
        }
    }
}
