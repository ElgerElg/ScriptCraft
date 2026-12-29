package com.scriptcraft.world;

import com.scriptcraft.entity.ScriptFakeNpcEntity;
import com.scriptcraft.entity.ScriptGeoEntity;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.PatrolSyncPacket;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.parser.AiProfileDefinition;
import com.scriptcraft.script.parser.PatrolDefinition;
import com.scriptcraft.script.runtime.ExecutionContext;
import com.scriptcraft.script.runtime.Permissions;
import com.scriptcraft.script.runtime.ScriptEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Серверный движок патрульного ИИ и конечного автомата состояний ({@code idle / patrol / investigate / chase / attack / flee / return})
 * для фейковых игроков-NPC ({@link ScriptFakeNpcEntity}), 3D Geo-мобов ({@link ScriptGeoEntity})
 * и любых ванильных/модовых {@link Mob}.
 */
public final class AiPatrolManager {

    public enum AiState {
        IDLE("idle"),
        PATROL("patrol"),
        INVESTIGATE("investigate"),
        CHASE("chase"),
        ATTACK("attack"),
        FLEE("flee"),
        RETURN("return");

        public final String key;

        AiState(String key) {
            this.key = key;
        }

        @Nullable
        public static AiState byName(@Nullable String raw) {
            if (raw == null) return null;
            String s = raw.strip().toLowerCase(Locale.ROOT);
            for (AiState st : values()) {
                if (st.key.equals(s)) return st;
            }
            return null;
        }
    }

    private static final class Agent {
        final UUID entityUuid;
        String profileId = "";
        String patrolId = "";
        AiState state = AiState.IDLE;
        int waypointIdx = 0;
        int patrolDir = 1; // +1 forward, -1 backward (for pingpong)
        int waitTicksLeft = 0;
        boolean waitingAtWp = false;
        double homeX, homeY, homeZ;
        boolean hasHome = false;

        @Nullable UUID targetUuid = null;
        double lastKnownX, lastKnownY, lastKnownZ;
        boolean hasLastKnown = false;
        int lostSightTicks = 0;
        int attackCooldown = 0;
        int repathCooldown = 0;
        int scanCooldown = 0;
        int ignoreTargetTicks = 0;
        @Nullable UUID ignoredTargetUuid = null;

        double invX, invY, invZ;
        int invWaitTicks = 0;
        boolean invReached = false;

        String currentPlayingAnim = "";

        Agent(UUID uuid) {
            this.entityUuid = uuid;
        }
    }

    private record DoorCloseTask(String worldKey, BlockPos pos, long closeAtTick) {
    }

    private static final Map<String, PatrolDefinition> PATROLS = new ConcurrentHashMap<>();
    private static final Map<String, AiProfileDefinition> PROFILES = new ConcurrentHashMap<>();
    private static final Map<UUID, Agent> AGENTS = new ConcurrentHashMap<>();
    private static final List<DoorCloseTask> DOOR_TASKS = new ArrayList<>();
    private static int tickSeq = 0;

    private AiPatrolManager() {
    }

    public static void applyDefinitions(@Nullable MinecraftServer server,
                                        List<PatrolDefinition> patrols,
                                        List<AiProfileDefinition> profiles) {
        PATROLS.clear();
        if (patrols != null) {
            for (PatrolDefinition p : patrols) {
                if (p != null && !p.id().isEmpty()) {
                    PATROLS.put(p.id(), p);
                }
            }
        }
        PROFILES.clear();
        if (profiles != null) {
            for (AiProfileDefinition a : profiles) {
                if (a != null && !a.id().isEmpty()) {
                    PROFILES.put(a.id(), a);
                }
            }
        }
        if (server != null) {
            syncPatrolsToAll(server);
        }
    }

    public static void syncPatrolsToAll(MinecraftServer server) {
        if (server == null) return;
        PatrolSyncPacket pkt = new PatrolSyncPacket(new ArrayList<>(PATROLS.values()));
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            ModNetwork.sendTo(p, pkt);
        }
    }

    public static void onLogin(ServerPlayer player) {
        if (player == null) return;
        ModNetwork.sendTo(player, new PatrolSyncPacket(new ArrayList<>(PATROLS.values())));
    }

    public static List<PatrolDefinition> allPatrols() {
        return new ArrayList<>(PATROLS.values());
    }

    @Nullable
    public static PatrolDefinition getPatrol(String id) {
        return id == null ? null : PATROLS.get(id.strip().toLowerCase(Locale.ROOT));
    }

    @Nullable
    public static AiProfileDefinition getProfile(String id) {
        return id == null ? null : PROFILES.get(id.strip().toLowerCase(Locale.ROOT));
    }

    public static void addPatrolPoint(MinecraftServer server, String patrolId, String worldKey,
                                      double x, double y, double z, int waitTicks,
                                      float lookYaw, float lookPitch, boolean hasLook) {
        if (patrolId == null || patrolId.isBlank()) return;
        String key = patrolId.strip().toLowerCase(Locale.ROOT);
        PatrolDefinition existing = PATROLS.get(key);
        List<PatrolDefinition.Waypoint> pts = new ArrayList<>();
        String w = worldKey == null ? "" : worldKey;
        String mode = PatrolDefinition.MODE_LOOP;
        double spd = 0.9;
        if (existing != null) {
            pts.addAll(existing.points());
            if (!existing.world().isEmpty()) w = existing.world();
            mode = existing.mode();
            spd = existing.speed();
        }
        pts.add(new PatrolDefinition.Waypoint(x, y, z, Math.max(0, waitTicks), lookYaw, lookPitch, hasLook));
        PATROLS.put(key, new PatrolDefinition(key, w, mode, spd, pts));
        syncPatrolsToAll(server);
    }

    public static void clearPatrol(MinecraftServer server, String patrolId) {
        if (patrolId == null || patrolId.isBlank()) return;
        PATROLS.remove(patrolId.strip().toLowerCase(Locale.ROOT));
        syncPatrolsToAll(server);
    }

    // =========================================================================
    // УПРАВЛЕНИЕ АГЕНТАМИ ИИ (NPC + 3D GEO МОБЫ + ВАНИЛЬНЫЕ МОБЫ)
    // =========================================================================

    public static boolean hasActiveAi(@Nullable UUID entityUuid) {
        return entityUuid != null && AGENTS.containsKey(entityUuid);
    }

    public static boolean isMovingOrActive(@Nullable UUID entityUuid) {
        if (entityUuid == null) return false;
        Agent a = AGENTS.get(entityUuid);
        return a != null && a.state != AiState.IDLE;
    }

    public static void setAiProfile(Mob mob, String profileId) {
        if (mob == null || profileId == null || profileId.isBlank()) return;
        String key = profileId.strip().toLowerCase(Locale.ROOT);
        Agent a = AGENTS.computeIfAbsent(mob.getUUID(), Agent::new);
        a.profileId = key;
        if (!a.hasHome) {
            a.homeX = mob.getX();
            a.homeY = mob.getY();
            a.homeZ = mob.getZ();
            a.hasHome = true;
        }
        AiProfileDefinition def = PROFILES.get(key);
        if (def != null && !def.patrolId().isEmpty() && a.patrolId.isEmpty()) {
            a.patrolId = def.patrolId();
        }
        if (!a.patrolId.isEmpty() && a.state == AiState.IDLE) {
            transition(mob, a, AiState.PATROL);
        }
        saveToEntityNbt(mob, a);
    }

    public static void setPatrol(Mob mob, String patrolId) {
        if (mob == null || patrolId == null || patrolId.isBlank()) return;
        String key = patrolId.strip().toLowerCase(Locale.ROOT);
        Agent a = AGENTS.computeIfAbsent(mob.getUUID(), Agent::new);
        a.patrolId = key;
        a.waypointIdx = 0;
        a.patrolDir = 1;
        a.waitingAtWp = false;
        a.waitTicksLeft = 0;
        if (!a.hasHome) {
            a.homeX = mob.getX();
            a.homeY = mob.getY();
            a.homeZ = mob.getZ();
            a.hasHome = true;
        }
        transition(mob, a, AiState.PATROL);
        saveToEntityNbt(mob, a);
    }

    public static void clearAi(Mob mob) {
        if (mob == null) return;
        AGENTS.remove(mob.getUUID());
        mob.getPersistentData().remove("ScAiData");
        mob.getNavigation().stop();
        mob.setTarget(null);
    }

    public static void setState(Mob mob, AiState next) {
        if (mob == null || next == null) return;
        Agent a = AGENTS.computeIfAbsent(mob.getUUID(), Agent::new);
        if (!a.hasHome) {
            a.homeX = mob.getX();
            a.homeY = mob.getY();
            a.homeZ = mob.getZ();
            a.hasHome = true;
        }
        transition(mob, a, next);
    }

    public static void setTarget(Mob mob, @Nullable LivingEntity target) {
        if (mob == null) return;
        Agent a = AGENTS.computeIfAbsent(mob.getUUID(), Agent::new);
        if (target == null || !target.isAlive()) {
            a.targetUuid = null;
            a.hasLastKnown = false;
            mob.setTarget(null);
            if (a.state == AiState.CHASE || a.state == AiState.ATTACK || a.state == AiState.FLEE) {
                transition(mob, a, !a.patrolId.isEmpty() ? AiState.PATROL : AiState.IDLE);
            }
            return;
        }
        a.targetUuid = target.getUUID();
        a.lastKnownX = target.getX();
        a.lastKnownY = target.getY();
        a.lastKnownZ = target.getZ();
        a.hasLastKnown = true;
        a.lostSightTicks = 0;
        AiProfileDefinition prof = effectiveProfile(a);
        AiState next = AiProfileDefinition.BEHAVIOR_FLEE.equals(prof.behavior()) ? AiState.FLEE : AiState.CHASE;
        transition(mob, a, next);
    }

    public static void investigateLocation(Mob mob, double x, double y, double z) {
        if (mob == null) return;
        Agent a = AGENTS.computeIfAbsent(mob.getUUID(), Agent::new);
        if (!a.hasHome) {
            a.homeX = mob.getX();
            a.homeY = mob.getY();
            a.homeZ = mob.getZ();
            a.hasHome = true;
        }
        a.invX = x;
        a.invY = y;
        a.invZ = z;
        a.invReached = false;
        a.invWaitTicks = effectiveProfile(a).investigateTicks();
        transition(mob, a, AiState.INVESTIGATE);
    }

    /** Уведомляет всех ближайших NPC и мобов с активным ИИ о шуме в точке (x, y, z). */
    public static int notifySound(ServerLevel level, double x, double y, double z, double soundRadius) {
        if (level == null || AGENTS.isEmpty() || soundRadius <= 0) return 0;
        int alerted = 0;
        for (Agent a : AGENTS.values()) {
            Entity ent = level.getEntity(a.entityUuid);
            if (!(ent instanceof Mob mob) || !mob.isAlive() || mob.isRemoved()) continue;
            // Уже в бою или бегстве — не отвлекаем шумом
            if (a.state == AiState.CHASE || a.state == AiState.ATTACK || a.state == AiState.FLEE) continue;
            AiProfileDefinition prof = effectiveProfile(a);
            double effRange = Math.min(soundRadius, prof.hearingRange() > 0 ? prof.hearingRange() : soundRadius);
            if (effRange <= 0) continue;
            double dx = mob.getX() - x, dy = mob.getY() - y, dz = mob.getZ() - z;
            if (dx * dx + dy * dy + dz * dz > effRange * effRange) continue;

            Map<String, String> ph = buildPlaceholders(mob, a, null);
            ph.put("sound_x", String.format(Locale.ROOT, "%.2f", x));
            ph.put("sound_y", String.format(Locale.ROOT, "%.2f", y));
            ph.put("sound_z", String.format(Locale.ROOT, "%.2f", z));
            ExecutionContext ctx = fireAiEvent(ScriptEvent.AI_HEAR_SOUND, mob, null, ph);
            if (ctx != null && ctx.isCancelled()) continue;

            a.invX = x;
            a.invY = y;
            a.invZ = z;
            a.invReached = false;
            a.invWaitTicks = prof.investigateTicks();
            transition(mob, a, AiState.INVESTIGATE);
            alerted++;
        }
        return alerted;
    }

    public static String stateName(@Nullable Entity ent) {
        if (ent == null) return "none";
        Agent a = AGENTS.get(ent.getUUID());
        return a == null ? "none" : a.state.key;
    }

    public static String patrolName(@Nullable Entity ent) {
        if (ent == null) return "";
        Agent a = AGENTS.get(ent.getUUID());
        return a == null ? "" : a.patrolId;
    }

    public static int waypointNumber(@Nullable Entity ent) {
        if (ent == null) return 0;
        Agent a = AGENTS.get(ent.getUUID());
        return a == null ? 0 : (a.waypointIdx + 1);
    }

    @Nullable
    public static LivingEntity currentTarget(@Nullable MinecraftServer server, @Nullable Entity ent) {
        if (server == null || ent == null) return null;
        Agent a = AGENTS.get(ent.getUUID());
        if (a == null || a.targetUuid == null) return null;
        return findLiving(server, a.targetUuid);
    }

    /** Восстанавливает состояние ИИ из NBT при загрузке сущности/чанка. */
    public static void restoreFromEntityNbt(Mob mob) {
        if (mob == null || mob.level().isClientSide) return;
        if (AGENTS.containsKey(mob.getUUID())) return;
        CompoundTag root = mob.getPersistentData();
        if (!root.contains("ScAiData")) return;
        CompoundTag tag = root.getCompound("ScAiData");
        String prof = tag.getString("Profile");
        String pat = tag.getString("Patrol");
        if (prof.isEmpty() && pat.isEmpty()) return;
        Agent a = new Agent(mob.getUUID());
        a.profileId = prof;
        a.patrolId = pat;
        a.waypointIdx = Math.max(0, tag.getInt("Wp"));
        if (tag.contains("HomeX")) {
            a.homeX = tag.getDouble("HomeX");
            a.homeY = tag.getDouble("HomeY");
            a.homeZ = tag.getDouble("HomeZ");
            a.hasHome = true;
        }
        a.state = !pat.isEmpty() ? AiState.PATROL : AiState.IDLE;
        AGENTS.put(mob.getUUID(), a);
    }

    private static void saveToEntityNbt(Mob mob, Agent a) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Profile", a.profileId);
        tag.putString("Patrol", a.patrolId);
        tag.putInt("Wp", a.waypointIdx);
        if (a.hasHome) {
            tag.putDouble("HomeX", a.homeX);
            tag.putDouble("HomeY", a.homeY);
            tag.putDouble("HomeZ", a.homeZ);
        }
        mob.getPersistentData().put("ScAiData", tag);
    }

    // =========================================================================
    // ГЛАВНЫЙ СЕРВЕРНЫЙ ТИК ИИ
    // =========================================================================

    public static void tick(MinecraftServer server) {
        if (server == null) return;
        tickSeq++;

        // 1. Автозакрытие ранее открытых дверей
        if (!DOOR_TASKS.isEmpty()) {
            long gt = server.getTickCount();
            Iterator<DoorCloseTask> dit = DOOR_TASKS.iterator();
            while (dit.hasNext()) {
                DoorCloseTask task = dit.next();
                if (gt < task.closeAtTick()) continue;
                dit.remove();
                for (ServerLevel lvl : server.getAllLevels()) {
                    if (lvl.dimension().location().toString().equals(task.worldKey()) && lvl.isLoaded(task.pos())) {
                        BlockState st = lvl.getBlockState(task.pos());
                        if (st.getBlock() instanceof DoorBlock db && st.hasProperty(BlockStateProperties.OPEN)
                                && st.getValue(BlockStateProperties.OPEN)) {
                            db.setOpen(null, lvl, st, task.pos(), false);
                        } else if (st.getBlock() instanceof FenceGateBlock && st.hasProperty(BlockStateProperties.OPEN)
                                && st.getValue(BlockStateProperties.OPEN)) {
                            lvl.setBlock(task.pos(), st.setValue(BlockStateProperties.OPEN, false), 10);
                            lvl.playSound(null, task.pos(), SoundEvents.FENCE_GATE_CLOSE, SoundSource.BLOCKS, 0.7f, 1.0f);
                        }
                        break;
                    }
                }
            }
        }

        if (AGENTS.isEmpty()) return;

        List<UUID> removeDead = null;
        for (Agent a : AGENTS.values()) {
            Mob mob = findMob(server, a.entityUuid);
            if (mob == null) {
                continue; // Чанк выгружен — не удаляем сразу, подождём
            }
            if (!mob.isAlive() || mob.isRemoved()) {
                if (removeDead == null) removeDead = new ArrayList<>();
                removeDead.add(a.entityUuid);
                continue;
            }
            if (!(mob.level() instanceof ServerLevel sLevel)) continue;
            tickAgent(server, sLevel, mob, a);
        }
        if (removeDead != null) {
            for (UUID u : removeDead) {
                AGENTS.remove(u);
            }
        }
    }

    private static void tickAgent(MinecraftServer server, ServerLevel level, Mob mob, Agent a) {
        AiProfileDefinition prof = effectiveProfile(a);
        if (a.attackCooldown > 0) a.attackCooldown--;
        if (a.repathCooldown > 0) a.repathCooldown--;
        if (a.scanCooldown > 0) a.scanCooldown--;
        if (a.ignoreTargetTicks > 0) {
            a.ignoreTargetTicks--;
            if (a.ignoreTargetTicks == 0) a.ignoredTargetUuid = null;
        }

        if (prof.openDoors() && (tickSeq % 4 == 0)) {
            tryOpenDoorAhead(server, level, mob);
        }

        // Проверка зрения (раз в 5 тиков для высокой производительности)
        if (a.scanCooldown <= 0 && prof.visionRange() > 0.5
                && !AiProfileDefinition.TARGET_NONE.equals(prof.targetFilter())) {
            a.scanCooldown = 5;
            if (a.state == AiState.IDLE || a.state == AiState.PATROL
                    || a.state == AiState.INVESTIGATE || a.state == AiState.RETURN) {
                LivingEntity spotted = scanForTarget(level, mob, prof, a);
                if (spotted != null) {
                    Map<String, String> ph = buildPlaceholders(mob, a, spotted);
                    ExecutionContext ctx = fireAiEvent(ScriptEvent.AI_SPOT_TARGET, mob, spotted, ph);
                    if (ctx != null && ctx.isCancelled()) {
                        a.ignoredTargetUuid = spotted.getUUID();
                        a.ignoreTargetTicks = 60;
                    } else {
                        a.targetUuid = spotted.getUUID();
                        a.lastKnownX = spotted.getX();
                        a.lastKnownY = spotted.getY();
                        a.lastKnownZ = spotted.getZ();
                        a.hasLastKnown = true;
                        a.lostSightTicks = 0;
                        AiState next = switch (prof.behavior()) {
                            case AiProfileDefinition.BEHAVIOR_FLEE -> AiState.FLEE;
                            case AiProfileDefinition.BEHAVIOR_INVESTIGATE -> {
                                a.invX = spotted.getX();
                                a.invY = spotted.getY();
                                a.invZ = spotted.getZ();
                                a.invReached = false;
                                a.invWaitTicks = prof.investigateTicks();
                                yield AiState.INVESTIGATE;
                            }
                            case AiProfileDefinition.BEHAVIOR_OBSERVE -> AiState.IDLE;
                            default -> AiState.CHASE;
                        };
                        if (next == AiState.IDLE) {
                            mob.getLookControl().setLookAt(spotted, 35f, 35f);
                        } else {
                            transition(mob, a, next);
                        }
                    }
                }
            }
        }

        switch (a.state) {
            case IDLE -> tickIdle(mob, a, prof);
            case PATROL -> tickPatrol(level, mob, a, prof);
            case INVESTIGATE -> tickInvestigate(mob, a, prof);
            case CHASE -> tickChase(server, level, mob, a, prof);
            case ATTACK -> tickAttack(server, level, mob, a, prof);
            case FLEE -> tickFlee(server, level, mob, a, prof);
            case RETURN -> tickReturn(mob, a, prof);
        }

        updateStateAnimation(mob, a, prof);
    }

    private static void tickIdle(Mob mob, Agent a, AiProfileDefinition prof) {
        if (!a.patrolId.isEmpty() && PATROLS.containsKey(a.patrolId)) {
            PatrolDefinition p = PATROLS.get(a.patrolId);
            if (p != null && !p.points().isEmpty() && !PatrolDefinition.MODE_ONCE.equals(p.mode())) {
                transition(mob, a, AiState.PATROL);
            }
        }
    }

    private static void tickPatrol(ServerLevel level, Mob mob, Agent a, AiProfileDefinition prof) {
        PatrolDefinition patrol = PATROLS.get(a.patrolId);
        if (patrol == null || patrol.points().isEmpty()) {
            transition(mob, a, AiState.IDLE);
            return;
        }
        if (a.waypointIdx < 0 || a.waypointIdx >= patrol.points().size()) {
            a.waypointIdx = 0;
        }
        PatrolDefinition.Waypoint wp = patrol.points().get(a.waypointIdx);
        double dx = wp.x() - mob.getX();
        double dy = wp.y() - mob.getY();
        double dz = wp.z() - mob.getZ();
        double horizSq = dx * dx + dz * dz;

        if (a.waitingAtWp) {
            mob.getNavigation().stop();
            if (wp.hasLook()) {
                faceYawPitch(mob, wp.lookYaw(), wp.lookPitch());
            }
            a.waitTicksLeft--;
            if (a.waitTicksLeft <= 0) {
                a.waitingAtWp = false;
                advanceWaypoint(mob, a, patrol);
            }
            return;
        }

        if (horizSq <= 1.35 * 1.35 && Math.abs(dy) <= 2.5) {
            mob.getNavigation().stop();
            Map<String, String> ph = buildPlaceholders(mob, a, null);
            fireAiEvent(ScriptEvent.AI_REACH_WAYPOINT, mob, null, ph);
            if (wp.waitTicks() > 0) {
                a.waitingAtWp = true;
                a.waitTicksLeft = wp.waitTicks();
            } else {
                advanceWaypoint(mob, a, patrol);
            }
            return;
        }

        if (a.repathCooldown <= 0 || mob.getNavigation().isDone()) {
            double spd = patrol.speed() > 0 ? patrol.speed() : prof.patrolSpeed();
            mob.getNavigation().moveTo(wp.x(), wp.y(), wp.z(), spd);
            a.repathCooldown = 14;
        }
        if (mob.getDeltaMovement().horizontalDistanceSqr() > 0.0005) {
            mob.getLookControl().setLookAt(wp.x(), wp.y() + mob.getEyeHeight(), wp.z(), 30f, 30f);
        }
    }

    private static void advanceWaypoint(Mob mob, Agent a, PatrolDefinition patrol) {
        int n = patrol.points().size();
        if (n <= 1) {
            if (PatrolDefinition.MODE_ONCE.equals(patrol.mode())) {
                transition(mob, a, AiState.IDLE);
            } else {
                a.waitTicksLeft = Math.max(20, patrol.points().get(0).waitTicks());
                a.waitingAtWp = true;
            }
            return;
        }
        if (PatrolDefinition.MODE_ONCE.equals(patrol.mode())) {
            if (a.waypointIdx + 1 >= n) {
                transition(mob, a, AiState.IDLE);
            } else {
                a.waypointIdx++;
            }
        } else if (PatrolDefinition.MODE_PINGPONG.equals(patrol.mode())) {
            int next = a.waypointIdx + a.patrolDir;
            if (next >= n || next < 0) {
                a.patrolDir = -a.patrolDir;
                next = Mth.clamp(a.waypointIdx + a.patrolDir, 0, n - 1);
            }
            a.waypointIdx = next;
        } else {
            a.waypointIdx = (a.waypointIdx + 1) % n;
        }
        saveToEntityNbt(mob, a);
    }

    private static void tickInvestigate(Mob mob, Agent a, AiProfileDefinition prof) {
        double dx = a.invX - mob.getX();
        double dy = a.invY - mob.getY();
        double dz = a.invZ - mob.getZ();
        double distSq = dx * dx + dz * dz;
        if (!a.invReached) {
            if (distSq <= 1.8 * 1.8 && Math.abs(dy) <= 3.0) {
                a.invReached = true;
                mob.getNavigation().stop();
            } else if (a.repathCooldown <= 0 || mob.getNavigation().isDone()) {
                mob.getNavigation().moveTo(a.invX, a.invY, a.invZ, prof.patrolSpeed() * 1.1);
                a.repathCooldown = 14;
            }
            mob.getLookControl().setLookAt(a.invX, a.invY + 1.0, a.invZ, 35f, 35f);
            return;
        }
        // Пришли на шум — осматриваемся влево/вправо
        a.invWaitTicks--;
        if (a.invWaitTicks % 24 == 0) {
            float scanYaw = mob.getYRot() + ((a.invWaitTicks % 48 == 0) ? 55f : -55f);
            faceYawPitch(mob, scanYaw, 0f);
        }
        if (a.invWaitTicks <= 0) {
            a.invReached = false;
            transition(mob, a, prof.returnHome() ? AiState.RETURN : (!a.patrolId.isEmpty() ? AiState.PATROL : AiState.IDLE));
        }
    }

    private static void tickChase(MinecraftServer server, ServerLevel level, Mob mob, Agent a, AiProfileDefinition prof) {
        LivingEntity target = a.targetUuid == null ? null : findLiving(server, a.targetUuid);
        if (target == null || !target.isAlive() || target.level() != level
                || !isValidTarget(target, prof)) {
            loseTarget(mob, a, target, prof);
            return;
        }

        double maxTrack = Math.max(prof.visionRange() * 1.75, 24.0);
        double distSq = mob.distanceToSqr(target);
        boolean visible = distSq <= maxTrack * maxTrack && hasDirectLos(level, mob, target);
        if (visible) {
            a.lostSightTicks = 0;
            a.lastKnownX = target.getX();
            a.lastKnownY = target.getY();
            a.lastKnownZ = target.getZ();
            a.hasLastKnown = true;
        } else {
            a.lostSightTicks++;
            if (a.lostSightTicks >= prof.loseTimeTicks()) {
                loseTarget(mob, a, target, prof);
                return;
            }
        }

        double reach = prof.attackRange() + target.getBbWidth() * 0.5;
        if (AiProfileDefinition.BEHAVIOR_ATTACK.equals(prof.behavior()) && visible && distSq <= reach * reach) {
            transition(mob, a, AiState.ATTACK);
            return;
        }

        mob.getLookControl().setLookAt(a.lastKnownX, a.lastKnownY + target.getEyeHeight() * 0.7, a.lastKnownZ, 40f, 40f);
        if (a.repathCooldown <= 0 || mob.getNavigation().isDone()) {
            mob.getNavigation().moveTo(a.lastKnownX, a.lastKnownY, a.lastKnownZ, prof.chaseSpeed());
            a.repathCooldown = 8;
        }
    }

    private static void tickAttack(MinecraftServer server, ServerLevel level, Mob mob, Agent a, AiProfileDefinition prof) {
        LivingEntity target = a.targetUuid == null ? null : findLiving(server, a.targetUuid);
        if (target == null || !target.isAlive() || target.level() != level || !isValidTarget(target, prof)) {
            loseTarget(mob, a, target, prof);
            return;
        }
        double reach = prof.attackRange() + target.getBbWidth() * 0.5 + 0.35;
        double distSq = mob.distanceToSqr(target);
        if (distSq > reach * reach || !hasDirectLos(level, mob, target)) {
            transition(mob, a, AiState.CHASE);
            return;
        }
        mob.getNavigation().stop();
        mob.getLookControl().setLookAt(target, 45f, 45f);
        if (a.attackCooldown <= 0) {
            a.attackCooldown = prof.attackCooldownTicks();
            mob.swing(InteractionHand.MAIN_HAND);
            if (!prof.attackAnim().isEmpty()) {
                playAnimOnMob(mob, prof.attackAnim(), false);
            }
            if (prof.attackDamage() > 0f) {
                target.hurt(mob.damageSources().mobAttack(mob), prof.attackDamage());
            } else {
                mob.doHurtTarget(target);
            }
        }
    }

    private static void tickFlee(MinecraftServer server, ServerLevel level, Mob mob, Agent a, AiProfileDefinition prof) {
        LivingEntity threat = a.targetUuid == null ? null : findLiving(server, a.targetUuid);
        double safeDist = Math.max(prof.visionRange() * 1.4, 20.0);
        if (threat == null || !threat.isAlive() || threat.level() != level
                || mob.distanceToSqr(threat) > safeDist * safeDist) {
            a.lostSightTicks++;
            if (a.lostSightTicks >= Math.min(40, prof.loseTimeTicks())) {
                loseTarget(mob, a, threat, prof);
            }
            return;
        }
        a.lostSightTicks = 0;
        if (a.repathCooldown <= 0 || mob.getNavigation().isDone()) {
            Vec3 away = mob.position().subtract(threat.position());
            double len = away.horizontalDistance();
            if (len < 0.01) away = new Vec3(1, 0, 0);
            else away = new Vec3(away.x / len, 0, away.z / len);
            double tx = mob.getX() + away.x * 10.0;
            double tz = mob.getZ() + away.z * 10.0;
            mob.getNavigation().moveTo(tx, mob.getY(), tz, prof.chaseSpeed());
            a.repathCooldown = 10;
        }
    }

    private static void tickReturn(Mob mob, Agent a, AiProfileDefinition prof) {
        double rx = a.homeX, ry = a.homeY, rz = a.homeZ;
        PatrolDefinition patrol = PATROLS.get(a.patrolId);
        if (patrol != null && !patrol.points().isEmpty()) {
            int idx = Mth.clamp(a.waypointIdx, 0, patrol.points().size() - 1);
            PatrolDefinition.Waypoint wp = patrol.points().get(idx);
            rx = wp.x();
            ry = wp.y();
            rz = wp.z();
        }
        double dx = rx - mob.getX(), dz = rz - mob.getZ();
        if (dx * dx + dz * dz <= 2.0 * 2.0) {
            mob.getNavigation().stop();
            transition(mob, a, (patrol != null && !patrol.points().isEmpty()) ? AiState.PATROL : AiState.IDLE);
            return;
        }
        if (a.repathCooldown <= 0 || mob.getNavigation().isDone()) {
            mob.getNavigation().moveTo(rx, ry, rz, prof.patrolSpeed());
            a.repathCooldown = 16;
        }
    }

    private static void loseTarget(Mob mob, Agent a, @Nullable LivingEntity prevTarget, AiProfileDefinition prof) {
        Map<String, String> ph = buildPlaceholders(mob, a, prevTarget);
        a.targetUuid = null;
        a.hasLastKnown = false;
        a.lostSightTicks = 0;
        mob.setTarget(null);
        fireAiEvent(ScriptEvent.AI_LOSE_TARGET, mob, prevTarget, ph);
        if (prof.returnHome()) {
            transition(mob, a, AiState.RETURN);
        } else {
            transition(mob, a, !a.patrolId.isEmpty() ? AiState.PATROL : AiState.IDLE);
        }
    }

    private static void transition(Mob mob, Agent a, AiState next) {
        if (a.state == next) return;
        AiState prev = a.state;
        a.state = next;
        a.repathCooldown = 0;
        Map<String, String> ph = buildPlaceholders(mob, a, null);
        ph.put("old_state", prev.key);
        ph.put("new_state", next.key);
        fireAiEvent(ScriptEvent.AI_STATE_CHANGE, mob, null, ph);
    }

    // =========================================================================
    // ЗРЕНИЕ, ДВЕРИ И АНИМАЦИИ
    // =========================================================================

    /** Проверяет, видит ли observer цель target в пределах дистанции range и угла обзора fovDeg (с учётом стен!). */
    public static boolean canEntitySee(Entity observer, LivingEntity target, double range, float fovDeg) {
        if (observer == null || target == null || !target.isAlive() || observer.level() != target.level()) return false;
        if (!(observer.level() instanceof ServerLevel level)) return false;
        if (observer.distanceToSqr(target) > range * range) return false;
        if (fovDeg < 359f) {
            Vec3 eye = observer.getEyePosition();
            Vec3 toTarget = target.getEyePosition().subtract(eye);
            double len = toTarget.length();
            if (len > 0.05) {
                Vec3 look = observer.getViewVector(1.0f).normalize();
                double cos = look.dot(toTarget.scale(1.0 / len));
                double minCos = Math.cos(Math.toRadians(Math.max(5f, fovDeg * 0.5f)));
                if (cos < minCos) return false;
            }
        }
        return hasDirectLos(level, observer, target);
    }

    private static boolean hasDirectLos(ServerLevel level, Entity observer, LivingEntity target) {
        Vec3 from = observer.getEyePosition();
        Vec3 to = target.position().add(0, target.getBbHeight() * 0.65, 0);
        BlockHitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, observer));
        return hit.getType() == HitResult.Type.MISS;
    }

    @Nullable
    private static LivingEntity scanForTarget(ServerLevel level, Mob mob, AiProfileDefinition prof, Agent a) {
        double r = prof.visionRange();
        AABB box = mob.getBoundingBox().inflate(r);
        List<LivingEntity> candidates = level.getEntitiesOfClass(LivingEntity.class, box,
                e -> e != mob && e.isAlive() && !e.isRemoved()
                        && (a.ignoredTargetUuid == null || !a.ignoredTargetUuid.equals(e.getUUID()))
                        && isValidTarget(e, prof));
        LivingEntity best = null;
        double bestDistSq = r * r + 1.0;
        for (LivingEntity c : candidates) {
            double d2 = mob.distanceToSqr(c);
            if (d2 >= bestDistSq) continue;
            if (canEntitySee(mob, c, r, prof.visionFov())) {
                best = c;
                bestDistSq = d2;
            }
        }
        return best;
    }

    private static boolean isValidTarget(LivingEntity e, AiProfileDefinition prof) {
        if (e instanceof ServerPlayer sp) {
            if (prof.ignoreCreative() && (sp.isCreative() || sp.isSpectator())) return false;
            if (!prof.ignorePermission().isEmpty() && Permissions.hasNode(sp, prof.ignorePermission())) return false;
            return AiProfileDefinition.TARGET_PLAYERS.equals(prof.targetFilter())
                    || AiProfileDefinition.TARGET_ALL.equals(prof.targetFilter());
        }
        if (e instanceof ScriptFakeNpcEntity) {
            return AiProfileDefinition.TARGET_ALL.equals(prof.targetFilter());
        }
        if (e instanceof Enemy) {
            return AiProfileDefinition.TARGET_HOSTILE.equals(prof.targetFilter())
                    || AiProfileDefinition.TARGET_MOBS.equals(prof.targetFilter())
                    || AiProfileDefinition.TARGET_ALL.equals(prof.targetFilter());
        }
        return AiProfileDefinition.TARGET_MOBS.equals(prof.targetFilter())
                || AiProfileDefinition.TARGET_ALL.equals(prof.targetFilter());
    }

    private static void tryOpenDoorAhead(MinecraftServer server, ServerLevel level, Mob mob) {
        Vec3 vel = mob.getDeltaMovement();
        double vx = vel.x, vz = vel.z;
        double len = Math.sqrt(vx * vx + vz * vz);
        if (len < 0.02) {
            float yr = mob.getYRot() * Mth.DEG_TO_RAD;
            vx = -Mth.sin(yr);
            vz = Mth.cos(yr);
        } else {
            vx /= len;
            vz /= len;
        }
        BlockPos ahead = BlockPos.containing(mob.getX() + vx * 1.15, mob.getY() + 0.5, mob.getZ() + vz * 1.15);
        for (int dy = 0; dy <= 1; dy++) {
            BlockPos bp = ahead.above(dy);
            BlockState st = level.getBlockState(bp);
            if (st.getBlock() instanceof DoorBlock db && st.hasProperty(BlockStateProperties.OPEN)
                    && !st.getValue(BlockStateProperties.OPEN) && db.type().canOpenByHand()) {
                db.setOpen(mob, level, st, bp, true);
                DOOR_TASKS.add(new DoorCloseTask(level.dimension().location().toString(), bp.immutable(), server.getTickCount() + 60L));
            } else if (st.getBlock() instanceof FenceGateBlock && st.hasProperty(BlockStateProperties.OPEN)
                    && !st.getValue(BlockStateProperties.OPEN)) {
                level.setBlock(bp, st.setValue(BlockStateProperties.OPEN, true), 10);
                level.playSound(null, bp, SoundEvents.FENCE_GATE_OPEN, SoundSource.BLOCKS, 0.7f, 1.0f);
                DOOR_TASKS.add(new DoorCloseTask(level.dimension().location().toString(), bp.immutable(), server.getTickCount() + 60L));
            }
        }
    }

    private static void updateStateAnimation(Mob mob, Agent a, AiProfileDefinition prof) {
        boolean moving = mob.getDeltaMovement().horizontalDistanceSqr() > 0.0012;
        String desired = switch (a.state) {
            case PATROL, RETURN -> moving ? prof.walkAnim() : prof.idleAnim();
            case CHASE -> !prof.chaseAnim().isEmpty() ? prof.chaseAnim() : prof.walkAnim();
            case FLEE -> !prof.fleeAnim().isEmpty() ? prof.fleeAnim() : (!prof.chaseAnim().isEmpty() ? prof.chaseAnim() : prof.walkAnim());
            case INVESTIGATE -> moving ? prof.walkAnim() : (!prof.investigateAnim().isEmpty() ? prof.investigateAnim() : prof.idleAnim());
            case ATTACK -> ""; // attackAnim играется однократно в момент удара
            case IDLE -> prof.idleAnim();
        };
        if (desired == null) desired = "";
        if (!desired.equals(a.currentPlayingAnim)) {
            a.currentPlayingAnim = desired;
            if (!desired.isEmpty()) {
                playAnimOnMob(mob, desired, true);
            } else if (mob instanceof ScriptFakeNpcEntity npc) {
                npc.stopNpcAnimation();
            } else if (mob instanceof ScriptGeoEntity geo) {
                geo.stopAnimation();
            }
        }
    }

    private static void playAnimOnMob(Mob mob, String animName, boolean loop) {
        if (mob instanceof ScriptFakeNpcEntity npc) {
            npc.playNpcAnimation(animName, 1.0f);
        } else if (mob instanceof ScriptGeoEntity geo) {
            geo.playAnimation(animName, loop ? 1 : 0, 1.0f);
        }
    }

    private static void faceYawPitch(Mob mob, float yaw, float pitch) {
        mob.setYRot(yaw);
        mob.setYHeadRot(yaw);
        mob.yBodyRot = yaw;
        mob.setXRot(Mth.clamp(pitch, -60f, 60f));
    }

    private static AiProfileDefinition effectiveProfile(Agent a) {
        if (!a.profileId.isEmpty()) {
            AiProfileDefinition p = PROFILES.get(a.profileId);
            if (p != null) return p;
        }
        return AiProfileDefinition.DEFAULT;
    }

    private static Map<String, String> buildPlaceholders(Mob mob, Agent a, @Nullable LivingEntity target) {
        Map<String, String> ph = new HashMap<>();
        ph.put("ai_state", a.state.key);
        ph.put("patrol", a.patrolId);
        ph.put("waypoint", Integer.toString(a.waypointIdx + 1));
        ph.put("waypoint_index", Integer.toString(a.waypointIdx + 1));
        ph.put("entity_uuid", mob.getUUID().toString());
        if (mob instanceof ScriptFakeNpcEntity npc) {
            ph.put("npc", npc.getNpcId());
            ph.put("entity", npc.getNpcId().isEmpty() ? "scriptcraft:fake_npc" : npc.getNpcId());
        } else if (mob instanceof ScriptGeoEntity geo) {
            ph.put("npc", "");
            ph.put("entity", geo.getDefId().isEmpty() ? "scriptcraft:geo_entity" : geo.getDefId());
        } else {
            ph.put("npc", "");
            var key = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(mob.getType());
            ph.put("entity", key == null ? mob.getName().getString() : key.toString());
        }
        if (target != null) {
            ph.put("target", target.getName().getString());
            ph.put("target_uuid", target.getUUID().toString());
        }
        ph.put("x", String.format(Locale.ROOT, "%.2f", mob.getX()));
        ph.put("y", String.format(Locale.ROOT, "%.2f", mob.getY()));
        ph.put("z", String.format(Locale.ROOT, "%.2f", mob.getZ()));
        return ph;
    }

    @Nullable
    private static ExecutionContext fireAiEvent(ScriptEvent event, Mob mob, @Nullable LivingEntity target,
                                                Map<String, String> ph) {
        ServerPlayer sp = target instanceof ServerPlayer p ? p : null;
        return ScriptLoader.fireEntityEvent(event, mob.getServer(), sp, mob, ph);
    }

    @Nullable
    private static Mob findMob(MinecraftServer server, UUID uuid) {
        for (ServerLevel lvl : server.getAllLevels()) {
            Entity ent = lvl.getEntity(uuid);
            if (ent instanceof Mob m) return m;
        }
        return null;
    }

    @Nullable
    private static LivingEntity findLiving(MinecraftServer server, UUID uuid) {
        for (ServerLevel lvl : server.getAllLevels()) {
            Entity ent = lvl.getEntity(uuid);
            if (ent instanceof LivingEntity le) return le;
        }
        return null;
    }

    public static void reset() {
        PATROLS.clear();
        PROFILES.clear();
        AGENTS.clear();
        DOOR_TASKS.clear();
        tickSeq = 0;
    }
}
