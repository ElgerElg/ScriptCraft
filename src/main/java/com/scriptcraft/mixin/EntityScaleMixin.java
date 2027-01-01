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
 * Применяет кастомный хитбокс и высоту глаз для любых не-игроковых сущностей (мобов, NPC, декора).
 */
@Mixin(Entity.class)
public abstract class EntityScaleMixin {

    @Inject(method = "getDimensions", at = @At("RETURN"), cancellable = true)
    private void scriptcraft$customEntityDimensions(Pose pose, CallbackInfoReturnable<EntityDimensions> cir) {
        Entity self = (Entity) (Object) this;
        if (self instanceof Player) {
            return; // обрабатывается в PlayerScaleMixin
        }
        EntityDimensions orig = cir.getReturnValue();
        EntityDimensions custom = EntityScaleManager.computeDimensions(self, orig);
        if (custom != orig) {
            cir.setReturnValue(custom);
        }
    }

    @Inject(method = "getEyeHeight(Lnet/minecraft/world/entity/Pose;Lnet/minecraft/world/entity/EntityDimensions;)F",
            at = @At("RETURN"), cancellable = true)
    private void scriptcraft$customEntityEyeHeight(Pose pose, EntityDimensions dims, CallbackInfoReturnable<Float> cir) {
        Entity self = (Entity) (Object) this;
        if (self instanceof Player) {
            return;
        }
        float orig = cir.getReturnValue();
        float custom = EntityScaleManager.computeEyeHeight(self, orig, 1.0f);
        if (Math.abs(custom - orig) > 0.001f) {
            cir.setReturnValue(custom);
        }
    }

    @Inject(method = "makeBoundingBox", at = @At("RETURN"), cancellable = true)
    private void scriptcraft$animDynamicBoundingBox(CallbackInfoReturnable<net.minecraft.world.phys.AABB> cir) {
        Entity self = (Entity) (Object) this;
        if (self instanceof Player player) {
            var box = com.scriptcraft.script.runtime.PlayerAnimHitboxManager.getActiveBox(player);
            if (box != null) {
                cir.setReturnValue(box.toWorldAABB(player.getX(), player.getY(), player.getZ()));
            }
        }
    }
}
