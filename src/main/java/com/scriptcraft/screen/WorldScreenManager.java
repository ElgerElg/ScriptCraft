package com.scriptcraft.screen;

import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.WorldScreenPacket;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.runtime.ScriptEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Серверный менеджер мировых интерактивных 3D-экранов (create world screen).
 * Синхронизирует 3D-панели всем игрокам и обрабатывает нажатия кнопок/тумблеров/ползунков на стенах в реальном времени.
 */
public final class WorldScreenManager {
    private static final Map<String, WorldScreenEntry> SCREENS = new LinkedHashMap<>();
    private static final Map<String, List<ScreenElement>> TEMPLATES = new LinkedHashMap<>();
    private static final Map<String, Set<String>> BY_VAR = new ConcurrentHashMap<>();
    private static final Map<String, Set<String>> BY_LIST_PREFIX = new ConcurrentHashMap<>();
    private static final Set<String> DIRTY_SCREENS = ConcurrentHashMap.newKeySet();
    private static final Pattern VAR_PAT = Pattern.compile("%\\{([^{}]+)}%|\\{([^{}]+)}");

    private WorldScreenManager() {
    }

    private static String normId(String id) {
        return id == null ? "" : id.strip().toLowerCase(Locale.ROOT);
    }

    public static void put(MinecraftServer server, WorldScreenEntry entry) {
        put(server, entry, List.of());
    }

    public static void put(MinecraftServer server, WorldScreenEntry entry, List<ScreenElement> templates) {
        if (server == null || entry == null || entry.id().isBlank()) {
            return;
        }
        String key = normId(entry.id());
        SCREENS.put(key, entry);
        unregisterWatches(key);
        if (templates != null && !templates.isEmpty()) {
            List<ScreenElement> copy = new ArrayList<>(templates);
            TEMPLATES.put(key, copy);
            registerWatches(key, copy);
        } else {
            TEMPLATES.remove(key);
        }
        DIRTY_SCREENS.remove(key);
        broadcast(server, new WorldScreenPacket.Sync(WorldScreenPacket.Sync.UPSERT, List.of(entry), ""));
    }

    public static void remove(MinecraftServer server, String id) {
        if (server == null || id == null) {
            return;
        }
        String key = normId(id);
        unregisterWatches(key);
        TEMPLATES.remove(key);
        DIRTY_SCREENS.remove(key);
        if (SCREENS.remove(key) != null) {
            broadcast(server, new WorldScreenPacket.Sync(WorldScreenPacket.Sync.REMOVE, List.of(), key));
        }
    }

    public static void clearAll(@Nullable MinecraftServer server) {
        if (SCREENS.isEmpty()) {
            return;
        }
        SCREENS.clear();
        TEMPLATES.clear();
        BY_VAR.clear();
        BY_LIST_PREFIX.clear();
        DIRTY_SCREENS.clear();
        if (server != null) {
            broadcast(server, new WorldScreenPacket.Sync(WorldScreenPacket.Sync.CLEAR_ALL, List.of(), ""));
        }
    }

    public static void unloadScript(@Nullable String scriptFile, @Nullable MinecraftServer server) {
        if (scriptFile == null || SCREENS.isEmpty()) {
            return;
        }
        List<String> toRemove = new ArrayList<>();
        for (Map.Entry<String, WorldScreenEntry> e : SCREENS.entrySet()) {
            if (scriptFile.equals(e.getValue().ownerScript())) {
                toRemove.add(e.getKey());
            }
        }
        for (String key : toRemove) {
            SCREENS.remove(key);
            TEMPLATES.remove(key);
            unregisterWatches(key);
            DIRTY_SCREENS.remove(key);
            if (server != null) {
                broadcast(server, new WorldScreenPacket.Sync(WorldScreenPacket.Sync.REMOVE, List.of(), key));
            }
        }
    }

    public static void onServerStopped() {
        SCREENS.clear();
        TEMPLATES.clear();
        BY_VAR.clear();
        BY_LIST_PREFIX.clear();
        DIRTY_SCREENS.clear();
    }

    /** Вызывается из VariableStore при изменении/удалении любой переменной — помечает зависимые 3D-экраны. */
    public static void onVariable(String name) {
        if (name == null || name.isEmpty() || (BY_VAR.isEmpty() && BY_LIST_PREFIX.isEmpty())) {
            return;
        }
        Set<String> direct = BY_VAR.get(name);
        if (direct != null) {
            DIRTY_SCREENS.addAll(direct);
        }
        if (!BY_LIST_PREFIX.isEmpty()) {
            for (Map.Entry<String, Set<String>> e : BY_LIST_PREFIX.entrySet()) {
                if (name.startsWith(e.getKey())) {
                    DIRTY_SCREENS.addAll(e.getValue());
                }
            }
        }
    }

    /** Батчевое обновление всех изменившихся 3D-экранов в конце серверного тика (1 пакет на экран за тик). */
    public static void flushDirty(MinecraftServer server) {
        if (server == null || DIRTY_SCREENS.isEmpty()) {
            return;
        }
        List<String> keys = new ArrayList<>(DIRTY_SCREENS);
        DIRTY_SCREENS.clear();
        var ctx = new com.scriptcraft.script.runtime.ExecutionContext(server, null, null);
        boolean prevUi = ctx.enterUiFormat();
        try {
            for (String key : keys) {
                WorldScreenEntry cur = SCREENS.get(key);
                List<ScreenElement> tpls = TEMPLATES.get(key);
                if (cur == null || tpls == null || tpls.isEmpty()) {
                    continue;
                }
                List<ScreenElement> next = new ArrayList<>(tpls.size());
                for (int i = 0; i < tpls.size(); i++) {
                    ScreenElement tpl = tpls.get(i);
                    ScreenElement formatted = com.scriptcraft.script.runtime.VariableLists.expand(tpl, ctx).format(ctx.uiFormatter(true));
                    // Сохраняем живые клиентские состояния Toggle/Slider и скрытость, если они менялись в рантайме
                    if (i < cur.elements().size()) {
                        ScreenElement prevEl = cur.elements().get(i);
                        if (prevEl instanceof ToggleElement ptg && formatted instanceof ToggleElement) {
                            formatted = ScreenMeta.withControlValue(formatted, ptg.value());
                        } else if (prevEl instanceof SliderElement psl && formatted instanceof SliderElement) {
                            formatted = ScreenMeta.withControlValue(formatted, psl.value());
                        }
                        if (ScreenMeta.isHidden(prevEl) != ScreenMeta.isHidden(formatted)) {
                            formatted = ScreenMeta.withHidden(formatted, ScreenMeta.isHidden(prevEl));
                        }
                    }
                    next.add(formatted);
                }
                if (!next.equals(cur.elements())) {
                    WorldScreenEntry updated = cur.withElements(next);
                    SCREENS.put(key, updated);
                    broadcast(server, new WorldScreenPacket.Sync(WorldScreenPacket.Sync.UPSERT, List.of(updated), ""));
                }
            }
        } finally {
            ctx.exitUiFormat(prevUi);
        }
    }

    private static void unregisterWatches(String key) {
        BY_VAR.values().removeIf(set -> {
            set.remove(key);
            return set.isEmpty();
        });
        BY_LIST_PREFIX.values().removeIf(set -> {
            set.remove(key);
            return set.isEmpty();
        });
    }

    private static void registerWatches(String key, List<ScreenElement> templates) {
        Set<String> vars = new HashSet<>();
        Set<String> prefixes = new HashSet<>();
        for (ScreenElement el : templates) {
            collectElementVars(el, vars, prefixes);
        }
        for (String v : vars) {
            BY_VAR.computeIfAbsent(v, k -> ConcurrentHashMap.newKeySet()).add(key);
        }
        for (String p : prefixes) {
            BY_LIST_PREFIX.computeIfAbsent(p, k -> ConcurrentHashMap.newKeySet()).add(key);
        }
    }

    private static void collectElementVars(ScreenElement el, Set<String> vars, Set<String> prefixes) {
        if (el instanceof TextElement t) {
            collectVarsIn(t.text(), vars, prefixes);
        } else if (el instanceof ButtonElement b) {
            collectVarsIn(b.label(), vars, prefixes);
        } else if (el instanceof BarElement b) {
            collectVarsIn(b.text(), vars, prefixes);
            collectVarsIn(b.value(), vars, prefixes);
            collectVarsIn(b.max(), vars, prefixes);
        } else if (el instanceof ToggleElement tg) {
            collectVarsIn(tg.label(), vars, prefixes);
        } else if (el instanceof SliderElement sl) {
            collectVarsIn(sl.label(), vars, prefixes);
        } else if (el instanceof InputElement in) {
            collectVarsIn(in.value(), vars, prefixes);
            collectVarsIn(in.placeholder(), vars, prefixes);
        } else if (el instanceof SlotElement s) {
            collectVarsIn(s.value(), vars, prefixes);
        } else if (el instanceof CameraElement cam) {
            collectVarsIn(cam.camSource(), vars, prefixes);
            collectVarsIn(cam.lookTarget(), vars, prefixes);
            collectVarsIn(cam.label(), vars, prefixes);
        } else if (el instanceof ListElement l) {
            collectVarsIn(l.header(), vars, prefixes);
            collectVarsIn(l.emptyText(), vars, prefixes);
            for (ListElement.Row r : l.rows()) {
                collectVarsIn(r.text(), vars, prefixes);
                collectVarsIn(r.rightText(), vars, prefixes);
                collectVarsIn(r.badge(), vars, prefixes);
            }
        } else if (el instanceof VariableListElement vl) {
            collectVarsIn(vl.header(), vars, prefixes);
            collectVarsIn(vl.emptyText(), vars, prefixes);
            if (vl.templateRow() != null) {
                collectVarsIn(vl.templateRow().text(), vars, prefixes);
                collectVarsIn(vl.templateRow().rightText(), vars, prefixes);
                collectVarsIn(vl.templateRow().badge(), vars, prefixes);
            }
            String pat = vl.pattern();
            if (pat != null && !pat.isBlank()) {
                String clean = pat.strip();
                if (clean.startsWith("{") && clean.endsWith("}")) {
                    clean = clean.substring(1, clean.length() - 1).strip();
                }
                if (clean.endsWith("::*")) {
                    prefixes.add(clean.substring(0, clean.length() - 1));
                } else if (!clean.isEmpty()) {
                    prefixes.add(clean.endsWith("::") ? clean : (clean + "::"));
                }
            }
        }
    }

    private static void collectVarsIn(@Nullable String s, Set<String> vars, Set<String> prefixes) {
        if (s == null || !s.contains("{")) {
            return;
        }
        Matcher m = VAR_PAT.matcher(s);
        while (m.find()) {
            String raw = (m.group(1) != null ? m.group(1) : m.group(2)).strip();
            if (raw.endsWith("::*")) {
                prefixes.add(raw.substring(0, raw.length() - 1));
            } else if (!raw.isEmpty()) {
                vars.add(raw);
            }
        }
    }

    public static boolean exists(String screenId) {
        return screenId != null && SCREENS.containsKey(normId(screenId));
    }

    @Nullable
    public static Object getElementValue(String screenId, String elementId) {
        if (screenId == null || elementId == null) return null;
        WorldScreenEntry entry = SCREENS.get(normId(screenId));
        if (entry == null) return null;
        for (ScreenElement el : entry.elements()) {
            if (elementId.equalsIgnoreCase(ScreenMeta.elementId(el))) {
                if (el instanceof ToggleElement tg) return tg.value();
                if (el instanceof SliderElement sl) return sl.value();
                if (el instanceof BarElement br) return br.value();
                if (el instanceof TextElement tx) return tx.text();
                if (el instanceof ButtonElement bt) return bt.label();
            }
        }
        return null;
    }

    public static void onLogin(ServerPlayer player) {
        if (player == null || SCREENS.isEmpty()) {
            return;
        }
        ModNetwork.sendTo(player, new WorldScreenPacket.Sync(
                WorldScreenPacket.Sync.REPLACE_ALL, new ArrayList<>(SCREENS.values()), ""));
    }

    public static void updateElements(MinecraftServer server, String screenId, List<ScreenElement> patch) {
        updateElements(server, screenId, patch, List.of());
    }

    public static void updateElements(MinecraftServer server, String screenId, List<ScreenElement> patch, List<ScreenElement> patchTemplates) {
        String key = normId(screenId);
        WorldScreenEntry cur = SCREENS.get(key);
        if (cur == null || patch.isEmpty()) {
            return;
        }
        List<ScreenElement> next = new ArrayList<>(cur.elements());
        List<ScreenElement> tpls = TEMPLATES.containsKey(key)
                ? new ArrayList<>(TEMPLATES.get(key))
                : new ArrayList<>(cur.elements());
        for (int pIdx = 0; pIdx < patch.size(); pIdx++) {
            ScreenElement el = patch.get(pIdx);
            ScreenElement tpl = (patchTemplates != null && pIdx < patchTemplates.size()) ? patchTemplates.get(pIdx) : el;
            String elId = ScreenMeta.elementId(el);
            boolean replaced = false;
            if (!elId.isEmpty()) {
                for (int i = 0; i < next.size(); i++) {
                    if (elId.equalsIgnoreCase(ScreenMeta.elementId(next.get(i)))) {
                        next.set(i, el);
                        if (i < tpls.size()) tpls.set(i, tpl);
                        replaced = true;
                        break;
                    }
                }
            }
            if (!replaced) {
                next.add(el);
                tpls.add(tpl);
            }
        }
        WorldScreenEntry updated = cur.withElements(next);
        SCREENS.put(key, updated);
        TEMPLATES.put(key, tpls);
        unregisterWatches(key);
        registerWatches(key, tpls);
        broadcast(server, new WorldScreenPacket.Sync(WorldScreenPacket.Sync.UPSERT, List.of(updated), ""));
    }

    public static void mutateElement(MinecraftServer server, String screenId, String elementId,
                                     UnaryOperator<ScreenElement> mutator) {
        String key = normId(screenId);
        WorldScreenEntry cur = SCREENS.get(key);
        if (cur == null || elementId == null || elementId.isBlank()) {
            return;
        }
        List<ScreenElement> next = new ArrayList<>(cur.elements());
        List<ScreenElement> tpls = TEMPLATES.get(key);
        boolean changed = false;
        for (int i = 0; i < next.size(); i++) {
            if (elementId.equalsIgnoreCase(ScreenMeta.elementId(next.get(i)))) {
                ScreenElement m = mutator.apply(next.get(i));
                if (!m.equals(next.get(i))) {
                    next.set(i, m);
                    if (tpls != null && i < tpls.size()) {
                        tpls.set(i, mutator.apply(tpls.get(i)));
                    }
                    changed = true;
                }
            }
        }
        if (changed) {
            WorldScreenEntry updated = cur.withElements(next);
            SCREENS.put(key, updated);
            broadcast(server, new WorldScreenPacket.Sync(WorldScreenPacket.Sync.UPSERT, List.of(updated), ""));
        }
    }

    /** Изменяет параметры камеры или зеркала на 3D-экране (если elementId пуст — обновляет первый CameraElement). */
    public static void mutateCameraElement(MinecraftServer server, String screenId, @Nullable String elementId,
                                           UnaryOperator<CameraElement> mutator) {
        String key = normId(screenId);
        WorldScreenEntry cur = SCREENS.get(key);
        if (cur == null) {
            return;
        }
        List<ScreenElement> next = new ArrayList<>(cur.elements());
        List<ScreenElement> tpls = TEMPLATES.get(key);
        boolean changed = false;
        boolean matchById = elementId != null && !elementId.isBlank();
        for (int i = 0; i < next.size(); i++) {
            ScreenElement el = next.get(i);
            if (!(el instanceof CameraElement cam)) continue;
            if (matchById && !elementId.equalsIgnoreCase(ScreenMeta.elementId(cam))) continue;
            CameraElement updatedCam = mutator.apply(cam);
            if (!updatedCam.equals(cam)) {
                next.set(i, updatedCam);
                if (tpls != null && i < tpls.size() && tpls.get(i) instanceof CameraElement tplCam) {
                    tpls.set(i, mutator.apply(tplCam));
                }
                changed = true;
            }
            if (!matchById) {
                break;
            }
        }
        if (changed) {
            WorldScreenEntry updated = cur.withElements(next);
            SCREENS.put(key, updated);
            if (tpls != null) {
                unregisterWatches(key);
                registerWatches(key, tpls);
            }
            broadcast(server, new WorldScreenPacket.Sync(WorldScreenPacket.Sync.UPSERT, List.of(updated), ""));
        }
    }

    /** Обработка клика или переключения контрола на 3D-экране от игрока. */
    public static void handleInteraction(ServerPlayer player, String screenId, int elementIndex, String newValue) {
        if (player == null || player.getServer() == null || player.isSpectator()) {
            return;
        }
        String key = normId(screenId);
        WorldScreenEntry entry = SCREENS.get(key);
        if (entry == null) {
            return;
        }
        String playerDim = player.level().dimension().location().toString();
        if (!playerDim.equalsIgnoreCase(entry.dimension())) {
            return;
        }
        double maxDist = entry.interactDistance() + 2.0D;
        if (player.getEyePosition().distanceToSqr(entry.x(), entry.y(), entry.z()) > maxDist * maxDist + (entry.worldWidth() * entry.worldWidth())) {
            return;
        }
        if (elementIndex < 0 || elementIndex >= entry.elements().size()) {
            return;
        }
        ScreenElement el = entry.elements().get(elementIndex);
        if (!entry.isElementClickable(el)) {
            return;
        }
        String elId = ScreenMeta.elementId(el);
        String rawAction = extractRawAction(el);
        String label = el instanceof ButtonElement b ? b.label()
                : (el instanceof ToggleElement tg ? tg.label()
                : (el instanceof TextElement tx ? tx.text() : elId));

        // Поддержка клика по строке внутри ListElement (newValue = "row:<idx>")
        if (el instanceof ListElement list && newValue != null && newValue.startsWith("row:")) {
            try {
                int rowIdx = Integer.parseInt(newValue.substring(4));
                if (rowIdx >= 0 && rowIdx < list.rows().size()) {
                    ListElement.Row row = list.rows().get(rowIdx);
                    label = row.text();
                    String rowAct = ScreenMeta.rawAction(row.action());
                    if (!rowAct.isEmpty()) {
                        rawAction = rowAct;
                    } else if (!ScreenMeta.rawAction(row.buttonAction()).isEmpty()) {
                        rawAction = ScreenMeta.rawAction(row.buttonAction());
                    }
                }
            } catch (NumberFormatException ignored) {
            }
        }

        // Вызываем событие on world screen click ["<id>"]:
        var click = ScriptLoader.fireEvent(ScriptEvent.WORLD_SCREEN_CLICK, player, Map.of(
                "screen", entry.id(),
                "element", elId.isEmpty() ? label : elId,
                "button", label,
                "x", Double.toString(entry.x()),
                "y", Double.toString(entry.y()),
                "z", Double.toString(entry.z())
        ));
        if ((click != null && click.isCancelled()) || SCREENS.get(key) != entry) return;

        // Если это Toggle или Slider — синхронизируем новое состояние всем игрокам вокруг!
        if (el instanceof ToggleElement tg) {
            boolean nextVal = !tg.value();
            var change = ScriptLoader.fireEvent(ScriptEvent.GUI_CHANGE, player, Map.of(
                    "screen", entry.id(),
                    "element", elId.isEmpty() ? label : elId,
                    "value", Boolean.toString(nextVal)));
            if ((change != null && change.isCancelled()) || SCREENS.get(key) != entry) return;
            List<ScreenElement> copy = new ArrayList<>(entry.elements());
            copy.set(elementIndex, ScreenMeta.withControlValue(tg, nextVal));
            WorldScreenEntry updated = entry.withElements(copy);
            SCREENS.put(key, updated);
            broadcast(player.getServer(), new WorldScreenPacket.Sync(WorldScreenPacket.Sync.UPSERT, List.of(updated), ""));
        } else if (el instanceof SliderElement sl && !newValue.isEmpty()) {
            try {
                double nv = Double.parseDouble(newValue);
                nv = Math.max(sl.min(), Math.min(sl.max(), nv));
                if (!Double.isFinite(nv)) return;
                var change = ScriptLoader.fireEvent(ScriptEvent.GUI_CHANGE, player, Map.of(
                        "screen", entry.id(),
                        "element", elId.isEmpty() ? "slider" : elId,
                        "value", com.scriptcraft.script.runtime.Expression.toText(nv)));
                if ((change != null && change.isCancelled()) || SCREENS.get(key) != entry) return;
                List<ScreenElement> copy = new ArrayList<>(entry.elements());
                copy.set(elementIndex, ScreenMeta.withControlValue(sl, nv));
                WorldScreenEntry updated = entry.withElements(copy);
                SCREENS.put(key, updated);
                broadcast(player.getServer(), new WorldScreenPacket.Sync(WorldScreenPacket.Sync.UPSERT, List.of(updated), ""));
            } catch (NumberFormatException ignored) {
            }
        }

        // Выполняем привязанный action (fn:myFunc(), /команда или close -> удалить 3D-экран, если не указан keep open)
        if ("close".equalsIgnoreCase(rawAction)) {
            if (!ScreenMeta.unpack(ScreenMeta.elementPackedAction(el)).keepOpen()) {
                remove(player.getServer(), entry.id());
            }
        } else if (rawAction != null && !rawAction.isBlank()) {
            var clickCtx = new com.scriptcraft.script.runtime.ExecutionContext(
                    player.getServer(), player, player.createCommandSourceStack());
            clickCtx.setPlaceholder("screen", entry.id());
            clickCtx.setPlaceholder("element", elId.isEmpty() ? label : elId);
            if (rawAction.startsWith("fn:")) {
                String resolvedCall = clickCtx.formatScreenAction(rawAction, false);
                if (resolvedCall.startsWith("fn:")) resolvedCall = resolvedCall.substring(3);
                ScriptLoader.runScreenFunction(player, resolvedCall);
            } else if (rawAction.startsWith("/")) {
                String cmd = clickCtx.formatCommand(rawAction.substring(1));
                if (!cmd.isEmpty()) {
                    player.getServer().getCommands().performPrefixedCommand(
                            player.createCommandSourceStack(), cmd);
                }
            } else {
                String cmd = clickCtx.formatCommand(rawAction);
                if (!cmd.isEmpty()) {
                    player.getServer().getCommands().performPrefixedCommand(
                            player.createCommandSourceStack(), cmd);
                }
            }
        }
    }

    private static String extractRawAction(ScreenElement element) {
        if (element instanceof ButtonElement b) return ScreenMeta.rawAction(b.action());
        if (element instanceof TextElement t) return ScreenMeta.rawAction(t.action());
        if (element instanceof ImageElement img) return ScreenMeta.rawAction(img.action());
        if (element instanceof SlotElement s) return ScreenMeta.rawAction(s.action());
        if (element instanceof ToggleElement tg) return ScreenMeta.rawAction(tg.action());
        if (element instanceof SliderElement sl) return ScreenMeta.rawAction(sl.action());
        if (element instanceof EntityElement ent) return ScreenMeta.rawAction(ent.action());
        if (element instanceof CameraElement cam) return ScreenMeta.rawAction(cam.action());
        return "";
    }

    private static void broadcast(MinecraftServer server, WorldScreenPacket.Sync pkt) {
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            ModNetwork.sendTo(sp, pkt);
        }
    }
}
