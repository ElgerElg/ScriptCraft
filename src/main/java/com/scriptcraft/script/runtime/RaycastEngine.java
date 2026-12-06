package com.scriptcraft.script.runtime;

import com.scriptcraft.entity.ScriptFakeNpcEntity;
import com.scriptcraft.entity.ScriptGeoEntity;
import com.scriptcraft.registry.Bindings;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Универсальный 3D Raycast (хитскан из любой точки под любым вектором) с определением:
 * - точных мировых координат попадания (%ray_x%, %ray_y%, %ray_z%),
 * - нормали/грани блока (%ray_face%, %ray_block%),
 * - пробиваемых блоков (pass_through "glass,tall_grass"),
 * - сущности (%ray_entity%, %ray_entity_uuid%) и анатомической зоны/кости (%ray_bone%: head, body, left_arm, right_arm, legs).
 */
public final class RaycastEngine {
    public record Result(
            String hitType,
            ServerLevel level,
            Vec3 hitPos,
            double distance,
            String blockId,
            String face,
            @Nullable Entity hitEntity,
            String entityId,
            String entityUuid,
            String bone
    ) {
    }

    private RaycastEngine() {
    }

    public static Result perform(
            ServerLevel level,
            Vec3 origin,
            Vec3 rawDir,
            double maxDistance,
            @Nullable Entity ignoredShooter,
            boolean ignoreBlocks,
            boolean ignoreEntities,
            boolean includeFluids,
            Set<String> passThroughBlocks
    ) {
        Vec3 dir = rawDir.lengthSqr() < 1.0E-7D ? new Vec3(0, 0, 1) : rawDir.normalize();
        double distLimit = Math.max(0.1D, Math.min(512.0D, maxDistance));
        Vec3 maxEnd = origin.add(dir.scale(distLimit));

        Vec3 bestEnd = maxEnd;
        double bestDist = distLimit;
        String hitType = "none";
        String blockId = "minecraft:air";
        String faceName = "none";

        // 1. Трассировка блоков (с поддержкой пробития указанных блоков вроде стекла/травы/решёток)
        if (!ignoreBlocks && ignoredShooter != null) {
            Vec3 cursor = origin;
            for (int step = 0; step < 12; step++) {
                BlockHitResult bhr = level.clip(new ClipContext(
                        cursor, maxEnd,
                        ClipContext.Block.COLLIDER,
                        includeFluids ? ClipContext.Fluid.ANY : ClipContext.Fluid.NONE,
                        ignoredShooter));
                if (bhr.getType() == HitResult.Type.MISS) {
                    break;
                }
                BlockPos pos = bhr.getBlockPos();
                BlockState state = level.getBlockState(pos);
                String bid = Bindings.Snapshot.logicalBlockId(state.getBlock());
                if (matchesPassThrough(bid, passThroughBlocks)) {
                    Vec3 nudged = bhr.getLocation().add(dir.scale(0.08D));
                    if (nudged.distanceToSqr(origin) >= distLimit * distLimit) {
                        break;
                    }
                    cursor = nudged;
                    continue;
                }
                bestEnd = bhr.getLocation();
                bestDist = origin.distanceTo(bestEnd);
                hitType = "block";
                blockId = bid;
                Direction d = bhr.getDirection();
                faceName = d == null ? "up" : d.getName().toLowerCase(Locale.ROOT);
                break;
            }
        } else if (!ignoreBlocks) {
            // Без сущности-источника идём точным шаговым воксельным лучом
            int steps = Math.max(4, (int) Math.ceil(distLimit * 5.0D));
            Vec3 prev = origin;
            for (int i = 1; i <= steps; i++) {
                Vec3 cur = origin.add(dir.scale(distLimit * i / steps));
                BlockPos bp = BlockPos.containing(cur);
                BlockState st = level.getBlockState(bp);
                if (!st.isAir() && (includeFluids || !st.getCollisionShape(level, bp).isEmpty())) {
                    String bid = Bindings.Snapshot.logicalBlockId(st.getBlock());
                    if (!matchesPassThrough(bid, passThroughBlocks)) {
                        bestEnd = cur;
                        bestDist = origin.distanceTo(cur);
                        hitType = "block";
                        blockId = bid;
                        Vec3 delta = cur.subtract(prev);
                        Direction dirFace = Direction.getNearest(delta.x, delta.y, delta.z).getOpposite();
                        faceName = dirFace.getName().toLowerCase(Locale.ROOT);
                        break;
                    }
                }
                prev = cur;
            }
        }

        // 2. Трассировка сущностей + определение зоны попадания (head / body / left_arm / right_arm / legs)
        Entity hitEntity = null;
        String entityId = "<none>";
        String entityUuid = "";
        String bone = "none";

        if (!ignoreEntities) {
            AABB searchBox = new AABB(origin, bestEnd).inflate(1.25D);
            List<Entity> candidates = level.getEntities(ignoredShooter, searchBox, e ->
                    e.isAlive() && !e.isSpectator() && !e.getTags().contains(VehicleManager.SEAT_TAG)
                            && (e.isPickable() || e instanceof Player || e instanceof ScriptGeoEntity || e instanceof ScriptFakeNpcEntity));
            for (Entity cand : candidates) {
                if (ignoredShooter != null && cand.getRootVehicle() == ignoredShooter.getRootVehicle() && cand == ignoredShooter.getVehicle()) {
                    continue;
                }
                AABB ebb = cand.getBoundingBox().inflate(Math.max(0.08D, cand.getPickRadius()));
                if (ebb.contains(origin)) {
                    bestDist = 0.0D;
                    bestEnd = origin;
                    hitEntity = cand;
                    break;
                }
                Optional<Vec3> clip = ebb.clip(origin, bestEnd);
                if (clip.isPresent()) {
                    double d = origin.distanceTo(clip.get());
                    if (d < bestDist) {
                        bestDist = d;
                        bestEnd = clip.get();
                        hitEntity = cand;
                    }
                }
            }
            if (hitEntity != null) {
                hitType = "entity";
                blockId = "minecraft:air";
                faceName = "none";
                entityUuid = hitEntity.getStringUUID();
                entityId = logicalEntityName(hitEntity);
                bone = detectHitBone(hitEntity, bestEnd);
            }
        }

        return new Result(hitType, level, bestEnd, bestDist, blockId, faceName, hitEntity, entityId, entityUuid, bone);
    }

    public static void applyToContext(ExecutionContext ctx, Result r) {
        ctx.setPlaceholder("ray_hit", r.hitType());
        ctx.setPlaceholder("ray_x", formatCoord(r.hitPos().x));
        ctx.setPlaceholder("ray_y", formatCoord(r.hitPos().y));
        ctx.setPlaceholder("ray_z", formatCoord(r.hitPos().z));
        ctx.setPlaceholder("ray_distance", formatCoord(r.distance()));
        ctx.setPlaceholder("ray_block", r.blockId());
        ctx.setPlaceholder("ray_face", r.face());
        ctx.setPlaceholder("ray_entity", r.entityId());
        ctx.setPlaceholder("ray_entity_uuid", r.entityUuid());
        ctx.setPlaceholder("ray_bone", r.bone());
    }

    private static String detectHitBone(Entity e, Vec3 hitPos) {
        AABB bb = e.getBoundingBox();
        double h = Math.max(0.1D, bb.getYsize());
        double relY = (hitPos.y - bb.minY) / h;
        if (relY >= 0.75D) {
            return "head";
        }
        if (relY <= 0.36D) {
            return "legs";
        }
        float yawRad = e.getYRot() * Mth.DEG_TO_RAD;
        double rightX = -Math.cos(yawRad);
        double rightZ = -Math.sin(yawRad);
        double dx = hitPos.x - e.getX();
        double dz = hitPos.z - e.getZ();
        double sideProj = dx * rightX + dz * rightZ;
        double halfW = Math.max(0.15D, bb.getXsize() * 0.5D);
        if (sideProj > halfW * 0.52D) {
            return "right_arm";
        }
        if (sideProj < -halfW * 0.52D) {
            return "left_arm";
        }
        return "body";
    }

    private static String logicalEntityName(Entity e) {
        if (e instanceof Player p) {
            return p.getGameProfile().getName();
        }
        if (e instanceof ScriptGeoEntity geo && !geo.getDefId().isEmpty()) {
            return geo.getDefId();
        }
        if (e instanceof ScriptFakeNpcEntity npc && !npc.getNpcId().isEmpty()) {
            return npc.getNpcId();
        }
        ResourceLocation key = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
        return key == null ? e.getName().getString() : key.toString();
    }

    private static boolean matchesPassThrough(String blockId, Set<String> passSet) {
        if (passSet == null || passSet.isEmpty()) {
            return false;
        }
        String low = blockId.toLowerCase(Locale.ROOT);
        int col = low.indexOf(':');
        String shortName = col >= 0 ? low.substring(col + 1) : low;
        for (String want : passSet) {
            if (want.equals("*") || want.equals(low) || want.equals(shortName)) {
                return true;
            }
            if ("glass".equals(want) && shortName.contains("glass")) {
                return true;
            }
        }
        return false;
    }

    private static String formatCoord(double v) {
        return String.format(Locale.ROOT, "%.3f", v);
    }
}
