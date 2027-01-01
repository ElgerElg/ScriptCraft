package com.scriptcraft.script.runtime;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.scriptcraft.ModPaths;
import com.scriptcraft.entity.ScriptGeoEntity;
import com.scriptcraft.registry.Bindings;
import com.scriptcraft.registry.ScriptBlockEntity;
import com.scriptcraft.resources.ResourceIndex;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.parser.BlockDefinition;
import com.scriptcraft.script.parser.ItemDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Серверный трекер состояния и жизненного цикла анимаций:
 * - PlayerAnimatorAPI (игроки, включая переходы {@code nextAnimation})
 * - GeckoLib (3D-сущности/мобы, 3D-блоки и 3D-предметы в руках)
 *
 * Отслеживает запуск, длительность, прогресс по тикам, окончание и генерирует события:
 * {@code on player animation start/tick/finish}, {@code on geo entity animation start/tick/finish},
 * {@code on geo block animation start/tick/finish}, {@code on geo item animation start/tick/finish},
 * {@code on geo prop animation start/tick/finish}.
 */
public final class AnimationStateTracker {

    private static final int MAX_EVENT_DEPTH = 8;
    private static final ThreadLocal<Integer> EVENT_DEPTH = ThreadLocal.withInitial(() -> 0);

    private record AnimMeta(long durationMs, boolean loop, boolean holdLast, String nextAnim) {
    }

    private static final class ActiveRecord {
        final String animId;
        final long startMs;
        final long durationMs;
        /** Бесконечный цикл (никогда не завершается сам). */
        final boolean loop;
        /** Проигрывается один раз и замирает на последнем кадре (завершается по таймлайну и шлёт finish 1 раз). */
        final boolean holdLast;
        final float speed;
        final String nextAnim;
        final boolean explicitlyStopped;
        volatile boolean finishFired;

        // Контекст цели для генерации finish-события в tick()
        @Nullable final UUID ownerUuid;
        @Nullable final String worldId;
        final int bx, by, bz;
        @Nullable final String targetId;
        final boolean offhand;
        @Nullable final String extraId;
        volatile int elapsedTicks;

        ActiveRecord(String animId, long startMs, long durationMs, boolean loop, boolean holdLast,
                     float speed, String nextAnim, boolean explicitlyStopped, boolean finishFired,
                     @Nullable UUID ownerUuid, @Nullable String worldId, int bx, int by, int bz,
                     @Nullable String targetId, boolean offhand) {
            this(animId, startMs, durationMs, loop, holdLast, speed, nextAnim, explicitlyStopped, finishFired,
                    ownerUuid, worldId, bx, by, bz, targetId, offhand, null);
        }

        ActiveRecord(String animId, long startMs, long durationMs, boolean loop, boolean holdLast,
                     float speed, String nextAnim, boolean explicitlyStopped, boolean finishFired,
                     @Nullable UUID ownerUuid, @Nullable String worldId, int bx, int by, int bz,
                     @Nullable String targetId, boolean offhand, @Nullable String extraId) {
            this.animId = animId;
            this.startMs = startMs;
            this.durationMs = durationMs;
            this.loop = loop;
            this.holdLast = holdLast;
            this.speed = Math.max(0.05f, speed);
            this.nextAnim = nextAnim == null ? "" : nextAnim;
            this.explicitlyStopped = explicitlyStopped;
            this.finishFired = finishFired;
            this.ownerUuid = ownerUuid;
            this.worldId = worldId;
            this.bx = bx;
            this.by = by;
            this.bz = bz;
            this.targetId = targetId;
            this.offhand = offhand;
            this.extraId = extraId;
            this.elapsedTicks = 0;
        }

        long scaledDurationMs() {
            if (durationMs <= 0L) return 0L;
            return Math.max(50L, (long) Math.round(durationMs / (double) Math.max(0.05f, speed)));
        }

        boolean isStillPlaying(long nowMs) {
            if (explicitlyStopped || animId.isEmpty()) return false;
            if (loop) return true;
            long scaled = scaledDurationMs();
            if (scaled <= 0L) return true;
            return (nowMs - startMs) < scaled;
        }

        boolean isTimelineFinished(long nowMs) {
            if (explicitlyStopped || animId.isEmpty() || loop) return false;
            long scaled = scaledDurationMs();
            return scaled > 0L && (nowMs - startMs) >= scaled;
        }

        boolean isFinished(long nowMs) {
            if (animId.isEmpty()) return false;
            if (explicitlyStopped) return true;
            if (loop) return false;
            return isTimelineFinished(nowMs);
        }

        ActiveRecord stoppedCopy() {
            return new ActiveRecord(animId, startMs, durationMs, false, false, speed, "", true, true,
                    ownerUuid, worldId, bx, by, bz, targetId, offhand, extraId);
        }
    }

    private record CachedGeoFile(long mtime, Map<String, AnimMeta> animations) {
    }

    private record CachedPlayerAnim(long mtime, AnimMeta meta) {
    }

    private static final Map<UUID, ActiveRecord> PLAYER_ANIMS = new ConcurrentHashMap<>();
    private static final Map<UUID, ActiveRecord> ENTITY_ANIMS = new ConcurrentHashMap<>();
    private static final Map<String, ActiveRecord> BLOCK_ANIMS = new ConcurrentHashMap<>();
    private static final Map<String, ActiveRecord> ITEM_ANIMS = new ConcurrentHashMap<>();
    private static final Map<String, ActiveRecord> PROP_ANIMS = new ConcurrentHashMap<>();

    private static final Map<String, CachedGeoFile> GEO_FILE_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, CachedPlayerAnim> PLAYER_FILE_CACHE = new ConcurrentHashMap<>();

    private static int tickCounter = 0;

    private AnimationStateTracker() {
    }

    public static void onPlayerQuit(UUID uuid) {
        if (uuid == null) return;
        PLAYER_ANIMS.remove(uuid);
        ITEM_ANIMS.remove(uuid + ":main");
        ITEM_ANIMS.remove(uuid + ":off");
        String prefix = uuid + ":";
        PROP_ANIMS.keySet().removeIf(k -> k.startsWith(prefix));
    }

    public static void onServerStopped() {
        PLAYER_ANIMS.clear();
        ENTITY_ANIMS.clear();
        BLOCK_ANIMS.clear();
        ITEM_ANIMS.clear();
        PROP_ANIMS.clear();
        GEO_FILE_CACHE.clear();
        PLAYER_FILE_CACHE.clear();
        tickCounter = 0;
    }

    // =========================================================================
    // Серверный тик: точное определение тиков, завершения анимаций и запуск событий tick/finish
    // =========================================================================

    public static void tick(MinecraftServer server) {
        if (server == null) return;
        long now = System.currentTimeMillis();
        tickCounter++;
        boolean pruneDead = (tickCounter % 100 == 0);

        boolean listenPlayerTick = !ScriptLoader.getProgram().eventHandlers(ScriptEvent.PLAYER_ANIM_TICK).isEmpty();
        boolean listenEntityTick = !ScriptLoader.getProgram().eventHandlers(ScriptEvent.GEO_ENTITY_ANIM_TICK).isEmpty();
        boolean listenBlockTick = !ScriptLoader.getProgram().eventHandlers(ScriptEvent.GEO_BLOCK_ANIM_TICK).isEmpty();
        boolean listenItemTick = !ScriptLoader.getProgram().eventHandlers(ScriptEvent.GEO_ITEM_ANIM_TICK).isEmpty();
        boolean listenPropTick = !ScriptLoader.getProgram().eventHandlers(ScriptEvent.GEO_PROP_ANIM_TICK).isEmpty();

        // 1. PlayerAnimator (тиковые события + автопереход nextAnimation -> FINISH старой + START новой)
        if (!PLAYER_ANIMS.isEmpty()) {
            for (Map.Entry<UUID, ActiveRecord> entry : PLAYER_ANIMS.entrySet()) {
                UUID uuid = entry.getKey();
                ActiveRecord rec = entry.getValue();
                if (rec == null || rec.explicitlyStopped) continue;
                if (!rec.finishFired && rec.isTimelineFinished(now)) {
                    rec.finishFired = true;
                    ServerPlayer player = server.getPlayerList().getPlayer(uuid);
                    if (player != null) {
                        firePlayerAnimEvent(ScriptEvent.PLAYER_ANIM_FINISH, player, rec, now);
                    }
                    // Если обработчик finish не запустил новую анимацию и задан nextAnimation — запускаем цепочку!
                    if (!rec.nextAnim.isEmpty() && PLAYER_ANIMS.get(uuid) == rec) {
                        AnimMeta nextMeta = readPlayerAnimMeta(rec.nextAnim);
                        long ndur = nextMeta != null ? nextMeta.durationMs : 2000L;
                        boolean nloop = nextMeta != null && nextMeta.loop;
                        boolean nhold = nextMeta != null && nextMeta.holdLast;
                        String nnext = nextMeta != null ? nextMeta.nextAnim : "";
                        ActiveRecord nextRec = new ActiveRecord(
                                rec.nextAnim, now, ndur, nloop, nhold, rec.speed, nnext, false, false,
                                uuid, null, 0, 0, 0, null, false);
                        PLAYER_ANIMS.put(uuid, nextRec);
                        if (player != null) {
                            firePlayerAnimEvent(ScriptEvent.PLAYER_ANIM_START, player, nextRec, now);
                        }
                    }
                } else if (rec.isStillPlaying(now)) {
                    rec.elapsedTicks++;
                    if (listenPlayerTick) {
                        ServerPlayer player = server.getPlayerList().getPlayer(uuid);
                        if (player != null) {
                            firePlayerAnimEvent(ScriptEvent.PLAYER_ANIM_TICK, player, rec, now);
                        }
                    }
                }
            }
        }

        // 2. GeckoLib Entities / Mobs
        if (!ENTITY_ANIMS.isEmpty()) {
            for (Map.Entry<UUID, ActiveRecord> entry : ENTITY_ANIMS.entrySet()) {
                UUID uuid = entry.getKey();
                ActiveRecord rec = entry.getValue();
                if (rec == null || rec.explicitlyStopped) continue;
                if (!rec.finishFired && rec.isTimelineFinished(now)) {
                    rec.finishFired = true;
                    Entity ent = findEntity(server, uuid, rec.worldId);
                    if (ent != null && ent.isAlive()) {
                        fireGeoEntityAnimEvent(ScriptEvent.GEO_ENTITY_ANIM_FINISH, server, ent, rec, now);
                    } else {
                        ENTITY_ANIMS.remove(uuid, rec);
                    }
                } else if (rec.isStillPlaying(now)) {
                    rec.elapsedTicks++;
                    if (listenEntityTick) {
                        Entity ent = findEntity(server, uuid, rec.worldId);
                        if (ent != null && ent.isAlive()) {
                            fireGeoEntityAnimEvent(ScriptEvent.GEO_ENTITY_ANIM_TICK, server, ent, rec, now);
                        } else if (pruneDead) {
                            ENTITY_ANIMS.remove(uuid, rec);
                        }
                    } else if (pruneDead) {
                        Entity ent = findEntity(server, uuid, rec.worldId);
                        if (ent == null || !ent.isAlive()) {
                            ENTITY_ANIMS.remove(uuid, rec);
                        }
                    }
                } else if (pruneDead && rec.finishFired) {
                    Entity ent = findEntity(server, uuid, rec.worldId);
                    if (ent == null || !ent.isAlive()) {
                        ENTITY_ANIMS.remove(uuid, rec);
                    }
                }
            }
        }

        // 3. GeckoLib Blocks
        if (!BLOCK_ANIMS.isEmpty()) {
            for (Map.Entry<String, ActiveRecord> entry : BLOCK_ANIMS.entrySet()) {
                String key = entry.getKey();
                ActiveRecord rec = entry.getValue();
                if (rec == null || rec.explicitlyStopped) continue;
                if (!rec.finishFired && rec.isTimelineFinished(now)) {
                    rec.finishFired = true;
                    ServerLevel level = findLevel(server, rec.worldId);
                    BlockPos pos = new BlockPos(rec.bx, rec.by, rec.bz);
                    String blockId = rec.targetId != null ? rec.targetId : "minecraft:air";
                    if (level != null && level.isLoaded(pos)) {
                        blockId = Bindings.Snapshot.logicalBlockId(level.getBlockState(pos).getBlock());
                    }
                    fireGeoBlockAnimEvent(ScriptEvent.GEO_BLOCK_ANIM_FINISH, server, rec.worldId, pos, blockId, rec, now);
                } else if (rec.isStillPlaying(now)) {
                    rec.elapsedTicks++;
                    if (listenBlockTick || pruneDead) {
                        ServerLevel level = findLevel(server, rec.worldId);
                        BlockPos pos = new BlockPos(rec.bx, rec.by, rec.bz);
                        if (level != null && level.isLoaded(pos)) {
                            String curBlockId = Bindings.Snapshot.logicalBlockId(level.getBlockState(pos).getBlock());
                            if (rec.targetId != null && !curBlockId.equalsIgnoreCase(rec.targetId)) {
                                BLOCK_ANIMS.remove(key, rec);
                                continue;
                            }
                            if (listenBlockTick) {
                                fireGeoBlockAnimEvent(ScriptEvent.GEO_BLOCK_ANIM_TICK, server, rec.worldId, pos, curBlockId, rec, now);
                            }
                        }
                    }
                }
            }
        }

        // 4. GeckoLib Items
        if (!ITEM_ANIMS.isEmpty()) {
            for (Map.Entry<String, ActiveRecord> entry : ITEM_ANIMS.entrySet()) {
                ActiveRecord rec = entry.getValue();
                if (rec == null || rec.explicitlyStopped) continue;
                if (!rec.finishFired && rec.isTimelineFinished(now)) {
                    rec.finishFired = true;
                    ServerPlayer player = rec.ownerUuid != null ? server.getPlayerList().getPlayer(rec.ownerUuid) : null;
                    if (player != null) {
                        fireGeoItemAnimEvent(ScriptEvent.GEO_ITEM_ANIM_FINISH, player, rec, now);
                    }
                } else if (rec.isStillPlaying(now)) {
                    rec.elapsedTicks++;
                    if (listenItemTick) {
                        ServerPlayer player = rec.ownerUuid != null ? server.getPlayerList().getPlayer(rec.ownerUuid) : null;
                        if (player != null) {
                            fireGeoItemAnimEvent(ScriptEvent.GEO_ITEM_ANIM_TICK, player, rec, now);
                        }
                    }
                }
            }
        }

        // 5. GeckoLib Props (attach prop ... animation "...")
        if (!PROP_ANIMS.isEmpty()) {
            for (Map.Entry<String, ActiveRecord> entry : PROP_ANIMS.entrySet()) {
                String key = entry.getKey();
                ActiveRecord rec = entry.getValue();
                if (rec == null || rec.explicitlyStopped) continue;
                if (!rec.finishFired && rec.isTimelineFinished(now)) {
                    rec.finishFired = true;
                    Entity owner = resolvePropOwner(server, rec.ownerUuid, rec.worldId);
                    if (owner != null && owner.isAlive()) {
                        fireGeoPropAnimEvent(ScriptEvent.GEO_PROP_ANIM_FINISH, server, owner, rec, now);
                    } else {
                        PROP_ANIMS.remove(key, rec);
                    }
                } else if (rec.isStillPlaying(now)) {
                    rec.elapsedTicks++;
                    if (listenPropTick) {
                        Entity owner = resolvePropOwner(server, rec.ownerUuid, rec.worldId);
                        if (owner != null && owner.isAlive()) {
                            fireGeoPropAnimEvent(ScriptEvent.GEO_PROP_ANIM_TICK, server, owner, rec, now);
                        } else if (pruneDead) {
                            PROP_ANIMS.remove(key, rec);
                        }
                    } else if (pruneDead) {
                        Entity owner = resolvePropOwner(server, rec.ownerUuid, rec.worldId);
                        if (owner == null || !owner.isAlive()) {
                            PROP_ANIMS.remove(key, rec);
                        }
                    }
                } else if (pruneDead && rec.finishFired) {
                    Entity owner = resolvePropOwner(server, rec.ownerUuid, rec.worldId);
                    if (owner == null || !owner.isAlive()) {
                        PROP_ANIMS.remove(key, rec);
                    }
                }
            }
        }
    }

    // =========================================================================
    // 1. PlayerAnimatorAPI (игроки)
    // =========================================================================

    // Keep the provisional state visible to start handlers. A nested play/stop wins.
    private static <K> boolean commitStart(Map<K, ActiveRecord> states, K key,
                                           ActiveRecord previous, ActiveRecord pending, boolean accepted) {
        if (states.get(key) != pending) return false;
        if (accepted) return true;
        if (previous == null) states.remove(key, pending);
        else states.replace(key, pending, previous);
        return false;
    }

    public static boolean onPlayerPlay(ServerPlayer player, String animId, float speed) {
        if (player == null || animId == null || animId.isBlank()) return true;
        ActiveRecord previous = PLAYER_ANIMS.get(player.getUUID());
        ActiveRecord rec = putPlayerRecord(player.getUUID(), animId, speed);
        if (rec == null) return true;
        return commitStart(PLAYER_ANIMS, player.getUUID(), previous, rec,
                firePlayerAnimEvent(ScriptEvent.PLAYER_ANIM_START, player, rec, rec.startMs));
    }

    public static void onPlayerPlay(UUID uuid, String animId, float speed) {
        if (uuid == null || animId == null || animId.isBlank()) return;
        putPlayerRecord(uuid, animId, speed);
    }

    @Nullable
    private static ActiveRecord putPlayerRecord(UUID uuid, String animId, float speed) {
        String clean = animId.strip();
        if (clean.isEmpty()) return null;
        AnimMeta meta = readPlayerAnimMeta(clean);
        long dur = meta != null ? meta.durationMs : 2000L;
        boolean loop = meta != null && meta.loop;
        boolean hold = meta != null && meta.holdLast;
        String next = meta != null ? meta.nextAnim : "";
        ActiveRecord rec = new ActiveRecord(clean, System.currentTimeMillis(), dur, loop, hold,
                Math.max(0.05f, speed), next, false, false, uuid, null, 0, 0, 0, null, false);
        PLAYER_ANIMS.put(uuid, rec);
        return rec;
    }

    public static void onPlayerStop(UUID uuid) {
        if (uuid == null) return;
        ActiveRecord prev = PLAYER_ANIMS.get(uuid);
        if (prev != null) {
            PLAYER_ANIMS.put(uuid, prev.stoppedCopy());
        }
    }

    @Nullable
    private static ActiveRecord resolvePlayerRecord(UUID uuid) {
        ActiveRecord rec = PLAYER_ANIMS.get(uuid);
        if (rec == null) return null;
        long now = System.currentTimeMillis();
        // Если есть переход nextAnimation и текущая уже закончилась до очередного тика
        if (!rec.explicitlyStopped && !rec.loop && rec.durationMs > 0L && !rec.nextAnim.isEmpty() && rec.finishFired) {
            long scaled = rec.scaledDurationMs();
            if ((now - rec.startMs) >= scaled) {
                AnimMeta nextMeta = readPlayerAnimMeta(rec.nextAnim);
                long ndur = nextMeta != null ? nextMeta.durationMs : 2000L;
                boolean nloop = nextMeta != null && nextMeta.loop;
                boolean nhold = nextMeta != null && nextMeta.holdLast;
                String nnext = nextMeta != null ? nextMeta.nextAnim : "";
                ActiveRecord nextRec = new ActiveRecord(rec.nextAnim, rec.startMs + scaled, ndur, nloop, nhold,
                        rec.speed, nnext, false, false, uuid, null, 0, 0, 0, null, false);
                PLAYER_ANIMS.put(uuid, nextRec);
                return nextRec;
            }
        }
        return rec;
    }

    public static boolean isPlayerPlaying(UUID uuid, @Nullable String wantId) {
        ActiveRecord rec = resolvePlayerRecord(uuid);
        if (rec == null) return false;
        if (!rec.isStillPlaying(System.currentTimeMillis())) return false;
        return matchesAnimId(rec.animId, wantId);
    }

    public static boolean hasPlayerStarted(UUID uuid, @Nullable String wantId) {
        ActiveRecord rec = resolvePlayerRecord(uuid);
        if (rec == null || rec.animId.isEmpty()) return false;
        return matchesAnimId(rec.animId, wantId);
    }

    public static boolean hasPlayerFinished(UUID uuid, @Nullable String wantId) {
        ActiveRecord rec = resolvePlayerRecord(uuid);
        if (rec == null || rec.animId.isEmpty()) return false;
        if (!rec.isFinished(System.currentTimeMillis())) return false;
        return matchesAnimId(rec.animId, wantId);
    }

    public static String currentPlayerAnim(UUID uuid) {
        ActiveRecord rec = resolvePlayerRecord(uuid);
        if (rec == null || !rec.isStillPlaying(System.currentTimeMillis())) return "none";
        return rec.animId;
    }

    public static boolean playerAnimExists(String animId) {
        if (animId == null || animId.isBlank()) return false;
        return findPlayerAnimFile(animId.strip()) != null;
    }

    // =========================================================================
    // 2. GeckoLib Entity / Mob
    // =========================================================================

    public static boolean onGeoEntityPlay(ScriptGeoEntity geo, String animName, int loopMode, float speed) {
        if (geo == null || animName == null || animName.isBlank()) return true;
        String clean = animName.strip();
        AnimMeta meta = readGeoAnimMeta(geo.getAnimFilePath(), clean);
        boolean loop = (loopMode == 1) || (loopMode < 0 && meta != null && meta.loop);
        boolean hold = (loopMode == 2) || (loopMode <= 0 && meta != null && meta.holdLast);
        long dur = meta != null ? meta.durationMs : 1500L;
        String worldId = geo.level().dimension().location().toString();
        String defId = geo.getDefId().isEmpty() ? "scriptcraft:geo_entity" : geo.getDefId();
        ActiveRecord rec = new ActiveRecord(clean, System.currentTimeMillis(), dur, loop, hold,
                Math.max(0.05f, speed), "", false, false,
                geo.getUUID(), worldId, geo.getBlockX(), geo.getBlockY(), geo.getBlockZ(), defId, false);
        ActiveRecord previous = ENTITY_ANIMS.put(geo.getUUID(), rec);
        MinecraftServer srv = geo.getServer();
        return commitStart(ENTITY_ANIMS, geo.getUUID(), previous, rec,
                srv == null || fireGeoEntityAnimEvent(ScriptEvent.GEO_ENTITY_ANIM_START, srv, geo, rec, rec.startMs));
    }

    public static void onGeoEntityPlay(UUID uuid, String animFile, String animName, int loopMode, float speed) {
        if (uuid == null || animName == null || animName.isBlank()) return;
        String clean = animName.strip();
        AnimMeta meta = readGeoAnimMeta(animFile, clean);
        boolean loop = (loopMode == 1) || (loopMode < 0 && meta != null && meta.loop);
        boolean hold = (loopMode == 2) || (loopMode <= 0 && meta != null && meta.holdLast);
        long dur = meta != null ? meta.durationMs : 1500L;
        ENTITY_ANIMS.put(uuid, new ActiveRecord(clean, System.currentTimeMillis(), dur, loop, hold,
                Math.max(0.05f, speed), "", false, false, uuid, null, 0, 0, 0, null, false));
    }

    public static void onGeoEntityStop(UUID uuid) {
        if (uuid == null) return;
        ActiveRecord prev = ENTITY_ANIMS.get(uuid);
        if (prev != null) {
            ENTITY_ANIMS.put(uuid, prev.stoppedCopy());
        }
    }

    public static boolean isGeoEntityPlaying(Entity e, @Nullable String wantName) {
        if (!(e instanceof ScriptGeoEntity geo)) return false;
        ActiveRecord rec = ENTITY_ANIMS.get(geo.getUUID());
        if (rec != null) {
            return rec.isStillPlaying(System.currentTimeMillis()) && matchesAnimId(rec.animId, wantName);
        }
        String act = geo.getActiveAnim();
        if (act != null && !act.isEmpty()) {
            return matchesAnimId(act, wantName);
        }
        return false;
    }

    public static boolean hasGeoEntityStarted(Entity e, @Nullable String wantName) {
        if (!(e instanceof ScriptGeoEntity geo)) return false;
        ActiveRecord rec = ENTITY_ANIMS.get(geo.getUUID());
        if (rec != null && !rec.animId.isEmpty()) {
            return matchesAnimId(rec.animId, wantName);
        }
        String act = geo.getActiveAnim();
        if (act != null && !act.isEmpty()) {
            return matchesAnimId(act, wantName);
        }
        return false;
    }

    public static boolean hasGeoEntityFinished(Entity e, @Nullable String wantName) {
        if (!(e instanceof ScriptGeoEntity geo)) return false;
        ActiveRecord rec = ENTITY_ANIMS.get(geo.getUUID());
        if (rec == null || rec.animId.isEmpty()) return false;
        return rec.isFinished(System.currentTimeMillis()) && matchesAnimId(rec.animId, wantName);
    }

    public static boolean geoEntityHasAnimation(Entity e, String animName) {
        if (!(e instanceof ScriptGeoEntity geo) || animName == null || animName.isBlank()) return false;
        String want = animName.strip();
        if (readGeoAnimMeta(geo.getAnimFilePath(), want) != null) return true;
        return want.equalsIgnoreCase(geo.getIdleAnim())
                || want.equalsIgnoreCase(geo.getWalkAnim())
                || want.equalsIgnoreCase(geo.getAttackAnim())
                || want.equalsIgnoreCase(geo.getDeathAnim());
    }

    public static String currentGeoEntityAnim(Entity e) {
        if (!(e instanceof ScriptGeoEntity geo)) return "none";
        ActiveRecord rec = ENTITY_ANIMS.get(geo.getUUID());
        if (rec != null && rec.isStillPlaying(System.currentTimeMillis())) {
            return rec.animId;
        }
        if (geo.getActiveAnim() != null && !geo.getActiveAnim().isEmpty()) {
            return geo.getActiveAnim();
        }
        return "none";
    }

    // =========================================================================
    // 3. GeckoLib Block
    // =========================================================================

    private static String blockKey(ServerLevel level, BlockPos pos) {
        return level.dimension().location() + ":" + pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    @Nullable
    private static BlockDefinition findBlockDef(ServerLevel level, BlockPos pos) {
        String id = Bindings.Snapshot.logicalBlockId(level.getBlockState(pos).getBlock());
        for (BlockDefinition bd : ScriptLoader.getProgram().blocks()) {
            if (bd.id().equalsIgnoreCase(id)) {
                return bd;
            }
        }
        return null;
    }

    public static boolean onGeoBlockPlay(ServerLevel level, BlockPos pos, String animName, int loopMode, float speed) {
        if (level == null || pos == null) return true;
        String key = blockKey(level, pos);
        if (animName == null || animName.isBlank()) {
            ActiveRecord prev = BLOCK_ANIMS.get(key);
            if (prev != null) {
                BLOCK_ANIMS.put(key, prev.stoppedCopy());
            }
            return true;
        }
        String clean = animName.strip();
        String blockId = Bindings.Snapshot.logicalBlockId(level.getBlockState(pos).getBlock());
        BlockDefinition def = findBlockDef(level, pos);
        String animFile = def != null ? def.geoAnimation() : "";
        AnimMeta meta = readGeoAnimMeta(animFile, clean);
        boolean loop = (loopMode == 1) || (loopMode < 0 && meta != null && meta.loop);
        boolean hold = (loopMode == 2) || (loopMode <= 0 && meta != null && meta.holdLast);
        long dur = meta != null ? meta.durationMs : 1500L;
        String worldId = level.dimension().location().toString();
        ActiveRecord rec = new ActiveRecord(clean, System.currentTimeMillis(), dur, loop, hold,
                Math.max(0.05f, speed), "", false, false,
                null, worldId, pos.getX(), pos.getY(), pos.getZ(), blockId, false);
        ActiveRecord previous = BLOCK_ANIMS.put(key, rec);
        return commitStart(BLOCK_ANIMS, key, previous, rec,
                fireGeoBlockAnimEvent(ScriptEvent.GEO_BLOCK_ANIM_START, level.getServer(), worldId, pos, blockId, rec, rec.startMs));
    }

    public static boolean isGeoBlockPlaying(ServerLevel level, BlockPos pos, @Nullable String wantName) {
        if (level == null || pos == null) return false;
        ActiveRecord rec = BLOCK_ANIMS.get(blockKey(level, pos));
        if (rec != null) {
            return rec.isStillPlaying(System.currentTimeMillis()) && matchesAnimId(rec.animId, wantName);
        }
        if (level.getBlockEntity(pos) instanceof ScriptBlockEntity sbe) {
            String act = sbe.activeAnim();
            if (act != null && !act.isEmpty()) {
                return matchesAnimId(act, wantName);
            }
        }
        return false;
    }

    public static boolean hasGeoBlockStarted(ServerLevel level, BlockPos pos, @Nullable String wantName) {
        if (level == null || pos == null) return false;
        ActiveRecord rec = BLOCK_ANIMS.get(blockKey(level, pos));
        if (rec != null && !rec.animId.isEmpty()) {
            return matchesAnimId(rec.animId, wantName);
        }
        if (level.getBlockEntity(pos) instanceof ScriptBlockEntity sbe) {
            String act = sbe.activeAnim();
            if (act != null && !act.isEmpty()) {
                return matchesAnimId(act, wantName);
            }
        }
        return false;
    }

    public static boolean hasGeoBlockFinished(ServerLevel level, BlockPos pos, @Nullable String wantName) {
        if (level == null || pos == null) return false;
        ActiveRecord rec = BLOCK_ANIMS.get(blockKey(level, pos));
        if (rec == null || rec.animId.isEmpty()) return false;
        return rec.isFinished(System.currentTimeMillis()) && matchesAnimId(rec.animId, wantName);
    }

    public static boolean geoBlockHasAnimation(ServerLevel level, BlockPos pos, String animName) {
        if (level == null || pos == null || animName == null || animName.isBlank()) return false;
        BlockDefinition def = findBlockDef(level, pos);
        if (def == null) return false;
        if (readGeoAnimMeta(def.geoAnimation(), animName) != null) return true;
        return def.idleAnimation() != null && def.idleAnimation().equalsIgnoreCase(animName.strip());
    }

    public static String currentGeoBlockAnim(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) return "none";
        ActiveRecord rec = BLOCK_ANIMS.get(blockKey(level, pos));
        if (rec != null && rec.isStillPlaying(System.currentTimeMillis())) return rec.animId;
        if (level.getBlockEntity(pos) instanceof ScriptBlockEntity sbe && sbe.activeAnim() != null && !sbe.activeAnim().isEmpty()) {
            return sbe.activeAnim();
        }
        return "none";
    }

    // =========================================================================
    // 4. GeckoLib Item (в руках игрока)
    // =========================================================================

    @Nullable
    private static ItemDefinition findItemDef(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        String id = Bindings.Snapshot.logicalItemId(stack.getItem());
        for (ItemDefinition def : ScriptLoader.getProgram().items()) {
            if (def.id().equalsIgnoreCase(id)) {
                return def;
            }
        }
        return null;
    }

    public static boolean onGeoItemPlay(ServerPlayer player, boolean offhand, String animName, int loopMode, float speed) {
        if (player == null) return true;
        String key = player.getUUID() + (offhand ? ":off" : ":main");
        if (animName == null || animName.isBlank()) {
            ActiveRecord prev = ITEM_ANIMS.get(key);
            if (prev != null) {
                ITEM_ANIMS.put(key, prev.stoppedCopy());
            }
            return true;
        }
        String clean = animName.strip();
        ItemStack stack = offhand ? player.getOffhandItem() : player.getMainHandItem();
        String itemId = stack.isEmpty() ? "minecraft:air" : Bindings.Snapshot.logicalItemId(stack.getItem());
        ItemDefinition def = findItemDef(stack);
        String animFile = def != null ? def.geoAnimation() : "";
        AnimMeta meta = readGeoAnimMeta(animFile, clean);
        boolean loop = (loopMode == 1) || (loopMode < 0 && meta != null && meta.loop);
        boolean hold = (loopMode == 2) || (loopMode <= 0 && meta != null && meta.holdLast);
        long dur = meta != null ? meta.durationMs : 1200L;
        ActiveRecord rec = new ActiveRecord(clean, System.currentTimeMillis(), dur, loop, hold,
                Math.max(0.05f, speed), "", false, false,
                player.getUUID(), null, 0, 0, 0, itemId, offhand);
        ActiveRecord previous = ITEM_ANIMS.put(key, rec);
        return commitStart(ITEM_ANIMS, key, previous, rec,
                fireGeoItemAnimEvent(ScriptEvent.GEO_ITEM_ANIM_START, player, rec, rec.startMs));
    }

    public static boolean isGeoItemPlaying(ServerPlayer player, boolean offhand, @Nullable String wantName) {
        if (player == null) return false;
        ActiveRecord rec = ITEM_ANIMS.get(player.getUUID() + (offhand ? ":off" : ":main"));
        if (rec == null) return false;
        return rec.isStillPlaying(System.currentTimeMillis()) && matchesAnimId(rec.animId, wantName);
    }

    public static boolean hasGeoItemStarted(ServerPlayer player, boolean offhand, @Nullable String wantName) {
        if (player == null) return false;
        ActiveRecord rec = ITEM_ANIMS.get(player.getUUID() + (offhand ? ":off" : ":main"));
        if (rec == null || rec.animId.isEmpty()) return false;
        return matchesAnimId(rec.animId, wantName);
    }

    public static boolean hasGeoItemFinished(ServerPlayer player, boolean offhand, @Nullable String wantName) {
        if (player == null) return false;
        ActiveRecord rec = ITEM_ANIMS.get(player.getUUID() + (offhand ? ":off" : ":main"));
        if (rec == null || rec.animId.isEmpty()) return false;
        return rec.isFinished(System.currentTimeMillis()) && matchesAnimId(rec.animId, wantName);
    }

    public static boolean geoItemHasAnimation(ServerPlayer player, boolean offhand, String animName) {
        if (player == null || animName == null || animName.isBlank()) return false;
        ItemStack stack = offhand ? player.getOffhandItem() : player.getMainHandItem();
        ItemDefinition def = findItemDef(stack);
        if (def == null) return false;
        if (readGeoAnimMeta(def.geoAnimation(), animName) != null) return true;
        String w = animName.strip();
        return (def.idleAnimation() != null && def.idleAnimation().equalsIgnoreCase(w))
                || (def.holdGeoAnim() != null && def.holdGeoAnim().equalsIgnoreCase(w))
                || (def.releaseGeoAnim() != null && def.releaseGeoAnim().equalsIgnoreCase(w));
    }

    public static String currentGeoItemAnim(ServerPlayer player, boolean offhand) {
        if (player == null) return "none";
        ActiveRecord rec = ITEM_ANIMS.get(player.getUUID() + (offhand ? ":off" : ":main"));
        if (rec == null || !rec.isStillPlaying(System.currentTimeMillis())) return "none";
        return rec.animId;
    }

    // =========================================================================
    // 5. GeckoLib Props (attach prop ... animation "...")
    // =========================================================================

    private static String propKey(UUID targetUuid, String slotId) {
        String s = slotId == null || slotId.isBlank() ? "default" : slotId.strip().toLowerCase(Locale.ROOT);
        return targetUuid + ":" + s;
    }

    @Nullable
    private static Entity resolvePropOwner(@Nullable MinecraftServer server, @Nullable UUID uuid, @Nullable String preferredWorld) {
        if (server == null || uuid == null) return null;
        ServerPlayer sp = server.getPlayerList().getPlayer(uuid);
        if (sp != null) return sp;
        return findEntity(server, uuid, preferredWorld);
    }

    public static boolean onGeoPropPlay(@Nullable MinecraftServer server, UUID targetUuid, PropManager.PropSpec spec) {
        if (targetUuid == null || spec == null || spec.animation().isBlank()) return true;
        String clean = spec.animation().strip();
        String slot = spec.slotId().isBlank() ? "default" : spec.slotId().strip().toLowerCase(Locale.ROOT);
        String key = propKey(targetUuid, slot);
        String animFile = spec.animFile().isBlank() ? spec.modelOrItem() : spec.animFile();
        AnimMeta meta = readGeoAnimMeta(animFile, clean);
        boolean paused = spec.animSpeed() <= 0.001f;
        boolean loop = paused || switch (spec.animMode()) {
            case "loop" -> true;
            case "once", "hold" -> false;
            default -> meta != null && meta.loop;
        };
        boolean hold = !paused && switch (spec.animMode()) {
            case "hold" -> true;
            case "loop", "once" -> false;
            default -> meta != null && meta.holdLast;
        };
        long dur = meta != null ? meta.durationMs : 1500L;
        float speed = paused ? 0.05f : Math.max(0.05f, spec.animSpeed());
        Entity owner = resolvePropOwner(server, targetUuid, null);
        String worldId = owner != null ? owner.level().dimension().location().toString() : null;
        int bx = owner != null ? owner.getBlockX() : 0;
        int by = owner != null ? owner.getBlockY() : 0;
        int bz = owner != null ? owner.getBlockZ() : 0;
        long now = System.currentTimeMillis();
        ActiveRecord rec = new ActiveRecord(clean, now, dur, loop, hold, speed, "", false, false,
                targetUuid, worldId, bx, by, bz, spec.modelOrItem(), false, slot);
        ActiveRecord previous = PROP_ANIMS.put(key, rec);
        if (server == null || owner == null) return true;
        return commitStart(PROP_ANIMS, key, previous, rec,
                fireGeoPropAnimEvent(ScriptEvent.GEO_PROP_ANIM_START, server, owner, rec, now));
    }

    public static void onGeoPropStop(UUID targetUuid, String slotId) {
        if (targetUuid == null) return;
        String key = propKey(targetUuid, slotId);
        ActiveRecord prev = PROP_ANIMS.get(key);
        if (prev != null) {
            PROP_ANIMS.put(key, prev.stoppedCopy());
        }
    }

    public static void onGeoPropClear(UUID targetUuid) {
        if (targetUuid == null) return;
        String prefix = targetUuid + ":";
        PROP_ANIMS.keySet().removeIf(k -> k.startsWith(prefix));
    }

    public static boolean isGeoPropPlaying(UUID targetUuid, String slotId, @Nullable String wantName) {
        if (targetUuid == null) return false;
        ActiveRecord rec = PROP_ANIMS.get(propKey(targetUuid, slotId));
        if (rec == null) return false;
        return rec.isStillPlaying(System.currentTimeMillis()) && matchesAnimId(rec.animId, wantName);
    }

    public static boolean hasGeoPropStarted(UUID targetUuid, String slotId, @Nullable String wantName) {
        if (targetUuid == null) return false;
        ActiveRecord rec = PROP_ANIMS.get(propKey(targetUuid, slotId));
        if (rec == null || rec.animId.isEmpty()) return false;
        return matchesAnimId(rec.animId, wantName);
    }

    public static boolean hasGeoPropFinished(UUID targetUuid, String slotId, @Nullable String wantName) {
        if (targetUuid == null) return false;
        ActiveRecord rec = PROP_ANIMS.get(propKey(targetUuid, slotId));
        if (rec == null || rec.animId.isEmpty()) return false;
        return rec.isFinished(System.currentTimeMillis()) && matchesAnimId(rec.animId, wantName);
    }

    public static boolean geoPropHasAnimation(UUID targetUuid, String slotId, String animName) {
        if (targetUuid == null || animName == null || animName.isBlank()) return false;
        PropManager.PropSpec spec = PropManager.getSpec(targetUuid, slotId);
        if (spec == null || spec.itemMode()) return false;
        String animFile = spec.animFile().isBlank() ? spec.modelOrItem() : spec.animFile();
        if (readGeoAnimMeta(animFile, animName) != null) return true;
        return !spec.animation().isBlank() && matchesAnimId(spec.animation(), animName);
    }

    public static String currentGeoPropAnim(UUID targetUuid, String slotId) {
        if (targetUuid == null) return "none";
        ActiveRecord rec = PROP_ANIMS.get(propKey(targetUuid, slotId));
        if (rec == null || !rec.isStillPlaying(System.currentTimeMillis())) return "none";
        return rec.animId;
    }

    // =========================================================================
    // Отправка событий скриптов (с защитой от бесконечной рекурсии)
    // =========================================================================

    private static void putTimingPlaceholders(Map<String, String> ph, ActiveRecord rec, long nowMs,
                                              boolean isStart, boolean isFinish) {
        long scaledMs = rec.scaledDurationMs();
        long elapsedMs;
        long remainingMs;
        double progress;
        int tickVal;
        if (isStart) {
            elapsedMs = 0L;
            remainingMs = rec.loop ? 0L : scaledMs;
            progress = 0.0;
            tickVal = 0;
        } else if (isFinish) {
            elapsedMs = scaledMs;
            remainingMs = 0L;
            progress = 1.0;
            tickVal = Math.max(1, rec.elapsedTicks);
        } else {
            long rawElapsed = Math.max(0L, nowMs - rec.startMs);
            if (rec.loop) {
                elapsedMs = scaledMs > 0L ? (rawElapsed % scaledMs) : rawElapsed;
                progress = scaledMs > 0L ? (double) elapsedMs / (double) scaledMs : 0.0;
                remainingMs = scaledMs > 0L ? Math.max(0L, scaledMs - elapsedMs) : 0L;
            } else {
                elapsedMs = scaledMs > 0L ? Math.min(rawElapsed, scaledMs) : rawElapsed;
                progress = scaledMs > 0L ? Math.min(1.0, (double) elapsedMs / (double) scaledMs) : 0.0;
                remainingMs = scaledMs > 0L ? Math.max(0L, scaledMs - elapsedMs) : 0L;
            }
            tickVal = rec.elapsedTicks;
        }
        int percent = (int) Math.max(0L, Math.min(100L, Math.round(progress * 100.0)));
        ph.put("animation", rec.animId);
        ph.put("anim", rec.animId);
        ph.put("duration", Expression.toText(scaledMs / 1000.0));
        ph.put("duration_ms", Long.toString(scaledMs));
        ph.put("elapsed", Expression.toText(Math.round(elapsedMs / 10.0) / 100.0));
        ph.put("elapsed_ms", Long.toString(elapsedMs));
        ph.put("remaining", Expression.toText(Math.round(remainingMs / 10.0) / 100.0));
        ph.put("remaining_ms", Long.toString(remainingMs));
        ph.put("progress", Expression.toText(Math.round(progress * 1000.0) / 1000.0));
        ph.put("percent", Integer.toString(percent));
        ph.put("tick", Integer.toString(tickVal));
        ph.put("speed", Expression.toText((double) rec.speed));
        ph.put("loop", Boolean.toString(rec.loop));
    }

    private static boolean fireGuarded(ScriptEvent event, @Nullable MinecraftServer server,
                                    @Nullable ServerPlayer player, Map<String, String> ph) {
        if (server == null) return true;
        if (ScriptLoader.getProgram().eventHandlers(event).isEmpty()) return true;
        int depth = EVENT_DEPTH.get();
        if (depth >= MAX_EVENT_DEPTH) return true;
        EVENT_DEPTH.set(depth + 1);
        try {
            ExecutionContext ctx = ScriptLoader.fireEvent(event, server, player, ph);
            return ctx == null || !ctx.isCancelled();
        } finally {
            EVENT_DEPTH.set(depth);
        }
    }

    private static boolean firePlayerAnimEvent(ScriptEvent event, ServerPlayer player, ActiveRecord rec, long nowMs) {
        Map<String, String> ph = new HashMap<>();
        putTimingPlaceholders(ph, rec, nowMs,
                event == ScriptEvent.PLAYER_ANIM_START, event == ScriptEvent.PLAYER_ANIM_FINISH);
        ph.put("next_animation", rec.nextAnim.isEmpty() ? "none" : rec.nextAnim);
        return fireGuarded(event, player.getServer(), player, ph);
    }

    private static boolean fireGeoEntityAnimEvent(ScriptEvent event, MinecraftServer server, Entity entity, ActiveRecord rec, long nowMs) {
        String entType = (entity instanceof ScriptGeoEntity geo && !geo.getDefId().isEmpty())
                ? geo.getDefId()
                : (rec.targetId != null ? rec.targetId : "scriptcraft:geo_entity");
        String uuidStr = entity.getStringUUID();
        Map<String, String> ph = new HashMap<>();
        putTimingPlaceholders(ph, rec, nowMs,
                event == ScriptEvent.GEO_ENTITY_ANIM_START, event == ScriptEvent.GEO_ENTITY_ANIM_FINISH);
        ph.put("event_entity", entType);
        ph.put("event_entity_uuid", uuidStr);
        ph.put("entity", entType);
        ph.put("entity_uuid", uuidStr);
        ph.put("entity_type", entType);
        ph.put("world", entity.level().dimension().location().toString());
        ph.put("x", Expression.toText(entity.getX()));
        ph.put("y", Expression.toText(entity.getY()));
        ph.put("z", Expression.toText(entity.getZ()));
        return fireGuarded(event, server, null, ph);
    }

    private static boolean fireGeoBlockAnimEvent(ScriptEvent event, MinecraftServer server,
                                              @Nullable String worldId, BlockPos pos, String blockId, ActiveRecord rec, long nowMs) {
        Map<String, String> ph = new HashMap<>();
        putTimingPlaceholders(ph, rec, nowMs,
                event == ScriptEvent.GEO_BLOCK_ANIM_START, event == ScriptEvent.GEO_BLOCK_ANIM_FINISH);
        ph.put("block", blockId == null ? "minecraft:air" : blockId);
        ph.put("world", worldId == null ? "minecraft:overworld" : worldId);
        ph.put("x", Integer.toString(pos.getX()));
        ph.put("y", Integer.toString(pos.getY()));
        ph.put("z", Integer.toString(pos.getZ()));
        return fireGuarded(event, server, null, ph);
    }

    private static boolean fireGeoItemAnimEvent(ScriptEvent event, ServerPlayer player, ActiveRecord rec, long nowMs) {
        String itemId = rec.targetId != null ? rec.targetId : "minecraft:air";
        Map<String, String> ph = new HashMap<>();
        putTimingPlaceholders(ph, rec, nowMs,
                event == ScriptEvent.GEO_ITEM_ANIM_START, event == ScriptEvent.GEO_ITEM_ANIM_FINISH);
        ph.put("item", itemId);
        ph.put("hand", rec.offhand ? "offhand" : "mainhand");
        return fireGuarded(event, player.getServer(), player, ph);
    }

    private static boolean fireGeoPropAnimEvent(ScriptEvent event, MinecraftServer server, Entity owner, ActiveRecord rec, long nowMs) {
        ServerPlayer sp = owner instanceof ServerPlayer p ? p : null;
        String slot = rec.extraId != null ? rec.extraId : "default";
        String model = rec.targetId != null ? rec.targetId : "";
        String entName = sp != null ? sp.getGameProfile().getName() : owner.getType().toShortString();
        String uuidStr = owner.getStringUUID();
        Map<String, String> ph = new HashMap<>();
        putTimingPlaceholders(ph, rec, nowMs,
                event == ScriptEvent.GEO_PROP_ANIM_START, event == ScriptEvent.GEO_PROP_ANIM_FINISH);
        ph.put("prop", slot);
        ph.put("slot", slot);
        ph.put("model", model);
        ph.put("event_entity", entName);
        ph.put("event_entity_uuid", uuidStr);
        ph.put("entity", entName);
        ph.put("entity_uuid", uuidStr);
        ph.put("world", owner.level().dimension().location().toString());
        ph.put("x", Expression.toText(owner.getX()));
        ph.put("y", Expression.toText(owner.getY()));
        ph.put("z", Expression.toText(owner.getZ()));
        return fireGuarded(event, server, sp, ph);
    }

    @Nullable
    private static ServerLevel findLevel(MinecraftServer server, @Nullable String worldId) {
        if (worldId == null || worldId.isEmpty()) return server.overworld();
        ResourceLocation rl = ResourceLocation.tryParse(worldId);
        if (rl != null) {
            for (ServerLevel lvl : server.getAllLevels()) {
                if (lvl.dimension().location().equals(rl)) {
                    return lvl;
                }
            }
        }
        return server.overworld();
    }

    @Nullable
    private static Entity findEntity(MinecraftServer server, UUID uuid, @Nullable String preferredWorld) {
        if (preferredWorld != null) {
            ServerLevel pref = findLevel(server, preferredWorld);
            if (pref != null) {
                Entity e = pref.getEntity(uuid);
                if (e != null) return e;
            }
        }
        for (ServerLevel lvl : server.getAllLevels()) {
            Entity e = lvl.getEntity(uuid);
            if (e != null) return e;
        }
        return null;
    }

    // =========================================================================
    // Вспомогательный разбор JSON файлов анимаций (кэшируемый по mtime, регистронезависимый)
    // =========================================================================

    private static boolean matchesAnimId(String actual, @Nullable String want) {
        if (want == null || want.isBlank() || "*".equals(want)) return true;
        String a = actual.strip().toLowerCase(Locale.ROOT);
        String w = want.strip().toLowerCase(Locale.ROOT);
        if (a.equals(w)) return true;
        // "scriptcraft:wave" совпадает с "wave"
        String aShort = a.contains(":") ? a.substring(a.indexOf(':') + 1) : a;
        String wShort = w.contains(":") ? w.substring(w.indexOf(':') + 1) : w;
        return aShort.equals(wShort);
    }

    @Nullable
    private static Path findPlayerAnimFile(String animId) {
        Path resRoot = ModPaths.resources();
        if (resRoot == null || !Files.isDirectory(resRoot)) return null;
        String clean = animId.strip().replace('\\', '/').toLowerCase(Locale.ROOT);
        if (clean.endsWith(".json")) clean = clean.substring(0, clean.length() - 5);
        String ns = "scriptcraft";
        String path = clean;
        int colon = clean.indexOf(':');
        if (colon > 0) {
            ns = clean.substring(0, colon);
            path = clean.substring(colon + 1);
        }
        if (path.startsWith("player_animation/")) path = path.substring("player_animation/".length());
        else if (path.startsWith("player_animations/")) path = path.substring("player_animations/".length());

        String[] folders = {"player_animation", "player_animations"};
        for (String folder : folders) {
            Path p = ResourceIndex.resolveCaseInsensitive(resRoot, "assets/" + ns + "/" + folder + "/" + path + ".json");
            if (p != null) return p;
        }
        // Если namespace не был указан явно — поищем по всем assets/*/player_animation[s]
        if (colon < 0) {
            Path assets = resRoot.resolve("assets");
            if (Files.isDirectory(assets)) {
                try (Stream<Path> dirs = Files.list(assets)) {
                    for (Path nsDir : dirs.toList()) {
                        if (!Files.isDirectory(nsDir)) continue;
                        for (String folder : folders) {
                            Path p = ResourceIndex.resolveCaseInsensitive(nsDir, folder + "/" + path + ".json");
                            if (p != null) return p;
                        }
                    }
                } catch (Exception ignored) {
                }
            }
        }
        return null;
    }

    @Nullable
    private static AnimMeta readPlayerAnimMeta(String animId) {
        Path file = findPlayerAnimFile(animId);
        if (file == null) return null;
        String key = file.toString().toLowerCase(Locale.ROOT);
        try {
            long mt = Files.getLastModifiedTime(file).toMillis();
            CachedPlayerAnim cached = PLAYER_FILE_CACHE.get(key);
            if (cached != null && cached.mtime == mt) {
                return cached.meta;
            }
            String txt = Files.readString(file, StandardCharsets.UTF_8);
            JsonObject root = JsonParser.parseString(txt).getAsJsonObject();
            long durMs = 2000L;
            boolean loop = false;
            boolean holdLast = false;
            String nextAnim = "";
            if (root.has("emote") && root.get("emote").isJsonObject()) {
                JsonObject em = root.getAsJsonObject("emote");
                int beginTick = em.has("beginTick") ? Math.max(0, em.get("beginTick").getAsInt()) : 0;
                int endTick = em.has("endTick") ? Math.max(1, em.get("endTick").getAsInt())
                        : (em.has("stopTick") ? Math.max(1, em.get("stopTick").getAsInt()) : 40);
                int stopTick = em.has("stopTick") ? Math.max(endTick, em.get("stopTick").getAsInt()) : endTick;
                int returnTick = em.has("returnTick") ? em.get("returnTick").getAsInt() : 0;
                if (em.has("nextAnimation") && em.get("nextAnimation").isJsonPrimitive()) {
                    nextAnim = em.get("nextAnimation").getAsString().strip();
                }
                int targetEnd = nextAnim.isEmpty() ? stopTick : endTick;
                durMs = Math.max(50L, (long) Math.max(1, targetEnd - beginTick) * 50L);

                if (em.has("loopMode") && em.get("loopMode").isJsonPrimitive()) {
                    String lm = em.get("loopMode").getAsString().trim().toUpperCase(Locale.ROOT);
                    if ("LOOP".equals(lm) || "TRUE".equals(lm) || "REPEAT".equals(lm)) {
                        loop = true;
                    } else if ("HOLD_LAST".equals(lm) || "HOLD_ON_LAST_FRAME".equals(lm) || "HOLD".equals(lm)) {
                        holdLast = true;
                    }
                } else if (em.has("isLoop") && em.get("isLoop").isJsonPrimitive()
                        && "true".equalsIgnoreCase(em.get("isLoop").getAsString())) {
                    if (returnTick >= endTick) {
                        holdLast = true;
                    } else {
                        loop = true;
                    }
                }
            } else if (root.has("animations") && root.get("animations").isJsonObject()) {
                JsonObject anims = root.getAsJsonObject("animations");
                for (Map.Entry<String, JsonElement> e : anims.entrySet()) {
                    if (e.getValue().isJsonObject()) {
                        JsonObject ao = e.getValue().getAsJsonObject();
                        if (ao.has("animation_length")) {
                            durMs = Math.max(50L, (long) Math.round(ao.get("animation_length").getAsDouble() * 1000.0));
                        }
                        if (ao.has("loop") && ao.get("loop").isJsonPrimitive()) {
                            String lv = ao.get("loop").getAsString().toLowerCase(Locale.ROOT);
                            if ("true".equals(lv)) loop = true;
                            else if ("hold_on_last_frame".equals(lv)) holdLast = true;
                        }
                        break;
                    }
                }
            } else if (root.has("bones") && root.get("bones").isJsonObject()) {
                int beginTick = root.has("beginTick") ? Math.max(0, root.get("beginTick").getAsInt()) : 0;
                int lenTicks = root.has("lengthTicks") ? Math.max(1, root.get("lengthTicks").getAsInt()) : 40;
                durMs = Math.max(50L, (long) Math.max(1, lenTicks - beginTick) * 50L);
                if (root.has("loop") && root.get("loop").isJsonPrimitive()) {
                    String lv = root.get("loop").getAsString().trim().toLowerCase(Locale.ROOT);
                    if ("true".equals(lv) || "loop".equals(lv) || "repeat".equals(lv)) loop = true;
                    else if ("hold_last".equals(lv) || "hold_on_last_frame".equals(lv) || "hold".equals(lv)) holdLast = true;
                }
            }
            AnimMeta meta = new AnimMeta(durMs, loop, holdLast, nextAnim);
            PLAYER_FILE_CACHE.put(key, new CachedPlayerAnim(mt, meta));
            return meta;
        } catch (Exception ignored) {
            return null;
        }
    }

    @Nullable
    private static Path resolveGeoAnimFile(@Nullable String animFileSpec) {
        if (animFileSpec == null || animFileSpec.isBlank()) return null;
        Path resRoot = ModPaths.resources();
        if (resRoot == null || !Files.isDirectory(resRoot)) return null;
        String clean = animFileSpec.strip().replace('\\', '/').toLowerCase(Locale.ROOT);
        String ns = "scriptcraft";
        String rel = clean;
        int colon = clean.indexOf(':');
        if (colon > 0) {
            ns = clean.substring(0, colon);
            rel = clean.substring(colon + 1);
        }
        while (rel.startsWith("/")) rel = rel.substring(1);
        String stem = rel;
        if (stem.startsWith("animations/")) stem = stem.substring("animations/".length());
        if (stem.endsWith(".animation.json")) stem = stem.substring(0, stem.length() - ".animation.json".length());
        else if (stem.endsWith(".json")) stem = stem.substring(0, stem.length() - ".json".length());

        String[] candidates = {
                "assets/" + ns + "/" + rel,
                "assets/" + ns + "/animations/" + stem + ".animation.json",
                "assets/" + ns + "/animations/entity/" + stem + ".animation.json",
                "assets/" + ns + "/animations/item/" + stem + ".animation.json",
                "assets/" + ns + "/animations/block/" + stem + ".animation.json",
                "assets/" + ns + "/animations/armor/" + stem + ".animation.json",
                "assets/" + ns + "/animations/" + stem + ".json",
                "assets/" + ns + "/" + stem + ".animation.json",
                rel
        };
        for (String cand : candidates) {
            Path p = ResourceIndex.resolveCaseInsensitive(resRoot, cand);
            if (p != null) return p;
        }
        return null;
    }

    @Nullable
    private static AnimMeta readGeoAnimMeta(@Nullable String animFileSpec, String animName) {
        Path file = resolveGeoAnimFile(animFileSpec);
        if (file == null || animName == null || animName.isBlank()) return null;
        String key = file.toString().toLowerCase(Locale.ROOT);
        try {
            long mt = Files.getLastModifiedTime(file).toMillis();
            CachedGeoFile cached = GEO_FILE_CACHE.get(key);
            if (cached == null || cached.mtime != mt) {
                Map<String, AnimMeta> map = new HashMap<>();
                String txt = Files.readString(file, StandardCharsets.UTF_8);
                JsonObject root = JsonParser.parseString(txt).getAsJsonObject();
                if (root.has("animations") && root.get("animations").isJsonObject()) {
                    JsonObject anims = root.getAsJsonObject("animations");
                    for (Map.Entry<String, JsonElement> e : anims.entrySet()) {
                        if (!e.getValue().isJsonObject()) continue;
                        JsonObject ao = e.getValue().getAsJsonObject();
                        long durMs = 1000L;
                        if (ao.has("animation_length")) {
                            durMs = Math.max(50L, (long) Math.round(ao.get("animation_length").getAsDouble() * 1000.0));
                        }
                        boolean loop = false;
                        boolean holdLast = false;
                        if (ao.has("loop") && ao.get("loop").isJsonPrimitive()) {
                            String lv = ao.get("loop").getAsString().toLowerCase(Locale.ROOT);
                            if ("true".equals(lv)) loop = true;
                            else if ("hold_on_last_frame".equals(lv)) holdLast = true;
                        }
                        map.put(e.getKey().toLowerCase(Locale.ROOT), new AnimMeta(durMs, loop, holdLast, ""));
                    }
                }
                cached = new CachedGeoFile(mt, map);
                GEO_FILE_CACHE.put(key, cached);
            }
            String low = animName.strip().toLowerCase(Locale.ROOT);
            AnimMeta exact = cached.animations.get(low);
            if (exact != null) return exact;
            for (Map.Entry<String, AnimMeta> e : cached.animations.entrySet()) {
                String k = e.getKey();
                if (k.endsWith("." + low) || k.endsWith("/" + low) || k.endsWith(":" + low)) {
                    return e.getValue();
                }
            }
            return null;
        } catch (Exception ignored) {
            return null;
        }
    }
}
