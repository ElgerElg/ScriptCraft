package com.scriptcraft.mixin;

import com.scriptcraft.world.RemoteCameraManager;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.entity.EntityAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Переводит центр стриминга чанков {@link ChunkMap} на позицию активной удалённой CCTV-камеры / дальней катсцены
 * ({@link RemoteCameraManager}), чтобы чанки, блоки, освещение и редстоун прогружались в реальном времени!
 */
@Mixin(ChunkMap.class)
public abstract class ChunkMapMixin {

    @Redirect(
            method = "updatePlayerPos",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/core/SectionPos;of(Lnet/minecraft/world/level/entity/EntityAccess;)Lnet/minecraft/core/SectionPos;"
            )
    )
    private SectionPos scriptcraft$updatePlayerPosSection(EntityAccess entity) {
        if (entity instanceof ServerPlayer sp) {
            return RemoteCameraManager.effectiveSectionPos(sp);
        }
        return SectionPos.of(entity);
    }

    @Redirect(
            method = "move",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/core/SectionPos;of(Lnet/minecraft/world/level/entity/EntityAccess;)Lnet/minecraft/core/SectionPos;"
            )
    )
    private SectionPos scriptcraft$moveSection(EntityAccess entity) {
        if (entity instanceof ServerPlayer sp) {
            return RemoteCameraManager.effectiveSectionPos(sp);
        }
        return SectionPos.of(entity);
    }

    @Redirect(
            method = "move",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerPlayer;getBlockX()I"
            )
    )
    private int scriptcraft$moveBlockX(ServerPlayer player) {
        return RemoteCameraManager.effectiveBlockX(player);
    }

    @Redirect(
            method = "move",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerPlayer;getBlockZ()I"
            )
    )
    private int scriptcraft$moveBlockZ(ServerPlayer player) {
        return RemoteCameraManager.effectiveBlockZ(player);
    }

    @Redirect(
            method = "updatePlayerStatus",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerPlayer;getBlockX()I"
            )
    )
    private int scriptcraft$statusBlockX(ServerPlayer player) {
        return RemoteCameraManager.effectiveBlockX(player);
    }

    @Redirect(
            method = "updatePlayerStatus",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerPlayer;getBlockZ()I"
            )
    )
    private int scriptcraft$statusBlockZ(ServerPlayer player) {
        return RemoteCameraManager.effectiveBlockZ(player);
    }
}
