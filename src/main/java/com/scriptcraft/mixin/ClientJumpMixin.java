package com.scriptcraft.mixin;

import com.scriptcraft.client.ClientInput;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(net.minecraft.world.entity.player.Player.class)
public abstract class ClientJumpMixin {
    // Includes automatic jumps queued after Forge's input update.
    @Inject(method = "jumpFromGround", at = @At("HEAD"), cancellable = true)
    private void scriptcraft$denyJump(CallbackInfo ci) {
        if ((Object)this != Minecraft.getInstance().player) return;
        if (ClientInput.cancels("$jump") || ClientInput.cancels("$move") || ClientInput.cancels("$bothMove")) {
            ClientInput.attempt("$jump");
            ci.cancel();
        }
    }
}
