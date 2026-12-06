package com.scriptcraft.screen;

import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.WorldScreenPacket;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.runtime.ScriptEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * Серверный менеджер мировых интерактивных 3D-экранов (create world screen).
 * Синхронизирует 3D-панели всем игрокам и обрабатывает нажатия кнопок/тумблеров/ползунков на стенах в реальном времени.
 */
public final class WorldScreenManager {
    private static final Map<String, WorldScreenEntry> SCREENS = new LinkedHashMap<>();

    private WorldScreenManager() {
    }

    private static String normId(String id) {
        return id == null ? "" : id.strip().toLowerCase(Locale.ROOT);
    }

    public static void put(MinecraftServer server, WorldScreenEntry entry) {
        if (server == null || entry == null || entry.id().isBlank()) {
            return;
        }
        SCREENS.put(normId(entry.id()), entry);
        broadcast(server, new WorldScreenPacket.Sync(WorldScreenPacket.Sync.UPSERT, List.of(entry), ""));
    }

    public static void remove(MinecraftServer server, String id) {
        if (server == null || id == null) {
            return;
        }
        String key = normId(id);
        if (SCREENS.remove(key) != null) {
            broadcast(server, new WorldScreenPacket.Sync(WorldScreenPacket.Sync.REMOVE, List.of(), key));
        }
    }

    public static void clearAll(@Nullable MinecraftServer server) {
        if (SCREENS.isEmpty()) {
            return;
        }
        SCREENS.clear();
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
            if (server != null) {
                broadcast(server, new WorldScreenPacket.Sync(WorldScreenPacket.Sync.REMOVE, List.of(), key));
            }
        }
    }

    public static void onServerStopped() {
        SCREENS.clear();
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
        String key = normId(screenId);
        WorldScreenEntry cur = SCREENS.get(key);
        if (cur == null || patch.isEmpty()) {
            return;
        }
        List<ScreenElement> next = new ArrayList<>(cur.elements());
        for (ScreenElement el : patch) {
            String elId = ScreenMeta.elementId(el);
            boolean replaced = false;
            if (!elId.isEmpty()) {
                for (int i = 0; i < next.size(); i++) {
                    if (elId.equalsIgnoreCase(ScreenMeta.elementId(next.get(i)))) {
                        next.set(i, el);
                        replaced = true;
                        break;
                    }
                }
            }
            if (!replaced) {
                next.add(el);
            }
        }
        WorldScreenEntry updated = cur.withElements(next);
        SCREENS.put(key, updated);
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
        boolean changed = false;
        for (int i = 0; i < next.size(); i++) {
            if (elementId.equalsIgnoreCase(ScreenMeta.elementId(next.get(i)))) {
                ScreenElement m = mutator.apply(next.get(i));
                if (!m.equals(next.get(i))) {
                    next.set(i, m);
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

        // Если это Toggle или Slider — синхронизируем новое состояние всем игрокам вокруг!
        if (el instanceof ToggleElement tg) {
            boolean nextVal = !tg.value();
            List<ScreenElement> copy = new ArrayList<>(entry.elements());
            copy.set(elementIndex, ScreenMeta.withControlValue(tg, nextVal));
            WorldScreenEntry updated = entry.withElements(copy);
            SCREENS.put(key, updated);
            broadcast(player.getServer(), new WorldScreenPacket.Sync(WorldScreenPacket.Sync.UPSERT, List.of(updated), ""));
            ScriptLoader.fireEvent(ScriptEvent.GUI_CHANGE, player, Map.of(
                    "screen", entry.id(),
                    "element", elId.isEmpty() ? label : elId,
                    "value", Boolean.toString(nextVal)));
        } else if (el instanceof SliderElement sl && !newValue.isEmpty()) {
            try {
                double nv = Double.parseDouble(newValue);
                nv = Math.max(sl.min(), Math.min(sl.max(), nv));
                List<ScreenElement> copy = new ArrayList<>(entry.elements());
                copy.set(elementIndex, ScreenMeta.withControlValue(sl, nv));
                WorldScreenEntry updated = entry.withElements(copy);
                SCREENS.put(key, updated);
                broadcast(player.getServer(), new WorldScreenPacket.Sync(WorldScreenPacket.Sync.UPSERT, List.of(updated), ""));
                ScriptLoader.fireEvent(ScriptEvent.GUI_CHANGE, player, Map.of(
                        "screen", entry.id(),
                        "element", elId.isEmpty() ? "slider" : elId,
                        "value", com.scriptcraft.script.runtime.Expression.toText(nv)));
            } catch (NumberFormatException ignored) {
            }
        }

        // Вызываем событие on world screen click ["<id>"]:
        ScriptLoader.fireEvent(ScriptEvent.WORLD_SCREEN_CLICK, player, Map.of(
                "screen", entry.id(),
                "element", elId.isEmpty() ? label : elId,
                "button", label,
                "x", Double.toString(entry.x()),
                "y", Double.toString(entry.y()),
                "z", Double.toString(entry.z())
        ));

        // Выполняем привязанный action (fn:myFunc(), /команда или close -> удалить 3D-экран)
        if ("close".equalsIgnoreCase(rawAction)) {
            remove(player.getServer(), entry.id());
        } else if (rawAction != null && !rawAction.isBlank()) {
            if (rawAction.startsWith("fn:")) {
                ScriptLoader.runScreenFunction(player, rawAction.substring(3));
            } else if (rawAction.startsWith("/")) {
                player.getServer().getCommands().performPrefixedCommand(
                        player.createCommandSourceStack(), rawAction.substring(1));
            } else {
                player.getServer().getCommands().performPrefixedCommand(
                        player.createCommandSourceStack(), rawAction);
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
        return "";
    }

    private static void broadcast(MinecraftServer server, WorldScreenPacket.Sync pkt) {
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            ModNetwork.sendTo(sp, pkt);
        }
    }
}
