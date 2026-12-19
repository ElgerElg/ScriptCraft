package com.scriptcraft.mixin;

import com.scriptcraft.client.ClientInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(net.minecraft.client.KeyMapping.class)
public abstract class ClientKeyMixin {
    @org.spongepowered.asm.mixin.Shadow private int clickCount;

    @Inject(method = "isDown", at = @At("RETURN"), cancellable = true)
    private void scriptcraft$denyHeld(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && ClientInput.suppress((net.minecraft.client.KeyMapping)(Object)this))
            cir.setReturnValue(false);
    }

    @Inject(method = "consumeClick", at = @At("HEAD"), cancellable = true)
    private void scriptcraft$denyClick(CallbackInfoReturnable<Boolean> cir) {
        if (clickCount > 0 && ClientInput.suppress((net.minecraft.client.KeyMapping)(Object)this)) {
            clickCount = 0;
            cir.setReturnValue(false);
        }
    }
}
