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
 * Перехватывает сообщение о выходе игрока в {@link ServerGamePacketListenerImpl#onDisconnect}
 * как на чистом Forge ({@code broadcastSystemMessage}), так и на гибридных ядрах Bukkit/Mohist
 * ({@code broadcastMessage(Component[])}), чтобы скрипты {@code on quit:} могли заменить или скрыть его
 * через {@code set quit message} без краша миксинов.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerMixin {
    @Shadow
    public ServerPlayer player;
    @Shadow
    private int aboveGroundTickCount;
    @Shadow
    private boolean clientIsFloating;

    @Inject(method = "tick", at = @At("HEAD"))
    private void scriptcraft$preventFalseFlyKick(CallbackInfo ci) {
        if (this.player != null && (com.scriptcraft.world.MovingStructureManager.isRiding(this.player)
                || com.scriptcraft.world.RemoteCameraManager.isActive(this.player))) {
            this.aboveGroundTickCount = 0;
            this.clientIsFloating = false;
        }
    }

    @Inject(method = "handleMovePlayer", at = @At("HEAD"), cancellable = true)
    private void scriptcraft$freezeBodyDuringRemoteCamera(net.minecraft.network.protocol.game.ServerboundMovePlayerPacket pkt, CallbackInfo ci) {
        if (this.player != null && com.scriptcraft.world.RemoteCameraManager.shouldFreezeMovement(this.player)) {
            this.aboveGroundTickCount = 0;
            this.clientIsFloating = false;
            ci.cancel();
        }
    }

    @Inject(method = "onDisconnect", at = @At("HEAD"))
    private void scriptcraft$beginDisconnect(Component reason, CallbackInfo ci) {
        JoinQuitMessages.beginDisconnect(this.player);
    }

    @Redirect(
            method = "onDisconnect",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"
            ),
            require = 0
    )
    private void scriptcraft$captureQuitMessage(PlayerList self, Component message, boolean bypassHiddenChat) {
        JoinQuitMessages.captureVanillaQuit(this.player, message);
    }

    @Redirect(
            method = "onDisconnect",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/players/PlayerList;broadcastMessage([Lnet/minecraft/network/chat/Component;)V",
                    remap = false
            ),
            require = 0
    )
    private void scriptcraft$captureBukkitQuitMessage(PlayerList self, Component[] messages) {
        JoinQuitMessages.captureVanillaQuit(this.player, messages);
    }

    @Inject(method = "onDisconnect", at = @At("RETURN"))
    private void scriptcraft$flushQuitMessage(Component reason, CallbackInfo ci) {
        JoinQuitMessages.endDisconnect(this.player);
    }
}
