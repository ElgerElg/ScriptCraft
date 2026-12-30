package com.scriptcraft.mixin;

import com.scriptcraft.world.RemoteCameraManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Переводит расчёт дальности трекинга сущностей ({@code ChunkMap$TrackedEntity.updatePlayer})
 * на позицию активной удалённой CCTV-камеры, чтобы зритель видел всех мобов, игроков, NPC, предметы и транспорт!
 */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class ChunkMapTrackedEntityMixin {
    @Redirect(
            method = "updatePlayer",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerPlayer;position()Lnet/minecraft/world/phys/Vec3;"
            )
    )
    private Vec3 scriptcraft$viewerPosForEntityTracking(ServerPlayer player) {
        return RemoteCameraManager.effectivePosition(player);
    }
}
