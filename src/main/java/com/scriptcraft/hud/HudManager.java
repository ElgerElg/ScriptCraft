package com.scriptcraft.hud;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.lang.Messages;
import com.scriptcraft.network.HudPacket;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.script.runtime.ScriptRuntimeException;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Серверное состояние HUD каждого игрока (что у него сейчас нарисовано) и отправка ИЗМЕНЕНИЙ клиенту.
 *
 * - Если новое значение совпадает с уже отправленным, пакет не уходит (можно спокойно обновлять полосу
 *   из частых событий — сеть не забивается).
 * - {переменная} в тексте или в value/max полосы запоминается. Запись этой переменной сразу пересчитывает
 *   элемент и шлёт пакет только если строка изменилась. Нет подписчиков — запись переменной ничего не шлёт.
 * - Состояние хранится в памяти сервера: при выходе игрока оно сохраняется, а при входе отправляется
 *   заново (клиент свой HUD при отключении стирает). Очищается при остановке сервера.
 * - /sc reload заново выполняет HUD из on load и on join этого скрипта для игроков онлайн.
 * - У каждой группы и у каждого "hide vanilla" запоминается скрипт-владелец (файл). /sc disable этого
 *   скрипта убирает его группы и возвращает ванильные части, которые прятал только он ({@link #unloadScript}).
 *
 * Все методы вызываются из главного потока сервера (скрипты выполняются в нём).
 */
public final class HudManager {
    /** Максимум элементов HUD у одного игрока (защита клиента от "бесконечных" скриптов). */
    public static final int MAX_ELEMENTS = 128;

    private static final Map<UUID, PlayerHud> HUDS = new HashMap<>();

    /** Очередь дельта-операций HUD за текущий тик — отправляется одним пакетом в конце тика (flushDirty). */
    private static final Map<UUID, List<HudOp>> PENDING = new LinkedHashMap<>();

    /** Постоянные (persistent) вейпоинты по UUID игрока: сохраняются на диск и восстанавливаются при перезаходе/рестарте. */
    private static final Gson WP_GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Map<UUID, LinkedHashMap<String, HudOp.Waypoint>> PERSISTENT_WAYPOINTS = new LinkedHashMap<>();
    private static boolean waypointsDirty = false;
    private static int waypointsSaveTicks = 0;

    /** Имя переменной -> элементы HUD, которые её показывают. Пусто для переменных вне HUD. */
    private static final Map<String, Set<Watch>> BY_VAR = new HashMap<>();
    /** id кастомного атрибута (define attribute) -> элементы HUD, которые на него завязаны. */
    private static final Map<String, Set<Watch>> BY_ATTR = new HashMap<>();
    /** Элементы HUD с живыми серверными выражениями (%prefix%, %online%, %tps%, %region%, bar value ... и т.д.). */
    private static final Set<Watch> LIVE_EXPRS = new HashSet<>();
    private static int liveExprTick = 0;

    /** Сервер, чтобы при записи переменной найти игрока и отправить ему пакет. */
    @Nullable
    private static MinecraftServer server;

    /** Элемент HUD одного игрока, который следит за переменной. */
    private record Watch(UUID player, String elementId) {
    }

    /** Владелец для действий не из файла (эффект-команды в чате): автоматически не убирается. */
    private static final String NO_OWNER = "";

    private static final class PlayerHud {
        final LinkedHashMap<String, HudEntry> entries = new LinkedHashMap<>();
        /** Группа -> файл скрипта, который её создал последним. */
        final Map<String, String> groupOwners = new HashMap<>();
        /** Группа (HUD или ScreenMeta groupId в нижнем регистре) -> смещение [dx, dy]. */
        final Map<String, int[]> groupOffsets = new HashMap<>();
        /** Файл скрипта -> какие ванильные части он спрятал. Итоговая маска — объединение. */
        final Map<String, Integer> vanillaByOwner = new HashMap<>();
        /** id элемента -> шаблон с {переменными}, если элемент за ними следит. */
        final Map<String, HudBinding> bindings = new HashMap<>();
        /** 3D-маркеры мира (waypoints) игрока + их владельцы-скрипты. */
        final Map<String, HudOp.Waypoint> waypoints = new LinkedHashMap<>();
        final Map<String, String> waypointOwners = new HashMap<>();
        HudOp.OverlayFx activeVignette = null;
        String vignetteOwner = NO_OWNER;
        HudOp.OverlayFx activeCrosshair = null;
        String crosshairOwner = NO_OWNER;
        int vanillaMask;

        int computeVanillaMask() {
            int m = 0;
            for (int v : vanillaByOwner.values()) {
                m |= v;
            }
            return m;
        }

        /** Забыть владельцев групп, от которых не осталось элементов. */
        void pruneOwners() {
            groupOwners.keySet().removeIf(g -> entries.values().stream().noneMatch(e -> e.group().equals(g)));
        }
    }

    private static String owner(@Nullable String script) {
        return script == null ? NO_OWNER : script;
    }

    private HudManager() {
    }

    private static PlayerHud hud(ServerPlayer player) {
        return HUDS.computeIfAbsent(player.getUUID(), u -> new PlayerHud());
    }

    private static void send(ServerPlayer player, List<HudOp> ops) {
        if (ops.isEmpty() || player == null) {
            return;
        }
        server = player.getServer();
        PENDING.computeIfAbsent(player.getUUID(), u -> new ArrayList<>()).addAll(ops);
    }

    private static void sendImmediate(ServerPlayer player, List<HudOp> ops) {
        if (!ops.isEmpty() && player != null) {
            ModNetwork.sendTo(player, new HudPacket(ops));
        }
    }

    /**
     * Вызывается раз в серверный тик (ServerTickEvent.END):
     * схлопывает повторяющиеся обновления Text/Value/Visible за тик и отправляет 1 пакет на игрока.
     */
    public static void flushDirty(@Nullable MinecraftServer srv) {
        if (PENDING.isEmpty()) {
            return;
        }
        MinecraftServer targetServer = srv != null ? srv : server;
        if (targetServer == null) {
            PENDING.clear();
            return;
        }
        for (Map.Entry<UUID, List<HudOp>> entry : PENDING.entrySet()) {
            ServerPlayer player = targetServer.getPlayerList().getPlayer(entry.getKey());
            List<HudOp> raw = entry.getValue();
            if (player == null || raw.isEmpty()) {
                continue;
            }
            List<HudOp> compacted = compactOps(raw);
            if (!compacted.isEmpty()) {
                ModNetwork.sendTo(player, new HudPacket(compacted));
            }
        }
        PENDING.clear();
    }

    /** Убирает лишние промежуточные обновления одного и того же id (Text/Value/Visible/Vanilla) в рамках одного тика. */
    private static List<HudOp> compactOps(List<HudOp> raw) {
        if (raw.size() <= 1) {
            return raw;
        }
        List<HudOp> out = new ArrayList<>(raw.size());
        Map<String, Integer> lastText = new HashMap<>();
        Map<String, Integer> lastValue = new HashMap<>();
        Map<String, Integer> lastVis = new HashMap<>();
        int lastVanilla = -1;
        for (HudOp op : raw) {
            if (op instanceof HudOp.Text t) {
                Integer prev = lastText.get(t.id());
                if (prev != null) {
                    out.set(prev, t);
                    continue;
                }
                lastText.put(t.id(), out.size());
                out.add(op);
            } else if (op instanceof HudOp.Value v) {
                Integer prev = lastValue.get(v.id());
                if (prev != null) {
                    out.set(prev, v);
                    continue;
                }
                lastValue.put(v.id(), out.size());
                out.add(op);
            } else if (op instanceof HudOp.Visible vis) {
                Integer prev = lastVis.get(vis.id());
                if (prev != null) {
                    out.set(prev, vis);
                    continue;
                }
                lastVis.put(vis.id(), out.size());
                out.add(op);
            } else if (op instanceof HudOp.Vanilla) {
                if (lastVanilla >= 0) {
                    out.set(lastVanilla, op);
                    continue;
                }
                lastVanilla = out.size();
                out.add(op);
            } else {
                // Структурная операция (Put / Remove / RemoveGroup / Clear) — сбрасываем индексы схлопывания
                lastText.clear();
                lastValue.clear();
                lastVis.clear();
                out.add(op);
            }
        }
        return out;
    }

    private static HudEntry applyGroupOffsets(PlayerHud hud, HudEntry entry) {
        if (hud == null || hud.groupOffsets.isEmpty()) {
            return entry;
        }
        int ox = 0, oy = 0;
        String hg = entry.group() == null ? "" : entry.group().toLowerCase(Locale.ROOT);
        if (!hg.isEmpty()) {
            int[] off = hud.groupOffsets.get(hg);
            if (off != null) {
                ox += off[0];
                oy += off[1];
            }
        }
        String sub = com.scriptcraft.screen.ScreenMeta.groupId(entry.element()).toLowerCase(Locale.ROOT);
        if (!sub.isEmpty() && !sub.equals(hg)) {
            int[] off = hud.groupOffsets.get(sub);
            if (off != null) {
                ox += off[0];
                oy += off[1];
            }
        }
        if (ox == 0 && oy == 0) {
            return entry;
        }
        return entry.withElement(com.scriptcraft.screen.ScreenMeta.offsetBy(entry.element(), ox, oy));
    }

    @Nullable
    public static int[] groupOffset(@Nullable ServerPlayer player, @Nullable String group) {
        if (player == null || group == null || group.isBlank()) return null;
        PlayerHud hud = HUDS.get(player.getUUID());
        if (hud == null) return null;
        return hud.groupOffsets.get(group.strip().toLowerCase(Locale.ROOT));
    }

    /**
     * Задаёт или добавляет смещение (dx, dy) для HUD-группы (имя {@code create hud "..."})
     * или внутренней подгруппы элементов ({@code group "..."}). Идемпотентно переживает повторный {@code create hud} и живые обновления.
     */
    public static void setGroupOffset(ServerPlayer player, String group, int dx, int dy, boolean relative) {
        if (player == null || group == null || group.isBlank()) return;
        server = player.getServer();
        PlayerHud hud = hud(player);
        String key = group.strip().toLowerCase(Locale.ROOT);
        int[] prev = hud.groupOffsets.getOrDefault(key, new int[]{0, 0});
        int nx = relative ? prev[0] + dx : dx;
        int ny = relative ? prev[1] + dy : dy;
        int ddx = nx - prev[0];
        int ddy = ny - prev[1];
        if (nx == 0 && ny == 0) {
            hud.groupOffsets.remove(key);
        } else {
            hud.groupOffsets.put(key, new int[]{nx, ny});
        }
        if (ddx == 0 && ddy == 0) {
            return;
        }
        List<HudEntry> changed = new ArrayList<>();
        for (Map.Entry<String, HudEntry> me : hud.entries.entrySet()) {
            HudEntry e = me.getValue();
            boolean matchHudGroup = e.group() != null && e.group().equalsIgnoreCase(group.strip());
            boolean matchSubGroup = com.scriptcraft.screen.ScreenMeta.groupId(e.element()).equalsIgnoreCase(group.strip());
            if (matchHudGroup || matchSubGroup) {
                HudEntry shifted = e.withElement(com.scriptcraft.screen.ScreenMeta.offsetBy(e.element(), ddx, ddy));
                me.setValue(shifted);
                changed.add(shifted);
            }
        }
        if (!changed.isEmpty()) {
            send(player, List.of(new HudOp.Put(List.copyOf(changed))));
        }
    }

    /**
     * create hud "группа": заменяет все элементы группы новыми. Элементы с теми же id из ДРУГИХ групп
     * тоже заменяются (id уникален у игрока). Если группа не изменилась — ничего не отправляется.
     */
    public static void create(ServerPlayer player, String group, List<HudEntry> newEntries, List<HudBinding> bindings,
                               @Nullable String script) {
        create(player, group, newEntries, bindings, script, com.scriptcraft.screen.ScreenAnim.NONE);
    }

    @Nullable
    private static String resolveEntryKey(PlayerHud hud, @Nullable String id) {
        if (hud == null || id == null || id.isEmpty()) return null;
        if (hud.entries.containsKey(id)) return id;
        for (String k : hud.entries.keySet()) {
            if (k.equalsIgnoreCase(id)) return k;
        }
        return null;
    }

    @Nullable
    private static String resolveGroupKey(PlayerHud hud, @Nullable String group) {
        if (hud == null || group == null || group.isEmpty()) return null;
        if (hud.groupOwners.containsKey(group)) return group;
        for (String g : hud.groupOwners.keySet()) {
            if (g.equalsIgnoreCase(group)) return g;
        }
        for (HudEntry e : hud.entries.values()) {
            if (e.group() != null && e.group().equalsIgnoreCase(group)) return e.group();
        }
        return null;
    }

    public static void create(ServerPlayer player, String group, List<HudEntry> newEntries, List<HudBinding> bindings,
                               @Nullable String script, com.scriptcraft.screen.ScreenAnim anim) {
        server = player.getServer();
        PlayerHud hud = hud(player);
        String existingGroup = resolveGroupKey(hud, group);
        String targetGroup = existingGroup != null ? existingGroup : group;
        hud.groupOwners.put(group, owner(script));
        if (existingGroup != null && !existingGroup.equals(group)) {
            hud.groupOwners.remove(existingGroup);
        }
        List<HudEntry> shiftedEntries = hud.groupOffsets.isEmpty() ? newEntries : new ArrayList<>(newEntries.size());
        if (!hud.groupOffsets.isEmpty()) {
            for (HudEntry e : newEntries) {
                shiftedEntries.add(applyGroupOffsets(hud, e));
            }
        }
        List<HudEntry> old = new ArrayList<>();
        for (HudEntry e : hud.entries.values()) {
            if (e.group().equalsIgnoreCase(group)) {
                old.add(e);
            }
        }
        if (old.equals(shiftedEntries) && (anim == null || anim.isEmpty())) {
            install(player.getUUID(), hud, bindings);
            return;
        }
        // Проверка лимита ДО изменения состояния.
        int remaining = 0;
        for (HudEntry e : hud.entries.values()) {
            if (!e.group().equalsIgnoreCase(group) && shiftedEntries.stream().noneMatch(n -> n.id().equalsIgnoreCase(e.id()))) {
                remaining++;
            }
        }
        if (remaining + shiftedEntries.size() > MAX_ELEMENTS) {
            throw new ScriptRuntimeException(Messages.get("hud.too_many", MAX_ELEMENTS));
        }
        for (HudEntry e : old) {
            if (shiftedEntries.stream().noneMatch(n -> n.id().equalsIgnoreCase(e.id()))) {
                dropElement(hud, player.getUUID(), e.id());
            }
        }
        List<HudOp> ops = new ArrayList<>();
        Map<String, HudEntry> oldByLower = new LinkedHashMap<>();
        for (HudEntry e : old) {
            oldByLower.put(e.id().toLowerCase(java.util.Locale.ROOT), e);
        }
        java.util.Set<String> newLowerIds = new java.util.HashSet<>(shiftedEntries.size() * 2);
        for (HudEntry e : shiftedEntries) {
            newLowerIds.add(e.id().toLowerCase(java.util.Locale.ROOT));
        }
        // Дифф-обновление на месте: не шлём RemoveGroup для уже существующей группы, чтобы HUD не мигал
        // и не перезапускал enter/exit анимации при обновлении из событий (например on block break).
        for (HudEntry e : old) {
            if (!newLowerIds.contains(e.id().toLowerCase(java.util.Locale.ROOT))) {
                hud.entries.remove(e.id());
                ops.add(new HudOp.Remove(e.id()));
            }
        }
        List<HudEntry> changedEntries = new ArrayList<>(shiftedEntries.size());
        for (HudEntry e : shiftedEntries) {
            String low = e.id().toLowerCase(java.util.Locale.ROOT);
            HudEntry prevSame = oldByLower.get(low);
            if (prevSame != null && prevSame.id().equals(e.id()) && prevSame.equals(e)) {
                continue;
            }
            String dupKey = resolveEntryKey(hud, e.id());
            if (dupKey != null && !dupKey.equals(e.id())) {
                hud.entries.remove(dupKey);
                dropElement(hud, player.getUUID(), dupKey);
                ops.add(new HudOp.Remove(dupKey));
            }
            hud.entries.put(e.id(), e);
            changedEntries.add(e);
        }
        if (anim != null && !anim.isEmpty() && old.isEmpty()) {
            ops.add(new HudOp.GroupAnim(group, anim));
        }
        if (!changedEntries.isEmpty()) {
            ops.add(new HudOp.Put(List.copyOf(changedEntries)));
        }
        hud.pruneOwners();
        install(player.getUUID(), hud, bindings);
        if (!ops.isEmpty()) {
            send(player, ops);
        }
    }

    /** An unnamed patch addresses existing IDs across groups. A named patch may also add IDs. */
    public static void update(ServerPlayer player, String group, List<HudEntry> patch, List<HudBinding> bindings) {
        if (player == null) return;
        if (player.getServer() != null) server = player.getServer();
        UUID uuid = player.getUUID();
        PlayerHud hud = HUDS.get(uuid);
        String resolvedGroup = group.isEmpty() ? "" : resolveGroupKey(hud, group);
        if (hud == null || (!group.isEmpty() && resolvedGroup == null)) return;

        List<HudEntry> changed = new ArrayList<>();
        List<HudBinding> accepted = new ArrayList<>();
        int additions = 0;
        for (int i = 0; i < patch.size(); i++) {
            HudEntry incoming = applyGroupOffsets(hud, patch.get(i));
            String oldKey = resolveEntryKey(hud, incoming.id());
            HudEntry old = oldKey == null ? null : hud.entries.get(oldKey);
            HudBinding b = bindings.get(i);
            if (old == null) {
                if (group.isEmpty()) continue;
                additions++;
                HudEntry withGrp = incoming.group().equals(resolvedGroup) ? incoming
                        : new HudEntry(incoming.id(), resolvedGroup, incoming.visible(), incoming.element());
                changed.add(withGrp);
            } else {
                if (!group.isEmpty() && !resolvedGroup.equalsIgnoreCase(old.group())) continue;
                HudEntry next = old.withElement(incoming.element());
                if (!next.equals(old)) changed.add(next);
                if (!oldKey.equals(b.id())) {
                    b = new HudBinding(oldKey, b.text(), b.value(), b.max(), b.valueExpr(), b.maxExpr(),
                            b.elementTemplate(), b.hasLiveExpr(), b.extraVars(), b.extraAttrs());
                }
            }
            accepted.add(b);
        }
        if (hud.entries.size() + additions > MAX_ELEMENTS) {
            throw new ScriptRuntimeException(Messages.get("hud.too_many", MAX_ELEMENTS));
        }
        for (HudEntry entry : changed) hud.entries.put(entry.id(), entry);
        // A different template may currently format to the same text.
        install(uuid, hud, accepted);
        if (!changed.isEmpty()) send(player, List.of(new HudOp.Put(List.copyOf(changed))));
    }

    /**
     * Переменная записана или удалена. Обновляет только те элементы HUD, которые её показывают
     * (включая списочные подписки {prefix::*}), и только если содержимое действительно изменилось.
     */
    public static void onVariable(String name) {
        if (name == null || name.isEmpty() || BY_VAR.isEmpty()) {
            return;
        }
        Set<Watch> matched = null;
        Set<Watch> direct = BY_VAR.get(name);
        if (direct != null && !direct.isEmpty()) {
            matched = new HashSet<>(direct);
        }
        int sep = name.lastIndexOf("::");
        while (sep > 0) {
            String wild = name.substring(0, sep + 2) + "*";
            Set<Watch> wildWatches = BY_VAR.get(wild);
            if (wildWatches != null && !wildWatches.isEmpty()) {
                if (matched == null) matched = new HashSet<>();
                matched.addAll(wildWatches);
            }
            sep = name.lastIndexOf("::", sep - 1);
        }
        if (matched == null || matched.isEmpty()) {
            return;
        }
        for (Watch watch : matched) {
            try {
                refresh(watch, null);
            } catch (Throwable t) {
                ScriptCraft.LOGGER.debug("[ScriptCraft] HudManager.onVariable refresh error for '{}': {}", watch.elementId(), t.toString());
            }
        }
    }

    /** set text заново привязывает текст к шаблону. null — в тексте больше нет динамических выражений. */
    public static void rebindText(ServerPlayer player, String id, @Nullable String textTemplate) {
        rebindText(player, id, textTemplate, false);
    }

    public static void rebindText(ServerPlayer player, String id, @Nullable String textTemplate, boolean textHasLiveExpr) {
        PlayerHud hud = HUDS.get(player.getUUID());
        String key = resolveEntryKey(hud, id);
        if (hud == null || key == null) {
            return;
        }
        HudBinding old = hud.bindings.get(key);
        boolean keepLive = textHasLiveExpr || (old != null && (old.valueExpr() != null || old.maxExpr() != null
                || (old.hasLiveExpr() && (old.value() != null || old.max() != null || old.elementTemplate() != null))));
        installOne(player.getUUID(), hud, new HudBinding(
                key, textTemplate,
                old == null ? null : old.value(),
                old == null ? null : old.max(),
                old == null ? null : old.valueExpr(),
                old == null ? null : old.maxExpr(),
                old == null ? null : old.elementTemplate(),
                keepLive,
                old == null ? Set.of() : old.extraVars(),
                old == null ? Set.of() : old.extraAttrs()));
    }

    /** set value/max. touch=false — это поле не трогали. template/expr null — поле больше не следит. */
    public static void rebindBar(ServerPlayer player, String id, boolean touchValue, @Nullable String valueTemplate,
                                 boolean touchMax, @Nullable String maxTemplate) {
        rebindBar(player, id, touchValue, valueTemplate, null, touchMax, maxTemplate, null);
    }

    public static void rebindBar(ServerPlayer player, String id,
                                 boolean touchValue, @Nullable String valueTemplate,
                                 @Nullable com.scriptcraft.script.runtime.Expression valueExpr,
                                 boolean touchMax, @Nullable String maxTemplate,
                                 @Nullable com.scriptcraft.script.runtime.Expression maxExpr) {
        rebindBar(player, id, touchValue, valueTemplate, valueExpr, valueExpr != null,
                touchMax, maxTemplate, maxExpr, maxExpr != null);
    }

    public static void rebindBar(ServerPlayer player, String id,
                                 boolean touchValue, @Nullable String valueTemplate,
                                 @Nullable com.scriptcraft.script.runtime.Expression valueExpr, boolean valueHasLive,
                                 boolean touchMax, @Nullable String maxTemplate,
                                 @Nullable com.scriptcraft.script.runtime.Expression maxExpr, boolean maxHasLive) {
        PlayerHud hud = HUDS.get(player.getUUID());
        String key = resolveEntryKey(hud, id);
        if (hud == null || key == null) {
            return;
        }
        HudBinding old = hud.bindings.get(key);
        String value = touchValue ? valueTemplate : (old == null ? null : old.value());
        String max = touchMax ? maxTemplate : (old == null ? null : old.max());
        var vExpr = touchValue ? valueExpr : (old == null ? null : old.valueExpr());
        var mExpr = touchMax ? maxExpr : (old == null ? null : old.maxExpr());
        boolean live = valueHasLive || maxHasLive || vExpr != null || mExpr != null
                || (old != null && old.hasLiveExpr() && (old.text() != null || !touchValue || !touchMax));
        installOne(player.getUUID(), hud, new HudBinding(
                key, old == null ? null : old.text(), value, max, vExpr, mExpr,
                old == null ? null : old.elementTemplate(), live,
                old == null ? Set.of() : old.extraVars(),
                old == null ? Set.of() : old.extraAttrs()));
    }

    /** set value/max of bar: null — оставить как было. Неизвестный id или не полоса — тихо пропускается. */
    public static void setBar(ServerPlayer player, String id, String value, String max) {
        PlayerHud hud = HUDS.get(player.getUUID());
        String key = resolveEntryKey(hud, id);
        HudEntry entry = (hud == null || key == null) ? null : hud.entries.get(key);
        if (entry == null || !(entry.element() instanceof com.scriptcraft.screen.BarElement bar)) {
            return;
        }
        String v = value != null ? value : bar.value();
        String m = max != null ? max : bar.max();
        if (v.equals(bar.value()) && m.equals(bar.max())) {
            return;
        }
        hud.entries.put(key, Objects.requireNonNull(entry.withValues(v, m)));
        send(player, List.of(new HudOp.Value(key, v, m)));
    }

    /** set text of hud "id". */
    public static void setText(ServerPlayer player, String id, String text) {
        PlayerHud hud = HUDS.get(player.getUUID());
        String key = resolveEntryKey(hud, id);
        HudEntry entry = (hud == null || key == null) ? null : hud.entries.get(key);
        if (entry == null) {
            return;
        }
        HudEntry updated = entry.withText(text);
        if (updated == null || updated.equals(entry)) {
            return;
        }
        hud.entries.put(key, updated);
        send(player, List.of(new HudOp.Text(key, text)));
    }

    /** Универсальное изменение любого элемента HUD (оружие/скин/анимация/цвет/размер и т.д.) с отправкой дельты клиенту. */
    public static boolean mutateElement(ServerPlayer player, String id, java.util.function.UnaryOperator<com.scriptcraft.screen.ScreenElement> mutator) {
        if (player == null || id == null || id.isEmpty()) {
            return false;
        }
        PlayerHud hud = HUDS.get(player.getUUID());
        if (hud == null) {
            return false;
        }
        HudEntry entry = hud.entries.get(id);
        String realKey = id;
        if (entry == null) {
            for (Map.Entry<String, HudEntry> me : hud.entries.entrySet()) {
                if (me.getKey().equalsIgnoreCase(id)) {
                    realKey = me.getKey();
                    entry = me.getValue();
                    break;
                }
            }
        }
        if (entry == null) {
            return false;
        }
        com.scriptcraft.screen.ScreenElement nextEl = mutator.apply(entry.element());
        if (nextEl == null || nextEl.equals(entry.element())) {
            return true;
        }
        HudEntry updated = entry.withElement(nextEl);
        hud.entries.put(realKey, updated);
        send(player, List.of(new HudOp.Put(List.of(updated))));
        return true;
    }

    /** show/hide hud "имя": имя элемента ИЛИ группы (тогда все её элементы), без учёта регистра. */
    public static void setVisible(ServerPlayer player, String name, boolean visible, boolean elementOnly) {
        PlayerHud hud = HUDS.get(player.getUUID());
        if (hud == null || name == null || name.isEmpty()) {
            return;
        }
        List<HudOp> ops = new ArrayList<>();
        for (Map.Entry<String, HudEntry> me : hud.entries.entrySet()) {
            HudEntry e = me.getValue();
            if ((e.id().equalsIgnoreCase(name) || (!elementOnly && e.group().equalsIgnoreCase(name))) && e.visible() != visible) {
                me.setValue(e.withVisible(visible));
                ops.add(new HudOp.Visible(e.id(), visible));
            }
        }
        send(player, ops);
    }

    /** remove hud "имя": элемент или вся группа (без учёта регистра). */
    public static void remove(ServerPlayer player, String name) {
        PlayerHud hud = HUDS.get(player.getUUID());
        if (hud == null || name == null || name.isEmpty()) {
            return;
        }
        List<HudOp> ops = new ArrayList<>();
        List<String> gone = new ArrayList<>();
        String exactId = resolveEntryKey(hud, name);
        if (exactId != null && hud.entries.remove(exactId) != null) {
            gone.add(exactId);
            ops.add(new HudOp.Remove(exactId));
        }
        List<String> groupIds = new ArrayList<>();
        String matchedGroup = null;
        for (HudEntry e : hud.entries.values()) {
            if (e.group().equalsIgnoreCase(name)) {
                groupIds.add(e.id());
                if (matchedGroup == null) matchedGroup = e.group();
            }
        }
        if (!groupIds.isEmpty()) {
            groupIds.forEach(hud.entries::remove);
            gone.addAll(groupIds);
            ops.add(new HudOp.RemoveGroup(matchedGroup != null ? matchedGroup : name));
        }
        for (String id : gone) {
            dropElement(hud, player.getUUID(), id);
        }
        hud.pruneOwners();
        send(player, ops);
        LookManager.removeLookHud(player, name);
    }

    /** clear hud: убрать все элементы, маркеры и оверлеи, сбросить очередь тика и вернуть ванильный HUD. */
    public static void clear(ServerPlayer player) {
        if (player == null) {
            return;
        }
        server = player.getServer();
        PENDING.remove(player.getUUID());
        PlayerHud hud = HUDS.remove(player.getUUID());
        if (hud != null) {
            dropAll(player.getUUID(), hud);
        }
        LookManager.clearLookHuds(player);
        List<HudOp> ops = List.of(
                new HudOp.Clear(),
                new HudOp.Vanilla(0),
                new HudOp.RemoveWaypoint(""),
                new HudOp.OverlayFx("clear_vignette", 0, 0f, 0, 0f, Double.NaN, Double.NaN, ""),
                new HudOp.OverlayFx("reset_crosshair", 0, 0f, 0, 0f, Double.NaN, Double.NaN, "")
        );
        sendImmediate(player, ops);
    }

    /** Плавная клиентская анимация элемента или группы HUD (автоопределение группы по имени, как у show/hide/remove hud). */
    public static void animate(ServerPlayer player, boolean groupMode, String id, boolean hasPos, int toX, int toY,
                               float toAlpha, float toScale, float toRot, int durationMs, String easing) {
        PlayerHud hud = hud(player);
        String resolvedId = resolveEntryKey(hud, id);
        String resolvedGrp = resolveGroupKey(hud, id);
        boolean resolvedGroup = groupMode;
        if (!resolvedGroup && resolvedId == null && resolvedGrp != null) {
            resolvedGroup = true;
        }
        String effId = resolvedGroup ? (resolvedGrp != null ? resolvedGrp : id) : (resolvedId != null ? resolvedId : id);
        if (!resolvedGroup && hasPos) {
            HudEntry existing = hud.entries.get(effId);
            if (existing != null) {
                hud.entries.put(effId, existing.withElement(com.scriptcraft.screen.ScreenMeta.withPosition(existing.element(), toX, toY)));
            }
        }
        send(player, List.of(new HudOp.Tween(resolvedGroup, effId, hasPos, toX, toY, toAlpha, toScale, toRot, durationMs, easing)));
    }

    public static void setWaypoint(ServerPlayer player, HudOp.Waypoint wp, @Nullable String script) {
        PlayerHud hud = hud(player);
        hud.waypoints.put(wp.id(), wp);
        UUID uuid = player.getUUID();
        if (wp.persistent()) {
            // Постоянный вейпоинт не удаляется при /sc reload и сохраняется на диск после перезахода/рестарта.
            hud.waypointOwners.put(wp.id(), NO_OWNER);
            PERSISTENT_WAYPOINTS.computeIfAbsent(uuid, k -> new LinkedHashMap<>()).put(wp.id(), wp);
            waypointsDirty = true;
        } else {
            hud.waypointOwners.put(wp.id(), owner(script));
            LinkedHashMap<String, HudOp.Waypoint> pMap = PERSISTENT_WAYPOINTS.get(uuid);
            if (pMap != null && pMap.remove(wp.id()) != null) {
                if (pMap.isEmpty()) PERSISTENT_WAYPOINTS.remove(uuid);
                waypointsDirty = true;
            }
        }
        send(player, List.of(wp));
    }

    public static void removeWaypoint(ServerPlayer player, String id) {
        UUID uuid = player.getUUID();
        PlayerHud hud = HUDS.get(uuid);
        boolean removedPersistent = false;
        LinkedHashMap<String, HudOp.Waypoint> pMap = PERSISTENT_WAYPOINTS.get(uuid);
        if (pMap != null) {
            if (id == null || id.isEmpty()) {
                if (!pMap.isEmpty()) {
                    PERSISTENT_WAYPOINTS.remove(uuid);
                    removedPersistent = true;
                    waypointsDirty = true;
                }
            } else if (pMap.remove(id) != null) {
                if (pMap.isEmpty()) PERSISTENT_WAYPOINTS.remove(uuid);
                removedPersistent = true;
                waypointsDirty = true;
            }
        }
        if (hud == null) {
            if (removedPersistent) {
                send(player, List.of(new HudOp.RemoveWaypoint(id == null ? "" : id)));
            }
            return;
        }
        if (id == null || id.isEmpty()) {
            if (!hud.waypoints.isEmpty() || removedPersistent) {
                hud.waypoints.clear();
                hud.waypointOwners.clear();
                send(player, List.of(new HudOp.RemoveWaypoint("")));
            }
        } else if (hud.waypoints.remove(id) != null || removedPersistent) {
            hud.waypointOwners.remove(id);
            send(player, List.of(new HudOp.RemoveWaypoint(id)));
        }
    }

    public static void sendOverlayFx(ServerPlayer player, HudOp.OverlayFx fx, @Nullable String script) {
        PlayerHud hud = hud(player);
        switch (fx.fxKind()) {
            case "vignette" -> {
                hud.activeVignette = fx;
                hud.vignetteOwner = owner(script);
            }
            case "clear_vignette" -> {
                hud.activeVignette = null;
                hud.vignetteOwner = NO_OWNER;
            }
            case "crosshair" -> {
                hud.activeCrosshair = fx;
                hud.crosshairOwner = owner(script);
            }
            case "reset_crosshair" -> {
                hud.activeCrosshair = null;
                hud.crosshairOwner = NO_OWNER;
            }
        }
        send(player, List.of(fx));
    }

    /** hide/show vanilla <часть>: маска из {@link VanillaHudPart}. */
    public static void setVanilla(ServerPlayer player, int mask, boolean hide, @Nullable String script) {
        PlayerHud hud = hud(player);
        if (hide) {
            hud.vanillaByOwner.merge(owner(script), mask, (a, b) -> a | b);
        } else {
            // show vanilla — явная просьба вернуть часть: снимаем её у всех скриптов.
            hud.vanillaByOwner.replaceAll((o, m) -> m & ~mask);
            hud.vanillaByOwner.values().removeIf(m -> m == 0);
        }
        int updated = hud.computeVanillaMask();
        if (updated == hud.vanillaMask) {
            return;
        }
        hud.vanillaMask = updated;
        send(player, List.of(new HudOp.Vanilla(updated)));
    }

    /**
     * /sc disable &lt;скрипт&gt;: у всех игроков (и онлайн, и сохранённых офлайн) убрать группы, созданные этим
     * скриптом, и вернуть ванильные части, которые он прятал (если их не прячет другой скрипт).
     * Онлайн-игрокам сразу уходят изменения, офлайн получат уже чистое состояние при входе.
     */
    public static void unloadScript(String script, MinecraftServer server) {
        LookManager.unloadScript(script, server);
        for (Map.Entry<UUID, PlayerHud> me : HUDS.entrySet()) {
            PlayerHud hud = me.getValue();
            List<HudOp> ops = new ArrayList<>();
            for (Map.Entry<String, String> go : List.copyOf(hud.groupOwners.entrySet())) {
                if (go.getValue().equals(script)) {
                    String group = go.getKey();
                    hud.groupOwners.remove(group);
                    List<String> ids = new ArrayList<>();
                    for (HudEntry e : hud.entries.values()) {
                        if (e.group().equals(group)) {
                            ids.add(e.id());
                        }
                    }
                    if (!ids.isEmpty()) {
                        ids.forEach(hud.entries::remove);
                        for (String id : ids) {
                            dropElement(hud, me.getKey(), id);
                        }
                        ops.add(new HudOp.RemoveGroup(group));
                    }
                }
            }
            if (hud.vanillaByOwner.remove(script) != null) {
                int updated = hud.computeVanillaMask();
                if (updated != hud.vanillaMask) {
                    hud.vanillaMask = updated;
                    ops.add(new HudOp.Vanilla(updated));
                }
            }
            for (Map.Entry<String, String> wo : List.copyOf(hud.waypointOwners.entrySet())) {
                if (wo.getValue().equals(script)) {
                    hud.waypointOwners.remove(wo.getKey());
                    hud.waypoints.remove(wo.getKey());
                    ops.add(new HudOp.RemoveWaypoint(wo.getKey()));
                }
            }
            if (script.equals(hud.vignetteOwner) && hud.activeVignette != null) {
                hud.activeVignette = null;
                hud.vignetteOwner = NO_OWNER;
                ops.add(new HudOp.OverlayFx("clear_vignette", 0, 0f, 0, 0f, Double.NaN, Double.NaN, ""));
            }
            if (script.equals(hud.crosshairOwner) && hud.activeCrosshair != null) {
                hud.activeCrosshair = null;
                hud.crosshairOwner = NO_OWNER;
                ops.add(new HudOp.OverlayFx("reset_crosshair", 0, 0f, 0, 0f, Double.NaN, Double.NaN, ""));
            }
            ServerPlayer player = server.getPlayerList().getPlayer(me.getKey());
            if (player != null) {
                send(player, ops);
            }
        }
        HUDS.values().removeIf(h -> h.entries.isEmpty() && h.vanillaMask == 0 && h.waypoints.isEmpty()
                && h.activeVignette == null && h.activeCrosshair == null);
    }

    /**
     * Полностью выгружает все HUD-элементы и скрытия ванильного HUD, созданные любыми скриптами
     * (сохраняя только элементы без владельца, если такие были). Используется перед /sc reload.
     */
    public static void unloadAll(MinecraftServer server) {
        for (Map.Entry<UUID, PlayerHud> me : HUDS.entrySet()) {
            PlayerHud hud = me.getValue();
            List<HudOp> ops = new ArrayList<>();
            for (Map.Entry<String, String> go : List.copyOf(hud.groupOwners.entrySet())) {
                if (!NO_OWNER.equals(go.getValue())) {
                    String group = go.getKey();
                    hud.groupOwners.remove(group);
                    List<String> ids = new ArrayList<>();
                    for (HudEntry e : hud.entries.values()) {
                        if (e.group().equals(group)) {
                            ids.add(e.id());
                        }
                    }
                    if (!ids.isEmpty()) {
                        ids.forEach(hud.entries::remove);
                        for (String id : ids) {
                            dropElement(hud, me.getKey(), id);
                        }
                        ops.add(new HudOp.RemoveGroup(group));
                    }
                }
            }
            boolean vanillaChanged = hud.vanillaByOwner.keySet().removeIf(o -> !NO_OWNER.equals(o));
            if (vanillaChanged) {
                int updated = hud.computeVanillaMask();
                if (updated != hud.vanillaMask) {
                    hud.vanillaMask = updated;
                    ops.add(new HudOp.Vanilla(updated));
                }
            }
            for (Map.Entry<String, String> wo : List.copyOf(hud.waypointOwners.entrySet())) {
                if (!NO_OWNER.equals(wo.getValue())) {
                    hud.waypointOwners.remove(wo.getKey());
                    hud.waypoints.remove(wo.getKey());
                    ops.add(new HudOp.RemoveWaypoint(wo.getKey()));
                }
            }
            if (!NO_OWNER.equals(hud.vignetteOwner) && hud.activeVignette != null) {
                hud.activeVignette = null;
                hud.vignetteOwner = NO_OWNER;
                ops.add(new HudOp.OverlayFx("clear_vignette", 0, 0f, 0, 0f, Double.NaN, Double.NaN, ""));
            }
            if (!NO_OWNER.equals(hud.crosshairOwner) && hud.activeCrosshair != null) {
                hud.activeCrosshair = null;
                hud.crosshairOwner = NO_OWNER;
                ops.add(new HudOp.OverlayFx("reset_crosshair", 0, 0f, 0, 0f, Double.NaN, Double.NaN, ""));
            }
            if (server != null) {
                ServerPlayer player = server.getPlayerList().getPlayer(me.getKey());
                if (player != null) {
                    send(player, ops);
                }
            }
        }
        HUDS.values().removeIf(h -> h.entries.isEmpty() && h.vanillaMask == 0 && h.waypoints.isEmpty()
                && h.activeVignette == null && h.activeCrosshair == null);
    }

    /** Вход игрока: клиент начинает с пустого HUD, поэтому отправляем всё сохранённое состояние целиком (включая persistent waypoints). */
    public static void onLogin(ServerPlayer player) {
        server = player.getServer();
        UUID uuid = player.getUUID();
        LinkedHashMap<String, HudOp.Waypoint> savedWps = PERSISTENT_WAYPOINTS.get(uuid);
        PlayerHud hud = HUDS.get(uuid);
        if (savedWps != null && !savedWps.isEmpty()) {
            if (hud == null) {
                hud = hud(player);
            }
            for (HudOp.Waypoint wp : savedWps.values()) {
                hud.waypoints.putIfAbsent(wp.id(), wp);
                hud.waypointOwners.putIfAbsent(wp.id(), NO_OWNER);
            }
        }
        if (hud == null) {
            return;
        }
        if (!hud.bindings.isEmpty()) {
            var loginCtx = new com.scriptcraft.script.runtime.ExecutionContext(server, player, null);
            for (String elId : List.copyOf(hud.bindings.keySet())) {
                try {
                    refresh(new Watch(uuid, elId), loginCtx);
                } catch (Throwable ignored) {
                }
            }
            PENDING.remove(uuid);
        }
        List<HudOp> ops = new ArrayList<>();
        if (!hud.entries.isEmpty()) {
            ops.add(new HudOp.Put(List.copyOf(hud.entries.values())));
        }
        if (hud.vanillaMask != 0) {
            ops.add(new HudOp.Vanilla(hud.vanillaMask));
        }
        ops.addAll(hud.waypoints.values());
        if (hud.activeVignette != null) {
            ops.add(hud.activeVignette);
        }
        if (hud.activeCrosshair != null) {
            ops.add(hud.activeCrosshair);
        }
        if (!ops.isEmpty()) {
            sendImmediate(player, ops);
        }
    }

    /** Периодическое сохранение постоянных вейпоинтов на диск (раз в 5 секунд при наличии изменений). */
    public static void tickWaypoints() {
        if (!waypointsDirty) return;
        if (++waypointsSaveTicks >= 100) {
            waypointsSaveTicks = 0;
            savePersistentWaypoints();
        }
    }

    /** Загрузка сохранённых (persistent) вейпоинтов из scriptcraft/variables/waypoints.json при старте сервера. */
    public static void loadPersistentWaypoints() {
        PERSISTENT_WAYPOINTS.clear();
        waypointsDirty = false;
        waypointsSaveTicks = 0;
        Path file = ModPaths.variables().resolve("waypoints.json");
        if (!Files.isRegularFile(file)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonElement rootEl = JsonParser.parseReader(reader);
            if (!rootEl.isJsonObject()) return;
            JsonObject root = rootEl.getAsJsonObject();
            int loaded = 0;
            for (Map.Entry<String, JsonElement> pe : root.entrySet()) {
                UUID uuid;
                try {
                    uuid = UUID.fromString(pe.getKey());
                } catch (IllegalArgumentException ignored) {
                    continue;
                }
                if (!pe.getValue().isJsonObject()) continue;
                LinkedHashMap<String, HudOp.Waypoint> map = new LinkedHashMap<>();
                for (Map.Entry<String, JsonElement> we : pe.getValue().getAsJsonObject().entrySet()) {
                    if (!we.getValue().isJsonObject()) continue;
                    JsonObject o = we.getValue().getAsJsonObject();
                    HudOp.Waypoint wp = waypointFromJson(we.getKey(), o);
                    if (wp != null) {
                        map.put(wp.id(), wp);
                        loaded++;
                    }
                }
                if (!map.isEmpty()) {
                    PERSISTENT_WAYPOINTS.put(uuid, map);
                }
            }
            if (loaded > 0) {
                ScriptCraft.LOGGER.info("[ScriptCraft] Загружено постоянных вейпоинтов: {}", loaded);
            }
        } catch (Exception e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось прочитать waypoints.json: {}", e.toString());
        }
    }

    /** Сохранение постоянных (persistent) вейпоинтов на диск в scriptcraft/variables/waypoints.json. */
    public static void savePersistentWaypoints() {
        if (!waypointsDirty) return;
        waypointsDirty = false;
        Path file = ModPaths.variables().resolve("waypoints.json");
        try {
            if (PERSISTENT_WAYPOINTS.isEmpty()) {
                Files.deleteIfExists(file);
                return;
            }
            Files.createDirectories(file.getParent());
            JsonObject root = new JsonObject();
            for (Map.Entry<UUID, LinkedHashMap<String, HudOp.Waypoint>> pe : PERSISTENT_WAYPOINTS.entrySet()) {
                if (pe.getValue().isEmpty()) continue;
                JsonObject pObj = new JsonObject();
                for (HudOp.Waypoint wp : pe.getValue().values()) {
                    pObj.add(wp.id(), waypointToJson(wp));
                }
                root.add(pe.getKey().toString(), pObj);
            }
            Path tmp = file.resolveSibling("waypoints.json.tmp");
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                WP_GSON.toJson(root, w);
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось сохранить waypoints.json: {}", e.toString());
        }
    }

    private static JsonObject waypointToJson(HudOp.Waypoint wp) {
        JsonObject o = new JsonObject();
        o.addProperty("dim", wp.dimension());
        o.addProperty("x", wp.x());
        o.addProperty("y", wp.y());
        o.addProperty("z", wp.z());
        o.addProperty("label", wp.label());
        o.addProperty("icon", wp.icon());
        o.addProperty("color", wp.color());
        o.addProperty("clampEdge", wp.clampEdge());
        o.addProperty("maxDist", wp.maxDist());
        o.addProperty("iconW", wp.iconW());
        o.addProperty("iconH", wp.iconH());
        o.addProperty("iconColor", wp.iconColor());
        o.addProperty("font", wp.font());
        o.addProperty("fontSize", wp.fontSize());
        o.addProperty("textScale", wp.textScale());
        o.addProperty("lineSpacing", wp.lineSpacing());
        o.addProperty("align", wp.align());
        o.addProperty("shadow", wp.shadow());
        o.addProperty("showDistance", wp.showDistance());
        o.addProperty("bgColor", wp.bgColor());
        o.addProperty("borderColor", wp.borderColor());
        o.addProperty("radius", wp.radius());
        o.addProperty("pad", wp.pad());
        o.addProperty("textOffsetX", wp.textOffsetX());
        o.addProperty("textOffsetY", wp.textOffsetY());
        o.addProperty("minDist", wp.minDist());
        o.addProperty("fadeDist", wp.fadeDist());
        o.addProperty("distScale", wp.distScale());
        o.addProperty("anim", wp.anim());
        o.addProperty("beam", wp.beam());
        o.addProperty("beamColor", wp.beamColor());
        o.addProperty("nearFadeDist", wp.nearFadeDist());
        o.addProperty("distanceFormat", wp.distanceFormat() == null ? "" : wp.distanceFormat());
        o.addProperty("textAnim", wp.textAnim() == null ? "" : wp.textAnim());
        o.addProperty("animSpeed", wp.animSpeed());
        o.addProperty("animStrength", wp.animStrength());
        o.addProperty("textAnimLoop", wp.textAnimLoop());
        return o;
    }

    @Nullable
    private static HudOp.Waypoint waypointFromJson(String id, JsonObject o) {
        try {
            return new HudOp.Waypoint(
                    id,
                    o.has("dim") ? o.get("dim").getAsString() : "",
                    o.has("x") ? o.get("x").getAsDouble() : 0.0,
                    o.has("y") ? o.get("y").getAsDouble() : 64.0,
                    o.has("z") ? o.get("z").getAsDouble() : 0.0,
                    o.has("label") ? o.get("label").getAsString() : "",
                    o.has("icon") ? o.get("icon").getAsString() : "",
                    o.has("color") ? o.get("color").getAsInt() : 0xFFFFD166,
                    !o.has("clampEdge") || o.get("clampEdge").getAsBoolean(),
                    o.has("maxDist") ? o.get("maxDist").getAsDouble() : 0.0,
                    o.has("iconW") ? o.get("iconW").getAsInt() : 14,
                    o.has("iconH") ? o.get("iconH").getAsInt() : 14,
                    o.has("iconColor") ? o.get("iconColor").getAsInt() : 0,
                    o.has("font") ? o.get("font").getAsString() : "",
                    o.has("fontSize") ? o.get("fontSize").getAsInt() : 0,
                    o.has("textScale") ? o.get("textScale").getAsFloat() : 1.0f,
                    o.has("lineSpacing") ? o.get("lineSpacing").getAsInt() : 2,
                    o.has("align") ? o.get("align").getAsByte() : (byte) 1,
                    !o.has("shadow") || o.get("shadow").getAsBoolean(),
                    o.has("showDistance") && o.get("showDistance").getAsBoolean(),
                    o.has("bgColor") ? o.get("bgColor").getAsInt() : HudOp.Waypoint.DEFAULT_BG,
                    o.has("borderColor") ? o.get("borderColor").getAsInt() : 0,
                    o.has("radius") ? o.get("radius").getAsInt() : 3,
                    o.has("pad") ? o.get("pad").getAsInt() : 3,
                    o.has("textOffsetX") ? o.get("textOffsetX").getAsInt() : 0,
                    o.has("textOffsetY") ? o.get("textOffsetY").getAsInt() : 0,
                    o.has("minDist") ? o.get("minDist").getAsDouble() : 0.0,
                    o.has("fadeDist") ? o.get("fadeDist").getAsDouble() : 0.0,
                    o.has("distScale") && o.get("distScale").getAsBoolean(),
                    o.has("anim") ? o.get("anim").getAsString() : "",
                    o.has("beam") && o.get("beam").getAsBoolean(),
                    true,
                    o.has("beamColor") ? o.get("beamColor").getAsInt() : 0,
                    o.has("nearFadeDist") ? o.get("nearFadeDist").getAsDouble() : 0.0,
                    o.has("distanceFormat") ? o.get("distanceFormat").getAsString() : "",
                    o.has("textAnim") ? o.get("textAnim").getAsString() : "",
                    o.has("animSpeed") ? o.get("animSpeed").getAsFloat() : 1.0f,
                    o.has("animStrength") ? o.get("animStrength").getAsFloat() : 1.0f,
                    !o.has("textAnimLoop") || o.get("textAnimLoop").getAsBoolean()
            );
        } catch (Exception e) {
            return null;
        }
    }

    /** Остановка сервера (в одиночной игре — выход из мира): сохраняем persistent waypoints и очищаем память. */
    public static void onServerStopped() {
        savePersistentWaypoints();
        HUDS.clear();
        PERSISTENT_WAYPOINTS.clear();
        BY_VAR.clear();
        BY_ATTR.clear();
        LIVE_EXPRS.clear();
        liveExprTick = 0;
        PENDING.clear();
        waypointsDirty = false;
        waypointsSaveTicks = 0;
        server = null;
    }

    /** Обновляет HUD-полосы/тексты игрока, привязанные к кастомному атрибуту {@code attrId}. */
    public static void onAttributeChange(UUID playerId, String attrId) {
        if (playerId == null || attrId == null || attrId.isEmpty()) {
            return;
        }
        String key = attrId.strip().toLowerCase(Locale.ROOT);
        Set<Watch> matched = new HashSet<>();
        Set<Watch> direct = BY_ATTR.get(key);
        if (direct != null) matched.addAll(direct);
        String scPrefix = ScriptCraft.MODID + ":";
        if (key.startsWith(scPrefix)) {
            Set<Watch> bare = BY_ATTR.get(key.substring(scPrefix.length()));
            if (bare != null) matched.addAll(bare);
        } else if (key.indexOf(':') < 0) {
            Set<Watch> pref = BY_ATTR.get(scPrefix + key);
            if (pref != null) matched.addAll(pref);
        }
        if (matched.isEmpty()) {
            return;
        }
        for (Watch w : matched) {
            if (playerId.equals(w.player())) {
                try {
                    refresh(w, null);
                } catch (Throwable t) {
                    ScriptCraft.LOGGER.debug("[ScriptCraft] HudManager.onAttributeChange refresh error for '{}': {}", w.elementId(), t.toString());
                }
            }
        }
    }

    /**
     * Обновляет живые серверные выражения HUD (%prefix%, %suffix%, %group%, %online%, %tps%, %world%,
     * %region ...%, bar value <expr>, list from {x::*} и т.д.) перед flushDirty().
     * Пакет клиенту уходит только если итоговое значение/текст реально изменились.
     */
    public static void tickLiveExpressions(@Nullable MinecraftServer srv) {
        if (LIVE_EXPRS.isEmpty()) {
            return;
        }
        MinecraftServer targetServer = srv != null ? srv : server;
        if (targetServer == null) {
            return;
        }
        server = targetServer;
        int size = LIVE_EXPRS.size();
        int period = size <= 64 ? 1 : (size <= 256 ? 2 : 4);
        if ((++liveExprTick % period) != 0) {
            return;
        }
        Map<UUID, com.scriptcraft.script.runtime.ExecutionContext> ctxCache = new HashMap<>();
        for (Watch w : List.copyOf(LIVE_EXPRS)) {
            ServerPlayer online = targetServer.getPlayerList().getPlayer(w.player());
            if (online == null) {
                continue;
            }
            com.scriptcraft.script.runtime.ExecutionContext ctx = ctxCache.computeIfAbsent(
                    w.player(), u -> new com.scriptcraft.script.runtime.ExecutionContext(targetServer, online, null));
            try {
                refresh(w, ctx);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void refresh(Watch watch, @Nullable com.scriptcraft.script.runtime.ExecutionContext reusedCtx) {
        PlayerHud hud = HUDS.get(watch.player());
        HudBinding binding = hud == null ? null : hud.bindings.get(watch.elementId());
        String entryKey = resolveEntryKey(hud, watch.elementId());
        if (hud == null || binding == null || entryKey == null) {
            if (hud != null && binding != null) {
                dropElement(hud, watch.player(), watch.elementId());
            } else {
                BY_VAR.values().forEach(set -> set.remove(watch));
                BY_VAR.values().removeIf(Set::isEmpty);
                BY_ATTR.values().forEach(set -> set.remove(watch));
                BY_ATTR.values().removeIf(Set::isEmpty);
                LIVE_EXPRS.remove(watch);
            }
            return;
        }
        ServerPlayer online = server == null ? null : server.getPlayerList().getPlayer(watch.player());
        com.scriptcraft.script.runtime.ExecutionContext ctx = reusedCtx;
        if (ctx == null && (online != null || server != null)) {
            ctx = new com.scriptcraft.script.runtime.ExecutionContext(server, online, null);
        }
        if (binding.text() != null) {
            String nextText = ctx != null
                    ? com.scriptcraft.script.runtime.ExecutionContext.evaluateWithContext(binding.text(), ctx)
                    : com.scriptcraft.script.runtime.ExecutionContext.evaluateForPlayer(binding.text(), online, server);
            applyText(watch.player(), entryKey, nextText);
        }
        if (binding.value() != null || binding.max() != null || binding.valueExpr() != null || binding.maxExpr() != null) {
            String value = null;
            if (binding.value() != null) {
                value = normalizeBarEvaluated(ctx != null
                        ? com.scriptcraft.script.runtime.ExecutionContext.evaluateWithContext(binding.value(), ctx)
                        : com.scriptcraft.script.runtime.ExecutionContext.evaluateForPlayer(binding.value(), online, server));
            } else if (binding.valueExpr() != null && ctx != null) {
                value = evaluateBarAst(binding.valueExpr(), ctx);
            }
            String max = null;
            if (binding.max() != null) {
                max = normalizeBarEvaluated(ctx != null
                        ? com.scriptcraft.script.runtime.ExecutionContext.evaluateWithContext(binding.max(), ctx)
                        : com.scriptcraft.script.runtime.ExecutionContext.evaluateForPlayer(binding.max(), online, server));
            } else if (binding.maxExpr() != null && ctx != null) {
                max = evaluateBarAst(binding.maxExpr(), ctx);
            }
            applyBar(watch.player(), entryKey, value, max);
        }
        if (binding.elementTemplate() != null && ctx != null) {
            boolean prevUi = ctx.enterUiFormat();
            try {
                com.scriptcraft.screen.ScreenElement nextEl = com.scriptcraft.script.runtime.VariableLists
                        .expand(binding.elementTemplate(), ctx)
                        .format(ctx.uiFormatter(false));
                applyElement(watch.player(), entryKey, nextEl);
            } finally {
                ctx.exitUiFormat(prevUi);
            }
        }
    }

    @Nullable
    private static String normalizeBarEvaluated(@Nullable String raw) {
        if (raw == null) return null;
        String s = raw.strip();
        if (s.isEmpty() || "<none>".equals(s)) {
            return "0";
        }
        return s;
    }

    @Nullable
    private static String evaluateBarAst(com.scriptcraft.script.runtime.Expression expr,
                                         com.scriptcraft.script.runtime.ExecutionContext ctx) {
        try {
            Object v = expr.evaluate(ctx);
            if (v instanceof String s && com.scriptcraft.screen.BarElement.isSource(s)) {
                return s.strip().toLowerCase(Locale.ROOT);
            }
            Double d = com.scriptcraft.script.runtime.Expression.toNumber(v);
            if (d != null && Double.isFinite(d)) {
                return com.scriptcraft.script.runtime.Expression.toText(d);
            }
            return v == null ? "0" : com.scriptcraft.script.runtime.Expression.toText(v);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static void applyElement(UUID uuid, String id, @Nullable com.scriptcraft.screen.ScreenElement nextEl) {
        PlayerHud hud = HUDS.get(uuid);
        HudEntry entry = hud == null ? null : hud.entries.get(id);
        if (entry == null || nextEl == null) {
            return;
        }
        HudEntry updated = applyGroupOffsets(hud, entry.withElement(nextEl));
        if (updated.equals(entry)) {
            return;
        }
        hud.entries.put(id, updated);
        ServerPlayer online = server == null ? null : server.getPlayerList().getPlayer(uuid);
        if (online != null) {
            send(online, List.of(new HudOp.Put(List.of(updated))));
        }
    }

    private static void applyText(UUID uuid, String id, String text) {
        PlayerHud hud = HUDS.get(uuid);
        HudEntry entry = hud == null ? null : hud.entries.get(id);
        if (entry == null) {
            return;
        }
        HudEntry updated = entry.withText(text);
        if (updated == null || updated.equals(entry)) {
            return;
        }
        hud.entries.put(id, updated);
        ServerPlayer online = server == null ? null : server.getPlayerList().getPlayer(uuid);
        if (online != null) {
            send(online, List.of(new HudOp.Text(id, text)));
        }
    }

    private static void applyBar(UUID uuid, String id, @Nullable String value, @Nullable String max) {
        PlayerHud hud = HUDS.get(uuid);
        HudEntry entry = hud == null ? null : hud.entries.get(id);
        if (entry == null || !(entry.element() instanceof com.scriptcraft.screen.BarElement bar)) {
            return;
        }
        String v = value != null ? value : bar.value();
        String m = max != null ? max : bar.max();
        if (v.equals(bar.value()) && m.equals(bar.max())) {
            return;
        }
        hud.entries.put(id, Objects.requireNonNull(entry.withValues(v, m)));
        ServerPlayer online = server == null ? null : server.getPlayerList().getPlayer(uuid);
        if (online != null) {
            send(online, List.of(new HudOp.Value(id, v, m)));
        }
    }

    private static void install(UUID uuid, PlayerHud hud, List<HudBinding> bindings) {
        for (HudBinding binding : bindings) {
            installOne(uuid, hud, binding);
        }
    }

    private static void installOne(UUID uuid, PlayerHud hud, HudBinding binding) {
        dropElement(hud, uuid, binding.id());
        if (binding.isEmpty()) {
            return;
        }
        hud.bindings.put(binding.id(), binding);
        Watch watch = new Watch(uuid, binding.id());
        Set<String> names = new HashSet<>();
        binding.collectNames(names);
        for (String name : names) {
            BY_VAR.computeIfAbsent(name, k -> new HashSet<>()).add(watch);
        }
        Set<String> attrs = new HashSet<>();
        binding.collectAttributes(attrs);
        for (String attr : attrs) {
            BY_ATTR.computeIfAbsent(attr, k -> new HashSet<>()).add(watch);
        }
        if (binding.hasLiveExpr() || binding.valueExpr() != null || binding.maxExpr() != null) {
            LIVE_EXPRS.add(watch);
        }
    }

    private static void dropAll(UUID uuid, PlayerHud hud) {
        for (String id : List.copyOf(hud.bindings.keySet())) {
            dropElement(hud, uuid, id);
        }
    }

    private static void dropElement(PlayerHud hud, UUID uuid, String id) {
        HudBinding binding = hud.bindings.remove(id);
        if (binding == null) {
            return;
        }
        Set<String> names = new HashSet<>();
        binding.collectNames(names);
        Watch watch = new Watch(uuid, id);
        for (String name : names) {
            Set<Watch> set = BY_VAR.get(name);
            if (set == null) {
                continue;
            }
            set.remove(watch);
            if (set.isEmpty()) {
                BY_VAR.remove(name);
            }
        }
        Set<String> attrs = new HashSet<>();
        binding.collectAttributes(attrs);
        for (String attr : attrs) {
            Set<Watch> set = BY_ATTR.get(attr);
            if (set == null) {
                continue;
            }
            set.remove(watch);
            if (set.isEmpty()) {
                BY_ATTR.remove(attr);
            }
        }
        LIVE_EXPRS.remove(watch);
    }

    // ==================== ЗАПРОСЫ ПО ВЕЙПОИНТАМ (v1.4.1) ====================

    /** Возвращает активный вейпоинт игрока по ID (с регистронезависимым фоллбэком) или null. */
    @Nullable
    public static HudOp.Waypoint getWaypoint(@Nullable ServerPlayer player, @Nullable String id) {
        if (player == null || id == null || id.isBlank()) {
            return null;
        }
        PlayerHud hud = HUDS.get(player.getUUID());
        if (hud == null || hud.waypoints.isEmpty()) {
            return null;
        }
        String clean = id.strip();
        HudOp.Waypoint exact = hud.waypoints.get(clean);
        if (exact != null) {
            return exact;
        }
        for (HudOp.Waypoint wp : hud.waypoints.values()) {
            if (wp.id().equalsIgnoreCase(clean)) {
                return wp;
            }
        }
        return null;
    }

    /** Все активные вейпоинты игрока (порядок добавления). */
    public static List<HudOp.Waypoint> waypointsOf(@Nullable ServerPlayer player) {
        if (player == null) {
            return List.of();
        }
        PlayerHud hud = HUDS.get(player.getUUID());
        if (hud == null || hud.waypoints.isEmpty()) {
            return List.of();
        }
        return new ArrayList<>(hud.waypoints.values());
    }

    private static boolean sameDimension(HudOp.Waypoint wp, @Nullable String dimId) {
        if (dimId == null || dimId.isEmpty() || wp.dimension() == null || wp.dimension().isEmpty()) {
            return true;
        }
        return wp.dimension().equalsIgnoreCase(dimId);
    }

    /** 3D-расстояние от вейпоинта до точки. */
    public static double distanceToWaypoint(HudOp.Waypoint wp, double x, double y, double z) {
        double dx = wp.x() - x;
        double dy = wp.y() - y;
        double dz = wp.z() - z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Вейпоинты игрока в радиусе от точки (отсортированы по возрастанию расстояния). */
    public static List<HudOp.Waypoint> waypointsInRadius(@Nullable ServerPlayer player, @Nullable String dimId,
                                                         double cx, double cy, double cz, double radius) {
        if (player == null || radius < 0.0) {
            return List.of();
        }
        PlayerHud hud = HUDS.get(player.getUUID());
        if (hud == null || hud.waypoints.isEmpty()) {
            return List.of();
        }
        double r2 = radius * radius + 1e-6;
        List<HudOp.Waypoint> matched = new ArrayList<>();
        for (HudOp.Waypoint wp : hud.waypoints.values()) {
            if (!sameDimension(wp, dimId)) continue;
            double dx = wp.x() - cx, dy = wp.y() - cy, dz = wp.z() - cz;
            if (dx * dx + dy * dy + dz * dz <= r2) {
                matched.add(wp);
            }
        }
        matched.sort(java.util.Comparator.comparingDouble(w -> {
            double dx = w.x() - cx, dy = w.y() - cy, dz = w.z() - cz;
            return dx * dx + dy * dy + dz * dz;
        }));
        return matched;
    }

    /** Проверяет, есть ли у игрока вейпоинт (конкретный id или любой, если id == null) в заданном радиусе (radius < 0 = любой радиус). */
    public static boolean hasWaypoint(@Nullable ServerPlayer player, @Nullable String idFilter,
                                      @Nullable String dimId, double cx, double cy, double cz, double radius) {
        if (player == null) {
            return false;
        }
        if (idFilter != null && !idFilter.isBlank()) {
            HudOp.Waypoint wp = getWaypoint(player, idFilter);
            if (wp == null) return false;
            if (radius < 0.0) return true;
            if (!sameDimension(wp, dimId)) return false;
            return distanceToWaypoint(wp, cx, cy, cz) <= radius + 1e-6;
        }
        if (radius < 0.0) {
            return !waypointsOf(player).isEmpty();
        }
        return !waypointsInRadius(player, dimId, cx, cy, cz, radius).isEmpty();
    }

    /** Ближайший вейпоинт игрока (maxRadius <= 0 = без ограничения радиуса). */
    @Nullable
    public static HudOp.Waypoint nearestWaypoint(@Nullable ServerPlayer player, @Nullable String dimId,
                                                 double cx, double cy, double cz, double maxRadius) {
        if (player == null) return null;
        PlayerHud hud = HUDS.get(player.getUUID());
        if (hud == null || hud.waypoints.isEmpty()) return null;
        double bestD2 = maxRadius > 0.0 ? (maxRadius * maxRadius + 1e-6) : Double.POSITIVE_INFINITY;
        HudOp.Waypoint best = null;
        for (HudOp.Waypoint wp : hud.waypoints.values()) {
            if (!sameDimension(wp, dimId)) continue;
            double dx = wp.x() - cx, dy = wp.y() - cy, dz = wp.z() - cz;
            double d2 = dx * dx + dy * dy + dz * dz;
            if (d2 <= bestD2) {
                bestD2 = d2;
                best = wp;
            }
        }
        return best;
    }
}
