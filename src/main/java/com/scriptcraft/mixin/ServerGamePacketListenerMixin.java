package com.scriptcraft.mixin;

import com.scriptcraft.script.runtime.JoinQuitMessages;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Перехватывает ванильное сообщение о выходе игрока в {@link ServerGamePacketListenerImpl#onDisconnect},
 * чтобы скрипты {@code on quit:} могли заменить или скрыть его через {@code set quit message}.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerMixin {
    @Shadow
    public ServerPlayer player;

    @Redirect(
            method = "onDisconnect",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"
            )
    )
    private void scriptcraft$captureQuitMessage(PlayerList self, Component message, boolean bypassHiddenChat) {
        JoinQuitMessages.captureVanillaQuit(this.player, message);
    }

    @Inject(method = "onDisconnect", at = @At("RETURN"))
    private void scriptcraft$flushQuitMessage(Component reason, CallbackInfo ci) {
        JoinQuitMessages.flushQuit(this.player);
    }
}
