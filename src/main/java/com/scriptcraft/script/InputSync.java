package com.scriptcraft.script;

import com.scriptcraft.network.InputSyncPacket;
import com.scriptcraft.screen.ButtonElement;
import com.scriptcraft.screen.ImageElement;
import com.scriptcraft.screen.ListElement;
import com.scriptcraft.screen.ScreenElement;
import com.scriptcraft.screen.SlotElement;
import com.scriptcraft.screen.TextElement;
import com.scriptcraft.script.engine.ScriptProgram;
import com.scriptcraft.script.parser.EventHandler;
import com.scriptcraft.script.runtime.Actions;
import com.scriptcraft.script.runtime.MenuNames;
import com.scriptcraft.script.runtime.ScriptEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Собирает из скриптов клавиши и меню, которые клиент должен присылать,
 * и меню (или прыжок "$jump"), которые клиент блокирует сразу на своей стороне.
 * Также хранит разрешённые вызовы функций ("fn:...") с открытого игроку экрана.
 */
public final class InputSync {
    public static final String ESC_TOKEN = "$esc";
    public static final String LEFT_CLICK_TOKEN = "$left_click";
    public static final String RIGHT_CLICK_TOKEN = "$right_click";
    public static final String TAB_CLOSE_TOKEN = "$tab_close";
    public static final String CLOSE_PREFIX = "$close:";
    private static Set<String> keys = Set.of();
    private static Set<String> releaseKeys = Set.of();
    private static Set<String> holdKeys = Set.of();
    private static Set<String> menus = Set.of();
    private static final Map<UUID, Set<String>> SCREEN_FUNCS = new ConcurrentHashMap<>();
    private static final Map<UUID, Set<String>> OVERLAY_FUNCS = new ConcurrentHashMap<>();

    private InputSync() {
    }

    public static void sync(MinecraftServer server) {
        Set<String> keySet = new LinkedHashSet<>();
        Set<String> pressSet = new LinkedHashSet<>();
        Set<String> relSet = new LinkedHashSet<>();
        Set<String> holdSet = new LinkedHashSet<>();
        Set<String> watch = new LinkedHashSet<>();
        ScriptProgram program = ScriptLoader.getProgram();
        for (EventHandler handler : program.eventHandlers(ScriptEvent.KEY)) {
            if (handler.filter() != null) {
                String k = baseKey(handler.filter());
                keySet.add(k);
                pressSet.add(k);
            }
        }
        for (EventHandler handler : program.eventHandlers(ScriptEvent.KEY_RELEASE)) {
            if (handler.filter() != null) {
                String k = baseKey(handler.filter());
                keySet.add("^" + k);
                relSet.add(k);
            }
        }
        for (EventHandler handler : program.eventHandlers(ScriptEvent.KEY_HOLD)) {
            if (handler.filter() != null) {
                String k = baseKey(handler.filter());
                keySet.add("~" + k);
                holdSet.add(k);
            }
        }
        if (!program.eventHandlers(ScriptEvent.LEFT_CLICK).isEmpty()) {
            watch.add(LEFT_CLICK_TOKEN);
        }
        if (!program.eventHandlers(ScriptEvent.RIGHT_CLICK).isEmpty()) {
            watch.add(RIGHT_CLICK_TOKEN);
        }
        for (EventHandler handler : program.eventHandlers(ScriptEvent.OPEN)) {
            if (handler.filter() == null) {
                continue;
            }
            if (handler.filter().equals("any")) {
                for (String name : MenuNames.CONTAINER_NAMES) {
                    watch.add(name);
                }
            } else {
                String norm = MenuNames.normalize(handler.filter());
                watch.add(norm);
            }
        }
        for (EventHandler handler : program.eventHandlers(ScriptEvent.CLOSE)) {
            if (handler.filter() == null) {
                continue;
            }
            String norm = MenuNames.normalize(handler.filter());
            if ("tab".equals(norm)) {
                watch.add(TAB_CLOSE_TOKEN);
            }
            watch.add(CLOSE_PREFIX + norm);
        }
        keys = Set.copyOf(pressSet);
        releaseKeys = Set.copyOf(relSet);
        holdKeys = Set.copyOf(holdSet);
        menus = Set.copyOf(watch);
        InputSyncPacket packet = new InputSyncPacket(List.copyOf(keySet), List.copyOf(watch), List.of());
        InputPolicy.configure(program, packet);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            InputPolicy.refresh(player);
        }
        com.scriptcraft.script.runtime.KeybindManager.sync(server);
    }

    private static String baseKey(String filter) {
        int at = filter.indexOf('@');
        return at >= 0 ? filter.substring(0, at) : filter;
    }

    public static boolean watchesKey(String name) {
        return keys.contains(name) || keys.contains("any");
    }

    public static boolean watchesRelease(String name) {
        return releaseKeys.contains(name) || releaseKeys.contains("any");
    }

    public static boolean watchesHold(String name) {
        return holdKeys.contains(name) || holdKeys.contains("any");
    }

    public static boolean watchesMenu(String name) {
        return menus.contains(name);
    }

    public static boolean watchesClose(String menu) {
        if (menu == null || menu.isEmpty()) return false;
        String norm = MenuNames.normalize(menu);
        if ("tab".equals(norm) && menus.contains(TAB_CLOSE_TOKEN)) return true;
        if (menus.contains(CLOSE_PREFIX + norm) || menus.contains(CLOSE_PREFIX + "any")) return true;
        String parent = MenuNames.parentCategory(norm);
        return parent != null && menus.contains(CLOSE_PREFIX + parent);
    }

    public static void clearScreen(ServerPlayer player) {
        if (player != null) {
            SCREEN_FUNCS.remove(player.getUUID());
        }
    }

    public static void clearOverlayFuncs(ServerPlayer player) {
        if (player != null) {
            OVERLAY_FUNCS.remove(player.getUUID());
        }
    }

    /** Запоминает вызовы функций ("fn:..."), доступные игроку в оверлеях поверх ванильных меню. */
    public static void allowOverlayElements(ServerPlayer player, List<ScreenElement> elements) {
        if (player == null) return;
        Set<String> allowed = new LinkedHashSet<>();
        for (ScreenElement element : elements) {
            collectFuncAction(allowed, element);
        }
        if (allowed.isEmpty()) {
            OVERLAY_FUNCS.remove(player.getUUID());
        } else {
            OVERLAY_FUNCS.put(player.getUUID(), Set.copyOf(allowed));
        }
    }

    /** Запоминает вызовы функций ("fn:..."), доступные игроку на открытом экране. */
    public static void allowScreenElements(ServerPlayer player, List<ScreenElement> elements) {
        Set<String> allowed = new LinkedHashSet<>();
        for (ScreenElement element : elements) {
            collectFuncAction(allowed, element);
        }
        if (allowed.isEmpty()) {
            SCREEN_FUNCS.remove(player.getUUID());
        } else {
            SCREEN_FUNCS.put(player.getUUID(), Set.copyOf(allowed));
        }
    }

    private static void collectFuncAction(Set<String> out, ScreenElement element) {
        String action = null;
        if (element instanceof ButtonElement b) action = com.scriptcraft.screen.ScreenMeta.rawAction(b.action());
        else if (element instanceof TextElement t) action = com.scriptcraft.screen.ScreenMeta.rawAction(t.action());
        else if (element instanceof ImageElement img) action = com.scriptcraft.screen.ScreenMeta.rawAction(img.action());
        else if (element instanceof SlotElement s) action = com.scriptcraft.screen.ScreenMeta.rawAction(s.action());
        else if (element instanceof com.scriptcraft.screen.InputElement in) action = com.scriptcraft.screen.ScreenMeta.rawAction(in.action());
        else if (element instanceof com.scriptcraft.screen.SliderElement sl) action = com.scriptcraft.screen.ScreenMeta.rawAction(sl.action());
        else if (element instanceof com.scriptcraft.screen.ToggleElement tg) action = com.scriptcraft.screen.ScreenMeta.rawAction(tg.action());
        else if (element instanceof com.scriptcraft.screen.EntityElement ent) action = com.scriptcraft.screen.ScreenMeta.rawAction(ent.action());
        else if (element instanceof ListElement list) {
            for (ListElement.Row row : list.rows()) {
                String rowAct = com.scriptcraft.screen.ScreenMeta.rawAction(row.action());
                if (rowAct.startsWith("fn:")) {
                    out.add(rowAct.substring(3));
                }
                String btnAct = com.scriptcraft.screen.ScreenMeta.rawAction(row.buttonAction());
                if (btnAct.startsWith("fn:")) {
                    out.add(btnAct.substring(3));
                }
                String rowHover = com.scriptcraft.screen.ScreenMeta.hoverActionOfPacked(row.action());
                if (rowHover.startsWith("fn:")) {
                    out.add(rowHover.substring(3));
                }
            }
        }
        if (action != null && action.startsWith("fn:")) {
            out.add(action.substring(3));
        }
        String elHover = com.scriptcraft.screen.ScreenMeta.hoverAction(element);
        if (elHover.startsWith("fn:")) {
            out.add(elHover.substring(3));
        }
    }

    public static boolean mayRunScreenFunc(ServerPlayer player, String call) {
        Set<String> allowed = SCREEN_FUNCS.get(player.getUUID());
        if (allowed != null && allowed.contains(call)) return true;
        Set<String> ovAllowed = OVERLAY_FUNCS.get(player.getUUID());
        return ovAllowed != null && ovAllowed.contains(call);
    }

    /**
     * Static discovery only. InputPolicy evaluates conditions separately for each player.
     */
    public static boolean containsCancel(List<com.scriptcraft.script.runtime.Action> actions) {
        for (com.scriptcraft.script.runtime.Action wrapped : actions) {
            com.scriptcraft.script.runtime.Action action = com.scriptcraft.script.runtime.Action.unwrap(wrapped);
            if (action instanceof Actions.CancelEvent || action instanceof Actions.UncancelEvent) {
                return true;
            }
            if (action instanceof Actions.If branch
                    && (containsCancel(branch.then()) || containsCancel(branch.otherwise()))) {
                return true;
            }
            if (action instanceof Actions.Chance chance && containsCancel(chance.body())) {
                return true;
            }
            if (action instanceof Actions.Loop loop && containsCancel(loop.body())) {
                return true;
            }
            if (action instanceof Actions.LoopTimes loop && containsCancel(loop.body())) {
                return true;
            }
            if (action instanceof Actions.LoopIndices loop && containsCancel(loop.body())) {
                return true;
            }
            if (action instanceof Actions.LoopEntities loop && containsCancel(loop.body())) {
                return true;
            }
            if (action instanceof Actions.LoopWorlds loop && containsCancel(loop.body())) {
                return true;
            }
            if (action instanceof Actions.LoopInventory loop && containsCancel(loop.body())) return true;
            if (action instanceof Actions.LoopBlocksRegion loop && containsCancel(loop.body())) return true;
            if (action instanceof Actions.LoopBlocksInRadius loop && containsCancel(loop.body())) return true;
            if (action instanceof Actions.LoopWaypoints loop && containsCancel(loop.body())) return true;
            if (action instanceof Actions.While loop && containsCancel(loop.body())) {
                return true;
            }
        }
        return false;
    }
}
