package com.scriptcraft.screen;

import com.scriptcraft.hud.HudBinding;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.OpenScreenPacket;
import com.scriptcraft.script.InputSync;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.runtime.ExecutionContext;
import com.scriptcraft.script.runtime.Expression;
import com.scriptcraft.script.runtime.ScriptEvent;
import com.scriptcraft.script.runtime.VariableLists;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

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
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

/**
 * Серверное состояние открытых кастомных экранов (open screen):
 * - знает, какой экран сейчас открыт у каждого игрока;
 * - не отправляет пакеты, если содержимое экрана не изменилось;
 * - батчит все изменения элементов за тик в один дельта-пакет (отправляются только изменённые id);
 * - пересобирает InputSync только при изменении действий элементов;
 * - очищает колбэки и вызывает on screen open / on screen close.
 */
public final class ScreenManager {
    public static final String PATCH_PREFIX = "\0upd:";
    public static final String DELTA_PREFIX = "\0dlt:";
    public static final String CLOSE_TOKEN = "\0close";

    private static final class PlayerScreen {
        String title;
        final List<ScreenElement> elements = new ArrayList<>();
        final Map<String, Integer> idIndex = new HashMap<>();
        final Map<String, Object> values = new ConcurrentHashMap<>();
        final Map<String, ScreenElement> dirtyDelta = new LinkedHashMap<>();
        final Map<String, int[]> groupOffsets = new HashMap<>();
        /** Живые привязки (переменные, атрибуты, серверные выражения) по slotKey ("id:..." или "idx:..."). */
        final Map<String, HudBinding> bindings = new HashMap<>();
        boolean dimBackground = true;
        ScreenAnim anim = ScreenAnim.NONE;
        boolean dimDirty;
        boolean fullDirty;
        boolean actionsDirty;

        PlayerScreen(String title, List<ScreenElement> initial, boolean dimBackground, ScreenAnim anim) {
            this.title = title;
            this.dimBackground = dimBackground;
            this.anim = anim == null ? ScreenAnim.NONE : anim;
            this.elements.addAll(initial);
            rebuildIndex();
            seedValues(initial);
        }

        void rebuildIndex() {
            idIndex.clear();
            for (int i = 0; i < elements.size(); i++) {
                String id = ScreenMeta.elementId(elements.get(i));
                if (!id.isEmpty()) {
                    idIndex.putIfAbsent(id.toLowerCase(Locale.ROOT), i);
                }
            }
        }

        int indexOf(String id) {
            if (id == null || id.isEmpty()) {
                return -1;
            }
            Integer idx = idIndex.get(id.toLowerCase(Locale.ROOT));
            if (idx != null && idx >= 0 && idx < elements.size()
                    && id.equalsIgnoreCase(ScreenMeta.elementId(elements.get(idx)))) {
                return idx;
            }
            return -1;
        }

        void seedValues(List<ScreenElement> list) {
            for (ScreenElement e : list) {
                String id = ScreenMeta.elementId(e);
                if (id.isEmpty()) continue;
                String key = id.toLowerCase(Locale.ROOT);
                if (e instanceof InputElement in) values.put(key, in.value());
                else if (e instanceof SliderElement sl) values.put(key, sl.value());
                else if (e instanceof ToggleElement tg) values.put(key, tg.value());
            }
        }
    }

    private static final Map<UUID, PlayerScreen> OPEN = new ConcurrentHashMap<>();
    private static final Set<UUID> DIRTY_PLAYERS = ConcurrentHashMap.newKeySet();
    /** Последние сохранённые смещения перетаскивания (dx, dy) по группам/элементам для каждого игрока. */
    private static final Map<UUID, Map<String, int[]>> DRAG_OFFSETS = new ConcurrentHashMap<>();

    /** Живые подписки открытых GUI на переменные, кастомные атрибуты и серверные выражения (как в HudManager). */
    private record Watch(UUID player, String slotKey) {
    }

    private static final Map<String, Set<Watch>> BY_VAR = new HashMap<>();
    private static final Map<String, Set<Watch>> BY_ATTR = new HashMap<>();
    private static final Set<Watch> LIVE_EXPRS = new HashSet<>();
    private static int liveExprTick = 0;
    @Nullable
    private static MinecraftServer server;

    private ScreenManager() {
    }

    @Nullable
    public static String activeScreen(ServerPlayer player) {
        if (player == null) {
            return null;
        }
        PlayerScreen ps = OPEN.get(player.getUUID());
        return ps == null ? null : ps.title;
    }

    public static boolean hasScreenOpen(ServerPlayer player, @Nullable String expectedTitle) {
        String active = activeScreen(player);
        if (active == null) {
            return false;
        }
        return expectedTitle == null || expectedTitle.isEmpty() || active.equalsIgnoreCase(expectedTitle);
    }

    /**
     * Открывает экран или обновляет уже открытый экран с тем же заголовком.
     * Если у игрока уже открыт экран с точно таким же заголовком и элементами — пакет не отправляется.
     */
    public static void open(ServerPlayer player, String title, List<ScreenElement> elements) {
        open(player, title, elements, true);
    }

    public static void open(ServerPlayer player, String title, List<ScreenElement> elements, boolean dimBackground) {
        open(player, title, elements, dimBackground, ScreenAnim.NONE);
    }

    public static void open(ServerPlayer player, String title, List<ScreenElement> elements, boolean dimBackground, ScreenAnim anim) {
        open(player, title, elements, dimBackground, anim, List.of());
    }

    public static void open(ServerPlayer player, String title, List<ScreenElement> elements, boolean dimBackground, ScreenAnim anim,
                            List<HudBinding> bindings) {
        if (player == null) {
            return;
        }
        server = player.getServer();
        ScreenAnim cleanAnim = anim == null ? ScreenAnim.NONE : anim;
        UUID uuid = player.getUUID();
        PlayerScreen prev = OPEN.get(uuid);
        boolean sameTitle = prev != null && Objects.equals(prev.title, title);
        if (sameTitle && prev.dimBackground == dimBackground && Objects.equals(prev.anim, cleanAnim) && prev.elements.equals(elements)) {
            if (bindings != null && !bindings.isEmpty()) {
                dropAllBindings(uuid, prev);
                installBindings(uuid, prev, bindings);
            }
            return;
        }
        DIRTY_PLAYERS.remove(uuid);
        if (prev != null) {
            dropAllBindings(uuid, prev);
        }
        PlayerScreen next = new PlayerScreen(title, elements, dimBackground, cleanAnim);
        OPEN.put(uuid, next);
        if (!sameTitle) {
            var ctx = ScriptLoader.fireEvent(ScriptEvent.SCREEN_OPEN, player, Map.of("screen", title));
            if (OPEN.get(uuid) != next) return;
            if (ctx != null && ctx.isCancelled()) {
                if (prev == null) {
                    OPEN.remove(uuid);
                } else {
                    OPEN.put(uuid, prev);
                    reinstallAllBindings(uuid, prev);
                }
                return;
            }
        }
        if (bindings != null && !bindings.isEmpty()) {
            installBindings(uuid, next, bindings);
        }
        InputSync.allowScreenElements(player, elements);
        if (!sameTitle) com.scriptcraft.script.InputPolicy.refresh(player);
        if (sameTitle) {
            ModNetwork.sendTo(player, new OpenScreenPacket(new ScreenDescription(PATCH_PREFIX + title, List.copyOf(elements), dimBackground, cleanAnim)));
        } else {
            ModNetwork.sendTo(player, new OpenScreenPacket(new ScreenDescription(title, List.copyOf(elements), dimBackground, cleanAnim)));
        }
    }

    public static void setDimBackground(ServerPlayer player, boolean dimBackground) {
        if (player == null) {
            return;
        }
        PlayerScreen ps = OPEN.get(player.getUUID());
        if (ps != null && ps.dimBackground != dimBackground) {
            ps.dimBackground = dimBackground;
            ps.dimDirty = true;
            DIRTY_PLAYERS.add(player.getUUID());
        }
    }

    /**
     * Добавляет или заменяет по id элементы уже открытого экрана без его пересоздания.
     * Изменения батчатся до конца серверного тика и отправляются одним дельта-пакетом.
     */
    public static void updateElements(ServerPlayer player, @Nullable String titleFilter, List<ScreenElement> patch) {
        updateElements(player, titleFilter, patch, List.of());
    }

    public static void updateElements(ServerPlayer player, @Nullable String titleFilter, List<ScreenElement> patch,
                                      List<HudBinding> bindings) {
        if (player == null || patch.isEmpty()) {
            return;
        }
        server = player.getServer();
        UUID uuid = player.getUUID();
        PlayerScreen ps = OPEN.get(uuid);
        if (ps == null) {
            if (titleFilter != null && !titleFilter.isEmpty()) {
                open(player, titleFilter, patch, true, ScreenAnim.NONE, bindings);
            }
            return;
        }
        if (titleFilter != null && !titleFilter.isEmpty() && !ps.title.equalsIgnoreCase(titleFilter)) {
            return;
        }
        boolean changed = false;
        for (int pi = 0; pi < patch.size(); pi++) {
            ScreenElement rawItem = patch.get(pi);
            HudBinding rawBinding = (bindings != null && pi < bindings.size()) ? bindings.get(pi) : null;
            ScreenElement item = rawItem;
            if (!ps.groupOffsets.isEmpty()) {
                String grp = ScreenMeta.groupId(item);
                String eid = ScreenMeta.elementId(item);
                int[] off = !grp.isEmpty() ? ps.groupOffsets.get(grp.toLowerCase(Locale.ROOT)) : null;
                if (off == null && !eid.isEmpty()) {
                    off = ps.groupOffsets.get(eid.toLowerCase(Locale.ROOT));
                }
                if (off != null && (off[0] != 0 || off[1] != 0)) {
                    item = ScreenMeta.offsetBy(item, off[0], off[1]);
                }
            }
            String id = ScreenMeta.elementId(item);
            if (!id.isEmpty()) {
                int idx = ps.indexOf(id);
                if (idx >= 0) {
                    String slotKey = "id:" + id.toLowerCase(Locale.ROOT);
                    installOneBinding(uuid, ps, slotKey, rawBinding);
                    ScreenElement old = ps.elements.get(idx);
                    if (!old.equals(item)) {
                        ps.elements.set(idx, item);
                        if (!Objects.equals(ScreenMeta.rawAction(ScreenMeta.elementPackedAction(old)),
                                ScreenMeta.rawAction(ScreenMeta.elementPackedAction(item)))) {
                            ps.actionsDirty = true;
                        }
                        ps.dirtyDelta.put(id.toLowerCase(Locale.ROOT), item);
                        changed = true;
                    }
                    continue;
                }
            }
            if (ps.elements.size() < ScreenDescription.MAX_ELEMENTS) {
                int nextIdx = ps.elements.size();
                ps.elements.add(item);
                String slotKey;
                if (!id.isEmpty()) {
                    ps.idIndex.putIfAbsent(id.toLowerCase(Locale.ROOT), nextIdx);
                    slotKey = "id:" + id.toLowerCase(Locale.ROOT);
                } else {
                    slotKey = "idx:" + nextIdx;
                }
                installOneBinding(uuid, ps, slotKey, rawBinding);
                ps.fullDirty = true;
                ps.actionsDirty = true;
                changed = true;
            }
        }
        if (changed) {
            ps.seedValues(patch);
            DIRTY_PLAYERS.add(uuid);
        }
    }

    @Nullable
    public static Object controlValue(ServerPlayer player, String id) {
        if (player == null || id == null || id.isEmpty()) {
            return null;
        }
        PlayerScreen ps = OPEN.get(player.getUUID());
        if (ps == null) {
            return null;
        }
        return ps.values.get(id.toLowerCase(Locale.ROOT));
    }

    /** Клиент изменил значение input / slider / toggle на открытом экране. */
    public static void onClientControl(ServerPlayer player, byte kind, String payload) {
        if (player == null || payload == null) {
            return;
        }
        PlayerScreen ps = OPEN.get(player.getUUID());
        if (ps == null) {
            return;
        }
        int sep = payload.indexOf('\0');
        if (sep <= 0) {
            return;
        }
        String id = payload.substring(0, sep);
        String rawVal = payload.substring(sep + 1);
        int idx = ps.indexOf(id);
        if (idx < 0) {
            return;
        }
        ScreenElement old = ps.elements.get(idx);
        Object parsedVal;
        ScreenElement updated;
        if (kind == com.scriptcraft.network.InputPacket.GUI_INPUT && old instanceof InputElement in) {
            String trimmed = rawVal.length() > in.maxLength() ? rawVal.substring(0, in.maxLength()) : rawVal;
            parsedVal = trimmed;
            updated = in.withValue(trimmed);
        } else if (kind == com.scriptcraft.network.InputPacket.GUI_SLIDER && old instanceof SliderElement sl) {
            double num;
            try {
                num = Double.parseDouble(rawVal);
                if (!Double.isFinite(num)) return;
            } catch (NumberFormatException e) {
                return;
            }
            SliderElement nextSl = sl.withValue(num);
            parsedVal = nextSl.value();
            updated = nextSl;
        } else if (kind == com.scriptcraft.network.InputPacket.GUI_TOGGLE && old instanceof ToggleElement tg) {
            boolean b = "true".equalsIgnoreCase(rawVal) || "1".equals(rawVal);
            parsedVal = b;
            updated = tg.withValue(b);
        } else {
            return;
        }
        String valueKey = id.toLowerCase(Locale.ROOT);
        Object previous = ps.values.put(valueKey, parsedVal);
        ps.elements.set(idx, updated);
        String valStr = com.scriptcraft.script.runtime.Expression.toText(parsedVal);
        var change = ScriptLoader.fireEvent(ScriptEvent.GUI_CHANGE, player, Map.of(
                "element", id,
                "value", valStr,
                "screen", ps.title));
        if (OPEN.get(player.getUUID()) != ps) return;
        if (change != null && change.isCancelled()) {
            if (idx < ps.elements.size() && ps.elements.get(idx) == updated) {
                ps.elements.set(idx, old);
                if (previous == null) ps.values.remove(valueKey);
                else ps.values.put(valueKey, previous);
                ModNetwork.sendTo(player, new OpenScreenPacket(new ScreenDescription(
                        DELTA_PREFIX + ps.title, List.of(old), ps.dimBackground)));
            }
            return;
        }
        String packedAct = ScreenMeta.elementPackedAction(updated);
        String rawAct = ScreenMeta.rawAction(packedAct);
        if (rawAct.startsWith("fn:")) {
            String escapedVal = valStr.replace("\\", "\\\\").replace("\"", "\\\"");
            String escapedId = id.replace("\\", "\\\\").replace("\"", "\\\"");
            String call = rawAct.substring(3).replace("%value%", escapedVal).replace("%element%", escapedId);
            if (InputSync.mayRunScreenFunc(player, rawAct.substring(3))) {
                ScriptLoader.runScreenFunction(player, call);
            }
        } else if (rawAct.startsWith("/") && player.getServer() != null) {
            String cmd = rawAct.substring(1).replace("%value%", valStr).replace("%element%", id).strip();
            if (!cmd.isEmpty()) {
                player.getServer().getCommands().performPrefixedCommand(player.createCommandSourceStack(), cmd);
            }
        }
    }

    /** Последнее смещение перетаскивания группы/элемента по X для выражения {@code drag x of "id"}. */
    public static int dragOffsetX(@Nullable ServerPlayer player, @Nullable String id) {
        int[] off = dragOffset(player, id);
        return off == null ? 0 : off[0];
    }

    /** Последнее смещение перетаскивания группы/элемента по Y для выражения {@code drag y of "id"}. */
    public static int dragOffsetY(@Nullable ServerPlayer player, @Nullable String id) {
        int[] off = dragOffset(player, id);
        return off == null ? 0 : off[1];
    }

    @Nullable
    private static int[] dragOffset(@Nullable ServerPlayer player, @Nullable String id) {
        if (player == null || id == null || id.isBlank()) return null;
        String key = id.strip().toLowerCase(Locale.ROOT);
        PlayerScreen ps = OPEN.get(player.getUUID());
        if (ps != null) {
            int[] openOff = ps.groupOffsets.get(key);
            if (openOff != null) return openOff;
        }
        Map<String, int[]> map = DRAG_OFFSETS.get(player.getUUID());
        if (map != null) {
            int[] saved = map.get(key);
            if (saved != null) return saved;
        }
        return com.scriptcraft.hud.HudManager.groupOffset(player, id);
    }

    private static boolean matchesGroupOrElement(ScreenElement el, String target) {
        String grp = ScreenMeta.groupId(el);
        if (!grp.isEmpty() && grp.equalsIgnoreCase(target)) return true;
        String eid = ScreenMeta.elementId(el);
        return !eid.isEmpty() && eid.equalsIgnoreCase(target);
    }

    /**
     * Смещает всю группу элементов (или один элемент) на открытом экране.
     * Если {@code relative == false}, задаёт абсолютное смещение (dx, dy) относительно исходных координат экрана.
     */
    public static void setGroupOffset(ServerPlayer player, String group, int dx, int dy, boolean relative) {
        if (player == null || group == null || group.isBlank()) return;
        String clean = group.strip();
        String key = clean.toLowerCase(Locale.ROOT);
        UUID uuid = player.getUUID();
        PlayerScreen ps = OPEN.get(uuid);
        if (ps == null) {
            Map<String, int[]> map = DRAG_OFFSETS.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>());
            int[] prev = map.getOrDefault(key, new int[]{0, 0});
            int nx = relative ? prev[0] + dx : dx;
            int ny = relative ? prev[1] + dy : dy;
            map.put(key, new int[]{nx, ny});
            return;
        }
        int[] prev = ps.groupOffsets.getOrDefault(key, new int[]{0, 0});
        int nx = relative ? prev[0] + dx : dx;
        int ny = relative ? prev[1] + dy : dy;
        int ddx = nx - prev[0];
        int ddy = ny - prev[1];
        ps.groupOffsets.put(key, new int[]{nx, ny});
        DRAG_OFFSETS.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>()).put(key, new int[]{nx, ny});
        if (ddx == 0 && ddy == 0) {
            return;
        }
        boolean changed = false;
        for (int i = 0; i < ps.elements.size(); i++) {
            ScreenElement el = ps.elements.get(i);
            if (matchesGroupOrElement(el, clean)) {
                ps.elements.set(i, ScreenMeta.offsetBy(el, ddx, ddy));
                changed = true;
            }
        }
        if (changed) {
            ps.fullDirty = true;
            DIRTY_PLAYERS.add(uuid);
        }
    }

    /**
     * Клиент перетаскивает группу или элемент мышью на открытом экране.
     * Формат payload: {@code group\0element\0x\0y\0dx\0dy\0idx}
     */
    public static void onClientDrag(ServerPlayer player, byte kind, String payload) {
        if (player == null || payload == null) return;
        UUID uuid = player.getUUID();
        PlayerScreen ps = OPEN.get(uuid);
        if (ps == null) return;
        String[] parts = payload.split("\0", -1);
        if (parts.length < 6) return;
        String group = parts[0].strip();
        String element = parts[1].strip();
        int x, y, dx, dy, fallbackIdx = -1;
        try {
            x = Integer.parseInt(parts[2]);
            y = Integer.parseInt(parts[3]);
            dx = Integer.parseInt(parts[4]);
            dy = Integer.parseInt(parts[5]);
            if (parts.length >= 7 && !parts[6].isEmpty()) {
                fallbackIdx = Integer.parseInt(parts[6]);
            }
        } catch (NumberFormatException ignored) {
            return;
        }
        String keyTarget = !group.isEmpty() ? group : element;
        String keyLower = keyTarget.toLowerCase(Locale.ROOT);
        int[] baseOff = keyLower.isEmpty() ? new int[]{0, 0} : ps.groupOffsets.getOrDefault(keyLower, new int[]{0, 0});
        int totalOffX = baseOff[0] + dx;
        int totalOffY = baseOff[1] + dy;

        if (!keyLower.isEmpty()) {
            DRAG_OFFSETS.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>()).put(keyLower, new int[]{totalOffX, totalOffY});
        }

        Map<String, String> ph = new LinkedHashMap<>();
        ph.put("group", group);
        ph.put("element", element);
        ph.put("screen", ps.title);
        ph.put("x", Integer.toString(x));
        ph.put("y", Integer.toString(y));
        ph.put("dx", Integer.toString(dx));
        ph.put("dy", Integer.toString(dy));
        ph.put("offset_x", Integer.toString(totalOffX));
        ph.put("offset_y", Integer.toString(totalOffY));

        if (kind == com.scriptcraft.network.InputPacket.GUI_DRAG_START) {
            var ctx = ScriptLoader.fireEvent(ScriptEvent.GUI_DRAG_START, player, ph);
            if (OPEN.get(uuid) != ps) return;
            if (ctx != null && ctx.isCancelled()) {
                ModNetwork.sendTo(player, new OpenScreenPacket(
                        new ScreenDescription(PATCH_PREFIX + ps.title, List.copyOf(ps.elements), ps.dimBackground, ps.anim)));
            }
            return;
        }
        if (kind == com.scriptcraft.network.InputPacket.GUI_DRAG) {
            var ctx = ScriptLoader.fireEvent(ScriptEvent.GUI_DRAG, player, ph);
            if (OPEN.get(uuid) != ps) return;
            if (ctx != null && ctx.isCancelled()) {
                if (!keyLower.isEmpty()) {
                    DRAG_OFFSETS.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>()).put(keyLower, new int[]{baseOff[0], baseOff[1]});
                }
                ModNetwork.sendTo(player, new OpenScreenPacket(
                        new ScreenDescription(PATCH_PREFIX + ps.title, List.copyOf(ps.elements), ps.dimBackground, ps.anim)));
            }
            return;
        }
        if (kind == com.scriptcraft.network.InputPacket.GUI_DRAG_END) {
            List<ScreenElement> prevElements = new ArrayList<>(ps.elements);
            int[] prevOff = new int[]{baseOff[0], baseOff[1]};
            if (dx != 0 || dy != 0) {
                boolean shifted = false;
                if (!group.isEmpty()) {
                    for (int i = 0; i < ps.elements.size(); i++) {
                        ScreenElement el = ps.elements.get(i);
                        if (group.equalsIgnoreCase(ScreenMeta.groupId(el))) {
                            ps.elements.set(i, ScreenMeta.offsetBy(el, dx, dy));
                            shifted = true;
                        }
                    }
                } else if (!element.isEmpty()) {
                    int idx = ps.indexOf(element);
                    if (idx >= 0) {
                        ps.elements.set(idx, ScreenMeta.offsetBy(ps.elements.get(idx), dx, dy));
                        shifted = true;
                    }
                } else if (fallbackIdx >= 0 && fallbackIdx < ps.elements.size()) {
                    ps.elements.set(fallbackIdx, ScreenMeta.offsetBy(ps.elements.get(fallbackIdx), dx, dy));
                    shifted = true;
                }
                if (shifted && !keyLower.isEmpty()) {
                    ps.groupOffsets.put(keyLower, new int[]{totalOffX, totalOffY});
                }
            }
            var ctx = ScriptLoader.fireEvent(ScriptEvent.GUI_DRAG_END, player, ph);
            if (OPEN.get(uuid) != ps) return;
            if (ctx != null && ctx.isCancelled()) {
                ps.elements.clear();
                ps.elements.addAll(prevElements);
                ps.rebuildIndex();
                if (!keyLower.isEmpty()) {
                    ps.groupOffsets.put(keyLower, prevOff);
                    DRAG_OFFSETS.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>()).put(keyLower, prevOff);
                }
                ModNetwork.sendTo(player, new OpenScreenPacket(
                        new ScreenDescription(PATCH_PREFIX + ps.title, List.copyOf(ps.elements), ps.dimBackground, ps.anim)));
            }
        }
    }

    public static void animatePosition(ServerPlayer player, String id, int x, int y, int durationMs) {
        if (player == null || id == null || id.isEmpty()) {
            return;
        }
        PlayerScreen ps = OPEN.get(player.getUUID());
        if (ps == null) {
            return;
        }
        int idx = ps.indexOf(id);
        if (idx < 0) {
            return;
        }
        ScreenElement old = ps.elements.get(idx);
        ScreenElement moved = ScreenMeta.withPosition(old, x, y);
        if (moved.equals(old)) {
            return;
        }
        ps.elements.set(idx, moved);
        ScreenElement packetEl = durationMs > 0 ? ScreenMeta.withTween(moved, durationMs) : moved;
        ps.dirtyDelta.put(id.toLowerCase(Locale.ROOT), packetEl);
        DIRTY_PLAYERS.add(player.getUUID());
    }

    public static void mutateElement(ServerPlayer player, String id, UnaryOperator<ScreenElement> mutator) {
        if (player == null || id == null || id.isEmpty()) {
            return;
        }
        PlayerScreen ps = OPEN.get(player.getUUID());
        if (ps == null) {
            return;
        }
        int idx = ps.indexOf(id);
        if (idx < 0) {
            return;
        }
        ScreenElement old = ps.elements.get(idx);
        ScreenElement next = mutator.apply(old);
        if (next != null && !next.equals(old)) {
            ps.elements.set(idx, next);
            ps.seedValues(List.of(next));
            ps.dirtyDelta.put(id.toLowerCase(Locale.ROOT), next);
            DIRTY_PLAYERS.add(player.getUUID());
        }
    }

    /**
     * Явная установка значения контрола из скрипта (set value of screen element "id" to ...).
     * Для InputElement дельта отправляется даже если значение на сервере совпало с прежним,
     * чтобы гарантированно сбросить локальный черновик в активном EditBox (например, после Enter).
     */
    public static void setControlValue(ServerPlayer player, String id, @Nullable Object rawVal) {
        if (player == null || id == null || id.isEmpty()) {
            return;
        }
        PlayerScreen ps = OPEN.get(player.getUUID());
        if (ps == null) {
            return;
        }
        int idx = ps.indexOf(id);
        if (idx < 0) {
            return;
        }
        ScreenElement old = ps.elements.get(idx);
        ScreenElement next = ScreenMeta.withControlValue(old, rawVal);
        if (next != null && (!next.equals(old) || next instanceof InputElement)) {
            ps.elements.set(idx, next);
            ps.seedValues(List.of(next));
            ps.dirtyDelta.put(id.toLowerCase(Locale.ROOT), next);
            DIRTY_PLAYERS.add(player.getUUID());
        }
    }

    public static void setBar(ServerPlayer player, String id, @Nullable String value, @Nullable String max) {
        mutateElement(player, id, e -> e instanceof BarElement b ? b.withValues(value, max) : e);
    }

    public static void removeElement(ServerPlayer player, String id) {
        if (player == null || id == null || id.isEmpty()) {
            return;
        }
        PlayerScreen ps = OPEN.get(player.getUUID());
        if (ps == null) {
            return;
        }
        int idx = ps.indexOf(id);
        if (idx >= 0) {
            dropBinding(player.getUUID(), ps, "id:" + id.toLowerCase(Locale.ROOT));
            ps.elements.remove(idx);
            ps.rebuildIndex();
            ps.fullDirty = true;
            ps.actionsDirty = true;
            DIRTY_PLAYERS.add(player.getUUID());
        }
    }

    public static void clearElements(ServerPlayer player) {
        if (player == null) {
            return;
        }
        PlayerScreen ps = OPEN.get(player.getUUID());
        if (ps != null && !ps.elements.isEmpty()) {
            dropAllBindings(player.getUUID(), ps);
            ps.elements.clear();
            ps.idIndex.clear();
            ps.dirtyDelta.clear();
            ps.fullDirty = true;
            ps.actionsDirty = true;
            DIRTY_PLAYERS.add(player.getUUID());
        }
    }

    // ------------------------------------------------------------------ живые обновления GUI (переменные, атрибуты, выражения)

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
            } catch (Throwable ignored) {
            }
        }
    }

    public static void onAttributeChange(UUID playerUuid, String attrId) {
        if (playerUuid == null || attrId == null || attrId.isEmpty() || BY_ATTR.isEmpty()) {
            return;
        }
        String norm = attrId.strip().toLowerCase(Locale.ROOT);
        Set<Watch> matched = null;
        Set<Watch> w1 = BY_ATTR.get(norm);
        if (w1 != null) {
            matched = new HashSet<>(w1);
        }
        int colon = norm.indexOf(':');
        String alt = colon >= 0 ? norm.substring(colon + 1) : ("scriptcraft:" + norm);
        Set<Watch> w2 = BY_ATTR.get(alt);
        if (w2 != null) {
            if (matched == null) matched = new HashSet<>();
            matched.addAll(w2);
        }
        if (matched == null || matched.isEmpty()) {
            return;
        }
        for (Watch watch : matched) {
            if (playerUuid.equals(watch.player())) {
                try {
                    refresh(watch, null);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** Периодический пересчёт живых серверных выражений в открытых GUI (%formatted time%, %online%, %tps%, %prefix%...). */
    public static void tickLiveExpressions(@Nullable MinecraftServer srv) {
        if (srv != null) {
            server = srv;
        }
        MinecraftServer targetSrv = server;
        if (targetSrv == null || LIVE_EXPRS.isEmpty()) {
            return;
        }
        if (++liveExprTick % 5 != 0) {
            return;
        }
        Map<UUID, ExecutionContext> ctxByPlayer = new HashMap<>();
        for (Watch watch : List.copyOf(LIVE_EXPRS)) {
            if (!OPEN.containsKey(watch.player())) {
                LIVE_EXPRS.remove(watch);
                continue;
            }
            ServerPlayer player = targetSrv.getPlayerList().getPlayer(watch.player());
            if (player == null) {
                continue;
            }
            ExecutionContext ctx = ctxByPlayer.computeIfAbsent(watch.player(),
                    u -> new ExecutionContext(targetSrv, player, null));
            try {
                refresh(watch, ctx);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void installBindings(UUID uuid, PlayerScreen ps, List<HudBinding> bindings) {
        for (HudBinding b : bindings) {
            if (b != null && !b.isEmpty()) {
                installOneBinding(uuid, ps, b.id(), b);
            }
        }
    }

    private static void reinstallAllBindings(UUID uuid, PlayerScreen ps) {
        List<HudBinding> copy = new ArrayList<>(ps.bindings.values());
        ps.bindings.clear();
        installBindings(uuid, ps, copy);
    }

    private static void installOneBinding(UUID uuid, PlayerScreen ps, String slotKey, @Nullable HudBinding binding) {
        dropBinding(uuid, ps, slotKey);
        if (binding == null || binding.isEmpty()) {
            return;
        }
        HudBinding keyed = slotKey.equals(binding.id())
                ? binding
                : new HudBinding(slotKey, binding.text(), binding.value(), binding.max(),
                binding.valueExpr(), binding.maxExpr(), binding.elementTemplate(),
                binding.hasLiveExpr(), binding.extraVars(), binding.extraAttrs());
        ps.bindings.put(slotKey, keyed);
        Watch watch = new Watch(uuid, slotKey);
        Set<String> vars = new HashSet<>();
        keyed.collectNames(vars);
        for (String v : vars) {
            BY_VAR.computeIfAbsent(v, k -> new HashSet<>()).add(watch);
        }
        Set<String> attrs = new HashSet<>();
        keyed.collectAttributes(attrs);
        for (String a : attrs) {
            BY_ATTR.computeIfAbsent(a, k -> new HashSet<>()).add(watch);
        }
        if (keyed.hasLiveExpr() || keyed.valueExpr() != null || keyed.maxExpr() != null) {
            LIVE_EXPRS.add(watch);
        }
    }

    private static void dropBinding(UUID uuid, PlayerScreen ps, String slotKey) {
        HudBinding old = ps.bindings.remove(slotKey);
        if (old == null) {
            return;
        }
        Watch watch = new Watch(uuid, slotKey);
        Set<String> vars = new HashSet<>();
        old.collectNames(vars);
        for (String v : vars) {
            Set<Watch> set = BY_VAR.get(v);
            if (set != null) {
                set.remove(watch);
                if (set.isEmpty()) BY_VAR.remove(v);
            }
        }
        Set<String> attrs = new HashSet<>();
        old.collectAttributes(attrs);
        for (String a : attrs) {
            Set<Watch> set = BY_ATTR.get(a);
            if (set != null) {
                set.remove(watch);
                if (set.isEmpty()) BY_ATTR.remove(a);
            }
        }
        LIVE_EXPRS.remove(watch);
    }

    private static void dropAllBindings(UUID uuid, PlayerScreen ps) {
        if (ps == null || ps.bindings.isEmpty()) {
            return;
        }
        for (String slotKey : List.copyOf(ps.bindings.keySet())) {
            dropBinding(uuid, ps, slotKey);
        }
    }

    private static void refresh(Watch watch, @Nullable ExecutionContext reusedCtx) {
        MinecraftServer srv = server;
        if (srv == null) return;
        PlayerScreen ps = OPEN.get(watch.player());
        if (ps == null) return;
        HudBinding b = ps.bindings.get(watch.slotKey());
        if (b == null) return;
        int idx = resolveSlotIndex(ps, watch.slotKey());
        if (idx < 0 || idx >= ps.elements.size()) return;
        ServerPlayer player = srv.getPlayerList().getPlayer(watch.player());
        if (player == null) return;

        ExecutionContext ctx = reusedCtx != null ? reusedCtx : new ExecutionContext(srv, player, null);
        ScreenElement cur = ps.elements.get(idx);
        ScreenElement next = cur;
        boolean prevUi = ctx.enterUiFormat();
        try {
            if (b.elementTemplate() != null) {
                ScreenElement rebuilt = VariableLists.expand(b.elementTemplate(), ctx).format(ctx.uiFormatter(false));
                // Применяем сохранённые смещения перетаскивания (groupOffsets) и флаги скрытости/активности
                if (!ps.groupOffsets.isEmpty()) {
                    String grp = ScreenMeta.groupId(rebuilt);
                    String eid = ScreenMeta.elementId(rebuilt);
                    int[] off = !grp.isEmpty() ? ps.groupOffsets.get(grp.toLowerCase(Locale.ROOT)) : null;
                    if (off == null && !eid.isEmpty()) {
                        off = ps.groupOffsets.get(eid.toLowerCase(Locale.ROOT));
                    }
                    if (off != null && (off[0] != 0 || off[1] != 0)) {
                        rebuilt = ScreenMeta.offsetBy(rebuilt, off[0], off[1]);
                    }
                }
                if (ScreenMeta.isHidden(cur) != ScreenMeta.isHidden(rebuilt)) {
                    rebuilt = ScreenMeta.withHidden(rebuilt, ScreenMeta.isHidden(cur));
                }
                if (ScreenMeta.isDisabled(cur) != ScreenMeta.isDisabled(rebuilt)) {
                    rebuilt = ScreenMeta.withDisabled(rebuilt, ScreenMeta.isDisabled(cur));
                }
                next = rebuilt;
            } else if (cur instanceof TextElement && b.text() != null) {
                next = ScreenMeta.withText(cur, ctx.format(b.text()));
            } else if (cur instanceof SlotElement && b.text() != null) {
                next = ScreenMeta.withText(cur, ctx.format(b.text()));
            } else if (cur instanceof BarElement bar) {
                BarElement updatedBar = bar;
                if (b.text() != null) {
                    updatedBar = updatedBar.withText(ctx.format(b.text()));
                }
                String nextVal = null;
                if (b.valueExpr() != null) {
                    nextVal = evalLiveBarExpr(b.valueExpr(), ctx);
                } else if (b.value() != null) {
                    nextVal = evalBarField(b.value(), ctx);
                }
                String nextMax = null;
                if (b.maxExpr() != null) {
                    nextMax = evalLiveBarExpr(b.maxExpr(), ctx);
                } else if (b.max() != null) {
                    nextMax = evalBarField(b.max(), ctx);
                }
                if (nextVal != null || nextMax != null) {
                    updatedBar = updatedBar.withValues(nextVal, nextMax);
                }
                next = updatedBar;
            }
        } catch (Throwable ignored) {
            return;
        } finally {
            ctx.exitUiFormat(prevUi);
        }
        if (next != null && !next.equals(cur)) {
            ps.elements.set(idx, next);
            String eid = ScreenMeta.elementId(next);
            if (!eid.isEmpty()) {
                ps.dirtyDelta.put(eid.toLowerCase(Locale.ROOT), next);
            } else {
                ps.fullDirty = true;
            }
            if (!Objects.equals(ScreenMeta.rawAction(ScreenMeta.elementPackedAction(cur)),
                    ScreenMeta.rawAction(ScreenMeta.elementPackedAction(next)))) {
                ps.actionsDirty = true;
            }
            DIRTY_PLAYERS.add(watch.player());
        }
    }

    private static int resolveSlotIndex(PlayerScreen ps, String slotKey) {
        if (slotKey.startsWith("id:")) {
            return ps.indexOf(slotKey.substring(3));
        }
        if (slotKey.startsWith("idx:")) {
            try {
                return Integer.parseInt(slotKey.substring(4));
            } catch (NumberFormatException ignored) {
                return -1;
            }
        }
        return -1;
    }

    private static String evalBarField(String template, ExecutionContext ctx) {
        if (template.startsWith(BarElement.EXPR_PREFIX)) {
            return ExecutionContext.evaluateWithContext(template, ctx);
        }
        if (template.startsWith("{") && template.endsWith("}") && template.length() > 2) {
            Object raw = ctx.getVariable(template.substring(1, template.length() - 1));
            if (raw instanceof String s && BarElement.isSource(s)) return s.strip().toLowerCase(Locale.ROOT);
            Double d = Expression.toNumber(raw);
            return d != null && Double.isFinite(d) ? Expression.toText(d) : "0";
        }
        String formatted = ctx.format(template).strip();
        if (BarElement.isSource(formatted)) return formatted.toLowerCase(Locale.ROOT);
        Double d = Expression.toNumber(formatted);
        return d != null && Double.isFinite(d) ? Expression.toText(d) : "0";
    }

    private static String evalLiveBarExpr(Expression expr, ExecutionContext ctx) {
        Object raw = expr.evaluate(ctx);
        if (raw instanceof String s && BarElement.isSource(s)) return s.strip().toLowerCase(Locale.ROOT);
        Double d = Expression.toNumber(raw);
        return d != null && Double.isFinite(d) ? Expression.toText(d) : "0";
    }

    /**
     * Вызывается раз в серверный тик (ServerTickEvent.END):
     * отправляет накопленные за тик изменения одним компактным дельта-пакетом (или полным патчем при добавлении/удалении).
     */
    public static void flushDirty(@Nullable MinecraftServer server) {
        if (server == null || DIRTY_PLAYERS.isEmpty()) {
            return;
        }
        List<UUID> snapshot = new ArrayList<>(DIRTY_PLAYERS);
        DIRTY_PLAYERS.clear();
        for (UUID uuid : snapshot) {
            PlayerScreen ps = OPEN.get(uuid);
            if (ps == null) {
                continue;
            }
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player == null) {
                continue;
            }
            if (ps.actionsDirty) {
                InputSync.allowScreenElements(player, ps.elements);
                ps.actionsDirty = false;
            }
            if (ps.fullDirty) {
                ps.fullDirty = false;
                ps.dimDirty = false;
                ps.dirtyDelta.clear();
                ModNetwork.sendTo(player, new OpenScreenPacket(
                        new ScreenDescription(PATCH_PREFIX + ps.title, List.copyOf(ps.elements), ps.dimBackground)));
            } else if (!ps.dirtyDelta.isEmpty() || ps.dimDirty) {
                ps.dimDirty = false;
                List<ScreenElement> delta = List.copyOf(ps.dirtyDelta.values());
                ps.dirtyDelta.clear();
                ModNetwork.sendTo(player, new OpenScreenPacket(
                        new ScreenDescription(DELTA_PREFIX + ps.title, delta, ps.dimBackground)));
            }
        }
    }

    public static void close(ServerPlayer player) {
        finishClose(player, null, false);
    }

    public static void onClientClosed(ServerPlayer player, String closedTitle) {
        finishClose(player, closedTitle, true);
    }

    private static void finishClose(ServerPlayer player, String title, boolean clientClosed) {
        if (player == null) return;
        UUID uuid = player.getUUID();
        PlayerScreen current = OPEN.get(uuid);
        if (clientClosed && (current == null || !Objects.equals(current.title, title))) return;
        if (current != null) {
            OPEN.remove(uuid);
            dropAllBindings(uuid, current);
            var ctx = ScriptLoader.fireEvent(ScriptEvent.SCREEN_CLOSE, player, Map.of("screen", current.title));
            if (OPEN.containsKey(uuid)) return; // the handler opened another screen
            if (ctx != null && ctx.isCancelled()) {
                OPEN.put(uuid, current);
                reinstallAllBindings(uuid, current);
                if (clientClosed) ModNetwork.sendTo(player, new OpenScreenPacket(new ScreenDescription(
                        current.title, List.copyOf(current.elements), current.dimBackground, current.anim)));
                return;
            }
        }
        DIRTY_PLAYERS.remove(uuid);
        InputSync.clearScreen(player);
        com.scriptcraft.script.InputPolicy.refresh(player);
        if (!clientClosed) ModNetwork.sendTo(player, new OpenScreenPacket(new ScreenDescription(CLOSE_TOKEN, List.of())));
    }

    public static void onQuit(ServerPlayer player) {
        if (player == null) {
            return;
        }
        UUID uuid = player.getUUID();
        DIRTY_PLAYERS.remove(uuid);
        PlayerScreen removed = OPEN.remove(uuid);
        if (removed != null) {
            dropAllBindings(uuid, removed);
        }
        DRAG_OFFSETS.remove(uuid);
        InputSync.clearScreen(player);
    }

    public static void clearAll() {
        DIRTY_PLAYERS.clear();
        OPEN.clear();
        DRAG_OFFSETS.clear();
        BY_VAR.clear();
        BY_ATTR.clear();
        LIVE_EXPRS.clear();
    }
}
