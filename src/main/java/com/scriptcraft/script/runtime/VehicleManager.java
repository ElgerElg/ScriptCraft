package com.scriptcraft.script.runtime;

import com.scriptcraft.entity.ScriptFakeNpcEntity;
import com.scriptcraft.entity.ScriptGeoEntity;
import com.scriptcraft.script.ScriptLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Посадка игроков/сущностей на любые сущности и блоки (стулья, кресла, турели, 3D-машины)
 * + перехват нажатий WASD/Space в транспорте (on steer) и физика вождения (drive vehicle).
 */
public final class VehicleManager {
    public static final String SEAT_TAG = "sc_seat_carrier";

    public record SteerState(float forward, float sideways, boolean jumping, int updatedTick) {
    }

    private record PendingDrive(double curSpeed, double maxSpeed, float sideways, double turnSpeedDeg, float stepHeight, int serverTick) {
    }

    private static final Map<UUID, SteerState> STEER_INPUTS = new ConcurrentHashMap<>();
    private static final Map<UUID, Double> VEHICLE_SPEED = new ConcurrentHashMap<>();
    private static final Map<UUID, PendingDrive> PENDING_DRIVES = new ConcurrentHashMap<>();

    private VehicleManager() {
    }

    private static void syncPassengers(@Nullable Entity vehicle, @Nullable Entity extraNotify) {
        if (vehicle == null || !(vehicle.level() instanceof ServerLevel sl)) {
            return;
        }
        var pkt = new net.minecraft.network.protocol.game.ClientboundSetPassengersPacket(vehicle);
        sl.getChunkSource().broadcast(vehicle, pkt);
        if (vehicle instanceof ServerPlayer vehPlayer) {
            vehPlayer.connection.send(pkt);
        }
        if (extraNotify instanceof ServerPlayer extraPlayer && extraPlayer != vehicle) {
            extraPlayer.connection.send(pkt);
        }
        for (Entity p : vehicle.getPassengers()) {
            if (p instanceof ServerPlayer sp && sp != vehicle && sp != extraNotify) {
                sp.connection.send(pkt);
            }
        }
    }

    public static void mountEntity(Entity rider, Entity vehicle, @Nullable Float customOffsetY) {
        if (rider == null || vehicle == null || rider == vehicle) {
            return;
        }
        if (rider.isPassenger()) {
            Entity prev = rider.getVehicle();
            rider.stopRiding();
            syncPassengers(prev, rider);
        }
        if (vehicle instanceof ScriptGeoEntity geo && customOffsetY != null) {
            geo.setMountOffsetY(customOffsetY);
        }
        if (rider.startRiding(vehicle, true)) {
            syncPassengers(vehicle, rider);
        }
    }

    public static void sitOnBlock(ServerLevel level, Entity rider, BlockPos pos, double yOffset) {
        if (level == null || rider == null || pos == null) {
            return;
        }
        if (rider.isPassenger()) {
            Entity prev = rider.getVehicle();
            rider.stopRiding();
            syncPassengers(prev, rider);
        }
        ArmorStand seat = new ArmorStand(EntityType.ARMOR_STAND, level);
        seat.setPos(pos.getX() + 0.5D, pos.getY() + yOffset, pos.getZ() + 0.5D);
        seat.setYRot(rider.getYRot());
        seat.setInvisible(true);
        seat.setInvulnerable(true);
        seat.setNoGravity(true);
        seat.setSilent(true);
        net.minecraft.nbt.CompoundTag markerTag = new net.minecraft.nbt.CompoundTag();
        seat.addAdditionalSaveData(markerTag);
        markerTag.putBoolean("Marker", true);
        seat.readAdditionalSaveData(markerTag);
        seat.addTag(SEAT_TAG);
        level.addFreshEntity(seat);
        if (rider.startRiding(seat, true)) {
            syncPassengers(seat, rider);
        }
    }

    public static void dismount(Entity rider) {
        if (rider == null) {
            return;
        }
        Entity veh = rider.getVehicle();
        rider.stopRiding();
        syncPassengers(veh, rider);
        if (veh != null && veh.getTags().contains(SEAT_TAG) && veh.getPassengers().isEmpty()) {
            veh.discard();
        }
    }

    public static void ejectPassengers(Entity vehicle) {
        if (vehicle == null) {
            return;
        }
        List<Entity> prevPassengers = new ArrayList<>(vehicle.getPassengers());
        vehicle.ejectPassengers();
        syncPassengers(vehicle, null);
        for (Entity p : prevPassengers) {
            if (p instanceof ServerPlayer sp && sp != vehicle) {
                sp.connection.send(new net.minecraft.network.protocol.game.ClientboundSetPassengersPacket(vehicle));
            }
        }
        if (vehicle.getTags().contains(SEAT_TAG)) {
            vehicle.discard();
        }
    }

    public static void handleSteerPacket(ServerPlayer player, float forward, float sideways, boolean jumping) {
        if (player == null || player.getServer() == null) {
            return;
        }
        Entity veh = player.getVehicle();
        if (veh == null) {
            STEER_INPUTS.remove(player.getUUID());
            return;
        }
        float fwd = Mth.clamp(forward, -1.0f, 1.0f);
        float side = Mth.clamp(sideways, -1.0f, 1.0f);
        STEER_INPUTS.put(player.getUUID(), new SteerState(fwd, side, jumping, player.getServer().getTickCount()));

        String vehId = logicalVehicleId(veh);
        ScriptLoader.fireEvent(ScriptEvent.STEER, player, Map.of(
                "forward", String.format(java.util.Locale.ROOT, "%.2f", fwd),
                "sideways", String.format(java.util.Locale.ROOT, "%.2f", side),
                "jump", Boolean.toString(jumping),
                "vehicle", vehId,
                "vehicle_uuid", veh.getStringUUID()
        ));
    }

    @Nullable
    public static SteerState getSteer(ServerPlayer player) {
        return player == null ? null : STEER_INPUTS.get(player.getUUID());
    }

    /**
     * Аркадно-физическое вождение сухопутного транспорта (машины, багги, танки, мехи):
     * плавный разгон/торможение/задний ход, поворот руля пропорционально ходу, заезд на ступени/плиты (stepHeight) и гравитация.
     */
    public static void driveVehicle(ServerPlayer driver, double maxSpeed, double turnSpeedDeg, float stepHeight) {
        if (driver == null) {
            return;
        }
        Entity veh = driver.getVehicle();
        if (veh == null || veh.getTags().contains(SEAT_TAG)) {
            return;
        }
        SteerState st = STEER_INPUTS.getOrDefault(driver.getUUID(), new SteerState(0f, 0f, false, 0));
        UUID vid = veh.getUUID();
        double curSpeed = VEHICLE_SPEED.getOrDefault(vid, 0.0D);

        double targetSpeed = 0.0D;
        if (st.forward() > 0.05f) {
            targetSpeed = maxSpeed * st.forward();
        } else if (st.forward() < -0.05f) {
            targetSpeed = maxSpeed * 0.55D * st.forward();
        }

        // Ручной тормоз на Пробел или плавная инерция разгона
        double accel = (Math.abs(targetSpeed) > Math.abs(curSpeed)) ? 0.16D : 0.24D;
        if (st.jumping() && Math.abs(st.forward()) < 0.05f) {
            curSpeed *= 0.65D;
        } else {
            curSpeed = Mth.lerp(accel, curSpeed, targetSpeed);
        }
        if (Math.abs(curSpeed) < 0.006D) {
            curSpeed = 0.0D;
        }
        VEHICLE_SPEED.put(vid, curSpeed);

        int nowTick = driver.getServer() != null ? driver.getServer().getTickCount() : 0;
        PendingDrive pd = new PendingDrive(curSpeed, maxSpeed, st.sideways(), turnSpeedDeg, stepHeight, nowTick);

        if (veh instanceof ScriptGeoEntity) {
            // Для 3D Geo-сущностей применяем шаг движения строго внутри ScriptGeoEntity.travel() (после setOldPosAndRot),
            // чтобы интерполяция yRotO/xo и анимация колёс работали идеально без двойного перемещения за тик.
            PENDING_DRIVES.put(vid, pd);
        } else {
            executeDriveStep(veh, pd);
        }
    }

    /** Вызывается из {@link ScriptGeoEntity#travel(Vec3)} на сервере ровно один раз за тик сущности. */
    public static boolean applyPendingDrive(ScriptGeoEntity veh) {
        if (veh == null) {
            return false;
        }
        PendingDrive pd = PENDING_DRIVES.remove(veh.getUUID());
        if (pd == null) {
            return false;
        }
        int nowTick = veh.getServer() != null ? veh.getServer().getTickCount() : pd.serverTick();
        if (nowTick - pd.serverTick() > 2) {
            VEHICLE_SPEED.remove(veh.getUUID());
            return false;
        }
        executeDriveStep(veh, pd);
        return true;
    }

    private static void executeDriveStep(Entity veh, PendingDrive pd) {
        double curSpeed = pd.curSpeed();
        float yaw = veh.getYRot();
        if (Math.abs(pd.sideways()) > 0.05f) {
            float dirSign = curSpeed < -0.02D ? -1.0f : 1.0f;
            float speedFactor = Math.abs(curSpeed) > 0.02D
                    ? (float) Mth.clamp(Math.abs(curSpeed) / Math.max(0.08D, pd.maxSpeed() * 0.35D), 0.55D, 1.0D)
                    : 0.65f;
            yaw -= pd.sideways() * (float) pd.turnSpeedDeg() * dirSign * speedFactor;
            yaw = Mth.wrapDegrees(yaw);
            veh.setYRot(yaw);
            veh.setYHeadRot(yaw);
            if (veh instanceof net.minecraft.world.entity.LivingEntity le) {
                le.yBodyRot = yaw;
            }
        }

        veh.setMaxUpStep(Math.max(0.6f, Math.min(3.0f, pd.stepHeight())));
        float rad = yaw * Mth.DEG_TO_RAD;
        double vx = -Mth.sin(rad) * curSpeed;
        double vz = Mth.cos(rad) * curSpeed;
        double vy = veh.isNoGravity() ? 0.0D : Math.max(-1.2D, veh.getDeltaMovement().y - 0.08D);
        if (veh.onGround() && vy < 0.0D) {
            vy = -0.04D;
        }

        veh.setDeltaMovement(vx, vy, vz);
        veh.move(MoverType.SELF, veh.getDeltaMovement());
        veh.hasImpulse = true;
        veh.hurtMarked = true;
    }

    public static double currentVehicleSpeed(Entity veh) {
        return veh == null ? 0.0D : Math.abs(VEHICLE_SPEED.getOrDefault(veh.getUUID(), 0.0D));
    }

    public static String logicalVehicleId(@Nullable Entity veh) {
        if (veh == null) return "<none>";
        if (veh.getTags().contains(SEAT_TAG)) return "block_seat";
        if (veh instanceof ScriptGeoEntity geo && !geo.getDefId().isEmpty()) return geo.getDefId();
        if (veh instanceof ScriptFakeNpcEntity npc && !npc.getNpcId().isEmpty()) return npc.getNpcId();
        ResourceLocation rl = ForgeRegistries.ENTITY_TYPES.getKey(veh.getType());
        return rl == null ? veh.getName().getString() : rl.toString();
    }

    /** Ежесекундная очистка пустых носителей сидений на блоках. */
    public static void tickCleanup(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0) {
            return;
        }
        for (ServerLevel level : server.getAllLevels()) {
            List<Entity> emptySeats = new ArrayList<>();
            for (Entity e : level.getAllEntities()) {
                if (e != null && e.getTags().contains(SEAT_TAG)) {
                    if (e.getPassengers().isEmpty() || level.getBlockState(e.blockPosition()).isAir()) {
                        emptySeats.add(e);
                    }
                }
            }
            for (Entity seat : emptySeats) {
                seat.discard();
            }
        }
    }

    public static void onQuit(ServerPlayer player) {
        if (player != null) {
            STEER_INPUTS.remove(player.getUUID());
            Entity veh = player.getVehicle();
            if (veh != null && veh.getTags().contains(SEAT_TAG)) {
                player.stopRiding();
                veh.discard();
            }
        }
    }

    public static void onServerStopped() {
        STEER_INPUTS.clear();
        VEHICLE_SPEED.clear();
        PENDING_DRIVES.clear();
    }
}
