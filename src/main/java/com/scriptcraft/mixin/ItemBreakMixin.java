package com.scriptcraft.mixin;

import com.scriptcraft.event.ServerEvents;
import com.scriptcraft.script.runtime.ScriptEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.world.entity.LivingEntity;
import java.util.function.Consumer;

@Mixin(ItemStack.class)
public abstract class ItemBreakMixin {
    @Inject(method = "hurtAndBreak", at = @At(value = "INVOKE",
            target = "Ljava/util/function/Consumer;accept(Ljava/lang/Object;)V", remap = false), cancellable = true)
    private void scriptcraft$beforeBreak(int amount, LivingEntity owner, Consumer<?> callback, CallbackInfo ci) {
        ItemStack stack = (ItemStack)(Object)this;
        if (owner instanceof ServerPlayer player && ServerEvents.cancelItemAction(ScriptEvent.ITEM_BREAK, player, stack)) {
            stack.setDamageValue(Math.max(0, stack.getMaxDamage() - 1));
            ci.cancel();
        }
    }
}
