package com.scriptcraft.script.runtime;

import com.scriptcraft.entity.ScriptFakeNpcEntity;
import com.scriptcraft.entity.ScriptGeoEntity;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.parser.EntityDefinition;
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
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Посадка игроков/сущностей на любые сущности и блоки (стулья, кресла, турели, 3D-машины)
 * + перехват нажатий WASD/Space в транспорте (on steer) и физика вождения (drive vehicle).
 */
public final class VehicleManager {
    public static final String SEAT_TAG = "sc_seat_carrier";
    public static final String SEAT_LOCKED_TAG = "sc_seat_locked";
    /** Невидимое CustomName носителя-сиденья — синхронизируется с клиентами для плавной интерполяции поворота. */
    public static final String SEAT_NAME_FREE = "sc_seat";
    public static final String SEAT_NAME_LOCKED = "sc_seat_lock";

    public record SteerState(float forward, float sideways, boolean jumping, int updatedTick) {
    }

    private record PendingDrive(double curSpeed, double maxSpeed, float sideways, double turnSpeedDeg, float stepHeight, int serverTick) {
    }

    private static final Map<UUID, SteerState> STEER_INPUTS = new ConcurrentHashMap<>();
    private static final Map<UUID, Double> VEHICLE_SPEED = new ConcurrentHashMap<>();
    private static final Map<UUID, PendingDrive> PENDING_DRIVES = new ConcurrentHashMap<>();
    private static final Queue<Entity> PENDING_SEAT_DISCARD = new ConcurrentLinkedQueue<>();
    private static final Map<UUID, ArmorStand> ACTIVE_SEATS = new ConcurrentHashMap<>();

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
        mountEntityInSeat(rider, vehicle, null, customOffsetY);
    }

    /** Посадка в конкретное место транспорта (по имени {@code driver/passenger/...} или индексу {@code 0, 1, 2}). */
    public static boolean mountEntityInSeat(Entity rider, Entity vehicle, @Nullable String seatSpec, @Nullable Float customOffsetY) {
        if (rider == null || vehicle == null || rider == vehicle) {
            return false;
        }
        if (vehicle instanceof ScriptGeoEntity geo) {
            int idx = geo.resolveSeatIndex(seatSpec);
            if (idx < 0) return false;
            if (geo.isSeatOccupied(idx) && (seatSpec != null && !seatSpec.isBlank())) {
                return false;
            }
            if (rider.isPassenger()) {
                Entity prev = rider.getVehicle();
                rider.stopRiding();
                syncPassengers(prev, rider);
            }
            if (customOffsetY != null) geo.setMountOffsetY(customOffsetY);
            geo.assignRiderSeat(rider.getUUID(), idx);
            if (rider.startRiding(vehicle, true)) {
                syncPassengers(vehicle, rider);
                return true;
            } else {
                geo.removeRiderSeat(rider.getUUID());
                return false;
            }
        }
        if (rider.isPassenger()) {
            Entity prev = rider.getVehicle();
            rider.stopRiding();
            syncPassengers(prev, rider);
        }
        if (rider.startRiding(vehicle, true)) {
            syncPassengers(vehicle, rider);
            return true;
        }
        return false;
    }

    /** Назначить игрока водителем (пересадит на водительское место, высадив прежнего водителя на пассажирское при наличии). */
    public static boolean setDriver(Entity vehicle, Entity newDriver) {
        if (!(vehicle instanceof ScriptGeoEntity geo) || newDriver == null) return false;
        int driverIdx = geo.resolveSeatIndex("driver");
        if (driverIdx < 0) driverIdx = 0;
        Entity oldDriver = geo.getDriverEntity();
        if (oldDriver != null && oldDriver != newDriver) {
            int freePass = geo.resolveSeatIndex("passenger");
            if (freePass >= 0 && freePass != driverIdx) {
                geo.assignRiderSeat(oldDriver.getUUID(), freePass);
            } else {
                oldDriver.stopRiding();
            }
        }
        geo.assignRiderSeat(newDriver.getUUID(), driverIdx);
        if (newDriver.getVehicle() != vehicle) {
            if (newDriver.isPassenger()) newDriver.stopRiding();
            newDriver.startRiding(vehicle, true);
        }
        syncPassengers(vehicle, newDriver);
        return true;
    }

    public static void dismountSeat(Entity vehicle, String seatSpec) {
        if (!(vehicle instanceof ScriptGeoEntity geo)) return;
        int idx = geo.resolveSeatIndex(seatSpec);
        if (idx < 0) return;
        for (Entity p : new ArrayList<>(vehicle.getPassengers())) {
            if (geo.getRiderSeatIndex(p) == idx) {
                dismount(p);
                return;
            }
        }
    }

    @Nullable
    public static Entity getDriver(@Nullable Entity vehicle) {
        if (vehicle == null) return null;
        if (vehicle instanceof ScriptGeoEntity geo) return geo.getDriverEntity();
        return vehicle.getFirstPassenger();
    }

    public static boolean isDriver(@Nullable Entity rider, @Nullable Entity vehicle) {
        if (rider == null || !rider.isPassenger()) return false;
        Entity veh = rider.getVehicle();
        if (veh == null || (vehicle != null && veh != vehicle)) return false;
        if (veh instanceof ScriptGeoEntity geo) return geo.canRiderSteer(rider);
        return veh.getFirstPassenger() == rider;
    }

    public static boolean isPassengerOnly(@Nullable Entity rider, @Nullable Entity vehicle) {
        if (rider == null || !rider.isPassenger()) return false;
        Entity veh = rider.getVehicle();
        if (veh == null || veh.getTags().contains(SEAT_TAG)) return false;
        if (vehicle != null && veh != vehicle) return false;
        return !isDriver(rider, veh);
    }

    public static int seatCount(@Nullable Entity vehicle) {
        if (vehicle == null) return 0;
        return vehicle instanceof ScriptGeoEntity geo ? geo.getSeatCapacity() : 1;
    }

    public static int freeSeatCount(@Nullable Entity vehicle) {
        if (vehicle == null) return 0;
        return Math.max(0, seatCount(vehicle) - vehicle.getPassengers().size());
    }

    public static String seatNameOf(@Nullable Entity rider) {
        if (rider == null || !rider.isPassenger()) return "<none>";
        Entity veh = rider.getVehicle();
        if (veh instanceof ScriptGeoEntity geo) return geo.getRiderSeatName(rider);
        return veh != null && veh.getFirstPassenger() == rider ? "driver" : "passenger";
    }

    /** Отложенное безопасное удаление пустого сиденья (избегает рекурсии EntityMountEvent -> discard -> ejectPassengers). */
    public static void scheduleSeatDiscard(@Nullable Entity seat) {
        if (seat != null && !seat.isRemoved() && seat.getTags().contains(SEAT_TAG)) {
            ACTIVE_SEATS.remove(seat.getUUID());
            PENDING_SEAT_DISCARD.add(seat);
        }
    }

    public static void sitOnBlock(ServerLevel level, Entity rider, BlockPos pos, double yOffset) {
        sitOnBlock(level, rider, pos, yOffset, null, null, false);
    }

    public static void sitOnBlock(ServerLevel level, Entity rider, BlockPos pos, double yOffset,
                                  @Nullable Float targetYaw, @Nullable Float targetPitch, boolean lockRotation) {
        if (level == null || rider == null || pos == null) {
            return;
        }
        if (rider.isPassenger()) {
            Entity prev = rider.getVehicle();
            rider.stopRiding();
            syncPassengers(prev, rider);
            if (prev != null && prev.getTags().contains(SEAT_TAG)) {
                scheduleSeatDiscard(prev);
            }
        }
        float seatYaw = targetYaw != null ? Mth.wrapDegrees(targetYaw) : Mth.wrapDegrees(rider.getYRot());
        float riderPitch = targetPitch != null ? Mth.clamp(targetPitch, -90.0f, 90.0f) : rider.getXRot();

        ArmorStand seat = new ArmorStand(EntityType.ARMOR_STAND, level);
        seat.setPos(pos.getX() + 0.5D, pos.getY() + yOffset, pos.getZ() + 0.5D);
        seat.setYRot(seatYaw);
        seat.yRotO = seatYaw;
        seat.setYHeadRot(seatYaw);
        seat.yHeadRotO = seatYaw;
        seat.yBodyRot = seatYaw;
        seat.yBodyRotO = seatYaw;
        seat.setInvisible(true);
        seat.setInvulnerable(true);
        seat.setNoGravity(true);
        seat.setSilent(true);
        seat.setCustomName(net.minecraft.network.chat.Component.literal(lockRotation ? SEAT_NAME_LOCKED : SEAT_NAME_FREE));
        seat.setCustomNameVisible(false);
        net.minecraft.nbt.CompoundTag markerTag = new net.minecraft.nbt.CompoundTag();
        seat.addAdditionalSaveData(markerTag);
        markerTag.putBoolean("Marker", true);
        seat.readAdditionalSaveData(markerTag);
        seat.addTag(SEAT_TAG);
        if (lockRotation) {
            seat.addTag(SEAT_LOCKED_TAG);
        }
        level.addFreshEntity(seat);

        // Поворачиваем игрока/сущность при посадке, если задан facing/yaw/pitch
        if (targetYaw != null || targetPitch != null) {
            rider.setYRot(seatYaw);
            rider.yRotO = seatYaw;
            rider.setXRot(riderPitch);
            rider.xRotO = riderPitch;
            rider.setYHeadRot(seatYaw);
            if (rider instanceof net.minecraft.world.entity.LivingEntity le) {
                le.yHeadRotO = seatYaw;
                le.yBodyRot = seatYaw;
                le.yBodyRotO = seatYaw;
            }
            if (rider instanceof ServerPlayer sp) {
                sp.connection.teleport(
                        sp.getX(), sp.getY(), sp.getZ(),
                        seatYaw, riderPitch,
                        java.util.EnumSet.of(
                                net.minecraft.world.entity.RelativeMovement.X,
                                net.minecraft.world.entity.RelativeMovement.Y,
                                net.minecraft.world.entity.RelativeMovement.Z
                        ));
            }
        }

        if (rider.startRiding(seat, true)) {
            ACTIVE_SEATS.put(seat.getUUID(), seat);
            syncPassengers(seat, rider);
        } else {
            seat.discard();
        }
    }

    public static void dismount(Entity rider) {
        if (rider == null) {
            return;
        }
        Entity veh = rider.getVehicle();
        rider.stopRiding();
        syncPassengers(veh, rider);
        if (veh != null && !veh.isRemoved() && veh.getTags().contains(SEAT_TAG)) {
            scheduleSeatDiscard(veh);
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
        boolean isDriverSeat = !(veh instanceof ScriptGeoEntity geo) || geo.canRiderSteer(player);
        String seatNm = veh instanceof ScriptGeoEntity geo ? geo.getRiderSeatName(player) : "driver";
        var steerCtx = ScriptLoader.fireEvent(ScriptEvent.STEER, player, Map.of(
                "forward", String.format(java.util.Locale.ROOT, "%.2f", fwd),
                "sideways", String.format(java.util.Locale.ROOT, "%.2f", side),
                "jump", Boolean.toString(jumping),
                "vehicle", vehId,
                "vehicle_uuid", veh.getStringUUID(),
                "seat", seatNm,
                "is_driver", Boolean.toString(isDriverSeat)
        ));
        // Встроенное авто-вождение для define entity с ai: vehicle (если скрипт не отменил событие и не вызвал drive vehicle вручную)
        if (!steerCtx.isCancelled()
                && !PENDING_DRIVES.containsKey(veh.getUUID())
                && veh instanceof ScriptGeoEntity geo
                && EntityDefinition.AI_VEHICLE.equals(geo.getAiMode())
                && geo.canRiderSteer(player)) {
            driveVehicle(player, 0.0, 0.0, 0.0f);
        }
    }

    /** Плавное затухание скорости по инерции, если в текущем тике нет ввода от водителя. */
    public static double decayIdleSpeed(ScriptGeoEntity veh) {
        if (veh == null) return 0.0D;
        UUID vid = veh.getUUID();
        Double cur = VEHICLE_SPEED.get(vid);
        if (cur == null || Math.abs(cur) < 0.008D) {
            if (cur != null) VEHICLE_SPEED.remove(vid);
            return 0.0D;
        }
        double brake = Mth.clamp(veh.getVehicleBraking(), 0.05D, 0.85D);
        double next = cur * (1.0D - brake * 0.45D);
        if (Math.abs(next) < 0.008D) {
            VEHICLE_SPEED.remove(vid);
            return 0.0D;
        }
        VEHICLE_SPEED.put(vid, next);
        return next;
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
        // Только водительское место (can_steer: true) управляет транспортом!
        if (veh instanceof ScriptGeoEntity geo && !geo.canRiderSteer(driver)) {
            return;
        }
        SteerState st = STEER_INPUTS.getOrDefault(driver.getUUID(), new SteerState(0f, 0f, false, 0));
        UUID vid = veh.getUUID();
        double curSpeed = VEHICLE_SPEED.getOrDefault(vid, 0.0D);

        double effMax = maxSpeed;
        double effRev = maxSpeed * 0.55D;
        double effAccel = 0.16D;
        double effBrake = 0.28D;
        double effTurn = turnSpeedDeg;
        float effStep = stepHeight;
        String vehType = EntityDefinition.VEHICLE_CAR;
        boolean waterFloat = false;
        if (veh instanceof ScriptGeoEntity geo) {
            if (effMax <= 0.0) effMax = geo.getVehicleMaxSpeed();
            effRev = geo.getVehicleReverseSpeed();
            effAccel = geo.getVehicleAcceleration();
            effBrake = geo.getVehicleBraking();
            if (effTurn <= 0.0) effTurn = geo.getVehicleTurnSpeed();
            if (effStep <= 0.0f) effStep = geo.getVehicleStepHeight();
            vehType = geo.getVehicleType();
            waterFloat = geo.isWaterFloat();
        }

        double targetSpeed = 0.0D;
        if (st.forward() > 0.05f) {
            targetSpeed = effMax * st.forward();
        } else if (st.forward() < -0.05f) {
            targetSpeed = effRev * st.forward();
        }

        // Лодка на суше заметно медленнее
        if (EntityDefinition.VEHICLE_BOAT.equals(vehType) && !veh.isInWater()) {
            targetSpeed *= 0.28D;
        }

        double rate = (Math.abs(targetSpeed) > Math.abs(curSpeed)) ? effAccel : effBrake;
        if (EntityDefinition.VEHICLE_CAR.equals(vehType) && st.jumping() && Math.abs(st.forward()) < 0.05f) {
            curSpeed *= (1.0D - Math.min(0.85D, effBrake * 1.4D));
        } else {
            curSpeed = Mth.lerp(rate, curSpeed, targetSpeed);
        }
        if (Math.abs(curSpeed) < 0.006D) {
            curSpeed = 0.0D;
        }
        VEHICLE_SPEED.put(vid, curSpeed);

        int nowTick = driver.getServer() != null ? driver.getServer().getTickCount() : 0;
        PendingDrive pd = new PendingDrive(curSpeed, effMax, st.sideways(), effTurn, effStep, nowTick);

        if (veh instanceof ScriptGeoEntity) {
            PENDING_DRIVES.put(vid, pd);
        } else {
            executeDriveStep(veh, pd, vehType, waterFloat, st.jumping(), driver.isShiftKeyDown());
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
        Entity drv = veh.getDriverEntity();
        SteerState st = drv instanceof ServerPlayer sp ? STEER_INPUTS.get(sp.getUUID()) : null;
        executeDriveStep(veh, pd, veh.getVehicleType(), veh.isWaterFloat(),
                st != null && st.jumping(), drv != null && drv.isShiftKeyDown());
        return true;
    }

    private static void executeDriveStep(Entity veh, PendingDrive pd, String vehType, boolean waterFloat,
                                         boolean jumpHeld, boolean downHeld) {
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
        double vy;
        if (EntityDefinition.VEHICLE_AIRCRAFT.equals(vehType) || EntityDefinition.VEHICLE_HOVER.equals(vehType)) {
            if (jumpHeld) vy = 0.28D;
            else if (downHeld) vy = -0.22D;
            else vy = EntityDefinition.VEHICLE_HOVER.equals(vehType) ? 0.0D : (Math.abs(curSpeed) > 0.05 ? 0.0D : -0.04D);
        } else if (waterFloat && veh.isInWater()) {
            vy = Math.min(0.18D, veh.getDeltaMovement().y + 0.065D);
        } else {
            vy = veh.isNoGravity() ? 0.0D : Math.max(-1.2D, veh.getDeltaMovement().y - 0.08D);
            if (veh.onGround() && vy < 0.0D) {
                vy = -0.04D;
            }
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

    /**
     * Тик сидений:
     * 1) каждый тик удаляет запланированные пустые сиденья (без рекурсии EntityMountEvent);
     * 2) плавно поворачивает свободное сиденье вслед за головой пассажира, чтобы тело игрока не дёргалось;
     * 3) раз в секунду чистит осиротевшие сиденья / сиденья над воздухом.
     */
    public static void tickCleanup(MinecraftServer server) {
        Entity pending;
        while ((pending = PENDING_SEAT_DISCARD.poll()) != null) {
            if (!pending.isRemoved() && pending.getPassengers().isEmpty()) {
                pending.discard();
            }
        }
        // Плавное следование тела сиденья за головой игрока (устраняет резкие скачки yBodyRot в ванильном MC)
        if (!ACTIVE_SEATS.isEmpty()) {
            ACTIVE_SEATS.entrySet().removeIf(entry -> {
                ArmorStand seat = entry.getValue();
                if (seat == null || seat.isRemoved() || seat.getPassengers().isEmpty()) {
                    if (seat != null && !seat.isRemoved() && seat.getPassengers().isEmpty()) {
                        seat.discard();
                    }
                    return true;
                }
                if (!seat.getTags().contains(SEAT_LOCKED_TAG)) {
                    Entity passenger = seat.getFirstPassenger();
                    if (passenger != null) {
                        float headYaw = Mth.wrapDegrees(passenger.getYHeadRot());
                        float curYaw = Mth.wrapDegrees(seat.getYRot());
                        float diff = Mth.wrapDegrees(headYaw - curYaw);
                        if (Math.abs(diff) > 22.0f) {
                            float target = Mth.wrapDegrees(headYaw - Math.signum(diff) * 22.0f);
                            float nextYaw = Mth.rotLerp(0.22f, curYaw, target);
                            seat.setYRot(nextYaw);
                            seat.setYHeadRot(nextYaw);
                            seat.yBodyRot = nextYaw;
                        }
                    }
                }
                return false;
            });
        }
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
                ACTIVE_SEATS.remove(seat.getUUID());
                if (!seat.isRemoved()) {
                    if (!seat.getPassengers().isEmpty()) {
                        seat.ejectPassengers();
                    }
                    seat.discard();
                }
            }
        }
    }

    public static void onQuit(ServerPlayer player) {
        if (player != null) {
            STEER_INPUTS.remove(player.getUUID());
            Entity veh = player.getVehicle();
            if (veh != null && veh.getTags().contains(SEAT_TAG)) {
                player.stopRiding();
                scheduleSeatDiscard(veh);
            }
        }
    }

    public static void onServerStopped() {
        STEER_INPUTS.clear();
        VEHICLE_SPEED.clear();
        PENDING_DRIVES.clear();
        PENDING_SEAT_DISCARD.clear();
        ACTIVE_SEATS.clear();
    }
}
