package com.scriptcraft.mixin;

import com.scriptcraft.world.MovingStructureCollision;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;

/**
 * Внедряет твёрдые per-cell коллизии активных движущихся конструкций (лифтов, платформ, дверей)
 * прямо в расчёт физики {@link Entity#collide} на клиенте и сервере.
 * Игроки и мобы больше не проваливаются сквозь лифты и не проходят сквозь двери/стены кабины.
 */
@Mixin(Entity.class)
public abstract class EntityMovingStructureMixin {
    @Redirect(
            method = "collide",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getEntityCollisions(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"
            )
    )
    private List<VoxelShape> scriptcraft$injectMovingStructureColliders(Level level, Entity entity, AABB box) {
        List<VoxelShape> base = level.getEntityCollisions(entity, box);
        if (entity != null && (entity.isSpectator() || entity.noPhysics)) {
            return base;
        }
        return MovingStructureCollision.appendColliders(level, entity, box, base);
    }
}
