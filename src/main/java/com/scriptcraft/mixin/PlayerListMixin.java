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
 * Перехватывает сообщение о входе игрока в {@link PlayerList#placeNewPlayer}
 * как на чистом Forge ({@code broadcastSystemMessage}), так и на гибридных ядрах Bukkit/Mohist,
 * чтобы скрипты {@code on join:} / {@code on first join:} могли заменить или скрыть его через {@code set join message}.
 */
@Mixin(PlayerList.class)
public abstract class PlayerListMixin {
    @Inject(method = "placeNewPlayer", at = @At("HEAD"))
    private void scriptcraft$beginJoin(Connection netManager, ServerPlayer player, CallbackInfo ci) {
        JoinQuitMessages.beginJoin(player);
    }

    @Redirect(
            method = "placeNewPlayer",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"
            ),
            require = 0
    )
    private void scriptcraft$captureJoinMessage(PlayerList self, Component message, boolean bypassHiddenChat,
                                                Connection netManager, ServerPlayer player) {
        JoinQuitMessages.captureVanillaJoin(player, message);
    }

    @Redirect(
            method = "placeNewPlayer",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/players/PlayerList;broadcastMessage([Lnet/minecraft/network/chat/Component;)V",
                    remap = false
            ),
            require = 0
    )
    private void scriptcraft$captureBukkitJoinMessage(PlayerList self, Component[] messages,
                                                      Connection netManager, ServerPlayer player) {
        JoinQuitMessages.captureVanillaJoin(player, messages);
    }

    @Inject(method = "placeNewPlayer", at = @At("RETURN"))
    private void scriptcraft$flushJoinMessage(Connection netManager, ServerPlayer player, CallbackInfo ci) {
        JoinQuitMessages.endJoin(player);
    }
}
