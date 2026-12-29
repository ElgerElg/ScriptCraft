package com.scriptcraft.screen;

import com.scriptcraft.hud.HudBinding;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.VanillaOverlayPacket;
import com.scriptcraft.script.InputSync;
import com.scriptcraft.script.runtime.ExecutionContext;
import com.scriptcraft.script.runtime.MenuNames;
import com.scriptcraft.script.runtime.VariableLists;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Серверный менеджер кастомных GUI-оверлеев поверх ванильных экранов
 * (инвентарь, ESC, настройки, сундук, верстак, печка, чат и т.д.).
 * Позволяет добавлять кликабельные кнопки, панели, слоты, списки, бары и 3D-элементы прямо
 * в ванильный инвентарь или любое другое меню, НЕ отменяя работу самого ванильного экрана!
 */
public final class VanillaOverlayManager {
    public record OverlayEntry(
            String id,
            String menu,
            boolean persistent,
            List<ScreenElement> elements
    ) {
    }

    private static final class PlayerOverlay {
        final String id;
        final String menu;
        final boolean persistent;
        final List<ScreenElement> elements = new ArrayList<>();
        final List<HudBinding> bindings = new ArrayList<>();

        PlayerOverlay(String id, String menu, boolean persistent, List<ScreenElement> initial, List<HudBinding> binds) {
            this.id = id;
            this.menu = menu;
            this.persistent = persistent;
            this.elements.addAll(initial);
            if (binds != null) this.bindings.addAll(binds);
        }

        OverlayEntry toEntry() {
            return new OverlayEntry(id, menu, persistent, List.copyOf(elements));
        }
    }

    private static final Map<UUID, Map<String, PlayerOverlay>> BY_PLAYER = new ConcurrentHashMap<>();
    private static final Map<UUID, String> ACTIVE_VANILLA_MENU = new ConcurrentHashMap<>();
    private static int refreshTick = 0;

    private VanillaOverlayManager() {
    }

    private static String compositeKey(String menu, String id) {
        return MenuNames.normalize(menu) + ":" + id.strip().toLowerCase(Locale.ROOT);
    }

    public static void setOverlay(ServerPlayer player, String id, String rawMenu, boolean persistent,
                                  List<ScreenElement> elements, @Nullable List<HudBinding> bindings) {
        if (player == null || id == null || id.isBlank() || rawMenu == null || rawMenu.isBlank()) return;
        String menu = MenuNames.normalize(rawMenu);
        String cleanId = id.strip().toLowerCase(Locale.ROOT);
        String key = compositeKey(menu, cleanId);

        Map<String, PlayerOverlay> map = BY_PLAYER.computeIfAbsent(player.getUUID(), k -> new LinkedHashMap<>());
        PlayerOverlay ov = new PlayerOverlay(cleanId, menu, persistent, elements, bindings);
        map.put(key, ov);
        syncAllowedFunctions(player, map);
        ModNetwork.sendTo(player, VanillaOverlayPacket.upsert(ov.toEntry()));
    }

    public static void removeOverlay(ServerPlayer player, String id, @Nullable String rawMenu) {
        if (player == null || id == null || id.isBlank()) return;
        Map<String, PlayerOverlay> map = BY_PLAYER.get(player.getUUID());
        if (map == null || map.isEmpty()) return;
        String cleanId = id.strip().toLowerCase(Locale.ROOT);
        String filterMenu = (rawMenu == null || rawMenu.isBlank()) ? null : MenuNames.normalize(rawMenu);

        List<String> removedKeys = new ArrayList<>();
        for (var en : map.entrySet()) {
            PlayerOverlay ov = en.getValue();
            if (ov.id.equals(cleanId) && (filterMenu == null || ov.menu.equals(filterMenu))) {
                removedKeys.add(en.getKey());
            }
        }
        if (removedKeys.isEmpty()) return;
        for (String k : removedKeys) {
            PlayerOverlay ov = map.remove(k);
            if (ov != null) {
                ModNetwork.sendTo(player, VanillaOverlayPacket.remove(ov.menu, ov.id));
            }
        }
        syncAllowedFunctions(player, map);
    }

    public static void clearMenu(ServerPlayer player, String rawMenu) {
        if (player == null || rawMenu == null || rawMenu.isBlank()) return;
        String menu = MenuNames.normalize(rawMenu);
        Map<String, PlayerOverlay> map = BY_PLAYER.get(player.getUUID());
        if (map != null) {
            map.entrySet().removeIf(e -> e.getValue().menu.equals(menu));
            syncAllowedFunctions(player, map);
        }
        ModNetwork.sendTo(player, VanillaOverlayPacket.clearMenu(menu));
    }

    public static void clearAll(ServerPlayer player) {
        if (player == null) return;
        BY_PLAYER.remove(player.getUUID());
        InputSync.clearOverlayFuncs(player);
        ModNetwork.sendTo(player, VanillaOverlayPacket.clearAll());
    }

    public static void onVanillaMenuOpened(ServerPlayer player, String menu) {
        if (player == null) return;
        ACTIVE_VANILLA_MENU.put(player.getUUID(), MenuNames.normalize(menu));
    }

    public static void onVanillaMenuClosed(ServerPlayer player, String menu) {
        if (player == null) return;
        String norm = MenuNames.normalize(menu);
        ACTIVE_VANILLA_MENU.remove(player.getUUID());
        Map<String, PlayerOverlay> map = BY_PLAYER.get(player.getUUID());
        if (map == null || map.isEmpty()) return;
        boolean changed = map.entrySet().removeIf(e -> !e.getValue().persistent && e.getValue().menu.equals(norm));
        if (changed) {
            syncAllowedFunctions(player, map);
        }
    }

    @Nullable
    public static String activeVanillaMenu(@Nullable ServerPlayer player) {
        return player == null ? null : ACTIVE_VANILLA_MENU.get(player.getUUID());
    }

    public static void onLogin(ServerPlayer player) {
        if (player == null) return;
        Map<String, PlayerOverlay> map = BY_PLAYER.get(player.getUUID());
        if (map == null || map.isEmpty()) return;
        List<OverlayEntry> list = new ArrayList<>();
        for (PlayerOverlay ov : map.values()) {
            if (ov.persistent) list.add(ov.toEntry());
        }
        if (!list.isEmpty()) {
            syncAllowedFunctions(player, map);
            ModNetwork.sendTo(player, VanillaOverlayPacket.syncAll(list));
        }
    }

    public static void onQuit(ServerPlayer player) {
        if (player == null) return;
        ACTIVE_VANILLA_MENU.remove(player.getUUID());
        BY_PLAYER.remove(player.getUUID());
        InputSync.clearOverlayFuncs(player);
    }

    public static void tick(MinecraftServer server) {
        if (server == null || BY_PLAYER.isEmpty()) return;
        if ((++refreshTick % 5) != 0) return;
        for (var entry : BY_PLAYER.entrySet()) {
            UUID uuid = entry.getKey();
            String openMenu = ACTIVE_VANILLA_MENU.get(uuid);
            if (openMenu == null) continue;
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player == null) continue;
            String parent = MenuNames.parentCategory(openMenu);
            for (PlayerOverlay ov : entry.getValue().values()) {
                if (ov.bindings.isEmpty()) continue;
                boolean matches = ov.menu.equals(openMenu)
                        || (parent != null && ov.menu.equals(parent))
                        || ("any".equals(ov.menu) && MenuNames.CONTAINER_NAMES.contains(openMenu));
                if (!matches) continue;
                boolean changed = false;
                for (HudBinding bind : ov.bindings) {
                    int idx = findElementIndex(ov.elements, bind.id());
                    if (idx < 0) continue;
                    ScreenElement cur = ov.elements.get(idx);
                    ScreenElement next = rebuildOverlayElement(server, player, bind, cur);
                    if (next != null && !next.equals(cur)) {
                        ov.elements.set(idx, next);
                        changed = true;
                    }
                }
                if (changed) {
                    ModNetwork.sendTo(player, VanillaOverlayPacket.upsert(ov.toEntry()));
                }
            }
        }
    }

    private static ScreenElement rebuildOverlayElement(MinecraftServer server, ServerPlayer player,
                                                       HudBinding b, ScreenElement cur) {
        ExecutionContext ctx = new ExecutionContext(server, player, null);
        boolean prevUi = ctx.enterUiFormat();
        try {
            if (b.elementTemplate() != null) {
                ScreenElement rebuilt = VariableLists.expand(b.elementTemplate(), ctx).format(ctx.uiFormatter(false));
                if (ScreenMeta.isHidden(cur) != ScreenMeta.isHidden(rebuilt)) {
                    rebuilt = ScreenMeta.withHidden(rebuilt, ScreenMeta.isHidden(cur));
                }
                if (ScreenMeta.isDisabled(cur) != ScreenMeta.isDisabled(rebuilt)) {
                    rebuilt = ScreenMeta.withDisabled(rebuilt, ScreenMeta.isDisabled(cur));
                }
                return rebuilt;
            }
            if ((cur instanceof TextElement || cur instanceof SlotElement) && b.text() != null) {
                return ScreenMeta.withText(cur, ctx.format(b.text()));
            }
            if (cur instanceof BarElement bar) {
                BarElement updated = bar;
                if (b.text() != null) {
                    updated = updated.withText(ctx.format(b.text()));
                }
                String nv = b.valueExpr() != null ? com.scriptcraft.script.runtime.Expression.toText(b.valueExpr().evaluate(ctx))
                        : (b.value() != null ? ctx.format(b.value()) : null);
                String nm = b.maxExpr() != null ? com.scriptcraft.script.runtime.Expression.toText(b.maxExpr().evaluate(ctx))
                        : (b.max() != null ? ctx.format(b.max()) : null);
                if (nv != null || nm != null) {
                    updated = updated.withValues(nv, nm);
                }
                return updated;
            }
        } catch (Throwable ignored) {
            return cur;
        } finally {
            ctx.exitUiFormat(prevUi);
        }
        return cur;
    }

    private static int findElementIndex(List<ScreenElement> list, String slotKey) {
        if (slotKey == null || slotKey.isEmpty()) return -1;
        if (slotKey.startsWith("idx:")) {
            try {
                int idx = Integer.parseInt(slotKey.substring(4));
                return (idx >= 0 && idx < list.size()) ? idx : -1;
            } catch (NumberFormatException ignored) {
                return -1;
            }
        }
        String wantId = slotKey.startsWith("id:") ? slotKey.substring(3) : slotKey;
        for (int i = 0; i < list.size(); i++) {
            if (wantId.equalsIgnoreCase(ScreenMeta.elementId(list.get(i)))) {
                return i;
            }
        }
        return -1;
    }

    private static void syncAllowedFunctions(ServerPlayer player, Map<String, PlayerOverlay> map) {
        List<ScreenElement> all = new ArrayList<>();
        for (PlayerOverlay ov : map.values()) {
            all.addAll(ov.elements);
        }
        InputSync.allowOverlayElements(player, all);
    }

    public static void reset() {
        BY_PLAYER.clear();
        ACTIVE_VANILLA_MENU.clear();
        refreshTick = 0;
    }
}
