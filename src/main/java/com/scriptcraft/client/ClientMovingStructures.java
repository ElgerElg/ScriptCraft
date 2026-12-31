package com.scriptcraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.scriptcraft.network.MovingStructurePacket;
import com.scriptcraft.world.MovingStructureCollision;
import com.scriptcraft.world.MovingStructureManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.util.Mth;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Клиентский движок плавных движущихся конструкций (двери, гермозатворы, лифты, платформы) — v1.4.4 / v1.5.5:
 * - По-блочные твёрдые коллизии через {@link MovingStructureCollision} (игрок не проваливается сквозь пол лифта
 *   и спокойно ходит внутри кабины с полом/стенами/крышей!).
 * - Синхронная по-тиковая физика перевозки игрока вверх/вниз/вбок/при вращении + 60–240 FPS рендер по {@code partialTick}
 *   в полном lockstep с камерой игрока (0 тряски, 0 подпрыгиваний при спуске!).
 * - Бесшовное исчезновение оверлея при {@code REMOVE_PLACED} ровно в кадр появления реальных блоков в чанке.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientMovingStructures {
    private record Cell(int rx, int ry, int rz, BlockState state, boolean solid,
                        double cMinX, double cMinY, double cMinZ,
                        double cMaxX, double cMaxY, double cMaxZ) {
        static Cell of(int rx, int ry, int rz, BlockState state) {
            VoxelShape sh = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
            if (sh.isEmpty()) {
                return new Cell(rx, ry, rz, state, false, 0, 0, 0, 0, 0, 0);
            }
            AABB b = sh.bounds();
            return new Cell(rx, ry, rz, state, true, b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ);
        }
    }

    private static final class ClientStruct {
        final String id;
        final String dimension;
        final List<Cell> cells;
        final List<Cell> solidCells;
        final int minX, minY, minZ, maxX, maxY, maxZ;

        double startX, startY, startZ, targetX, targetY, targetZ;
        double prevX, prevY, prevZ, curX, curY, curZ;
        float startRotX, startRotY, startRotZ, targetRotX, targetRotY, targetRotZ;
        float prevRotX, prevRotY, prevRotZ, curRotX, curRotY, curRotZ;
        double tickDx, tickDy, tickDz;
        float tickDRotY;
        int elapsedTicks;
        int durationTicks = 1;
        String easing = "smooth";
        boolean moving;

        // Ожидание прихода реальных блоков после place structure (без мерцания!)
        boolean pendingPlacedRemove;
        int placedBaseX, placedBaseY, placedBaseZ;
        int placedWaitTicks;

        ClientStruct(String id, String dim, List<Cell> cells) {
            this.id = id;
            this.dimension = dim;
            this.cells = cells;
            List<Cell> solids = new ArrayList<>();
            int mx = 0, my = 0, mz = 0, xx = 0, xy = 0, xz = 0;
            boolean first = true;
            for (Cell c : cells) {
                if (c.solid) solids.add(c);
                if (first) {
                    mx = xx = c.rx; my = xy = c.ry; mz = xz = c.rz;
                    first = false;
                } else {
                    if (c.rx < mx) mx = c.rx; if (c.rx > xx) xx = c.rx;
                    if (c.ry < my) my = c.ry; if (c.ry > xy) xy = c.ry;
                    if (c.rz < mz) mz = c.rz; if (c.rz > xz) xz = c.rz;
                }
            }
            this.solidCells = List.copyOf(solids);
            this.minX = mx; this.minY = my; this.minZ = mz;
            this.maxX = xx + 1; this.maxY = xy + 1; this.maxZ = xz + 1;
        }
    }

    private static final Map<String, ClientStruct> STRUCTURES = new ConcurrentHashMap<>();
    private static final Map<Integer, String> RIDING_ENTITIES = new java.util.HashMap<>();
    private static String localRidingStructId = null;
    private static boolean localCarriedThisTick = false;
    private static double localPreCarryX, localPreCarryY, localPreCarryZ;

    static {
        MovingStructureCollision.registerClientProvider(ClientMovingStructures::collectColliders);
    }

    private ClientMovingStructures() {
    }

    public static void init() {
        MovingStructureCollision.registerClientProvider(ClientMovingStructures::collectColliders);
    }

    public static void reset() {
        STRUCTURES.clear();
        RIDING_ENTITIES.clear();
        localRidingStructId = null;
        localCarriedThisTick = false;
    }

    public static void onPacket(MovingStructurePacket p) {
        if (p == null) return;
        if (p.action() == MovingStructurePacket.CLEAR_ALL) {
            reset();
            return;
        }
        if (p.action() == MovingStructurePacket.REMOVE) {
            STRUCTURES.remove(p.id());
            if (p.id().equals(localRidingStructId)) localRidingStructId = null;
            return;
        }
        if (p.action() == MovingStructurePacket.REMOVE_PLACED) {
            ClientStruct cs = STRUCTURES.get(p.id());
            if (cs != null) {
                cs.moving = false;
                cs.prevX = cs.curX = cs.targetX = p.targetX();
                cs.prevY = cs.curY = cs.targetY = p.targetY();
                cs.prevZ = cs.curZ = cs.targetZ = p.targetZ();
                cs.pendingPlacedRemove = true;
                cs.placedBaseX = (int) Math.round(p.targetX());
                cs.placedBaseY = (int) Math.round(p.targetY());
                cs.placedBaseZ = (int) Math.round(p.targetZ());
                cs.placedWaitTicks = 0;
            }
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (p.action() == MovingStructurePacket.CREATE) {
            if (mc == null || mc.level == null) return;
            var blockLookup = mc.level.holderLookup(Registries.BLOCK);
            List<Cell> cells = new ArrayList<>(p.blockStates().size());
            for (int i = 0; i < p.blockStates().size(); i++) {
                BlockState st = NbtUtils.readBlockState(blockLookup, p.blockStates().get(i));
                cells.add(Cell.of(p.relCoords()[i * 3], p.relCoords()[i * 3 + 1], p.relCoords()[i * 3 + 2], st));
            }
            ClientStruct cs = new ClientStruct(p.id(), p.dimension(), cells);
            applyState(cs, p, true);
            STRUCTURES.put(p.id(), cs);
        } else if (p.action() == MovingStructurePacket.UPDATE) {
            ClientStruct cs = STRUCTURES.get(p.id());
            if (cs != null) {
                cs.pendingPlacedRemove = false;
                applyState(cs, p, false);
            }
        }
    }

    private static void applyState(ClientStruct cs, MovingStructurePacket p, boolean fresh) {
        cs.startX = p.curX(); cs.startY = p.curY(); cs.startZ = p.curZ();
        cs.targetX = p.targetX(); cs.targetY = p.targetY(); cs.targetZ = p.targetZ();
        cs.startRotX = p.curRotX(); cs.startRotY = p.curRotY(); cs.startRotZ = p.curRotZ();
        cs.targetRotX = p.targetRotX(); cs.targetRotY = p.targetRotY(); cs.targetRotZ = p.targetRotZ();
        if (fresh) {
            cs.prevX = cs.curX = p.curX();
            cs.prevY = cs.curY = p.curY();
            cs.prevZ = cs.curZ = p.curZ();
            cs.prevRotX = cs.curRotX = p.curRotX();
            cs.prevRotY = cs.curRotY = p.curRotY();
            cs.prevRotZ = cs.curRotZ = p.curRotZ();
        } else {
            cs.prevX = cs.curX; cs.prevY = cs.curY; cs.prevZ = cs.curZ;
            cs.prevRotX = cs.curRotX; cs.prevRotY = cs.curRotY; cs.prevRotZ = cs.curRotZ;
        }
        cs.elapsedTicks = 0;
        cs.durationTicks = Math.max(1, p.durationTicks());
        cs.easing = p.easing();
        cs.moving = p.moving();
    }

    /** Возвращает твёрдые per-cell коллайдеры для {@link EntityMovingStructureMixin} на клиенте. */
    public static boolean collectColliders(Level level, AABB query, List<VoxelShape> out) {
        if (STRUCTURES.isEmpty() || level == null) return false;
        String dim = level.dimension().location().toString();
        boolean added = false;
        for (ClientStruct cs : STRUCTURES.values()) {
            if (cs.pendingPlacedRemove || !dim.equalsIgnoreCase(cs.dimension) || cs.solidCells.isEmpty()) continue;
            AABB coarse = coarseBox(cs, cs.curX, cs.curY, cs.curZ, cs.curRotY);
            if (!coarse.intersects(query)) continue;
            for (Cell c : cs.solidCells) {
                AABB cb = MovingStructureManager.cellWorldBox(
                        cs.curX, cs.curY, cs.curZ, cs.curRotY,
                        c.rx, c.ry, c.rz, c.cMinX, c.cMinY, c.cMinZ, c.cMaxX, c.cMaxY, c.cMaxZ);
                if (cb.intersects(query)) {
                    out.add(Shapes.create(cb));
                    added = true;
                }
            }
        }
        return added;
    }

    /**
     * Вызывается в {@code ClientTickEvent.Phase.START} (ДО {@code LocalPlayer.tick()}):
     * 1) Продвигает конструкции на 1 тик, чтобы в физике {@code LocalPlayer.tick()} коллайдеры уже стояли на новом месте.
     * 2) Безопасно переносит {@link LocalPlayer} с swept-захватом пола и защитой от вталкивания в соседние стены шахты.
     */
    public static void tickClientStart(Minecraft mc) {
        localCarriedThisTick = false;
        if (STRUCTURES.isEmpty() || mc == null || mc.level == null || mc.isPaused()) {
            localRidingStructId = null;
            return;
        }
        String curDim = mc.level.dimension().location().toString();
        LocalPlayer player = mc.player;
        boolean canCarry = player != null && !player.isSpectator() && !player.noPhysics
                && !player.getAbilities().flying && player.getVehicle() == null;

        List<String> toRemove = null;
        String nextLocalRiding = null;
        for (ClientStruct cs : STRUCTURES.values()) {
            cs.tickDx = cs.tickDy = cs.tickDz = 0.0;
            cs.tickDRotY = 0f;
            if (!curDim.equalsIgnoreCase(cs.dimension)) continue;

            if (cs.pendingPlacedRemove) {
                cs.placedWaitTicks++;
                boolean blocksArrived = false;
                if (!cs.cells.isEmpty()) {
                    Cell sample = cs.cells.get(0);
                    BlockPos probe = new BlockPos(cs.placedBaseX + sample.rx, cs.placedBaseY + sample.ry, cs.placedBaseZ + sample.rz);
                    if (!mc.level.getBlockState(probe).isAir()) {
                        blocksArrived = true;
                    }
                }
                if (blocksArrived || cs.placedWaitTicks >= 8) {
                    if (toRemove == null) toRemove = new ArrayList<>(2);
                    toRemove.add(cs.id);
                }
                continue;
            }

            cs.prevX = cs.curX; cs.prevY = cs.curY; cs.prevZ = cs.curZ;
            cs.prevRotX = cs.curRotX; cs.prevRotY = cs.curRotY; cs.prevRotZ = cs.curRotZ;

            if (cs.moving) {
                cs.elapsedTicks++;
                float rawT = Mth.clamp(cs.elapsedTicks / (float) Math.max(1, cs.durationTicks), 0f, 1f);
                float t = MovingStructureManager.ease(cs.easing, rawT);
                cs.curX = Mth.lerp(t, cs.startX, cs.targetX);
                cs.curY = Mth.lerp(t, cs.startY, cs.targetY);
                cs.curZ = Mth.lerp(t, cs.startZ, cs.targetZ);
                cs.curRotX = Mth.lerp(t, cs.startRotX, cs.targetRotX);
                cs.curRotY = Mth.lerp(t, cs.startRotY, cs.targetRotY);
                cs.curRotZ = Mth.lerp(t, cs.startRotZ, cs.targetRotZ);
                if (rawT >= 1.0f) {
                    cs.curX = cs.targetX; cs.curY = cs.targetY; cs.curZ = cs.targetZ;
                    cs.curRotX = cs.targetRotX; cs.curRotY = cs.targetRotY; cs.curRotZ = cs.targetRotZ;
                    cs.moving = false;
                }
            }

            double dx = cs.curX - cs.prevX, dy = cs.curY - cs.prevY, dz = cs.curZ - cs.prevZ;
            float dRotY = cs.curRotY - cs.prevRotY;
            cs.tickDx = dx; cs.tickDy = dy; cs.tickDz = dz; cs.tickDRotY = dRotY;

            if (!canCarry || nextLocalRiding != null) continue;
            if (Math.abs(dx) < 1e-6 && Math.abs(dy) < 1e-6 && Math.abs(dz) < 1e-6 && Math.abs(dRotY) < 1e-4f) {
                continue;
            }

            boolean wasRiding = cs.id.equals(localRidingStructId);
            AABB coarse = coarseBox(cs, cs.prevX, cs.prevY, cs.prevZ, cs.prevRotY)
                    .minmax(coarseBox(cs, cs.curX, cs.curY, cs.curZ, cs.curRotY))
                    .inflate(0.55, wasRiding ? 1.25 : 0.95, 0.55);
            AABB pb = player.getBoundingBox();
            if (!pb.intersects(coarse)) continue;

            boolean standing = false;
            double bestNewTop = Double.NEGATIVE_INFINITY;
            double floorCx = player.getX(), floorCz = player.getZ();
            for (Cell c : cs.solidCells) {
                AABB prevCb = MovingStructureManager.cellWorldBox(
                        cs.prevX, cs.prevY, cs.prevZ, cs.prevRotY,
                        c.rx, c.ry, c.rz, c.cMinX, c.cMinY, c.cMinZ, c.cMaxX, c.cMaxY, c.cMaxZ);
                AABB curCb = MovingStructureManager.cellWorldBox(
                        cs.curX, cs.curY, cs.curZ, cs.curRotY,
                        c.rx, c.ry, c.rz, c.cMinX, c.cMinY, c.cMinZ, c.cMaxX, c.cMaxY, c.cMaxZ);
                double minTop = Math.min(prevCb.maxY, curCb.maxY);
                double maxTop = Math.max(prevCb.maxY, curCb.maxY);
                // Игнорируем крышу/потолок кабины (выше пояса игрока), захватываем только пол!
                if (curCb.maxY > pb.minY + (wasRiding ? 1.15 : 0.85)) continue;
                boolean horiz = pb.maxX > Math.min(prevCb.minX, curCb.minX) + 0.02
                        && pb.minX < Math.max(prevCb.maxX, curCb.maxX) - 0.02
                        && pb.maxZ > Math.min(prevCb.minZ, curCb.minZ) + 0.02
                        && pb.minZ < Math.max(prevCb.maxZ, curCb.maxZ) - 0.02;
                if (horiz && pb.minY >= minTop - (wasRiding ? 1.10 : 0.65)
                        && pb.minY <= maxTop + (wasRiding ? 0.85 : 0.50)) {
                    if (curCb.maxY > bestNewTop) {
                        bestNewTop = curCb.maxY;
                        floorCx = (curCb.minX + curCb.maxX) * 0.5;
                        floorCz = (curCb.minZ + curCb.maxZ) * 0.5;
                        standing = true;
                    }
                }
            }

            if (standing) {
                nextLocalRiding = cs.id;
                localPreCarryX = player.getX();
                localPreCarryY = player.getY();
                localPreCarryZ = player.getZ();
                localCarriedThisTick = true;

                double carryX = dx, carryZ = dz;
                if (Math.abs(dRotY) > 1e-4f) {
                    double rad = Math.toRadians(dRotY);
                    double cos = Math.cos(rad), sin = Math.sin(rad);
                    double rx = player.getX() - (cs.prevX + 0.5);
                    double rz = player.getZ() - (cs.prevZ + 0.5);
                    carryX += (rx * cos + rz * sin) - rx;
                    carryZ += (-rx * sin + rz * cos) - rz;
                    player.setYRot(player.getYRot() + dRotY);
                }
                Vec3 vel = player.getDeltaMovement();
                boolean jumpingUp = vel.y > 0.14;
                double nextY = jumpingUp
                        ? Math.max(player.getY(), bestNewTop)
                        : (dy > 0 ? Math.max(player.getY() + dy, bestNewTop) : bestNewTop);
                MovingStructureManager.safeCarryEntity(mc.level, player, carryX, nextY, carryZ, floorCx, floorCz);
                if (!jumpingUp) {
                    player.setOnGround(true);
                    player.fallDistance = 0f;
                    if (vel.y < 0.0) {
                        player.setDeltaMovement(vel.x, 0.0, vel.z);
                    }
                }
            }
        }
        localRidingStructId = nextLocalRiding;
        if (toRemove != null) {
            for (String id : toRemove) {
                STRUCTURES.remove(id);
            }
        }
    }

    /**
     * Вызывается в {@code ClientTickEvent.Phase.END} (ПОСЛЕ {@code LocalPlayer.tick()} и {@code level.tickEntities()}):
     * 1) Восстанавливает {@code player.xo/yo/zo} в начало тика для плавной 240 FPS интерполяции камеры 1:1 с лифтом.
     * 2) Плавно переносит всех остальных игроков ({@code RemotePlayer}), мобов и сущностей без 150мс сетевой задержки.
     */
    public static void tickClientEnd(Minecraft mc) {
        if (STRUCTURES.isEmpty() || mc == null || mc.level == null || mc.isPaused()) return;
        String curDim = mc.level.dimension().location().toString();
        LocalPlayer player = mc.player;

        if (localCarriedThisTick && player != null) {
            double d2 = (player.getX() - localPreCarryX) * (player.getX() - localPreCarryX)
                    + (player.getY() - localPreCarryY) * (player.getY() - localPreCarryY)
                    + (player.getZ() - localPreCarryZ) * (player.getZ() - localPreCarryZ);
            if (d2 < 16.0) {
                player.xo = localPreCarryX;
                player.yo = localPreCarryY;
                player.zo = localPreCarryZ;
            }
        }

        Map<Integer, String> nextRiding = new java.util.HashMap<>();
        for (ClientStruct cs : STRUCTURES.values()) {
            if (cs.pendingPlacedRemove || !curDim.equalsIgnoreCase(cs.dimension)) continue;
            double dx = cs.tickDx, dy = cs.tickDy, dz = cs.tickDz;
            float dRotY = cs.tickDRotY;
            if (Math.abs(dx) < 1e-6 && Math.abs(dy) < 1e-6 && Math.abs(dz) < 1e-6 && Math.abs(dRotY) < 1e-4f) {
                continue;
            }

            AABB coarse = coarseBox(cs, cs.prevX, cs.prevY, cs.prevZ, cs.prevRotY)
                    .minmax(coarseBox(cs, cs.curX, cs.curY, cs.curZ, cs.curRotY))
                    .inflate(0.55, 1.15, 0.55);

            for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
                if (e == null || e == player || e.isRemoved() || e.isSpectator() || e.noPhysics || e.getVehicle() != null) {
                    continue;
                }
                if (e instanceof net.minecraft.world.entity.player.Player pl && pl.getAbilities().flying) {
                    continue;
                }
                AABB eb = e.getBoundingBox();
                boolean wasRiding = cs.id.equals(RIDING_ENTITIES.get(e.getId()));
                if (!eb.intersects(wasRiding ? coarse.inflate(0.25, 0.75, 0.25) : coarse)) {
                    continue;
                }
                double belowTol = wasRiding ? 1.10 : 0.65;
                double aboveTol = wasRiding ? 0.95 : 0.65;
                boolean standing = false;
                double bestPrevTop = Double.NEGATIVE_INFINITY;
                double bestNewTop = Double.NEGATIVE_INFINITY;
                double floorCx = e.getX(), floorCz = e.getZ();
                for (Cell c : cs.solidCells) {
                    AABB prevCb = MovingStructureManager.cellWorldBox(
                            cs.prevX, cs.prevY, cs.prevZ, cs.prevRotY,
                            c.rx, c.ry, c.rz, c.cMinX, c.cMinY, c.cMinZ, c.cMaxX, c.cMaxY, c.cMaxZ);
                    AABB curCb = MovingStructureManager.cellWorldBox(
                            cs.curX, cs.curY, cs.curZ, cs.curRotY,
                            c.rx, c.ry, c.rz, c.cMinX, c.cMinY, c.cMinZ, c.cMaxX, c.cMaxY, c.cMaxZ);
                    double minTop = Math.min(prevCb.maxY, curCb.maxY);
                    double maxTop = Math.max(prevCb.maxY, curCb.maxY);
                    if (curCb.maxY > eb.minY + (wasRiding ? 1.15 : 0.85)) continue;
                    boolean horiz = eb.maxX > Math.min(prevCb.minX, curCb.minX) + 0.02
                            && eb.minX < Math.max(prevCb.maxX, curCb.maxX) - 0.02
                            && eb.maxZ > Math.min(prevCb.minZ, curCb.minZ) + 0.02
                            && eb.minZ < Math.max(prevCb.maxZ, curCb.maxZ) - 0.02;
                    if (horiz && eb.minY >= minTop - belowTol && eb.minY <= maxTop + aboveTol) {
                        if (curCb.maxY > bestNewTop) {
                            bestNewTop = curCb.maxY;
                            bestPrevTop = prevCb.maxY;
                            floorCx = (curCb.minX + curCb.maxX) * 0.5;
                            floorCz = (curCb.minZ + curCb.maxZ) * 0.5;
                            standing = true;
                        }
                    }
                }
                if (!standing) continue;
                nextRiding.put(e.getId(), cs.id);
                double carryX = dx, carryZ = dz;
                if (Math.abs(dRotY) > 1e-4f) {
                    double rad = Math.toRadians(dRotY);
                    double cos = Math.cos(rad), sin = Math.sin(rad);
                    double rx = e.getX() - (cs.prevX + 0.5);
                    double rz = e.getZ() - (cs.prevZ + 0.5);
                    carryX += (rx * cos + rz * sin) - rx;
                    carryZ += (-rx * sin + rz * cos) - rz;
                    e.setYRot(e.getYRot() + dRotY);
                }
                boolean jumpingUp = e.getDeltaMovement().y > 0.15;
                double nextY = jumpingUp ? Math.max(e.getY(), bestNewTop) : bestNewTop;
                if (wasRiding && !jumpingUp && Math.abs(e.yo - bestPrevTop) > 0.15) {
                    e.yo = bestPrevTop;
                }
                MovingStructureManager.safeCarryEntity(mc.level, e, carryX, nextY, carryZ, floorCx, floorCz);
                if (e instanceof net.minecraft.world.entity.LivingEntity) {
                    e.lerpTo(e.getX(), e.getY(), e.getZ(), e.getYRot(), e.getXRot(), 1, false);
                }
                if (!jumpingUp) {
                    e.setOnGround(true);
                    e.fallDistance = 0f;
                }
            }
        }
        RIDING_ENTITIES.clear();
        RIDING_ENTITIES.putAll(nextRiding);
    }

    public static void renderWorld(PoseStack pose, Vec3 camPos, float partialTick) {
        if (STRUCTURES.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) return;
        String curDim = mc.level.dimension().location().toString();
        BlockRenderDispatcher brd = mc.getBlockRenderer();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();

        for (ClientStruct cs : STRUCTURES.values()) {
            if (!curDim.equalsIgnoreCase(cs.dimension)) continue;
            double wx = Mth.lerp(partialTick, cs.prevX, cs.curX);
            double wy = Mth.lerp(partialTick, cs.prevY, cs.curY);
            double wz = Mth.lerp(partialTick, cs.prevZ, cs.curZ);
            float rx = Mth.lerp(partialTick, cs.prevRotX, cs.curRotX);
            float ry = Mth.lerp(partialTick, cs.prevRotY, cs.curRotY);
            float rz = Mth.lerp(partialTick, cs.prevRotZ, cs.curRotZ);

            pose.pushPose();
            pose.translate(wx - camPos.x + 0.5, wy - camPos.y, wz - camPos.z + 0.5);
            if (ry != 0f) pose.mulPose(Axis.YP.rotationDegrees(ry));
            if (rx != 0f) pose.mulPose(Axis.XP.rotationDegrees(rx));
            if (rz != 0f) pose.mulPose(Axis.ZP.rotationDegrees(rz));
            pose.translate(-0.5, 0.0, -0.5);

            for (Cell c : cs.cells) {
                pose.pushPose();
                pose.translate(c.rx, c.ry, c.rz);
                int lit = LightTexture.FULL_BRIGHT;
                try {
                    BlockPos litPos = BlockPos.containing(wx + c.rx + 0.5, wy + c.ry + 0.5, wz + c.rz + 0.5);
                    lit = net.minecraft.client.renderer.LevelRenderer.getLightColor(mc.level, litPos);
                } catch (Throwable ignored) {
                }
                try {
                    brd.renderSingleBlock(c.state, pose, buffers, lit, OverlayTexture.NO_OVERLAY);
                } catch (Throwable ignored) {
                }
                pose.popPose();
            }
            pose.popPose();
        }
        buffers.endBatch();
    }

    private static AABB coarseBox(ClientStruct s, double wx, double wy, double wz, float rotY) {
        if (Math.abs(rotY) < 0.25f) {
            return new AABB(wx + s.minX, wy + s.minY, wz + s.minZ,
                    wx + s.maxX, wy + s.maxY, wz + s.maxZ);
        }
        double rad = Math.toRadians(rotY);
        double cos = Math.cos(rad), sin = Math.sin(rad);
        double[] xs = {s.minX - 0.5, s.maxX - 0.5};
        double[] zs = {s.minZ - 0.5, s.maxZ - 0.5};
        double mnX = Double.POSITIVE_INFINITY, mxX = Double.NEGATIVE_INFINITY;
        double mnZ = Double.POSITIVE_INFINITY, mxZ = Double.NEGATIVE_INFINITY;
        for (double lx : xs) {
            for (double lz : zs) {
                double tx = wx + 0.5 + lx * cos + lz * sin;
                double tz = wz + 0.5 - lx * sin + lz * cos;
                if (tx < mnX) mnX = tx;
                if (tx > mxX) mxX = tx;
                if (tz < mnZ) mnZ = tz;
                if (tz > mxZ) mxZ = tz;
            }
        }
        return new AABB(mnX, wy + s.minY, mnZ, mxX, wy + s.maxY, mxZ);
    }
}
