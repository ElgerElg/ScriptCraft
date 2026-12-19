package com.scriptcraft.mixin;

import com.scriptcraft.client.ClientInput;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(net.minecraft.world.entity.LivingEntity.class)
public abstract class ClientSprintMixin {
    @Inject(method = "setSprinting", at = @At("HEAD"), cancellable = true)
    private void scriptcraft$denySprint(boolean start, CallbackInfo ci) {
        if (start && (Object)this == Minecraft.getInstance().player && ClientInput.cancels("$sprint")) {
            ClientInput.attempt("$sprint");
            ci.cancel();
        }
    }
}
