package com.scriptcraft.world;

import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.MovingStructurePacket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Серверный движок плавных движущихся конструкций (v1.4.4 / улучшено в v1.5.5):
 * раздвижные/поворотные двери, гермозатворы, лифты и движущиеся платформы без мерцания на стыке кадров!
 *
 * Особенности v1.5.5:
 * - По-блочные (per-cell) твёрдые коллизии через {@link MovingStructureCollision} (игроки спокойно стоят
 *   ВНУТРИ кабины лифта с полом, стенами и крышей и не выталкиваются из неё, не проваливаясь сквозь пол!).
 * - Поддержка {@code speed <бл/с>}, относительного {@code by dx dy dz}, {@code ~} от позиции структуры
 *   и мгновенной авто-установки блоков {@code and place} в момент прибытия без мерцания.
 * - Сохранение и восстановление BlockEntity NBT (сундуки, таблички, кастомные Geo-блоки).
 */
public final class MovingStructureManager {
    public record BlockCell(int rx, int ry, int rz, BlockState state, boolean solid,
                            double cMinX, double cMinY, double cMinZ,
                            double cMaxX, double cMaxY, double cMaxZ,
                            @Nullable CompoundTag beTag) {
        public static BlockCell of(int rx, int ry, int rz, BlockState state, @Nullable CompoundTag beTag) {
            VoxelShape shape = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
            if (shape.isEmpty()) {
                return new BlockCell(rx, ry, rz, state, false, 0, 0, 0, 0, 0, 0, beTag);
            }
            AABB b = shape.bounds();
            return new BlockCell(rx, ry, rz, state, true, b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ, beTag);
        }
    }

    public static final class Structure {
        public final String id;
        public final String dimension;
        public final List<BlockCell> cells;
        public final List<BlockCell> solidCells;
        public final int minX, minY, minZ, maxX, maxY, maxZ; // локальные границы относительно anchor
        public final int origAnchorX, origAnchorY, origAnchorZ;

        public double curX, curY, curZ;
        public double startX, startY, startZ;
        public double targetX, targetY, targetZ;
        public float curRotX, curRotY, curRotZ;
        public float startRotX, startRotY, startRotZ;
        public float targetRotX, targetRotY, targetRotZ;
        public int moveStartTick;
        public int moveDurationTicks;
        public String easing = "smooth";
        public boolean moving;
        public boolean autoPlace;

        public Structure(String id, String dimension, List<BlockCell> cells, double anchorX, double anchorY, double anchorZ) {
            this.id = id;
            this.dimension = dimension;
            this.cells = cells;
            List<BlockCell> solids = new ArrayList<>();
            for (BlockCell c : cells) {
                if (c.solid) solids.add(c);
            }
            this.solidCells = List.copyOf(solids);
            this.curX = this.startX = this.targetX = anchorX;
            this.curY = this.startY = this.targetY = anchorY;
            this.curZ = this.startZ = this.targetZ = anchorZ;
            this.origAnchorX = (int) Math.round(anchorX);
            this.origAnchorY = (int) Math.round(anchorY);
            this.origAnchorZ = (int) Math.round(anchorZ);
            int mx = 0, my = 0, mz = 0, xx = 0, xy = 0, xz = 0;
            boolean first = true;
            for (BlockCell c : cells) {
                if (first) {
                    mx = xx = c.rx; my = xy = c.ry; mz = xz = c.rz;
                    first = false;
                } else {
                    if (c.rx < mx) mx = c.rx; if (c.rx > xx) xx = c.rx;
                    if (c.ry < my) my = c.ry; if (c.ry > xy) xy = c.ry;
                    if (c.rz < mz) mz = c.rz; if (c.rz > xz) xz = c.rz;
                }
            }
            this.minX = mx; this.minY = my; this.minZ = mz;
            this.maxX = xx + 1; this.maxY = xy + 1; this.maxZ = xz + 1;
        }
    }

    private static final int MAX_CELLS = 512;
    private static final Map<String, Structure> STRUCTURES = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> RIDING_GRACE_UNTIL = new ConcurrentHashMap<>();
    private static volatile int lastServerTick = 0;

    private MovingStructureManager() {
    }

    public static boolean hasAny() {
        return !STRUCTURES.isEmpty();
    }

    public static boolean isRiding(@Nullable ServerPlayer player) {
        if (player == null) return false;
        Integer until = RIDING_GRACE_UNTIL.get(player.getUUID());
        return until != null && until >= lastServerTick;
    }

    /**
     * Вызывается в {@code ServerStoppingEvent} ДО сохранения чанков:
     * возвращает все активные движущиеся конструкции как реальные блоки на свои места и очищает клиентов,
     * чтобы после перезапуска сервера никогда не оставалось зависших/неубираемых блоков или дыр в лифтах!
     */
    public static void onServerStopping(@Nullable MinecraftServer server) {
        if (STRUCTURES.isEmpty()) return;
        List<String> ids = new ArrayList<>(STRUCTURES.keySet());
        for (String id : ids) {
            Structure s = STRUCTURES.get(id);
            if (s != null) {
                s.curX = s.targetX;
                s.curY = s.targetY;
                s.curZ = s.targetZ;
                s.moving = false;
                remove(server, id, true);
            }
        }
        STRUCTURES.clear();
        RIDING_GRACE_UNTIL.clear();
        if (server != null) {
            ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), MovingStructurePacket.clearAll());
        }
    }

    public static void onServerStopped() {
        STRUCTURES.clear();
        RIDING_GRACE_UNTIL.clear();
    }

    public static void onLogin(ServerPlayer player) {
        if (player == null) return;
        // Всегда сначала очищаем возможный устаревший кэш конструкций на клиенте (например после краша/рестарта сервера)
        ModNetwork.sendTo(player, MovingStructurePacket.clearAll());
        if (STRUCTURES.isEmpty()) return;
        for (Structure s : STRUCTURES.values()) {
            ModNetwork.sendTo(player, toPacket(s, MovingStructurePacket.CREATE));
        }
    }

    public static boolean create(ServerLevel level, String rawId, BlockPos p1, BlockPos p2, @Nullable BlockPos anchor) {
        if (level == null || rawId == null || rawId.isBlank()) return false;
        String id = rawId.strip().toLowerCase(Locale.ROOT);
        int x1 = Math.min(p1.getX(), p2.getX()), x2 = Math.max(p1.getX(), p2.getX());
        int y1 = Math.min(p1.getY(), p2.getY()), y2 = Math.max(p1.getY(), p2.getY());
        int z1 = Math.min(p1.getZ(), p2.getZ()), z2 = Math.max(p1.getZ(), p2.getZ());
        BlockPos anc = anchor != null ? anchor : new BlockPos(x1, y1, z1);

        List<BlockCell> cells = new ArrayList<>();
        for (int x = x1; x <= x2; x++) {
            for (int y = y1; y <= y2; y++) {
                for (int z = z1; z <= z2; z++) {
                    if (cells.size() >= MAX_CELLS) break;
                    BlockPos bp = new BlockPos(x, y, z);
                    BlockState st = level.getBlockState(bp);
                    if (!st.isAir()) {
                        BlockEntity be = level.getBlockEntity(bp);
                        CompoundTag beTag = be != null ? be.saveWithoutMetadata() : null;
                        cells.add(BlockCell.of(x - anc.getX(), y - anc.getY(), z - anc.getZ(), st, beTag));
                    }
                }
            }
        }
        if (cells.isEmpty()) return false;

        // Убираем старую структуру с тем же id, если есть
        remove(level.getServer(), id, false);

        Structure s = new Structure(id, level.dimension().location().toString(), cells, anc.getX(), anc.getY(), anc.getZ());
        STRUCTURES.put(id, s);
        // Сначала отправляем клиенту визуальную копию, затем быстро очищаем реальные блоки — НОЛЬ мерцания!
        ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), toPacket(s, MovingStructurePacket.CREATE));
        for (BlockCell c : cells) {
            BlockPos pos = anc.offset(c.rx, c.ry, c.rz);
            if (c.beTag != null) {
                level.removeBlockEntity(pos);
            }
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        return true;
    }

    public static boolean move(MinecraftServer server, String rawId, double tx, double ty, double tz,
                               int durationTicks, String easing) {
        return move(server, rawId, tx, ty, tz, durationTicks, easing, false);
    }

    public static boolean move(MinecraftServer server, String rawId, double tx, double ty, double tz,
                               int durationTicks, String easing, boolean autoPlace) {
        Structure s = get(rawId);
        if (s == null || server == null) return false;
        s.startX = s.curX; s.startY = s.curY; s.startZ = s.curZ;
        s.startRotX = s.curRotX; s.startRotY = s.curRotY; s.startRotZ = s.curRotZ;
        s.targetX = tx; s.targetY = ty; s.targetZ = tz;
        s.targetRotX = s.curRotX; s.targetRotY = s.curRotY; s.targetRotZ = s.curRotZ;
        s.moveStartTick = server.getTickCount();
        s.moveDurationTicks = Math.max(1, durationTicks);
        s.easing = normalizeEasing(easing);
        s.autoPlace = autoPlace;
        s.moving = true;
        ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), toPacket(s, MovingStructurePacket.UPDATE));
        return true;
    }

    public static boolean moveBySpeed(MinecraftServer server, String rawId, double tx, double ty, double tz,
                                      double blocksPerSec, String easing, boolean autoPlace) {
        Structure s = get(rawId);
        if (s == null || server == null) return false;
        double dx = tx - s.curX, dy = ty - s.curY, dz = tz - s.curZ;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double spd = Math.max(0.05, blocksPerSec);
        int ticks = Math.max(1, (int) Math.round((dist / spd) * 20.0));
        return move(server, rawId, tx, ty, tz, ticks, easing, autoPlace);
    }

    public static boolean rotate(MinecraftServer server, String rawId, float degDelta, String axis,
                                 int durationTicks, String easing) {
        return rotate(server, rawId, degDelta, axis, durationTicks, easing, false);
    }

    public static boolean rotate(MinecraftServer server, String rawId, float degDelta, String axis,
                                 int durationTicks, String easing, boolean autoPlace) {
        Structure s = get(rawId);
        if (s == null || server == null) return false;
        s.startX = s.curX; s.startY = s.curY; s.startZ = s.curZ;
        s.startRotX = s.curRotX; s.startRotY = s.curRotY; s.startRotZ = s.curRotZ;
        s.targetX = s.curX; s.targetY = s.curY; s.targetZ = s.curZ;
        s.targetRotX = s.curRotX + ("x".equalsIgnoreCase(axis) ? degDelta : 0f);
        s.targetRotY = s.curRotY + (("y".equalsIgnoreCase(axis) || axis == null || axis.isBlank()) ? degDelta : 0f);
        s.targetRotZ = s.curRotZ + ("z".equalsIgnoreCase(axis) ? degDelta : 0f);
        s.moveStartTick = server.getTickCount();
        s.moveDurationTicks = Math.max(1, durationTicks);
        s.easing = normalizeEasing(easing);
        s.autoPlace = autoPlace;
        s.moving = true;
        ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), toPacket(s, MovingStructurePacket.UPDATE));
        return true;
    }

    public static boolean remove(@Nullable MinecraftServer server, String rawId, boolean placeBlocksBack) {
        Structure s = STRUCTURES.remove(rawId == null ? "" : rawId.strip().toLowerCase(Locale.ROOT));
        if (s == null) return false;
        if (placeBlocksBack && server != null) {
            ServerLevel sl = resolveLevel(server, s.dimension);
            if (sl != null) {
                BlockPos base = BlockPos.containing(Math.round(s.curX), Math.round(s.curY), Math.round(s.curZ));
                int shiftX = base.getX() - s.origAnchorX;
                int shiftY = base.getY() - s.origAnchorY;
                int shiftZ = base.getZ() - s.origAnchorZ;
                // Быстрая пакетная установка БЕЗ каскадных neighbor-обновлений каждого блока!
                for (BlockCell c : s.cells) {
                    BlockPos dst = base.offset(c.rx, c.ry, c.rz);
                    sl.setBlock(dst, c.state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                    if (c.beTag != null) {
                        BlockEntity be = sl.getBlockEntity(dst);
                        if (be != null) {
                            CompoundTag tag = c.beTag.copy();
                            tag.putInt("x", dst.getX());
                            tag.putInt("y", dst.getY());
                            tag.putInt("z", dst.getZ());
                            // Пересчитываем ParentPos/ParentX/Y/Z для ячеек автохитбокса geo_collider!
                            if ((shiftX != 0 || shiftY != 0 || shiftZ != 0) && tag.contains("ParentPos")) {
                                BlockPos oldP = BlockPos.of(tag.getLong("ParentPos"));
                                BlockPos newP = oldP.offset(shiftX, shiftY, shiftZ);
                                tag.putLong("ParentPos", newP.asLong());
                                tag.putInt("ParentX", newP.getX());
                                tag.putInt("ParentY", newP.getY());
                                tag.putInt("ParentZ", newP.getZ());
                            }
                            be.load(tag);
                            be.setChanged();
                        }
                    }
                    sl.getChunkSource().blockChanged(dst);
                }
                ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(),
                        MovingStructurePacket.removePlaced(s.id, base.getX(), base.getY(), base.getZ()));
                return true;
            }
        }
        if (server != null) {
            ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), MovingStructurePacket.remove(s.id));
        }
        return true;
    }

    public static boolean stop(@Nullable MinecraftServer server, String rawId) {
        Structure s = get(rawId);
        if (s == null) return false;
        s.targetX = s.curX; s.targetY = s.curY; s.targetZ = s.curZ;
        s.targetRotX = s.curRotX; s.targetRotY = s.curRotY; s.targetRotZ = s.curRotZ;
        s.moving = false;
        s.autoPlace = false;
        if (server != null) {
            ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), toPacket(s, MovingStructurePacket.UPDATE));
        }
        return true;
    }

    public static boolean isMoving(@Nullable String rawId) {
        Structure s = get(rawId);
        return s != null && s.moving;
    }

    public static boolean exists(@Nullable String rawId) {
        return get(rawId) != null;
    }

    @Nullable
    public static Structure get(@Nullable String rawId) {
        if (rawId == null || rawId.isBlank()) return null;
        return STRUCTURES.get(rawId.strip().toLowerCase(Locale.ROOT));
    }

    /**
     * Добавляет по-блочные коллайдеры серверных структур в {@link EntityMovingStructureMixin}.
     * Для {@link ServerPlayer} во время активного движения ({@code s.moving}) пропускаем серверную блокировку,
     * чтобы рассинхрон пинга (1–2 тика между клиентом и сервером) не вызывал ванильный откат ("moved wrongly")
     * и падение игрока под пол лифта — на клиенте физика твёрдая на 100%.
     */
    public static boolean collectColliders(Level level, @Nullable Entity entity, AABB query, List<VoxelShape> out) {
        if (STRUCTURES.isEmpty() || level == null) return false;
        boolean isServerPlayer = entity instanceof ServerPlayer;
        String dim = level.dimension().location().toString();
        boolean added = false;
        for (Structure s : STRUCTURES.values()) {
            if (!dim.equalsIgnoreCase(s.dimension) || s.solidCells.isEmpty()) continue;
            if (isServerPlayer && s.moving) continue;
            AABB coarse = rotatedWorldBox(s, s.curX, s.curY, s.curZ, s.curRotY);
            if (!coarse.intersects(query)) continue;
            for (BlockCell c : s.solidCells) {
                AABB cb = cellWorldBox(s.curX, s.curY, s.curZ, s.curRotY, c);
                if (cb.intersects(query)) {
                    out.add(Shapes.create(cb));
                    added = true;
                }
            }
        }
        return added;
    }

    /** Безопасный перенос сущности без вталкивания в соседние реальные блоки стен/шахты. */
    public static void safeCarryEntity(Level level, Entity ent, double carryX, double targetY, double carryZ,
                                       double floorCenterX, double floorCenterZ) {
        double dy = targetY - ent.getY();
        if (Math.abs(dy) > 1e-5) {
            AABB testV = ent.getBoundingBox().move(0, dy, 0);
            if (isClearOfWorldBlocks(level, ent, testV)) {
                ent.setPos(ent.getX(), targetY, ent.getZ());
            } else if (dy > 0) {
                // Если плечо слегка задело край проёма шахты — мягко подтягиваем к центру пола лифта
                double toCx = floorCenterX - ent.getX();
                double toCz = floorCenterZ - ent.getZ();
                double dist = Math.hypot(toCx, toCz);
                boolean freed = false;
                if (dist > 0.02) {
                    double step = Math.min(0.35, dist);
                    double nx = (toCx / dist) * step;
                    double nz = (toCz / dist) * step;
                    if (isClearOfWorldBlocks(level, ent, ent.getBoundingBox().move(nx, dy, nz))) {
                        ent.setPos(ent.getX() + nx, targetY, ent.getZ() + nz);
                        freed = true;
                    }
                }
                if (!freed) {
                    ent.move(MoverType.SHULKER, new Vec3(0, dy, 0));
                }
            } else {
                ent.move(MoverType.SHULKER, new Vec3(0, dy, 0));
            }
        }
        if (Math.abs(carryX) > 1e-5 || Math.abs(carryZ) > 1e-5) {
            AABB testH = ent.getBoundingBox().move(carryX, 0, carryZ);
            if (isClearOfWorldBlocks(level, ent, testH)) {
                ent.setPos(ent.getX() + carryX, ent.getY(), ent.getZ() + carryZ);
            } else {
                ent.move(MoverType.SHULKER, new Vec3(carryX, 0, carryZ));
            }
        }
    }

    public static boolean isClearOfWorldBlocks(Level level, Entity ent, AABB box) {
        return !level.getBlockCollisions(ent, box.deflate(1e-4)).iterator().hasNext();
    }

    public static void tick(MinecraftServer server) {
        if (server == null) return;
        int nowTick = server.getTickCount();
        lastServerTick = nowTick;
        if (STRUCTURES.isEmpty()) {
            if (!RIDING_GRACE_UNTIL.isEmpty() && (nowTick % 40) == 0) {
                RIDING_GRACE_UNTIL.entrySet().removeIf(e -> e.getValue() < nowTick);
            }
            return;
        }
        List<String> toAutoPlace = null;
        for (Structure s : STRUCTURES.values()) {
            ServerLevel sl = resolveLevel(server, s.dimension);
            if (sl == null) continue;

            double prevX = s.curX, prevY = s.curY, prevZ = s.curZ;
            float prevRotY = s.curRotY;
            if (s.moving) {
                float rawT = Mth.clamp((nowTick - s.moveStartTick) / (float) Math.max(1, s.moveDurationTicks), 0f, 1f);
                float t = ease(s.easing, rawT);
                s.curX = Mth.lerp(t, s.startX, s.targetX);
                s.curY = Mth.lerp(t, s.startY, s.targetY);
                s.curZ = Mth.lerp(t, s.startZ, s.targetZ);
                s.curRotX = Mth.lerp(t, s.startRotX, s.targetRotX);
                s.curRotY = Mth.lerp(t, s.startRotY, s.targetRotY);
                s.curRotZ = Mth.lerp(t, s.startRotZ, s.targetRotZ);
                if (rawT >= 1.0f) {
                    s.curX = s.targetX; s.curY = s.targetY; s.curZ = s.targetZ;
                    s.curRotX = s.targetRotX; s.curRotY = s.targetRotY; s.curRotZ = s.targetRotZ;
                    s.moving = false;
                    if (s.autoPlace) {
                        if (toAutoPlace == null) toAutoPlace = new ArrayList<>(2);
                        toAutoPlace.add(s.id);
                    }
                }
            }

            double dx = s.curX - prevX, dy = s.curY - prevY, dz = s.curZ - prevZ;
            float dRotY = s.curRotY - prevRotY;
            boolean moved = Math.abs(dx) > 1e-6 || Math.abs(dy) > 1e-6 || Math.abs(dz) > 1e-6 || Math.abs(dRotY) > 1e-4f;

            // По-блочная коллизия и перевозка (swept-захват пола без проваливания и без вталкивания в стены шахты!)
            AABB coarse = rotatedWorldBox(s, s.curX, s.curY, s.curZ, s.curRotY)
                    .minmax(rotatedWorldBox(s, prevX, prevY, prevZ, prevRotY));
            AABB query = coarse.inflate(0.55, 1.15, 0.55);
            List<Entity> ents = sl.getEntities((Entity) null, query, e -> !e.isSpectator() && !e.noPhysics && e.isAlive());
            for (Entity ent : ents) {
                AABB eb = ent.getBoundingBox();
                boolean wasRiding = isEntityGrace(ent.getUUID(), nowTick);
                boolean standing = false;
                double supportTop = Double.NEGATIVE_INFINITY;
                double floorCx = ent.getX(), floorCz = ent.getZ();
                for (BlockCell c : s.solidCells) {
                    AABB prevCb = cellWorldBox(prevX, prevY, prevZ, prevRotY, c);
                    AABB curCb = cellWorldBox(s.curX, s.curY, s.curZ, s.curRotY, c);
                    double minTop = Math.min(prevCb.maxY, curCb.maxY);
                    double maxTop = Math.max(prevCb.maxY, curCb.maxY);
                    // Не перехватываем потолок/крышу кабины выше пояса сущности!
                    if (curCb.maxY > eb.minY + (wasRiding ? 1.15 : 0.85)) continue;
                    boolean horiz = (eb.maxX > Math.min(prevCb.minX, curCb.minX) + 0.02
                            && eb.minX < Math.max(prevCb.maxX, curCb.maxX) - 0.02
                            && eb.maxZ > Math.min(prevCb.minZ, curCb.minZ) + 0.02
                            && eb.minZ < Math.max(prevCb.maxZ, curCb.maxZ) - 0.02);
                    if (horiz && eb.minY >= minTop - (wasRiding ? 1.10 : 0.65)
                            && eb.minY <= maxTop + (wasRiding ? 0.85 : 0.55)) {
                        if (curCb.maxY > supportTop) {
                            supportTop = curCb.maxY;
                            floorCx = (curCb.minX + curCb.maxX) * 0.5;
                            floorCz = (curCb.minZ + curCb.maxZ) * 0.5;
                            standing = true;
                        }
                    }
                }
                if (standing) {
                    RIDING_GRACE_UNTIL.put(ent.getUUID(), nowTick + 14);
                    ent.resetFallDistance();
                    ent.setOnGround(true);
                    if (moved && !(ent instanceof ServerPlayer)) {
                        double carryX = dx, carryZ = dz;
                        if (Math.abs(dRotY) > 1e-4f) {
                            double rad = Math.toRadians(dRotY);
                            double cos = Math.cos(rad), sin = Math.sin(rad);
                            double rx = ent.getX() - (prevX + 0.5);
                            double rz = ent.getZ() - (prevZ + 0.5);
                            carryX += (rx * cos + rz * sin) - rx;
                            carryZ += (-rx * sin + rz * cos) - rz;
                            ent.setYRot(ent.getYRot() + dRotY);
                        }
                        double targetY = dy < 0 ? Math.min(ent.getY() + dy, supportTop + 0.002) : Math.max(ent.getY() + dy, supportTop);
                        safeCarryEntity(sl, ent, carryX, targetY, carryZ, floorCx, floorCz);
                        ent.hasImpulse = true;
                        Vec3 vel = ent.getDeltaMovement();
                        if (dy <= 0 && vel.y < dy) {
                            ent.setDeltaMovement(vel.x, dy, vel.z);
                        }
                    }
                } else if (moved && !(ent instanceof ServerPlayer)) {
                    // Мягкое выталкивание мобов из закрывающейся двери (только если позади есть свободное место, не в стену!)
                    for (BlockCell c : s.solidCells) {
                        AABB cb = cellWorldBox(s.curX, s.curY, s.curZ, s.curRotY, c);
                        if (!eb.intersects(cb)) continue;
                        double pL = eb.maxX - cb.minX, pR = cb.maxX - eb.minX;
                        double pB = eb.maxZ - cb.minZ, pF = cb.maxZ - eb.minZ;
                        double pT = cb.maxY - eb.minY;
                        double minH = Math.min(Math.min(pL, pR), Math.min(pB, pF));
                        if (pT < minH && pT < 0.65) {
                            ent.move(MoverType.SHULKER, new Vec3(0, pT + 0.01, 0));
                            ent.setOnGround(true);
                            ent.resetFallDistance();
                        } else if (Math.min(pL, pR) < Math.min(pB, pF)) {
                            ent.move(MoverType.SHULKER, new Vec3(pL < pR ? -(pL + 0.02) : (pR + 0.02), 0, 0));
                        } else {
                            ent.move(MoverType.SHULKER, new Vec3(0, 0, pB < pF ? -(pB + 0.02) : (pF + 0.02)));
                        }
                        break;
                    }
                }
            }
        }
        if (toAutoPlace != null) {
            for (String id : toAutoPlace) {
                remove(server, id, true);
            }
        }
    }

    private static boolean isEntityGrace(UUID id, int nowTick) {
        Integer until = RIDING_GRACE_UNTIL.get(id);
        return until != null && until >= nowTick;
    }

    public static AABB cellWorldBox(double wx, double wy, double wz, float rotY, BlockCell c) {
        return cellWorldBox(wx, wy, wz, rotY, c.rx, c.ry, c.rz, c.cMinX, c.cMinY, c.cMinZ, c.cMaxX, c.cMaxY, c.cMaxZ);
    }

    public static AABB cellWorldBox(double wx, double wy, double wz, float rotY,
                                    int rx, int ry, int rz,
                                    double cMinX, double cMinY, double cMinZ,
                                    double cMaxX, double cMaxY, double cMaxZ) {
        if (Math.abs(rotY) < 0.25f) {
            return new AABB(wx + rx + cMinX, wy + ry + cMinY, wz + rz + cMinZ,
                    wx + rx + cMaxX, wy + ry + cMaxY, wz + rz + cMaxZ);
        }
        double rad = Math.toRadians(rotY);
        double cos = Math.cos(rad), sin = Math.sin(rad);
        double[] xs = {rx + cMinX - 0.5, rx + cMaxX - 0.5};
        double[] zs = {rz + cMinZ - 0.5, rz + cMaxZ - 0.5};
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
        return new AABB(mnX, wy + ry + cMinY, mnZ, mxX, wy + ry + cMaxY, mxZ);
    }

    private static AABB rotatedWorldBox(Structure s, double wx, double wy, double wz, float rotY) {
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

    public static String normalizeEasing(@Nullable String raw) {
        if (raw == null) return "smooth";
        return switch (raw.strip().toLowerCase(Locale.ROOT).replace('-', '_')) {
            case "linear", "lin" -> "linear";
            case "ease_in", "in" -> "ease_in";
            case "ease_out", "out" -> "ease_out";
            case "ease_in_out", "inout" -> "ease_in_out";
            default -> "smooth";
        };
    }

    public static float ease(String mode, float t) {
        float c = Mth.clamp(t, 0f, 1f);
        return switch (mode == null ? "smooth" : mode) {
            case "linear" -> c;
            case "ease_in" -> c * c;
            case "ease_out" -> 1f - (1f - c) * (1f - c);
            case "ease_in_out" -> c < 0.5f ? 2f * c * c : 1f - (float) Math.pow(-2f * c + 2f, 2) / 2f;
            default -> c * c * (3f - 2f * c); // smoothstep
        };
    }

    @Nullable
    private static ServerLevel resolveLevel(MinecraftServer server, String dimId) {
        ResourceLocation rl = ResourceLocation.tryParse(dimId);
        if (rl == null) return server.overworld();
        return server.getLevel(ResourceKey.create(Registries.DIMENSION, rl));
    }

    private static MovingStructurePacket toPacket(Structure s, int action) {
        List<CompoundTag> tags = action == MovingStructurePacket.CREATE ? new ArrayList<>(s.cells.size()) : List.of();
        int[] rels = action == MovingStructurePacket.CREATE ? new int[s.cells.size() * 3] : new int[0];
        if (action == MovingStructurePacket.CREATE) {
            for (int i = 0; i < s.cells.size(); i++) {
                BlockCell c = s.cells.get(i);
                rels[i * 3] = c.rx;
                rels[i * 3 + 1] = c.ry;
                rels[i * 3 + 2] = c.rz;
                tags.add(NbtUtils.writeBlockState(c.state));
            }
        }
        return new MovingStructurePacket(action, s.id, s.dimension,
                s.curX, s.curY, s.curZ, s.targetX, s.targetY, s.targetZ,
                s.curRotX, s.curRotY, s.curRotZ, s.targetRotX, s.targetRotY, s.targetRotZ,
                s.moveDurationTicks, s.easing, s.moving, rels, tags);
    }
}
