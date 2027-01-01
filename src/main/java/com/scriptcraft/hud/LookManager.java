package com.scriptcraft.hud;

import com.scriptcraft.entity.ScriptFakeNpcEntity;
import com.scriptcraft.entity.ScriptGeoEntity;
import com.scriptcraft.network.LookReportPacket;
import com.scriptcraft.network.LookSyncPacket;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.registry.Bindings;
import com.scriptcraft.registry.ScriptGeoColliderEntity;
import com.scriptcraft.screen.BarElement;
import com.scriptcraft.screen.ScreenAnim;
import com.scriptcraft.screen.ScreenElement;
import com.scriptcraft.screen.ScreenMeta;
import com.scriptcraft.screen.SlotElement;
import com.scriptcraft.screen.TextElement;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.parser.EventHandler;
import com.scriptcraft.script.runtime.ExecutionContext;
import com.scriptcraft.script.runtime.ScriptEvent;
import com.scriptcraft.script.runtime.ScriptLocation;
import com.scriptcraft.script.runtime.VariableLists;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Серверный менеджер клиентского трекинга взгляда (v1.5.4):
 * - хранит текущую цель, на которую смотрит каждый игрок (блок, локация, игрок, сущность, NPC);
 * - запускает события {@code on look at ...:} и {@code on look away:} строго при СМЕНЕ цели (без лагов on move!);
 * - управляет Look-HUD ({@code create hud "<id>" for player on_look ...:}), мгновенно вычисляя серверные
 *   переменные ({@code {role::%target%}}, {@code %prefix%}, кастомные атрибуты и др.) в контексте цели.
 */
public final class LookManager {

    public static final class CurrentLook {
        public byte kind = LookFilter.TARGET_NONE;
        public String world = "";
        @Nullable public BlockPos blockPos;
        public String blockId = "";
        public String parentBlockId = "";
        public String facing = "";
        @Nullable public UUID entityUuid;
        public int entityId = -1;
        public String entityType = "";
        public String npcId = "";
        public String targetName = "";
        public String targetId = "";
        public String locKey = "";
        public double hitX, hitY, hitZ;
        public double distance;
        public double hp, maxHp;

        public String locationEncoded() {
            return new ScriptLocation(world, hitX, hitY, hitZ, 0f, 0f).encode();
        }

        public String fingerprint() {
            if (kind == LookFilter.TARGET_NONE) return "none";
            if (kind == LookFilter.TARGET_PLAYER || kind == LookFilter.TARGET_NPC || kind == LookFilter.TARGET_ENTITY) {
                return "E:" + kind + ":" + entityId;
            }
            if (kind == LookFilter.TARGET_LOCATION) {
                return "L:" + locKey;
            }
            if (kind == LookFilter.TARGET_BLOCK && blockPos != null) {
                String id = !parentBlockId.isEmpty() ? parentBlockId : targetId;
                return "B:" + blockPos.getX() + "," + blockPos.getY() + "," + blockPos.getZ() + ":" + id;
            }
            return "none";
        }
    }

    private static final class ServerLookHud {
        final String groupId;
        final String ownerScript;
        final LookFilter filter;
        final List<HudEntry> rawTemplates;
        final List<HudEntry> initialEntries;
        @Nullable final ScreenAnim groupAnim;
        final boolean needsServerRefresh;

        ServerLookHud(String groupId, String ownerScript, LookFilter filter,
                      List<HudEntry> rawTemplates, List<HudEntry> initialEntries,
                      @Nullable ScreenAnim groupAnim, boolean needsServerRefresh) {
            this.groupId = groupId;
            this.ownerScript = ownerScript == null ? "" : ownerScript;
            this.filter = filter;
            this.rawTemplates = rawTemplates;
            this.initialEntries = initialEntries;
            this.groupAnim = groupAnim;
            this.needsServerRefresh = needsServerRefresh;
        }
    }

    private static final Map<UUID, CurrentLook> CURRENT = new ConcurrentHashMap<>();
    private static final Map<UUID, LinkedHashMap<String, ServerLookHud>> LOOK_HUDS = new ConcurrentHashMap<>();

    private static boolean hasLookEvents = false;
    private static double maxEventRange = 8.0;
    private static List<LookFilter> eventLocationHotspots = List.of();
    private static int refreshTick = 0;

    private LookManager() {
    }

    @Nullable
    public static CurrentLook currentOf(@Nullable ServerPlayer player) {
        return player == null ? null : CURRENT.get(player.getUUID());
    }

    /** Пересобирает метаданные событий {@code on look at / away} из загруженных скриптов и синхронизирует с клиентами. */
    public static void refreshFromScripts(@Nullable MinecraftServer server) {
        var program = ScriptLoader.getProgram();
        List<EventHandler> lookAt = program.eventHandlers(ScriptEvent.LOOK_AT);
        List<EventHandler> lookAway = program.eventHandlers(ScriptEvent.LOOK_AWAY);
        hasLookEvents = !lookAt.isEmpty() || !lookAway.isEmpty();
        double maxR = 6.0;
        List<LookFilter> hotspots = new ArrayList<>();
        for (EventHandler h : lookAt) {
            LookFilter f = LookFilter.decode(h.filter());
            if (f.range() > maxR) maxR = f.range();
            if (LookFilter.KIND_LOCATION.equals(f.kind())) {
                hotspots.add(f);
            }
        }
        for (EventHandler h : lookAway) {
            LookFilter f = LookFilter.decode(h.filter());
            if (f.range() > maxR) maxR = f.range();
        }
        maxEventRange = Math.max(4.0, Math.min(32.0, maxR));
        eventLocationHotspots = List.copyOf(hotspots);
        if (server != null) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                syncToPlayer(p);
            }
        }
    }

    /** Регистрирует (или обновляет) Look-HUD для игрока ({@code create hud "<group>" ... on_look ...:}). */
    public static void registerLookHud(ServerPlayer player, String groupId, String ownerScript,
                                       LookFilter filter, List<HudEntry> rawTemplates,
                                       @Nullable ScreenAnim groupAnim, ExecutionContext creationCtx) {
        if (player == null || groupId == null || groupId.isBlank()) return;
        String key = groupId.strip().toLowerCase(Locale.ROOT);
        boolean[] needsServer = {false};
        List<HudEntry> clientEntries = new ArrayList<>(rawTemplates.size());
        for (HudEntry raw : rawTemplates) {
            ScreenElement clientEl = raw.element().format(s -> prepareClientTemplate(s, creationCtx, needsServer));
            clientEntries.add(raw.withElement(clientEl));
        }
        ServerLookHud rule = new ServerLookHud(groupId.strip(), ownerScript, filter,
                List.copyOf(rawTemplates), List.copyOf(clientEntries), groupAnim, needsServer[0]);
        LOOK_HUDS.computeIfAbsent(player.getUUID(), u -> new LinkedHashMap<>()).put(key, rule);
        syncToPlayer(player);
        // Если игрок УЖЕ смотрит на подходящую цель — сразу оцениваем серверные данные!
        CurrentLook cur = CURRENT.get(player.getUUID());
        if (cur != null && cur.kind != LookFilter.TARGET_NONE && rule.needsServerRefresh) {
            evaluateAndPushRule(player, rule, cur);
        }
    }

    private static String prepareClientTemplate(String raw, ExecutionContext ctx, boolean[] needsServer) {
        if (raw == null || raw.isEmpty()) return "";
        if (raw.startsWith(com.scriptcraft.screen.BarElement.EXPR_PREFIX)) {
            needsServer[0] = true;
            return "0";
        }
        if (raw.charAt(0) == '\u0001' || raw.startsWith("fn:")) {
            return ctx.formatScreenAction(raw, false);
        }
        if (raw.indexOf('{') >= 0) {
            needsServer[0] = true;
        }
        if (raw.indexOf('%') >= 0) {
            // Проверяем, есть ли не-клиентские %выражения% (например %prefix%, %attribute ...%, %{var}%, %role%)
            int i = 0;
            while (i < raw.length()) {
                int a = raw.indexOf('%', i);
                if (a < 0) break;
                int b = raw.indexOf('%', a + 1);
                if (b < 0) break;
                String inner = raw.substring(a + 1, b).strip().toLowerCase(Locale.ROOT);
                if (!isClientLookPlaceholder(inner)) {
                    needsServer[0] = true;
                }
                i = b + 1;
            }
        }
        return raw;
    }

    private static boolean isClientLookPlaceholder(String inner) {
        return switch (inner) {
            case "target", "target_name", "target_id", "target_kind", "target_type",
                    "target_hp", "target_max_hp", "target_distance", "distance",
                    "target_x", "target_y", "target_z", "x", "y", "z",
                    "target_block", "block", "parent_block", "target_facing", "facing",
                    "target_npc", "fps", "ping", "client_time", "client_time_sec", "client_date" -> true;
            default -> false;
        };
    }

    public static boolean removeLookHud(ServerPlayer player, String groupId) {
        if (player == null || groupId == null) return false;
        Map<String, ServerLookHud> map = LOOK_HUDS.get(player.getUUID());
        if (map == null) return false;
        ServerLookHud removed = map.remove(groupId.strip().toLowerCase(Locale.ROOT));
        if (removed != null) {
            ModNetwork.sendTo(player, LookSyncPacket.removeGroup(removed.groupId));
            return true;
        }
        return false;
    }

    public static void clearLookHuds(ServerPlayer player) {
        if (player == null) return;
        LOOK_HUDS.remove(player.getUUID());
        syncToPlayer(player);
    }

    public static void unloadScript(String scriptFile, @Nullable MinecraftServer server) {
        if (scriptFile == null || scriptFile.isEmpty()) return;
        for (var entry : LOOK_HUDS.entrySet()) {
            boolean changed = entry.getValue().values().removeIf(r -> scriptFile.equals(r.ownerScript));
            if (changed && server != null) {
                ServerPlayer p = server.getPlayerList().getPlayer(entry.getKey());
                if (p != null) syncToPlayer(p);
            }
        }
    }

    public static void onLogin(ServerPlayer player) {
        CURRENT.remove(player.getUUID());
        syncToPlayer(player);
    }

    public static void onLogout(ServerPlayer player) {
        CURRENT.remove(player.getUUID());
        LOOK_HUDS.remove(player.getUUID());
    }

    public static void clearAll() {
        CURRENT.clear();
        LOOK_HUDS.clear();
        hasLookEvents = false;
        eventLocationHotspots = List.of();
    }

    public static void syncToPlayer(ServerPlayer player) {
        if (player == null) return;
        Map<String, ServerLookHud> map = LOOK_HUDS.get(player.getUUID());
        List<LookSyncPacket.ClientRule> rules = new ArrayList<>();
        if (map != null) {
            for (ServerLookHud r : map.values()) {
                rules.add(new LookSyncPacket.ClientRule(r.groupId, r.filter, r.initialEntries, r.groupAnim, r.needsServerRefresh));
            }
        }
        ModNetwork.sendTo(player, LookSyncPacket.config(hasLookEvents, maxEventRange, eventLocationHotspots, rules));
    }

    /** Обрабатывает смену цели под прицелом игрока от клиента (приходит ТОЛЬКО при изменении цели!). */
    public static void onClientReport(ServerPlayer player, LookReportPacket pkt) {
        MinecraftServer srv = player.getServer();
        if (srv == null) return;
        ServerLevel level = player.serverLevel();
        String worldId = level.dimension().location().toString();

        CurrentLook prev = CURRENT.get(player.getUUID());
        CurrentLook next = buildValidatedTarget(player, level, worldId, pkt);

        if (next.kind == LookFilter.TARGET_NONE) {
            CURRENT.remove(player.getUUID());
        } else {
            CURRENT.put(player.getUUID(), next);
        }

        // 1. Событие on look away для предыдущей цели (если была)
        if (prev != null && prev.kind != LookFilter.TARGET_NONE) {
            Entity prevEnt = prev.entityUuid != null ? level.getEntity(prev.entityUuid) : null;
            Map<String, String> awayPh = new LinkedHashMap<>();
            fillTargetPlaceholders(awayPh, prev, prevEnt, "old_");
            fillTargetPlaceholders(awayPh, prev, prevEnt, "");
            ExecutionContext awayCtx = new ExecutionContext(srv, player, null);
            if (prevEnt != null) {
                String u = prevEnt.getUUID().toString();
                awayCtx.setPlaceholder("entity_uuid", u);
                awayCtx.setPlaceholder("event_entity_uuid", u);
                awayCtx.setPlaceholder("event_entity", prev.targetName);
            }
            awayPh.forEach(awayCtx::setPlaceholder);
            fireFilteredLookEvent(ScriptEvent.LOOK_AWAY, prev, awayCtx);
        }

        // 2. Событие on look at для новой цели
        if (next.kind != LookFilter.TARGET_NONE) {
            Entity ent = next.entityUuid != null ? level.getEntity(next.entityUuid) : null;
            Map<String, String> ph = new LinkedHashMap<>();
            fillTargetPlaceholders(ph, next, ent, "");
            ExecutionContext lookCtx = new ExecutionContext(srv, player, null);
            if (ent != null) {
                String u = ent.getUUID().toString();
                lookCtx.setPlaceholder("entity_uuid", u);
                lookCtx.setPlaceholder("event_entity_uuid", u);
                lookCtx.setPlaceholder("event_entity", next.targetName);
            }
            ph.forEach(lookCtx::setPlaceholder);
            fireFilteredLookEvent(ScriptEvent.LOOK_AT, next, lookCtx);

            // 3. Обновляем серверные Look-HUD (с {переменными} и выражениями в контексте цели!)
            Map<String, ServerLookHud> rules = LOOK_HUDS.get(player.getUUID());
            if (rules != null) {
                for (ServerLookHud rule : rules.values()) {
                    if (rule.needsServerRefresh && matchesRule(rule.filter, next)) {
                        evaluateAndPushRule(player, rule, next);
                    }
                }
            }
        }
    }

    /** Периодическое живое обновление (раз в 5 тиков) ТОЛЬКО для активных серверных Look-HUD! */
    public static void tick(MinecraftServer server) {
        if (server == null || CURRENT.isEmpty() || LOOK_HUDS.isEmpty()) return;
        if ((++refreshTick % 5) != 0) return;
        for (var entry : CURRENT.entrySet()) {
            CurrentLook cur = entry.getValue();
            if (cur == null || cur.kind == LookFilter.TARGET_NONE) continue;
            Map<String, ServerLookHud> rules = LOOK_HUDS.get(entry.getKey());
            if (rules == null || rules.isEmpty()) continue;
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null) continue;
            // Обновляем живое HP сущности перед пересчётом
            if (cur.entityUuid != null) {
                Entity e = player.serverLevel().getEntity(cur.entityUuid);
                if (e instanceof LivingEntity le) {
                    cur.hp = Math.round(le.getHealth() * 10.0) / 10.0;
                    cur.maxHp = Math.round(le.getMaxHealth() * 10.0) / 10.0;
                    cur.hitX = le.getX();
                    cur.hitY = le.getY();
                    cur.hitZ = le.getZ();
                    cur.distance = distanceEyeToEntity(player, le);
                }
            }
            for (ServerLookHud rule : rules.values()) {
                if (rule.needsServerRefresh && matchesRule(rule.filter, cur)) {
                    evaluateAndPushRule(player, rule, cur);
                }
            }
        }
    }

    private static void evaluateAndPushRule(ServerPlayer player, ServerLookHud rule, CurrentLook cur) {
        MinecraftServer srv = player.getServer();
        if (srv == null) return;
        ExecutionContext ctx = new ExecutionContext(srv, player, null);
        Entity ent = cur.entityUuid != null ? player.serverLevel().getEntity(cur.entityUuid) : null;
        if (cur.entityUuid != null) {
            String u = cur.entityUuid.toString();
            ctx.setPlaceholder("entity_uuid", u);
            ctx.setPlaceholder("event_entity_uuid", u);
            ctx.setPlaceholder("event_entity", cur.targetName);
        }
        Map<String, String> ph = new LinkedHashMap<>();
        fillTargetPlaceholders(ph, cur, ent, "");
        ph.forEach(ctx::setPlaceholder);

        boolean prevUi = ctx.enterUiFormat();
        List<HudEntry> evaluated = new ArrayList<>(rule.rawTemplates.size());
        try {
            for (HudEntry raw : rule.rawTemplates) {
                ScreenElement expanded = VariableLists.expand(raw.element(), ctx).format(ctx.uiFormatter(false));
                evaluated.add(raw.withElement(expanded));
            }
        } catch (Throwable ignored) {
            return;
        } finally {
            ctx.exitUiFormat(prevUi);
        }
        ModNetwork.sendTo(player, LookSyncPacket.updateGroup(rule.groupId, evaluated, cur.fingerprint()));
    }

    private static void fireFilteredLookEvent(ScriptEvent ev, CurrentLook target, ExecutionContext ctx) {
        var handlers = ScriptLoader.getProgram().eventHandlers(ev);
        if (handlers.isEmpty()) return;
        for (EventHandler h : handlers) {
            LookFilter f = LookFilter.decode(h.filter());
            if (!matchesRule(f, target)) continue;
            String prevScript = ctx.script();
            ctx.setScript(h.file());
            try {
                com.scriptcraft.script.runtime.Actions.runAll(h.actions(), ctx);
            } catch (Throwable ex) {
                String msg = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                ScriptLoader.noteRuntime(h.file(), ctx.line(), msg, ctx.player(), ctx.server());
            } finally {
                ctx.setScript(prevScript);
            }
        }
    }

    private static boolean matchesRule(LookFilter f, CurrentLook cur) {
        // Небольшой допуск 0.75 блока компенсирует расхождение клиент/сервер при движении игрока у границы range
        double relaxedDist = Math.max(0.0, cur.distance - 0.75);
        return f.matches(cur.kind, cur.targetId, cur.parentBlockId, cur.targetName,
                cur.world, cur.hitX, cur.hitY, cur.hitZ, relaxedDist);
    }

    private static double distanceEyeToEntity(ServerPlayer player, Entity e) {
        net.minecraft.world.phys.Vec3 eye = player.getEyePosition();
        net.minecraft.world.phys.AABB eb = e.getBoundingBox();
        double cx = Math.max(eb.minX, Math.min(eye.x, eb.maxX));
        double cy = Math.max(eb.minY, Math.min(eye.y, eb.maxY));
        double cz = Math.max(eb.minZ, Math.min(eye.z, eb.maxZ));
        return Math.round(eye.distanceTo(new net.minecraft.world.phys.Vec3(cx, cy, cz)) * 10.0) / 10.0;
    }

    private static CurrentLook buildValidatedTarget(ServerPlayer player, ServerLevel level, String worldId, LookReportPacket pkt) {
        CurrentLook out = new CurrentLook();
        out.world = worldId;
        if (pkt.targetKind() == LookFilter.TARGET_NONE) {
            return out;
        }
        double eyeDist = player.getEyePosition().distanceTo(new net.minecraft.world.phys.Vec3(pkt.hitX(), pkt.hitY(), pkt.hitZ()));
        if (eyeDist > 36.0) {
            return out;
        }
        out.hitX = pkt.hitX();
        out.hitY = pkt.hitY();
        out.hitZ = pkt.hitZ();
        out.distance = Math.round(eyeDist * 10.0) / 10.0;

        if (pkt.targetKind() == LookFilter.TARGET_BLOCK) {
            BlockPos bp = new BlockPos(pkt.bx(), pkt.by(), pkt.bz());
            if (!level.isLoaded(bp)) return out;
            BlockState st = level.getBlockState(bp);
            if (st.isAir()) return out;
            out.kind = LookFilter.TARGET_BLOCK;
            out.blockPos = bp;
            String logical = Bindings.Snapshot.logicalBlockId(st.getBlock());
            out.blockId = logical;
            out.targetId = logical;
            out.targetName = st.getBlock().getName().getString();
            if (st.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
                out.facing = st.getValue(BlockStateProperties.HORIZONTAL_FACING).getSerializedName();
            } else if (st.hasProperty(BlockStateProperties.FACING)) {
                out.facing = st.getValue(BlockStateProperties.FACING).getSerializedName();
            }
            BlockEntity be = level.getBlockEntity(bp);
            if (be instanceof ScriptGeoColliderEntity col) {
                String parent = col.parentBlockId();
                if (parent != null && !parent.isBlank()) {
                    out.parentBlockId = parent;
                    out.targetId = parent;
                }
                String pf = col.parentFacing();
                if (pf != null && !pf.isBlank()) {
                    out.facing = pf;
                }
            }
            return out;
        }

        if (pkt.targetKind() == LookFilter.TARGET_PLAYER
                || pkt.targetKind() == LookFilter.TARGET_NPC
                || pkt.targetKind() == LookFilter.TARGET_ENTITY) {
            Entity e = level.getEntity(pkt.entityId());
            if (e == null || e == player || !e.isAlive()) return out;
            out.entityUuid = e.getUUID();
            out.entityId = e.getId();
            out.hitX = e.getX();
            out.hitY = e.getY();
            out.hitZ = e.getZ();
            out.distance = distanceEyeToEntity(player, e);
            if (e instanceof LivingEntity le) {
                out.hp = Math.round(le.getHealth() * 10.0) / 10.0;
                out.maxHp = Math.round(le.getMaxHealth() * 10.0) / 10.0;
            }
            if (e instanceof ServerPlayer sp) {
                out.kind = LookFilter.TARGET_PLAYER;
                out.entityType = "minecraft:player";
                out.targetName = sp.getGameProfile().getName();
                out.targetId = sp.getGameProfile().getName();
            } else if (e instanceof ScriptFakeNpcEntity npc) {
                out.kind = LookFilter.TARGET_NPC;
                out.entityType = "scriptcraft:fake_npc";
                out.npcId = npc.getNpcId();
                out.targetId = npc.getNpcId().isEmpty() ? "npc" : npc.getNpcId();
                out.targetName = npc.hasCustomName() ? npc.getCustomName().getString() : out.targetId;
            } else {
                out.kind = LookFilter.TARGET_ENTITY;
                if (e instanceof ScriptGeoEntity geo && !geo.getDefId().isBlank()) {
                    out.entityType = geo.getDefId();
                } else {
                    ResourceLocation key = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
                    out.entityType = key == null ? "minecraft:entity" : key.toString();
                }
                out.targetId = out.entityType;
                out.targetName = e.getDisplayName().getString();
            }
            return out;
        }

        if (pkt.targetKind() == LookFilter.TARGET_LOCATION) {
            out.kind = LookFilter.TARGET_LOCATION;
            out.locKey = pkt.locKey() == null ? "" : pkt.locKey();
            out.targetId = out.locKey;
            out.targetName = String.format(Locale.ROOT, "%.1f %.1f %.1f", out.hitX, out.hitY, out.hitZ);
            return out;
        }

        return out;
    }

    private static void fillTargetPlaceholders(Map<String, String> ph, CurrentLook cur, @Nullable Entity ent, String pfx) {
        String kindStr = LookFilter.kindName(cur.kind);
        ph.put(pfx + "target_kind", kindStr);
        ph.put(pfx + "target_id", cur.targetId);
        ph.put(pfx + "target_name", cur.targetName);
        ph.put(pfx + "target", cur.kind == LookFilter.TARGET_PLAYER ? cur.targetName
                : (cur.kind == LookFilter.TARGET_NPC ? cur.npcId : cur.targetId));
        ph.put(pfx + "target_type", cur.entityType);
        ph.put(pfx + "target_uuid", cur.entityUuid != null ? cur.entityUuid.toString() : "");
        ph.put(pfx + "target_npc", cur.npcId);
        ph.put(pfx + "target_hp", formatNum(cur.hp));
        ph.put(pfx + "target_max_hp", formatNum(cur.maxHp));
        ph.put(pfx + "target_block", cur.blockId);
        ph.put(pfx + "parent_block", cur.parentBlockId.isEmpty() ? cur.blockId : cur.parentBlockId);
        ph.put(pfx + "target_facing", cur.facing);
        if (ent instanceof ServerPlayer sp) {
            String lpPfx = com.scriptcraft.script.runtime.LuckPermsLink.prefix(sp);
            String lpSfx = com.scriptcraft.script.runtime.LuckPermsLink.suffix(sp);
            String lpGrp = com.scriptcraft.script.runtime.LuckPermsLink.primaryGroup(sp);
            String lpGrps = com.scriptcraft.script.runtime.LuckPermsLink.groups(sp);
            ph.put(pfx + "target_prefix", lpPfx == null ? "" : lpPfx);
            ph.put(pfx + "target_suffix", lpSfx == null ? "" : lpSfx);
            ph.put(pfx + "target_group", lpGrp == null ? "" : lpGrp);
            ph.put(pfx + "target_groups", lpGrps == null ? "" : lpGrps);
            ph.put(pfx + "target_display_name", sp.getDisplayName().getString());
            ph.put(pfx + "target_world", sp.level().dimension().location().toString());
            ph.put(pfx + "target_world_name", sp.level().dimension().location().getPath());
            ph.put(pfx + "target_biome", sp.level().getBiome(sp.blockPosition()).unwrapKey()
                    .map(k -> k.location().toString()).orElse("minecraft:plains"));
            ph.put(pfx + "target_gamemode", sp.gameMode.getGameModeForPlayer().getName());
            ph.put(pfx + "target_ping", Integer.toString(sp.latency));
            ph.put(pfx + "target_food", Integer.toString(sp.getFoodData().getFoodLevel()));
            ph.put(pfx + "target_armor", Integer.toString(sp.getArmorValue()));
            ph.put(pfx + "target_level", Integer.toString(sp.experienceLevel));
            ph.put(pfx + "target_xp", Integer.toString(sp.totalExperience));
            ph.put(pfx + "target_tool", com.scriptcraft.script.runtime.Places.tool(sp));
            ph.put(pfx + "target_held_item", com.scriptcraft.script.runtime.Places.tool(sp));
            ph.put(pfx + "target_offhand", stackId(sp.getOffhandItem()));
            ph.put(pfx + "target_helmet", stackId(sp.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD)));
            ph.put(pfx + "target_chestplate", stackId(sp.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST)));
            ph.put(pfx + "target_leggings", stackId(sp.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.LEGS)));
            ph.put(pfx + "target_boots", stackId(sp.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET)));
            ph.put(pfx + "target_sneaking", Boolean.toString(sp.isShiftKeyDown()));
            ph.put(pfx + "target_sprinting", Boolean.toString(sp.isSprinting()));
            ph.put(pfx + "target_walking", Boolean.toString(com.scriptcraft.event.ServerEvents.isWalking(sp)));
            ph.put(pfx + "target_moving", Boolean.toString(com.scriptcraft.event.ServerEvents.isMoving(sp)));
            ph.put(pfx + "target_flying", Boolean.toString(sp.getAbilities().flying));
        } else if (ent instanceof LivingEntity le) {
            ph.put(pfx + "target_prefix", "");
            ph.put(pfx + "target_suffix", "");
            ph.put(pfx + "target_group", "");
            ph.put(pfx + "target_groups", "");
            ph.put(pfx + "target_display_name", le.getDisplayName().getString());
            ph.put(pfx + "target_world", le.level().dimension().location().toString());
            ph.put(pfx + "target_armor", Integer.toString(le.getArmorValue()));
            ph.put(pfx + "target_tool", stackId(le.getMainHandItem()));
            ph.put(pfx + "target_offhand", stackId(le.getOffhandItem()));
        } else {
            ph.put(pfx + "target_prefix", "");
            ph.put(pfx + "target_suffix", "");
            ph.put(pfx + "target_group", "");
            ph.put(pfx + "target_groups", "");
        }
        if (pfx.isEmpty()) {
            ph.put("world", cur.world);
            ph.put("entity", cur.targetName);
            ph.put("block", cur.blockId);
            ph.put("facing", cur.facing);
            ph.put("npc", cur.npcId);
            ph.put("location", cur.locationEncoded());
            ph.put("x", cur.blockPos != null ? Integer.toString(cur.blockPos.getX()) : String.format(Locale.ROOT, "%.2f", cur.hitX));
            ph.put("y", cur.blockPos != null ? Integer.toString(cur.blockPos.getY()) : String.format(Locale.ROOT, "%.2f", cur.hitY));
            ph.put("z", cur.blockPos != null ? Integer.toString(cur.blockPos.getZ()) : String.format(Locale.ROOT, "%.2f", cur.hitZ));
            ph.put("target_x", String.format(Locale.ROOT, "%.2f", cur.hitX));
            ph.put("target_y", String.format(Locale.ROOT, "%.2f", cur.hitY));
            ph.put("target_z", String.format(Locale.ROOT, "%.2f", cur.hitZ));
            ph.put("distance", formatNum(cur.distance));
            ph.put("target_distance", formatNum(cur.distance));
            if (cur.blockPos != null) {
                ph.put("block_x", Integer.toString(cur.blockPos.getX()));
                ph.put("block_y", Integer.toString(cur.blockPos.getY()));
                ph.put("block_z", Integer.toString(cur.blockPos.getZ()));
            }
        }
    }

    private static String stackId(net.minecraft.world.item.ItemStack stack) {
        if (stack == null || stack.isEmpty()) return "minecraft:air";
        var key = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(stack.getItem());
        return key == null ? "minecraft:air" : key.toString();
    }

    private static String formatNum(double d) {
        if (Math.abs(d - Math.rint(d)) < 0.05) return Long.toString(Math.round(d));
        return String.format(Locale.ROOT, "%.1f", d);
    }
}
