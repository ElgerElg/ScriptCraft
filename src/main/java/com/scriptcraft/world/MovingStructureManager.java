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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Серверный движок плавных движущихся конструкций (v1.4.4):
 * раздвижные/поворотные двери, гермозатворы, лифты и движущиеся платформы без мерцания на стыке кадров!
 * Захватывает область блоков в виртуальную структуру, плавно двигает/вращает её с easing,
 * перевозит стоящих игроков/сущностей без тряски и при {@code place} возвращает реальные блоки на место.
 */
public final class MovingStructureManager {
    public record BlockCell(int rx, int ry, int rz, BlockState state) {
    }

    public static final class Structure {
        public final String id;
        public final String dimension;
        public final List<BlockCell> cells;
        public final int minX, minY, minZ, maxX, maxY, maxZ; // локальные границы относительно anchor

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

        public Structure(String id, String dimension, List<BlockCell> cells, double anchorX, double anchorY, double anchorZ) {
            this.id = id;
            this.dimension = dimension;
            this.cells = cells;
            this.curX = this.startX = this.targetX = anchorX;
            this.curY = this.startY = this.targetY = anchorY;
            this.curZ = this.startZ = this.targetZ = anchorZ;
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

    private MovingStructureManager() {
    }

    public static void onServerStopped() {
        STRUCTURES.clear();
    }

    public static void onLogin(ServerPlayer player) {
        if (player == null || STRUCTURES.isEmpty()) return;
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
                        cells.add(new BlockCell(x - anc.getX(), y - anc.getY(), z - anc.getZ(), st));
                    }
                }
            }
        }
        if (cells.isEmpty()) return false;

        // Убираем старую структуру с тем же id, если есть
        remove(level.getServer(), id, false);

        Structure s = new Structure(id, level.dimension().location().toString(), cells, anc.getX(), anc.getY(), anc.getZ());
        STRUCTURES.put(id, s);
        // Сначала отправляем клиенту визуальную копию, затем очищаем блоки — НОЛЬ мерцания!
        ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), toPacket(s, MovingStructurePacket.CREATE));
        for (BlockCell c : cells) {
            level.setBlock(anc.offset(c.rx, c.ry, c.rz), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        return true;
    }

    public static boolean move(MinecraftServer server, String rawId, double tx, double ty, double tz,
                               int durationTicks, String easing) {
        Structure s = get(rawId);
        if (s == null || server == null) return false;
        s.startX = s.curX; s.startY = s.curY; s.startZ = s.curZ;
        s.startRotX = s.curRotX; s.startRotY = s.curRotY; s.startRotZ = s.curRotZ;
        s.targetX = tx; s.targetY = ty; s.targetZ = tz;
        s.targetRotX = s.curRotX; s.targetRotY = s.curRotY; s.targetRotZ = s.curRotZ;
        s.moveStartTick = server.getTickCount();
        s.moveDurationTicks = Math.max(1, durationTicks);
        s.easing = normalizeEasing(easing);
        s.moving = true;
        ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), toPacket(s, MovingStructurePacket.UPDATE));
        return true;
    }

    public static boolean rotate(MinecraftServer server, String rawId, float degDelta, String axis,
                                 int durationTicks, String easing) {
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
                for (BlockCell c : s.cells) {
                    sl.setBlock(base.offset(c.rx, c.ry, c.rz), c.state, Block.UPDATE_ALL);
                }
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

    public static void tick(MinecraftServer server) {
        if (STRUCTURES.isEmpty() || server == null) return;
        int nowTick = server.getTickCount();
        for (Structure s : STRUCTURES.values()) {
            ServerLevel sl = resolveLevel(server, s.dimension);
            if (sl == null) continue;

            double prevX = s.curX, prevY = s.curY, prevZ = s.curZ;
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
                    s.moving = false;
                }
            }

            double dx = s.curX - prevX, dy = s.curY - prevY, dz = s.curZ - prevZ;
            // Твёрдая коллизия с учётом поворота по Y + мягкая перевозка игроков на лифтах/платформах
            AABB box = rotatedWorldBox(s);
            AABB query = box.inflate(0.25, 0.65, 0.25);
            List<Entity> ents = sl.getEntities((Entity) null, query, e -> !e.isSpectator() && !e.noPhysics && e.isAlive());
            for (Entity ent : ents) {
                AABB eb = ent.getBoundingBox();
                boolean standingOnTop = Math.abs(eb.minY - (prevY + s.maxY)) < 0.35
                        && eb.maxX > prevX + s.minX && eb.minX < prevX + s.maxX
                        && eb.maxZ > prevZ + s.minZ && eb.minZ < prevZ + s.maxZ;
                if (standingOnTop && (Math.abs(dx) > 1e-5 || Math.abs(dy) > 1e-5 || Math.abs(dz) > 1e-5)) {
                    ent.move(MoverType.PISTON, new Vec3(dx, dy, dz));
                    ent.setOnGround(true);
                    ent.resetFallDistance();
                } else if (eb.intersects(box)) {
                    // Защита от прохода сквозь закрытую/движущуюся дверь
                    double pL = eb.maxX - box.minX, pR = box.maxX - eb.minX;
                    double pB = eb.maxZ - box.minZ, pF = box.maxZ - eb.minZ;
                    double pT = box.maxY - eb.minY;
                    double minH = Math.min(Math.min(pL, pR), Math.min(pB, pF));
                    if (pT < minH && pT < 0.6) {
                        ent.move(MoverType.PISTON, new Vec3(0, pT + 0.01, 0));
                        ent.setOnGround(true);
                    } else if (Math.min(pL, pR) < Math.min(pB, pF)) {
                        ent.move(MoverType.PISTON, new Vec3(pL < pR ? -(pL + 0.02) : (pR + 0.02), 0, 0));
                    } else {
                        ent.move(MoverType.PISTON, new Vec3(0, 0, pB < pF ? -(pB + 0.02) : (pF + 0.02)));
                    }
                }
            }
        }
    }

    private static AABB rotatedWorldBox(Structure s) {
        if (Math.abs(s.curRotY) < 0.5f) {
            return new AABB(s.curX + s.minX, s.curY + s.minY, s.curZ + s.minZ,
                    s.curX + s.maxX, s.curY + s.maxY, s.curZ + s.maxZ);
        }
        double rad = Math.toRadians(s.curRotY);
        double cos = Math.cos(rad), sin = Math.sin(rad);
        double[] xs = {s.minX - 0.5, s.maxX - 0.5};
        double[] zs = {s.minZ - 0.5, s.maxZ - 0.5};
        double mnX = Double.POSITIVE_INFINITY, mxX = Double.NEGATIVE_INFINITY;
        double mnZ = Double.POSITIVE_INFINITY, mxZ = Double.NEGATIVE_INFINITY;
        for (double lx : xs) {
            for (double lz : zs) {
                double wx = s.curX + 0.5 + lx * cos + lz * sin;
                double wz = s.curZ + 0.5 - lx * sin + lz * cos;
                if (wx < mnX) mnX = wx;
                if (wx > mxX) mxX = wx;
                if (wz < mnZ) mnZ = wz;
                if (wz > mxZ) mxZ = wz;
            }
        }
        return new AABB(mnX, s.curY + s.minY, mnZ, mxX, s.curY + s.maxY, mxZ);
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
