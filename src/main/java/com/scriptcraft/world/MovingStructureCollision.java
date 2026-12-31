package com.scriptcraft.world;

import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Общий мост коллизий движущихся конструкций между сервером ({@link MovingStructureManager}),
 * клиентом ({@code ClientMovingStructures}) и миксином {@code EntityMovingStructureMixin}.
 * Изолирует клиентский код, чтобы выделенный сервер никогда не подгружал клиентские классы.
 */
public final class MovingStructureCollision {
    @FunctionalInterface
    public interface ClientColliderProvider {
        boolean collect(Level level, AABB query, List<VoxelShape> out);
    }

    @Nullable
    private static volatile ClientColliderProvider clientProvider = null;

    private MovingStructureCollision() {
    }

    public static void registerClientProvider(ClientColliderProvider provider) {
        clientProvider = provider;
    }

    /**
     * Добавляет твёрдые per-cell коллайдеры активных движущихся конструкций к списку коллизий сущности.
     * При отсутствии активных структур стоит 0 аллокаций.
     */
    public static List<VoxelShape> appendColliders(Level level, @Nullable net.minecraft.world.entity.Entity entity,
                                                   AABB query, List<VoxelShape> base) {
        if (level == null || query == null) return base;
        if (level.isClientSide) {
            ClientColliderProvider cp = clientProvider;
            if (cp == null) return base;
            List<VoxelShape> tmp = new ArrayList<>(4);
            if (!cp.collect(level, query, tmp) || tmp.isEmpty()) {
                return base;
            }
            List<VoxelShape> extra = new ArrayList<>(base.size() + tmp.size());
            extra.addAll(base);
            extra.addAll(tmp);
            return extra;
        }
        if (!MovingStructureManager.hasAny()) return base;
        List<VoxelShape> tmp = new ArrayList<>(4);
        if (!MovingStructureManager.collectColliders(level, entity, query, tmp) || tmp.isEmpty()) {
            return base;
        }
        List<VoxelShape> out = new ArrayList<>(base.size() + tmp.size());
        out.addAll(base);
        out.addAll(tmp);
        return out;
    }
}
