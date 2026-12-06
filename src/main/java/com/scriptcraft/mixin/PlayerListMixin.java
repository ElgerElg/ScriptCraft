package com.scriptcraft.mixin;

import com.scriptcraft.script.runtime.JoinQuitMessages;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Перехватывает ванильное сообщение о входе игрока в {@link PlayerList#placeNewPlayer},
 * чтобы скрипты {@code on join:} / {@code on first join:} могли заменить или скрыть его через {@code set join message}.
 */
@Mixin(PlayerList.class)
public abstract class PlayerListMixin {
    @Redirect(
            method = "placeNewPlayer",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"
            )
    )
    private void scriptcraft$captureJoinMessage(PlayerList self, Component message, boolean bypassHiddenChat,
                                                Connection netManager, ServerPlayer player) {
        JoinQuitMessages.captureVanillaJoin(player, message);
    }

    @Inject(method = "placeNewPlayer", at = @At("RETURN"))
    private void scriptcraft$flushJoinMessage(Connection netManager, ServerPlayer player, CallbackInfo ci) {
        JoinQuitMessages.flushJoin(player);
    }
}
