package com.scriptcraft.mixin;

import com.scriptcraft.client.ClientInput;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(net.minecraft.world.entity.Entity.class)
public abstract class ClientTurnMixin {
    @Inject(method = "turn", at = @At("HEAD"), cancellable = true)
    private void scriptcraft$denyTurn(double x, double y, CallbackInfo ci) {
        if ((Object)this != Minecraft.getInstance().player) return;
        boolean both = ClientInput.cancels("$bothTurn");
        if (both || ClientInput.cancels("$turn")) {
            if (x != 0 || y != 0) ClientInput.attempt(both ? "$bothTurn" : "$turn");
            ci.cancel();
        }
    }
}
