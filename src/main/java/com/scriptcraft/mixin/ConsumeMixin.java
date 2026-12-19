package com.scriptcraft.mixin;

import com.scriptcraft.event.ServerEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public abstract class ConsumeMixin {
    @Inject(method = "completeUsingItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;finishUsingItem(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/world/item/ItemStack;"),
            cancellable = true)
    private void scriptcraft$beforeConsume(CallbackInfo ci) {
        if ((Object)this instanceof ServerPlayer player && ServerEvents.cancelConsumption(player, player.getUseItem())) {
            player.stopUsingItem();
            player.containerMenu.sendAllDataToRemote();
            ci.cancel();
        }
    }
}
