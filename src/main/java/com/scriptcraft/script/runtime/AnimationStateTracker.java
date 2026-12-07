package com.scriptcraft.script.runtime;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.scriptcraft.ModPaths;
import com.scriptcraft.entity.ScriptGeoEntity;
import com.scriptcraft.registry.Bindings;
import com.scriptcraft.registry.ScriptBlockEntity;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.parser.BlockDefinition;
import com.scriptcraft.script.parser.ItemDefinition;
import net.minecraft.core.BlockPos;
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
 * Серверный трекер состояния анимаций (PlayerAnimator + GeckoLib сущности, блоки и предметы).
 * Позволяет проверять в условиях: существует ли анимация, играет ли сейчас, была ли начата, закончилась ли.
 */
public final class AnimationStateTracker {

    private record AnimMeta(long durationMs, boolean loop, String nextAnim) {
    }

    private record ActiveRecord(String animId, long startMs, long durationMs, boolean loop,
                                float speed, String nextAnim, boolean explicitlyStopped) {
        boolean isStillPlaying(long nowMs) {
            if (explicitlyStopped || animId.isEmpty()) return false;
            if (loop) return true;
            if (durationMs <= 0L) return true;
            long scaled = Math.max(50L, (long) (durationMs / Math.max(0.05f, speed)));
            return (nowMs - startMs) < scaled;
        }

        boolean isFinished(long nowMs) {
            if (animId.isEmpty()) return false;
            if (explicitlyStopped) return true;
            if (loop) return false;
            if (durationMs <= 0L) return false;
            long scaled = Math.max(50L, (long) (durationMs / Math.max(0.05f, speed)));
            return (nowMs - startMs) >= scaled;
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

    private static final Map<String, CachedGeoFile> GEO_FILE_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, CachedPlayerAnim> PLAYER_FILE_CACHE = new ConcurrentHashMap<>();

    private AnimationStateTracker() {
    }

    public static void onPlayerQuit(UUID uuid) {
        PLAYER_ANIMS.remove(uuid);
        ITEM_ANIMS.remove(uuid + ":main");
        ITEM_ANIMS.remove(uuid + ":off");
    }

    public static void onServerStopped() {
        PLAYER_ANIMS.clear();
        ENTITY_ANIMS.clear();
        BLOCK_ANIMS.clear();
        ITEM_ANIMS.clear();
        GEO_FILE_CACHE.clear();
        PLAYER_FILE_CACHE.clear();
    }

    // =========================================================================
    // 1. PlayerAnimator (игроки)
    // =========================================================================

    public static void onPlayerPlay(UUID uuid, String animId, float speed) {
        if (uuid == null || animId == null || animId.isBlank()) return;
        String clean = animId.strip();
        AnimMeta meta = readPlayerAnimMeta(clean);
        long dur = meta != null ? meta.durationMs : 2000L;
        boolean loop = meta != null && meta.loop;
        String next = meta != null ? meta.nextAnim : "";
        PLAYER_ANIMS.put(uuid, new ActiveRecord(clean, System.currentTimeMillis(), dur, loop, Math.max(0.05f, speed), next, false));
    }

    public static void onPlayerStop(UUID uuid) {
        if (uuid == null) return;
        ActiveRecord prev = PLAYER_ANIMS.get(uuid);
        if (prev != null) {
            PLAYER_ANIMS.put(uuid, new ActiveRecord(prev.animId, prev.startMs, prev.durationMs, false, prev.speed, "", true));
        }
    }

    @Nullable
    private static ActiveRecord resolvePlayerRecord(UUID uuid) {
        ActiveRecord rec = PLAYER_ANIMS.get(uuid);
        if (rec == null) return null;
        long now = System.currentTimeMillis();
        // Если есть переход nextAnimation и текущая закончилась — автоматически переводим трекер на следующую
        if (!rec.explicitlyStopped && !rec.loop && rec.durationMs > 0L && !rec.nextAnim.isEmpty()) {
            long scaled = Math.max(50L, (long) (rec.durationMs / Math.max(0.05f, rec.speed)));
            if ((now - rec.startMs) >= scaled) {
                AnimMeta nextMeta = readPlayerAnimMeta(rec.nextAnim);
                long ndur = nextMeta != null ? nextMeta.durationMs : 2000L;
                boolean nloop = nextMeta != null && nextMeta.loop;
                String nnext = nextMeta != null ? nextMeta.nextAnim : "";
                ActiveRecord nextRec = new ActiveRecord(rec.nextAnim, rec.startMs + scaled, ndur, nloop, rec.speed, nnext, false);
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
    // 2. GeckoLib Entity
    // =========================================================================

    public static void onGeoEntityPlay(UUID uuid, String animFile, String animName, int loopMode, float speed) {
        if (uuid == null || animName == null || animName.isBlank()) return;
        AnimMeta meta = readGeoAnimMeta(animFile, animName);
        boolean loop = (loopMode == 1) || (loopMode == 2) || (loopMode < 0 && meta != null && meta.loop);
        long dur = meta != null ? meta.durationMs : 1500L;
        ENTITY_ANIMS.put(uuid, new ActiveRecord(animName.strip(), System.currentTimeMillis(), dur, loop, Math.max(0.05f, speed), "", false));
    }

    public static void onGeoEntityStop(UUID uuid) {
        if (uuid == null) return;
        ActiveRecord prev = ENTITY_ANIMS.get(uuid);
        if (prev != null) {
            ENTITY_ANIMS.put(uuid, new ActiveRecord(prev.animId, prev.startMs, prev.durationMs, false, prev.speed, "", true));
        }
    }

    public static boolean isGeoEntityPlaying(Entity e, @Nullable String wantName) {
        if (e == null) return false;
        ActiveRecord rec = ENTITY_ANIMS.get(e.getUUID());
        if (rec != null) {
            return rec.isStillPlaying(System.currentTimeMillis()) && matchesAnimId(rec.animId, wantName);
        }
        if (e instanceof ScriptGeoEntity geo) {
            String act = geo.getActiveAnim();
            if (act != null && !act.isEmpty()) {
                return matchesAnimId(act, wantName);
            }
        }
        return false;
    }

    public static boolean hasGeoEntityStarted(Entity e, @Nullable String wantName) {
        if (e == null) return false;
        ActiveRecord rec = ENTITY_ANIMS.get(e.getUUID());
        if (rec != null && !rec.animId.isEmpty()) {
            return matchesAnimId(rec.animId, wantName);
        }
        if (e instanceof ScriptGeoEntity geo) {
            String act = geo.getActiveAnim();
            if (act != null && !act.isEmpty()) {
                return matchesAnimId(act, wantName);
            }
        }
        return false;
    }

    public static boolean hasGeoEntityFinished(Entity e, @Nullable String wantName) {
        if (e == null) return false;
        ActiveRecord rec = ENTITY_ANIMS.get(e.getUUID());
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
        if (e == null) return "none";
        ActiveRecord rec = ENTITY_ANIMS.get(e.getUUID());
        if (rec != null && rec.isStillPlaying(System.currentTimeMillis())) {
            return rec.animId;
        }
        if (e instanceof ScriptGeoEntity geo && geo.getActiveAnim() != null && !geo.getActiveAnim().isEmpty()) {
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

    public static void onGeoBlockPlay(ServerLevel level, BlockPos pos, String animName, int loopMode, float speed) {
        if (level == null || pos == null) return;
        String key = blockKey(level, pos);
        if (animName == null || animName.isBlank()) {
            ActiveRecord prev = BLOCK_ANIMS.get(key);
            if (prev != null) {
                BLOCK_ANIMS.put(key, new ActiveRecord(prev.animId, prev.startMs, prev.durationMs, false, prev.speed, "", true));
            }
            return;
        }
        BlockDefinition def = findBlockDef(level, pos);
        String animFile = def != null ? def.geoAnimation() : "";
        AnimMeta meta = readGeoAnimMeta(animFile, animName);
        boolean loop = (loopMode == 1) || (loopMode == 2) || (loopMode < 0 && meta != null && meta.loop);
        long dur = meta != null ? meta.durationMs : 1500L;
        BLOCK_ANIMS.put(key, new ActiveRecord(animName.strip(), System.currentTimeMillis(), dur, loop, Math.max(0.05f, speed), "", false));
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

    public static void onGeoItemPlay(ServerPlayer player, boolean offhand, String animName, int loopMode, float speed) {
        if (player == null) return;
        String key = player.getUUID() + (offhand ? ":off" : ":main");
        if (animName == null || animName.isBlank()) {
            ActiveRecord prev = ITEM_ANIMS.get(key);
            if (prev != null) {
                ITEM_ANIMS.put(key, new ActiveRecord(prev.animId, prev.startMs, prev.durationMs, false, prev.speed, "", true));
            }
            return;
        }
        ItemStack stack = offhand ? player.getOffhandItem() : player.getMainHandItem();
        ItemDefinition def = findItemDef(stack);
        String animFile = def != null ? def.geoAnimation() : "";
        AnimMeta meta = readGeoAnimMeta(animFile, animName);
        boolean loop = (loopMode == 1) || (loopMode == 2) || (loopMode < 0 && meta != null && meta.loop);
        long dur = meta != null ? meta.durationMs : 1200L;
        ITEM_ANIMS.put(key, new ActiveRecord(animName.strip(), System.currentTimeMillis(), dur, loop, Math.max(0.05f, speed), "", false));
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
    // Вспомогательный разбор JSON файлов анимаций (кэшируемый по mtime)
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
        String clean = animId.strip().toLowerCase(Locale.ROOT);
        if (clean.endsWith(".json")) clean = clean.substring(0, clean.length() - 5);
        String ns = "scriptcraft";
        String path = clean;
        int colon = clean.indexOf(':');
        if (colon > 0) {
            ns = clean.substring(0, colon);
            path = clean.substring(colon + 1);
        }
        String[] folders = {"player_animation", "player_animations"};
        for (String folder : folders) {
            Path p = resRoot.resolve("assets").resolve(ns).resolve(folder).resolve(path + ".json");
            if (Files.isRegularFile(p)) return p;
        }
        // Если namespace не был указан явно — поищем по всем assets/*/player_animation[s]
        if (colon < 0) {
            Path assets = resRoot.resolve("assets");
            if (Files.isDirectory(assets)) {
                try (Stream<Path> dirs = Files.list(assets)) {
                    for (Path nsDir : dirs.toList()) {
                        if (!Files.isDirectory(nsDir)) continue;
                        for (String folder : folders) {
                            Path p = nsDir.resolve(folder).resolve(path + ".json");
                            if (Files.isRegularFile(p)) return p;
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
            String nextAnim = "";
            if (root.has("emote") && root.get("emote").isJsonObject()) {
                JsonObject em = root.getAsJsonObject("emote");
                int endTick = em.has("endTick") ? em.get("endTick").getAsInt()
                        : (em.has("stopTick") ? em.get("stopTick").getAsInt() : 40);
                durMs = Math.max(50L, endTick * 50L);
                if (em.has("isLoop") && em.get("isLoop").isJsonPrimitive()) {
                    String lv = em.get("isLoop").getAsString().toLowerCase(Locale.ROOT);
                    loop = "true".equals(lv);
                }
                if (!loop && em.has("returnTick") && em.get("returnTick").getAsInt() >= 0) {
                    loop = true;
                }
                if (em.has("nextAnimation") && em.get("nextAnimation").isJsonPrimitive()) {
                    nextAnim = em.get("nextAnimation").getAsString().strip();
                }
            } else if (root.has("animations") && root.get("animations").isJsonObject()) {
                JsonObject anims = root.getAsJsonObject("animations");
                for (Map.Entry<String, JsonElement> e : anims.entrySet()) {
                    if (e.getValue().isJsonObject()) {
                        JsonObject ao = e.getValue().getAsJsonObject();
                        if (ao.has("animation_length")) {
                            durMs = Math.max(50L, (long) (ao.get("animation_length").getAsDouble() * 1000.0));
                        }
                        if (ao.has("loop") && ao.get("loop").isJsonPrimitive()) {
                            loop = "true".equalsIgnoreCase(ao.get("loop").getAsString());
                        }
                        break;
                    }
                }
            }
            AnimMeta meta = new AnimMeta(durMs, loop, nextAnim);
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
        String clean = animFileSpec.strip().replace('\\', '/');
        String ns = "scriptcraft";
        String rel = clean;
        int colon = clean.indexOf(':');
        if (colon > 0) {
            ns = clean.substring(0, colon);
            rel = clean.substring(colon + 1);
        }
        while (rel.startsWith("/")) rel = rel.substring(1);
        Path[] candidates = new Path[]{
                resRoot.resolve("assets").resolve(ns).resolve(rel),
                resRoot.resolve("assets").resolve(ns).resolve("animations").resolve(rel),
                resRoot.resolve("assets").resolve(ns).resolve("animations").resolve(rel + ".animation.json"),
                resRoot.resolve(rel)
        };
        for (Path p : candidates) {
            if (Files.isRegularFile(p)) return p;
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
                            durMs = Math.max(50L, (long) (ao.get("animation_length").getAsDouble() * 1000.0));
                        }
                        boolean loop = false;
                        if (ao.has("loop") && ao.get("loop").isJsonPrimitive()) {
                            String lv = ao.get("loop").getAsString().toLowerCase(Locale.ROOT);
                            loop = "true".equals(lv) || "hold_on_last_frame".equals(lv);
                        }
                        map.put(e.getKey().toLowerCase(Locale.ROOT), new AnimMeta(durMs, loop, ""));
                    }
                }
                cached = new CachedGeoFile(mt, map);
                GEO_FILE_CACHE.put(key, cached);
            }
            return cached.animations.get(animName.strip().toLowerCase(Locale.ROOT));
        } catch (Exception ignored) {
            return null;
        }
    }
}
