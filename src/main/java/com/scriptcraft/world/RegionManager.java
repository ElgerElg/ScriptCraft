package com.scriptcraft.world;

import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.RegionSyncPacket;
import com.scriptcraft.network.ScriptSoundPacket;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.parser.RegionDefinition;
import com.scriptcraft.script.runtime.ScriptEvent;
import com.scriptcraft.studio.StudioAccess;
import com.scriptcraft.script.runtime.LuckPermsLink;
import com.scriptcraft.util.TextFormat;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Серверный движок 3D-зон / регионов ({@code define region}, v1.4.3):
 * <ul>
 *   <li>быстрый пространственный индекс по чанкам (O(1) поиск по координатам);</li>
 *   <li>WorldGuard-подобные приоритеты и флаги защиты ({@code pvp}, {@code break}, {@code place}, {@code interact},
 *       {@code damage}, {@code fall_damage}, {@code hunger}, {@code mob_spawn}, {@code explosions},
 *       {@code item_drop}, {@code item_pickup}, {@code entry});</li>
 *   <li>отслеживание входа/выхода игроков ({@code on enter region} / {@code on leave region}),
 *       приветствие/прощание, фоновая музыка и выталкивание при {@code entry: false};</li>
 *   <li>синхронизация 3D-границ клиентам для визуализации и свободной 3D-камеры выделения в Studio.</li>
 * </ul>
 */
public final class RegionManager {
    private static final Map<String, RegionDefinition> BY_ID = new LinkedHashMap<>();
    private static final Map<String, Map<Long, List<RegionDefinition>>> CHUNK_GRID = new HashMap<>();
    private static final List<RegionDefinition> GLOBAL_WILDCARD = new ArrayList<>();
    private static final Map<String, Map<String, Boolean>> FLAG_OVERRIDES = new ConcurrentHashMap<>();

    private static final Map<UUID, Set<String>> PLAYER_REGIONS = new HashMap<>();
    private static final Map<UUID, Vec3> LAST_SAFE_POS = new HashMap<>();
    private static final Map<UUID, String> LAST_SAFE_DIM = new HashMap<>();
    private static final Map<UUID, String> ACTIVE_REGION_MUSIC = new HashMap<>();
    private static final Set<UUID> SHOW_BOUNDARIES = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, String> FOCUS_REGION = new ConcurrentHashMap<>();

    private static int tickCounter = 0;

    private RegionManager() {
    }

    public static void apply(@Nullable MinecraftServer server, Collection<RegionDefinition> defs) {
        BY_ID.clear();
        CHUNK_GRID.clear();
        GLOBAL_WILDCARD.clear();

        List<RegionDefinition> sorted = new ArrayList<>(defs);
        sorted.sort(Comparator.comparingInt(RegionDefinition::priority).reversed().thenComparing(RegionDefinition::id));

        for (RegionDefinition def : sorted) {
            BY_ID.put(def.id(), def);
            if (def.isGlobal() || "*".equals(def.world()) || "any".equals(def.world())) {
                GLOBAL_WILDCARD.add(def);
                continue;
            }
            int minCx = def.minChunkX();
            int maxCx = def.maxChunkX();
            int minCz = def.minChunkZ();
            int maxCz = def.maxChunkZ();
            long chunkSpan = (long) (maxCx - minCx + 1) * (long) (maxCz - minCz + 1);
            if (chunkSpan > 4096L) {
                // Огромный регион — держим в общем списке без раздутия сетки чанков
                GLOBAL_WILDCARD.add(def);
            } else {
                Map<Long, List<RegionDefinition>> dimGrid = CHUNK_GRID.computeIfAbsent(def.world(), k -> new HashMap<>());
                for (int cx = minCx; cx <= maxCx; cx++) {
                    for (int cz = minCz; cz <= maxCz; cz++) {
                        long key = chunkKey(cx, cz);
                        dimGrid.computeIfAbsent(key, k -> new ArrayList<>()).add(def);
                    }
                }
            }
        }
        FLAG_OVERRIDES.keySet().retainAll(BY_ID.keySet());

        if (server != null) {
            for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
                syncToPlayer(sp);
                sendAtmosphereForPlayer(sp, regionsAt(sp.level().dimension().location().toString(), sp.getX(), sp.getY(), sp.getZ()));
            }
        }
    }

    public static void onServerStopped() {
        BY_ID.clear();
        CHUNK_GRID.clear();
        GLOBAL_WILDCARD.clear();
        FLAG_OVERRIDES.clear();
        PLAYER_REGIONS.clear();
        LAST_SAFE_POS.clear();
        LAST_SAFE_DIM.clear();
        ACTIVE_REGION_MUSIC.clear();
        SHOW_BOUNDARIES.clear();
        FOCUS_REGION.clear();
        LAST_SENT_ATMO.clear();
        tickCounter = 0;
    }

    public static void onLogin(ServerPlayer player) {
        if (player == null) return;
        syncToPlayer(player);
        String dim = player.level().dimension().location().toString();
        List<RegionDefinition> here = regionsAt(dim, player.getX(), player.getY(), player.getZ());
        Set<String> init = new LinkedHashSet<>();
        for (RegionDefinition r : here) {
            init.add(r.id());
        }
        PLAYER_REGIONS.put(player.getUUID(), init);
        LAST_SAFE_POS.put(player.getUUID(), player.position());
        LAST_SAFE_DIM.put(player.getUUID(), dim);
        sendAtmosphereForPlayer(player, here);
    }

    public static void onRespawn(ServerPlayer player) {
        if (player == null) return;
        UUID id = player.getUUID();
        LAST_SENT_ATMO.remove(id);
        PLAYER_REGIONS.remove(id);
        ACTIVE_REGION_MUSIC.remove(id);
        onLogin(player);
    }

    public static void onQuit(ServerPlayer player) {
        if (player == null) return;
        UUID id = player.getUUID();
        PLAYER_REGIONS.remove(id);
        LAST_SAFE_POS.remove(id);
        LAST_SAFE_DIM.remove(id);
        ACTIVE_REGION_MUSIC.remove(id);
        SHOW_BOUNDARIES.remove(id);
        FOCUS_REGION.remove(id);
        LAST_SENT_ATMO.remove(id);
    }

    public static void syncToPlayer(ServerPlayer player) {
        if (player == null) return;
        boolean show = SHOW_BOUNDARIES.contains(player.getUUID());
        boolean studio = StudioAccess.allow(player);
        if (!show && !studio && BY_ID.isEmpty()) return;
        List<RegionSyncPacket.RegionVisual> list = new ArrayList<>(BY_ID.size());
        if (show || studio) {
            for (RegionDefinition d : BY_ID.values()) {
                if (d.isGlobal()) continue; // не рисуем бесконечную рамку для __global__
                list.add(RegionSyncPacket.RegionVisual.from(d));
            }
        }
        String focus = FOCUS_REGION.getOrDefault(player.getUUID(), "");
        ModNetwork.sendTo(player, new RegionSyncPacket(list, show, focus));
    }

    public static void setBoundariesVisible(ServerPlayer player, boolean visible, @Nullable String focusRegionId) {
        if (player == null) return;
        if (visible) {
            SHOW_BOUNDARIES.add(player.getUUID());
            if (focusRegionId != null && !focusRegionId.isBlank()) {
                FOCUS_REGION.put(player.getUUID(), focusRegionId.strip().toLowerCase(Locale.ROOT));
            } else {
                FOCUS_REGION.remove(player.getUUID());
            }
        } else {
            SHOW_BOUNDARIES.remove(player.getUUID());
            FOCUS_REGION.remove(player.getUUID());
        }
        syncToPlayer(player);
    }

    // ── Пространственные запросы (O(1) по чанку) ─────────────────────────────

    public static Collection<RegionDefinition> all() {
        return BY_ID.values();
    }

    @Nullable
    public static RegionDefinition byId(@Nullable String rawId) {
        if (rawId == null || rawId.isBlank()) return null;
        String clean = rawId.strip().toLowerCase(Locale.ROOT);
        RegionDefinition direct = BY_ID.get(clean);
        if (direct != null) return direct;
        if (!clean.contains(":")) {
            RegionDefinition sc = BY_ID.get("scriptcraft:" + clean);
            if (sc != null) return sc;
            String suf = ":" + clean;
            for (var e : BY_ID.entrySet()) {
                if (e.getKey().endsWith(suf)) return e.getValue();
            }
        }
        return null;
    }

    /** Все регионы в точке, отсортированные по убыванию priority. */
    public static List<RegionDefinition> regionsAt(String dimId, double x, double y, double z) {
        if (BY_ID.isEmpty()) return List.of();
        String normDim = dimId == null ? "minecraft:overworld" : dimId.strip().toLowerCase(Locale.ROOT);
        List<RegionDefinition> out = null;
        Map<Long, List<RegionDefinition>> dimGrid = CHUNK_GRID.get(normDim);
        if (dimGrid != null) {
            int cx = (int) Math.floor(x) >> 4;
            int cz = (int) Math.floor(z) >> 4;
            List<RegionDefinition> bucket = dimGrid.get(chunkKey(cx, cz));
            if (bucket != null) {
                for (RegionDefinition r : bucket) {
                    if (r.contains(x, y, z)) {
                        if (out == null) out = new ArrayList<>(4);
                        out.add(r);
                    }
                }
            }
        }
        if (!GLOBAL_WILDCARD.isEmpty()) {
            for (RegionDefinition r : GLOBAL_WILDCARD) {
                if (r.matchesWorld(normDim) && r.contains(x, y, z)) {
                    if (out == null) out = new ArrayList<>(4);
                    out.add(r);
                }
            }
        }
        if (out == null) return List.of();
        if (out.size() > 1) {
            out.sort(Comparator.comparingInt(RegionDefinition::priority).reversed().thenComparing(RegionDefinition::id));
        }
        return out;
    }

    @Nullable
    public static RegionDefinition topRegionAt(String dimId, double x, double y, double z) {
        List<RegionDefinition> list = regionsAt(dimId, x, y, z);
        return list.isEmpty() ? null : list.get(0);
    }

    public static boolean isInRegion(String dimId, double x, double y, double z, @Nullable String regionId) {
        if (regionId == null || regionId.isBlank()) {
            return !regionsAt(dimId, x, y, z).isEmpty();
        }
        RegionDefinition target = byId(regionId);
        return target != null && target.matchesWorld(dimId) && target.contains(x, y, z);
    }

    // ── Флаги защиты (WorldGuard-логика с приоритетами и bypass_permission) ───

    @Nullable
    public static Boolean effectiveFlag(RegionDefinition region, String rawFlag) {
        String flag = RegionDefinition.normalizeFlag(rawFlag);
        Map<String, Boolean> ov = FLAG_OVERRIDES.get(region.id());
        if (ov != null && ov.containsKey(flag)) {
            return ov.get(flag);
        }
        return region.flags().get(flag);
    }

    public static boolean setRuntimeFlag(String regionId, String rawFlag, boolean allow) {
        RegionDefinition r = byId(regionId);
        if (r == null) return false;
        String flag = RegionDefinition.normalizeFlag(rawFlag);
        FLAG_OVERRIDES.computeIfAbsent(r.id(), k -> new ConcurrentHashMap<>()).put(flag, allow);
        return true;
    }

    public static boolean hasBypass(@Nullable ServerPlayer player, RegionDefinition region) {
        if (player == null) return false;
        if (player.hasPermissions(2)) return true;
        if (!region.bypassPermission().isEmpty() && Boolean.TRUE.equals(LuckPermsLink.check(player, region.bypassPermission()))) {
            return true;
        }
        return false;
    }

    /**
     * Проверяет, разрешено ли действие {@code flag} в точке (x, y, z) измерения {@code dimId}.
     * Берётся наивысший по priority регион, в котором данный флаг явно задан.
     */
    public static boolean isAllowed(@Nullable ServerPlayer actor, String dimId, double x, double y, double z, String rawFlag) {
        List<RegionDefinition> list = regionsAt(dimId, x, y, z);
        if (list.isEmpty()) return true;
        String flag = RegionDefinition.normalizeFlag(rawFlag);
        for (RegionDefinition r : list) {
            Boolean val = effectiveFlag(r, flag);
            if (val != null) {
                if (val) return true;
                return hasBypass(actor, r);
            }
        }
        return true;
    }

    /** Проверяет флаг на конкретном регионе по ID (для условий if region "X" allows "pvp"). */
    public static boolean regionAllows(String regionId, String rawFlag) {
        RegionDefinition r = byId(regionId);
        if (r == null) return true;
        Boolean val = effectiveFlag(r, rawFlag);
        return val == null || val;
    }

    // ── Тик входа/выхода (раз в 4 тика — почти 0% TPS) ───────────────────────

    public static void tick(MinecraftServer server) {
        if (BY_ID.isEmpty() || server == null) return;
        if (++tickCounter < 4) return;
        tickCounter = 0;

        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            UUID uuid = p.getUUID();
            String dim = p.level().dimension().location().toString();
            List<RegionDefinition> current = regionsAt(dim, p.getX(), p.getY(), p.getZ());

            // 1. Проверка entry: false (выталкивание обратно на последнюю безопасную точку)
            RegionDefinition blockedBy = null;
            for (RegionDefinition r : current) {
                Boolean entryVal = effectiveFlag(r, "entry");
                if (Boolean.FALSE.equals(entryVal) && !hasBypass(p, r)) {
                    blockedBy = r;
                    break;
                }
            }
            if (blockedBy != null) {
                Vec3 safe = LAST_SAFE_POS.get(uuid);
                String safeDim = LAST_SAFE_DIM.get(uuid);
                if (safe != null && dim.equals(safeDim)) {
                    p.teleportTo(p.serverLevel(), safe.x, safe.y, safe.z, p.getYRot(), p.getXRot());
                } else {
                    // Мягкий толчок от центра региона наружу
                    double dx = p.getX() - blockedBy.centerX();
                    double dz = p.getZ() - blockedBy.centerZ();
                    double len = Math.max(0.01, Math.hypot(dx, dz));
                    p.setDeltaMovement((dx / len) * 0.55, 0.2, (dz / len) * 0.55);
                    p.hurtMarked = true;
                }
                p.displayClientMessage(TextFormat.format("&cДоступ в зону &f" + blockedBy.displayName() + " &cзапрещён"), true);
                continue;
            }

            Set<String> prev = PLAYER_REGIONS.computeIfAbsent(uuid, k -> new LinkedHashSet<>());
            Set<String> nowIds = new LinkedHashSet<>();
            for (RegionDefinition r : current) nowIds.add(r.id());
            // Check the entire boundary crossing before committing membership, messages or music.
            boolean denied = false;
            for (String id : List.copyOf(prev)) {
                if (nowIds.contains(id)) continue;
                RegionDefinition r = byId(id);
                var ctx = ScriptLoader.fireEvent(ScriptEvent.REGION_LEAVE, p, Map.of(
                        "region", id, "region_name", r == null ? id : r.displayName()));
                if (ctx != null && ctx.isCancelled()) { denied = true; break; }
            }
            if (!denied) for (var r : current) {
                if (prev.contains(r.id())) continue;
                var ctx = ScriptLoader.fireEvent(ScriptEvent.REGION_ENTER, p, Map.of(
                        "region", r.id(), "region_name", r.displayName()));
                if (ctx != null && ctx.isCancelled()) { denied = true; break; }
            }
            if (!dim.equals(p.level().dimension().location().toString())) continue;
            Vec3 safe = LAST_SAFE_POS.get(uuid);
            if (denied && safe != null && dim.equals(LAST_SAFE_DIM.get(uuid))) {
                p.teleportTo(p.serverLevel(), safe.x, safe.y, safe.z, p.getYRot(), p.getXRot());
                p.setDeltaMovement(Vec3.ZERO);
                p.hurtMarked = true;
                continue;
            }
            LAST_SAFE_POS.put(uuid, p.position());
            LAST_SAFE_DIM.put(uuid, dim);

            // 2. Флаг hunger: false — не даём голоду падать внутри зоны
            if (!isAllowed(null, dim, p.getX(), p.getY(), p.getZ(), "hunger")) {
                if (p.getFoodData().getFoodLevel() < 20) {
                    p.getFoodData().setFoodLevel(20);
                }
            }

            for (String id : prev) {
                if (nowIds.contains(id)) continue;
                var r = byId(id);
                if (r != null && !r.farewell().isEmpty())
                    p.displayClientMessage(TextFormat.format(r.farewell()), true);
            }
            for (var r : current) {
                if (!prev.contains(r.id()) && !r.greeting().isEmpty())
                    p.displayClientMessage(TextFormat.format(r.greeting()), true);
            }
            prev.clear();
            prev.addAll(nowIds);

            // 4. Фоновая музыка + плавная атмосфера и пост-обработка экрана (каскад по приоритету, включая __global__)
            sendAtmosphereForPlayer(p, current);
            String wantMusic = "";
            for (RegionDefinition r : current) {
                if (!r.music().isEmpty()) {
                    wantMusic = r.music();
                    break;
                }
            }
            String curMusic = ACTIVE_REGION_MUSIC.getOrDefault(uuid, "");
            if (!wantMusic.equals(curMusic)) {
                if (!curMusic.isEmpty()) {
                    ResourceLocation stopRl = ResourceLocation.tryParse(curMusic.contains(":") ? curMusic : "minecraft:" + curMusic);
                    p.connection.send(new ClientboundStopSoundPacket(stopRl, SoundSource.MUSIC));
                    p.connection.send(new ClientboundStopSoundPacket(stopRl, SoundSource.MASTER));
                }
                if (!wantMusic.isEmpty()) {
                    ResourceLocation playRl = ResourceLocation.tryParse(wantMusic.contains(":") ? wantMusic : "minecraft:" + wantMusic);
                    if (playRl != null) {
                        ModNetwork.sendTo(p, new ScriptSoundPacket(playRl, p.getX(), p.getY(), p.getZ(), -1, 0.7f, 1.0f, 0.7f, false));
                    }
                }
                if (wantMusic.isEmpty()) ACTIVE_REGION_MUSIC.remove(uuid);
                else ACTIVE_REGION_MUSIC.put(uuid, wantMusic);
            }
        }
    }

    private static final Map<UUID, RegionDefinition.Atmosphere> LAST_SENT_ATMO = new ConcurrentHashMap<>();

    /** Каскадно объединяет атмосферу всех перекрывающихся регионов (от наивысшего priority к __global__). */
    public static RegionDefinition.Atmosphere blendAtmosphere(List<RegionDefinition> regionsDesc) {
        if (regionsDesc == null || regionsDesc.isEmpty()) return RegionDefinition.Atmosphere.NONE;
        int fogColor = 0, skyColor = 0, lightTint = 0, vigCol = 0x000000, tintCol = 0;
        float fogStart = -1f, fogEnd = -1f, ambLight = -1f, vig = 0f, blur = 0f, grain = 0f, glitch = 0f, tintA = 0f, trans = -1f;
        String weather = "inherit";
        float shake = 0f, sway = 0f, pulse = 0f, wave = 0f;
        long visTime = -1L;
        for (RegionDefinition r : regionsDesc) {
            RegionDefinition.Atmosphere a = r.atmosphere();
            if (a == null) continue;
            if (fogColor == 0 && a.fogColor() != 0) fogColor = a.fogColor();
            if (fogStart < 0f && a.fogStart() >= 0f) fogStart = a.fogStart();
            if (fogEnd < 0f && a.fogEnd() >= 0f) fogEnd = a.fogEnd();
            if (skyColor == 0 && a.skyColor() != 0) skyColor = a.skyColor();
            if (ambLight < 0f && a.ambientLight() >= 0f) ambLight = a.ambientLight();
            if (lightTint == 0 && a.lightTint() != 0) lightTint = a.lightTint();
            if ("inherit".equals(weather) && a.weather() != null && !"inherit".equals(a.weather())) weather = a.weather();
            if (visTime < 0L && a.visualTime() >= 0L) visTime = a.visualTime();
            if (vig <= 0.001f && a.vignette() > 0.001f) { vig = a.vignette(); vigCol = a.vignetteColor(); }
            if (blur <= 0.001f && a.blur() > 0.001f) blur = a.blur();
            if (grain <= 0.001f && a.grain() > 0.001f) grain = a.grain();
            if (glitch <= 0.001f && a.glitch() > 0.001f) glitch = a.glitch();
            if (shake <= 0.001f && a.shake() > 0.001f) shake = a.shake();
            if (sway <= 0.001f && a.sway() > 0.001f) sway = a.sway();
            if (pulse <= 0.001f && a.pulse() > 0.001f) pulse = a.pulse();
            if (wave <= 0.001f && a.wave() > 0.001f) wave = a.wave();
            if (tintA <= 0.001f && a.tintAlpha() > 0.001f) { tintA = a.tintAlpha(); tintCol = a.colorTint(); }
            if (trans < 0f && a.transitionSec() > 0.05f) trans = a.transitionSec();
        }
        return new RegionDefinition.Atmosphere(fogColor, fogStart, fogEnd, skyColor, ambLight, lightTint,
                weather, visTime, vig, vigCol, blur, grain, glitch, shake, sway, pulse, wave, tintCol, tintA, trans > 0f ? trans : 1.5f);
    }

    private static void sendAtmosphereForPlayer(ServerPlayer p, List<RegionDefinition> current) {
        if (p == null) return;
        RegionDefinition.Atmosphere blended = blendAtmosphere(current);
        RegionDefinition.Atmosphere prev = LAST_SENT_ATMO.get(p.getUUID());
        if (!blended.equals(prev)) {
            LAST_SENT_ATMO.put(p.getUUID(), blended);
            ModNetwork.sendTo(p, com.scriptcraft.network.RegionAtmospherePacket.fromRegion(blended));
        }
    }

    private static long chunkKey(int cx, int cz) {
        return (((long) cx) << 32) | (cz & 0xFFFFFFFFL);
    }
}
